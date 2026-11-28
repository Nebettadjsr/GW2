package sync;

import api.BatchUtils;
import api.Gw2ApiClient;
import api.TaskDeadline;
import com.fasterxml.jackson.databind.JsonNode;
import parser.ItemParser;
import repo.Db;
import util.DbBind;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class ItemSync {

    private ItemSync() {}

    /** Test seam: upstream fetch. Production keeps the real HTTP client. */
    static volatile PublicArrayFetcher fetcher = Gw2ApiClient::getPublicArray;

    /**
     * Test seam: one individual {@code /v2/items/{id}} request. Returns the item object on {@code 200}
     * and {@code null} only for a {@code 404} (the confirmed absence); any other status throws.
     */
    @FunctionalInterface
    interface SingleItemFetcher {
        JsonNode get(String url) throws Exception;
    }

    static volatile SingleItemFetcher singleFetcher = ItemSync::fetchSingleHttp;

    private static JsonNode fetchSingleHttp(String url) throws Exception {
        var res = Gw2ApiClient.getPublicResponse(url);
        return singleItemFromStatus(res.statusCode(), url, res.body());
    }

    /** Only {@code 200} confirms an item and only {@code 404} confirms absence (null); all else fails. */
    static JsonNode singleItemFromStatus(int status, String url, String body) throws Exception {
        if (status == 404) return null;
        if (status != 200) throw new IllegalStateException("GET " + url + " failed: HTTP " + status);
        return Gw2ApiClient.readJson(body);
    }

    private static final String ITEM_SQL = """
        INSERT INTO items (item_id, name, type, rarity, vendor_value, fetched_at, icon_url)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (item_id) DO UPDATE SET
          name = EXCLUDED.name,
          type = EXCLUDED.type,
          rarity = EXCLUDED.rarity,
          vendor_value = EXCLUDED.vendor_value,
          fetched_at = EXCLUDED.fetched_at,
          icon_url = COALESCE(EXCLUDED.icon_url, items.icon_url)
        """;

    public static void syncItemsByIds(Set<Integer> itemIds) throws Exception {
        syncItemsLenient(itemIds);
    }

    /** Lenient batch sync; returns the requested ids that the current batch answers omitted. */
    static Set<Integer> syncItemsLenient(Set<Integer> itemIds) throws Exception {

        Set<Integer> omitted = new java.util.TreeSet<>();
        if (itemIds == null || itemIds.isEmpty()) return omitted;

        List<Integer> idsList = new ArrayList<>(itemIds);

        int done = 0;

        try (Connection con = Db.open();
             PreparedStatement psNow = con.prepareStatement("SELECT now()")) {

            for (List<Integer> batch : BatchUtils.chunk(idsList, SyncConstants.HTTP_IDS_BATCH)) {

                String idsParam = BatchUtils.idsParam(batch);
                if (idsParam.isBlank()) continue;

                String url = "https://api.guildwars2.com/v2/items?ids=" + idsParam;
                JsonNode root = fetcher.get(url);

                List<ItemParser.ItemRow> rows = new ArrayList<>(root.size());
                Set<Integer> answered = new java.util.HashSet<>();

                for (JsonNode it : root) {
                    var row = ItemParser.parse(it);
                    if (row != null) {
                        rows.add(row);
                        answered.add(row.itemId());
                    }
                }
                for (Integer id : batch) if (!answered.contains(id)) omitted.add(id);

                con.setAutoCommit(false);

                try {

                    Timestamp runTs;

                    try (ResultSet rs = psNow.executeQuery()) {
                        if (!rs.next())
                            throw new SQLException("SELECT now() returned no row");
                        runTs = rs.getTimestamp(1);
                    }

                    upsertItems(con, rows, runTs);
                    con.commit();

                } catch (Exception ex) {

                    con.rollback();
                    throw ex;
                }

                done += batch.size();

                System.out.println("Items batch progress: "
                                           + Math.min(done, idsList.size())
                                           + " / "
                                           + idsList.size());
            }
        }
        return omitted;
    }

    /**
     * Owner full item-catalog synchronization: captures one finite
     * {@code /v2/items} ID snapshot, re-downloads the detail of <em>every</em> captured ID (unchanged
     * ones included) in 200-ID batches, and only after all batches validated and committed removes
     * rows absent from the snapshot that no {@code recipe_ingredients} row still references. A
     * referenced absent item stays as disposable referential metadata until a later run.
     */
    static void syncAllItemsFull(TaskDeadline deadline) throws Exception {
        deadline.check();
        List<Integer> ids = FullCatalogSupport.parseIdSnapshot(fetcher.get("https://api.guildwars2.com/v2/items"), "items");
        syncItemsStrict(ids, deadline);
        deadline.check();
        try (Connection con = Db.open()) {
            con.setAutoCommit(false);
            try {
                deadline.limitTransaction(con);
                try (PreparedStatement ps = con.prepareStatement("""
                        DELETE FROM items i
                        WHERE NOT (i.item_id = ANY (?))
                          AND NOT EXISTS (SELECT 1 FROM recipe_ingredients r WHERE r.item_id = i.item_id)
                        """)) {
                    ps.setArray(1, con.createArrayOf("int4", ids.toArray(Integer[]::new)));
                    ps.executeUpdate();
                }
                deadline.check();
                con.commit();
            } catch (Exception ex) {
                con.rollback();
                throw ex;
            }
        }
    }

    /** Detail batches that must cover the requested IDs exactly; used by the full operations. */
    static void syncItemsStrict(java.util.Collection<Integer> itemIds, TaskDeadline deadline) throws Exception {
        syncItemsStrict(itemIds, deadline, false);
    }

    /**
     * As {@link #syncItemsStrict(java.util.Collection, TaskDeadline)}, but an id a detail batch omits is
     * requested individually: {@code 200} counts as returned and is stored, {@code 404} confirms the
     * absence and the id is returned. Any other outcome fails the run; all other strictness is unchanged.
     */
    static Set<Integer> syncItemsConfirmingAbsence(java.util.Collection<Integer> itemIds, TaskDeadline deadline)
            throws Exception {
        return syncItemsStrict(itemIds, deadline, true);
    }

    private static Set<Integer> syncItemsStrict(java.util.Collection<Integer> itemIds, TaskDeadline deadline,
                                                boolean confirmOmissions) throws Exception {
        Set<Integer> absent = new java.util.LinkedHashSet<>();
        List<Integer> idsList = new ArrayList<>(itemIds);
        if (idsList.isEmpty()) return absent;
        try (Connection con = Db.open();
             PreparedStatement psNow = con.prepareStatement("SELECT now()")) {
            for (List<Integer> batch : BatchUtils.chunk(idsList, SyncConstants.HTTP_IDS_BATCH)) {
                deadline.check();
                JsonNode root = fetcher.get("https://api.guildwars2.com/v2/items?ids=" + BatchUtils.idsParam(batch));
                deadline.check();
                java.util.function.Function<JsonNode, ItemParser.ItemRow> parse =
                        n -> ItemParser.parse(FullCatalogSupport.requireItem(n));
                List<ItemParser.ItemRow> rows;
                if (confirmOmissions) {
                    rows = new ArrayList<>(FullCatalogSupport.parseSubset(root, batch, parse, ItemParser.ItemRow::itemId, "items"));
                    Set<Integer> returned = new java.util.HashSet<>();
                    for (var r : rows) returned.add(r.itemId());
                    // Nothing of this batch is committed before every omitted id is resolved.
                    com.fasterxml.jackson.databind.node.ArrayNode merged =
                            com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
                    merged.addAll((com.fasterxml.jackson.databind.node.ArrayNode) root);
                    for (Integer id : batch) {
                        if (returned.contains(id)) continue;
                        JsonNode one = singleFetcher.get("https://api.guildwars2.com/v2/items/" + id);
                        deadline.check();
                        if (one == null) {
                            absent.add(id);
                            continue;
                        }
                        ItemParser.ItemRow row = parse.apply(one);
                        if (row == null || row.itemId() != id) {
                            throw new IllegalStateException("items detail batch contains an unexpected id");
                        }
                        rows.add(row);
                        merged.add(one);
                    }
                    root = merged;
                } else {
                    rows = FullCatalogSupport.parseExact(root, batch, parse, ItemParser.ItemRow::itemId, "items");
                }
                con.setAutoCommit(false);
                try {
                    deadline.limitTransaction(con);
                    Timestamp runTs;
                    try (ResultSet rs = psNow.executeQuery()) {
                        if (!rs.next()) throw new SQLException("SELECT now() returned no row");
                        runTs = rs.getTimestamp(1);
                    }
                    upsertItems(con, rows, runTs);
                    // Same validated payload: refresh only equipment projections that are already cached.
                    EquipmentDetailsSync.refreshCached(con, root, runTs);
                    deadline.check();
                    con.commit();
                    deadline.check();
                } catch (Exception ex) {
                    con.rollback();
                    throw ex;
                }
            }
        }
        return absent;
    }

    /**
     * Safe recipe synchronization: the ids the current lenient batch answers omitted (whether or not a stale
     * row is cached) are requested individually. {@code 200} stores the item, {@code 404} confirms the
     * absence (returned); any other outcome fails.
     */
    static Set<Integer> resolveMissingItems(java.util.Collection<Integer> omitted) throws Exception {
        Set<Integer> absent = new java.util.LinkedHashSet<>();
        if (omitted == null || omitted.isEmpty()) return absent;
        try (Connection con = Db.open()) {
            Set<Integer> missing = new java.util.TreeSet<>(omitted);
            for (Integer id : missing) {
                JsonNode one = singleFetcher.get("https://api.guildwars2.com/v2/items/" + id);
                if (one == null) {
                    absent.add(id);
                    continue;
                }
                ItemParser.ItemRow row = ItemParser.parse(FullCatalogSupport.requireItem(one));
                if (row == null || row.itemId() != id) throw new IllegalStateException("items detail batch contains an unexpected id");
                con.setAutoCommit(false);
                try {
                    Timestamp runTs;
                    try (PreparedStatement psNow = con.prepareStatement("SELECT now()"); ResultSet rs = psNow.executeQuery()) {
                        if (!rs.next()) throw new SQLException("SELECT now() returned no row");
                        runTs = rs.getTimestamp(1);
                    }
                    upsertItems(con, List.of(row), runTs);
                    con.commit();
                } catch (Exception ex) {
                    con.rollback();
                    throw ex;
                }
            }
        }
        return absent;
    }

    /** Shared by normal recipe-item synchronization and its real-database regression checks. */
    static void upsertItems(Connection con, List<ItemParser.ItemRow> rows, Timestamp runTs) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement(ITEM_SQL)) {
            for (var row : rows) {
                ps.setInt(1, row.itemId());
                DbBind.setStringOrNull(ps, 2, row.name());
                DbBind.setStringOrNull(ps, 3, row.type());
                DbBind.setStringOrNull(ps, 4, row.rarity());
                ps.setInt(5, row.vendorValue() == null ? 0 : row.vendorValue());
                ps.setTimestamp(6, runTs);
                DbBind.setStringOrNull(ps, 7, row.iconUrl());
                ps.addBatch();
            }
            ps.executeBatch();
        }
        ItemCraftingMetadata.store(con, rows);
    }
}
