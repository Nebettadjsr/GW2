package repo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class InventoryRepository {

    /**
     * The three account-owned pools the owned quantity is summed from, each scoped by its account
     * GUID. {@code account_materials} has no {@code bound_to} column, so its rows
     * can only be unbound or account-bound, never soulbound - the {@code NULL} literal keeps the
     * three result shapes identical so one row loop can classify all of them.
     */
    private static final String[] SCOPED_POOL_QUERIES = {
            """
            SELECT item_id, count, binding, NULL AS bound_to
            FROM account_materials
            WHERE account_id = ? AND item_id IS NOT NULL
            """,
            """
            SELECT slot, item_id, count, binding, bound_to
            FROM account_bank
            WHERE account_id = ? AND item_id IS NOT NULL
            ORDER BY slot
            """,
            """
            SELECT item_id, count, binding, bound_to
            FROM character_items
            WHERE account_id = ? AND item_id IS NOT NULL AND location = 'BAG'
            """,
            """
            SELECT item_id, count, binding, bound_to
            FROM account_shared_inventory
            WHERE account_id = ? AND item_id IS NOT NULL
            """
    };

    /**
     * Character bag stacks with their owner and in-game position: bag capacities of the earlier installed
     * bags plus the slot in the bag. Equipment rows are not inventory stacks and are not selected. Only
     * used when a character reservation exists; the ordinary streaming query is unchanged. A CHARACTERS
     * generation published without a bag manifest has no capacities, so each stack keeps a unique
     * (bag, slot) position ordered by bag then slot instead of collapsing bags onto the same slot.
     */
    private static final String CHARACTER_STACK_QUERY = """
            SELECT ci.item_id, ci.count, ci.binding, ci.bound_to, c.name AS character_name,
                                      ci.location,
                   CASE WHEN ci.location = 'BAG' AND ci.bag_index IS NOT NULL AND ci.slot_index IS NOT NULL
                   THEN CASE WHEN EXISTS (SELECT 1 FROM character_bag_layout_publication p
                                          WHERE p.account_id = ci.account_id)
                        THEN COALESCE((SELECT SUM(b.capacity) FROM character_bags b
                             WHERE b.account_id = ci.account_id AND b.character_id = ci.character_id
                               AND b.installed AND b.bag_index < ci.bag_index), 0) + ci.slot_index
                        ELSE ci.bag_index * 100000 + ci.slot_index END END AS position
            FROM character_items ci
            JOIN characters c ON c.account_id = ci.account_id AND c.character_id = ci.character_id
            WHERE ci.account_id = ? AND ci.item_id IS NOT NULL AND ci.location = 'BAG'
            """;

    /**
     * One account's total owned quantity per item, binding deliberately not filtered.
     *
     * <p>The pool is material storage plus bank plus every character's bags, never
     * equipped gear (DOMAIN_SPEC.md DQ-006), with the owning account on each of the three reads. Summing them
     * without that scope would mix two accounts' quantities into one number.
     */
    public Map<Integer, Integer> loadOwnedInventory(Connection con, model.AccountScope scope) throws SQLException {
        ManagedSchema.requireManagedAccountSchema(con, "owned inventory");
        Map<Integer, Integer> inv = new HashMap<>();
        forEachScopedRow(con, scope, (itemId, count, binding, boundTo) -> inv.merge(itemId, count, Integer::sum));
        return inv;
    }

    /** Cached places to find the requested items, from the same account snapshot as the plan. */
    public Map<Integer, List<String>> loadItemLocations(Connection con, model.AccountScope scope,
                                                       Set<Integer> itemIds) throws SQLException {
        if (itemIds.isEmpty()) return Map.of();
        ManagedSchema.requireManagedAccountSchema(con, "owned item locations");
        String sql = """
                SELECT item_id, location FROM (
                    SELECT item_id, 'Storage' AS location, 0 AS location_order
                    FROM account_materials WHERE account_id = ? AND count > 0
                    UNION
                    SELECT item_id, 'Bank' AS location, 1 AS location_order
                    FROM account_bank WHERE account_id = ? AND count > 0
                    UNION
                    SELECT item_id, 'Shared slots' AS location, 2 AS location_order
                    FROM account_shared_inventory WHERE account_id = ? AND count > 0
                    UNION
                    SELECT i.item_id, c.name AS location, 3 AS location_order
                    FROM character_items i
                    JOIN characters c ON c.account_id = i.account_id AND c.character_id = i.character_id
                    WHERE i.account_id = ? AND i.count > 0 AND i.location = 'BAG'
                ) places
                WHERE item_id = ANY (?)
                ORDER BY location_order, location, item_id
                """;
        Map<Integer, List<String>> result = new HashMap<>();
        java.sql.Array ids = con.createArrayOf("integer", itemIds.toArray(Integer[]::new));
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            for (int index = 1; index <= 4; index++) ps.setObject(index, scope.accountId());
            ps.setArray(5, ids);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.computeIfAbsent(rs.getInt("item_id"), id -> new ArrayList<>())
                        .add(rs.getString("location"));
            }
        } finally {
            ids.free();
        }
        result.replaceAll((id, locations) -> List.copyOf(locations));
        return Map.copyOf(result);
    }

    /**
     * One account's owned quantity split by binding usability for {@code selectedCharacterName} (DOMAIN_SPEC.md section 11.1 / DQ-007).
     *
     * <p>The binding rules themselves are unchanged and stay in {@link #classifyOwnedRow}: scoping
     * decides which rows are read, not how they are classified. A character name only has meaning
     * within its account, which is why the selected character must be resolved inside the same
     * scope.
     */
    public Map<Integer, OwnedQuantity> loadOwnedInventoryForCharacter(model.AccountScope scope,
                                                                      String selectedCharacterName)
            throws SQLException {
        try (Connection con = repo.Db.open()) {
            return loadOwnedInventoryForCharacter(con, scope, selectedCharacterName);
        }
    }

    /** @see #loadOwnedInventoryForCharacter(model.AccountScope, String) */
    public Map<Integer, OwnedQuantity> loadOwnedInventoryForCharacter(Connection con,
                                                                      model.AccountScope scope,
                                                                      String selectedCharacterName)
            throws SQLException {
        ManagedSchema.requireManagedAccountSchema(con, "owned inventory");
        Map<Integer, Integer> sellable = new HashMap<>();
        Map<Integer, Integer> bound = new HashMap<>();
        forEachScopedRow(con, scope, (itemId, count, binding, boundTo) ->
                classifyOwnedRow(itemId, count, binding, boundTo, selectedCharacterName, sellable, bound));
        return combine(sellable, bound);
    }

    /**
     * One account's three-way coordinated inventory split.
     */
    public CoordinatedInventory loadOwnedInventoryForCharacters(Connection con,
                                                                model.AccountScope scope,
                                                                Set<String> characterNames)
            throws SQLException {
        return loadOwnedInventoryForCharacters(con, scope, characterNames, false);
    }

    /**
     * @param keepAllCarriedOwners keep carried soulbound stock of EVERY character of this account (not only
     *        {@code characterNames}) under its actual owner, for Mystic Forge owner steps; ordinary steps still
     *        only ever use the assigned roster character's entry.
     */
    public CoordinatedInventory loadOwnedInventoryForCharacters(Connection con,
                                                                model.AccountScope scope,
                                                                Set<String> characterNames,
                                                                boolean keepAllCarriedOwners)
            throws SQLException {
        ManagedSchema.requireManagedAccountSchema(con, "owned inventory");
        Map<Integer, Integer> sellable = new HashMap<>();
        Map<Integer, Integer> accountBound = new HashMap<>();
        Map<String, Map<Integer, Integer>> characterBound = new HashMap<>();
        forEachScopedRow(con, scope, Set.of(), Set.of(), Map.of(), Map.of(), List.of(), Map.of(), List.of(),
                coordinatedHandler(characterNames, keepAllCarriedOwners, sellable, accountBound, characterBound));
        return new CoordinatedInventory(sellable, accountBound, characterBound);
    }

    /** One owned row as every pool reports it. */
    private interface OwnedRowHandler {
        void accept(int itemId, int count, String binding, String boundTo);

        /** Same row plus the {@link #SCOPED_POOL_QUERIES} index it came from (1 = Bank). */
        default void acceptPooled(int pool, int itemId, int count, String binding, String boundTo) {
            accept(itemId, count, binding, boundTo);
        }
    }

    private static final int BANK_POOL = 1;

    /**
     * Coordinated classification that keeps Bank provenance: character-bound Bank stock is NOT
     * folded into the carried per-character map. It is stored under {@link craft.PlanState#bankOwnerKey}
     * (whatever the owner, roster member or not), so only a Forge step (any owner) or the owner's own ordinary
     * step can spend it, and it is debited once from that single entry.
     */
    private static OwnedRowHandler coordinatedHandler(Set<String> characterNames, boolean keepAllCarriedOwners,
                                                      Map<Integer, Integer> sellable,
                                                      Map<Integer, Integer> accountBound,
                                                      Map<String, Map<Integer, Integer>> characterBound) {
        return new OwnedRowHandler() {
            @Override public void accept(int itemId, int count, String binding, String boundTo) {
                classifyCoordinatedRow(itemId, count, binding, boundTo, characterNames, keepAllCarriedOwners,
                        sellable, accountBound, characterBound);
            }

            @Override public void acceptPooled(int pool, int itemId, int count, String binding, String boundTo) {
                if (pool == BANK_POOL && "Character".equals(binding)) {
                    characterBound.computeIfAbsent(craft.PlanState.bankOwnerKey(boundTo), k -> new HashMap<>())
                            .merge(itemId, count, Integer::sum);
                    return;
                }
                accept(itemId, count, binding, boundTo);
            }
        };
    }

    private static void forEachScopedRow(Connection con, model.AccountScope scope, OwnedRowHandler handler)
            throws SQLException {
        forEachScopedRow(con, scope, Set.of(), Set.of(), handler);
    }

    private static void forEachScopedRow(Connection con, model.AccountScope scope,
                                         Set<Integer> excludedBankIds, Set<Integer> excludedMaterialIds,
                                         OwnedRowHandler handler) throws SQLException {
        forEachScopedRow(con, scope, excludedBankIds, excludedMaterialIds, Map.of(), Map.of(), List.of(),
                Map.of(), List.of(), handler);
    }

    /** One stored stack of an item (package-private for tests). */
    record Row(int slot, int itemId, int count, String binding, String boundTo) { }

    private static void forEachScopedRow(Connection con, model.AccountScope scope,
                                         Set<Integer> excludedBankIds, Set<Integer> excludedMaterialIds,
                                         Map<Integer, Integer> bankQuantities, Map<Integer, Integer> materialQuantities,
                                         List<craft.BankAllocation> bankAllocations,
                                         Map<String, Map<Integer, Integer>> characterQuantities,
                                         List<craft.CharacterAllocation> characterAllocations,
                                         OwnedRowHandler handler) throws SQLException {
        for (int pool = 0; pool < SCOPED_POOL_QUERIES.length; pool++) {
            if (pool == 2 && characterQuantities != null && !characterQuantities.isEmpty()) {
                forEachCharacterRowReserved(con, scope, characterQuantities, characterAllocations, handler);
                continue;
            }
            String sql = SCOPED_POOL_QUERIES[pool];
            Set<Integer> excluded = pool == 0 ? excludedMaterialIds : pool == 1 ? excludedBankIds : Set.of();
            Map<Integer, Integer> target = pool == 0 ? materialQuantities : pool == 1 ? bankQuantities : Map.of();
            if (target == null || target.isEmpty()) {
                // No finite target for this pool: keep the original streaming path, no buffering.
                try (PreparedStatement ps = con.prepareStatement(sql)) {
                    ps.setObject(1, scope.accountId());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            int itemId = rs.getInt("item_id");
                            if (excluded.contains(itemId)) continue;
                            int count = rs.getInt("count");
                            if (count > 0) handler.acceptPooled(pool, itemId, count, rs.getString("binding"), rs.getString("bound_to"));
                        }
                    }
                }
                continue;
            }
            // Homogeneous finite allocation needs every stack of a targeted item, so only this pool is buffered.
            List<Row> rows = new ArrayList<>();
            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setObject(1, scope.accountId());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        if (excluded.contains(rs.getInt("item_id"))) continue;
                        rows.add(new Row(pool == 1 ? rs.getInt("slot") : 0, rs.getInt("item_id"), rs.getInt("count"),
                                rs.getString("binding"), rs.getString("bound_to")));
                    }
                }
            }
            if (pool != 1) rows = remainingAfterReservation(rows, target);
            Map<Integer, Integer> bankKept = pool == 1 ? bankReservedBySlot(rows, target, bankAllocations) : Map.of();
            for (Row r : rows) {
                int count = r.count();
                if (pool == 1) {
                    count -= bankKept.getOrDefault(r.slot(), 0);
                }
                if (count > 0) handler.acceptPooled(pool, r.itemId(), count, r.binding(), r.boundTo());
            }
        }
    }

    /**
     * Character inventory rows after the per-character finite reservations: each reserved (character, item)
     * target is taken from that character's current bag stacks by the Bank allocation rules (guarded hints,
     * else ascending in-game position). Equipment and every other character, item, Bank and Materials row
     * keep their full counts.
     */
    private static void forEachCharacterRowReserved(Connection con, model.AccountScope scope,
                                                    Map<String, Map<Integer, Integer>> targets,
                                                    List<craft.CharacterAllocation> hints,
                                                    OwnedRowHandler handler) throws SQLException {
        record Stack(int itemId, int count, String binding, String boundTo, String character, int position) { }
        List<Stack> reservable = new ArrayList<>();
        try (PreparedStatement ps = con.prepareStatement(CHARACTER_STACK_QUERY)) {
            ps.setObject(1, scope.accountId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int itemId = rs.getInt("item_id");
                    int count = rs.getInt("count");
                    if (count <= 0) continue;
                    String character = rs.getString("character_name");
                    int position = rs.getInt("position");
                    boolean bag = !rs.wasNull() && "BAG".equals(rs.getString("location"));
                    if (bag && targets.getOrDefault(character, Map.of()).containsKey(itemId)) {
                        reservable.add(new Stack(itemId, count, rs.getString("binding"), rs.getString("bound_to"),
                                character, position));
                    } else {
                        handler.acceptPooled(2, itemId, count, rs.getString("binding"), rs.getString("bound_to"));
                    }
                }
            }
        }
        Map<String, List<Stack>> byCharacter = new HashMap<>();
        for (Stack st : reservable) byCharacter.computeIfAbsent(st.character(), k -> new ArrayList<>()).add(st);
        for (Map.Entry<String, List<Stack>> e : byCharacter.entrySet()) {
            List<Row> rows = new ArrayList<>();
            for (Stack st : e.getValue()) rows.add(new Row(st.position(), st.itemId(), st.count(), st.binding(), st.boundTo()));
            List<craft.BankAllocation> characterHints = new ArrayList<>();
            if (hints != null) for (craft.CharacterAllocation h : hints) {
                if (h.character().equals(e.getKey())) characterHints.add(h.toBankAllocation());
            }
            Map<Integer, Integer> kept = bankReservedBySlot(rows, targets.get(e.getKey()), characterHints);
            for (Row r : rows) {
                int count = r.count() - kept.getOrDefault(r.slot(), 0);
                if (count > 0) handler.acceptPooled(2, r.itemId(), count, r.binding(), r.boundTo());
            }
        }
    }

    /**
     * Units reserved per current Bank slot. A complete, matching manual layout (same slots, item,
     * count, binding and owner) keeps the selected rows; any difference redistributes the same fixed
     * target over the item's current positive-count rows in ascending slot order. Never throws.
     */
    private static Map<Integer, Integer> bankReservedBySlot(List<Row> rows, Map<Integer, Integer> target,
                                                            List<craft.BankAllocation> hints) {
        Map<Integer, List<Row>> byItem = new HashMap<>();
        for (Row r : rows) {
            if (r.count() > 0 && target.containsKey(r.itemId())) {
                byItem.computeIfAbsent(r.itemId(), k -> new ArrayList<>()).add(r);
            }
        }
        Map<Integer, List<craft.BankAllocation>> hintsByItem = new HashMap<>();
        if (hints != null) for (craft.BankAllocation h : hints) {
            hintsByItem.computeIfAbsent(h.itemId(), k -> new ArrayList<>()).add(h);
        }
        Map<Integer, Integer> out = new HashMap<>();
        for (Map.Entry<Integer, List<Row>> e : byItem.entrySet()) {
            List<Row> current = e.getValue();
            current.sort(java.util.Comparator.comparingInt(Row::slot));
            if (hintsMatch(current, hintsByItem.get(e.getKey()))) {
                for (craft.BankAllocation h : hintsByItem.get(e.getKey())) {
                    if (h.reservedUnits() > 0) out.put(h.slot(), h.reservedUnits());
                }
                continue;
            }
            long remaining = target.get(e.getKey());
            for (Row r : current) {
                if (remaining <= 0) break;
                int taken = (int) Math.min(remaining, r.count());
                out.put(r.slot(), taken);
                remaining -= taken;
            }
        }
        return out;
    }

    private static boolean hintsMatch(List<Row> current, List<craft.BankAllocation> hints) {
        if (hints == null || hints.size() != current.size()) return false;
        List<craft.BankAllocation> sorted = new ArrayList<>(hints);
        sorted.sort(java.util.Comparator.comparingInt(craft.BankAllocation::slot));
        for (int i = 0; i < current.size(); i++) {
            Row r = current.get(i);
            craft.BankAllocation h = sorted.get(i);
            if (h.slot() != r.slot() || h.itemId() != r.itemId() || h.observedCount() != r.count()
                    || !java.util.Objects.equals(h.binding(), r.binding())
                    || !java.util.Objects.equals(h.boundTo(), r.boundTo())) return false;
        }
        return true;
    }

    /**
     * Order in which a finite Materials reservation takes an item's stacks: bound copies first
     * (binding "Character", i.e. character-owned/soulbound, then "Account"), then every other
     * (tradeable) copy; ties by {@code bound_to}, then binding text, then larger stack first. Bound
     * copies cannot be sold, so keeping the tradeable ones usable loses no value. The order does not
     * depend on the order the database returned the rows.
     */
    private static final java.util.Comparator<Row> RESERVATION_ORDER = java.util.Comparator
            .comparingInt((Row r) -> bindingRank(r.binding()))
            .thenComparing(Row::boundTo, java.util.Comparator.nullsFirst(java.util.Comparator.<String>naturalOrder()))
            .thenComparing(Row::binding, java.util.Comparator.nullsFirst(java.util.Comparator.<String>naturalOrder()))
            .thenComparing(Row::count, java.util.Comparator.reverseOrder());

    private static int bindingRank(String binding) {
        if ("Character".equals(binding)) return 0;
        if ("Account".equals(binding)) return 1;
        return 2;
    }

    /**
     * Stacks left after a finite reservation (positive counts only): the item's target is taken from
     * its stacks in {@link #RESERVATION_ORDER}, at most the owned amount; items without a positive
     * target keep all stacks.
     */
    static List<Row> remainingAfterReservation(List<Row> rows, Map<Integer, Integer> target) {
        List<Row> sorted = new ArrayList<>(rows);
        sorted.sort(RESERVATION_ORDER);
        Map<Integer, Long> keep = new HashMap<>();
        List<Row> out = new ArrayList<>();
        for (Row r : sorted) {
            int count = r.count();
            Integer wanted = target == null ? null : target.get(r.itemId());
            if (wanted != null && wanted > 0 && count > 0) {
                long left = keep.computeIfAbsent(r.itemId(), k -> (long) wanted);
                int taken = (int) Math.min(left, count);
                count -= taken;
                keep.put(r.itemId(), left - taken);
            }
            if (count > 0) out.add(new Row(r.slot(), r.itemId(), count, r.binding(), r.boundTo()));
        }
        return out;
    }

    private static Map<Integer, OwnedQuantity> combine(Map<Integer, Integer> sellable,
                                                       Map<Integer, Integer> bound) {
        Set<Integer> itemIds = new HashSet<>();
        itemIds.addAll(sellable.keySet());
        itemIds.addAll(bound.keySet());

        Map<Integer, OwnedQuantity> result = new HashMap<>();
        for (int itemId : itemIds) {
            result.put(itemId, new OwnedQuantity(sellable.getOrDefault(itemId, 0), bound.getOrDefault(itemId, 0)));
        }
        return result;
    }

    private static void classifyOwnedRow(int itemId, int count, String binding, String boundTo,
                                          String selectedCharacterName,
                                          Map<Integer, Integer> sellable, Map<Integer, Integer> bound) {
        if ("Character".equals(binding)) {
            if (selectedCharacterName != null && selectedCharacterName.equals(boundTo)) {
                bound.merge(itemId, count, Integer::sum);
            }
            // soulbound to a different character: excluded entirely, not counted as usable
            return;
        }

        if ("Account".equals(binding)) {
            bound.merge(itemId, count, Integer::sum);
            return;
        }

        sellable.merge(itemId, count, Integer::sum);
    }

    /**
     * Owned quantity for one item ID, split by binding usability for the selected character.
     *
     * @param sellableQty ordinary unbound/tradable owned quantity - priced/opportunity-costed
     *                    exactly as today.
     * @param boundQty    account-bound or soulbound-and-usable-by-the-selected-character owned
     *                    quantity - no normal TP opportunity cost (DOMAIN_SPEC.md section 11.1).
     */
    public record OwnedQuantity(int sellableQty, int boundQty) {
    }

    /**
     * Owned inventory for coordinated multi-character planning (DOMAIN_SPEC.md section 2.2.1): the shared account-wide ordinary/tradable pool, the shared account-wide
     * account-bound pool (usable by any character), and soulbound owned quantity split by owning
     * character - usable only by that exact character. Bank-resident soulbound stock is kept apart under
     * {@link craft.PlanState#bankOwnerKey} keys (Forge-usable by any owner, see DOMAIN_SPEC).
     */
    public record CoordinatedInventory(Map<Integer, Integer> sellable,
                                        Map<Integer, Integer> accountBound,
                                        Map<String, Map<Integer, Integer>> characterBound) {
    }

    public CoordinatedInventory loadOwnedInventoryForCharacters(Connection con, model.AccountScope scope,
                                                                Set<String> characterNames,
                                                                Set<Integer> excludedBankIds,
                                                                Set<Integer> excludedMaterialIds) throws SQLException {
        return loadOwnedInventoryForCharacters(con, scope, characterNames, excludedBankIds, excludedMaterialIds,
                Map.of(), Map.of());
    }

    /**
     * Source exclusions and finite reservations apply before aggregation; cached quantities and
     * character stock are untouched. A finite target is subtracted once per item and store across
     * its stacks (at most the owned amount). This overload passes no Bank slot
     * allocations; the overload taking {@code bankAllocations} implements Bank slot allocation. A partial
     * Materials reservation takes bound copies before tradeable ones (see {@code RESERVATION_ORDER}).
     */
    public CoordinatedInventory loadOwnedInventoryForCharacters(Connection con, model.AccountScope scope,
                                                                Set<String> characterNames,
                                                                Set<Integer> excludedBankIds,
                                                                Set<Integer> excludedMaterialIds,
                                                                Map<Integer, Integer> bankQuantities,
                                                                Map<Integer, Integer> materialQuantities) throws SQLException {
        return loadOwnedInventoryForCharacters(con, scope, characterNames, excludedBankIds, excludedMaterialIds,
                bankQuantities, materialQuantities, List.of());
    }

    public CoordinatedInventory loadOwnedInventoryForCharacters(Connection con, model.AccountScope scope,
                                                                Set<String> characterNames,
                                                                Set<Integer> excludedBankIds,
                                                                Set<Integer> excludedMaterialIds,
                                                                Map<Integer, Integer> bankQuantities,
                                                                Map<Integer, Integer> materialQuantities,
                                                                List<craft.BankAllocation> bankAllocations) throws SQLException {
        return loadOwnedInventoryForCharacters(con, scope, characterNames, excludedBankIds, excludedMaterialIds,
                bankQuantities, materialQuantities, bankAllocations, false);
    }

    public CoordinatedInventory loadOwnedInventoryForCharacters(Connection con, model.AccountScope scope,
                                                                Set<String> characterNames,
                                                                Set<Integer> excludedBankIds,
                                                                Set<Integer> excludedMaterialIds,
                                                                Map<Integer, Integer> bankQuantities,
                                                                Map<Integer, Integer> materialQuantities,
                                                                List<craft.BankAllocation> bankAllocations,
                                                                boolean keepAllCarriedOwners) throws SQLException {
        return loadOwnedInventoryForCharacters(con, scope, characterNames, excludedBankIds, excludedMaterialIds,
                bankQuantities, materialQuantities, bankAllocations, keepAllCarriedOwners, Map.of(), List.of());
    }

    /** As above with per-character stack reservations (character name -> item -> target, plus guarded hints). */
    public CoordinatedInventory loadOwnedInventoryForCharacters(Connection con, model.AccountScope scope,
                                                                Set<String> characterNames,
                                                                Set<Integer> excludedBankIds,
                                                                Set<Integer> excludedMaterialIds,
                                                                Map<Integer, Integer> bankQuantities,
                                                                Map<Integer, Integer> materialQuantities,
                                                                List<craft.BankAllocation> bankAllocations,
                                                                boolean keepAllCarriedOwners,
                                                                Map<String, Map<Integer, Integer>> characterQuantities,
                                                                List<craft.CharacterAllocation> characterAllocations)
            throws SQLException {
        ManagedSchema.requireManagedAccountSchema(con, "owned inventory");
        Map<Integer, Integer> sellable = new HashMap<>();
        Map<Integer, Integer> accountBound = new HashMap<>();
        Map<String, Map<Integer, Integer>> characterBound = new HashMap<>();
        forEachScopedRow(con, scope, excludedBankIds, excludedMaterialIds, bankQuantities, materialQuantities, bankAllocations,
                characterQuantities, characterAllocations,
                coordinatedHandler(characterNames, keepAllCarriedOwners, sellable, accountBound, characterBound));
        return new CoordinatedInventory(sellable, accountBound, characterBound);
    }

    private static void classifyCoordinatedRow(int itemId, int count, String binding, String boundTo,
                                                 Set<String> characterNames, boolean keepAllCarriedOwners,
                                                 Map<Integer, Integer> sellable,
                                                 Map<Integer, Integer> accountBound,
                                                 Map<String, Map<Integer, Integer>> characterBound) {
        if ("Character".equals(binding)) {
            if (boundTo != null && (keepAllCarriedOwners || characterNames.contains(boundTo))) {
                characterBound.computeIfAbsent(boundTo, k -> new HashMap<>())
                        .merge(itemId, count, Integer::sum);
            }
            // soulbound to a character outside the coordinated roster: excluded entirely, not
            // usable by anyone eligible in this plan.
            return;
        }

        if ("Account".equals(binding)) {
            accountBound.merge(itemId, count, Integer::sum);
            return;
        }

        sellable.merge(itemId, count, Integer::sum);
    }
}
