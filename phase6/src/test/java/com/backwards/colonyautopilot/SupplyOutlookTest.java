// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class SupplyOutlookTest {
    private static final SupplyOutlook.Route FIRST = new SupplyOutlook.Route("order-1","8 spruce logs",-1);

    private static SupplyOutlook.Sample reading(int food,int served,boolean partial,SupplyOutlook.Route route) {
        return new SupplyOutlook.Sample(food,served,6,1,3,18,1,
            route != null && route.matchingCargo() ? 1 : 0,0,1,partial,route);
    }

    @Test void compareOnlyFreeMenuStockToObservedPortions() {
        var stock = SupplyOutlook.update(null,1,reading(5,10,false,FIRST));
        assertTrue(stock.lowMenuStock());
        assertTrue(stock.meals().contains("0.5 days"));
        assertFalse(SupplyOutlook.update(null,2,reading(10,10,false,FIRST)).lowMenuStock());
        assertTrue(SupplyOutlook.update(null,2,reading(Integer.MAX_VALUE,1,false,FIRST)).meals().contains("10+ days"));
    }

    @Test void missingHistoryAndTruncatedScansGiveNoAuthority() {
        assertFalse(SupplyOutlook.update(null,1,reading(0,0,false,FIRST)).lowMenuStock());
        assertFalse(SupplyOutlook.update(null,1,reading(-1,10,false,FIRST)).lowMenuStock());
        var a = SupplyOutlook.update(null,2,reading(0,10,true,FIRST));
        var b = SupplyOutlook.update(a,1402,reading(0,10,true,FIRST));
        assertFalse(b.stalled());
        assertFalse(b.lowMenuStock());
        assertTrue(b.meals().contains("uncertain"));
        assertFalse(SupplyOutlook.update(b,3002,reading(0,10,false,FIRST)).stalled());
    }

    @Test void anAssignedParcelIsNeitherStockNorReceipt() {
        var inFlight = new SupplyOutlook.Route("order-1","8 spruce logs",24);
        var sample = SupplyOutlook.update(null,1,reading(0,9,false,inFlight));
        assertTrue(sample.lowMenuStock());
        assertTrue(sample.lines().stream().anyMatch(line -> line.contains("1 with matching cargo") && line.contains("unconfirmed")));
        assertTrue(sample.lines().stream().anyMatch(line -> line.contains("6 seed") && line.contains("18 construction") && line.contains("1 free coal")));
    }

    @Test void refreshOncePerUnchangedRoute() {
        var before = SupplyOutlook.update(null,100,reading(1,8,false,FIRST));
        var still = SupplyOutlook.update(before,1299,reading(3,8,false,FIRST));
        assertFalse(still.stalled());
        var stale = SupplyOutlook.update(still,1300,reading(0,9,false,FIRST));
        assertTrue(stale.refreshDue(still));
        assertTrue(stale.lines().stream().anyMatch(s -> s.contains("check pickup")));
        assertFalse(SupplyOutlook.update(stale,1500,reading(4,9,false,FIRST)).refreshDue(stale));
        var cargo = new SupplyOutlook.Route(FIRST.token(),FIRST.load(),24);
        var picked = SupplyOutlook.update(stale,1500,reading(0,9,false,cargo));
        assertFalse(picked.stalled());
        var held = SupplyOutlook.update(picked,2700,reading(0,9,false,cargo));
        assertTrue(held.refreshDue(picked));
        assertTrue(held.lines().stream().anyMatch(s -> s.contains("receiving space")));
    }

    @Test void advancingAvoidsAFalseStallButPacingDoesNot() {
        var a = new SupplyOutlook.Route("order-3","8 planks",28);
        var b = new SupplyOutlook.Route("order-3","8 planks",24);
        var start = SupplyOutlook.update(null,1,reading(1,3,false,a));
        var progress = SupplyOutlook.update(start,1301,reading(1,3,false,b));
        assertFalse(progress.stalled());
        var back = SupplyOutlook.update(progress,1901,reading(1,3,false,a));
        var stuck = SupplyOutlook.update(back,2501,reading(1,3,false,b));
        assertTrue(stuck.refreshDue(back));
        assertEquals(24,stuck.closest());
    }

    @Test void identityRollbackAndObservationGapsClearWait() {
        var prior = SupplyOutlook.update(null,400,reading(0,9,false,FIRST));
        var second = new SupplyOutlook.Route("order-2",FIRST.load(),-1);
        assertFalse(SupplyOutlook.update(prior,1900,reading(0,9,false,second)).stalled());
        assertFalse(SupplyOutlook.update(prior,1900,reading(0,9,false,null)).stalled());
        assertFalse(SupplyOutlook.update(prior,2800,reading(0,9,false,FIRST)).stalled());
        assertEquals(100,SupplyOutlook.update(prior,100,reading(0,9,false,FIRST)).since());
    }

    @Test void unavailableBenchIsNotAStalledRack() {
        var wait = KitchenRecovery.waiting(40,"awaiting an idle Builder");
        assertTrue(wait.report().contains("idle Builder"));
        assertFalse(wait.report().contains("logs"));
        assertFalse(KitchenRecovery.observe(wait,13,1800,0,0).stalled());
    }

    @Test void fuelUsesNativeBurnUnitsAndRetainsTheManualLimit() {
        assertEquals(1,SupplyOutlook.fuelUnits(1600,1600));
        assertEquals(2,SupplyOutlook.fuelUnits(1601,1600));
        assertEquals(0,SupplyOutlook.fuelUnits(1600,0));
        assertEquals(0,SupplyOutlook.fuelUnits(-1,1600));
        assertEquals(24,SupplyOutlook.fuelTarget(4,100,false));
        assertEquals(27,SupplyOutlook.fuelTarget(4,3,true));
        assertEquals(48,SupplyOutlook.fuelTarget(250,Integer.MAX_VALUE,true));
    }
}
