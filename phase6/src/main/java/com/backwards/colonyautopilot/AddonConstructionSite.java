// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi.Region;
import com.backwards.colonyautopilot.api.AddonApi.Result;
import com.backwards.colonyautopilot.api.AddonApi.State;
import com.minecolonies.api.colony.IColony;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

/** A live bounded protection observation, not a tactical selector or placement authorization. */
final class AddonConstructionSite
{
    private AddonConstructionSite() {}

    static Result observe(final IColony colony, final Region region)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread())
        {
            return blocked("The colony world is unavailable");
        }
        final BlockPos min = region.min(), max = region.max();
        final long width = (long) max.getX() - min.getX() + 1, height = (long) max.getY() - min.getY() + 1,
          length = (long) max.getZ() - min.getZ() + 1;
        if (width > 32 || height > 32 || length > 32 || width * height * length > 4_096)
        {
            return blocked("The site exceeds the bounded protection scan (32 per axis, 4096 blocks)");
        }
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        final var orders = colony.getWorkManager().getWorkOrders().values();
        if (buildings.size() > 512 || orders.size() > 256) { return blocked("The site cannot be fully checked within the colony scan limit"); }
        final var footprint = new SiteSelector.Footprint(min.getX(), min.getZ(), max.getX(), max.getZ());
        if (ProtectedZones.savedBoxes(level, colony.getID()).stream().anyMatch(box -> intersects(footprint, box))
          || DashboardSiteSettings.pinnedRoadFootprints(colony).stream().anyMatch(box -> intersects(footprint, box))
          || CoordinatedSites.protectedCorridors(colony, null).stream().anyMatch(box -> intersects(footprint, box)))
        {
            return blocked("The site overlaps a protected plot or reserved access corridor");
        }
        for (final var plot : DashboardSiteSettings.plots(colony).values())
        {
            if (footprint.intersects(plot.getX() - 8, plot.getZ() - 8, plot.getX() + 8, plot.getZ() + 8))
            {
                return blocked("The site overlaps a player-selected construction plot");
            }
        }
        for (final var building : buildings)
        {
            if ((building.getBuildingLevel() < 1 || DashboardSiteSettings.protectedBuilding(colony, building.getID()))
              && intersects(footprint, SiteSelector.boxOf(building)))
            {
                return blocked("The site overlaps an unfinished or manually protected building");
            }
        }
        final AABB bounds = new AABB(min.getX(), min.getY(), min.getZ(), (double) max.getX() + 1, (double) max.getY() + 1, (double) max.getZ() + 1);
        for (final var order : orders)
        {
            final AABB work = order.getBoundingBox();
            if (work.getXsize() == 0 && work.getZsize() == 0
              ? footprint.intersects(order.getLocation().getX() - 16, order.getLocation().getZ() - 16,
                  order.getLocation().getX() + 16, order.getLocation().getZ() + 16)
              : bounds.intersects(work))
            {
                return blocked("The site overlaps an active native construction or upgrade order");
            }
        }
        for (final BlockPos position : BlockPos.betweenClosed(min, max))
        {
            if (!level.isInWorldBounds(position) || !level.isLoaded(position) || !DistrictPlanning.claimedAnchor(colony, level, position))
            {
                return blocked("The full occupied space must be loaded and claimed by this colony");
            }
            if (DashboardSiteSettings.rejectedPlot(colony, position)) { return blocked("The site contains a player-rejected position"); }
        }
        return new Result(State.COMPLETED, "Claims, protected plots and active work checked; the provider must still verify support, clearance, access, ownership and live locks");
    }

    private static boolean intersects(final SiteSelector.Footprint first, final SiteSelector.Footprint second)
    {
        return first.intersects(second.minX(), second.minZ(), second.maxX(), second.maxZ());
    }
    private static Result blocked(final String detail) { return new Result(State.BLOCKED, detail); }
}
