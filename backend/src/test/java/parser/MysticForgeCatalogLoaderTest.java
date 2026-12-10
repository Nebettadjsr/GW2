package parser;

import com.fasterxml.jackson.databind.ObjectMapper;
import craft.ExpectedYield;
import craft.MysticForgeCatalog;
import craft.Recipe;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The bundled snapshot (generated from the captured Wiki data) and the strict runtime adapter. */
class MysticForgeCatalogLoaderTest {

    private static MysticForgeCatalog of(String recipes) throws Exception {
        return MysticForgeCatalogLoader.fromJson(new ObjectMapper().readTree(
                "{\"schemaVersion\":3,\"items\":{},\"recipes\":[" + recipes + "]}"));
    }

    private static String rec(String forge, String extra) {
        return "{\"forgeId\":" + forge + ",\"outputItemId\":10,\"outputCount\":1,\"page\":\"A#recipe1\",\"revision\":5,"
                + "\"ingredients\":[[1,2],[3,4]]" + extra + "}";
    }

    private static Recipe byOutputPage(MysticForgeCatalog c, String page) {
        return c.recipes().stream().filter(r -> page.equals(c.provenance(r.recipeId).page())).findFirst().orElseThrow();
    }

    @Test
    void bundledCatalogIsBroadVerifiedAndSourceIdentified() {
        MysticForgeCatalog c = MysticForgeCatalogLoader.bundled();
        assertTrue(c.isUsable(), c.status());
        assertTrue(c.recipes().size() > 1000, "broad coverage, not a demo: " + c.recipes().size());
        assertEquals(c.recipes().size(), c.coverage().includedRecipes());
        assertEquals(2569, c.coverage().sourceRows());
        // the infusion table rows replaced the former "lacks wiki forge id" rows (445); only the generic pages stay excluded
        assertEquals(0, c.coverage().excludedByReason().getOrDefault(
                "source row lacks wiki forge id / output id / ingredient ids (older or custom page)", 0));
        assertEquals(5, c.coverage().excludedByReason().get("generic wiki page, no single output"));
        assertEquals(16, c.recipes().stream().filter(r -> c.provenance(r.recipeId).page().startsWith("Chak Infusion#")).count());
        assertEquals(8, c.recipes().stream().filter(r -> c.provenance(r.recipeId).page().startsWith("Chromatic Bubbles#")).count());
        assertTrue(c.license().contains("GNU Free Documentation License 1.3"));
        Set<Integer> ids = new HashSet<>();
        for (Recipe r : c.recipes()) {
            assertTrue(r.recipeId < 0 && r.isMysticForge());
            assertTrue(ids.add(r.recipeId), "unique identity");
            assertNotNull(c.provenance(r.recipeId));
            assertTrue(c.provenance(r.recipeId).revision() > 0);
        }
    }

    @Test
    void sourceShapedVectorsKeepLowerBoundAndVerifiedMeansPerCategory() {
        MysticForgeCatalog c = MysticForgeCatalogLoader.bundled();
        Recipe gossamer = byOutputPage(c, "Gossamer Scrap#recipe1");
        assertEquals(19745, gossamer.outputItemId);
        assertEquals(10, gossamer.outputCount, "SMW lower bound is the guaranteed minimum, not a mean");
        assertEquals(new BigDecimal("18.92"), gossamer.expectedYield.mean());
        assertEquals(40, gossamer.expectedYield.max());
        assertEquals(java.util.Map.of(19748, 250, 19745, 1, 24277, 5, 20796, 5), counts(gossamer));
        Recipe wool = byOutputPage(c, "Wool Scrap#recipe1");
        assertEquals(40, wool.outputCount);
        assertEquals(new BigDecimal("86.34"), wool.expectedYield.mean());
        assertEquals(java.util.Map.of(19718, 250, 19739, 1, 24273, 5, 20796, 1), counts(wool));
        Recipe scepter = byOutputPage(c, "Abyssal Scepter#recipe1");
        assertEquals(-3105801, scepter.recipeId);
        assertNull(scepter.expectedYield, "a template without an upper quantity is a fixed output");
    }

