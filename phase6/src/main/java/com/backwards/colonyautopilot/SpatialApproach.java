// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reviews a continuous, three-column-wide, loaded entrance approach without changing terrain. */
final class SpatialApproach
{
    private static final int SEARCH_BUDGET = 1_600;
    private static final int MAX_DISTANCE = 80;
    private static final int MAX_ROUTE = 128;
    private static final int MAX_JOINS = 24;
    private static final int MAX_SHIELDS = 512;
    private static final int MAX_JUNCTION_COLUMNS = 512;

    record TemporaryFloor(BlockPos position, boolean raised) {}

    record Review(List<BlockPos> route, BlockPos landing, int cut, int fill, String reason)
    {
        Review { route = List.copyOf(route); }

        boolean ready() { return reason == null && !route.isEmpty(); }

        int score()
        {
            int ascent = 0;
            for (int index = 1; index < route.size(); index++)
            {
                ascent += Math.abs(route.get(index).getY() - route.get(index - 1).getY());
            }
            return route.size() + 2 * ascent + 4 * (cut + fill);
        }
    }

    private SpatialApproach() {}

    static Review review(final ServerLevel level, final IColony colony, final SiteSelector.Result site, final SiteSelector.Placement placement,
      final SiteSelector.Footprint plot, final List<SiteSelector.Footprint> shields, final Map<Long, Integer> roadJunctions)
    {
        return review(level, colony, site, placement, plot, shields, roadJunctions, site.anchor().getY());
    }

    static Review review(final ServerLevel level, final IColony colony, final SiteSelector.Result site, final SiteSelector.Placement placement,
      final SiteSelector.Footprint plot, final List<SiteSelector.Footprint> shields, final Map<Long, Integer> roadJunctions, final int doorFeetY)
    {
        if (shields.size() > MAX_SHIELDS || roadJunctions.size() > MAX_JUNCTION_COLUMNS || !TickBudget.optional())
        {
            return blocked(null, "waiting for a bounded loaded approach review");
        }
        if (site.facing().getAxis().isVertical()) { return blocked(null, "the selected entrance has no horizontal approach"); }
        final BlockPos door = new BlockPos(site.anchor().getX() + placement.doorX(), doorFeetY, site.anchor().getZ() + placement.doorZ());
        if (!contains(plot, door)) { return blocked(null, "the selected entrance is outside the rotated footprint"); }
        final int toEdge = switch (site.facing())
        {
            case NORTH -> door.getZ() - plot.minZ();
            case SOUTH -> plot.maxZ() - door.getZ();
            case WEST -> door.getX() - plot.minX();
            case EAST -> plot.maxX() - door.getX();
            default -> throw new IllegalArgumentException("an exterior route must face horizontally");
        };
        final BlockPos apron = door.relative(site.facing(), toEdge + 1);
        final var survey = new Corridor(level, colony, plot, shields);
        final BlockPos first = survey.surface(apron.getX(), apron.getZ());
        if (first == null || !survey.apron(first, site.facing()))
        {
            return blocked(first, "the exterior entrance needs three loaded, claimed and walkable columns clear of protected ground");
        }
        final int offset = first.getY() - doorFeetY;
        if (Math.abs(offset) > 1)
        {
            // This records the first observed obstruction only. It is never a construction bill or permission to reshape it.
            return new Review(List.of(), first, Math.max(0, offset - 1), Math.max(0, -offset - 1),
              "the entrance landing needs a planned grade before it can be reached");
        }
        if (exactJoin(roadJunctions, first)) { return new Review(List.of(first), first, 0, 0, null); }

        final BlockPos next = apron.relative(site.facing());
        final BlockPos start = survey.surface(next.getX(), next.getZ());
        if (start == null || !survey.floor(start.below()) || !survey.step(first.below(), start.below()))
        {
            return blocked(first, "there is no continuous walkable landing outside the blueprint footprint");
        }

        final var candidates = roadJunctions.entrySet().stream().map(entry -> new BlockPos(ChunkPos.getX(entry.getKey()), entry.getValue(),
          ChunkPos.getZ(entry.getKey()))).filter(pos -> direct(start, pos) <= MAX_DISTANCE)
          .sorted(Comparator.comparingInt((BlockPos pos) -> direct(start, pos)).thenComparing(Comparator.naturalOrder()))
          .limit(MAX_JOINS).filter(pos -> pos.equals(survey.surface(pos.getX(), pos.getZ())) && survey.floor(pos.below())).toList();
        if (candidates.isEmpty()) { return blocked(first, "there is no verified loaded road join or Town Hall exterior approach within range"); }
        if (candidates.contains(start)) { return new Review(List.of(first, start), first, 0, 0, null); }

        final Map<Long, Integer> joins = new HashMap<>();
        candidates.forEach(pos -> joins.put(BlockPos.asLong(pos.getX(), 0, pos.getZ()), pos.getY() - 1));
        final var router = new RoadRouter.Survey(SEARCH_BUDGET, survey);
        final List<SiteSelector.Footprint> walls = new ArrayList<>(shields);
        walls.add(plot);
        final BlockPos target = candidates.getFirst();
        final List<int[]> columns = RoadRouter.route(level, colony, start, target, target.getY() - 1, null, -1, walls, joins, null,
          router, SEARCH_BUDGET);
        TickBudget.spend(1 + (SEARCH_BUDGET - router.budgetLeft()) / 16);
        if (columns == null || columns.isEmpty())
        {
            return blocked(first, "no continuous dry approach fits the loaded claims, ground and protected footprints within the route budget");
        }
        final List<BlockPos> route = new ArrayList<>(columns.size() + 1);
        route.add(first);
        for (final int[] column : columns)
        {
            final BlockPos pos = survey.surface(column[0], column[1]);
            if (pos == null) { return blocked(first, "the selected approach includes unreadable ground"); }
            route.add(pos);
        }
        final String problem = verify(survey, route, roadJunctions);
        return problem == null ? new Review(route, first, 0, 0, null) : blocked(first, problem);
    }

