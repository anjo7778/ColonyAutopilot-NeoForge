// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi.ColonyRef;
import com.backwards.colonyautopilot.api.SupplyAcquisition.*;
import com.backwards.colonyautopilot.api.internal.AddonRegistry;
import com.minecolonies.api.colony.IColony;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

/** A provider lease prevents the planner from issuing a second acquisition for the same colony item. */
final class SupplyAcquisitions extends SavedData {
    private static final Factory<SupplyAcquisitions> FACTORY = new Factory<>(SupplyAcquisitions::new, SupplyAcquisitions::read, null);
    private final CompoundTag claims = new CompoundTag();
    private CompoundTag unsupported;
    private long generation;

    static SupplyAcquisitions get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "colonyautopilot_supply_acquisitions");
    }
    static SupplyAcquisitions read(CompoundTag root, HolderLookup.Provider registries) {
        var data = new SupplyAcquisitions();
        if (root.getInt("version") != 1 || !root.contains("claims", Tag.TAG_COMPOUND) || root.getCompound("claims").size() > 512
                || !root.contains("generation", Tag.TAG_LONG) || root.getLong("generation") < 0) {
            data.unsupported = root.copy(); return data;
        }
        data.claims.merge(root.getCompound("claims")); data.generation = root.getLong("generation"); return data;
    }
    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider registries) {
        if (unsupported != null) { return unsupported.copy(); }
        root.putInt("version", 1); root.put("claims", claims.copy()); root.putLong("generation", generation); return root;
    }

    static boolean plain(ItemStack stack) {
        return !stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, stack.getItem().getDefaultInstance());
    }
    private static String key(int colonyId, ResourceLocation item) { return colonyId + "/" + item; }

    record DepotStock(UUID request, String provider, BlockPos warehouse, BlockPos depot, int count) {}

    boolean keepWarehouseTarget(IColony colony, ItemStack sample, boolean complete, int warehouseAvailable, int target) {
        return availableAtDepot(colony, sample) != null && (!complete || warehouseAvailable < target);
    }

    DepotStock availableAtDepot(IColony colony, ItemStack stack) {
        var row = claims.getCompound(key(colony.getID(), BuiltInRegistries.ITEM.getKey(stack.getItem())));
        if (!row.hasUUID("request")) { return null; }
        int outstanding = row.getInt("delivered") - row.getInt("routed");
        return new DepotStock(row.getUUID("request"), row.getString("provider"), BlockPos.of(row.getLong("warehouse")),
            row.contains("depot", Tag.TAG_LONG) ? BlockPos.of(row.getLong("depot")) : null, Math.max(0, Math.min(outstanding, stack.getMaxStackSize())));
    }

    void routed(IColony colony, ItemStack stack, DepotStock stock, int accepted) {
        var row = claims.getCompound(key(colony.getID(), BuiltInRegistries.ITEM.getKey(stack.getItem())));
        if (stock.equals(availableAtDepot(colony, stack)) && accepted > 0 && accepted <= stock.count()) {
            row.putInt("routed", row.getInt("routed") + accepted); setDirty();
        }
    }

    boolean review(IColony colony, ServerLevel level, BlockPos destination, ItemStack item, boolean allowNew) {
        if (!plain(item)) { return false; }
        var type = BuiltInRegistries.ITEM.getKey(item.getItem()); String key = key(colony.getID(), type);
        if (unsupported != null || claims.contains(key)) { return true; }
        if (!allowNew || destination == null || claims.size() >= 512 || generation == Long.MAX_VALUE) { return false; }
        var ref = new ColonyRef(level.dimension().location(), colony.getID());
        var id = UUID.nameUUIDFromBytes((ref.dimension() + "/" + key + "/" + generation).getBytes(StandardCharsets.UTF_8));
        var demand = new Demand(ref, id, type, Math.min(64, item.getCount()), destination);
        String selected = null; int priority = -1;
        for (var owner : AddonRegistry.acquisitionProviders(level.getServer(), ref)) {
            var quote = AddonRegistry.acquisition(level.getServer(), owner, Action.QUOTE, demand);
            if (quote.state() == State.OWNED || quote.state() == State.RETURNING || quote.terminal()) {
                selected = owner; break;
            }
            if (quote.state() == State.AVAILABLE && quote.priority() > priority) { selected = owner; priority = quote.priority(); }
        }
        if (selected == null) { return false; }
        var row = new CompoundTag(); row.putInt("colony", colony.getID()); row.putUUID("request", id);
        row.putString("item", type.toString()); row.putString("provider", selected); row.putInt("count", demand.count());
        row.putLong("warehouse", destination.asLong()); row.putString("state", "RESERVED");
        claims.put(key, row); generation++; setDirty();
        return true;
    }

    // A provider losing its ledger cannot invalidate previously observed ownership.
    static boolean committed(CompoundTag row) {
        String state = row.getString("state");
        return row.getBoolean("committed") || row.getBoolean("terminal")
            || State.OWNED.name().equals(state) || State.RETURNING.name().equals(state)
            || row.getInt("delivered") != 0 || row.getInt("inTransit") != 0 || row.getInt("routed") != 0;
    }

    void refresh(IColony colony, ServerLevel level, Set<ResourceLocation> wanted, boolean spending) {
        if (unsupported != null) { return; }
        for (String key : new HashSet<>(claims.getAllKeys())) {
            var row = claims.getCompound(key);
            if (row.getInt("colony") != colony.getID() || !row.hasUUID("request")) { continue; }
            var item = ResourceLocation.tryParse(row.getString("item"));
            int count = row.getInt("count");
            if (item == null || !key.equals(key(colony.getID(), item)) || count < 1 || count > 64 || !row.contains("warehouse", Tag.TAG_LONG)) { continue; }
            boolean needed = wanted.contains(item) && spending;
            if (row.getBoolean("terminal")) {
                // Turning spending off can cancel an expedition while its shortage stays active.
                // On re-enable only a confirmed empty cancellation can release that claim.
                boolean cancelledEmpty = State.CANCELLED.name().equals(row.getString("state"))
                    && row.getInt("delivered") == 0 && row.getInt("inTransit") == 0 && row.getInt("routed") == 0;
                if (!wanted.contains(item) || (needed && cancelledEmpty)) { claims.remove(key); setDirty(); }
                continue;
            }
            var demand = new Demand(new ColonyRef(level.dimension().location(), colony.getID()), row.getUUID("request"), item, count, BlockPos.of(row.getLong("warehouse")));
            String provider = row.getString("provider");
            var reply = AddonRegistry.acquisition(level.getServer(), provider, Action.STATUS, demand);
            // Only a positive, read-only declaration that nothing has started allows replay of the original ID.
            if (reply.state() == State.AVAILABLE) {
                if (committed(row) || reply.delivered() != 0 || reply.inTransit() != 0) { continue; }
                if (!needed) { claims.remove(key); setDirty(); continue; }
                reply = AddonRegistry.acquisition(level.getServer(), provider, Action.START, demand);
            } else if (!needed && (reply.state() == State.OWNED || reply.state() == State.RETURNING)) {
                reply = AddonRegistry.acquisition(level.getServer(), provider, Action.CANCEL, demand);
            }
            if (reply.delivered() < row.getInt("delivered") || (long) reply.delivered() + reply.inTransit() > count
                    || reply.state() == State.DELIVERED && reply.delivered() != count || reply.terminal() && reply.inTransit() != 0
                    || reply.state() == State.UNKNOWN || reply.state() == State.UNSUPPORTED) { continue; }
            if (reply.depot() != null) {
                if (row.contains("depot", Tag.TAG_LONG) && row.getLong("depot") != reply.depot().asLong()) { continue; }
                if (!row.contains("depot", Tag.TAG_LONG)) { row.putLong("depot", reply.depot().asLong()); setDirty(); }
            }
            if (!row.getString("state").equals(reply.state().name()) || row.getInt("delivered") != reply.delivered() || row.getInt("inTransit") != reply.inTransit()) {
                if (committed(row)) { row.putBoolean("committed", true); }
                row.putString("state", reply.state().name()); row.putInt("delivered", reply.delivered());
                row.putInt("inTransit", reply.inTransit()); row.putBoolean("terminal", reply.terminal()); setDirty();
            }
        }
    }
}
