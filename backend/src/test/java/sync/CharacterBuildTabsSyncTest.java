package sync;

import application.CharacterBuildTabsService;
import application.access.AccountContext;
import domain.access.AccountGrant;
import com.fasterxml.jackson.databind.ObjectMapper;
import model.AccountScope;
import model.CharacterInfo;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repo.AccountSyncStateRepository;
import repo.CharacterBuildTabsRepository;
import repo.Db;
import repo.EnvConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Disposable production-migration schema; no GW2 or item-metadata network access. */
class CharacterBuildTabsSyncTest {
    private static final String A_ID = "10000000-0000-0000-0000-0000000000a1";
    private static final String B_ID = "10000000-0000-0000-0000-0000000000b2";
    private static final AccountScope A = AccountScope.of(A_ID);
    private static final AccountScope B = AccountScope.of(B_ID);
    private static final ObjectMapper M = new ObjectMapper();
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-11-07T10:00:00Z"), ZoneOffset.UTC);

    private final String schema = "test_build_tabs_" + UUID.randomUUID().toString().replace("-", "");
    private Connection admin;

    @BeforeEach
    void setUp() throws Exception {
        admin = connect();
        try (Statement s = admin.createStatement()) { s.execute("CREATE SCHEMA " + schema); }
        admin.setSchema(schema);
        Flyway.configure().dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                EnvConfig.require("DATABASE_PASSWORD")).schemas(schema).defaultSchema(schema)
                .locations("classpath:db/migration").load().migrate();
        System.setProperty(Db.TEST_SCHEMA_PROPERTY, schema);
        model.BuildTabsFocus.clear();
    }

    @AfterEach
    void tearDown() throws Exception {
        System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        try (Statement s = admin.createStatement()) { s.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); }
        admin.close();
    }

    private static Connection connect() throws Exception {
        return DriverManager.getConnection(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                EnvConfig.require("DATABASE_PASSWORD"));
    }

    private void publishRoster(AccountScope scope, String... names) throws Exception {
        publishRoster(scope, NOW, names);
    }

    /** A later roster publication, as in production: it completes after the build rows already stored. */
    private void republishRoster(AccountScope scope, String... names) throws Exception {
        publishRoster(scope, Clock.fixed(Instant.now(), ZoneOffset.UTC), names);
    }

    private void publishRoster(AccountScope scope, Clock clock, String... names) throws Exception {
        List<CharacterSync.CharPayload> payloads = new ArrayList<>();
        for (String n : names) {
            payloads.add(new CharacterSync.CharPayload(new CharacterInfo(n, "Engineer", "Norn", "Male", 80, null),
                    List.of(), List.of(), List.of(new model.CharacterItemRow("BAG", 0, 0, null, 100, 2, null, null))));
        }
        try (Connection c = connect()) {
            c.setSchema(schema);
            CharacterSync.publishRoster(c, scope, payloads, clock);
        }
    }

    private static final String SK = "{\"heal\":1,\"utilities\":[2,null,4],\"elite\":5}";
    private static String tab(int n, boolean active, String extra) {
        return "{\"tab\":" + n + ",\"is_active\":" + active + ",\"build\":{\"name\":\"T" + n + "\",\"profession\":\"Ranger\","
                + "\"specializations\":[{\"id\":7,\"traits\":[1,null,3]},{\"id\":null,\"traits\":[null,null,null]},{\"id\":9,\"traits\":[null,null,null]}],"
                + "\"skills\":" + SK + ",\"aquatic_skills\":" + SK + extra + "}}";
    }
    private static final String TABS = "[" + tab(2, false, "") + "," + tab(1, true,
            ",\"pets\":{\"terrestrial\":[11,null],\"aquatic\":[null,null]}") + "]";

    private AccountSync.AuthFetcher fetcher(String accountId, List<String> urls, Map<String, String> bodies) {
        return url -> {
            urls.add(url);
            if (url.endsWith("/v2/account")) return M.readTree("{\"id\":\"" + accountId + "\"}");
            for (var e : bodies.entrySet()) if (url.contains(e.getKey())) return M.readTree(e.getValue());
            throw new IllegalStateException("unexpected " + url);
        };
    }

    private long count(String sql, Object... args) throws Exception {
        try (var ps = admin.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            try (ResultSet rs = ps.executeQuery()) { rs.next(); return rs.getLong(1); }
        }
    }

    private long generation(AccountScope s, String source) throws Exception {
        try (Connection c = connect()) {
            c.setSchema(schema);
            return new repo.AccountSourceStateRepository().read(c, s, source).map(x -> x.generation()).orElse(0L);
        }
    }

    private CharacterBuildTabsService service(Duration maxAge) {
        return new CharacterBuildTabsService(null, new CharacterBuildTabsRepository(), () -> {
            try {
                Connection c = connect();
                c.setSchema(schema);
                return c;
            } catch (java.sql.SQLException e) {
                throw e;
            } catch (Exception e) {
                throw new java.sql.SQLException(e);
            }
        }, Clock.systemUTC(), maxAge);
    }

    private static AccountContext ctx(String id, AccountGrant... grants) {
        return new AccountContext(id, EnumSet.copyOf(List.of(grants)), Set.of(), "ctx", Instant.now().plusSeconds(60));
    }

    private static final AccountGrant[] ALL = {AccountGrant.ACCOUNT, AccountGrant.CHARACTERS,
            AccountGrant.INVENTORIES, AccountGrant.BUILDS};

    @Test
    void requestUsesEncodedNameTabsAllAndPinnedSchema() {
        assertEquals("https://api.guildwars2.com/v2/characters/Scribe%20Ana%2F%C3%A9/buildtabs"
                + "?tabs=all&v=2025-08-29T01:00:00.000Z", CharacterBuildTabsSync.url("Scribe Ana/é"));
    }

    @Test
    void missingParentRejectsBeforeAnyFetch() throws Exception {
        List<String> urls = new ArrayList<>();
        assertThrows(CharacterBuildTabsSync.PrerequisiteUnavailableException.class,
                () -> CharacterBuildTabsSync.sync(A, fetcher(A_ID, urls, Map.of())));
        assertTrue(urls.stream().noneMatch(u -> u.contains("buildtabs")));
        assertEquals(0, count("SELECT count(*) FROM account_source_state"));
    }

    @Test
    void publishesOrderedTabsAndReadsThemBackWithoutTouchingCharacters() throws Exception {
        publishRoster(A, "Ana", "Bo");
        long parentGen = generation(A, "CHARACTERS");
        long itemsBefore = count("SELECT coalesce(sum(count),0) FROM character_items");
        Map<String, String> bodies = new LinkedHashMap<>();
        bodies.put("/characters/Ana/buildtabs", TABS);
        bodies.put("/characters/Bo/buildtabs", "[]");
        List<String> urls = new ArrayList<>();
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, urls, bodies));
        assertTrue(urls.contains("https://api.guildwars2.com/v2/characters/Ana/buildtabs?tabs=all&v=2025-08-29T01:00:00.000Z"));
        assertEquals(parentGen, generation(A, "CHARACTERS"));
        assertEquals(1, generation(A, "CHARACTER_BUILD_TABS"));
        assertEquals(itemsBefore, count("SELECT coalesce(sum(count),0) FROM character_items"));

        var r = service(Duration.ofHours(1)).read(ctx(A_ID, ALL), A, "Ana");
        assertEquals(CharacterBuildTabsService.State.AVAILABLE, r.state());
        assertEquals(parentGen, r.coveredParentGeneration());
        assertEquals(List.of(1, 2), r.tabs().stream().map(t -> t.number()).toList());
        var t1 = r.tabs().get(0);
        assertTrue(t1.active());
        assertEquals("Ranger", t1.profession());
        assertEquals(3, t1.specializations().size());
        assertNull(t1.specializations().get(1).id());
        assertEquals(Arrays.asList(null, null, null), t1.specializations().get(1).traits(), "documented empty object survives parse->DB->GET");
        assertEquals(Arrays.asList(1, null, 3), t1.specializations().get(0).traits());
        assertEquals(Arrays.asList(2, null, 4), t1.skills().utilities());
        assertEquals(Arrays.asList(11, null), t1.pets());
        assertEquals(Arrays.asList(null, null), t1.aquaticPets());
        assertNull(t1.legends());
        assertNull(r.tabs().get(1).pets());
        assertEquals(List.of(), service(Duration.ofHours(1)).read(ctx(A_ID, ALL), A, "Bo").tabs(), "valid empty tabs");
    }

    @Test
    void observedOmittedLandEliteMultiCharacterPublishesSqlNullAndLaterBadCharacterKeepsLastGood() throws Exception {
        publishRoster(A, "Ana", "Bo");
        String omitted = tab(3, false, "").replace("\"skills\":" + SK, "\"skills\":{\"heal\":1,\"utilities\":[2,null,4]}");
        String ana = "[" + omitted + "," + tab(1, true, "") + "]";
        Map<String, String> bodies = new LinkedHashMap<>();
        bodies.put("/characters/Ana/buildtabs", ana);
        bodies.put("/characters/Bo/buildtabs", "[" + tab(1, true, "") + "]");
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), bodies));
        assertEquals(1, generation(A, "CHARACTER_BUILD_TABS"));
        assertEquals(1, count("SELECT count(*) FROM character_build_tabs WHERE land_elite IS NULL AND aquatic_elite = 5"));
        assertEquals(3, count("SELECT count(*) FROM character_build_tabs WHERE aquatic_elite = 5"));
        assertEquals(2, count("SELECT count(*) FROM character_build_tabs WHERE land_elite = 5 AND is_active"));
        long rows = count("SELECT count(*) FROM character_build_tabs");
        String missingHeal = "[" + tab(1, true, "").replace("\"skills\":" + SK, "\"skills\":{\"utilities\":[2,null,4]}") + "]";
        bodies.put("/characters/Bo/buildtabs", missingHeal);
        assertThrows(IllegalStateException.class, () -> CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), bodies)));
        assertEquals(rows, count("SELECT count(*) FROM character_build_tabs"));
        assertEquals(1, count("SELECT count(*) FROM character_build_tabs WHERE land_elite IS NULL"));
        assertEquals(1, generation(A, "CHARACTER_BUILD_TABS"));
    }

    @Test
    void emptyRosterPublishesSuccessfully() throws Exception {
        publishRoster(A);
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), Map.of()));
        assertEquals(1, generation(A, "CHARACTER_BUILD_TABS"));
        assertEquals(0, count("SELECT count(*) FROM character_build_tabs"));
    }

    @Test
    void malformedResponseKeepsLastGoodPublication() throws Exception {
        publishRoster(A, "Ana");
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), Map.of("/characters/Ana/", TABS)));
        long tabs = count("SELECT count(*) FROM character_build_tabs");
        assertThrows(IllegalStateException.class, () -> CharacterBuildTabsSync.sync(A,
                fetcher(A_ID, new ArrayList<>(), Map.of("/characters/Ana/", "[" + tab(1, false, "") + "]"))));
        assertEquals(tabs, count("SELECT count(*) FROM character_build_tabs"));
        assertEquals(1, generation(A, "CHARACTER_BUILD_TABS"));
    }

    @Test
    void sqlFailureAfterValidWritesRollsBackRowsMarkerAndCoverageTogether() throws Exception {
        publishRoster(A, "Ana");
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), Map.of("/characters/Ana/", TABS)));
        long tabs = count("SELECT count(*) FROM character_build_tabs");
        long specs = count("SELECT count(*) FROM character_build_tab_specializations");
        try (Statement s = admin.createStatement()) {
            // rows insert fine, the coverage upsert (last write) then fails
            s.execute("ALTER TABLE character_build_coverage ADD CONSTRAINT boom CHECK (parent_generation < 0) NOT VALID");
        }
        assertThrows(Exception.class, () -> CharacterBuildTabsSync.sync(A,
                fetcher(A_ID, new ArrayList<>(), Map.of("/characters/Ana/", "[" + tab(1, true, "") + "]"))));
        assertEquals(tabs, count("SELECT count(*) FROM character_build_tabs"));
        assertEquals(specs, count("SELECT count(*) FROM character_build_tab_specializations"));
        assertEquals(1, generation(A, "CHARACTER_BUILD_TABS"));
    }

    @Test
    void parentGenerationChangeDuringFetchPublishesNothing() throws Exception {
        publishRoster(A, "Ana");
        var capture = new CharacterBuildTabsSync.Capture(generation(A, "CHARACTERS"), List.of("Ana"));
        publishRoster(A, "Ana");
        try (Connection c = connect()) {
            c.setSchema(schema);
            assertThrows(CharacterBuildTabsSync.ParentChangedException.class,
                    () -> CharacterBuildTabsSync.publish(c, A, capture, Map.of("Ana", List.of()), NOW));
        }
        assertEquals(0, generation(A, "CHARACTER_BUILD_TABS"));
        assertEquals(0, count("SELECT count(*) FROM character_build_coverage"));
    }

    @Test
    void readDistinguishesMissingIncompatibleStaleGrantsAndNotFound() throws Exception {
        var svc = service(Duration.ofHours(1));
        assertEquals("PARENT_NOT_PUBLISHED", svc.read(ctx(A_ID, ALL), A, "Ana").reason());
        publishRoster(A, "Ana");
        assertEquals("COVERAGE_NOT_PUBLISHED", svc.read(ctx(A_ID, ALL), A, "Ana").reason());
        assertEquals(CharacterBuildTabsService.State.NOT_FOUND, svc.read(ctx(A_ID, ALL), A, "Nobody").state());
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), Map.of("/characters/Ana/", TABS)));
        assertEquals(CharacterBuildTabsService.State.AVAILABLE, svc.read(ctx(A_ID, ALL), A, "Ana").state());
        assertEquals("BUILD_TABS_SOURCE_EXPIRED", service(Duration.ofSeconds(-1)).read(ctx(A_ID, ALL), A, "Ana").reason());
        assertEquals("BUILD_TABS_GRANT_REQUIRED", svc.read(ctx(A_ID, AccountGrant.ACCOUNT, AccountGrant.CHARACTERS,
                AccountGrant.INVENTORIES), A, "Ana").reason());
        assertEquals("PARENT_GRANT_REQUIRED", svc.read(ctx(A_ID, AccountGrant.ACCOUNT, AccountGrant.CHARACTERS,
                AccountGrant.BUILDS), A, "Ana").reason());
        republishRoster(A, "Ana");
        var r = svc.read(ctx(A_ID, ALL), A, "Ana");
        // Owner 2026-12-03: a stored build is shown at once, even when the roster generation moved on.
        assertEquals(CharacterBuildTabsService.State.STALE, r.state());
        assertEquals("BUILD_TABS_PARENT_CHANGED", r.reason());
        assertNotNull(r.tabs());
    }

    @Test
    void incompatibleCoverageWithoutAStoredBuildForTheCharacterStaysPendingNotEmpty() throws Exception {
        publishRoster(A, "Ana", "Bo");
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), Map.of("/characters/Ana/", TABS, "/characters/Bo/", "[]")));
        republishRoster(A, "Ana", "Bo");
        var r = service(Duration.ofHours(1)).read(ctx(A_ID, ALL), A, "Bo");
        assertEquals("COVERAGE_INCOMPATIBLE", r.reason());
        assertNull(r.tabs(), "no stored build: never read as []");
    }

    @Test
    void shownCharacterIsFetchedAndPublishedBeforeTheRest() throws Exception {
        publishRoster(A, "Ana", "Bo", "Cy");
        model.BuildTabsFocus.clear();
        var svc = service(Duration.ofHours(1));
        assertEquals("COVERAGE_NOT_PUBLISHED", svc.read(ctx(A_ID, ALL), A, "Cy").reason(), "records Cy as shown");
        List<String> urls = new ArrayList<>();
        List<String> readableAfterFirst = new ArrayList<>();
        var f = fetcher(A_ID, urls, Map.of("/characters/Cy/", TABS, "/characters/Ana/", TABS, "/characters/Bo/", TABS));
        AccountSync.AuthFetcher watching = url -> {
            if (url.contains("/characters/Ana/") || url.contains("/characters/Bo/")) {
                // The shown character is already readable while the others are still being fetched.
                var r = svc.read(ctx(A_ID, ALL), A, "Cy");
                readableAfterFirst.add(r.state() + ":" + (r.tabs() == null ? 0 : r.tabs().size()));
            }
            return f.get(url);
        };
        CharacterBuildTabsSync.sync(A, watching);
        var characterUrls = urls.stream().filter(u -> u.contains("/characters/")).toList();
        assertTrue(characterUrls.get(0).contains("/characters/Cy/"), "shown character first: " + characterUrls);
        assertEquals(List.of("AVAILABLE:2", "AVAILABLE:2"), readableAfterFirst);
        assertEquals(6, count("SELECT count(*) FROM character_build_tabs"), "final publication covers every character");
        assertEquals(1, generation(A, "CHARACTER_BUILD_TABS"), "the early publication never advances the marker");
    }

    @Test
    void earlyPublicationKeepsOtherCharactersOldRowsStaleDuringAndAfterAFailedRefresh() throws Exception {
        publishRoster(A, "Ana", "Bo");
        var all = Map.of("/characters/Ana/", TABS, "/characters/Bo/", TABS);
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), all));
        republishRoster(A, "Ana", "Bo");
        long parentGen = generation(A, "CHARACTERS");
        long coveredBefore = count("SELECT parent_generation FROM character_build_coverage");
        assertTrue(coveredBefore < parentGen);
        long markerBefore = generation(A, "CHARACTER_BUILD_TABS");
        var svc = service(Duration.ofHours(1));
        assertEquals("BUILD_TABS_PARENT_CHANGED", svc.read(ctx(A_ID, ALL), A, "Bo").reason());
        model.BuildTabsFocus.shown(A, "Ana");
        List<String> during = new ArrayList<>();
        var f = fetcher(A_ID, new ArrayList<>(), all);
        AccountSync.AuthFetcher failing = url -> {
            if (url.contains("/characters/Bo/")) {
                during.add(svc.read(ctx(A_ID, ALL), A, "Bo").reason());
                during.add(svc.read(ctx(A_ID, ALL), A, "Ana").state().name());
                throw new IllegalStateException("later fetch fails");
            }
            return f.get(url);
        };
        assertThrows(IllegalStateException.class, () -> CharacterBuildTabsSync.sync(A, failing));
        assertEquals(List.of("BUILD_TABS_PARENT_CHANGED", "AVAILABLE"), during,
                "Bo stays stale while Ana (published early) is current");
        assertEquals(coveredBefore, count("SELECT parent_generation FROM character_build_coverage"),
                "coverage stays behind the roster, so activeTraits' coverage join excludes every old row");
        assertEquals(markerBefore, generation(A, "CHARACTER_BUILD_TABS"));
        assertEquals("BUILD_TABS_PARENT_CHANGED", svc.read(ctx(A_ID, ALL), A, "Bo").reason(), "still stale after the failure");
    }

    @Test
    void firstPublicationHookRunsOnceAfterTheShownCharacterOnly() throws Exception {
        publishRoster(A, "Ana", "Bo");
        model.BuildTabsFocus.clear();
        model.BuildTabsFocus.shown(A, "Bo");
        int[] hook = new int[1];
        long[] tabsAtHook = new long[1];
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), Map.of("/characters/Ana/", TABS, "/characters/Bo/", TABS)),
                () -> { hook[0]++; tabsAtHook[0] = count("SELECT count(*) FROM character_build_tabs"); });
        assertEquals(1, hook[0]);
        assertEquals(2, tabsAtHook[0], "only the shown character was published at that point");
        // No hint or a single character: no early publication.
        model.BuildTabsFocus.clear();
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), Map.of("/characters/Ana/", TABS, "/characters/Bo/", TABS)),
                () -> hook[0]++);
        assertEquals(1, hook[0]);
    }

    @Test
    void firstFailureIsUnavailableUnlessRetryingAndLastGoodSurvivesLaterFailure() throws Exception {
        publishRoster(A, "Ana");
        boolean[] flags = new boolean[2];
        var status = new application.CharacterRosterService.RefreshStatus() {
            public boolean isRefreshing(AccountScope s, String src) { return flags[0]; }
            public boolean lastRefreshFailed(AccountScope s, String src) { return flags[1]; }
        };
        var svc = new CharacterBuildTabsService(status, new CharacterBuildTabsRepository(), () -> {
            try { Connection c = connect(); c.setSchema(schema); return c; }
            catch (java.sql.SQLException e) { throw e; } catch (Exception e) { throw new java.sql.SQLException(e); }
        }, Clock.systemUTC(), Duration.ofHours(1));
        flags[1] = true;
        var failed = svc.read(ctx(A_ID, ALL), A, "Ana");
        assertEquals(CharacterBuildTabsService.State.UNAVAILABLE, failed.state());
        assertNull(failed.tabs());
        flags[0] = true;
        assertEquals("REFRESH_IN_PROGRESS", svc.read(ctx(A_ID, ALL), A, "Ana").reason());
        flags[0] = false;
        flags[1] = false;
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), Map.of("/characters/Ana/", TABS)));
        flags[1] = true;
        var stale = svc.read(ctx(A_ID, ALL), A, "Ana");
        assertEquals(CharacterBuildTabsService.State.STALE, stale.state());
        assertEquals(2, stale.tabs().size());
    }

    @Test
    void accountsWithTheSameCharacterNameStayIsolated() throws Exception {
        publishRoster(A, "Same");
        publishRoster(B, "Same");
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), Map.of("/characters/Same/", TABS)));
        CharacterBuildTabsSync.sync(B, fetcher(B_ID, new ArrayList<>(), Map.of("/characters/Same/", "[]")));
        assertEquals(2, count("SELECT count(*) FROM character_build_tabs WHERE account_id = ?::uuid", A_ID));
        assertEquals(0, count("SELECT count(*) FROM character_build_tabs WHERE account_id = ?::uuid", B_ID));
        assertEquals(2, service(Duration.ofHours(1)).read(ctx(A_ID, ALL), A, "Same").tabs().size());
        assertEquals(0, service(Duration.ofHours(1)).read(ctx(B_ID, ALL), B, "Same").tabs().size());
    }

    @Test
    void specializationShapeCheckRejectsNullIdWithSelectedTraitsAndAcceptsDocumentedEmptyObject() throws Exception {
        publishRoster(A, "Chk");
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), Map.of("/characters/Chk/", TABS)));
        try (var st = admin.createStatement()) {
            st.execute("DELETE FROM character_build_tab_specializations WHERE tab_number = 1 AND position = 2");
        }
        assertTrue(insertSpec(2, "NULL", "ARRAY[NULL,NULL,NULL]::int[]"), "documented unselected object");
        for (String bad : new String[] {"NULL|ARRAY[1,NULL,NULL]::int[]", "NULL|NULL", "NULL|ARRAY[NULL,NULL]::int[]",
                "0|ARRAY[NULL,NULL,NULL]::int[]", "5|ARRAY[1,2]::int[]", "5|NULL"}) {
            String[] parts = bad.split("\\|");
            try (var st = admin.createStatement()) {
                st.execute("DELETE FROM character_build_tab_specializations WHERE tab_number = 1 AND position = 2");
            }
            assertFalse(insertSpec(2, parts[0], parts[1]), "CHECK must reject " + bad);
        }
    }

    private boolean insertSpec(int position, String id, String traits) throws Exception {
        try (var st = admin.createStatement()) {
            st.executeUpdate("""
                INSERT INTO character_build_tab_specializations
                  (account_id, character_id, tab_number, position, specialization_id, traits)
                SELECT account_id, character_id, 1, %d, %s, %s FROM character_build_tabs WHERE tab_number = 1"""
                    .formatted(position, id, traits));
            return true;
        } catch (java.sql.SQLException e) {
            return false;
        }
    }

    /** Declared fixture + actual relation/index bytes + cold/warm SELECT timings (informational). */
    @Test
    void reportsFixtureRowsRelationBytesAndColdWarmSelectTimings() throws Exception {
        publishRoster(A, "Meas");
        CharacterBuildTabsSync.sync(A, fetcher(A_ID, new ArrayList<>(), Map.of("/characters/Meas/", TABS)));
        StringBuilder sb = new StringBuilder("CHAR-BUILD-STORAGE-REPORT fixture=1 account/1 character/2 tabs/6 specializations");
        for (String rel : new String[] {"character_build_tabs", "character_build_tabs_pkey", "uq_character_build_tabs_active",
                "character_build_tab_specializations", "character_build_tab_specializations_pkey", "character_build_coverage"}) {
            sb.append(' ').append(rel).append("Bytes=").append(count("SELECT pg_relation_size(?::regclass)", schema + "." + rel));
        }
        var repo = new CharacterBuildTabsRepository();
        long[] ns = new long[6];
        for (int i = 0; i < ns.length; i++) {
            try (Connection c = connect()) {
                c.setSchema(schema);
                long t = System.nanoTime();
                repo.load(c, A, "Meas");
                ns[i] = System.nanoTime() - t;
            }
        }
        sb.append(" firstLoadMicros(cold: new connection, first statement execution in this test JVM/schema)=").append(ns[0] / 1000)
          .append(" repeatedLoadMicros(warm: new connection, plan/cache reuse not controlled)=");
        for (int i = 1; i < ns.length; i++) sb.append(ns[i] / 1000).append(i < ns.length - 1 ? "," : "");
        System.out.println(sb);
        assertEquals(2, count("SELECT count(*) FROM character_build_tabs"));
        assertEquals(6, count("SELECT count(*) FROM character_build_tab_specializations"));
    }
}