    @Test
    void everyBundledYieldIsAVerifiedCategoryMeanOrAMarkedMidpoint() {
        MysticForgeCatalog c = MysticForgeCatalogLoader.bundled();
        Set<String> means = Set.of("86.34", "18.92", "18.51", "6.91");
        long withYield = c.recipes().stream().filter(Recipe::hasExpectedYield).count();
        assertEquals(c.coverage().expectedYield(), withYield);
        assertTrue(withYield > 50);
        long midpoints = 0;
        for (Recipe r : c.recipes()) {
            if (r.expectedYield == null) continue;
            BigDecimal midpoint = BigDecimal.valueOf(r.expectedYield.min() + r.expectedYield.max())
                    .divide(BigDecimal.valueOf(2));
            assertEquals(r.outputCount, r.expectedYield.min());
            if (r.expectedYield.meanSource() == ExpectedYield.MeanSource.WIKI) {
                assertTrue(means.contains(r.expectedYield.mean().toPlainString()), r.expectedYield.toString());
                assertTrue(r.selfSeedUnits() == 1, "promotion consumes exactly one self seed");
                assertNotEquals(0, r.expectedYield.mean().compareTo(midpoint), "a verified mean is never the midpoint");
            } else if (r.expectedYield.meanSource() == ExpectedYield.MeanSource.DISCRETE
                    || r.expectedYield.meanSource() == ExpectedYield.MeanSource.TYPICAL) {
                assertFalse(r.expectedYield.amounts().isEmpty(), "verified correction carries its amounts");
            } else {
                midpoints++;
                assertEquals(0, r.expectedYield.mean().compareTo(midpoint), r.expectedYield.toString());
            }
        }
        assertTrue(midpoints > 0, "midpoint recipes are listed, not dropped");
    }

    @Test
    void bundledCatalogListsUnknownQuantityRecipesWithTheirKnownMinimumOnly() {
        MysticForgeCatalog c = MysticForgeCatalogLoader.bundled();
        List<Recipe> unknown = c.recipes().stream().filter(r -> r.unknownQuantity).toList();
        assertTrue(unknown.size() > 3, "the numberless rows are listed: " + unknown.size());
        unknown.forEach(r -> assertNull(r.expectedYield));
        assertEquals(c.coverage().includedRecipes(), c.coverage().fixedOutput() + c.coverage().expectedYield() + unknown.size()
                + c.recipes().stream().filter(Recipe::isRandomItem).count());
        Recipe blade = byOutputPage(c, "Blade Shard#recipe1");
        assertTrue(blade.unknownQuantity);
        assertEquals(10, blade.outputCount);
    }

    @Test
    void displayOnlyAverageAndUnverifiedRandomRowsAreAbsent() {
        MysticForgeCatalog c = MysticForgeCatalogLoader.bundled();
        assertTrue(c.recipes().stream().noneMatch(r -> c.provenance(r.recipeId).page().startsWith("Mystic Clover#")));
    }

    @Test
    void validExpectedMetadataAndProvenanceAreExposed() throws Exception {
        MysticForgeCatalog c = of(rec("101", ",\"yield\":{\"category\":\"x\",\"meanSource\":\"WIKI\",\"mean\":\"2.5\",\"min\":1,\"max\":4}"));
        Recipe r = c.recipes().getFirst();
        assertEquals(new BigDecimal("2.5"), r.expectedYield.mean());
        assertEquals("A#recipe1", c.provenance(r.recipeId).page());
        assertEquals(5L, c.provenance(r.recipeId).revision());
    }

