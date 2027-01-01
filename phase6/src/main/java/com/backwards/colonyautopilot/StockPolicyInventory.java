// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/** Counts owned physical stock for policy ceilings. It grants no withdrawal rights. */
final class StockPolicyInventory
{
    private static final int MAX_BUILDINGS = 512;
    private static final int MAX_CITIZENS = 512;
    private static final int MAX_SLOTS = 16384;

    record Snapshot(Map<String, Integer> physical, boolean complete) {}

    private StockPolicyInventory() {}

    /** Item-ID policies use the same damage/component rules as their native StackList deliveries. */
    static boolean matches(final ItemStack sample, final ItemStack observed)
    {
        return com.minecolonies.api.util.ItemStackUtils.compareItemStacksIgnoreStackSize(sample, observed, true, true);
    }

    static Snapshot inspect(final IColony colony, final Set<String> tracked)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)) { return new Snapshot(Map.of(), false); }
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        final var citizens = colony.getCitizenManager().getCitizens();
        if (buildings.size() > MAX_BUILDINGS || citizens.size() > MAX_CITIZENS) { return new Snapshot(Map.of(), false); }
        final var scan = new Scan(tracked);
        final Set<BlockPos> positions = new HashSet<>();
        final var protectedZones = ProtectedZones.footprintsFor(colony);
        for (final var building : buildings)
        {
            if (UpgradeDirector.tornDown(building) || DashboardSiteSettings.protectedBuilding(colony, building.getID())) { continue; }
            if (!level.isLoaded(building.getID())) { scan.complete = false; continue; }
            final Set<BlockPos> containers = new HashSet<>(building.getContainers());
            containers.add(building.getID());
            for (final var position : containers)
            {
                if (!positions.add(position)) { continue; }
                if (!level.isLoaded(position)) { scan.complete = false; continue; }
                if (protectedZones.stream().anyMatch(zone -> zone.intersects(position.getX(), position.getZ(), position.getX(), position.getZ())))
                {
                    continue;
                }
                final var tile = level.getBlockEntity(position);
                // Read physical container halves, never an aggregate capability that may expose another registered container again.
                final IItemHandler inventory = tile instanceof TileEntityRack rack ? rack.getInventory()
                  : tile instanceof net.minecraft.world.Container container ? new net.neoforged.neoforge.items.wrapper.InvWrapper(container) : null;
                if (inventory == null && level.getCapability(Capabilities.ItemHandler.BLOCK, position, null) != null)
                {
                    scan.complete = false;
                }
                if (!scan.read(inventory)) { return new Snapshot(Map.copyOf(scan.counts), false); }
            }
        }
        for (final var citizen : citizens)
        {
            if (citizen.getWorkBuilding() != null && DashboardSiteSettings.protectedBuilding(colony, citizen.getWorkBuilding().getID())) { continue; }
            // The citizen's saved native inventory includes carried deliveries. Never add delivery descriptions again.
            if (!scan.read(citizen.getInventory())) { return new Snapshot(Map.copyOf(scan.counts), false); }
        }
        return new Snapshot(Map.copyOf(scan.counts), scan.complete);
    }

    private static final class Scan
    {
        final Map<String, Integer> counts = new HashMap<>();
        final Set<IItemHandler> handlers = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<String> tracked;
        int slots;
        boolean complete = true;

        Scan(final Set<String> tracked) { this.tracked = tracked; }

        boolean read(final IItemHandler inventory)
        {
            if (inventory == null || !handlers.add(inventory)) { return true; }
            if (inventory.getSlots() > MAX_SLOTS - slots) { return false; }
            slots += inventory.getSlots();
            for (int slot = 0; slot < inventory.getSlots(); slot++)
            {
                final var stack = inventory.getStackInSlot(slot);
                if (stack.isEmpty()) { continue; }
                final String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                if (tracked.contains(item) && matches(new ItemStack(stack.getItem()), stack))
                {
                    counts.merge(item, stack.getCount(), (left, right) -> (int) Math.min(Integer.MAX_VALUE, (long) left + right));
                }
            }
            return true;
        }
    }
}
