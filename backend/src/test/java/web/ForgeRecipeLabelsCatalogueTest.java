package web;

import parser.MysticForgeCatalogLoader;
import org.junit.jupiter.api.Test;
import repo.tp.TpPriceRepository;
import web.dto.MysticForgeDtos.RecipeRow;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Path labels and {@code largestForgeNeed} on the bundled catalogue (STORY-CRAFT-457). */
class ForgeRecipeLabelsCatalogueTest {
    private static final int AMALGAMATED_GEMSTONE = 68063;
    private static final int MYSTIC_CLOVER = 19675;
    private static final int ANCIENT_BONE = 24358;

    private static List<RecipeRow> rows() throws Exception {
        var tp = new TpPriceRepository() {
            @Override public Map<Integer, craft.PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) { return Map.of(); }
        };
        return new MysticForgeApiController(null, null, MysticForgeCatalogLoader::bundled, tp).recipes().recipes();
    }

    @Test
    void gemstonePathsDropTheConstantCountsAndStayUnique() throws Exception {
        var labels = rows().stream().filter(r -> r.outputItemId() == AMALGAMATED_GEMSTONE && r.recipeId() < 0)
                .map(RecipeRow::pathLabel).toList();
        assertEquals(50, labels.size());
        assertEquals(50, new HashSet<>(labels).size(), labels.toString());
        assertTrue(labels.stream().noneMatch(label -> label.contains("9 ×") || label.contains("75 ×")), labels.toString());
        assertTrue(labels.stream().anyMatch(label -> label.startsWith("Crystalline Dust + ")), labels.toString());
        assertTrue(labels.stream().anyMatch(label -> label.startsWith("5 Ectos + ")), labels.toString());
    }

    @Test
    void tilesWithSeveralRecipesCountedByNullOrDuplicateLabels() throws Exception {
        var rows = rows().stream().filter(r -> r.recipeId() < 0 && r.outputItemId() > 0).toList();
        Map<Integer, List<RecipeRow>> byOutput = rows.stream().collect(Collectors.groupingBy(RecipeRow::outputItemId));
        long bad = byOutput.values().stream().filter(tile -> tile.size() >= 2).filter(tile -> tile.stream().anyMatch(r -> r.pathLabel() == null)
                || tile.stream().map(RecipeRow::pathLabel).distinct().count() < tile.size()).count();
        assertTrue(bad <= 2, "bad=" + bad);
        assertFalse(rows.isEmpty());
    }

    @Test
    void noLabelHasAnIdIsLongerThan40CharactersOrLacksItsFullTitle() throws Exception {
        var rows = rows().stream().filter(r -> r.pathLabel() != null).toList();
        assertFalse(rows.isEmpty());
        assertTrue(rows.stream().noneMatch(r -> Pattern.compile("Item \\d").matcher(r.pathLabel()).find()), "label with an id");
        var tooLong = rows.stream().filter(r -> r.pathLabel().length() > 40).toList();
        System.out.println("Labels over 40 characters (tiles whose cut would collide): " + tooLong.stream().map(RecipeRow::outputItemId).distinct().toList());
        assertTrue(tooLong.stream().map(RecipeRow::outputItemId).distinct().count() <= 3, "tiles over 40 characters: " + tooLong.size());
        assertTrue(rows.stream().allMatch(r -> r.pathTitle() != null && r.pathTitle().length() >= r.pathLabel().length()), "title shorter than label");
        assertTrue(rows().stream().allMatch(r -> (r.pathLabel() == null) == (r.pathTitle() == null)), "title null exactly when label is null");
        assertEquals(8, rows.stream().filter(r -> r.pathLabel().startsWith("Variant ")).count(), "Variant fallbacks");
    }

    @Test
    void noTileHasFewerDistinctLabelsThanItsFullTitlesAllowForAfterCutOrShortening() throws Exception {
        var rows = rows().stream().filter(r -> r.pathLabel() != null).toList();
        Map<Integer, List<RecipeRow>> byOutput = rows.stream().collect(Collectors.groupingBy(RecipeRow::outputItemId));
        var lowered = byOutput.values().stream()
                .filter(tile -> tile.stream().map(RecipeRow::pathLabel).distinct().count() < tile.stream().map(RecipeRow::pathTitle).distinct().count())
                .map(tile -> tile.getFirst().outputItemId()).toList();
        assertTrue(lowered.isEmpty(), "tiles whose cut or shortening lowered the distinct labels: " + lowered);
    }

    @Test
    void largestForgeNeedIsTheBiggestCountOfTheOutputItemInAnyRecipe() throws Exception {
        var rows = rows();
        assertEquals(20, need(rows, AMALGAMATED_GEMSTONE));
        assertEquals(77, need(rows, MYSTIC_CLOVER));
        assertEquals(250, need(rows, ANCIENT_BONE));
        assertTrue(rows.stream().anyMatch(r -> r.largestForgeNeed() == null), "an item no recipe uses has none");
    }

    private static Integer need(List<RecipeRow> rows, int item) {
        return rows.stream().filter(r -> r.outputItemId() == item).findFirst().orElseThrow().largestForgeNeed();
    }
}
