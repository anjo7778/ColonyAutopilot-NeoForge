// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.crafting.ItemStorage;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WarehouseCoverageTest
{
    @BeforeAll
    static void bootstrap()
    {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    @Test
    void exactCapacityIsCompleteUntilARealSlotRemainsUnread()
    {
        final var budget = new ColonyEconomy.WarehouseScanBudget();
        final var warehouse = new ItemStackHandler(ColonyEconomy.MAX_WAREHOUSE_SLOTS);
        warehouse.setStackInSlot(warehouse.getSlots() - 1, new ItemStack(Items.OAK_PLANKS, 64));
        final Map<ItemStorage, Integer> total = new LinkedHashMap<>();
        final Map<ItemStorage, Integer> local = new LinkedHashMap<>();
        assertTrue(budget.read(warehouse, total, local));
        assertEquals(64, total.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(total, local);
        assertTrue(budget.read(new ItemStackHandler(0), total, new LinkedHashMap<>()));

        final var unobserved = new ItemStackHandler(1);
        unobserved.setStackInSlot(0, new ItemStack(Items.SPRUCE_PLANKS, 64));
        assertFalse(budget.read(unobserved, total, new LinkedHashMap<>()), "An unread rack makes the observed sum a lower bound");
        assertEquals(64, total.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(64, unobserved.getStackInSlot(0).getCount());
    }

    @Test
    void shareTheSlotBudgetAcrossWarehousesAndPreserveOnlyObservedCounts()
    {
        final var budget = new ColonyEconomy.WarehouseScanBudget();
        final var first = new ItemStackHandler(ColonyEconomy.MAX_WAREHOUSE_SLOTS - 1);
        first.setStackInSlot(0, new ItemStack(Items.OAK_PLANKS, 12));
        final var next = new ItemStackHandler(2);
        next.setStackInSlot(0, new ItemStack(Items.OAK_PLANKS, 8));
        next.setStackInSlot(1, new ItemStack(Items.OAK_PLANKS, 64));
        final Map<ItemStorage, Integer> total = new LinkedHashMap<>();
        final Map<ItemStorage, Integer> firstStock = new LinkedHashMap<>();
        final Map<ItemStorage, Integer> nextStock = new LinkedHashMap<>();

        assertTrue(budget.read(first, total, firstStock));
        assertFalse(budget.read(next, total, nextStock));
        final var item = total.keySet().iterator().next();
        assertEquals(20, total.get(item));
        assertEquals(12, firstStock.get(item));
        assertEquals(8, nextStock.get(item));
    }

    @Test
    void itemTypeTotalsAvoidRescansWhilePreservingDistinctNativeStockEntries()
    {
        final var intact = new ItemStack(Items.IRON_AXE);
        final var damaged = new ItemStack(Items.IRON_AXE);
        damaged.setDamageValue(5);
        final var warehouse = new ItemStackHandler(3);
        warehouse.setStackInSlot(0, intact);
        warehouse.setStackInSlot(1, damaged);
        warehouse.setStackInSlot(2, new ItemStack(Items.BREAD, 8));
        final var stock = new LinkedHashMap<ItemStorage, Integer>();
        assertTrue(new ColonyEconomy.WarehouseScanBudget().read(warehouse, stock, new LinkedHashMap<>()));
        final var counts = ColonyEconomy.totalByItem(stock);
        assertEquals(Map.of(Items.IRON_AXE, 2, Items.BREAD, 8), counts);
        assertEquals(3, stock.size());
        assertEquals(1, stock.get(ColonyEconomy.key(intact)));
        assertEquals(1, stock.get(ColonyEconomy.key(damaged)));
    }

    @Test
    void finitePoliciesMatchNativeRequestsAcrossComponentGroupingAndReservations()
    {
        final var plain = new ItemStack(Items.STONE_AXE);
        final var damaged = plain.copy();
        damaged.setDamageValue(10);
        final var named = plain.copy();
        named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Personal axe"));
        final var request = new com.minecolonies.api.colony.requestsystem.requestable.StackList(List.of(plain), "policy matching", 1);
        assertTrue(request.matches(named), "Native item-ID delivery matching accepts a custom name");
        assertFalse(request.matches(damaged), "A fresh-tool request must retain its native damage constraint");
        final var slots = new java.util.ArrayList<ItemStack>();
        for (int i = 0; i < 2; i++) { slots.add(plain.copy()); }
        for (int i = 0; i < 3; i++) { slots.add(damaged.copy()); }
        for (int i = 0; i < 4; i++) { slots.add(named.copy()); }
        slots.add(new ItemStack(Items.COBBLESTONE, 5));
        // Native ItemStorage merges names. Either representative may become the map key.
        for (int order = 0; order < 2; order++)
        {
            final var warehouse = new ItemStackHandler(slots.size());
            for (int slot = 0; slot < slots.size(); slot++) { warehouse.setStackInSlot(slot, slots.get(slot).copy()); }
            final var stock = new LinkedHashMap<ItemStorage, Integer>();
            assertTrue(new ColonyEconomy.WarehouseScanBudget().read(warehouse, stock, new LinkedHashMap<>()));
            final var counted = ColonyEconomy.policyStockCounts(stock);
            assertEquals(6, counted.get(Items.STONE_AXE));
            assertEquals(5, counted.get(Items.COBBLESTONE));
            assertEquals(9, ColonyEconomy.totalByItem(stock).get(Items.STONE_AXE));
            final var floors = new LinkedHashMap<>(stock);
            ColonyEconomy.reserveOperatingFloors(floors, Map.of(Items.STONE_AXE, 4), Map.of(Items.STONE_AXE, 5));
            assertEquals(1, ColonyEconomy.policyStockCounts(floors).get(Items.STONE_AXE), "The finite floor protects its matching tools even if a damaged stack was scanned first");
            assertEquals(3, floors.get(ColonyEconomy.key(damaged)), "An overlapping smaller operating floor does not reserve a second bucket");
            final var largerOperating = new LinkedHashMap<>(stock);
            ColonyEconomy.reserveOperatingFloors(largerOperating, Map.of(Items.STONE_AXE, 8), Map.of(Items.STONE_AXE, 5));
            assertEquals(1, ColonyEconomy.totalByItem(largerOperating).get(Items.STONE_AXE), "The larger operating reserve is shared with the finite floor, not added to it");
            ConstructionStock.reserve(stock, Map.of(ColonyEconomy.key(plain), 3));
            assertEquals(3, ColonyEconomy.policyStockCounts(stock).get(Items.STONE_AXE), "Native commitments reduce the same policy bucket exactly once");
            assertEquals(3, stock.get(ColonyEconomy.key(damaged)), "The reserved fresh tools cannot consume the damaged bucket");
            for (int slot = 0; slot < slots.size(); slot++) { assertTrue(ItemStack.matches(slots.get(slot), warehouse.getStackInSlot(slot))); }
            java.util.Collections.reverse(slots);
        }
    }
}
