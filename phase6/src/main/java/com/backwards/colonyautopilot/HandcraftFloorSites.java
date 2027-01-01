// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Optional workstation inference for loaded, untagged native workshops. */
final class HandcraftFloorSites
{
    private static final int REVIEW_TICKS = 100;
    private static final int MAX_ROUTE_CHECKS = 8;
    private static final Map<AbstractBuilding, Review> REVIEWS = new WeakHashMap<>();

    private record Review(long checkedAt, List<BlockPos> sites) {}

    private HandcraftFloorSites() {}

    static List<BlockPos> stations(final AbstractBuilding hut, final ServerLevel level)
    {
        if (!AutopilotConfig.get(hut.getColony(), AutopilotConfig.COOP_HANDCRAFT_FLOOR_SITES)) { return List.of(); }
        final var corners = hut.getCorners();
        final var protect = ProtectedZones.footprintsFor(hut.getColony());
        final long now = level.getGameTime();
        final var previous = REVIEWS.get(hut);
        if (previous != null && now >= previous.checkedAt() && now < previous.checkedAt() + REVIEW_TICKS)
        {
            return previous.sites().stream().filter(pos -> suitable(hut, level, pos, corners.getA(), corners.getB(), protect)).toList();
        }
        if (!CooperationDirector.canSchedule(hut.getColony(), level)) { return List.of(); }
        final BlockPos anchor = hut.getID();
        TickBudget.spend(9 * 9);
        final var candidates = BlockPos.betweenClosedStream(anchor.offset(-4, -1, -4), anchor.offset(4, 1, 4))
          .filter(pos -> anchor.distManhattan(pos) >= 2 && suitable(hut, level, pos, corners.getA(), corners.getB(), protect))
          .map(BlockPos::immutable)
          .sorted(Comparator.comparingInt((BlockPos pos) -> anchor.distManhattan(pos)).thenComparing(pos -> pos)).toList();
        final List<BlockPos> selected = new ArrayList<>();
        int searches = 0;
        for (final BlockPos pos : candidates)
        {
            if (selected.size() == HandcraftTeamStaffing.maximumCrew(hut) || searches >= MAX_ROUTE_CHECKS || !TickBudget.has()) { break; }
            if (selected.stream().anyMatch(other -> other.distManhattan(pos) < 3)) { continue; }
            searches++;
            TickBudget.spend(64);
            if (HousingCommutes.route(level, anchor, pos).isPresent()) { selected.add(pos); }
        }
        final List<BlockPos> stations = List.copyOf(selected);
        REVIEWS.put(hut, new Review(now, stations));
        return stations;
    }

    private static boolean suitable(final AbstractBuilding hut, final ServerLevel level, final BlockPos pos,
      final BlockPos min, final BlockPos max, final List<SiteSelector.Footprint> protect)
    {
        if (pos.getX() <= min.getX() || pos.getX() >= max.getX() || pos.getZ() <= min.getZ() || pos.getZ() >= max.getZ()
              || pos.getY() < min.getY() || pos.getY() + 1 > max.getY() || !HousingCommutes.standable(level, pos)
              || IColonyManager.getInstance().getColonyByPosFromWorld(level, pos) != hut.getColony()
              || protect.stream().anyMatch(box -> box.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ())))
        {
            return false;
        }
        // Keep a choice of approaches on the same indoor floor instead of claiming a narrow passage.
        return Direction.Plane.HORIZONTAL.stream().filter(side -> HousingCommutes.standable(level, pos.relative(side))).limit(3).count() == 3;
    }
}
