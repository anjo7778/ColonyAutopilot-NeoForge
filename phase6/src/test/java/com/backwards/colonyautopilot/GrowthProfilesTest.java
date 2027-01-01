// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class GrowthProfilesTest
{
    @BeforeAll
    static void bootstrap()
    {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    @Test
    void preservesLegacyOrderAndAnIntentionalEmptyPlanAcrossSelections()
    {
        final var legacy = List.of(new GrowthDirector.ResolvedStep(Blocks.STONE, "one", 3, 1),
          new GrowthDirector.ResolvedStep(Blocks.DIRT, "two", 4, 6));
        final var profile = profile("core", true, Set.of(), objective("one", "core", "minecraft:stone", 2, 0, 80, List.of(), null));
        final var catalog = Map.of(profile.id(), profile);
        assertEquals(legacy, GrowthProfiles.combine(legacy, selection(GrowthProfileSettings.Mode.DEFAULT), catalog).steps());
        final var extended = GrowthProfiles.combine(legacy, selection(GrowthProfileSettings.Mode.EXTEND), catalog).steps();
        assertEquals(legacy, extended.subList(0, 2));
        assertEquals(3, extended.size());
        assertTrue(GrowthProfiles.combine(List.of(), selection(GrowthProfileSettings.Mode.EXTEND), catalog).steps().isEmpty());
        final var replacement = GrowthProfiles.combine(List.of(), selection(GrowthProfileSettings.Mode.REPLACE, profile.id()), catalog);
        assertEquals(List.of("test:one"), replacement.steps().stream().map(step -> step.origin().id().toString()).toList());
        assertEquals(legacy, GrowthProfiles.combine(legacy, selection(GrowthProfileSettings.Mode.REPLACE, id("test:removed")), catalog).steps());
    }

    @Test
    void mergesEqualGoalsButKeepsSeparateLocationsAndStableConflictPrecedence()
    {
        final var first = profile("first", false, Set.of(),
          objective("a", "first", "minecraft:stone", 1, 2, 40, List.of(), null),
          objective("conflict", "first", "minecraft:sand", 1, 0, 50, List.of(), null));
        final var second = profile("second", false, Set.of(),
          objective("b", "second", "minecraft:stone", 1, 2, 90, List.of(), null),
          objective("west", "second", "minecraft:stone", 1, 2, 20, List.of(), new GrowthProfiles.Region(-40, -30, -10, -10)),
          objective("conflict", "second", "minecraft:gravel", 1, 0, 99, List.of(), null));
        final var view = GrowthProfiles.combine(
          List.of(new GrowthDirector.ResolvedStep(Blocks.DIRT, "legacy", 0, 1)), selection(GrowthProfileSettings.Mode.COMBINE, first.id(), second.id()),
          Map.of(first.id(), first, second.id(), second));
        assertEquals(List.of("test:b", "test:conflict", "test:west"), view.steps().stream().filter(step -> step.origin() != null)
          .map(step -> step.origin().id().toString()).toList());
        assertEquals(Blocks.SAND, view.steps().get(2).hut());
        assertTrue(view.status().stream().anyMatch(line -> line.contains("Conflicting objective test:conflict")));
    }

    @Test
    void adaptiveModeUsesSelectedProfilesAndLeavesTheLegacyPlanAvailableForRollback()
    {
        final var legacy = List.of(new GrowthDirector.ResolvedStep(Blocks.DIRT, "legacy", 0, 1));
        final var declared = profile("core", true, Set.of(), objective("one", "core", "minecraft:stone", 1, 0, 80, List.of(), null));
        final var catalog = Map.of(declared.id(), declared);
        assertTrue(GrowthProfiles.combine(legacy, GrowthProfileSettings.Selection.IMPLICIT, catalog, true).steps().isEmpty());
        final var selected = selection(GrowthProfileSettings.Mode.EXTEND, declared.id());
        final var adaptive = GrowthProfiles.combine(legacy, selected, catalog, true);
        assertEquals(List.of(declared.id()), adaptive.steps().stream().map(step -> step.origin().profile()).toList());
        assertEquals(legacy.getFirst(), GrowthProfiles.combine(legacy, selected, catalog).steps().getFirst());
    }

    @Test
    void playerOverridesArePerColonyAndSurviveSavedDataRoundTrip()
    {
        final var settings = new GrowthProfileSettings();
        final var choice = new GrowthProfileSettings.Selection(GrowthProfileSettings.Mode.CUSTOMIZE, List.of(id("test:extra")),
          Map.of(id("minecraft:stone"), new GrowthProfileSettings.Override(0, -1),
            id("minecraft:dirt"), new GrowthProfileSettings.Override(2, 80, "Caledonia")));
        settings.update(7, choice);
        settings.update(8, selection(GrowthProfileSettings.Mode.DEFAULT));
        final var registries = HolderLookup.Provider.create(Stream.empty());
        final var resumed = GrowthProfileSettings.load(settings.save(new CompoundTag(), registries), registries);
        assertEquals(choice, resumed.selection(7));
        assertEquals(GrowthProfileSettings.Mode.DEFAULT, resumed.selection(8).mode());
        assertEquals(GrowthProfileSettings.Selection.IMPLICIT, resumed.selection(9));
        final var legacy = List.of(new GrowthDirector.ResolvedStep(Blocks.STONE, "one", 3, 1),
          new GrowthDirector.ResolvedStep(Blocks.DIRT, "two", 4, 6));
        final var view = GrowthProfiles.combine(legacy, resumed.selection(7), Map.of());
        assertEquals(1, view.steps().size());
        assertEquals(Blocks.DIRT, view.steps().getFirst().hut());
        assertEquals(2, view.steps().getFirst().targetCount());
        assertEquals(80, GrowthProfiles.priority(view, view.steps().getFirst()));
    }

    @Test
    void recognizesHardCyclesAndLetsSatisfiedAlternativesPass()
    {
        final var stone = new GrowthProfiles.BuildingNeed(id("minecraft:stone"), 1, 1);
        final var dirt = new GrowthProfiles.BuildingNeed(id("minecraft:dirt"), 1, 1);
        final var capacity = new GrowthProfiles.CapacityNeed("housing", 2);
        final var a = objective("one", "loop", "minecraft:stone", 1, 0, 50, List.of(List.of(dirt)), null);
        final var b = objective("two", "loop", "minecraft:dirt", 1, 0, 50, List.of(List.of(stone)), null);
        final var optional = objective("alternative", "loop", "minecraft:gravel", 1, 0, 50, List.of(List.of(stone, capacity)), null);
        final var profile = profile("loop", true, Set.of(), a, b, optional);
        final var view = GrowthProfiles.combine(List.of(), selection(GrowthProfileSettings.Mode.REPLACE, profile.id()), Map.of(profile.id(), profile));
        assertNotNull(GrowthProfiles.cycle(a, view));
        assertNull(GrowthProfiles.cycle(optional, view));
        assertNull(GrowthProfiles.firstMissing(optional.requirements(), requirement -> requirement.equals(capacity) ? null : "missing stone"));
        assertEquals("missing", GrowthProfiles.firstMissing(a.requirements(), requirement -> "missing"));
    }

    @Test
    void validatesGameModAndApiRequirementsBeforeApplyingAProfile()
    {
        final String json = """
            {"schemaVersion":1,"id":"test:rules","minimumApi":1,"requiresMods":["minecolonies"],
             "requiresVersions":{"minecraft":"1.21.1","minecolonies":"1.1.1403"}}
            """;
        final var installed = Map.of("minecraft", "1.21.1", "minecolonies", "1.1.1403");
        final java.util.function.Function<String, RegisteredHuts.Resolution> huts = hut -> fail("No objective should be parsed in this unit test");
        assertEquals("No valid objectives or exclusions", assertThrows(IllegalArgumentException.class,
          () -> GrowthProfileDefinition.parse(json, id("test:rules"), huts, installed::containsKey, installed::get)).getMessage());
        assertEquals("Unavailable required version minecolonies 1.1.1500", assertThrows(IllegalArgumentException.class,
          () -> GrowthProfileDefinition.parse(json.replace("1.1.1403", "1.1.1500"), id("test:rules"), huts, installed::containsKey, installed::get)).getMessage());
        assertEquals("Growth profile requires Autopilot API 2", assertThrows(IllegalArgumentException.class,
          () -> GrowthProfileDefinition.parse(json.replace("\"minimumApi\":1", "\"minimumApi\":2"), id("test:rules"), huts,
            installed::containsKey, installed::get)).getMessage());
    }

    private static GrowthProfileSettings.Selection selection(final GrowthProfileSettings.Mode mode, final ResourceLocation... profiles)
    {
        return new GrowthProfileSettings.Selection(mode, List.of(profiles), Map.of());
    }

    private static GrowthProfiles.Profile profile(final String name, final boolean auto, final Set<ResourceLocation> exclusions,
      final GrowthProfiles.Objective... objectives)
    {
        return new GrowthProfiles.Profile(id("test:" + name), name, auto, exclusions, List.of(objectives));
    }

    private static GrowthProfiles.Objective objective(final String name, final String profile, final String hut, final int count,
      final int population, final int priority, final List<List<GrowthProfiles.Requirement>> requirements, final GrowthProfiles.Region region)
    {
        return new GrowthProfiles.Objective(id("test:" + name), id("test:" + profile), id(hut), name, count, 0, population, priority, requirements,
          List.of(), region);
    }

    private static ResourceLocation id(final String value)
    {
        return ResourceLocation.parse(value);
    }
}
