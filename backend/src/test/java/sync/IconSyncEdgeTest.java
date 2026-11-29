package sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repo.Db;
import repo.EnvConfig;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Failure and edge paths of {@link IconSync}. Expected behavior comes from its Javadoc: {@code --dry-run}
 * reports coverage and calls neither upstream nor any write; a failed or malformed batch is reported
 * and leaves the stored state untouched, to be retried by a later run; an interrupt propagates with the
 * flag restored; an empty id list makes no request. Disposable schema, controlled upstream fixture.
 */
class IconSyncEdgeTest {
    private static final ObjectMapper M = new ObjectMapper();
    private static final String ICON = "https://render.guildwars2.com/file/4BB6C2D3B6A7C4C8E1F9A0B1C2D3E4F5A6B7C8D9/219316.png";

    private final String schema = "test_iconsync_edge_" + UUID.randomUUID().toString().replace("-", "");
    private Connection admin;
    private final List<Connection> opened = new ArrayList<>();
    private final List<List<Integer>> requests = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        IconSync.forgeReferenceIds = Set::of;
        admin = DriverManager.getConnection(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                EnvConfig.require("DATABASE_PASSWORD"));
        try (Statement s = admin.createStatement()) { s.execute("CREATE SCHEMA " + schema); }
        Flyway.configure().dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                EnvConfig.require("DATABASE_PASSWORD")).schemas(schema).defaultSchema(schema)
                .locations("classpath:db/migration").load().migrate();
        admin.setSchema(schema);
        System.setProperty(Db.TEST_SCHEMA_PROPERTY, schema);
    }

    @AfterEach
    void tearDown() throws Exception {
        IconSync.forgeReferenceIds = parser.MysticForgeCatalogLoader::referencedItemIds;
        IconSync.liveSource = IconSync::fetchItemMetadata;
        Thread.interrupted();
        for (Connection c : opened) { c.close(); }
        opened.clear();
        System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        try (Statement s = admin.createStatement()) { s.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); }
        admin.close();
    }

    private void exec(String sql) throws Exception {
        try (Statement st = admin.createStatement()) { st.execute(sql); }
    }

    private long count(String sql) throws Exception {
        try (var st = admin.createStatement(); ResultSet rs = st.executeQuery(sql)) { rs.next(); return rs.getLong(1); }
    }

    private IconSync.ItemMetadataSource recording(String body) {
        return ids -> { requests.add(ids); return M.readTree(body); };
    }

    private static String captured(Runnable run) {
        PrintStream original = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true));
        try { run.run(); } finally { System.setOut(original); }
        return buffer.toString();
    }

    @Test
    void dryRunReportsCoverageAndMissingRowsWithoutUpstreamCallOrWrite() throws Exception {
        exec("INSERT INTO items (item_id, name) VALUES (10, 'No icon')");       // selected: no metadata icon
        exec("INSERT INTO items (item_id, name, icon_url) VALUES (20, 'Done', '" + ICON + "')"); // complete, unreferenced
        exec("INSERT INTO recipes (recipe_id, output_item_id) VALUES (900, 30)");   // referenced, no items row
        IconSync.liveSource = ids -> { throw new AssertionError("dry run must not call upstream"); };

        String out = captured(() -> {
            try { IconSync.main(new String[]{"--dry-run"}); } catch (Exception e) { throw new RuntimeException(e); }
        });

        assertTrue(out.contains("would cover: 2"), out);
        assertTrue(out.contains("no items row at all: 1"), out);
        assertEquals(2, count("SELECT count(*) FROM items"), "dry run writes nothing");
    }

    @Test
    void mainWithoutArgumentRefreshesTheSelectionAndReportsTheOutcome() throws Exception {
        exec("INSERT INTO recipes (recipe_id, output_item_id) VALUES (900, 30)");
        IconSync.liveSource = recording("[{\"id\":30,\"name\":\"Thirty\",\"type\":\"Gizmo\",\"rarity\":\"Fine\",\"vendor_value\":5,\"icon\":\"" + ICON + "\"}]");

        String out = captured(() -> {
            try { IconSync.main(new String[0]); } catch (Exception e) { throw new RuntimeException(e); }
        });

        assertEquals(List.of(List.of(30)), requests);
        assertTrue(out.contains("icon metadata synced"), out);
        assertEquals(1, count("SELECT count(*) FROM items WHERE item_id = 30 AND name = 'Thirty' AND icon_url = '" + ICON + "'"));
    }

    @Test
    void failedMetadataBatchIsCountedLeftForLaterAndKeepsStoredRows() throws Exception {
        exec("INSERT INTO items (item_id, name) VALUES (10, 'Kept name')");
        IconSync.MetadataRepair repair = IconSync.repairItemIconMetadata(
                connection(), ids -> { throw new java.io.IOException("HTTP 503"); });
        assertEquals(1, repair.batchesFailed());
        assertEquals(1, repair.idsLeftUnrequested());
        assertEquals(0, repair.rowsWritten());
        assertEquals(1, count("SELECT count(*) FROM items WHERE item_id = 10 AND name = 'Kept name' AND icon_url IS NULL"));
    }

    @Test
    void interruptDuringRefreshPropagatesWithFlagSet() throws Exception {
        exec("INSERT INTO items (item_id, name) VALUES (10, 'x')");
        assertThrows(InterruptedException.class, () -> IconSync.repairItemIconMetadata(
                connection(), ids -> { throw new InterruptedException(); }));
        assertTrue(Thread.interrupted());
    }

    @Test
    void refreshClassifiesItemsWithoutOrWithRejectedIconAndUnreturnedIds() throws Exception {
        exec("INSERT INTO recipes (recipe_id, output_item_id) VALUES (900, 31)");
        exec("INSERT INTO recipes (recipe_id, output_item_id) VALUES (901, 32)");
        exec("INSERT INTO recipes (recipe_id, output_item_id) VALUES (902, 33)");
        exec("INSERT INTO recipes (recipe_id, output_item_id) VALUES (903, 34)");
        IconSync.MetadataRepair repair = IconSync.repairItemIconMetadata(connection(), recording("""
            [{"id":31,"name":"NoIcon"},
             {"id":32,"name":"Rejected","icon":"https://example.invalid/file/AABB/1.png"},
             {"id":32,"name":"Duplicate","icon":"%s"},
             {"id":33,"name":"Good","icon":"%s"},
             {"id":0,"name":"Unparsable"}]""".formatted(ICON, ICON)));
        assertEquals(4, repair.selected());
        assertEquals(1, repair.notReturnedUpstream(), "id 34 was not returned");
        assertEquals(1, repair.withoutIconSource());
        assertEquals(1, repair.rejectedIconSource());
        assertEquals(3, repair.rowsCreated());
        assertEquals(0, count("SELECT count(*) FROM items WHERE item_id = 34"), "nothing is fabricated for an unreturned id");
    }

    @Test
    void accountRepairLeavesMalformedOrFailedBatchesIncompleteAndReportsThem() throws Exception {
        Set<Integer> notArray = IconSync.repairMissingMetadata(connection(), Set.of(41), recording("{\"id\":41}"));
        assertEquals(Set.of(41), notArray);
        Set<Integer> unavailable = IconSync.repairMissingMetadata(connection(), Set.of(42),
                ids -> { throw new java.io.IOException("HTTP 503"); });
        assertEquals(Set.of(42), unavailable);
        assertEquals(0, count("SELECT count(*) FROM items"), "no row is written for a failed or malformed batch");
        assertEquals(Set.of(), IconSync.repairMissingMetadata(connection(), java.util.Arrays.asList(null, null), recording("[]")));
        assertEquals(List.of(), requests.stream().filter(r -> r.isEmpty()).toList());
    }

    @Test
    void accountRepairInterruptPropagatesWithFlagSet() throws Exception {
        assertThrows(InterruptedException.class, () -> IconSync.repairMissingMetadata(connection(), Set.of(43),
                ids -> { throw new InterruptedException(); }));
        assertTrue(Thread.interrupted());
    }

    @Test
    void liveEntryPointRepairsAccountItemsThroughTheConfiguredUpstream() throws Exception {
        IconSync.liveSource = recording("[{\"id\":44,\"name\":\"Forty-four\",\"icon\":\"" + ICON + "\"}]");
        IconSync.repairMissingMetadata(connection(), Set.of(44));
        assertEquals(List.of(List.of(44)), requests);
        assertEquals(1, count("SELECT count(*) FROM items WHERE item_id = 44 AND name = 'Forty-four'"));
    }

    @Test
    void forgeCompletionReportsMalformedFailedAndInterruptedBatches() throws Exception {
        assertEquals(Set.of(51), IconSync.completeMissingMetadata(Set.of(51), recording("{}")));
        assertEquals(Set.of(52), IconSync.completeMissingMetadata(Set.of(52), recording("null")));
        assertEquals(Set.of(53), IconSync.completeMissingMetadata(Set.of(53),
                ids -> { throw new java.io.IOException("HTTP 429"); }));
        assertEquals(0, count("SELECT count(*) FROM items"));
        assertThrows(InterruptedException.class, () -> IconSync.completeMissingMetadata(Set.of(54),
                ids -> { throw new InterruptedException(); }));
        assertTrue(Thread.interrupted());
    }

    @Test
    void liveForgeEntryPointUsesTheConfiguredUpstreamAndIgnoresNonPositiveIds() throws Exception {
        IconSync.liveSource = recording("[{\"id\":55,\"name\":\"Fifty-five\"}]");
        assertEquals(Set.of(), IconSync.completeMissingMetadata(java.util.Arrays.asList(55, -1, 0, null)));
        assertEquals(List.of(List.of(55)), requests);
    }

    @Test
    void requestedIdsByIdIgnoreUnrequestedDuplicateAndUnparsableEntries() throws Exception {
        IconSync.liveSource = recording("""
            [{"id":61,"name":"Wanted"},{"id":61,"name":"Again"},{"id":999,"name":"Unrequested"},{"id":-3,"name":"Bad"}]""");
        IconSync.syncItemMetadataByIds(Set.of(61));
        assertEquals(1, count("SELECT count(*) FROM items"));
        assertEquals(1, count("SELECT count(*) FROM items WHERE item_id = 61 AND name = 'Wanted'"));
    }

    @Test
    void failingUpstreamForRequestedIdsPropagatesAndWritesNothing() throws Exception {
        IconSync.liveSource = ids -> { throw new java.io.IOException("HTTP 500"); };
        assertThrows(java.io.IOException.class, () -> IconSync.syncItemMetadataByIds(Set.of(62)));
        assertEquals(0, count("SELECT count(*) FROM items"));
    }

    @Test
    void emptyIdListMakesNoRequestAndReturnsAnEmptyArray() throws Exception {
        JsonNode none = IconSync.fetchItemMetadata(List.of());
        assertTrue(none.isArray());
        assertEquals(0, none.size());
    }

    @Test
    void emptyMetadataBatchWritesNothing() throws Exception {
        IconSync.MetadataWrite write = IconSync.applyItemMetadata(connection(), List.of());
        assertEquals(0, write.rowsWritten());
        assertEquals(0, write.rowsCreated());
    }

    private Connection connection() throws Exception {
        Connection c = DriverManager.getConnection(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                EnvConfig.require("DATABASE_PASSWORD"));
        c.setSchema(schema);
        opened.add(c);
        return c;
    }
}
