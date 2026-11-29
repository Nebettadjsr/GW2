package sync;

import api.TaskDeadline;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repo.Db;
import repo.EnvConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Failure and edge paths of {@code ItemSync}, specified from its Javadoc: only HTTP 200 confirms an item and
 * only 404 confirms an absence; a payload that is malformed or answers the wrong id fails the run and
 * leaves the previous rows untouched; ids the lenient batch omits are reported, not invented. Isolated
 * schema, in-memory upstreams.
 */
class ItemSyncFailurePathsTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String schema = "test_item_fail_" + UUID.randomUUID().toString().replace("-", "");
    private Connection admin;

    @BeforeEach
    void setUp() throws Exception {
        admin = DriverManager.getConnection(EnvConfig.require("DATABASE_URL"),
                EnvConfig.require("DATABASE_USER"), EnvConfig.require("DATABASE_PASSWORD"));
        try (Statement st = admin.createStatement()) { st.execute("CREATE SCHEMA " + schema); }
        admin.setSchema(schema);
        Flyway.configure().dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                        EnvConfig.require("DATABASE_PASSWORD"))
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load().migrate();
        System.setProperty(Db.TEST_SCHEMA_PROPERTY, schema);
    }

    @AfterEach
    void tearDown() throws Exception {
        ItemSync.fetcher = api.Gw2ApiClient::getPublicArray;
        ItemSync.singleFetcher = url -> { throw new java.io.IOException("single item fetch not stubbed"); };
        System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        try (Statement st = admin.createStatement()) { st.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); }
        finally { admin.close(); }
    }

    private void exec(String sql) throws Exception { try (Statement st = admin.createStatement()) { st.execute(sql); } }

    private String scalar(String sql) throws Exception {
        try (Statement st = admin.createStatement(); ResultSet rs = st.executeQuery(sql)) { return rs.next() ? rs.getString(1) : null; }
    }

    private static JsonNode json(String s) {
        try { return JSON.readTree(s); } catch (Exception e) { throw new AssertionError(e); }
    }

    private static String item(int id, String name) {
        return "{\"id\":" + id + ",\"name\":\"" + name + "\",\"type\":\"Trophy\",\"rarity\":\"Basic\",\"vendor_value\":1}";
    }

    @Test
    void singleItemFromStatus_200IsTheItem_404IsConfirmedAbsence_everythingElseFails() throws Exception {
        assertEquals(5, ItemSync.singleItemFromStatus(200, "u", item(5, "N")).get("id").asInt());
        assertNull(ItemSync.singleItemFromStatus(404, "u", "ignored"));
        for (int status : new int[]{201, 204, 301, 400, 403, 429, 500, 503}) {
            var ex = assertThrows(IllegalStateException.class, () -> ItemSync.singleItemFromStatus(status, "u", "[]"));
            assertTrue(ex.getMessage().contains("HTTP " + status));
        }
    }

    @Test
    void lenientSync_withNoUsableIdsDoesNotCallUpstream() throws Exception {
        ItemSync.fetcher = url -> { throw new AssertionError("no upstream call expected: " + url); };
        assertTrue(ItemSync.syncItemsLenient(null).isEmpty());
        assertTrue(ItemSync.syncItemsLenient(Set.of()).isEmpty());
        assertTrue(ItemSync.syncItemsLenient(Set.of(0, -4)).isEmpty(), "ids that are not positive are never requested");
        ItemSync.syncItemsByIds(Set.of());
        assertEquals("0", scalar("SELECT count(*) FROM items"));
    }

    @Test
    void lenientSync_storesAnsweredItemsSkipsUnparseableEntriesAndReportsOmittedIds() throws Exception {
        ItemSync.fetcher = url -> json("[" + item(1, "One") + ",{\"id\":0,\"name\":\"bad\"},null]");
        Set<Integer> omitted = ItemSync.syncItemsLenient(Set.of(1, 2, 3));
        assertEquals(Set.of(2, 3), omitted);
        assertEquals("One", scalar("SELECT name FROM items WHERE item_id = 1"));
        assertEquals("1", scalar("SELECT count(*) FROM items"));
    }

    @Test
    void lenientSync_upstreamFailureKeepsThePreviousRow() throws Exception {
        ItemSync.fetcher = url -> json("[" + item(1, "Old") + "]");
        ItemSync.syncItemsByIds(Set.of(1));
        ItemSync.fetcher = url -> { throw new java.io.IOException("HTTP 503"); };
        assertThrows(java.io.IOException.class, () -> ItemSync.syncItemsByIds(Set.of(1)));
        assertEquals("Old", scalar("SELECT name FROM items WHERE item_id = 1"));
    }

    @Test
    void lenientSync_databaseFailureRollsTheBatchBack() throws Exception {
        exec("CREATE FUNCTION fail_item() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'boom'; END $$");
        exec("CREATE TRIGGER fail_item_trg BEFORE INSERT ON items FOR EACH ROW EXECUTE FUNCTION fail_item()");
        ItemSync.fetcher = url -> json("[" + item(1, "One") + "]");
        assertThrows(java.sql.SQLException.class, () -> ItemSync.syncItemsByIds(Set.of(1)));
        assertEquals("0", scalar("SELECT count(*) FROM items"));
    }

    @Test
    void confirmingAbsence_a200ForAnotherIdFailsTheRunAndCommitsNothingOfThatBatch() throws Exception {
        ItemSync.fetcher = url -> json("[" + item(1, "One") + "]");
        ItemSync.singleFetcher = url -> json(item(5, "Other"));
        assertThrows(IllegalStateException.class,
                () -> ItemSync.syncItemsConfirmingAbsence(List.of(1, 2), TaskDeadline.NONE));
        assertEquals("0", scalar("SELECT count(*) FROM items"), "item 1 of the failed batch is not published");
    }

    @Test
    void confirmingAbsence_404IsReturnedAndA200IsStored() throws Exception {
        ItemSync.fetcher = url -> json("[" + item(1, "One") + "]");
        ItemSync.singleFetcher = url -> url.endsWith("/2") ? json(item(2, "Two")) : null;
        Set<Integer> absent = ItemSync.syncItemsConfirmingAbsence(List.of(1, 2, 3), TaskDeadline.NONE);
        assertEquals(Set.of(3), absent);
        assertEquals("2", scalar("SELECT count(*) FROM items"));
    }

    @Test
    void strictSync_emptyIdListIsANoOpAndAnOmittedIdFails() throws Exception {
        ItemSync.fetcher = url -> { throw new AssertionError("no upstream call expected"); };
        ItemSync.syncItemsStrict(List.of(), TaskDeadline.NONE);
        ItemSync.fetcher = url -> json("[" + item(1, "One") + "]");
        assertThrows(IllegalStateException.class, () -> ItemSync.syncItemsStrict(List.of(1, 2), TaskDeadline.NONE));
        assertEquals("0", scalar("SELECT count(*) FROM items"));
    }

    @Test
    void fullSync_failingCleanupKeepsEveryExistingRow() throws Exception {
        exec("INSERT INTO items (item_id, name, type, rarity, vendor_value, fetched_at) "
                + "VALUES (9, 'Stale', 'Trophy', 'Basic', 0, now())");
        exec("CREATE FUNCTION fail_del() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'boom'; END $$");
        exec("CREATE TRIGGER fail_del_trg BEFORE DELETE ON items FOR EACH ROW EXECUTE FUNCTION fail_del()");
        ItemSync.fetcher = url -> url.endsWith("/v2/items") ? json("[1]") : json("[" + item(1, "One") + "]");
        assertThrows(java.sql.SQLException.class, () -> ItemSync.syncAllItemsFull(TaskDeadline.NONE));
        assertEquals("Stale", scalar("SELECT name FROM items WHERE item_id = 9"), "the absent row is not half-deleted");
    }

    @Test
    void resolveMissing_emptyOrNullIsANoOp() throws Exception {
        ItemSync.singleFetcher = url -> { throw new AssertionError("no upstream call expected"); };
        assertTrue(ItemSync.resolveMissingItems(null).isEmpty());
        assertTrue(ItemSync.resolveMissingItems(Set.of()).isEmpty());
    }

    @Test
    void resolveMissing_404IsAbsentAnd200IsStored() throws Exception {
        ItemSync.singleFetcher = url -> url.endsWith("/7") ? json(item(7, "Seven")) : null;
        Set<Integer> absent = ItemSync.resolveMissingItems(List.of(7, 8));
        assertEquals(Set.of(8), absent);
        assertEquals("Seven", scalar("SELECT name FROM items WHERE item_id = 7"));
        assertNull(scalar("SELECT name FROM items WHERE item_id = 8"));
    }

    @Test
    void resolveMissing_malformedRecordWrongIdOrOutageFailsAndStoresNothing() throws Exception {
        ItemSync.singleFetcher = url -> json("{\"id\":7,\"name\":5}");
        assertThrows(IllegalStateException.class, () -> ItemSync.resolveMissingItems(List.of(7)));
        ItemSync.singleFetcher = url -> json(item(8, "Other"));
        assertThrows(IllegalStateException.class, () -> ItemSync.resolveMissingItems(List.of(7)));
        ItemSync.singleFetcher = url -> { throw new IllegalStateException("HTTP 500"); };
        assertThrows(IllegalStateException.class, () -> ItemSync.resolveMissingItems(List.of(7)));
        assertEquals("0", scalar("SELECT count(*) FROM items"));
    }

    @Test
    void resolveMissing_databaseFailureRollsBackTheItem() throws Exception {
        exec("CREATE FUNCTION fail_item2() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'boom'; END $$");
        exec("CREATE TRIGGER fail_item2_trg BEFORE INSERT ON items FOR EACH ROW EXECUTE FUNCTION fail_item2()");
        ItemSync.singleFetcher = url -> json(item(7, "Seven"));
        assertThrows(java.sql.SQLException.class, () -> ItemSync.resolveMissingItems(List.of(7)));
        assertEquals("0", scalar("SELECT count(*) FROM items"));
    }
}