    static String hold(final ServerLevel level, final IColony colony, final List<BlockPos> route, final SiteSelector.Footprint plot,
      final List<SiteSelector.Footprint> shields, final Map<Long, Integer> roadJunctions)
    {
        return hold(level, colony, route, plot, shields, roadJunctions, null);
    }

    static String hold(final ServerLevel level, final IColony colony, final List<BlockPos> route, final SiteSelector.Footprint plot,
      final List<SiteSelector.Footprint> shields, final Map<Long, Integer> roadJunctions, final TemporaryFloor temporary)
    {
        if (shields.size() > MAX_SHIELDS) { return "waiting for a bounded protected-area review"; }
        return verify(new Corridor(level, colony, plot, shields, temporary), route, roadJunctions);
    }

    private static String verify(final Corridor survey, final List<BlockPos> route, final Map<Long, Integer> roadJunctions)
    {
        if (route.isEmpty() || route.size() > MAX_ROUTE) { return "the reserved approach has no bounded route"; }
        final BlockPos start = route.getFirst();
        final Direction side = side(survey.plot, start);
        if (side == null || !survey.apron(start, side)) { return "the reserved entrance landing is obstructed"; }
        for (int index = 1; index < route.size(); index++)
        {
            final BlockPos feet = route.get(index);
            if (!survey.floor(feet.below()) || !survey.step(route.get(index - 1).below(), feet.below()))
            {
                return "the reserved approach is obstructed at " + feet.toShortString();
            }
        }
        return exactJoin(roadJunctions, route.getLast()) ? null : "the reserved road join is no longer verified";
    }

    private static boolean exactJoin(final Map<Long, Integer> joins, final BlockPos feet)
    {
        final Integer known = joins.get(ChunkPos.asLong(feet.getX(), feet.getZ()));
        return known != null && known == feet.getY();
    }

    private static int direct(final BlockPos first, final BlockPos second)
    {
        return Math.abs(first.getX() - second.getX()) + Math.abs(first.getZ() - second.getZ());
    }

    private static boolean contains(final SiteSelector.Footprint box, final BlockPos point)
    {
        return box.intersects(point.getX(), point.getZ(), point.getX(), point.getZ());
    }

    private static Direction side(final SiteSelector.Footprint plot, final BlockPos feet)
    {
        for (final Direction outward : Direction.Plane.HORIZONTAL)
        {
            if (!contains(plot, feet) && contains(plot, feet.relative(outward.getOpposite()))) { return outward; }
        }
        return null;
    }

    private static Review blocked(final BlockPos landing, final String reason)
    {
        return new Review(List.of(), landing, 0, 0, reason);
    }

    private static final class Corridor implements RoadRouter.WalkableCorridor
    {
        private final ServerLevel level;
        private final IColony colony;
        private final SiteSelector.Footprint plot;
        private final List<SiteSelector.Footprint> shields;
        private final TemporaryFloor temporary;
        private final Map<Long, BlockPos> surfaces = new HashMap<>();
        private final Map<BlockPos, Boolean> envelope = new HashMap<>();

        private Corridor(final ServerLevel level, final IColony colony, final SiteSelector.Footprint plot, final List<SiteSelector.Footprint> shields)
        {
            this(level, colony, plot, shields, null);
        }

