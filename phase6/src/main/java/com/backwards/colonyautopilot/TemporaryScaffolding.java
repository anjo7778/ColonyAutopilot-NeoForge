// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.util.WorkerUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** A Builder can restore one backed, missing approach step while its native order remains in charge. */
public final class TemporaryScaffolding
{
    private static final int RETRY = 40;
    private static final int CLEANUP_BATCH = 4;
    private static final Map<AbstractEntityCitizen, Long> NEXT = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<ScaffoldLeases.Lease, Long>> QUIET = new WeakHashMap<>();
    private static final Map<ScaffoldLeases.Lease,Long> NEXT_EXIT_CHECK=new WeakHashMap<>();
    private static final Map<IColony, String> LAST = new WeakHashMap<>();
    private static final ThreadLocal<BlockWrite> OUR_WRITE = new ThreadLocal<>();

    private record BlockWrite(ServerLevel level, BlockPos position, BlockState previous, BlockState next) {}

    private static ItemStack material() { return new ItemStack(Blocks.SCAFFOLDING); }

    private static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.SPEC.isLoaded() && CoordinatedSites.enabled(colony)
          && AutopilotConfig.live(colony, AutopilotConfig.TEMPORARY_SCAFFOLDING)
          && (!GovernorSettings.enabled(colony) || GovernorSettings.mode(colony) != GovernorSettings.Mode.PAUSED);
    }

    static SpatialApproach.TemporaryFloor floorFor(final IColony colony, final ServerLevel level, final SpatialCommitments.Plan plan)
    {
        final var saved = ScaffoldLeases.find(level);
        if (saved == null || plan.bridge() != null) { return null; }
        for (final var lease : saved.forColony(colony.getID()))
        {
            if (lease.site().equals(plan.site()) && lease.matchesRoute(plan.route()) && DistrictPlanning.claimedAnchor(colony, level, lease.pos())
                  && level.getBlockState(lease.pos()) == lease.placed())
            {
                return new SpatialApproach.TemporaryFloor(lease.pos(), true);
            }
        }
        return null;
    }

    /** Called only from the assigned native lead's build or mining state while its reserved route is held. */
    public static void help(final AbstractEntityCitizen worker, final BuildingBuilder builder, final IBuilderWorkOrder order)
    {
        final var colony = builder.getColony();
        if (!enabled(colony) || !(worker.level() instanceof ServerLevel level) || !worker.isAlive()
              || !(order instanceof WorkOrderBuilding) || !builder.getID().equals(order.getClaimedBy())
              || order.getWorkOrderType() != WorkOrderType.BUILD && order.getWorkOrderType() != WorkOrderType.UPGRADE
              || worker.getCitizenData().isPaused() || worker.getCitizenData().isAsleep() || !TickBudget.optional()) { return; }
        final long now = level.getGameTime();
        if (now < NEXT.getOrDefault(worker, Long.MIN_VALUE)) { return; }
        NEXT.put(worker, now + RETRY);
        final var plan = SpatialCommitments.workPlan(colony, order);
        final var hut = colony.getServerBuildingManager().getBuilding(order.getLocation());
        if (plan == null || plan.bridge() != null || hut == null || DashboardSiteSettings.protectedBuilding(colony, hut.getID())) { return; }
        final var current = ScaffoldLeases.find(level);
        if (current != null && current.forOrder(colony.getID(), order.getID()) != null) { return; }
        final var route = plan.route();
        TickBudget.spend(4 + route.size());
        BlockPos missing = null;
        int index = -1;
        for (int i = 2; i < route.size() - 1; i++)
        {
            final var pos = route.get(i).below();
            if (!DistrictPlanning.claimedAnchor(colony, level, pos)) { return; }
            if (!level.getBlockState(pos).isAir()) { continue; }
            if (missing != null) { return; }
            missing = pos;
            index = i;
        }
        if (missing == null || pinned(colony, missing) || shared(colony, level, plan, missing)
              || CoordinatedSites.planHold(colony, hut, level, plan, new SpatialApproach.TemporaryFloor(missing, true)) != null)
        {
            return;
        }
        final var pos = missing;
        if (current != null && current.manuallyReleased(colony.getID(), order.getID(), pos))
        {
            report(colony, "respecting an external Scaffold removal at " + pos.toShortString());
            return;
        }
        final var owner = HutPlacement.owner(colony, level);
        if (!level.mayInteract(owner, pos) || !colony.getPermissions().hasPermission(owner, Action.PLACE_BLOCKS)
              || ScaffoldingBlock.getDistance(level, pos) != 0 || level.getBlockEntity(pos) != null) { return; }
        final var stack = material();
        final var inventory = worker.getInventoryCitizen();
        final int slot = InventoryUtils.findFirstSlotInItemHandlerWith(inventory, item -> ItemStack.isSameItemSameComponents(item, stack));
        if (slot < 0)
        {
            requestMaterial(builder, worker, stack);
            report(colony, "waiting for one paid Scaffold at " + pos.toShortString());
            return;
        }
        if (!NativeBuilderPlacement.canReach(worker, pos))
        {
            if (worker.getNavigation().isDone())
            {
                final BlockPos before = route.get(index - 1);
                final BlockPos after = route.get(index + 1);
                final BlockPos stand = before.distSqr(worker.blockPosition()) < after.distSqr(worker.blockPosition()) ? before : after;
                if (HousingCommutes.standable(level, stand))
                {
                    worker.getNavigation().moveTo(stand.getX() + 0.5D, stand.getY(), stand.getZ() + 0.5D, 1.0D);
                }
            }
            return;
        }
        if (!level.getEntitiesOfClass(LivingEntity.class, new AABB(pos)).isEmpty()) { return; }
        final var previous = level.getBlockState(pos);
        final var expected = Blocks.SCAFFOLDING.defaultBlockState().setValue(ScaffoldingBlock.DISTANCE, 0)
          .setValue(ScaffoldingBlock.BOTTOM, false).setValue(ScaffoldingBlock.WATERLOGGED, false);
        if (!previous.isAir() || !expected.canSurvive(level, pos)
              || !ItemStack.matches(stack, inventory.extractItem(slot, 1, true))) { return; }
        final var saved = ScaffoldLeases.get(level);
        final var lease = ScaffoldLeases.Lease.forOrder(colony.getID(), order, route, index, previous, expected);
        if (!saved.reserve(lease)) { return; }
        final var snapshot = BlockSnapshot.create(level.dimension(), level, pos);
        final ItemStack paid = inventory.extractItem(slot, 1, false);
        boolean installed = false;
        try
        {
            if (ItemStack.matches(stack, paid) && setOwnedBlock(level, pos, expected)
                  && !EventHooks.onBlockPlace(owner, snapshot, Direction.UP)
                  && saved.at(pos) == lease && level.getBlockState(pos) == expected)
            {
                installed = true;
                WorkerUtil.faceBlock(pos, worker);
                worker.swing(InteractionHand.MAIN_HAND);
                report(colony, "Builder placed a paid Scaffold at " + pos.toShortString() + " for native order #" + order.getID());
            }
        }
        catch (final RuntimeException failure)
        {
            ColonyAutopilot.LOGGER.warn("[{}] Temporary scaffold placement at {} was interrupted", colony.getName(), pos.toShortString(), failure);
        }
        finally
        {
            if (!installed && saved.at(pos) == lease)
            {
                if (level.getBlockState(pos) == expected) { setOwnedBlock(level, pos, previous); }
                if (level.getBlockState(pos) != expected && saved.release(lease) && !paid.isEmpty())
                {
                    final var remaining = InventoryUtils.addItemStackToItemHandlerWithResult(inventory, inventory.insertItem(slot, paid, false));
                    if (!remaining.isEmpty()) { worker.spawnAtLocation(remaining); }
                }
            }
        }
    }

    private static void requestMaterial(final BuildingBuilder builder, final AbstractEntityCitizen worker, final ItemStack stack)
    {
        final var citizen = worker.getCitizenData();
        if (!builder.hasWorkerOpenRequestsFiltered(citizen.getId(), request -> request.getRequest() instanceof IDeliverable goods && goods.matches(stack))
              && builder.getCompletedRequestsOfCitizenOrBuilding(citizen).stream().noneMatch(request ->
                request.getRequest() instanceof IDeliverable goods && goods.matches(stack)))
        {
            builder.createRequest(citizen, new Stack(stack, true), true);
        }
    }

    @SubscribeEvent
    public void onLevelLoad(final LevelEvent.Load event)
    {
        if (event.getLevel() instanceof ServerLevel level) { ScaffoldLeases.watch(level); }
    }

    @SubscribeEvent
    public void onTick(final ServerTickEvent.Post event)
    {
        if (!AutopilotConfig.SPEC.isLoaded() || !AutopilotConfig.masterOn() || event.getServer().getTickCount() % RETRY != 0) { return; }
        for (final ServerLevel level : event.getServer().getAllLevels())
        {
            final var saved = ScaffoldLeases.find(level);
            if (saved == null || !TickBudget.optional()) { continue; }
            for (final var lease : saved.nextBatch(CLEANUP_BATCH)) { review(level, saved, lease); }
            for (final var lease : saved.nextManualBatch(CLEANUP_BATCH))
            {
                final var colony = IColonyManager.getInstance().getColonyByWorld(lease.colony(), level);
                if (colony != null && colony.getWorkManager().getWorkOrder(lease.order()) == null)
                {
                    saved.forgetManualRelease(lease);
                }
            }
        }
    }

    private static void review(final ServerLevel level, final ScaffoldLeases saved, final ScaffoldLeases.Lease lease)
    {
        final var pos = lease.pos();
        final var quiet = QUIET.computeIfAbsent(level, ignored -> new WeakHashMap<>());
        if (!level.isLoaded(pos)) { quiet.remove(lease); return; }
        if (level.getBlockState(pos) != lease.placed()) { saved.release(lease); quiet.remove(lease); return; }
        final var colony = IColonyManager.getInstance().getColonyByWorld(lease.colony(), level);
        if (colony == null || !(lease.foundingStep() ? FoundingAccess.enabled(colony) : enabled(colony)) || !DistrictPlanning.claimedAnchor(colony, level, pos)
              || DashboardSiteSettings.protectedBuilding(colony, lease.site()) || pinned(colony, pos)
              || colony.getWorkManager().getWorkOrders().values().stream().anyMatch(order -> lease.site().equals(order.getLocation()))
              || !level.getEntitiesOfClass(LivingEntity.class, new AABB(pos).inflate(2, 4, 2)).isEmpty()
              || nearbyDependent(level, pos))
        {
            quiet.remove(lease);
            return;
        }
        SpatialCommitments.Plan restored=null;
        if(lease.foundingStep()){
            long tick=level.getGameTime();
            var previous=NEXT_EXIT_CHECK.get(lease);
            if(previous!=null && tick>=previous && tick-previous<200){return;}
            NEXT_EXIT_CHECK.put(lease,tick);
            if(ProtectedZones.footprintsFor(colony).stream().anyMatch(z->z.intersects(pos.getX(),pos.getZ(),pos.getX(),pos.getZ()))
                || !FoundingAccess.safeWithout(level,lease)){quiet.remove(lease);return;}
        }else{
            final var hut = colony.getServerBuildingManager().getBuilding(lease.site());
            final var plan = SpatialCommitments.plan(colony, lease.site());
            if (hut == null || plan == null || plan.bridge() != null || !lease.matchesRoute(plan.route()) || shared(colony, level, plan, pos))
            {
                quiet.remove(lease);
                return;
            }
            final var route = new ArrayList<>(plan.route());
            route.set(lease.routeIndex(), pos);
            restored = new SpatialCommitments.Plan(plan.site(), plan.hut(), plan.pack(), plan.plot(), plan.envelope(),
              route, plan.road(), plan.cut(), plan.fill(), null);
            TickBudget.spend(4 + route.size());
            if (!SpatialCommitments.valid(restored) || CoordinatedSites.planHold(colony, hut, level, restored,
                  new SpatialApproach.TemporaryFloor(pos, false)) != null)
            {
                quiet.remove(lease);
                report(colony, "retaining the Scaffold at " + pos.toShortString() + " until the approach is safe without it");
                return;
            }
        }
        final long now = level.getGameTime();
        if (now - quiet.computeIfAbsent(lease, ignored -> now) < 2L * RETRY) { return; }
        final var owner = HutPlacement.owner(colony, level);
        if (!level.mayInteract(owner, pos) || !colony.getPermissions().hasPermission(owner, Action.BREAK_BLOCKS)
              || NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, lease.placed(), owner)).isCanceled()
              || saved.at(pos) != lease || level.getBlockState(pos) != lease.placed()) { return; }
        if (setOwnedBlock(level, pos, lease.original()) && level.getBlockState(pos) == lease.original() && saved.at(pos) == lease)
        {
            final var returned = new ItemEntity(level, pos.getX() + 0.5D, pos.getY() + 0.1D, pos.getZ() + 0.5D, new ItemStack(lease.placed().getBlock()));
            returned.setDefaultPickUpDelay();
            if (!level.addFreshEntity(returned))
            {
                if (level.getBlockState(pos) == lease.original()) { setOwnedBlock(level, pos, lease.placed()); }
                return;
            }
            saved.release(lease);
            quiet.remove(lease);
            if (restored != null && level.getBlockState(pos) == lease.original()) { SpatialCommitments.get(level).put(colony.getID(), restored); }
            report(colony, "recovered one "+lease.placed().getBlock().getName().getString()+" at " + pos.toShortString() + " and verified the restored approach");
        }
    }

    private static boolean nearbyDependent(final ServerLevel level, final BlockPos pos)
    {
        if (!level.getBlockState(pos.above()).isAir()) { return true; }
        for (final var direction : Direction.Plane.HORIZONTAL)
        {
            final var neighbor = pos.relative(direction);
            if (!level.isLoaded(neighbor) || level.getBlockState(neighbor).is(Blocks.SCAFFOLDING)) { return true; }
        }
        return false;
    }

    private static boolean pinned(final IColony colony, final BlockPos pos)
    {
        return DashboardSiteSettings.pinnedRoadFootprints(colony).stream().anyMatch(zone ->
          zone.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
    }

    private static boolean shared(final IColony colony, final ServerLevel level, final SpatialCommitments.Plan plan, final BlockPos pos)
    {
        final var spatial = SpatialCommitments.find(level);
        return spatial != null && spatial.protections(colony).stream().filter(other -> !other.equals(plan)).anyMatch(other ->
          other.route().stream().anyMatch(at -> Math.abs(at.getX() - pos.getX()) <= 1 && Math.abs(at.getZ() - pos.getZ()) <= 1));
    }

    static boolean setOwnedBlock(final ServerLevel level, final BlockPos pos, final BlockState state)
    {
        final var previous = OUR_WRITE.get();
        OUR_WRITE.set(new BlockWrite(level, pos, level.getBlockState(pos), state));
        try { return level.setBlockAndUpdate(pos, state); }
        finally { if (previous == null) { OUR_WRITE.remove(); } else { OUR_WRITE.set(previous); } }
    }

    public static void blockChanged(final ServerLevel level, final BlockPos pos, final BlockState previous, final BlockState next)
    {
        final var write = OUR_WRITE.get();
        if (write != null && write.level() == level && write.position().equals(pos) && write.previous() == previous && write.next() == next)
        {
            OUR_WRITE.remove();
            return;
        }
        ScaffoldLeases.blockChanged(level, pos);
    }

    static void report(final IColony colony, final String line) { LAST.put(colony, line); }

    static List<String> status(final IColony colony, final ServerLevel level)
    {
        final var saved = ScaffoldLeases.find(level);
        final var leases=saved==null?List.<ScaffoldLeases.Lease>of():saved.forColony(colony.getID());
        int count=leases.size();
        if(count==0 && !enabled(colony) && LAST.get(colony)==null){return List.of();}
        long foodSteps=leases.stream().filter(ScaffoldLeases.Lease::foundingStep).count();
        final String summary="Temporary scaffolding · "+(count-foodSteps)+" reserved approach steps"
            +(enabled(colony)?"":" (paused)")+(foodSteps==0?"":" · "+foodSteps+" paid founding food access step"+(FoundingAccess.enabled(colony)?"":" (paused)"));
        final var last = LAST.get(colony);
        return last == null ? List.of(summary) : List.of(summary, last);
    }
}