    @Test
    void strictScalarTypesAreNeverCoerced() throws Exception {
        MysticForgeCatalog c = of(String.join(",",
                rec("1.5", ""), rec("\"2\"", ""),
                "{\"forgeId\":3,\"outputItemId\":10,\"outputCount\":\"1\",\"page\":\"A\",\"revision\":5,\"ingredients\":[[1,2]]}",
                "{\"forgeId\":4,\"outputItemId\":10,\"outputCount\":1,\"page\":\"A\",\"revision\":5,\"ingredients\":[[1,2.5]]}",
                "{\"forgeId\":5,\"outputItemId\":10,\"outputCount\":1,\"page\":\"A\",\"revision\":5,\"ingredients\":[[1,2],[1,3]]}",
                "{\"forgeId\":6,\"outputItemId\":10,\"outputCount\":1,\"revision\":5,\"ingredients\":[[1,2]]}",
                rec("7", ",\"yield\":{\"category\":\"x\",\"meanSource\":\"WIKI\",\"mean\":2.5,\"min\":1,\"max\":4}"),
                rec("8", ",\"yield\":{\"category\":\"x\",\"meanSource\":\"WIKI\",\"mean\":\"9\",\"min\":1,\"max\":4}"),
                rec("9", ",\"yield\":{\"category\":\"x\",\"meanSource\":\"WIKI\",\"mean\":\"2\",\"min\":2,\"max\":4}")));
        assertTrue(c.recipes().isEmpty(), "every malformed recipe is rejected, none priced");
        assertEquals(9, c.coverage().excludedByReason().values().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    void duplicateIdentitiesDropEveryCopy() throws Exception {
        MysticForgeCatalog c = of(rec("11", "") + "," + rec("11", "") + "," + rec("12", ""));
        assertEquals(1, c.recipes().size());
        assertEquals(-12, c.recipes().getFirst().recipeId);
        assertEquals(2, c.coverage().excludedByReason().get("rejected at load: duplicate forgeId"));
    }

    @Test
    void unusableResourcesAreObservableAndEmpty() throws Exception {
        assertFalse(MysticForgeCatalogLoader.load("/mystic-forge/does-not-exist.json").isUsable());
        assertTrue(MysticForgeCatalogLoader.load("/mystic-forge/does-not-exist.json").recipes().isEmpty());
        MysticForgeCatalog wrong = MysticForgeCatalogLoader.fromJson(new ObjectMapper().readTree("{\"recipes\":[]}"));
        assertFalse(wrong.isUsable());
        assertNotEquals(MysticForgeCatalogLoader.bundled().fingerprint(), wrong.fingerprint());
    }

    private static MysticForgeCatalog withItems(String items) throws Exception {
        return MysticForgeCatalogLoader.fromJson(new ObjectMapper().readTree(
                "{\"schemaVersion\":3,\"items\":" + items + ",\"recipes\":[" + rec("1", "") + "]}"));
    }

    @Test
    void itemTableExposesAnApiEntryAndAWikiEntryWithNullFields() throws Exception {
        MysticForgeCatalog c = withItems("{\"19675\":{\"name\":\"Mystic Clover\",\"icon\":\"https://i/1.png\",\"rarity\":\"Legendary\","
                + "\"type\":\"Trophy\",\"subtype\":null,\"weightClass\":null,\"source\":\"API\"},"
                + "\"106941\":{\"name\":\"Demonic Infusion (Vitality)\",\"icon\":null,\"rarity\":null,\"type\":null,\"subtype\":null,\"weightClass\":null,"
                + "\"source\":\"WIKI\"}}");
        assertTrue(c.isUsable(), c.status());
        assertEquals(new MysticForgeCatalog.CatalogItem("Mystic Clover", "https://i/1.png", "Legendary", "Trophy", null, null, "API"),
                c.items().get(19675));
        assertEquals(new MysticForgeCatalog.CatalogItem("Demonic Infusion (Vitality)", null, null, null, null, null, "WIKI"),
                c.items().get(106941));
        assertEquals(1, c.recipes().size());
    }

    private static final String ITEM_HEAD = "\"name\":null,\"icon\":null,\"rarity\":null,\"type\":null,\"subtype\":null,\"weightClass\":null,\"source\":\"API\"";
    private static final String VENDOR = "{\"kind\":\"VENDOR\",\"name\":\"Asmund\",\"link\":\"https://w/Asmund\",\"icon\":null,"
            + "\"category\":null,\"requirements\":[{\"itemId\":null,\"name\":\"Ingot\",\"count\":2,\"link\":\"https://w/I\",\"icon\":null}],"
            + "\"prerequisite\":{\"name\":\"Pre\",\"link\":\"https://w/P\",\"icon\":null},"
            + "\"cost\":[{\"count\":24,\"name\":\"Karma\",\"link\":\"https://w/K\",\"icon\":null}],\"disciplines\":[{\"name\":\"Chef\",\"icon\":null}],\"level\":400}";

    @Test
    void validAcquisitionEntryIsLoadedAndItemsWithoutEntriesAreAbsent() throws Exception {
        MysticForgeCatalog c = withItems("{\"5\":{" + ITEM_HEAD + ",\"acquisition\":[" + VENDOR + "]},\"6\":{" + ITEM_HEAD + ",\"acquisition\":[]},"
                + "\"7\":{" + ITEM_HEAD + "}}");
        assertTrue(c.isUsable(), c.status());
        assertEquals(java.util.Set.of(5), c.acquisitions().keySet());
        var a = c.acquisitions().get(5).get(0);
        assertEquals("VENDOR", a.kind());
        assertEquals("Asmund", a.name());
        assertNull(a.category());
        assertEquals("Pre", a.prerequisite().name());
        assertEquals(new craft.ItemAcquisition.Requirement(null, "Ingot", 2, "https://w/I", null), a.requirements().get(0));
        assertEquals(new craft.ItemAcquisition.Cost(24, "Karma", "https://w/K", null), a.cost().get(0));
        assertEquals(List.of(new craft.ItemAcquisition.Discipline("Chef", null)), a.disciplines());
        assertEquals(400, a.level());
    }

    @Test
    void placeholderWithVerifiedNoteIsKeptWithNoteAndDiscontinued() throws Exception {
        String head = "\"name\":\"Coin\",\"icon\":null,\"rarity\":null,\"type\":null,\"subtype\":null,\"weightClass\":null,\"source\":\"API\"";
        String placeholder = VENDOR.replace("\"VENDOR\"", "\"OTHER\"").replace("\"Asmund\"", "\"Coin\"");
        String noted = placeholder.replace("\"kind\"", "\"note\":\"Gone\",\"discontinued\":true,\"kind\"");
        MysticForgeCatalog c = withItems("{\"5\":{" + head + ",\"acquisition\":[" + noted + "]},\"6\":{" + head + ",\"acquisition\":[" + placeholder + "]}}");
        assertTrue(c.isUsable(), c.status());
        var a = c.acquisitions().get(5).get(0);
        assertEquals("Gone", a.note());
        assertTrue(a.discontinued());
        assertFalse(c.acquisitions().containsKey(6), "a placeholder without a note is still dropped");
    }

    @Test
    void placeholderAcquisitionIsDroppedButOtherNameOrIconIsKept() throws Exception {
        String head = "\"name\":\"Coin\",\"icon\":null,\"rarity\":null,\"type\":null,\"subtype\":null,\"weightClass\":null,\"source\":\"API\"";
        String other = VENDOR.replace("\"VENDOR\"", "\"OTHER\"");
        String placeholder = other.replace("\"Asmund\"", "\"Coin\"");
        String withIcon = placeholder.replace("\"icon\":null,\"category\"", "\"icon\":\"https://i/c.png\",\"category\"");
        MysticForgeCatalog c = withItems("{\"5\":{" + head + ",\"acquisition\":[" + placeholder + "]},"
                + "\"6\":{" + head + ",\"acquisition\":[" + placeholder + "," + other + "," + withIcon + "]}}");
        assertTrue(c.isUsable(), c.status());
        assertFalse(c.acquisitions().containsKey(5), "an item left with no entries has no acquisitions key");
        assertEquals(List.of("Asmund", "Coin"), c.acquisitions().get(6).stream().map(craft.ItemAcquisition::name).toList());
        assertEquals("https://i/c.png", c.acquisitions().get(6).get(1).icon());
    }

    @Test
    void malformedAcquisitionEntriesMakeTheCatalogUnavailable() throws Exception {
        for (String bad : List.of(VENDOR.replace("VENDOR", "GIFT"), VENDOR.replace("\"Asmund\"", "\"\""), VENDOR.replace("\"count\":24", "\"count\":0"),
                VENDOR.replace("\"disciplines\":[{\"name\":\"Chef\"", "\"disciplines\":[{\"name\":5"), VENDOR.replace("\"level\":400", "\"level\":\"400\""),
                VENDOR.replace("\"cost\":[", "\"costs\":["), "\"VENDOR\"")) {
            assertFalse(withItems("{\"5\":{" + ITEM_HEAD + ",\"acquisition\":[" + bad + "]}}").isUsable(), bad);
        }
        assertFalse(withItems("{\"5\":{" + ITEM_HEAD + ",\"acquisition\":{}}}").isUsable());
    }

    @Test
    void bundledCatalogCarriesTheSparkOfSentienceAchievement() {
        var entries = MysticForgeCatalogLoader.bundled().acquisitions().get(81729);
        assertEquals("ACHIEVEMENT", entries.get(0).kind());
        assertEquals("Aurora II: Empowering", entries.get(0).name());
    }

    @Test
    void malformedItemTablesMakeTheCatalogUnavailable() throws Exception {
        String ok = "\"name\":null,\"icon\":null,\"rarity\":null,\"type\":null,\"subtype\":null";
        for (String bad : List.of("[]", "{\"x\":{" + ok + ",\"source\":\"API\"}}", "{\"5\":{" + ok + ",\"source\":\"OTHER\"}}",
                "{\"5\":{\"name\":1,\"icon\":null,\"rarity\":null,\"type\":null,\"subtype\":null,\"weightClass\":null,\"source\":\"API\"}}",
                "{\"5\":{\"name\":null,\"source\":\"API\"}}")) {
            assertFalse(withItems(bad).isUsable(), bad);
        }
        assertFalse(MysticForgeCatalogLoader.fromJson(new ObjectMapper().readTree(
                "{\"schemaVersion\":3,\"recipes\":[]}")).isUsable(), "missing item table");
    }

    @Test
    void bundledItemTableCoversEveryReferencedIdAndKeepsTheWikiInfusions() {
        MysticForgeCatalog c = MysticForgeCatalogLoader.bundled();
        for (int id : MysticForgeCatalogLoader.referencedItemIds()) {
            assertTrue(c.items().containsKey(id), "no item entry for " + id);
        }
        assertEquals("WIKI", c.items().get(106941).source());
        assertEquals("WIKI", c.items().get(106949).source());
        assertTrue(c.recipes().stream().anyMatch(r -> r.outputItemId == 106941));
        assertTrue(c.recipes().stream().anyMatch(r -> r.outputItemId == 106949));
    }

    @Test
    void fingerprintCoversYieldAndProvenance() throws Exception {
        String y = ",\"yield\":{\"category\":\"x\",\"meanSource\":\"WIKI\",\"mean\":\"2.5\",\"min\":1,\"max\":4}";
        MysticForgeCatalog a = of(rec("1", y));
        assertNotEquals(a.fingerprint(), of(rec("1", y.replace("2.5", "2.6"))).fingerprint());
        assertNotEquals(a.fingerprint(), of(rec("1", y.replace("\"max\":4", "\"max\":5"))).fingerprint());
        assertNotEquals(a.fingerprint(), of(rec("1", y).replace("\"revision\":5", "\"revision\":6")).fingerprint());
        assertEquals(a.fingerprint(), of(rec("1", y)).fingerprint());
    }

    @Test
    void schemaOneIsRejectedWithAStatusAndSchemaThreeIsAccepted() throws Exception {
        MysticForgeCatalog old = MysticForgeCatalogLoader.fromJson(new ObjectMapper().readTree(
                "{\"schemaVersion\":1,\"recipes\":[" + rec("1", "") + "]}"));
        assertFalse(old.isUsable());
        assertEquals("not a schema 3 catalog", old.status());
        assertTrue(old.recipes().isEmpty());
        assertTrue(of(rec("1", "")).isUsable());
    }

    @Test
    void midpointAndUnknownQuantityRecipesAreLoadedWithTheirMarkers() throws Exception {
        MysticForgeCatalog c = of(
                rec("1", ",\"yield\":{\"mean\":\"2.5\",\"meanSource\":\"MIDPOINT\",\"min\":1,\"max\":4}"),
                rec("2", ",\"outputKind\":\"UNKNOWN_QUANTITY\""), rec("3", ",\"outputKind\":\"FIXED\""));
        assertEquals(ExpectedYield.MeanSource.MIDPOINT, c.recipes().get(0).expectedYield.meanSource());
        assertTrue(c.recipes().get(1).unknownQuantity);
        assertFalse(c.recipes().get(1).hasExpectedYield());
        assertEquals(1, c.recipes().get(1).outputCount);
        assertFalse(c.recipes().get(2).unknownQuantity);
        assertEquals(2, c.coverage().fixedOutput() + c.coverage().expectedYield());
    }

    @Test
    void badMeanSourceMeanOutsideRangeAndUnknownQuantityYieldAreRejectedWithCountedReasons() throws Exception {
        String y = ",\"yield\":{\"category\":\"x\",\"mean\":\"2.5\",\"meanSource\":\"%s\",\"min\":1,\"max\":4}";
        MysticForgeCatalog c = of(String.join(",",
                rec("1", y.formatted("GUESS")),
                rec("2", ",\"yield\":{\"mean\":\"2.5\",\"min\":1,\"max\":4}"),
                rec("3", y.formatted("MIDPOINT").replace("2.5", "5")),
                rec("4", ",\"outputKind\":\"UNKNOWN_QUANTITY\"" + y.formatted("MIDPOINT")),
                rec("5", ",\"outputKind\":\"RANDOM\"")));
        assertTrue(c.recipes().isEmpty());
        var by = c.coverage().excludedByReason();
        assertEquals(1, by.get("rejected at load: unknown meanSource"));
        assertEquals(1, by.get("rejected at load: malformed meanSource"));
        assertEquals(1, by.get("rejected at load: yield mean outside min..max"));
        assertEquals(1, by.get("rejected at load: unknown-quantity recipe has a yield"));
        assertEquals(1, by.get("rejected at load: unknown outputKind"));
    }

    @Test
    void wikiYieldNeedsACategoryButMidpointDoesNot() throws Exception {
        MysticForgeCatalog c = of(
                rec("1", ",\"yield\":{\"mean\":\"2.5\",\"meanSource\":\"WIKI\",\"min\":1,\"max\":4}"),
                rec("2", ",\"yield\":{\"mean\":\"2.5\",\"meanSource\":\"MIDPOINT\",\"min\":1,\"max\":4}"));
        assertEquals(1, c.recipes().size());
        assertEquals(1, c.coverage().excludedByReason().get("rejected at load: malformed expected yield"));
    }

    @Test
    void fingerprintCoversMeanSourceAndOutputKind() throws Exception {
        String y = ",\"yield\":{\"mean\":\"2.5\",\"meanSource\":\"MIDPOINT\",\"min\":1,\"max\":4}";
        assertNotEquals(of(rec("1", y)).fingerprint(),
                of(rec("1", y.replace("MIDPOINT", "WIKI").replace("\"mean\"", "\"category\":\"x\",\"mean\""))).fingerprint());
        assertNotEquals(of(rec("1", "")).fingerprint(), of(rec("1", ",\"outputKind\":\"UNKNOWN_QUANTITY\"")).fingerprint());
    }

    private static String discrete(String source, String mean, String amounts) {
        return ",\"yield\":{\"mean\":\"" + mean + "\",\"meanSource\":\"" + source + "\",\"min\":1,\"max\":5,\"amounts\":" + amounts + "}";
    }

    @Test
    void validDiscreteAndTypicalYieldsLoadWithTheirAmounts() throws Exception {
        String chances = "[{\"count\":1,\"chance\":\"0.8\"},{\"count\":5,\"chance\":\"0.2\"}]";
        String rare = "[{\"count\":1},{\"count\":5,\"rare\":true}]";
        MysticForgeCatalog c = of(String.join(",",
                rec("1", discrete("DISCRETE", "1.80", chances)),
                rec("2", discrete("DISCRETE", "1", rare)),
                rec("3", discrete("TYPICAL", "1", "[{\"count\":1,\"approximate\":true}]").replace("\"max\":5", "\"max\":1"))));
        assertEquals(3, c.recipes().size());
        ExpectedYield y = c.recipes().get(0).expectedYield;
        assertEquals(ExpectedYield.MeanSource.DISCRETE, y.meanSource());
        assertEquals(2, y.amounts().size());
        assertEquals(0, new java.math.BigDecimal("0.8").compareTo(y.amounts().get(0).chance()));
        assertTrue(c.recipes().get(1).expectedYield.amounts().get(1).rare());
        assertTrue(c.recipes().get(2).expectedYield.amounts().get(0).approximate());
        assertEquals(ExpectedYield.MeanSource.TYPICAL, c.recipes().get(2).expectedYield.meanSource());
    }

    @Test
    void invalidDiscreteAndTypicalYieldsAreRejectedWithCountedReasons() throws Exception {
        String chances = "[{\"count\":1,\"chance\":\"0.8\"},{\"count\":5,\"chance\":\"0.2\"}]";
        String two = "[{\"count\":1},{\"count\":5}]";
        MysticForgeCatalog c = of(String.join(",",
                rec("1", discrete("DISCRETE", "2.80", chances)),
                rec("2", discrete("DISCRETE", "1.80", chances.replace("0.2", "0.3"))),
                rec("3", discrete("DISCRETE", "1", "[{\"count\":1}]")),
                rec("4", discrete("TYPICAL", "1", two)),
                rec("5", discrete("DISCRETE", "1", "[{\"count\":5},{\"count\":1}]")),
                rec("6", discrete("DISCRETE", "1", "[{\"count\":1,\"chance\":\"0.5\"},{\"count\":5}]")),
                rec("7", discrete("DISCRETE", "1", "[{\"count\":1,\"chance\":\"0\"},{\"count\":5,\"chance\":\"1\"}]")),
                rec("8", ",\"yield\":{\"mean\":\"2.5\",\"meanSource\":\"MIDPOINT\",\"min\":1,\"max\":4,\"amounts\":" + two + "}")));
        assertTrue(c.recipes().isEmpty());
        var by = c.coverage().excludedByReason();
        assertEquals(1, by.get("rejected at load: yield mean differs from its amounts"));
        assertEquals(1, by.get("rejected at load: yield chances do not sum to 1"));
        assertEquals(3, by.get("rejected at load: malformed yield amounts"), "one DISCRETE amount, TYPICAL with two, zero chance");
        assertEquals(1, by.get("rejected at load: yield amounts are not distinct ascending positive counts"));
        assertEquals(1, by.get("rejected at load: yield amounts mix chances and no chances"));
        assertEquals(1, by.get("rejected at load: amounts on a yield that is not DISCRETE or TYPICAL"));
    }

    @Test
    void amountsArePartOfTheFingerprint() throws Exception {
        String a = "[{\"count\":1},{\"count\":5,\"rare\":true}]";
        assertNotEquals(of(rec("1", discrete("DISCRETE", "1", a))).fingerprint(),
                of(rec("1", discrete("DISCRETE", "1", a.replace(",\"rare\":true", "")))).fingerprint());
    }

    @Test
    void bundledCatalogCarriesTheVerifiedCorrections() {
        MysticForgeCatalog c = MysticForgeCatalogLoader.bundled();
        assertEquals(1, c.recipes().stream().filter(r -> c.provenance(r.recipeId).page().equals("Recipe: Major Rune of the Mad King#recipe1"))
                .filter(r -> r.isRandomItem() && r.possibleOutputs.size() == 12).count());
        assertEquals(8, c.recipes().stream().filter(r -> c.provenance(r.recipeId).page().startsWith("Nyr Hrammr#")).count());
        assertEquals(8, c.recipes().stream().filter(r -> c.provenance(r.recipeId).page().startsWith("Prototype Fractal Capacitor (Ascended)#")).count());
        Recipe sliver = byOutputPage(c, "Arcane Sliver#recipe1");
        assertEquals(11, sliver.outputCount);
        assertFalse(sliver.unknownQuantity);
        assertFalse(sliver.hasExpectedYield());
        ExpectedYield shard = byOutputPage(c, "Obsidian Shard#recipe1").expectedYield;
        assertEquals(ExpectedYield.MeanSource.DISCRETE, shard.meanSource());
        assertEquals(0, new java.math.BigDecimal("3.60").compareTo(shard.mean()));
    }

    private static final String OUTPUTS = ",\"outputKind\":\"RANDOM_ITEM\",\"outputs\":%s";

    @Test
    void bundledCatalogListsTheCapacitorsCharmsAndSymbolsAsRandomItems() {
        MysticForgeCatalog c = MysticForgeCatalogLoader.bundled();
        List<Recipe> random = c.recipes().stream().filter(Recipe::isRandomItem).toList();
        // Mad King runes/sigils (1), toy tonics (5), Steam minis (1), Charm and Symbol groups (2): STORY-CRAFT-436/451;
        // the capacitors are no random item any more, each stat pair is its own fixed recipe
        assertEquals(9, random.size());
        assertEquals(9, c.coverage().includedRecipes() - c.coverage().fixedOutput() - c.coverage().expectedYield()
                - c.recipes().stream().filter(r -> r.unknownQuantity).count());
        assertTrue(random.stream().noneMatch(r -> c.provenance(r.recipeId).page().startsWith("Prototype Fractal Capacitor")));
        assertTrue(c.itemIds().containsAll(random.getFirst().possibleOutputs));
        assertTrue(MysticForgeCatalogLoader.referencedItemIds().containsAll(random.get(1).possibleOutputs));
    }

    @Test
    void validRandomItemIsAcceptedWithOrWithoutChancesAndIsNotFixedOutput() throws Exception {
        MysticForgeCatalog c = of(
                rec("1", OUTPUTS.formatted("[{\"itemId\":10},{\"itemId\":11}]")),
                rec("2", OUTPUTS.formatted("[{\"itemId\":12,\"chance\":\"0.25\"},{\"itemId\":10,\"chance\":\"1\"}]")));
        assertEquals(2, c.recipes().size());
        assertEquals(List.of(10, 11), c.recipes().get(0).possibleOutputs);
        assertTrue(c.recipes().get(0).isRandomItem());
        assertFalse(c.recipes().get(0).hasExpectedYield());
        assertEquals(0, c.coverage().fixedOutput());
        assertTrue(c.itemIds().containsAll(List.of(10, 11, 12)));
    }

    @Test
    void invalidRandomItemsAreRejectedWithCountedReasons() throws Exception {
        String yield = ",\"yield\":{\"mean\":\"1\",\"meanSource\":\"MIDPOINT\",\"min\":1,\"max\":1}";
        MysticForgeCatalog c = of(String.join(",",
                rec("1", OUTPUTS.formatted("[{\"itemId\":10}]")),
                rec("2", OUTPUTS.formatted("[{\"itemId\":10},{\"itemId\":10}]")),
                rec("3", OUTPUTS.formatted("[{\"itemId\":11},{\"itemId\":12}]")),
                rec("4", OUTPUTS.formatted("[{\"itemId\":10,\"chance\":\"1.5\"},{\"itemId\":11}]")),
                rec("5", OUTPUTS.formatted("[{\"itemId\":10,\"chance\":0.5},{\"itemId\":11}]")),
                rec("6", OUTPUTS.formatted("[{\"itemId\":10,\"chance\":\"0\"},{\"itemId\":11}]")),
                rec("7", OUTPUTS.formatted("[{\"itemId\":10},{\"itemId\":11}]") + yield),
                rec("8", ",\"outputs\":[{\"itemId\":10},{\"itemId\":11}]"),
                rec("9", OUTPUTS.formatted("[{\"itemId\":10},{\"itemId\":-1}]"))));
        assertTrue(c.recipes().isEmpty());
        var by = c.coverage().excludedByReason();
        assertEquals(1, by.get("rejected at load: random item has fewer than two outputs"));
        assertEquals(1, by.get("rejected at load: random item has duplicate outputs"));
        assertEquals(1, by.get("rejected at load: random item outputs lack the output item"));
        assertEquals(3, by.get("rejected at load: random item output has a bad chance"));
        assertEquals(1, by.get("rejected at load: random-item recipe has a yield"));
        assertEquals(1, by.get("rejected at load: outputs on a recipe that is not a random item"));
        assertEquals(1, by.get("rejected at load: random item output is not an object with a positive itemId"));
    }

    @Test
    void fingerprintCoversTheRandomItemOutputs() throws Exception {
        assertNotEquals(of(rec("1", OUTPUTS.formatted("[{\"itemId\":10},{\"itemId\":11}]"))).fingerprint(),
                of(rec("1", OUTPUTS.formatted("[{\"itemId\":10},{\"itemId\":12}]"))).fingerprint());
        assertNotEquals(of(rec("1", "")).fingerprint(),
                of(rec("1", OUTPUTS.formatted("[{\"itemId\":10},{\"itemId\":11}]"))).fingerprint());
    }

    private static final String SCEPTER = "{\"name\":\"Ascended scepter\",\"count\":1,\"wikiPage\":\"Ascended scepter\"}";

    private static MysticForgeCatalog withCategories(String categories) throws Exception {
        return of(rec("1", ",\"categoryIngredients\":" + categories));
    }

    @Test
    void validCategoryIngredientIsKeptAndPartOfTheFingerprint() throws Exception {
        MysticForgeCatalog c = withCategories("[" + SCEPTER + "]");
        Recipe r = c.recipes().getFirst();
        assertEquals(1, c.recipes().size());
        assertEquals(List.of(new craft.CategoryRequirement("Ascended scepter", 1, "Ascended scepter")), r.categories);
        assertEquals("https://wiki.guildwars2.com/wiki/Ascended_scepter", r.categories.getFirst().wikiUrl());
        assertEquals(2, r.ingredients.size(), "category ingredients stay out of the [id, count] pairs");
        assertNotEquals(of(rec("1", "")).fingerprint(), c.fingerprint());
        assertTrue(of(rec("1", "")).recipes().getFirst().categories.isEmpty());
    }

    @Test
    void invalidCategoryIngredientsRejectTheRecipeWithACountedReason() throws Exception {
        for (var bad : java.util.Map.of(
                "unknown rule", "{\"name\":\"Ascended banana\",\"count\":1,\"wikiPage\":\"x\"}",
                "has an unknown rule", "{\"name\":\"Chak Infusion\",\"count\":1,\"wikiPage\":\"x\",\"rule\":\"SAME_NAMES\"}",
                "empty name", "{\"name\":\" \",\"count\":1,\"wikiPage\":\"x\"}",
                "nonpositive count", "{\"name\":\"Relic\",\"count\":0,\"wikiPage\":\"Relic\"}").entrySet()) {
            MysticForgeCatalog c = withCategories("[" + bad.getValue() + "]");
            assertTrue(c.recipes().isEmpty(), bad.getKey());
            assertEquals(1, c.coverage().excludedByReason().entrySet().stream()
                    .filter(e -> e.getKey().startsWith("rejected at load: category ingredient") && e.getKey().contains(bad.getKey()))
                    .mapToInt(java.util.Map.Entry::getValue).sum(), bad.getKey());
        }
    }

    @Test
    void sameNameRuleIsKeptForAnyNameAndPartOfTheFingerprint() throws Exception {
        String chak = "{\"name\":\"Chak Infusion\",\"count\":1,\"wikiPage\":\"Chak Infusion\",\"rule\":\"SAME_NAME\"}";
        MysticForgeCatalog c = withCategories("[" + chak + "]");
        assertEquals(List.of(new craft.CategoryRequirement("Chak Infusion", 1, "Chak Infusion", "SAME_NAME")),
                c.recipes().getFirst().categories);
        assertNotEquals(withCategories("[" + chak.replace(",\"rule\":\"SAME_NAME\"", "").replace("Chak Infusion", "Relic") + "]").fingerprint(),
                withCategories("[" + chak.replace("Chak Infusion", "Relic") + "]").fingerprint());
    }

    private static MysticForgeCatalog of(String... recipes) throws Exception {
        return of(String.join(",", recipes));
    }

    private static java.util.Map<Integer, Integer> counts(Recipe r) {
        java.util.Map<Integer, Integer> m = new java.util.HashMap<>();
        r.ingredients.forEach(i -> m.merge(i.itemId, i.count, Integer::sum));
        return m;
    }
}
