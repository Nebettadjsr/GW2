package web;

import parser.MysticForgeCatalogLoader;
import org.junit.jupiter.api.Test;
import repo.tp.TpPriceRepository;
import web.dto.MysticForgeDtos.RecipeRow;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
        assertTrue(bad <= 2, "today 2 (before this story: 2)");
        assertFalse(rows.isEmpty());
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
