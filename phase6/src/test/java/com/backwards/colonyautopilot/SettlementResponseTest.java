// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import java.util.List;
import static com.backwards.colonyautopilot.HutOrderGraph.Decision.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static com.backwards.colonyautopilot.StrategicPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

final class SettlementResponseTest {
    private static final String FOOD = "focus/colonyautopilot:need/food";
    private static final String HOME = "focus/colonyautopilot:need/housing";
    private static final SettlementResponse CRISIS = SettlementResponse.assess(true,false,false,2,4,4,4,true);

    private static Goal goal(String id, State state, Horizon horizon, int score) {
        return new Goal(id, Category.PLACEMENT, horizon, state, score, id, "");
    }

    @Test void hungerDisplacesIncumbentAcrossDepartmentBoundaries() {
        var food = goal(FOOD, State.READY, Horizon.DEVELOPMENT, 91);
        var home = goal(HOME, State.READY, Horizon.DEVELOPMENT, 96);
        var sorted = CRISIS.order(rank(Policy.BALANCED, Map.of(), List.of(home,food)));
        assertEquals(food, next(sorted, CRISIS.retain(HOME, sorted), Policy.BALANCED, Map.of()).orElseThrow());
        assertTrue(CRISIS.supports(FOOD + "_delivery"));
    }

    @Test void cannotPromoteBlockedOrDelayEmergency() {
        var unavailable = goal(FOOD, State.BLOCKED, Horizon.DEVELOPMENT, 99);
        var home = goal(HOME, State.READY, Horizon.DEVELOPMENT, 50);
        var emergency = goal("incident/DEFENSE", State.READY, Horizon.IMMEDIATE, 1);
        assertEquals(home, next(CRISIS.order(List.of(unavailable,home))).orElseThrow());
        assertEquals(emergency, next(CRISIS.order(List.of(home,emergency,unavailable))).orElseThrow());
        assertTrue(next(CRISIS.order(List.of(unavailable))).isEmpty());
    }

    @Test void fullTavernNeedsAuthorisedRouteAndFedResidents() {
        assertEquals(SettlementResponse.Need.HOUSING, SettlementResponse.assess(true,false,false,0,4,4,4,true).need());
        assertEquals(SettlementResponse.NORMAL, SettlementResponse.assess(true,false,false,0,4,4,4,false));
        assertEquals(SettlementResponse.NORMAL, SettlementResponse.assess(true,false,false,1,4,4,4,true));
        assertEquals(SettlementResponse.NORMAL, SettlementResponse.assess(true,false,false,0,4,4,5,true));
        assertEquals(SettlementResponse.NORMAL, SettlementResponse.assess(true,false,false,0,3,4,4,true));
    }

    @Test void higherAuthorityAndIncompleteCensus() {
        assertEquals(SettlementResponse.NORMAL, SettlementResponse.assess(false,false,true,3,4,4,4,true));
        assertEquals(SettlementResponse.NORMAL, SettlementResponse.assess(true,true,true,3,4,4,4,true));
        assertEquals(SettlementResponse.NORMAL, SettlementResponse.assess(true,false,false,2,2,16,16,true));
        assertEquals(SettlementResponse.Need.FOOD, SettlementResponse.assess(true,false,true,1,16,16,16,true).need());
    }

    private static HutOrderGraph.Edge edge(String output, String input) {
        return new HutOrderGraph.Edge("minecraft:" + output, "minecraft:" + input);
    }

    @Test void downstreamDemandCannotBlockItsOwnFuelSource() {
        var live = List.of(edge("torch", "charcoal"));
        assertEquals(STOCK_ONLY, HutOrderGraph.assess(live, edge("charcoal", "oak_log"), null));
        assertEquals(STOCK_ONLY, HutOrderGraph.assess(live, edge("furnace", "cobblestone"), "minecraft:charcoal"));
        assertEquals(UNRELATED, HutOrderGraph.assess(live, edge("furnace", "cobblestone"), null));
        assertEquals(CYCLE, HutOrderGraph.assess(live, edge("furnace", "torch"), "minecraft:charcoal"));
    }

