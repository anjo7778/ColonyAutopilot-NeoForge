// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.api;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static com.backwards.colonyautopilot.api.AddonApi.*;
import static org.junit.jupiter.api.Assertions.*;

class AddonApiTest
{
    private static final ColonyRef COLONY = new ColonyRef(ResourceLocation.parse("minecraft:overworld"), 7);
    private static final ResourceLocation ID = ResourceLocation.parse("example_addon:main");
    private static final ResourceLocation HUT = ResourceLocation.parse("minecolonies:blockhutbuilder");

    @Test
    void notificationsUseBoundedStableStateAndAnOptionalCompatibleAccessMethod() throws ReflectiveOperationException
    {
        final var notice = new Notification(ID, Capability.RESEARCH, "waiting/iron", "Needs\nthree iron", false);
        assertEquals("Needs three iron", notice.detail());
        assertFalse(notice.actionable());
        assertThrows(IllegalArgumentException.class, () -> new Notification(ID, Capability.RESEARCH, "", "A blocker", true));
        assertThrows(IllegalArgumentException.class, () -> new Notification(ID, Capability.RESEARCH, "tick\n1", "A blocker", true));
        assertThrows(IllegalArgumentException.class, () -> new Notification(ID, Capability.RESEARCH, "x".repeat(161), "A blocker", true));
        assertThrows(IllegalArgumentException.class, () -> new Notification(ID, Capability.RESEARCH, "working", " ", false));
        assertTrue(Access.class.getMethod("notifyState", ColonyRef.class, Notification.class).isDefault(),
          "Existing addon Access implementers must not gain a new abstract requirement");
    }

    @Test
    void requestsKeepSnapshotsOfPositionsCollectionsAndMeasurements()
    {
        final var anchor = new BlockPos.MutableBlockPos(4, 65, 4);
        final var region = new Region(ID, BlockPos.ZERO, anchor);
        final var styles = new ArrayList<>(List.of("Caledonia"));
        final var requirements = new ArrayList<>(List.of(new Requirement(RequirementType.POPULATION, null, 2, null)));
        final var objective = new Construction(HUT, 1, 2, anchor, styles);
        final var request = new Request(COLONY, ID, 55, objective, region, requirements);
        anchor.set(20, 80, 20);
        styles.clear();
        requirements.clear();
        final var measurements = new HashMap<>(java.util.Map.of("stock", 5L));
        final var result = new Result(State.ACCEPTED, "safe\nsummary", measurements);
        measurements.put("stock", 20L);
        assertEquals(new BlockPos(4, 65, 4), region.max());
        assertEquals(region.max(), objective.anchor());
        assertTrue(region.contains(objective.anchor()), "Territory edges are inclusive");
        assertEquals(List.of("Caledonia"), objective.styles());
        assertEquals(1, request.requirements().size());
        assertEquals(5L, result.measurements().get("stock"));
        assertEquals("safe summary", result.detail());
    }