        private Corridor(final ServerLevel level, final IColony colony, final SiteSelector.Footprint plot,
          final List<SiteSelector.Footprint> shields, final TemporaryFloor temporary)
        {
            this.level = level;
            this.colony = colony;
            this.plot = plot;
            this.shields = shields;
            this.temporary = temporary;
        }

        private BlockPos surface(final int x, final int z)
        {
            if (atTemporaryFloor(x, z)) { return temporary.raised() ? temporary.position().above() : temporary.position(); }
            final long key = ChunkPos.asLong(x, z);
            if (!surfaces.containsKey(key))
            {
                final BlockPos probe = new BlockPos(x, level.getSeaLevel(), z);
                surfaces.put(key, DistrictPlanning.claimedAnchor(colony, level, probe)
                  ? new BlockPos(x, VillagePaths.surfaceY(level, x, z) + 1, z) : null);
            }
            return surfaces.get(key);
        }

        private boolean column(final int x, final int z, final int aroundY)
        {
            final BlockPos at = surface(x, z);
            return at != null && Math.abs(at.getY() - aroundY) <= 1 && !contains(plot, at)
              && shields.stream().noneMatch(shield -> contains(shield, at)) && standable(at);
        }

        private boolean atTemporaryFloor(final int x, final int z)
        {
            return temporary != null && temporary.position().getX() == x && temporary.position().getZ() == z;
        }

        private boolean standable(final BlockPos at)
        {
            if (!atTemporaryFloor(at.getX(), at.getZ())) { return HousingCommutes.standable(level, at); }
            final BlockPos pos = temporary.position();
            return DistrictPlanning.claimedAnchor(colony, level, pos) && !level.isOutsideBuildHeight(pos.below())
              && CoordinatedSites.clearableGround(level.getBlockState(pos.below()))
              && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
              && level.getBlockState(pos.below()).getFluidState().isEmpty()
              && level.getBlockEntity(pos.below()) == null
              && HousingCommutes.headroom(level, pos.above())
              && (!temporary.raised() || HousingCommutes.headroom(level, pos.above(2)));
        }

        private boolean apron(final BlockPos feet, final Direction outward)
        {
            if (!feet.equals(surface(feet.getX(), feet.getZ()))) { return false; }
            final Direction shoulder = outward.getClockWise();
            return column(feet.getX(), feet.getZ(), feet.getY())
              && column(feet.getX() + shoulder.getStepX(), feet.getZ() + shoulder.getStepZ(), feet.getY())
              && column(feet.getX() - shoulder.getStepX(), feet.getZ() - shoulder.getStepZ(), feet.getY());
        }

        @Override
        public boolean floor(final BlockPos floor)
        {
            final BlockPos feet = floor.above();
            return envelope.computeIfAbsent(feet, at -> {
                if (!at.equals(surface(at.getX(), at.getZ()))) { return false; }
                for (int dx = -1; dx <= 1; dx++)
                {
                    for (int dz = -1; dz <= 1; dz++)
                    {
                        if (!column(at.getX() + dx, at.getZ() + dz, at.getY())) { return false; }
                    }
                }
                return true;
            });
        }

        @Override
        public boolean step(final BlockPos previousFloor, final BlockPos nextFloor)
        {
            if (direct(previousFloor, nextFloor) != 1 || !stepClear(previousFloor.above(), nextFloor.above())) { return false; }
            final int shoulderX = nextFloor.getZ() - previousFloor.getZ();
            final int shoulderZ = previousFloor.getX() - nextFloor.getX();
            return stepClear(surface(previousFloor.getX() + shoulderX, previousFloor.getZ() + shoulderZ),
                surface(nextFloor.getX() + shoulderX, nextFloor.getZ() + shoulderZ))
              && stepClear(surface(previousFloor.getX() - shoulderX, previousFloor.getZ() - shoulderZ),
                surface(nextFloor.getX() - shoulderX, nextFloor.getZ() - shoulderZ));
        }

        private boolean stepClear(final BlockPos previousFeet, final BlockPos nextFeet)
        {
            if (previousFeet == null || nextFeet == null || Math.abs(previousFeet.getY() - nextFeet.getY()) > 1) { return false; }
            if (previousFeet.getY() == nextFeet.getY()) { return true; }
            final BlockPos lower = (previousFeet.getY() < nextFeet.getY() ? previousFeet : nextFeet).above(2);
            if (level.isOutsideBuildHeight(lower) || !level.isLoaded(lower)) { return false; }
            final var space = level.getBlockState(lower);
            return space.getFluidState().isEmpty() && space.getCollisionShape(level, lower).isEmpty();
        }
    }
}
