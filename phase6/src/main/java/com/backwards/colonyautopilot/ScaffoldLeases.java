// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Provenance for paid temporary scaffold floors, saved with the level in which they were placed. */
public final class ScaffoldLeases extends SavedData
{
    private static final String NAME = "colonyautopilot_scaffold_leases";
    private static final int MAX_PER_COLONY = 16;
    private static final int MAX_PER_LEVEL = 256;
    private static final Factory<ScaffoldLeases> FACTORY = new Factory<>(ScaffoldLeases::new, ScaffoldLeases::load, null);
    // World data is bound on the server thread before the block observer can see an edit.
    private static final Map<ServerLevel, ScaffoldLeases> LOADED = new WeakHashMap<>();
    private final Map<BlockPos, Lease> byPosition = new LinkedHashMap<>();
    private final Map<Integer, Map<Integer, Lease>> byOrder = new HashMap<>();
    private final Map<BlockPos, Lease> manuallyReleased = new LinkedHashMap<>();
    private int sweepIndex;
    private int manualSweepIndex;

    record Lease(int colony, int order, WorkOrderType type, int target, BlockPos site, String pack, String path,
                 int routeIndex, BlockPos before, BlockPos after, BlockPos pos, BlockState original, BlockState placed)
    {
        Lease
        {
            site = site.immutable();
            before = before.immutable();
            after = after.immutable();
            pos = pos.immutable();
        }

        static Lease forOrder(final int colony, final IBuilderWorkOrder order, final List<BlockPos> route, final int routeIndex,
          final BlockState original, final BlockState placed)
        {
            if (routeIndex <= 0 || routeIndex >= route.size() - 1) { return null; }
            return new Lease(colony, order.getID(), order.getWorkOrderType(), order.getTargetLevel(), order.getLocation(),
              order.getStructurePack(), order.getStructurePath(), routeIndex, route.get(routeIndex - 1), route.get(routeIndex + 1),
              route.get(routeIndex).below(), original, placed);
        }

        boolean matches(final IBuilderWorkOrder nativeOrder)
        {
            return nativeOrder != null && order == nativeOrder.getID() && type == nativeOrder.getWorkOrderType()
              && target == nativeOrder.getTargetLevel() && site.equals(nativeOrder.getLocation())
              && pack.equals(nativeOrder.getStructurePack()) && path.equals(nativeOrder.getStructurePath());
        }

        boolean matchesRoute(final List<BlockPos> route)
        {
            return routeIndex > 0 && routeIndex < route.size() - 1 && pos.above().equals(route.get(routeIndex))
              && before.equals(route.get(routeIndex - 1)) && after.equals(route.get(routeIndex + 1));
        }

        boolean foundingStep(){ return routeIndex==0 && placed!=null && placed.is(Blocks.COBBLESTONE); }

        private boolean valid()
        {
            return colony > 0 && order > 0 && type != null && (type == WorkOrderType.BUILD || type == WorkOrderType.UPGRADE)
              && target > 0 && target <= 10 && pack != null && !pack.isBlank() && pack.length() <= 160
              && path != null && !path.isBlank() && path.length() <= 512
              && (foundingStep() || routeIndex > 0 && routeIndex < 127) && !site.equals(pos) && !before.equals(after)
              && Math.abs((long) pos.getX() - site.getX()) <= 160 && Math.abs((long) pos.getZ() - site.getZ()) <= 160
              && Math.abs((long) pos.getY() - site.getY()) <= 49 && neighboringStep(pos.above(), before)
              && neighboringStep(pos.above(), after) && original != null && original.isAir()
              && (foundingStep() && before.getY()==pos.getY() && after.getY()==pos.getY()+2
                  || placed != null && placed.is(Blocks.SCAFFOLDING)
              && !placed.getValue(ScaffoldingBlock.WATERLOGGED) && placed.getValue(ScaffoldingBlock.DISTANCE) == 0
              && !placed.getValue(ScaffoldingBlock.BOTTOM));
        }

        private static boolean neighboringStep(final BlockPos origin, final BlockPos neighbor)
        {
            return Math.abs((long) origin.getX() - neighbor.getX()) + Math.abs((long) origin.getZ() - neighbor.getZ()) == 1
              && Math.abs((long) origin.getY() - neighbor.getY()) <= 1;
        }
    }

