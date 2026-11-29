package sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import model.AccountScope;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repo.BuildMetadataRepository.Refs;
import repo.Db;
import repo.EnvConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Failure and edge paths of {@link BuildMetadataRepair}. Expected behavior comes from the class
 * contract: only a complete, requested, de-duplicated answer is stored (a partial answer would
 * replace a complete row's facts with nulls), one failing namespace is skipped without stopping the
 * others, nothing is requested when nothing is referenced, and an unreadable reference store is
 * nonfatal. Disposable schema; no network.
 */
class BuildMetadataRepairEdgeTest {
    private static final ObjectMapper M = new ObjectMapper();
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-11-07T10:00:00Z"), ZoneOffset.UTC);

    private final String schema = "test_build_edge_" + UUID.randomUUID().toString().replace("-", "");
    private Connection admin;

    @BeforeEach
    void setUp() throws Exception {
        admin = DriverManager.getConnection(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                EnvConfig.require("DATABASE_PASSWORD"));
        try (Statement s = admin.createStatement()) { s.execute("CREATE SCHEMA " + schema); }
        admin.setSchema(schema);
        Flyway.configure().dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                EnvConfig.require("DATABASE_PASSWORD")).schemas(schema).defaultSchema(schema)
                .locations("classpath:db/migration").load().migrate();
        System.setProperty(Db.TEST_SCHEMA_PROPERTY, schema);
    }

    @AfterEach
    void tearDown() throws Exception {
        System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        try (Statement s = admin.createStatement()) { s.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); }
        admin.close();
    }

    private static final class Fake implements BuildMetadataRepair.Source {
        final List<String> calls = new ArrayList<>();
        final Map<String, String> bodies = new HashMap<>();
        final Set<String> failing = new TreeSet<>();
        public JsonNode fetch(String endpoint, List<String> ids) throws Exception {
            calls.add(endpoint + "?" + String.join(",", ids));
            if (failing.contains(endpoint)) throw new java.io.IOException("HTTP 503");
            return M.readTree(bodies.getOrDefault(endpoint, "[]"));
        }
    }

    private long count(String sql) throws Exception {
        try (var st = admin.createStatement(); ResultSet rs = st.executeQuery(sql)) { rs.next(); return rs.getLong(1); }
    }

    private static Refs refs(Set<Integer> specs, Set<Integer> traits, Set<Integer> skills, Set<Integer> pets,
                             Set<String> legends) {
        return new Refs(new TreeSet<>(specs), new TreeSet<>(traits), new TreeSet<>(skills), new TreeSet<>(pets),
                new TreeSet<>(legends));
    }

    @Test
    void nothingReferencedMeansNoUpstreamRequestAndNoRows() throws Exception {
        Fake source = new Fake();
        new BuildMetadataRepair(source, NOW).repair(Refs.empty());
        assertEquals(List.of(), source.calls);
        assertEquals(0, count("SELECT count(*) FROM build_specializations"));
    }

    @Test
    void unreadableReferenceStoreIsNonFatalAndRequestsNothing() throws Exception {
        System.setProperty(Db.TEST_SCHEMA_PROPERTY, "no_such_schema_" + UUID.randomUUID().toString().replace("-", ""));
        Fake source = new Fake();
        new BuildMetadataRepair(source, NOW).repairStored(AccountScope.of("10000000-0000-0000-0000-0000000000a1"));
        assertEquals(List.of(), source.calls, "a failing reference read must not turn into upstream calls");
    }

    @Test
    void onlyCompleteRequestedUniqueSpecializationsAreStored() throws Exception {
        Fake source = new Fake();
        source.bodies.put("specializations", """
            [{"id":1,"name":"Good","profession":"Ranger","elite":false,"minor_traits":[11],"major_traits":[12]},
             {"id":1,"name":"Duplicate of one","profession":"Ranger","elite":false,"minor_traits":[11],"major_traits":[12]},
             {"id":99,"name":"Unrequested","profession":"Ranger","elite":false,"minor_traits":[11],"major_traits":[12]},
             {"id":2,"name":"","profession":"Ranger","elite":false,"minor_traits":[11],"major_traits":[12]},
             {"id":3,"name":"NoProfession","elite":false,"minor_traits":[11],"major_traits":[12]},
             {"id":4,"name":"NoMinor","profession":"Ranger","elite":false,"major_traits":[12]},
             {"id":5,"name":"MinorNotArray","profession":"Ranger","elite":false,"minor_traits":"x","major_traits":[12]},
             {"id":6,"name":"NegativeTrait","profession":"Ranger","elite":false,"minor_traits":[-1],"major_traits":[12]},
             {"id":7,"name":"EliteNotBool","profession":"Ranger","elite":"yes","minor_traits":[11],"major_traits":[12]},
             {"id":0,"name":"ZeroId","profession":"Ranger","elite":false,"minor_traits":[11],"major_traits":[12]},
             {"name":"NoId","profession":"Ranger","elite":false,"minor_traits":[11],"major_traits":[12]}]""");
        new BuildMetadataRepair(source, NOW).repair(refs(Set.of(1, 2, 3, 4, 5, 6, 7), Set.of(), Set.of(), Set.of(), Set.of()));
        assertEquals(1, count("SELECT count(*) FROM build_specializations"));
        assertEquals(1, count("SELECT count(*) FROM build_specializations WHERE specialization_id = 1 AND name = 'Good'"));
    }

    @Test
    void onlyCompleteRequestedUniqueTraitsAreStored() throws Exception {
        Fake source = new Fake();
        source.bodies.put("traits", """
            [{"id":10,"name":"Good","specialization":1,"tier":0,"order":0,"slot":"Minor"},
             {"id":10,"name":"Dup","specialization":1,"tier":1,"order":1,"slot":"Major"},
             {"id":99,"name":"Unrequested","specialization":1,"tier":1,"order":0,"slot":"Minor"},
             {"id":11,"specialization":1,"tier":1,"order":0,"slot":"Minor"},
             {"id":12,"name":"NoSpec","tier":1,"order":0,"slot":"Minor"},
             {"id":13,"name":"NegTier","specialization":1,"tier":-1,"order":0,"slot":"Minor"},
             {"id":14,"name":"NoOrder","specialization":1,"tier":1,"slot":"Minor"},
             {"id":15,"name":"NoSlot","specialization":1,"tier":1,"order":0}]""");
        new BuildMetadataRepair(source, NOW).repair(refs(Set.of(), Set.of(10, 11, 12, 13, 14, 15), Set.of(), Set.of(), Set.of()));
        assertEquals(1, count("SELECT count(*) FROM build_traits"));
        assertEquals(1, count("SELECT count(*) FROM build_traits WHERE trait_id = 10 AND name = 'Good' AND tier = 0"));
    }

    @Test
    void onlyNamedRequestedUniqueSkillsPetsAndSwapLegendsAreStored() throws Exception {
        Fake source = new Fake();
        String named = """
            [{"id":5,"name":"Good"},{"id":5,"name":"Dup"},{"id":99,"name":"Unrequested"},
             {"id":6,"name":"  "},{"id":7},{"id":0,"name":"ZeroId"},{"id":"8","name":"TextId"}]""";
        source.bodies.put("skills", named);
        source.bodies.put("pets", named);
        source.bodies.put("legends", """
            [{"id":"LegendA","swap":40},{"id":"LegendA","swap":41},{"id":"LegendB"},
             {"id":"LegendC","swap":"x"},{"id":"Unrequested","swap":3},{"id":7,"swap":3}]""");
        new BuildMetadataRepair(source, NOW).repair(
                refs(Set.of(), Set.of(), Set.of(5, 6, 7, 8), Set.of(5, 6, 7, 8), Set.of("LegendA", "LegendB", "LegendC")));
        assertEquals(1, count("SELECT count(*) FROM build_skills"));
        assertEquals(1, count("SELECT count(*) FROM build_skills WHERE skill_id = 5 AND name = 'Good'"));
        assertEquals(1, count("SELECT count(*) FROM build_pets WHERE pet_id = 5 AND name = 'Good'"));
        assertEquals(1, count("SELECT count(*) FROM build_pets"));
        assertEquals(1, count("SELECT count(*) FROM build_legends"));
        assertEquals(1, count("SELECT count(*) FROM build_legends WHERE legend_id = 'LegendA' AND swap_skill_id = 40"));
    }

    @Test
    void oneFailingNamespaceIsSkippedAndTheOtherNamespacesAreStillRepaired() throws Exception {
        Fake source = new Fake();
        source.failing.add("traits");
        source.bodies.put("skills", "[{\"id\":5,\"name\":\"Skill5\"}]");
        source.bodies.put("pets", "[{\"id\":6,\"name\":\"Pet6\"}]");
        new BuildMetadataRepair(source, NOW).repair(refs(Set.of(), Set.of(10), Set.of(5), Set.of(6), Set.of()));
        assertTrue(source.calls.contains("traits?10"), source.calls.toString());
        assertEquals(0, count("SELECT count(*) FROM build_traits"));
        assertEquals(1, count("SELECT count(*) FROM build_skills WHERE skill_id = 5"));
        assertEquals(1, count("SELECT count(*) FROM build_pets WHERE pet_id = 6"));
    }

    @Test
    void alreadyStoredLegendIsNotRequestedAgain() throws Exception {
        try (Statement s = admin.createStatement()) {
            s.execute("INSERT INTO build_legends (legend_id, swap_skill_id, fetched_at) VALUES ('LegendA', 40, now())");
        }
        Fake source = new Fake();
        new BuildMetadataRepair(source, NOW).repair(refs(Set.of(), Set.of(), Set.of(), Set.of(), Set.of("LegendA")));
        assertEquals(List.of("skills?40"), source.calls,
                "no legends request; only the stored legend's swap skill is wanted");
    }
}
