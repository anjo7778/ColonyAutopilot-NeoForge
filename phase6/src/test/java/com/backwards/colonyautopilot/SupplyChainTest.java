// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.backwards.colonyautopilot.SupplyChain.State.*;
import static org.junit.jupiter.api.Assertions.*;

class SupplyChainTest
{
    @Test
    void adaptiveReservesFollowUpcomingDemandWithinConfiguredBounds()
    {
        assertEquals(0, ColonyEconomy.adaptiveFloor(0, 128));
        assertEquals(16, ColonyEconomy.adaptiveFloor(16, 0));
        assertEquals(21, ColonyEconomy.adaptiveFloor(16, 17));
        assertEquals(32, ColonyEconomy.adaptiveFloor(16, 1024));
    }

    @Test
    void aFuelItemCanCoverSeveralBatchesAndASecondFuelItemIsRequiredBeyondItsBurnTime()
    {
        final var recipe = new SupplyChain.Recipe<>("furnace", 1, Map.of("ore", 1), "coal", batches -> (batches + 7) / 8);
        final var planner = planner(Map.of("iron", List.of(recipe)));
        assertEquals(PRODUCIBLE, planner.plan("iron", 8, Map.of("ore", 8, "coal", 1)).state());
        assertEquals(UNKNOWN, planner.plan("iron", 9, Map.of("ore", 9, "coal", 1)).state());
        assertEquals(PRODUCIBLE, planner.plan("iron", 9, Map.of("ore", 9, "coal", 2)).state());
    }

    @Test
    void resolvesTheChainFromWholeRecipeBatches()
    {
        final var planner = planner(Map.of("plank", List.of(recipe("saw", 4, Map.of("log", 1))),
          "sticks", List.of(recipe("cut", 4, Map.of("plank", 2)))));
        final var result = planner.plan("sticks", 12, Map.of("log", 2));
        assertEquals(PRODUCIBLE, result.state());
        assertEquals(List.of("saw", "cut"), result.recipes());
    }

    @Test
    void failedPathDoesNotReserveStockNeededByAnotherRecipe()
    {
        final Map<String, Integer> firstInputs = new LinkedHashMap<>();
        firstInputs.put("wood", 1);
        firstInputs.put("unobtainable", 1);
        final var planner = planner(Map.of("frame", List.of(recipe("blocked", 1, firstInputs), recipe("achievable", 1, Map.of("wood", 1)))));
        assertEquals(List.of("achievable"), planner.plan("frame", 1, Map.of("wood", 1)).recipes());
    }

    @Test
    void unrelatedBranchesCannotEachSpendTheSameItem()
    {
        final var planner = planner(Map.of("frame", List.of(recipe("frame", 1, Map.of("hinge", 1, "joint", 1))),
          "hinge", List.of(recipe("hinge", 1, Map.of("iron", 1))), "joint", List.of(recipe("joint", 1, Map.of("iron", 1)))));
        assertEquals(UNKNOWN, planner.plan("frame", 1, Map.of("iron", 1)).state());
        assertEquals(PRODUCIBLE, planner.plan("frame", 1, Map.of("iron", 2)).state());
    }

    @Test
    void identifiesCyclesAndSelectsAReachableAlternative()
    {
        final var cycle = recipe("recycle", 1, Map.of("stick", 1));
        assertTrue(planner(Map.of("stick", List.of(cycle))).plan("stick", 1, Map.of()).why().contains("cycle"));
        assertEquals(List.of("cut"), planner(Map.of("stick", List.of(cycle, recipe("cut", 4, Map.of("plank", 2)))))
          .plan("stick", 1, Map.of("plank", 2)).recipes());
    }

    @Test
    void preservesTheSourceOfProgressionAndPlayerActionBlockers()
    {
        final var planner = new SupplyChain<String, String>(name -> switch (name)
        {
            case "glowing block" -> new SupplyChain.Sources<>(List.of(recipe("fuse", 1, Map.of("fuel", 1))), UNKNOWN, "no supplier");
            case "fuel" -> new SupplyChain.Sources<>(List.of(), BLOCKED_BY_PROGRESSION, "Nether Worker needs a portal");
            default -> new SupplyChain.Sources<>(List.of(), PLAYER_ACTION_REQUIRED, "player supplies the key");
        }, name -> name);
        assertEquals(BLOCKED_BY_PROGRESSION, planner.plan("glowing block", 1, Map.of()).state());
        assertTrue(planner.plan("glowing block", 1, Map.of()).why().contains("portal"));
        assertEquals(PLAYER_ACTION_REQUIRED, planner.plan("key", 1, Map.of()).state());
        assertEquals(AVAILABLE, planner.plan("key", 1, Map.of("key", 1)).state());
    }

