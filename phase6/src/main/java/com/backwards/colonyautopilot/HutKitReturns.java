// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi.Region;
import com.minecolonies.api.colony.IColony;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Retains an actual failed-placement debit when its original colony inventory cannot accept it yet. */
final class HutKitReturns extends SavedData
{
    private static final int MAX_RETURNS = 16;
    private static final String FILE = "colonyautopilot_hut_returns";
    private static final Factory<HutKitReturns> FACTORY = new Factory<>(HutKitReturns::new, HutKitReturns::load, null);
    private final Map<Integer, List<Return>> pending = new HashMap<>();

    private record Return(BlockPos source, BlockPos rack, BlockPos unclearSite, ItemStack item) {}

    static HutKitReturns get(final ServerLevel level) { return level.getDataStorage().computeIfAbsent(FACTORY, FILE); }

    boolean hasRoom(final int colony) { return pending.getOrDefault(colony, List.of()).size() < MAX_RETURNS; }

    void retain(final int colony, final BlockPos storage, final BlockPos rack, final BlockPos unclearSite, final ItemStack paid)
    {
        pending.computeIfAbsent(colony, ignored -> new ArrayList<>()).add(new Return(storage, rack, unclearSite, paid.copy()));
        setDirty();
    }

    static boolean reconcile(final IColony colony, final ServerLevel level, final Block wanted, final Region region)
    {
        final var data = level.getDataStorage().get(FACTORY, FILE);
        final var returns = data == null ? null : data.pending.get(colony.getID());
        if (returns == null) { return false; }
        final var manager = colony.getServerBuildingManager();
        boolean waiting = false;
        final var iterator = returns.iterator();
        while (iterator.hasNext())
        {
            final var row = iterator.next();
            if (!AddonRuntime.inside(region, row.source()) || row.rack() != null && !AddonRuntime.inside(region, row.rack())) { continue; }
            final var site = row.unclearSite();
            final var storage = manager.getBuilding(row.source());
            if ((site == null || level.isLoaded(site) && manager.getBuilding(site) == null
                  && level.getBlockState(site).canBeReplaced())
                  && storage != null && HutPlacement.authorizedStorage(colony, level, storage, region))
            {
                final var inventory = HutPlacement.inventory(colony, level, storage, row.rack(), region);
                if (inventory != null && ItemHandlerHelper.insertItemStacked(inventory, row.item().copy(), true).isEmpty()
                      && ItemHandlerHelper.insertItemStacked(inventory, row.item().copy(), false).isEmpty())
                {
                    iterator.remove();
                    data.setDirty();
                    HutRecipeProcurement.stockChanged(colony);
                    continue;
                }
            }
            waiting |= wanted != null && row.item().is(wanted.asItem());
        }
        if (returns.isEmpty()) { data.pending.remove(colony.getID()); }
        return waiting;
    }

    static int waiting(final IColony colony, final ServerLevel level)
    {
        final var data = level.getDataStorage().get(FACTORY, FILE);
        return data == null ? 0 : data.pending.getOrDefault(colony.getID(), List.of()).size();
    }

    static void colonyRemoved(final IColony colony)
    {
        if (colony.getWorld() instanceof ServerLevel level)
        {
            final var data = level.getDataStorage().get(FACTORY, FILE);
            if (data != null && data.pending.remove(colony.getID()) != null) { data.setDirty(); }
        }
    }

    static HutKitReturns load(final CompoundTag tag, final HolderLookup.Provider registries)
    {
        final var data = new HutKitReturns();
        for (final var entry : tag.getList("returns", Tag.TAG_COMPOUND))
        {
            if (!(entry instanceof CompoundTag row) || !row.contains("source", Tag.TAG_LONG)) { continue; }
            final int id = row.getInt("colony");
            if (id <= 0 || !data.hasRoom(id)) { continue; }
            final var stack = ItemStack.parseOptional(registries, row.getCompound("item"));
            if (!stack.isEmpty() && stack.getCount() == 1)
            {
                final var site = row.contains("site", Tag.TAG_LONG) ? BlockPos.of(row.getLong("site")) : null;
                final var rack = row.contains("rack", Tag.TAG_LONG) ? BlockPos.of(row.getLong("rack")) : null;
                data.pending.computeIfAbsent(id, ignored -> new ArrayList<>()).add(new Return(BlockPos.of(row.getLong("source")), rack, site, stack));
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(final CompoundTag tag, final HolderLookup.Provider registries)
    {
        final var rows = new ListTag();
        pending.forEach((colony, entries) -> entries.forEach(entry -> {
            final var row = new CompoundTag();
            row.putInt("colony", colony);
            row.putLong("source", entry.source().asLong());
            if (entry.rack() != null) { row.putLong("rack", entry.rack().asLong()); }
            if (entry.unclearSite() != null) { row.putLong("site", entry.unclearSite().asLong()); }
            row.put("item", entry.item().save(registries));
            rows.add(row);
        }));
        tag.put("returns", rows);
        return tag;
    }
}
