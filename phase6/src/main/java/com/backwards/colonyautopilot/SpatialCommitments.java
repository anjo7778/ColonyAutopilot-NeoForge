// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingRemovedModEvent;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** The loaded native hut, projected preparation and accepted approach share one durable identity. */
public final class SpatialCommitments extends SavedData
{
    private static final String NAME = "colonyautopilot_spatial_commitments";
    private static final int MAX_PLANS = 128;
    private static final int MAX_ROUTE = 128;
    private static final Factory<SpatialCommitments> FACTORY = new Factory<>(SpatialCommitments::new, SpatialCommitments::load, null);
    private final Map<Integer, Map<BlockPos, Plan>> colonies = new HashMap<>();
    private final Map<Integer, Map<BlockPos, Alternate>> upgrades = new HashMap<>();

    record Alternate(int order, int target, Plan plan)
    {
        boolean matches(final IBuilderWorkOrder nativeOrder)
        {
            return nativeOrder instanceof WorkOrderBuilding && nativeOrder.getWorkOrderType() == WorkOrderType.UPGRADE
              && order == nativeOrder.getID() && target == nativeOrder.getTargetLevel() && plan.site().equals(nativeOrder.getLocation())
              && plan.pack().equals(nativeOrder.getStructurePack());
        }
    }

    record Plan(BlockPos site, ResourceLocation hut, String pack, SiteSelector.Footprint plot, SiteSelector.Footprint envelope,
                List<BlockPos> route, boolean road, int cut, int fill, BlockPos bridge)
    {
        Plan
        {
            site = site.immutable();
            route = route.stream().map(BlockPos::immutable).toList();
            bridge = bridge == null ? null : bridge.immutable();
        }

        BlockPos join() { return route.getLast(); }
    }

    static SpatialCommitments get(final ServerLevel level) { return level.getDataStorage().computeIfAbsent(FACTORY, NAME); }

    static SpatialCommitments find(final ServerLevel level) { return level.getDataStorage().get(FACTORY, NAME); }

    static Plan plan(final IColony colony, final BlockPos anchor)
    {
        final var saved = colony.getWorld() instanceof ServerLevel level ? find(level) : null;
        return saved == null ? null : saved.getPlan(colony.getID(), anchor);
    }

    Plan getPlan(final int colony, final BlockPos anchor) { return colonies.getOrDefault(colony, Map.of()).get(anchor); }

    List<Plan> plans(final int colony) { return List.copyOf(colonies.getOrDefault(colony, Map.of()).values()); }

    List<Plan> protections(final IColony colony)
    {
        final var current = new ArrayList<>(plans(colony.getID()));
        for (final var alternate : upgrades.getOrDefault(colony.getID(), Map.of()).values())
        {
            if (active(colony, alternate))
            {
                current.add(alternate.plan());
            }
        }
        return current;
    }