    @Test
    void rejectUnsafeOrUnschedulableValuesAtTheApiBoundary()
    {
        final var region = new Region(ID, BlockPos.ZERO, new BlockPos(5, 80, 5));
        assertThrows(IllegalArgumentException.class, () -> new Request(COLONY, ID, 100,
          new Construction(HUT, 1, 1, new BlockPos(6, 65, 4), List.of()), region, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Construction(HUT, 1, 1, BlockPos.ZERO, List.of("../path")));
        assertThrows(IllegalArgumentException.class, () -> new Construction(HUT, 0, 1, null, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Resource(HUT, 1, ResourceUse.DELIVER, null));
        assertThrows(IllegalArgumentException.class, () -> new Region(ID, BlockPos.ZERO, new BlockPos(4_097, 90, 4)));
        assertThrows(IllegalArgumentException.class, () -> new Requirement(RequirementType.RESEARCH, ID, 1, null));
        assertThrows(IllegalArgumentException.class, () -> new Strategic(ID, new Strategic(ID, new Research(ID, ID))));
    }

    @Test
    void incidentObservationsDistinguishKnownClearFactsFromUnavailableFacts()
    {
        final var clear = new IncidentObservation(NATIVE_RAID_INCIDENT, false, 300);
        final var active = new IncidentObservation(NATIVE_RAID_INCIDENT, true, 301);
        assertFalse(clear.active());
        assertTrue(active.active());
        assertEquals(1, active.observedAtTick() - clear.observedAtTick());
        assertThrows(IllegalArgumentException.class, () -> new IncidentObservation(NATIVE_RAID_INCIDENT, false, -1));
    }

    @Test
    void progressionIsOptInAndQueriesAreScopedToRegisteredIdentifiersAndActualBounds()
    {
        final Provider legacy = java.util.Set::of;
        final var query = new ProgressionQuery(ProgressionKind.BUILDING_LEVEL, HUT, 1);
        final var capacity = new CapacityQuery(HUT, ResourceLocation.parse("minecolonies:builder"), 3, 3);
        assertEquals(ProgressionDecision.NATIVE, legacy.progression(COLONY, query));
        assertTrue(legacy.workerCapacity(COLONY, capacity).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new ProgressionQuery(ProgressionKind.BUILDING_LEVEL, HUT, 0));
        assertThrows(IllegalArgumentException.class, () -> new CapacityQuery(HUT, capacity.job(), 3, MAX_WORKERS + 1));
    }

    @Test
    void providerStudyDetailsKeepAnImmutableBoundedNativePreview()
    {
        final var study = new Research(ID, ResourceLocation.parse("example_addon:main/paper"));
        final var items = new ArrayList<>(List.of(ResourceLocation.parse("minecraft:paper")));
        final var costs = new ArrayList<>(List.of(new ResearchCost(2, items, false)));
        final var effect = new ResearchEffect(ResourceLocation.parse("minecolonies:effects/blockhutfletcher"), 1.0);
        final var detail = new ResearchDetails(study, State.STARTED, "Native study", 1, 3, 7, null,
          List.of(new ResearchCondition(ResourceLocation.parse("minecolonies:building"), "A built University", true)), costs, List.of(effect), false);
        items.clear();
        costs.clear();
        assertEquals(2, detail.costs().getFirst().count());
        assertEquals(List.of(ResourceLocation.parse("minecraft:paper")), detail.costs().getFirst().items());
        assertEquals(3, detail.progress());
        assertEquals(effect, detail.effects().getFirst());
        assertTrue(detail.conditions().getFirst().satisfied());
        assertTrue(((Provider) java.util.Set::of).researchStudies().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new ResearchEffect(effect.id(), Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new ResearchCost(2, java.util.Collections.nCopies(17, ID), false));
    }

    @Test
    void adapterWorkRequiresDistinctScopedPortsAndSnapshotsTheRecipeGrid()
    {
        final var source = new BlockPos.MutableBlockPos(1, 64, 1);
        final var target = new BlockPos(3, 64, 3);
        final var region = new Region(ID, BlockPos.ZERO, new BlockPos(4, 90, 4));
        final var cells = new ArrayList<>(List.of(new RecipeCell(ResourceLocation.parse("minecraft:oak_log"))));
        final var recipe = new AdapterRecipe(ResourceLocation.parse("minecraft:oak_planks"), 1, 1, cells);
        final var work = new AdapterWork(ID, AdapterKind.PRODUCTION, recipe.recipe(), 4, source, target);
        assertEquals(Capability.RESOURCES, work.capability());
        assertDoesNotThrow(() -> new Request(COLONY, ID, 50, work, region, List.of()));
        cells.clear();
        source.set(500, 400, 500);
        assertEquals(new BlockPos(1, 64, 1), work.source());
        assertEquals(1, recipe.cells().size());
        assertThrows(IllegalArgumentException.class, () -> new Request(COLONY, ID, 50,
          new AdapterWork(ID, AdapterKind.TRANSPORT, recipe.recipe(), 1, source, target), region, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new AdapterWork(ID, AdapterKind.TRANSPORT, recipe.recipe(), 1, target, target));
        assertThrows(IllegalArgumentException.class, () -> new AdapterCapability(ID, AdapterKind.TRANSPORT, ID, Direction.UP, ID, Direction.UP, recipe));
    }
}
