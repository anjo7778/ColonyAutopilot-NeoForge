// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.research.IGlobalResearch;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.function.Predicate;

final class ResearchSupplies
{
    private record Slot(IItemHandler handler, int index) {}
    private record Transfer(Slot slot, ItemStack stack) {}
    record Readiness(String shortage, SizedIngredient cost, int missing)
    {
        private static final Readiness READY = new Readiness(null, null, 0);
    }

    private record SupplyPlan(Readiness readiness, List<Transfer> transfers, Set<IItemHandler> racks) {}

    private ResearchSupplies() {}

    static String shortage(final IColony colony, final BuildingUniversity university, final IGlobalResearch research)
    {
        return readiness(colony, university, research, true).shortage();
    }

    static Readiness readiness(final IColony colony, final BuildingUniversity university, final IGlobalResearch research, final boolean warehouse)
    {
        return plan(colony, university, research, warehouse).readiness();
    }

    static List<ItemStack> localStock(final IColony colony, final BuildingUniversity university)
    {
        final List<ItemStack> stock = new ArrayList<>();
        for (final IItemHandler rack : universityRacks(colony, university))
        {
            collect(rack, new ArrayList<>(), stock);
        }
        return stock;
    }

    /** Uses the same matching and sequential allocation as the native research cost path. */
    static int missingUnits(final List<SizedIngredient> costs, final List<ItemStack> available)
    {
        final List<ItemStack> remaining = available.stream().map(ItemStack::copy).toList();
        long missing = 0;
        for (final SizedIngredient cost : costs)
        {
            missing += take(List.of(), remaining, 0, remaining.size(), cost.count(),
              stack -> !stack.isEmpty() && IGlobalResearch.isUniversityResearchMatch(stack, cost), null);
        }
        return (int) Math.min(Integer.MAX_VALUE, missing);
    }

    static List<ItemStack> withStock(final List<ItemStack> local, final Map<ItemStorage, Integer> shared)
    {
        final List<ItemStack> stock = new ArrayList<>(local);
        shared.forEach((item, count) -> { if (count > 0) { stock.add(item.getItemStack().copyWithCount(count)); } });
        return stock;
    }

    /** Research-rack stock can have become the last operating reserve since it was delivered. */
    static String reserveShortage(final List<SizedIngredient> costs, final List<ItemStack> local,
      final Map<ItemStorage, Integer> warehouse, final Map<Item, Integer> floors)
    {
        return reserveShortage(costs, local, warehouse, floors, Map.of());
    }

    static String reserveShortage(final List<SizedIngredient> costs, final List<ItemStack> local,
      final Map<ItemStorage, Integer> warehouse, final Map<Item, Integer> floors, final Map<Item, Integer> policyFloors)
    {
        final List<ItemStack> remaining = local.stream().map(ItemStack::copy).toList();
        for (final SizedIngredient cost : costs)
        {
            if (take(List.of(), remaining, 0, remaining.size(), cost.count(),
              stack -> !stack.isEmpty() && IGlobalResearch.isUniversityResearchMatch(stack, cost), null) > 0) { return null; }
        }
        final Map<Item, Integer> before = new HashMap<>();
        final Map<Item, Integer> after = new HashMap<>();
        local.forEach(stack -> before.merge(stack.getItem(), stack.getCount(), Integer::sum));
        remaining.forEach(stack -> { if (!stack.isEmpty()) { after.merge(stack.getItem(), stack.getCount(), Integer::sum); } });
        for (final var floor : floors.entrySet())
        {
            final Item item = floor.getKey();
            if (before.getOrDefault(item, 0) <= after.getOrDefault(item, 0)) { continue; }
            final long stored = warehouse.entrySet().stream().filter(entry -> entry.getKey().getItem() == item)
              .mapToLong(Map.Entry::getValue).sum();
            if (stored + after.getOrDefault(item, 0) < floor.getValue())
            {
                return "preserve " + floor.getValue() + " × " + new ItemStack(item).getHoverName().getString() + " for colony operation";
            }
        }
        for (final var floor : policyFloors.entrySet())
        {
            final var sample = new ItemStack(floor.getKey());
            final long matchingBefore = local.stream().filter(stack -> StockPolicyInventory.matches(sample, stack))
              .mapToLong(ItemStack::getCount).sum();
            final long matchingAfter = remaining.stream().filter(stack -> !stack.isEmpty() && StockPolicyInventory.matches(sample, stack))
              .mapToLong(ItemStack::getCount).sum();
            if (matchingBefore <= matchingAfter) { continue; }
            final long stored = warehouse.entrySet().stream()
              .filter(entry -> StockPolicyInventory.matches(sample, entry.getKey().getItemStack())).mapToLong(Map.Entry::getValue).sum();
            if (stored + matchingAfter < floor.getValue())
            {
                return "preserve " + floor.getValue() + " × " + sample.getHoverName().getString() + " matching the colony stock policy";
            }
        }
        return null;
    }