    static Plan workPlan(final IColony colony, final IBuilderWorkOrder order)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)) { return null; }
        final var saved = find(level);
        if (saved == null) { return null; }
        final var alternate = saved.upgrades.getOrDefault(colony.getID(), Map.of()).get(order.getLocation());
        return alternate != null && alternate.matches(order) ? alternate.plan() : saved.getPlan(colony.getID(), order.getLocation());
    }

    Plan getWorkPlan(final int colony, final BlockPos location, final int order, final int target)
    {
        final Alternate a = upgrades.getOrDefault(colony, Map.of()).get(location);
        return a != null && a.order() == order && a.target() == target ? a.plan() : getPlan(colony, location);
    }

    private static boolean active(final IColony colony, final Alternate alternate)
    {
        return alternate.matches(colony.getWorkManager().getWorkOrder(alternate.order(), WorkOrderBuilding.class));
    }

    Alternate activeUpgrade(final IColony colony, final BlockPos site)
    {
        final var alternate = upgrades.getOrDefault(colony.getID(), Map.of()).get(site);
        return alternate != null && active(colony, alternate) ? alternate : null;
    }

    boolean stage(final int colony, final WorkOrderBuilding order, final Plan plan)
    {
        final var original = getPlan(colony, plan.site());
        final var alternate = new Alternate(order.getID(), order.getTargetLevel(), plan);
        if (original == null || !original.hut().equals(plan.hut()) || !original.pack().equals(plan.pack())
              || !valid(plan) || !alternate.matches(order)) { return false; }
        upgrades.computeIfAbsent(colony, ignored -> new TreeMap<>()).put(plan.site(), alternate);
        setDirty();
        return true;
    }

    /** Fresh native orders can reuse an ID that was retired before a restart. */
    public static void nativeOrderAdded(final IColony colony, final WorkOrderBuilding order)
    {
        if (order.getWorkOrderType() != WorkOrderType.UPGRADE || !(colony.getWorld() instanceof ServerLevel level)) { return; }
        final var saved = find(level);
        final var rows = saved == null ? null : saved.upgrades.get(colony.getID());
        final var alternate = rows == null ? null : rows.get(order.getLocation());
        if (alternate != null && (alternate.order() == order.getID() || !active(colony, alternate)))
        {
            rows.remove(order.getLocation());
            saved.setDirty();
        }
    }

    /** The native completion event comes after its work order leaves the queue. Reconcile outside that call stack. */
    public static void reconcileNativeOrders(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !CoordinatedSites.enabled(colony)) { return; }
        final var saved = find(level);
        final var rows = saved == null ? null : saved.upgrades.get(colony.getID());
        if (rows != null && rows.values().removeIf(alternate -> !active(colony, alternate)))
        {
            if (rows.isEmpty()) { saved.upgrades.remove(colony.getID()); }
            saved.setDirty();
        }
    }

    boolean hasRoom(final int colony, final BlockPos at)
    {
        final var rows = colonies.getOrDefault(colony, Map.of());
        return rows.containsKey(at) || rows.size() < MAX_PLANS;
    }

    void put(final int colony, final Plan plan)
    {
        if (valid(plan) && hasRoom(colony, plan.site()))
        {
            colonies.computeIfAbsent(colony, ignored -> new TreeMap<>()).put(plan.site(), plan);
            setDirty();
        }
    }

    static void subscribe()
    {
        final var bus = IMinecoloniesAPI.getInstance().getEventBus();
        bus.subscribe(BuildingRemovedModEvent.class, event -> {
            final var hut = event.getBuilding();
            if (hut != null && hut.getColony().getWorld() instanceof ServerLevel level)
            {
                final var saved = find(level);
                final var records = saved == null ? null : saved.colonies.get(hut.getColony().getID());
                if (records != null && records.remove(hut.getID()) != null) { saved.setDirty(); }
                final var alternates = saved == null ? null : saved.upgrades.get(hut.getColony().getID());
                if (alternates != null && alternates.remove(hut.getID()) != null) { saved.setDirty(); }
            }
        });
        bus.subscribe(ColonyDeletedModEvent.class, event -> {
            final var colony = event.getColony();
            if (colony != null && colony.getWorld() instanceof ServerLevel level)
            {
                final var saved = find(level);
                if (saved != null && saved.colonies.remove(colony.getID()) != null) { saved.setDirty(); }
                if (saved != null && saved.upgrades.remove(colony.getID()) != null) { saved.setDirty(); }
            }
        });
        bus.subscribe(BuildingConstructionModEvent.class, event -> {
            final var building = event.getBuilding();
            final var order = event.getWorkOrder();
            if (building == null || order == null || building.getBuildingLevel() < order.getTargetLevel()
                  || !(building.getColony().getWorld() instanceof ServerLevel level)) { return; }
            final var saved = find(level);
            final int colony = building.getColony().getID();
            final var alternates = saved == null ? null : saved.upgrades.get(colony);
            final var staged = alternates == null ? null : alternates.get(building.getID());
            if (staged != null && staged.matches(order))
            {
                saved.put(colony, staged.plan());
                alternates.remove(building.getID());
            }
        });
    }

    static boolean valid(final Plan plan)
    {
        if (plan.hut() == null || plan.pack().isBlank() || plan.pack().length() > 160 || plan.route().isEmpty()
              || plan.route().size() > MAX_ROUTE || plan.cut() < 0 || plan.cut() > 128 || plan.fill() < 0 || plan.fill() > 128
              || !valid(plan.plot(), plan.site()) || !valid(plan.envelope(), plan.site())) { return false; }
        final var plot = plan.plot();
        final var envelope = plan.envelope();
        if (envelope.minX() > plot.minX() || envelope.minZ() > plot.minZ() || envelope.maxX() < plot.maxX()
              || envelope.maxZ() < plot.maxZ() || plan.bridge() != null && !nearSite(plan.bridge(), plan.site())) { return false; }
        BlockPos previous = null;
        for (final BlockPos pos : plan.route())
        {
            if (!nearSite(pos, plan.site()) || plot.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ())
                  || previous != null && (Math.abs(pos.getY() - previous.getY()) > 1
                    || Math.abs(pos.getX() - previous.getX()) + Math.abs(pos.getZ() - previous.getZ()) != 1)) { return false; }
            previous = pos;
        }
        return true;
    }

    private static boolean nearSite(final BlockPos pos, final BlockPos site)
    {
        return Math.abs(pos.getX() - site.getX()) <= 160 && Math.abs(pos.getZ() - site.getZ()) <= 160
          && Math.abs(pos.getY() - site.getY()) <= 48;
    }

    private static boolean valid(final SiteSelector.Footprint box, final BlockPos anchor)
    {
        return box.minX() <= box.maxX() && box.minZ() <= box.maxZ()
          && box.maxX() - box.minX() <= 128 && box.maxZ() - box.minZ() <= 128
          && box.intersects(anchor.getX(), anchor.getZ(), anchor.getX(), anchor.getZ());
    }

    static SpatialCommitments load(final CompoundTag tag, final HolderLookup.Provider registries)
    {
        final var saved = new SpatialCommitments();
        for (final Tag entry : tag.getList("plans", Tag.TAG_COMPOUND))
        {
            if (!(entry instanceof CompoundTag row) || !row.contains("site", Tag.TAG_LONG)) { continue; }
            final int colony = row.getInt("colony");
            final BlockPos site = BlockPos.of(row.getLong("site"));
            if (colony <= 0 || !saved.hasRoom(colony, site)) { continue; }
            final var plan = readPlan(row, site);
            if (plan == null) { continue; }
            saved.colonies.computeIfAbsent(colony, ignored -> new TreeMap<>()).put(site, plan);
            if (row.contains("alternate", Tag.TAG_COMPOUND))
            {
                final var upgrade = row.getCompound("alternate");
                final var replacement = readPlan(upgrade, site);
                final int order = upgrade.getInt("order"), target = upgrade.getInt("target");
                if (replacement != null && replacement.hut().equals(plan.hut()) && replacement.pack().equals(plan.pack())
                      && order > 0 && target >= 2 && target <= 10)
                {
                    saved.upgrades.computeIfAbsent(colony, ignored -> new TreeMap<>()).put(site, new Alternate(order, target, replacement));
                }
            }
        }
        return saved;
    }

    @Override
    public CompoundTag save(final CompoundTag tag, final HolderLookup.Provider registries)
    {
        final ListTag rows = new ListTag();
        colonies.forEach((colony, plans) -> plans.values().forEach(plan -> {
            final CompoundTag row = writePlan(plan);
            row.putInt("colony", colony);
            row.putLong("site", plan.site().asLong());
            final var alternate = upgrades.getOrDefault(colony, Map.of()).get(plan.site());
            if (alternate != null)
            {
                final var item = writePlan(alternate.plan());
                item.putInt("order", alternate.order());
                item.putInt("target", alternate.target());
                row.put("alternate", item);
            }
            rows.add(row);
        }));
        tag.put("plans", rows);
        return tag;
    }

    private static Plan readPlan(final CompoundTag row, final BlockPos site)
    {
        final int[] plot = row.getIntArray("plot");
        final int[] envelope = row.getIntArray("envelope");
        final long[] route = row.getLongArray("route");
        if (plot.length != 4 || envelope.length != 4 || route.length == 0 || route.length > MAX_ROUTE) { return null; }
        final var plan = new Plan(site, ResourceLocation.tryParse(row.getString("hut")), row.getString("pack"), box(plot), box(envelope),
          java.util.Arrays.stream(route).mapToObj(BlockPos::of).toList(), row.getBoolean("road"), row.getInt("cut"), row.getInt("fill"),
          row.contains("bridge", Tag.TAG_LONG) ? BlockPos.of(row.getLong("bridge")) : null);
        return valid(plan) ? plan : null;
    }

    private static CompoundTag writePlan(final Plan plan)
    {
        final var row = new CompoundTag();
        row.putString("hut", plan.hut().toString());
        row.putString("pack", plan.pack());
        row.putIntArray("plot", box(plan.plot()));
        row.putIntArray("envelope", box(plan.envelope()));
        row.putLongArray("route", plan.route().stream().mapToLong(BlockPos::asLong).toArray());
        row.putBoolean("road", plan.road());
        row.putInt("cut", plan.cut());
        row.putInt("fill", plan.fill());
        if (plan.bridge() != null) { row.putLong("bridge", plan.bridge().asLong()); }
        return row;
    }

    private static SiteSelector.Footprint box(final int[] values) { return new SiteSelector.Footprint(values[0], values[1], values[2], values[3]); }

    private static int[] box(final SiteSelector.Footprint box) { return new int[] {box.minX(), box.minZ(), box.maxX(), box.maxZ()}; }
}
