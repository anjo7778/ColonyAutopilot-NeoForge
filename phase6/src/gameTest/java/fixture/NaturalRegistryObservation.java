// GPL-3.0. Read-only runtime proof that fixture-only economic data and providers are absent.
package fixture;

import com.backwards.colonyautopilot.api.internal.AddonRegistry;
import com.google.gson.GsonBuilder;
import com.minecolonies.api.research.IGlobalResearch;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.core.research.GlobalResearchTree;
import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class NaturalRegistryObservation {
    private NaturalRegistryObservation() {}

    static void assertAndRecord(GameTestHelper test) {
        var level = test.getLevel();
        boolean natural = NaturalWorldBootstrap.enabled();
        var recipes = level.getRecipeManager().getRecipes().stream().map(recipe -> recipe.id()).sorted().toList();
        var testRecipes = recipes.stream().filter(NaturalRegistryObservation::fixtureId).map(Object::toString).toList();
        var global = IGlobalResearchTree.getInstance();
        var studies = new ArrayList<ResourceLocation>();
        try {
            // Read the pinned native map so even an orphan/unlinked fixture study is counted.
            var field = GlobalResearchTree.class.getDeclaredField("researchTree");
            field.setAccessible(true);
            var branches = (Map<?, ?>) field.get(global);
            for (var branch : branches.values()) for (var study : ((Map<?, ?>) branch).values()) {
                studies.add(((IGlobalResearch) study).getId());
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not inspect the pinned native research registry", failure);
        }
        studies.sort(java.util.Comparator.naturalOrder());
        var testStudies = studies.stream().filter(NaturalRegistryObservation::fixtureId).map(Object::toString).toList();
        var testResearchResources = level.getServer().getResourceManager().listResources("researches", id -> id.getPath().endsWith(".json"))
          .keySet().stream().filter(NaturalRegistryObservation::fixtureId).map(Object::toString).sorted().toList();
        var testGrowthResources = level.getServer().getResourceManager().listResources("colonyautopilot/growth_profiles", id -> id.getPath().endsWith(".json"))
          .keySet().stream().filter(NaturalRegistryObservation::fixtureId).map(Object::toString).sorted().toList();
        var testItems = BuiltInRegistries.ITEM.keySet().stream().filter(NaturalRegistryObservation::fixtureId).map(Object::toString).sorted().toList();
        var testBlocks = BuiltInRegistries.BLOCK.keySet().stream().filter(NaturalRegistryObservation::fixtureId).map(Object::toString).sorted().toList();
        var testTiles = BuiltInRegistries.BLOCK_ENTITY_TYPE.keySet().stream().filter(NaturalRegistryObservation::fixtureId).map(Object::toString).sorted().toList();
        boolean testProvider = AddonRegistry.registered("colonyautopilot_gametest");
        var row = new LinkedHashMap<String, Object>();
        row.put("tick", level.getGameTime());
        row.put("totalRegisteredRecipes", recipes.size());
        row.put("recipeCountsByNamespace", counts(recipes));
        row.put("totalRegisteredResearchBranches", global.getBranches().size());
        row.put("totalRegisteredStudies", studies.size());
        row.put("studyCountsByNamespace", counts(studies));
        row.put("fixtureRecipeIds", testRecipes);
        row.put("fixtureStudyIds", testStudies);
        row.put("fixtureResearchResourceIds", testResearchResources);
        row.put("fixtureGrowthProfileResourceIds", testGrowthResources);
        row.put("fixtureRegisteredItemIds", testItems);
        row.put("fixtureRegisteredBlockIds", testBlocks);
        row.put("fixtureRegisteredBlockEntityIds", testTiles);
        row.put("fixtureAddonProviderRegistered", testProvider);
        row.put("externalWoodProfileRecipeCount", recipes.stream().filter(id -> id.toString().startsWith("kubejs:universal_wood_v14/")).count());
        if (!natural) {
            var options = level.getServer().getWorldData().worldGenOptions();
            row.put("scope", "Economically isolated saved-colony continuation; generator and saved clock retained");
            row.put("actualGenerator", level.getChunkSource().getGenerator().getClass().getName());
            row.put("actualSeed", options.seed());
            row.put("generateStructures", options.generateStructures());
            row.put("bonusChest", options.generateBonusChest());
        }
        try {
            Files.writeString(Path.of(natural ? "natural-runtime-registry.json" : "economic-runtime-registry.json"), new GsonBuilder().setPrettyPrinting().create().toJson(row) + "\n", StandardCharsets.UTF_8);
        } catch (java.io.IOException failure) { throw new IllegalStateException("Could not persist native registry evidence", failure); }
        LogUtils.getLogger().info("{} {}", natural ? "NATURAL_RUNTIME_REGISTRY" : "ECONOMIC_RUNTIME_REGISTRY", row);
        test.assertTrue(!recipes.isEmpty() && !studies.isEmpty(), "Native recipe/research registries must be loaded");
        test.assertTrue(testRecipes.isEmpty() && testStudies.isEmpty() && testResearchResources.isEmpty() && testGrowthResources.isEmpty(),
          "Natural acceptance must not load fixture-only recipes, research or growth profiles: " + row);
        test.assertTrue(testItems.isEmpty() && testBlocks.isEmpty() && testTiles.isEmpty() && !testProvider,
          "Natural acceptance must not register the test addon provider or its test items/blocks: " + row);
    }

    private static boolean fixtureId(ResourceLocation id) {
        return id.getNamespace().startsWith("colonyautopilot_") || id.getPath().startsWith("fixture_");
    }

    private static Map<String, Long> counts(List<ResourceLocation> ids) {
        var result = new TreeMap<String, Long>();
        for (var id : ids) result.merge(id.getNamespace(), 1L, Long::sum);
        return result;
    }
}