    @Test void stairsAndButtonsCanShareOneUpstreamTrip() {
        var stairs = edge("spruce_stairs", "spruce_planks");
        var button = edge("spruce_button", "spruce_planks");
        var logs = edge("spruce_planks", "spruce_log");
        assertEquals(ORDINARY, HutOrderGraph.assess(List.of(), stairs, null));
        for (var roots : List.of(List.of(stairs), List.of(button), List.of(stairs, button), List.of(button, stairs))) {
            assertEquals(STOCK_ONLY, HutOrderGraph.assess(roots, logs, null));
            assertEquals(CYCLE, HutOrderGraph.assess(roots, edge("spruce_planks", "spruce_planks"), null));
        }
        assertEquals(DUPLICATE, HutOrderGraph.assess(List.of(stairs, logs), logs, null));
        assertEquals(DUPLICATE, HutOrderGraph.assess(List.of(stairs, logs), edge("spruce_planks", "spruce_wood"), null));
    }

    @Test void rejectBackEdgeButAllowIndependentPaidAlternative() {
        var roots = List.of(edge("anvil", "iron_ingot"), edge("iron_ingot", "iron_block"));
        assertEquals(CYCLE, HutOrderGraph.assess(roots, edge("iron_block", "anvil"), null));
        assertEquals(CYCLE, HutOrderGraph.assess(roots, edge("iron_block", "iron_ingot"), null));
        assertEquals(STOCK_ONLY, HutOrderGraph.assess(roots, edge("iron_block", "raw_iron"), null));
        assertEquals(UNRELATED, HutOrderGraph.assess(roots, edge("bread", "wheat"), null));
    }

    @Test void existingDeadlockOrUnverifiableOrderGrantsNoAuthority() {
        var a = edge("iron_block", "iron_ingot");
        var b = edge("iron_ingot", "iron_block");
        var c = edge("charcoal", "oak_log");
        assertEquals(CYCLE, HutOrderGraph.assess(List.of(a,b), c, null));
        assertEquals(DUPLICATE, HutOrderGraph.assess(List.of(a,a), c, null));
        assertEquals(UNKNOWN, HutOrderGraph.assess(List.of(new HutOrderGraph.Edge("", "unknown")), c, null));
        assertEquals(UNKNOWN, HutOrderGraph.assess(null, c, null));
        assertEquals(UNRELATED, HutOrderGraph.assess(List.of(a,edge("torch","charcoal")), c, null));
    }

    @Test void capIncludesProposedOrder() {
        var live = new java.util.ArrayList<HutOrderGraph.Edge>();
        for (int i=1; i<HutOrderGraph.MAX_OPEN; i++) {
            live.add(edge("item"+(i-1), "item"+i));
            assertEquals(CYCLE, HutOrderGraph.assess(live, edge("item"+i, "item0"), null));
            assertEquals(STOCK_ONLY, HutOrderGraph.assess(live, edge("item"+i, "end"), null));
        }
        live.add(edge("item11", "item12"));
        assertEquals(UNKNOWN, HutOrderGraph.assess(live, edge("item12", "end"), null));
    }

    @Test void tavernStartsAReserveBeforeTheFarmRunsDry() {
        var phase = FoundingProvision.observe(4,true,true,false);
        assertTrue(phase.transition());
        assertEquals(48,phase.plotLimit(false));
        assertEquals(64,phase.plotLimit(true));
        assertTrue(phase.tend(8,0,false));
        assertTrue(phase.tend(8,8,false));
        assertFalse(phase.tend(8,9,false));
        assertTrue(phase.tend(0,2,true));
        assertEquals(4,phase.breadTarget(true));
        assertEquals(8,phase.breadTarget(false));
        assertTrue(phase.describe(0,2,true).contains("harvest"));
        assertTrue(phase.describe(0,3,true).contains("bake"));
    }

