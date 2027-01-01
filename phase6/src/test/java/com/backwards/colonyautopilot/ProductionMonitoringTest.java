// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductionMonitoringTest
{
    @BeforeAll
    static void bootstrap()
    {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    @Test
    void standardFurnaceFuelUsesBurnDurationAcrossWholeBatches()
    {
        assertEquals(1, ProductionMonitoring.fuelUnits(8, 200, 1600));
        assertEquals(2, ProductionMonitoring.fuelUnits(9, 200, 1600));
        assertEquals(2, ProductionMonitoring.fuelUnits(1, 200, 100));
        assertEquals(3, ProductionMonitoring.fuelUnits(9, 450, 1600));
        assertEquals(0, ProductionMonitoring.fuelUnits(0, 200, 1600));
        assertEquals(Integer.MAX_VALUE, ProductionMonitoring.fuelUnits(Integer.MAX_VALUE, 1600, 200));
    }

    @Test
    void toolWearForecastsSuddenDemandButIgnoresHealthyToolsAndStaleData()
    {
        assertTrue(ProductionMonitoring.needsReplacement(5, 250, 0, 0));
        assertTrue(ProductionMonitoring.needsReplacement(54, 250, 10, 200));
        assertFalse(ProductionMonitoring.needsReplacement(160, 250, 10, 200));
        assertFalse(ProductionMonitoring.needsReplacement(160, 250, 200, 1500));
        assertFalse(ProductionMonitoring.needsReplacement(65, 2031, 0, 0));
    }

    @Test
    void repeatedNativeWindowsDistinguishDemandPressureFromAnIdleOrReassignedWorker()
    {
        final var workers = List.of(1, 2);
        final var initial = ProductionMonitoring.sample(null, 100, 12, workers, 24);
        assertEquals(initial, ProductionMonitoring.sample(initial, 300, 12, workers, 24));
        final var first = ProductionMonitoring.sample(initial, 1300, 12, workers, 24);
        final var second = ProductionMonitoring.sample(first, 2500, 12, workers, 24);
        assertEquals(2, second.zeroWindows());
        final var productive = ProductionMonitoring.sample(second, 3700, 18, workers, 24);
        final var overCapacity = ProductionMonitoring.sample(productive, 4900, 25, workers, 24);
        assertEquals(2, overCapacity.overloadedWindows());
        assertEquals(7, overCapacity.recentOutput());
        final var idle = ProductionMonitoring.sample(overCapacity, 6100, 25, workers, 0);
        assertEquals(0, idle.zeroWindows());
        assertEquals(0, idle.overloadedWindows());
        assertEquals(0, ProductionMonitoring.sample(overCapacity, 6500, 29, List.of(1, 3), 50).recentOutput());
        assertEquals(0, ProductionMonitoring.sample(overCapacity, 6500, 1, workers, 50).recentOutput());
    }

    @Test
    void workplaceActivityUsesMatchingNativeSamplesWithoutCountingGapsOrStationaryTravel()
    {
        final var craft = WorkplaceActivity.Mode.CRAFTING;
        final var travel = WorkplaceActivity.Mode.TRAVEL;
        final var wait = WorkplaceActivity.Mode.WAITING;
        final BlockPos workshop = BlockPos.ZERO;
        final UUID worker = new UUID(0, 1);
        final UUID courier = new UUID(0, 2);
        final UUID changed = new UUID(0, 3);
        final var prior = new WorkplaceActivity.Scan(100, Map.of(worker, new WorkplaceActivity.Worker(workshop, workshop, craft),
          courier, new WorkplaceActivity.Worker(workshop, workshop.north(), travel),
          changed, new WorkplaceActivity.Worker(workshop, workshop, wait)));
        final var current = Map.of(worker, new WorkplaceActivity.Worker(workshop, workshop, craft),
          courier, new WorkplaceActivity.Worker(workshop, workshop.east(), travel),
          changed, new WorkplaceActivity.Worker(workshop.south(), workshop, wait));
        assertEquals(Map.of(craft, 200L, travel, 200L), WorkplaceActivity.elapsed(prior, new WorkplaceActivity.Scan(300, current)));
        assertEquals(Map.of(), WorkplaceActivity.elapsed(prior, new WorkplaceActivity.Scan(600, current)));
        assertEquals(Map.of(craft, 200L, wait, 200L), WorkplaceActivity.elapsed(prior, new WorkplaceActivity.Scan(300, prior.workers())));
        assertEquals(craft, WorkplaceActivity.classify(false, false, false, AIWorkerState.CRAFT));
        assertEquals(wait, WorkplaceActivity.classify(false, false, false, AIWorkerState.NEEDS_ITEM));
        assertEquals(WorkplaceActivity.Mode.RESTOCK, WorkplaceActivity.classify(false, false, false, AIWorkerState.GET_MATERIALS));
        assertEquals(WorkplaceActivity.Mode.REST, WorkplaceActivity.classify(false, true, false, AIWorkerState.IDLE));
        assertEquals(WorkplaceActivity.Mode.UNAVAILABLE, WorkplaceActivity.classify(true, false, true, AIWorkerState.CRAFT));
    }

    @Test
    void oneCompatibleWarehouseSpareCannotSatisfyTwoImpendingReplacements()
    {
        final ItemStack axe = new ItemStack(Items.IRON_AXE);
        final ItemStack worn = axe.copy();
        worn.setDamageValue(worn.getMaxDamage() - 1);
        final ItemStack lowTier = new ItemStack(Items.STONE_AXE);
        final var need = ProductionMonitoring.Need.tools(axe, 1, stack -> stack.is(Items.IRON_AXE) && stack.getDamageValue() == 0);
        final var stock = new LinkedHashMap<>(Map.of(key(axe), 1, key(worn), 1, key(lowTier), 2));
        final var forecast = new ProductionMonitoring.Snapshot(List.of(), List.of(need, need), false);
        final var shortage = ProductionMonitoring.procurementTargets(forecast, stock);
        assertEquals(1, shortage.size());
        assertEquals(1, shortage.getFirst().getCount());
        assertTrue(shortage.getFirst().is(Items.IRON_AXE));
        assertEquals(0, stock.get(key(axe)));
        assertEquals(1, stock.get(key(worn)));
    }

    @Test
    void existingCompatibleFuelIsAllocatedByBurnTimeAcrossMultipleFurnaces()
    {
        final var coal = new ItemStack(Items.COAL);
        final var sticks = new ItemStack(Items.STICK);
        final var onHand = new LinkedHashMap<>(Map.of(key(sticks), 3, key(coal), 1));
        final var fuel = new ProductionMonitoring.Need(coal, 1100, 1600,
          stack -> stack.is(Items.COAL) ? 1600 : stack.is(Items.STICK) ? 100 : 0);
        final var snapshot = new ProductionMonitoring.Snapshot(List.of(), List.of(fuel, fuel), false);
        final var shortage = ProductionMonitoring.procurementTargets(snapshot, onHand);
        assertEquals(1, shortage.size());
        assertTrue(shortage.getFirst().is(Items.COAL));
        assertEquals(1, shortage.getFirst().getCount());
        assertEquals(0, onHand.get(key(coal)));
        assertEquals(0, onHand.get(key(sticks)));
    }

    private static ItemStorage key(final ItemStack stack)
    {
        return new ItemStorage(stack, false, false);
    }
}