    static ScaffoldLeases get(final ServerLevel level)
    {
        final var leases = level.getDataStorage().computeIfAbsent(FACTORY, NAME);
        LOADED.put(level, leases);
        return leases;
    }

    static ScaffoldLeases find(final ServerLevel level) { return level.getDataStorage().get(FACTORY, NAME); }

    static void watch(final ServerLevel level)
    {
        final var leases = find(level);
        if (leases != null) { LOADED.put(level, leases); }
    }

    Lease at(final BlockPos position) { return byPosition.get(position); }

    Lease forOrder(final int colony, final int order) {
        var main=byOrder.getOrDefault(colony, Map.of()).get(order);
        return main!=null?main:byPosition.values().stream().filter(p->p.colony()==colony && p.order()==order).findFirst().orElse(null);
    }

    boolean canExtendFoundingExit(int colony,int order){
        if(byOrder.getOrDefault(colony,Map.of()).containsKey(order)){return false;}
        // If the Builder excavates another layer, a paid lower step can reconnect the existing one.
        return java.util.stream.Stream.concat(byPosition.values().stream(),manuallyReleased.values().stream())
            .filter(p->p.colony()==colony && p.order()==order).limit(6).count()<6;
    }

    List<Lease> forColony(final int colony) { return byPosition.values().stream().filter(p->p.colony()==colony).toList(); }

    List<Lease> nextBatch(final int limit)
    {
        final var batch = batch(byPosition, sweepIndex, limit);
        if (!batch.isEmpty()) { sweepIndex = (sweepIndex + batch.size()) % byPosition.size(); }
        return batch;
    }

    List<Lease> nextManualBatch(final int limit)
    {
        final var batch = batch(manuallyReleased, manualSweepIndex, limit);
        if (!batch.isEmpty()) { manualSweepIndex = (manualSweepIndex + batch.size()) % manuallyReleased.size(); }
        return batch;
    }

    private static List<Lease> batch(final Map<BlockPos, Lease> source, final int start, final int limit)
    {
        if (limit <= 0 || source.isEmpty()) { return List.of(); }
        final var all = new ArrayList<>(source.values());
        final int count = Math.min(limit, all.size());
        final var batch = new ArrayList<Lease>(count);
        for (int index = 0; index < count; index++)
        {
            batch.add(all.get((start + index) % all.size()));
        }
        return batch;
    }

    boolean reserve(final Lease lease)
    {
        if (!add(lease, false)) { return false; }
        setDirty();
        return true;
    }

    private int count() { return byPosition.size() + manuallyReleased.size(); }

    private boolean add(final Lease lease, final boolean manual)
    {
        if (lease == null || !lease.valid() || count() >= MAX_PER_LEVEL || byPosition.containsKey(lease.pos())
              || manuallyReleased.containsKey(lease.pos())) { return false; }
        final long occupied = byPosition.values().stream().filter(entry -> entry.colony() == lease.colony()).count();
        final long edited = manuallyReleased.values().stream().filter(entry -> entry.colony() == lease.colony()).count();
        if (occupied + edited >= MAX_PER_COLONY) { return false; }
        if (manual)
        {
            manuallyReleased.put(lease.pos(), lease);
            return true;
        }
        if(lease.foundingStep()){
            if(!canExtendFoundingExit(lease.colony(),lease.order())){return false;}
            byPosition.put(lease.pos(),lease);
            return true;
        }
        if(forOrder(lease.colony(),lease.order())!=null){return false;}
        final var orders = byOrder.computeIfAbsent(lease.colony(), ignored -> new HashMap<>());
        if (orders.putIfAbsent(lease.order(), lease) != null) { return false; }
        byPosition.put(lease.pos(), lease);
        return true;
    }

    boolean release(final Lease lease)
    {
        if (lease == null || byPosition.get(lease.pos()) != lease) { return false; }
        byPosition.remove(lease.pos());
        if(lease.foundingStep()){setDirty();return true;}
        final var orders = byOrder.get(lease.colony());
        orders.remove(lease.order());
        if (orders.isEmpty()) { byOrder.remove(lease.colony()); }
        setDirty();
        return true;
    }