    @Test
    void reserveFloorIsDeductedOnceAcrossEquivalentVariants()
    {
        final var stock = new LinkedHashMap<>(Map.of("oak1", 3, "oak2", 4, "stone", 5));
        ColonyEconomy.reserveFloors(stock, Map.of("oak", 5), name -> name.startsWith("oak") ? "oak" : name);
        assertEquals(2, stock.get("oak1") + stock.get("oak2"));
        assertEquals(5, stock.get("stone"));
    }

    @Test
    void projectsShareStockAndAnInfeasibleProjectDoesNotConsumeIt()
    {
        final var planner = planner(Map.of("plank", List.of(recipe("saw", 4, Map.of("log", 1)))));
        final Map<String, Integer> blocked = new LinkedHashMap<>();
        blocked.put("log", 1);
        blocked.put("unknown", 1);
        final var results = planner.planProjects(List.of(blocked, Map.of("plank", 4), Map.of("log", 1)), Map.of("log", 1));
        assertEquals(List.of(UNKNOWN, PRODUCIBLE, UNKNOWN), results.stream().map(SupplyChain.Decision::state).toList());
    }

    @Test
    void partialStockRefillUsesNewIngredientsAndCannotSpendItsExistingBufferTwice()
    {
        final var planner = planner(Map.of("plank", List.of(recipe("saw", 4, Map.of("log", 1)))));
        final var stock = Map.of("plank", 20, "log", 2);
        final var results = planner.planProjects(List.of(Map.of("log", 1), Map.of("plank", 4), Map.of("log", 1)), stock, index -> index == 1);
        assertEquals(List.of(AVAILABLE, PRODUCIBLE, UNKNOWN), results.stream().map(SupplyChain.Decision::state).toList());
        assertEquals(List.of("saw"), results.get(1).recipes(), "A partial buffer still needs an actual paid batch for its additional refill");
        assertEquals(Map.of("plank", 20, "log", 2), stock, "Planning never changes real inventory");
        final var unfunded = planner.planProjects(List.of(Map.of("plank", 4), Map.of("plank", 20)), Map.of("plank", 20), index -> index == 0);
        assertEquals(List.of(UNKNOWN, AVAILABLE), unfunded.stream().map(SupplyChain.Decision::state).toList(), "An unfunded refill releases its buffer reservation for other work");
    }

    @Test
    void rollsBackNestedProductionAndCarriesOnlyCommittedSurplusBetweenProjects()
    {
        final var unavailable = new LinkedHashMap<String, Integer>();
        unavailable.put("plank", 5);
        unavailable.put("unavailable fastener", 1);
        final var abandoned = new LinkedHashMap<String, Integer>();
        abandoned.put("frame", 1);
        abandoned.put("unavailable fitting", 1);
        final var planner = planner(Map.of(
          "frame", List.of(recipe("decorated", 1, unavailable), recipe("plain", 1, Map.of("plank", 2))),
          "plank", List.of(recipe("saw", 4, Map.of("log", 1)))));
        final var stock = new LinkedHashMap<>(Map.of("log", 2, "plank", 1));
        final var results = planner.planProjects(List.of(abandoned, Map.of("frame", 1), Map.of("plank", 3), Map.of("log", 1), Map.of("plank", 1)), stock);
        assertEquals(List.of(UNKNOWN, PRODUCIBLE, AVAILABLE, AVAILABLE, UNKNOWN), results.stream().map(SupplyChain.Decision::state).toList());
        assertEquals(List.of("saw", "plain"), results.get(1).recipes());
        assertEquals(Map.of("log", 2, "plank", 1), stock);
    }

    @Test
    void boundedPlannerStopsOnADeepDependencyChain()
    {
        final var planner = new SupplyChain<Integer, Integer>(item -> new SupplyChain.Sources<>(
          List.of(new SupplyChain.Recipe<>(item, 1, Map.of(item + 1, 1))), UNKNOWN, "cannot source"), Object::toString);
        assertTrue(planner.plan(0, 1, Map.of(1000, 1)).why().contains("search limit"));
    }

    @Test
    void passiveGatheringIsNotAConfirmedIngredientForScheduledProduction()
    {
        final var planner = new SupplyChain<String, String>(item -> item.equals("soul sand")
          ? new SupplyChain.Sources<>(List.of(), PRODUCIBLE, "possible expedition loot")
          : new SupplyChain.Sources<>(List.of(recipe("process", 1, Map.of("soul sand", 1))), UNKNOWN, "no supplier"), name -> name);
        assertFalse(planner.plan("soul sand", 1, Map.of()).deterministic());
        assertEquals(UNKNOWN, planner.plan("processed", 1, Map.of()).state());
    }

    private static SupplyChain<String, String> planner(final Map<String, List<SupplyChain.Recipe<String, String>>> recipes)
    {
        return new SupplyChain<>(item -> new SupplyChain.Sources<>(recipes.getOrDefault(item, List.of()), UNKNOWN, "no source for " + item), name -> name);
    }

    private static SupplyChain.Recipe<String, String> recipe(final String name, final int output, final Map<String, Integer> inputs)
    {
        return new SupplyChain.Recipe<>(name, output, inputs);
    }
}
