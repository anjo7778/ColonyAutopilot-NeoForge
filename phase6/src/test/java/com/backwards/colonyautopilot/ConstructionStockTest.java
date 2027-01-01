// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstructionStockTest
{
    @Test
    void smithPrefersTheCrewWithSpareDirtBeforeTheFirstGravelDelivery() {
        assertEquals(26, ConstructionStock.coarseDirtInputGap(52, 4, 32, 4, 64));
        assertEquals(0, ConstructionStock.coarseDirtInputGap(52, 4, 32, 82, 64));
        assertEquals(20, ConstructionStock.coarseDirtInputGap(52, 4, 32, 82, 38));
        assertEquals(0, ConstructionStock.coarseDirtInputGap(0, 4, 32, 0, 0));
        assertEquals(1, ConstructionStock.coarseDirtInputGap(1, 4, 32, 5, 34));
    }

    @Test
    void smithBillUsesThirteenGridsWithPartialDeliveriesAndStockLimits() {
        assertEquals(26, ConstructionStock.ingredientLoad(52, 4, 2, 0, 64, 64));
        assertEquals(22, ConstructionStock.ingredientLoad(48, 4, 2, 2, 64, 64));
        assertEquals(5, ConstructionStock.ingredientLoad(48, 4, 2, 2, 5, 64));
        assertEquals(0, ConstructionStock.ingredientLoad(4, 4, 2, 2, 64, 64));
    }

    @Test
    void automaticStockCanCoverTheLastEightBoardsAboveTwoStacks() {
        assertEquals(8, ConstructionStock.extraBatch(2,64,128,131,8,8));
        assertEquals(8, ConstructionStock.extraBatch(2,64,128,131,22,8));
        assertEquals(64, ConstructionStock.extraBatch(2,64,128,128,99,100));
        assertEquals(0, ConstructionStock.extraBatch(0,64,128,131,8,8));
        assertEquals(0, ConstructionStock.extraBatch(2,64,192,193,8,8));
        assertEquals(0, ConstructionStock.extraBatch(2,64,128,127,8,8));
        assertEquals(0, ConstructionStock.extraBatch(2,64,128,131,8,0));
        assertEquals(0, ConstructionStock.extraBatch(Integer.MAX_VALUE,64,128,131,8,8));
    }

    @Test
    void charcoalBatchesSpendTheStarterLogAndRespectActualBurnTime() {
        assertEquals(0, ConstructionStock.charcoalLoad(1, true, 300, 200));
        assertEquals(1, ConstructionStock.charcoalLoad(2, true, 300, 200));
        assertEquals(8, ConstructionStock.charcoalLoad(32, false, 1600, 200));
        assertEquals(2, ConstructionStock.charcoalLoad(2, false, 1600, 200));
        assertEquals(0, ConstructionStock.charcoalLoad(16, false, 0, 200));
        assertEquals(0, ConstructionStock.charcoalLoad(16, false, 1600, 0));
        assertEquals(3, ConstructionStock.charcoalLoad(16, false, 1600, 500));
    }

    @Test
    void toolSpeciesTakesPriorityOnlyBelowItsSmallReserve()
    {
        var bill = Map.of("spruce_log", 170);
        assertEquals("oak_log", ConstructionStock.preferredTimber(bill, Map.of("oak_log", 23), Map.of()));
        assertEquals("spruce_log", ConstructionStock.preferredTimber(bill, Map.of("oak_log", 24), Map.of()));
        assertEquals("birch_log", ConstructionStock.preferredTimber(bill, Map.of("oak_log", 2, "birch_log", 1), Map.of()));
        assertEquals("spruce_log", ConstructionStock.preferredTimber(bill, Map.of(), Map.of()));
        assertEquals(null, ConstructionStock.preferredTimber(Map.of("spruce_log", 0), Map.of(), Map.of()));
    }

    @Test
    void rawLogOrderNeedsTheActualLogEvenWithPlentyOfFinishedBoards()
    {
        var bill = Map.of("spruce_log", 170);
        var boards = Map.of("oak_log", 86);
        assertEquals("oak_log", ConstructionStock.preferredTimber(bill, boards, Map.of("oak_log", 9)));
        assertEquals("spruce_log", ConstructionStock.preferredTimber(bill, boards, Map.of("oak_log", 0)));
        assertEquals("oak_log", ConstructionStock.preferredTimber(Map.of(), boards, Map.of("oak_log", 1)));
    }

    @Test
    void timberSearchCoversWholeBatchesWithoutChargingSticksToASpecificTree()
    {
        assertEquals(90, ConstructionStock.plankCost("spruce_stairs", 59));
        assertEquals(6, ConstructionStock.plankCost("spruce_stairs", 1));
        assertEquals(4, ConstructionStock.plankCost("oak_fence", 3));
        assertEquals(3, ConstructionStock.plankCost("oak_slab", 5));
        assertEquals(12, ConstructionStock.plankCost("birch_log", 3));
        assertEquals(0, ConstructionStock.plankCost("stick", 4));
        assertEquals(Integer.MAX_VALUE, ConstructionStock.plankCost("spruce_stairs", Integer.MAX_VALUE));
    }

    @Test
    void onlySpecificVanillaWoodPartsPointToATree()
    {
        assertEquals("spruce_log", ConstructionStock.logFor("spruce_stairs"));
        assertEquals("dark_oak_log", ConstructionStock.logFor("dark_oak_log"));
        assertEquals("birch_log", ConstructionStock.logFor("birch_fence"));
        assertEquals(null, ConstructionStock.logFor("stick"));
        assertEquals(null, ConstructionStock.logFor("cobblestone_stairs"));
        assertEquals(null, ConstructionStock.logFor("crimson_planks"));
        assertEquals(null, ConstructionStock.logFor("stripped_oak_log"));
    }

    @Test
    void oneTripFundsOnlyTheRemainingRecipeBatches()
    {
        assertEquals(60, ConstructionStock.ingredientLoad(40, 4, 6, 0, 100, 64));
        assertEquals(10, ConstructionStock.ingredientLoad(5, 4, 6, 2, 100, 64));
        assertEquals(0, ConstructionStock.ingredientLoad(5, 4, 6, 12, 100, 64));
        assertEquals(64, ConstructionStock.ingredientLoad(Integer.MAX_VALUE, 1, 9, 0, 100, 64));
        assertEquals(5, ConstructionStock.ingredientLoad(40, 4, 6, 0, 5, 64));
        assertEquals(0, ConstructionStock.ingredientLoad(40, 0, 6, 0, 5, 64));
    }

    @Test
    void essentialWorkplaceGetsOneBillWithoutBorrowingResearchSlots()
    {
        assertEquals(1, ConstructionStock.projectLimit(4, 1, true));
        assertEquals(0, ConstructionStock.projectLimit(1, 1, true));
        assertEquals(3, ConstructionStock.projectLimit(4, 1, false));
    }

    @Test
    void activeBuildReservesOnlyTheWarehouseStockItStillNeeds()
    {
        final var warehouse = new HashMap<>(Map.of("oak_planks", 72, "cobblestone", 16));
        ConstructionStock.reserve(warehouse, ConstructionStock.missing(
          Map.of("oak_planks", 48, "cobblestone", 4), Map.of(), Map.of("oak_planks", 24, "cobblestone", 8)));
        assertEquals(Map.of("oak_planks", 48, "cobblestone", 16), warehouse);
        assertEquals(Map.of("oak_planks", 16), ConstructionStock.bestShortage(
          Map.of("oak_planks", 64, "cobblestone", 16), warehouse, List.of()));
    }

    @Test
    void oneBuilderCanCombineItsSuppliesWithWarehousesAndRestockingClearsTheHold()
    {
        final var needed = Map.of("oak_planks", 64, "cobblestone", 8);
        final var warehouse = new HashMap<>(Map.of("oak_planks", 48, "cobblestone", 8));
        final var crew = List.of(Map.of("oak_planks", 12));
        assertEquals(Map.of("oak_planks", 4), ConstructionStock.bestShortage(needed, warehouse, crew));

        warehouse.merge("oak_planks", 4, Integer::sum);
        assertTrue(ConstructionStock.bestShortage(needed, warehouse, crew).isEmpty());
    }

    @Test
    void preflightDoesNotPoolSuppliesFromTwoSeparateBuilderHuts()
    {
        final var needed = Map.of("oak_planks", 32, "cobblestone", 64);
        final var crews = List.of(Map.of("oak_planks", 32), Map.of("cobblestone", 64));
        assertEquals(Map.of("oak_planks", 32), ConstructionStock.bestShortage(needed, Map.of(), crews));
    }

    @Test
    void anOverdrawnReservationCannotCreateNegativeStock()
    {
        final var warehouse = new HashMap<>(Map.of("oak_planks", 10));
        ConstructionStock.reserve(warehouse, Map.of("oak_planks", 40));
        assertEquals(Map.of("oak_planks", 16), ConstructionStock.missing(Map.of("oak_planks", 16), warehouse, Map.of()));
    }

    @Test
    void firstBuildDoesNotBudgetTheHutBlockTwice()
    {
        assertTrue(ConstructionStock.hutAnchor(true, true, false, true));
        assertTrue(ConstructionStock.hutAnchor(true, true, true, false));
        assertFalse(ConstructionStock.hutAnchor(false, true, false, true));
        assertFalse(ConstructionStock.hutAnchor(true, false, false, true));
        assertFalse(ConstructionStock.hutAnchor(true, true, false, false));
    }

    @Test
    void stockFloorAndActiveNeedsCanBlockOneProjectWithoutBlockingIndependentWork()
    {
        final var warehouse = new HashMap<>(Map.of("oak_planks", 56, "cobblestone", 32));
        ConstructionStock.reserve(warehouse, Map.of("oak_planks", 32));
        ConstructionStock.reserve(warehouse, Map.of("oak_planks", 16));
        assertEquals(Map.of("oak_planks", 24), ConstructionStock.bestShortage(Map.of("oak_planks", 32), warehouse, List.of()));
        assertTrue(ConstructionStock.bestShortage(Map.of("cobblestone", 24), warehouse, List.of()).isEmpty());

        warehouse.merge("oak_planks", 24, Integer::sum);
        assertTrue(ConstructionStock.bestShortage(Map.of("oak_planks", 32), warehouse, List.of()).isEmpty());
    }

    @Test
    void fourUpcomingProjectsCannotEachSpendTheSameWarehouseStock()
    {
        final var warehouse = new HashMap<>(Map.of("planks", 64, "stone", 8));
        final var bills = List.of(Map.of("planks", 32), Map.of("planks", 48), Map.of("stone", 4), Map.of("planks", 16));
        assertEquals(Map.of("planks", 32), ConstructionStock.forecast(bills, warehouse));
        assertEquals(Map.of("planks", 0, "stone", 4), warehouse);
    }
}
