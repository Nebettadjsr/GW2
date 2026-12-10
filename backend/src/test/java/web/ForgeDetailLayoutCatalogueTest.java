package web;

import com.fasterxml.jackson.databind.ObjectMapper;
import craft.MysticForgeCatalog;
import craft.Recipe;
import org.junit.jupiter.api.Test;
import parser.MysticForgeCatalogLoader;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static web.ForgeDetailLayout.*;

/** Variant C on the bundled catalogue; the storage ids are a snapshot of /v2/materials that only this test reads. */
class ForgeDetailLayoutCatalogueTest {
    private static ForgeDetailLayout layoutOf(String name, MysticForgeCatalog catalogue, Map<Integer, ForgeDetailLayout> layouts) {
        for (Recipe r : catalogue.recipes()) {
            var provenance = catalogue.provenance(r.recipeId);
            if (provenance != null && provenance.page().equals(name)) return layouts.get(r.recipeId);
        }
        throw new AssertionError("no catalogue recipe " + name);
    }

    @Test
    void bundledCatalogueLayoutsFollowVariantC() throws Exception {
        Set<Integer> storage = new HashSet<>();
        try (InputStream in = getClass().getResourceAsStream("/fixtures/material-storage-item-ids.json")) {
            new ObjectMapper().readTree(in).forEach(n -> storage.add(n.intValue()));
        }
        MysticForgeCatalog catalogue = MysticForgeCatalogLoader.bundled();
        Map<Integer, ForgeDetailLayout> layouts = classify(catalogue.recipes(), storage);

        long compact = layouts.values().stream().filter(l -> l == COMPACT).count();
        long withStep = layouts.values().stream().filter(l -> l == COMPACT_WITH_STEP).count();
        long full = layouts.values().stream().filter(l -> l == FULL).count();
        System.out.println("Forge detail layout counts: COMPACT=" + compact + " COMPACT_WITH_STEP=" + withStep + " FULL=" + full);

        assertEquals(catalogue.recipes().size(), compact + withStep + full);
        assertEquals(COMPACT, layoutOf("Recipe: Satchel of Vigorous Student Armor (Master)#recipe1", catalogue, layouts));
        assertEquals(COMPACT, layoutOf("Endless Toy Soldier Tonic#recipe2", catalogue, layouts));
        // The issue expects FULL, but with this /v2/materials snapshot Bone Shard (24343) is a storage item, so Antonina's
        // only non-basic ingredient (Mini Failed Attempt) has a basic-only Forge producer: COMPACT_WITH_STEP.
        assertEquals(COMPACT_WITH_STEP, layoutOf("Antonina#recipe1", catalogue, layouts));
        assertNotEquals(FULL, layoutOf("Crimson Condensed Ley-Line Essence#recipe1", catalogue, layouts));
    }
}
