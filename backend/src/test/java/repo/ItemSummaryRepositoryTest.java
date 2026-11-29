package repo;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Item header facts. Expected behavior comes from the class Javadoc and the stored-projection contract
 * ({@code EquipmentDetailsParser.completeSummary}): non-equipment items only carry type/rarity/binding,
 * equipment needs a complete current-format projection, and an unresolvable stat name makes the summary
 * incomplete (so the background repair refetches it) instead of showing a wrong prefix.
 */
class ItemSummaryRepositoryTest {

    private final String schema = "test_itemsummary_" + UUID.randomUUID().toString().replace("-", "");
    private Connection con;

    @BeforeEach
    void setUp() throws Exception {
        con = DriverManager.getConnection(EnvConfig.require("DATABASE_URL"),
                EnvConfig.require("DATABASE_USER"), EnvConfig.require("DATABASE_PASSWORD"));
        try (Statement st = con.createStatement()) {
            st.execute("CREATE SCHEMA " + schema);
        }
        Flyway.configure().dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                        EnvConfig.require("DATABASE_PASSWORD"))
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load().migrate();
        con.setSchema(schema);
        System.setProperty(Db.TEST_SCHEMA_PROPERTY, schema);
    }

    @AfterEach
    void tearDown() throws Exception {
        System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        try (Statement st = con.createStatement()) {
            st.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        } finally {
            con.close();
        }
    }

    private void item(int id, String type, String subtype, String rarity) throws Exception {
        try (PreparedStatement ps = con.prepareStatement(
                "INSERT INTO items (item_id, type, subtype, rarity) VALUES (?, ?, ?, ?)")) {
            ps.setInt(1, id);
            ps.setString(2, type);
            ps.setString(3, subtype);
            ps.setString(4, rarity);
            ps.executeUpdate();
        }
    }

    private void details(int id, String json) throws Exception {
        try (PreparedStatement ps = con.prepareStatement(
                "INSERT INTO equipment_item_details (item_id, details, fetched_at) VALUES (?, ?::jsonb, now())")) {
            ps.setInt(1, id);
            ps.setString(2, json);
            ps.executeUpdate();
        }
    }

    private void stat(int id, String name) throws Exception {
        try (PreparedStatement ps = con.prepareStatement(
                "INSERT INTO equipment_item_stats (stat_id, attributes, fetched_at) VALUES (?, ?::jsonb, now())")) {
            ps.setInt(1, id);
            ps.setString(2, name == null ? "{}" : "{\"name\":\"" + name + "\"}");
            ps.executeUpdate();
        }
    }

    /** A current-format (2) complete equipment projection with the given extra members. */
    private static String equipment(String extra) {
        return "{\"format\":2,\"itemId\":1,\"itemType\":\"Weapon\",\"attributes\":{},\"effects\":[],"
                + "\"runeBonuses\":[],\"rarity\":\"Exotic\",\"flags\":[],\"statChoices\":[]" + extra + "}";
    }

    private static ItemSummaryRepository.Summary find(int id) throws Exception {
        return new ItemSummaryRepository().find(id);
    }

    @Test
    void unknownItemIsNullNotAnEmptySummary() throws Exception {
        assertNull(find(404));
    }

    @Test
    void nonEquipmentWithTypeAndRarityIsCompleteWithoutDetails() throws Exception {
        item(1, "Consumable", "Food", "Fine");
        assertEquals(new ItemSummaryRepository.Summary("Consumable", "Food", "Fine", null, null, null, null,
                null, null, null, null, true), find(1));
    }

    @Test
    void nonEquipmentWithoutRarityIsIncompleteAndWithoutTypeToo() throws Exception {
        item(2, "Consumable", null, null);
        item(3, null, null, "Fine");
        assertFalse(find(2).complete(), "rarity missing");
        assertFalse(find(3).complete(), "type missing");
        assertNull(find(3).type());
    }

    @Test
    void nonEquipmentBindingFollowsTheStrongestFlag() throws Exception {
        String[][] cases = {
                {"[\"AccountBound\",\"SoulbindOnAcquire\"]", "Account bound"},
                {"[\"AccountBindOnUse\"]", "Account bound on use"},
                {"[\"SoulbindOnAcquire\"]", "Soulbound on acquire"},
                {"[\"SoulBindOnUse\"]", "Soulbound on use"},
                {"[\"SoulbindOnUse\"]", "Soulbound on use"},
                {"[\"NoSell\"]", "Unbound"},
                {"[]", "Unbound"}};
        int id = 10;
        for (String[] c : cases) {
            item(id, "Container", null, "Rare");
            details(id, "{\"flags\":" + c[0] + "}");
            assertEquals(c[1], find(id).binding(), c[0]);
            id++;
        }
    }

    @Test
    void nonEquipmentDetailsWithoutAFlagListGiveNoBinding() throws Exception {
        item(30, "Container", null, "Rare");
        details(30, "{\"flags\":\"AccountBound\"}");
        assertNull(find(30).binding());
    }

    @Test
    void equipmentWithoutOrWithOldFormatDetailsIsIncompleteButKeepsTypeFacts() throws Exception {
        item(40, "Weapon", "Axe", "Exotic");
        item(41, "Armor", "Coat", "Rare");
        details(41, equipment("").replace("\"format\":2", "\"format\":1"));
        for (int id : new int[] {40, 41}) {
            ItemSummaryRepository.Summary s = find(id);
            assertFalse(s.complete());
            assertNull(s.level());
            assertNull(s.binding());
            assertNull(s.prefix());
        }
        assertEquals("Axe", find(40).subtype());
        assertEquals("Exotic", find(40).rarity());
    }

    @Test
    void equipmentWithoutFlagsOrStatChoicesIsIncomplete() throws Exception {
        item(42, "Trinket", null, "Rare");
        details(42, equipment("").replace("\"flags\":[],", ""));
        assertFalse(find(42).complete());
    }

    @Test
    void equipmentReadsTypedFactsFromTheProjection() throws Exception {
        item(50, "Weapon", "ignored-column-subtype", "Exotic");
        details(50, equipment(",\"subtype\":\"Axe\",\"level\":80,\"minPower\":900,\"maxPower\":1000,"
                + "\"damageType\":\"Physical\",\"defense\":0,\"weightClass\":\"Heavy\"")
                .replace("\"flags\":[]", "\"flags\":[\"AccountBound\"]"));
        ItemSummaryRepository.Summary s = find(50);
        assertEquals(new ItemSummaryRepository.Summary("Weapon", "Axe", "Exotic", 80, 900, 1000, "Physical", 0,
                "Heavy", "Account bound", null, true), s);
    }

    @Test
    void equipmentFactsOfTheWrongJsonTypeAreAbsentNotCoerced() throws Exception {
        item(51, "Armor", null, "Rare");
        details(51, equipment(",\"subtype\":5,\"level\":\"80\",\"damageType\":7,\"defense\":1.5"));
        ItemSummaryRepository.Summary s = find(51);
        assertTrue(s.complete());
        assertNull(s.subtype());
        assertNull(s.level());
        assertNull(s.damageType());
        assertNull(s.defense());
        assertEquals("Unbound", s.binding());
    }

    @Test
    void selectableStatChoicesGiveTheSelectablePrefixWithoutLookup() throws Exception {
        item(60, "Weapon", null, "Exotic");
        details(60, equipment(",\"statId\":999").replace("\"statChoices\":[]", "\"statChoices\":[1,2]"));
        ItemSummaryRepository.Summary s = find(60);
        assertEquals("Selectable", s.prefix());
        assertTrue(s.complete(), "no stat lookup happens for a selectable item");
    }

    @Test
    void fixedStatIdResolvesToTheStatName() throws Exception {
        item(61, "Weapon", null, "Exotic");
        stat(161, "Berserker's");
        details(61, equipment(",\"statId\":161"));
        ItemSummaryRepository.Summary s = find(61);
        assertEquals("Berserker's", s.prefix());
        assertTrue(s.complete());
    }

    @Test
    void unknownStatIdOrStatRowWithoutNameMakesTheSummaryIncomplete() throws Exception {
        item(62, "Weapon", null, "Exotic");
        item(63, "Weapon", null, "Exotic");
        stat(163, null);
        details(62, equipment(",\"statId\":162"));
        details(63, equipment(",\"statId\":163"));
        for (int id : new int[] {62, 63}) {
            ItemSummaryRepository.Summary s = find(id);
            assertNull(s.prefix(), "no guessed prefix");
            assertFalse(s.complete(), "incomplete so the repair refetches the stat");
        }
    }

    @Test
    void equipmentWithoutAPositiveIntegerStatIdHasNoPrefixButIsComplete() throws Exception {
        item(64, "Weapon", null, "Exotic");
        item(65, "Weapon", null, "Exotic");
        item(66, "Weapon", null, "Exotic");
        stat(0, "Zero");
        details(64, equipment(""));
        details(65, equipment(",\"statId\":0"));
        details(66, equipment(",\"statId\":\"161\""));
        for (int id : new int[] {64, 65, 66}) {
            ItemSummaryRepository.Summary s = find(id);
            assertNull(s.prefix());
            assertTrue(s.complete());
        }
    }
}