    static boolean canFundBoth(final List<SizedIngredient> protectedCosts, final List<SizedIngredient> proposedCosts,
      final List<ItemStack> available)
    {
        final var costs = new ArrayList<>(protectedCosts);
        costs.addAll(proposedCosts);
        return missingUnits(costs, available) == 0;
    }

    static boolean canSpendAfterProtection(final List<SizedIngredient> protectedCosts, final List<SizedIngredient> proposedCosts,
      final List<ItemStack> available)
    {
        final List<ItemStack> remaining = available.stream().map(ItemStack::copy).toList();
        for (final var cost : protectedCosts)
        {
            // Missing future inputs are not a veto on unrelated useful work. Reserve only real stock.
            take(List.of(), remaining, 0, remaining.size(), cost.count(),
              stack -> !stack.isEmpty() && IGlobalResearch.isUniversityResearchMatch(stack, cost), null);
        }
        return missingUnits(proposedCosts, remaining) == 0;
    }

    static String prepare(final IColony colony, final BuildingUniversity university, final IGlobalResearch research)
    {
        final SupplyPlan plan = plan(colony, university, research, true);
        if (plan.readiness().shortage() != null)
        {
            return plan.readiness().shortage();
        }
        for (final Transfer transfer : plan.transfers())
        {
            final Slot source = transfer.slot();
            ItemStack left = source.handler().extractItem(source.index(), transfer.stack().getCount(), false);
            final boolean shortExtraction = left.getCount() < transfer.stack().getCount();
            for (final IItemHandler rack : plan.racks())
            {
                left = ItemHandlerHelper.insertItem(rack, left, false);
                if (left.isEmpty())
                {
                    break;
                }
            }
            if (!left.isEmpty())
            {
                left = source.handler().insertItem(source.index(), left, false);
                if (!left.isEmpty())
                {
                    left = InventoryUtils.addItemStackToItemHandlerWithResult(source.handler(), left);
                    if (!left.isEmpty() && colony.getWorld() instanceof ServerLevel level)
                    {
                        Containers.dropItemStack(level, university.getPosition().getX(),
                          university.getPosition().getY(), university.getPosition().getZ(), left);
                    }
                }
                return "space in University racks for " + transfer.stack().getHoverName().getString();
            }
            if (shortExtraction)
            {
                return "extractable Warehouse stock for " + transfer.stack().getHoverName().getString();
            }
        }
        return null;
    }

    private static SupplyPlan plan(final IColony colony, final BuildingUniversity university, final IGlobalResearch research, final boolean warehouse)
    {
        if (research.getCostList().isEmpty())
        {
            return new SupplyPlan(Readiness.READY, List.of(), Set.of());
        }
        final Set<IItemHandler> racks = universityRacks(colony, university);
        if (racks.isEmpty())
        {
            return new SupplyPlan(new Readiness("loaded University racks", null, 0), List.of(), Set.of());
        }

        final List<Slot> slots = new ArrayList<>();
        final List<ItemStack> remaining = new ArrayList<>();
        for (final IItemHandler rack : racks)
        {
            collect(rack, slots, remaining);
        }
        final int rackSlots = slots.size();
        final List<Transfer> transfers = new ArrayList<>();
        boolean warehouseScanned = false;
        for (final SizedIngredient cost : research.getCostList())
        {
            final Predicate<ItemStack> matches = stack -> !stack.isEmpty() && IGlobalResearch.isUniversityResearchMatch(stack, cost);
            int missing = take(slots, remaining, 0, rackSlots, cost.count(), matches, null);
            if (missing > 0 && warehouse && !warehouseScanned)
            {
                warehouseScanned = true;
                colony.getServerBuildingManager().getBuildings().values().stream()
                  .filter(building -> building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutWareHouse && building.getBuildingLevel() > 0)
                  .sorted(Comparator.comparing(IBuilding::getID)).forEach(building -> collect(building.getItemHandlerCap(), slots, remaining));
            }
            missing = take(slots, remaining, rackSlots, slots.size(), missing, matches, transfers);
            if (missing > 0)
            {
                final String location = warehouse ? " in University racks or the Warehouse" : " in University racks";
                return new SupplyPlan(new Readiness(missing + " × " + ingredientName(cost) + location, cost, missing), List.of(), Set.of());
            }
        }
        final String shortage = insertionShortage(racks, transfers);
        return new SupplyPlan(shortage == null ? Readiness.READY : new Readiness(shortage, null, 0), transfers, racks);
    }

