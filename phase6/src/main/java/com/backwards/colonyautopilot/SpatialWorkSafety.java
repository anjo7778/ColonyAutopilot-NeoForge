// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Keeps the existing Builder on its native order while an accepted worksite loses safe access. */
public final class SpatialWorkSafety
{
    private static final int RECHECK = 10;
    private static final int MAX_ORDERS = 32;
    private static final Map<IColony, Map<Integer, Review>> REVIEWS = new WeakHashMap<>();

    private record Review(SpatialCommitments.Plan plan, long at, String hold) {}

    private SpatialWorkSafety() {}

    public static boolean accessBlocked(final BuildingBuilder builder, final IBuilderWorkOrder order)
    {
        final IColony colony = builder.getColony();
        if (!(order instanceof WorkOrderBuilding) || order.getWorkOrderType() != WorkOrderType.BUILD
              && order.getWorkOrderType() != WorkOrderType.UPGRADE || !CoordinatedSites.enabled(colony)
              || !(colony.getWorld() instanceof ServerLevel level)) { return false; }
        final var plan = SpatialCommitments.workPlan(colony, order);
        if (plan == null) { return false; }
        final var reviews = REVIEWS.computeIfAbsent(colony, ignored -> new HashMap<>());
        final long now = level.getGameTime();
        final Review previous = reviews.get(order.getID());
        if (previous != null && previous.plan().equals(plan) && now - previous.at() < RECHECK) { return previous.hold() != null; }
        final var hut = colony.getServerBuildingManager().getBuilding(order.getLocation());
        final String hold = hut == null ? "native site is unavailable" : CoordinatedSites.planHold(colony, hut, level, plan);
        if (reviews.size() >= MAX_ORDERS)
        {
            reviews.entrySet().removeIf(entry -> now - entry.getValue().at() >= RECHECK);
        }
        if (reviews.size() < MAX_ORDERS) { reviews.put(order.getID(), new Review(plan, now, hold)); }
        return hold != null;
    }

    public static boolean excavationBlocked(final BuildingBuilder builder, final IBuilderWorkOrder order, final BlockPos target)
    {
        final var colony = builder.getColony();
        if (!(order instanceof WorkOrderBuilding) || !CoordinatedSites.enabled(colony)
              || !(colony.getWorld() instanceof ServerLevel level)) { return false; }
        if (accessBlocked(builder, order)) { return true; }
        if (target == null) { return false; }
        final var original = SpatialCommitments.plan(colony, order.getLocation());
        if (original == null) { return false; }
        final var plan = SpatialCommitments.workPlan(colony, order);
        final boolean extension = order.getWorkOrderType() == WorkOrderType.UPGRADE && plan != original
          && !original.plot().intersects(target.getX(), target.getZ(), target.getX(), target.getZ());
        if (order.getWorkOrderType() != WorkOrderType.BUILD && !extension) { return false; }
        if (target.equals(order.getLocation())) { return true; }
        if (!plan.plot().intersects(target.getX(), target.getZ(), target.getX(), target.getZ())
              || !DistrictPlanning.claimedAnchor(colony, level, target) || level.isOutsideBuildHeight(target)
              || ProtectedZones.footprintsFor(colony).stream().anyMatch(zone -> zone.intersects(target.getX(), target.getZ(), target.getX(), target.getZ()))) { return true; }
        final var state = level.getBlockState(target);
        if (state.isAir() || CoordinatedSites.clearableGround(state)) { return false; }
        CoordinatedSites.report(colony, "Native site clearing held at " + target.toShortString() + " · unexpected block");
        return true;
    }
}