    @Test void scaleFoodBeforeTheFirstShortageAfterMovingIntoTheTavern() {
        var plan = FoundingProvision.observe(4,true,true,false);
        assertEquals(48,plan.plotLimit(false,false));
        assertEquals(64,plan.plotLimit(false,true));
        assertEquals(64,plan.plotLimit(true,true));
        for (var ordinary : List.of(FoundingProvision.observe(4,true,true,true),
                FoundingProvision.observe(4,false,true,false), FoundingProvision.observe(5,true,true,false))) {
            assertEquals(ordinary.plotLimit(false),ordinary.plotLimit(false,true));
            assertFalse(ordinary.yieldLoaf(15,1,1));
        }
    }

    @Test void preserveOnlyTheLoavesNeededByHungryAdultsAlreadyAtTheHall() {
        var plan = FoundingProvision.observe(4,true,true,false);
        assertTrue(plan.yieldLoaf(10,1,1));
        assertTrue(plan.yieldLoaf(15,2,2));
        assertFalse(plan.yieldLoaf(9,1,1));
        assertFalse(plan.yieldLoaf(14,1,0));
        assertFalse(plan.yieldLoaf(14,2,1));
        assertFalse(plan.yieldLoaf(14,0,2));
    }

    @Test void replantBeforeTheReserveRunsOutOnlyOnRecordedFoundingPlots() {
        var plan = FoundingProvision.observe(4,true,true,false);
        assertTrue(plan.refillPlots(44,21));
        assertTrue(plan.refillPlots(44,11));
        assertFalse(plan.refillPlots(44,10));
        assertFalse(plan.refillPlots(44,0));
        assertFalse(plan.refillPlots(65,30));
        assertFalse(plan.refillPlots(44,45));
        assertFalse(FoundingProvision.observe(4,true,true,true).refillPlots(44,21));
        assertFalse(FoundingProvision.observe(5,true,true,false).refillPlots(44,21));
    }

    @Test void quietTurnExpansionUsesOnlyTheExistingCrisisCeiling() {
        var phase = FoundingProvision.observe(4,true,true,false);
        assertEquals(64,phase.reservePlotLimit(false,false,8,9));
        assertEquals(48,phase.reservePlotLimit(false,false,7,9));
        assertEquals(48,phase.reservePlotLimit(false,false,8,8));
        assertEquals(64,phase.reservePlotLimit(false,true,1,0));
        assertEquals(64,phase.reservePlotLimit(true,false,0,0));
        assertEquals(32,FoundingProvision.observe(4,true,true,true).reservePlotLimit(false,false,100,100));
        assertEquals(32,FoundingProvision.observe(4,false,true,false).reservePlotLimit(false,false,100,100));
    }

    @Test void payOneBaleOnlyFromSurplusAboveMeals() {
        var phase = FoundingProvision.observe(4,true,true,false);
        for (int bread=0; bread<=10; bread++) {
            for (int grain=0; grain<=32; grain++) {
                assertEquals(grain>=9 && grain+3*bread>=21,phase.mayMakeHay(bread,grain));
            }
        }
        assertFalse(phase.mayMakeHay(4,5));
        assertFalse(phase.mayMakeHay(1,9));
        assertTrue(phase.mayMakeHay(4,9));
        assertTrue(phase.mayMakeHay(0,21));
    }

    @Test void noExtraPlotOrBillRulesOutsideFoundingTransition() {
        for(var p : List.of(FoundingProvision.observe(4,false,true,false),
            FoundingProvision.observe(4,true,false,false), FoundingProvision.observe(4,true,true,true),
            FoundingProvision.observe(5,true,true,false))) {
            assertFalse(p.transition());
            assertEquals(8*p.population(),p.plotLimit(false));
            assertFalse(p.tend(10,0,false));
            assertTrue(p.tend(10,0,true));
            assertTrue(p.mayMakeHay(1,9));
            assertFalse(p.mayMakeHay(0,11));
        }
        assertEquals(96,FoundingProvision.observe(Integer.MAX_VALUE,true,true,false).plotLimit(true));
    }

