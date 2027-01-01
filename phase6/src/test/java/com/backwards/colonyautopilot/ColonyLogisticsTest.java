// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.requestsystem.request.RequestState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColonyLogisticsTest
{
    @Test
    void restartedScanKeepsTheOriginalAgeAndDropsCompletedDeliveries()
    {
        final Map<String, Long> saved = Map.of("ongoing", 120L, "delivered", 150L);
        assertEquals(Map.of("ongoing", 120L, "new", 500L),
          ColonyLogistics.firstSeen(saved, Set.of("ongoing", "new"), 500L, false));
    }

    @Test
    void partialScansKeepPreviouslyObservedDeliveriesAndClampClockSkew()
    {
        final Map<String, Long> saved = Map.of("seen-later", 600L, "beyond-scan", 60L);
        assertEquals(Map.of("seen-later", 500L, "beyond-scan", 60L),
          ColonyLogistics.firstSeen(saved, Set.of("seen-later"), 500L, true));
    }

    @Test
    void cancelledFailedAndResolvedDeliveryLeavesDoNotReserveWarehouseStock()
    {
        assertTrue(ColonyLogistics.isOpen(RequestState.IN_PROGRESS));
        assertTrue(ColonyLogistics.isOpen(RequestState.FOLLOWUP_IN_PROGRESS));
        assertFalse(ColonyLogistics.isOpen(RequestState.RESOLVED));
        assertFalse(ColonyLogistics.isOpen(RequestState.COMPLETED));
        assertFalse(ColonyLogistics.isOpen(RequestState.CANCELLED));
        assertFalse(ColonyLogistics.isOpen(RequestState.FAILED));
    }

    @Test
    void statusDistinguishesStorageExhaustionSupplyWaitsAndAnOverdueCourierQueue()
    {
        final var snapshot = new ColonyLogistics.Snapshot(1, 36, 0, 5, false, 2, 2, 1, 2, 8, 8,
          0, 7, 3, 2, 5, false, List.of(), List.of("axe (tier 1–2)"),
          new ColonyLogistics.Routing(1, 2, Map.of(LogisticsPriority.EMERGENCY, 1, LogisticsPriority.RESEARCH, 2, LogisticsPriority.FORECAST, 1)), Map.of());
        final List<String> status = ColonyLogistics.describe(snapshot);
        assertTrue(status.stream().anyMatch(line -> line.contains("0 empty of 36")));
        assertTrue(status.stream().anyMatch(line -> line.contains("5 occupied slots")));
        assertTrue(status.stream().anyMatch(line -> line.contains("7 awaiting a source, 3 native crafting tasks")));
        assertTrue(status.stream().anyMatch(line -> line.contains("Consider a Warehouse upgrade")));
        assertTrue(status.stream().anyMatch(line -> line.contains("delivery is overdue")));
        assertTrue(status.stream().anyMatch(line -> line.contains("axe (tier 1–2)")));
        assertTrue(status.stream().anyMatch(line -> line.contains("1 awaiting pickup at a Warehouse")));
        assertTrue(status.stream().anyMatch(line -> line.contains("2 open delivery routes have an unloaded endpoint")));
        assertTrue(status.stream().anyMatch(line -> line.contains("2 loaded, 1 available")));
        assertTrue(status.stream().anyMatch(line -> line.contains("1 emergency food or supplies, 2 research, 1 forecast stock")));
    }

    @Test
    void anIncompleteScanDoesNotRecommendUpgradesFromAnUnrepresentativeSample()
    {
        final var snapshot = new ColonyLogistics.Snapshot(1, 36, 0, 0, true, 0, 0, 0, 0, 4, 0,
          0, 0, 0, 0, 0, true, List.of(), List.of(), new ColonyLogistics.Routing(0, 0, Map.of()), Map.of());
        final List<String> status = ColonyLogistics.describe(snapshot);
        assertTrue(status.stream().anyMatch(line -> line.contains("counts are partial")));
        assertFalse(status.stream().anyMatch(line -> line.contains("Consider a Warehouse upgrade") || line.contains("needs a Courier")));
    }

    @Test
    void recentNativeActivityDistinguishesCraftingAndCourierStalls()
    {
        assertTrue(ColonyEconomy.activityReport(1200, 0, 24, 4, 0).contains("crafting tasks pending"));
        assertTrue(ColonyEconomy.activityReport(1200, 16, 0, 0, 3).contains("Courier queues pending"));
        assertFalse(ColonyEconomy.activityReport(1200, 16, 24, 4, 3).contains("pending"));
        assertFalse(ColonyEconomy.activityReport(1200, 0, 0, 0, 0).contains("pending"));
    }
}