    private static String ingredientName(final SizedIngredient cost)
    {
        final ItemStack[] options = cost.getItems();
        if (options.length == 1)
        {
            return options[0].getHoverName().getString();
        }
        if (options.length == 0)
        {
            return "items from an empty research ingredient";
        }
        return "items matching the research ingredient (for example " + BuiltInRegistries.ITEM.getKey(options[0].getItem()) + ")";
    }

    private static String insertionShortage(final Set<IItemHandler> racks, final List<Transfer> transfers)
    {
        final var reserved = new IdentityHashMap<IItemHandler, ItemStack[]>();
        for (final Transfer transfer : transfers)
        {
            final ItemStack stack = transfer.stack();
            int remaining = stack.getCount();
            for (final IItemHandler rack : racks)
            {
                final ItemStack[] incoming = reserved.computeIfAbsent(rack, handler -> new ItemStack[handler.getSlots()]);
                for (int slot = 0; slot < incoming.length && remaining > 0; slot++)
                {
                    final ItemStack pending = incoming[slot];
                    if (pending != null && !ItemStack.isSameItemSameComponents(pending, stack))
                    {
                        continue;
                    }
                    final int alreadyReserved = pending == null ? 0 : pending.getCount();
                    final int attempted = remaining + alreadyReserved;
                    final int space = attempted - rack.insertItem(slot, stack.copyWithCount(attempted), true).getCount() - alreadyReserved;
                    if (space > 0)
                    {
                        incoming[slot] = stack.copyWithCount(alreadyReserved + space);
                        remaining -= space;
                    }
                }
                if (remaining == 0)
                {
                    break;
                }
            }
            if (remaining > 0)
            {
                return "space in University racks for " + stack.getHoverName().getString();
            }
        }
        return null;
    }

    private static int take(final List<Slot> slots, final List<ItemStack> remaining, final int from, final int to, int missing,
      final Predicate<ItemStack> matches, final List<Transfer> transfers)
    {
        for (int i = from; i < to && missing > 0; i++)
        {
            final ItemStack stack = remaining.get(i);
            if (matches.test(stack))
            {
                final int amount = Math.min(missing, stack.getCount());
                if (transfers != null)
                {
                    transfers.add(new Transfer(slots.get(i), stack.copyWithCount(amount)));
                }
                stack.shrink(amount);
                missing -= amount;
            }
        }
        return missing;
    }

    private static void collect(final IItemHandler handler, final List<Slot> slots, final List<ItemStack> remaining)
    {
        for (int i = 0; handler != null && i < handler.getSlots(); i++)
        {
            final ItemStack stack = handler.getStackInSlot(i);
            if (!stack.isEmpty())
            {
                slots.add(new Slot(handler, i));
                remaining.add(stack.copy());
            }
        }
    }

    private static Set<IItemHandler> universityRacks(final IColony colony, final BuildingUniversity university)
    {
        final Set<IItemHandler> racks = new LinkedHashSet<>();
        if (colony.getWorld() instanceof ServerLevel level)
        {
            for (final BlockPos pos : university.getContainers())
            {
                if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof TileEntityRack rack)
                {
                    racks.add(rack.getInventory());
                }
            }
        }
        return racks;
    }
}
