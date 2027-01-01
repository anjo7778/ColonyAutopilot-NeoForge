// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.MetalSmelterySupplies;
import com.backwards.colonyautopilot.NativeMetalSmelteryTeams;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = FurnaceUserModule.class, remap = false)
abstract class MetalSmelteryFurnaceMixin implements NativeMetalSmelteryTeams.SavedStation, MetalSmelterySupplies.SavedFeed
{
    @Unique private static final String STATION_TAG = "colonyautopilot:metal_smeltery_station";
    @Unique private static final String FEED_TAG = "colonyautopilot:metal_smeltery_feed";
    @Unique private NativeMetalSmelteryTeams.Station colonyautopilot$metalStation;
    @Unique private MetalSmelterySupplies.Feed colonyautopilot$metalFeed;

    @Override
    public MetalSmelterySupplies.Feed colonyautopilot$metalFeed()
    {
        return colonyautopilot$metalFeed;
    }

    @Override
    public void colonyautopilot$metalFeed(final MetalSmelterySupplies.Feed feed)
    {
        colonyautopilot$metalFeed = feed;
    }

    @Override
    public NativeMetalSmelteryTeams.Station colonyautopilot$metalStation()
    {
        return colonyautopilot$metalStation;
    }

    @Override
    public void colonyautopilot$metalStation(final NativeMetalSmelteryTeams.Station station)
    {
        colonyautopilot$metalStation = station;
    }

    @Inject(method = "deserializeNBT", at = @At("TAIL"))
    private void colonyautopilot$readStation(final HolderLookup.Provider registries, final CompoundTag root, final CallbackInfo callback)
    {
        colonyautopilot$readFeed(root.getCompound(FEED_TAG));
        colonyautopilot$metalStation = null;
        final var saved = root.getCompound(STATION_TAG);
        if (!saved.contains("position", Tag.TAG_LONG) || !saved.hasUUID("worker")) { return; }
        final var position = BlockPos.of(saved.getLong("position"));
        final var worker = saved.getUUID("worker");
        final int count = saved.getInt("quantity");
        NativeMetalSmelteryTeams.Metal metal = null;
        if (count > 0 && count <= NativeMetalSmelteryTeams.MAX_BATCH)
        {
            try { metal = NativeMetalSmelteryTeams.Metal.valueOf(saved.getString("metal")); }
            catch (final IllegalArgumentException invalid) { /* Unknown work keeps its physical contents. */ }
        }
        colonyautopilot$metalStation = new NativeMetalSmelteryTeams.Station(position, worker, metal, metal == null ? 0 : count);
    }

    @Inject(method = "serializeNBT", at = @At("TAIL"))
    private void colonyautopilot$writeStation(final HolderLookup.Provider registries, final CompoundTag root, final CallbackInfo callback)
    {
        if (colonyautopilot$metalFeed != null)
        {
            final var value = colonyautopilot$metalFeed;
            final var feed = new CompoundTag();
            feed.putUUID("demand", value.demand());
            feed.putUUID("worker", value.worker());
            feed.putLong("until", value.until());
            if (value.retryDelay()) { feed.putBoolean("retry_delay", true); }
            if (value.request() != null)
            {
                feed.putUUID("request", value.request());
                feed.putString("item", BuiltInRegistries.ITEM.getKey(value.item()).toString());
                feed.putInt("amount", value.amount());
            }
            root.put(FEED_TAG, feed);
        }
        final var station = colonyautopilot$metalStation;
        if (station == null) { return; }
        final var saved = new CompoundTag();
        saved.putLong("position", station.furnace().asLong());
        saved.putUUID("worker", station.worker());
        if (station.paid())
        {
            saved.putString("metal", station.metal().name());
            saved.putInt("quantity", station.quantity());
        }
        root.put(STATION_TAG, saved);
    }

    @Unique
    private void colonyautopilot$readFeed(final CompoundTag value)
    {
        colonyautopilot$metalFeed = null;
        if (!value.hasUUID("demand") || !value.hasUUID("worker") || value.getLong("until") <= 0) { return; }
        final var demand = value.getUUID("demand");
        final var worker = value.getUUID("worker");
        final long until = value.getLong("until");
        if (!value.hasUUID("request"))
        {
            colonyautopilot$metalFeed = new MetalSmelterySupplies.Feed(demand, worker, null, Items.AIR, 0, until, value.getBoolean("retry_delay"));
            return;
        }
        final var key = ResourceLocation.tryParse(value.getString("item"));
        final int amount = value.getInt("amount");
        final var item = key == null ? Items.AIR : BuiltInRegistries.ITEM.get(key);
        if (MetalSmelterySupplies.validSupply(item) && amount > 0 && amount <= NativeMetalSmelteryTeams.MAX_BATCH)
        {
            colonyautopilot$metalFeed = new MetalSmelterySupplies.Feed(demand, worker, value.getUUID("request"), item, amount, until, false);
        }
    }
}