    boolean manuallyReleased(final int colony, final int order, final BlockPos pos)
    {
        final var edit = manuallyReleased.get(pos);
        return edit != null && edit.colony() == colony && edit.order() == order;
    }

    void relinquish(final BlockPos pos)
    {
        final var current = at(pos);
        if (release(current)) { manuallyReleased.put(current.pos(), current); }
    }

    void forgetManualRelease(final Lease lease)
    {
        if (lease != null && manuallyReleased.get(lease.pos()) == lease)
        {
            manuallyReleased.remove(lease.pos());
            setDirty();
        }
    }

    /** A real external state change forfeits ownership even if the same scaffolding is restored before cleanup. */
    public static void blockChanged(final ServerLevel level, final BlockPos position)
    {
        if (!level.getServer().isSameThread()) { return; }
        final var leases = LOADED.get(level);
        if (leases != null) { leases.relinquish(position); }
    }

    static ScaffoldLeases load(final CompoundTag tag, final HolderLookup.Provider registries)
    {
        final var leases = new ScaffoldLeases();
        for (final Tag item : tag.getList("scaffolds", Tag.TAG_COMPOUND))
        {
            if (leases.count() == MAX_PER_LEVEL) { break; }
            if (!(item instanceof CompoundTag row) || !row.contains("site", Tag.TAG_LONG) || !row.contains("pos", Tag.TAG_LONG)
                  || !row.contains("before", Tag.TAG_LONG) || !row.contains("after", Tag.TAG_LONG)
                  || !row.contains("original", Tag.TAG_COMPOUND) || !row.contains("placed", Tag.TAG_COMPOUND)) { continue; }
            final WorkOrderType type = switch (row.getString("type"))
            {
                case "BUILD" -> WorkOrderType.BUILD;
                case "UPGRADE" -> WorkOrderType.UPGRADE;
                default -> null;
            };
            if (type == null) { continue; }
            final var blocks = registries.lookupOrThrow(Registries.BLOCK);
            final var original = row.getCompound("original");
            final var placed = row.getCompound("placed");
            final var originalState = NbtUtils.readBlockState(blocks, original);
            final var placedState = NbtUtils.readBlockState(blocks, placed);
            // NbtUtils supplies defaults for missing or invalid values. Cleanup requires exact provenance.
            if (!original.equals(NbtUtils.writeBlockState(originalState)) || !placed.equals(NbtUtils.writeBlockState(placedState))) { continue; }
            leases.add(new Lease(row.getInt("colony"), row.getInt("order"), type, row.getInt("target"), BlockPos.of(row.getLong("site")),
              row.getString("pack"), row.getString("path"), row.getInt("index"), BlockPos.of(row.getLong("before")),
              BlockPos.of(row.getLong("after")), BlockPos.of(row.getLong("pos")), originalState, placedState), row.getBoolean("manual"));
        }
        return leases;
    }

    @Override
    public CompoundTag save(final CompoundTag tag, final HolderLookup.Provider registries)
    {
        final var rows = new ListTag();
        byPosition.values().forEach(lease -> rows.add(write(lease, false)));
        manuallyReleased.values().forEach(lease -> rows.add(write(lease, true)));
        tag.put("scaffolds", rows);
        return tag;
    }

    private static CompoundTag write(final Lease lease, final boolean manual)
    {
        final var row = new CompoundTag();
        row.putInt("colony", lease.colony());
        row.putInt("order", lease.order());
        row.putString("type", lease.type().name());
        row.putInt("target", lease.target());
        row.putLong("site", lease.site().asLong());
        row.putString("pack", lease.pack());
        row.putString("path", lease.path());
        row.putInt("index", lease.routeIndex());
        row.putLong("before", lease.before().asLong());
        row.putLong("after", lease.after().asLong());
        row.putLong("pos", lease.pos().asLong());
        row.put("original", NbtUtils.writeBlockState(lease.original()));
        row.put("placed", NbtUtils.writeBlockState(lease.placed()));
        if (manual) { row.putBoolean("manual", true); }
        return row;
    }
}