    @Test void hungerCannotCreateArtificialLaborHousingDemand() {
        assertTrue(FoundingProvision.pauseNewSeat(4,4,2,0,0));
        assertFalse(FoundingProvision.pauseNewSeat(4,4,2,1,0));
        assertFalse(FoundingProvision.pauseNewSeat(4,4,2,0,1));
        assertFalse(FoundingProvision.pauseNewSeat(4,4,1,0,0));
        assertFalse(FoundingProvision.pauseNewSeat(4,3,2,0,0));
        assertFalse(FoundingProvision.pauseNewSeat(8,8,2,0,0));
    }

    @Test void onlyAnEligibleFirstFarmerChangesHiringOrder() {
        assertEquals(92,FoundingProvision.hiringOrder(true,"farmer",80,false));
        assertEquals(80,FoundingProvision.hiringOrder(false,"farmer",80,false));
        assertEquals(80,FoundingProvision.hiringOrder(true,"cook",80,false));
        assertEquals(95,FoundingProvision.hiringOrder(true,"builder",95,false));
        assertEquals(150,FoundingProvision.hiringOrder(true,"farmer",150,false));
        assertEquals(30,FoundingProvision.hiringOrder(true,"farmer",30,true));
    }

    @Test void requestChatterDoesNotResetStalledLoad() {
        var prior = KitchenRecovery.observe(null, 1, 40, 0, 6);
        for (int tick = 140; tick < 1240; tick += 100) {
            prior = KitchenRecovery.observe(prior, 1, tick, 0, 6).describe("waiting " + tick);
            assertEquals(0, prior.shipment());
        }
        var stalled = KitchenRecovery.observe(prior, 1, 1240, 0, 6);
        assertEquals(5, stalled.shipment());
        assertEquals(0, stalled.woodOrder(1));
        assertEquals(3, stalled.woodOrder(3));
        assertEquals(16, stalled.woodOrder(64));
        assertTrue(stalled.report().contains("1200 ticks"));
    }

    @Test void progressOrLostContinuityResetsObservation() {
        var prior = KitchenRecovery.observe(null, 1, 100, 1, 6);
        assertFalse(KitchenRecovery.observe(prior, 2, 1500, 1, 6).stalled());
        assertFalse(KitchenRecovery.observe(prior, 1, 1500, 2, 6).stalled());
        assertFalse(KitchenRecovery.observe(prior, 1, 1500, 1, 5).stalled());
        assertFalse(KitchenRecovery.observe(prior, 1, 3000, 1, 6).stalled());
        assertFalse(KitchenRecovery.observe(prior, 1, 50, 1, 6).stalled());
        assertFalse(prior.recent(2500));
    }

    @Test void retainIgnitionAndLimitForecast() {
        for (int n=0;n<=64;n++) {
            var state = KitchenRecovery.observe(null, 1, 0, 0, n);
            assertEquals(n >= 8 ? n - 1 : 0, state.shipment());
            assertEquals(Math.max(0,n-1), KitchenRecovery.observe(state, 1, 1200, 0, n).shipment());
        }
        assertEquals(24, KitchenRecovery.fuelTarget(4));
        assertEquals(32, KitchenRecovery.fuelTarget(16));
        assertEquals(40, KitchenRecovery.fuelTarget(Integer.MAX_VALUE));
    }

    @Test void resolverUsesViableAlternativeAndRejectsPureCycle() {
        var loop = new DependencyResolver<String,String>(id ->
            new DependencyResolver.Node<>(DependencyResolver.Decision.act(id,id),List.of(List.of(id))), x -> x);
        assertEquals(DependencyResolver.State.BLOCKED, loop.resolve("fuel").state());
        var choice = new DependencyResolver<String,String>(id -> {
            if (id.equals("wood")) return new DependencyResolver.Node<>(DependencyResolver.Decision.act("haul logs","paid logs"));
            return new DependencyResolver.Node<>(DependencyResolver.Decision.act(id,id),List.of(List.of("torch","wood")));
        }, x -> x);
        assertEquals("haul logs", choice.resolve("torch").action());
    }
}
