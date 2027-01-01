// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.util.constant.TagConstants;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Joint admission of a native blueprint, its ground preparation and a real loaded approach. */
final class CoordinatedSites
{
    static final int REJECTED = Integer.MAX_VALUE;
    private static final int MAX_REVIEWS = 24;
    private static final int MAX_VOXELS = 32768;
    private static final int ROAD_SCAN_RADIUS = 20;
    private static final TagKey<Block> PATHS = TagKey.create(Registries.BLOCK, TagConstants.PATHING_BLOCKS);
    private static final Map<IColony, String> LAST = new WeakHashMap<>();

    private record Ground(int cut, int fill, String reason) {}
    private record Target(Map<Long, Integer> positions, boolean road) {}
    private record CrossingChoice(PublicWorks.Crossing crossing, int score) {}

    private CoordinatedSites() {}

    static boolean enabled(final IColony colony) { return AutopilotConfig.get(colony, AutopilotConfig.COORDINATED_SITES); }

    static final class Search
    {
        private final IColony colony;
        private final ServerLevel level;
        private final Map<Direction, SiteSelector.Placement> options;
        private final Map<Direction, RotationMirror> rotations;
        private final Map<Direction, SiteSelector.Footprint> future;
        private final Blueprint blueprint;
        private final ResourceLocation hut;
        private final String pack;
        private final int lift;
        private final int doorOffset;
        private final List<SiteSelector.Footprint> shields;
        private final List<SiteSelector.Footprint> routeShields;
        private final BlockPos apron;
        private final Map<BlockPos, Target> targets = new HashMap<>();
        private final Map<SiteSelector.Result, SpatialCommitments.Plan> ready = new HashMap<>();
        private CrossingChoice crossingChoice;
        private int reviews;
        private String reason = "no loaded native plot passed the joint site checks";

        Search(final IColony colony, final ServerLevel level, final Map<Direction, SiteSelector.Placement> options,
          final Map<Direction, RotationMirror> rotations, final Map<Direction, SiteSelector.Footprint> future, final Blueprint blueprint,
          final ResourceLocation hut, final String pack, final int lift, final BlueprintGround.Front front,
          final Collection<SiteSelector.Footprint> reserved, final BlockPos apron)
        {
            this.colony = colony;
            this.level = level;
            this.options = options;
            this.rotations = rotations;
            this.future = future;
            this.blueprint = blueprint;
            this.hut = hut;
            this.pack = pack;
            this.lift = lift;
            this.doorOffset = front == null ? 0 : lift + front.doorOffset().getY();
            this.apron = apron;
            shields = new ArrayList<>(reserved);
            shields.addAll(ProtectedZones.footprintsFor(colony));
            shields.addAll(SiteSelector.occupiedGround(colony));
            shields.addAll(UpgradeFootprints.existing(colony));
            shields.addAll(operatingAreas(colony, level));
            routeShields = new ArrayList<>(shields);
            routeShields.removeAll(protectedCorridors(colony, null));
            routeShields.addAll(ProtectedZones.footprintsFor(colony));
            shields.addAll(DashboardSiteSettings.pinnedRoadFootprints(colony));
        }

        int score(final SiteSelector.Result candidate)
        {
            final var previous = ready.get(candidate);
            if (previous != null) { return cost(previous, colony); }
            if (reviews++ >= MAX_REVIEWS || !TickBudget.optional()) { return REJECTED; }
            final var placement = options.get(candidate.facing());
            final var plot = footprint(candidate, placement);
            final var envelope = envelope(candidate, plot, future.get(candidate.facing()));
            final BlockPos actual = candidate.anchor().above(lift);
            if (!UpgradeFootprints.insideClaim(level, colony, actual, envelope) || overlaps(shields, envelope))
            {
                reason = "the blueprint or future footprint intersects protected or unavailable ground";
                return REJECTED;
            }
            blueprint.setRotationMirror(rotations.get(candidate.facing()), level);
            final var ground = ground(level, colony, candidate, actual, plot, blueprint);
            if (ground.reason() != null)
            {
                reason = ground.reason();
                return REJECTED;
            }
            final BlockPos landing = landing(candidate, placement, plot, candidate.anchor().getY() + doorOffset);
            final var destination = targets.computeIfAbsent(landing, ignored -> connections(level, colony, landing, apron));
            final var route = SpatialApproach.review(level, colony, candidate, placement, plot, routeShields,
              destination.positions(), landing.getY());
            final List<BlockPos> path;
            final BlockPos bridge;
            if (route.reason() != null || route.route().isEmpty() || route.cut() != 0 || route.fill() != 0)
            {
                reason = route.reason() == null ? "safe access would need separate paid road or terrain work" : route.reason();
                if (!destination.road() || !TickBudget.optional()) { return REJECTED; }
                final var crossing = PublicWorks.coordinatedCrossing(colony, level, landing, candidate.facing(), destination.positions(), routeShields);
                if (crossing == null) { return REJECTED; }
                if (!crossing.complete())
                {
                    final int estimate = 5 * ground.cut() + 6 * ground.fill() + crossing.cost()
                      + HousingCommutes.estimate(colony.getCenter(), actual) / 2;
                    if (crossingChoice == null || estimate < crossingChoice.score()) { crossingChoice = new CrossingChoice(crossing, estimate); }
                    return REJECTED;
                }
                path = crossing.route();
                bridge = crossing.anchor();
            }
            else
            {
                path = route.route();
                bridge = null;
            }
            final var plan = new SpatialCommitments.Plan(actual, hut, pack, plot, envelope, path, destination.road(), ground.cut(), ground.fill(), bridge);
            if (!SpatialCommitments.valid(plan) || !SpatialCommitments.get(level).hasRoom(colony.getID(), actual))
            {
                reason = "the coordinated site or access reservation exceeds its supported bounds";
                return REJECTED;
            }
            ready.put(candidate, plan);
            return cost(plan, colony);
        }

        SpatialCommitments.Plan plan(final SiteSelector.Result candidate) { return ready.get(candidate); }

        String reason() { return reason; }

        String preparingAccess(final PublicWorks works)
        {
            return crossingChoice == null || works == null ? reason : works.requestCoordinatedCrossing(colony, level, crossingChoice.crossing());
        }
    }

    static String workHold(final IColony colony, final IBuilding hut)
    {
        if (!enabled(colony) || !(colony.getWorld() instanceof ServerLevel level)) { return null; }
        final var plan = SpatialCommitments.plan(colony, hut.getID());
        return plan == null ? null : planHold(colony, hut, level, plan);
    }

    static String planHold(final IColony colony, final IBuilding hut, final ServerLevel level, final SpatialCommitments.Plan plan)
    {
        return planHold(colony, hut, level, plan, TemporaryScaffolding.floorFor(colony, level, plan));
    }

    static String planHold(final IColony colony, final IBuilding hut, final ServerLevel level, final SpatialCommitments.Plan plan,
      final SpatialApproach.TemporaryFloor temporary)
    {
        if (!plan.hut().equals(ColonyPlanning.id(hut.getBuildingType().getBuildingBlock())) || !plan.pack().equals(hut.getStructurePack()))
        {
            return "coordinated site identity changed";
        }
        final BlockPos join = plan.join();
        if (!level.isLoaded(join) || !HousingCommutes.standable(level, join) || plan.road() && !hasRoadNeighbor(level, colony, join))
        {
            return "coordinated access join is unavailable";
        }
        if (!plan.road() && !join.equals(townHallApron(colony, level))) { return "coordinated Town Hall approach is unavailable"; }
        final var shields = workShields(colony, level, hut);
        if (plan.bridge() != null)
        {
            if (plan.route().stream().anyMatch(pos -> shields.stream().anyMatch(zone -> zone.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()))))
            {
                return "the reserved crossing enters protected or occupied ground";
            }
            return PublicWorks.holdCoordinatedCrossing(colony, level, plan.bridge(), plan.route());
        }
        return SpatialApproach.hold(level, colony, plan.route(), plan.plot(), shields, Map.of(column(join), join.getY()), temporary);
    }

    static List<SiteSelector.Footprint> workShields(final IColony colony, final ServerLevel level, final IBuilding hut)
    {
        final var shields = new ArrayList<>(ProtectedZones.footprintsFor(colony));
        shields.addAll(operatingAreas(colony, level));
        for (final var building : colony.getServerBuildingManager().getBuildings().values())
        {
            if (building != hut) { shields.add(SiteSelector.boxOf(building)); }
        }
        for (final var extension : colony.getServerBuildingManager().getBuildingExtensions(ext -> true))
        {
            shields.add(SiteSelector.extensionFootprint(extension));
        }
        return shields;
    }

    static SpatialCommitments.Plan replacement(final IColony colony, final ServerLevel level, final IBuilding hut,
      final SpatialCommitments.Plan previous, final SiteSelector.Footprint nextPlot, final Blueprint rotated)
    {
        final var front = BlueprintGround.front(rotated, BlueprintGround.placementOffset(rotated));
        if (front == null) { return null; }
        final BlockPos at = hut.getID();
        final var offset = rotated.getPrimaryBlockOffset();
        final var corner = at.subtract(offset);
        if (!nextPlot.equals(new SiteSelector.Footprint(corner.getX(), corner.getZ(),
          corner.getX() + rotated.getSizeX() - 1, corner.getZ() + rotated.getSizeZ() - 1))) { return null; }
        final var door = front.doorOffset();
        final var placement = new SiteSelector.Placement(rotated.getSizeX(), rotated.getSizeZ(), offset.getX(), offset.getZ(),
          door.getX(), door.getZ());
        final var candidate = new SiteSelector.Result(at, front.side());
        final var apron = landing(candidate, placement, nextPlot, at.getY() + door.getY());
        final var targets = connections(level, colony, apron, townHallApron(colony, level));
        final var shields = workShields(colony, level, hut);
        shields.add(SiteSelector.boxOf(hut));
        final var route = SpatialApproach.review(level, colony, candidate, placement, nextPlot, shields, targets.positions(), apron.getY());
        final var old = previous.envelope();
        final var envelope = new SiteSelector.Footprint(Math.min(old.minX(), nextPlot.minX()), Math.min(old.minZ(), nextPlot.minZ()),
          Math.max(old.maxX(), nextPlot.maxX()), Math.max(old.maxZ(), nextPlot.maxZ()));
        if (route.ready())
        {
            return new SpatialCommitments.Plan(at, previous.hut(), previous.pack(), nextPlot, envelope,
              route.route(), targets.road(), previous.cut(), previous.fill(), null);
        }
        final var crossing = targets.road() ? PublicWorks.coordinatedCrossing(colony, level, apron, front.side(), targets.positions(), shields) : null;
        return crossing == null || !crossing.complete() ? null : new SpatialCommitments.Plan(at, previous.hut(), previous.pack(), nextPlot,
          envelope, crossing.route(), true, previous.cut(), previous.fill(), crossing.anchor());
    }

    static String extensionHold(final ServerLevel level, final SpatialCommitments.Plan original, final SiteSelector.Footprint proposed)
    {
        for (final BlockPos feet : original.route())
        {
            final int x = feet.getX(), z = feet.getZ();
            if (!proposed.intersects(x, z, x, z)) { continue; }
            if (!level.isLoaded(feet)) { return "waiting for the old approach to load before reviewing the extension"; }
            for (int dy = -1; dy <= 1; dy++)
            {
                final BlockPos pos = feet.above(dy);
                final var state = level.getBlockState(pos);
                if (!state.isAir() && !clearableGround(state))
                {
                    return "the extension would cover an existing road or nonnatural block at " + pos.toShortString();
                }
            }
        }
        return null;
    }

    static boolean clearableGround(final BlockState state)
    {
        return !state.hasBlockEntity() && state.getFluidState().isEmpty() && !road(state)
          && (natural(state) || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS));
    }

    static List<SiteSelector.Footprint> protectedCorridors(final IColony colony, final BlockPos excluded)
    {
        final var saved = enabled(colony) && colony.getWorld() instanceof ServerLevel level ? SpatialCommitments.find(level) : null;
        if (saved == null) { return List.of(); }
        final List<SiteSelector.Footprint> corridors = new ArrayList<>();
        for (final var plan : saved.protections(colony))
        {
            if (plan.site().equals(excluded)) { continue; }
            addCorridors(corridors, plan.route());
        }
        return corridors;
    }

    static List<SiteSelector.Footprint> ownCorridors(final IColony colony, final BlockPos site)
    {
        final var plan = enabled(colony) ? SpatialCommitments.plan(colony, site) : null;
        if (plan == null) { return List.of(); }
        final var corridors = new ArrayList<SiteSelector.Footprint>();
        addCorridors(corridors, plan.route());
        return corridors;
    }

    private static void addCorridors(final List<SiteSelector.Footprint> corridors, final List<BlockPos> route)
    {
        int at = 0;
        while (at < route.size())
        {
            final var first = route.get(at);
            int end = at;
            if (at + 1 < route.size())
            {
                final var next = route.get(at + 1);
                final int dx = next.getX() - first.getX(), dz = next.getZ() - first.getZ();
                end++;
                while (end + 1 < route.size() && route.get(end + 1).getX() - route.get(end).getX() == dx
                      && route.get(end + 1).getZ() - route.get(end).getZ() == dz) { end++; }
            }
            final var last = route.get(end);
            corridors.add(new SiteSelector.Footprint(Math.min(first.getX(), last.getX()) - 1, Math.min(first.getZ(), last.getZ()) - 1,
              Math.max(first.getX(), last.getX()) + 1, Math.max(first.getZ(), last.getZ()) + 1));
            at = end + 1;
        }
    }

    static List<SiteSelector.Footprint> operatingAreas(final IColony colony, final ServerLevel level)
    {
        return operatingAreas(colony, level, Integer.MAX_VALUE);
    }

    static List<SiteSelector.Footprint> operatingAreas(final IColony colony, final ServerLevel level, final int limit)
    {
        final List<SiteSelector.Footprint> areas = new ArrayList<>();
        for (final var hut : colony.getServerBuildingManager().getBuildings().values())
        {
            if (areas.size() >= limit) { break; }
            if (!level.isLoaded(hut.getID()) || hut.getBuildingLevel() == 0) { continue; }
            if (hut instanceof BuildingLumberjack forester && forester.shouldRestrict() && forester.getStartRestriction() != null
                  && forester.getEndRestriction() != null)
            {
                final var from = forester.getStartRestriction();
                final var to = forester.getEndRestriction();
                areas.add(new SiteSelector.Footprint(Math.min(from.getX(), to.getX()), Math.min(from.getZ(), to.getZ()),
                  Math.max(from.getX(), to.getX()), Math.max(from.getZ(), to.getZ())));
            }
            if (hut instanceof BuildingMiner mine && mine.getLadderLocation() != null)
            {
                final var shaft = mine.getLadderLocation();
                areas.add(new SiteSelector.Footprint(shaft.getX() - 2, shaft.getZ() - 2, shaft.getX() + 2, shaft.getZ() + 2));
            }
        }
        return areas;
    }

    static void report(final IColony colony, final String line) { LAST.put(colony, line); }

    static List<String> status(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)) { return List.of(); }
        if (!enabled(colony)) { return TemporaryScaffolding.status(colony, level); }
        final List<String> result = new ArrayList<>();
        final var saved = SpatialCommitments.find(level);
        final var plans = saved == null ? List.<SpatialCommitments.Plan>of() : saved.plans(colony.getID());
        result.add("Coordinated sites · " + plans.size() + " reserved approaches");
        result.addAll(TemporaryScaffolding.status(colony, level));
        if (LAST.containsKey(colony)) { result.add(LAST.get(colony)); }
        for (final var plan : plans.stream().limit(3).toList())
        {
            final var hut = colony.getServerBuildingManager().getBuilding(plan.site());
            final var alternate = saved.activeUpgrade(colony, plan.site());
            final var current = alternate == null ? plan : alternate.plan();
            final String hold = hut == null ? "native site unavailable" : planHold(colony, hut, level, current);
            result.add(plan.hut().getPath() + " at " + plan.site().toShortString() + " · " + current.route().size() + " access steps"
              + (alternate == null ? "" : " · alternate for native upgrade #" + alternate.order())
              + " · projected cut " + current.cut() + ", foundation fill " + current.fill() + (hold == null ? "" : " · " + hold));
        }
        return List.copyOf(result);
    }

    private static Ground ground(final ServerLevel level, final IColony colony, final SiteSelector.Result site, final BlockPos actual,
      final SiteSelector.Footprint plot, final Blueprint design)
    {
        final int floor = site.anchor().getY() - 1;
        final int blueprintBottom = actual.getY() - design.getPrimaryBlockOffset().getY();
        final int top = blueprintBottom + design.getSizeY() - 1;
        final int volume = design.getSizeX() * design.getSizeY() * design.getSizeZ();
        if (volume > MAX_VOXELS || floor - blueprintBottom > 8 || level.isOutsideBuildHeight(top))
        {
            return new Ground(0, 0, "blueprint ground profile exceeds the coordinated review bounds");
        }
        TickBudget.spend(1 + volume / 64);
        final boolean preserve = "preserve".equals(AutopilotConfig.get(colony, AutopilotConfig.COORDINATED_TERRAIN));
        final int maxCut = preserve ? 0 : AutopilotConfig.get(colony, AutopilotConfig.COORDINATED_SITE_CUT);
        final int maxFill = preserve ? 0 : AutopilotConfig.get(colony, AutopilotConfig.COORDINATED_SITE_FILL);
        int cut = 0;
        int fill = 0;
        final var pos = new BlockPos.MutableBlockPos();
        for (int x = plot.minX(); x <= plot.maxX(); x++)
        {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++)
            {
                final int surface = SiteSelector.groundHeight(level, x, z) - 1;
                if (Math.abs(surface - floor) > 3)
                {
                    return new Ground(cut, fill, "terrain differs by more than three blocks within the native plot");
                }
                final var support = level.getBlockState(pos.set(x, Math.min(surface, floor), z));
                if (!natural(support) || !support.isFaceSturdy(level, pos, Direction.UP)
                      || !level.getBlockState(pos.set(x, Math.min(surface, floor) - 1, z)).isFaceSturdy(level, pos, Direction.UP))
                {
                    return new Ground(cut, fill, "the plot has an existing road, unsafe support or uncertain ground");
                }
                for (int y = Math.min(blueprintBottom, floor); y <= Math.max(surface, top); y++)
                {
                    pos.set(x, y, z);
                    final var existing = level.getBlockState(pos);
                    if (existing.hasBlockEntity() || road(existing) || !existing.getFluidState().isEmpty()
                          || !existing.isAir() && !natural(existing) && !existing.is(Blocks.SHORT_GRASS) && !existing.is(Blocks.TALL_GRASS))
                    {
                        return new Ground(cut, fill, "native plot contains an existing structure, road, tree or fluid");
                    }
                    final int layer = y - blueprintBottom;
                    if (layer < 0 || layer >= design.getSizeY()) { continue; }
                    final var authored = design.getBlockState(new BlockPos(x - plot.minX(), layer, z - plot.minZ()));
                    if (authored == null || authored.is(com.ldtteam.structurize.blocks.ModBlocks.blockSubstitution.get())
                          || authored.is(com.ldtteam.structurize.blocks.ModBlocks.blockFluidSubstitution.get())) { continue; }
                    if (y > floor && y <= surface && natural(existing) && existing.getBlock() != authored.getBlock()) { cut++; }
                    if (y <= floor && y > surface && (authored.is(com.ldtteam.structurize.blocks.ModBlocks.blockSolidSubstitution.get())
                          || authored.isFaceSturdy(level, pos, Direction.UP))) { fill++; }
                    if (cut > maxCut || fill > maxFill)
                    {
                        return new Ground(cut, fill, "projected native excavation or foundation fill exceeds the configured site budget");
                    }
                }
            }
        }
        return new Ground(cut, fill, null);
    }

    static boolean natural(final BlockState state)
    {
        return state.is(BlockTags.DIRT) && !state.is(Blocks.FARMLAND) && !state.is(Blocks.DIRT_PATH)
          || state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(Blocks.SAND) || state.is(Blocks.RED_SAND) || state.is(Blocks.GRAVEL);
    }

    private static boolean road(final BlockState state) { return state.is(Blocks.DIRT_PATH) || state.is(PATHS); }

    static BlockPos landing(final SiteSelector.Result site, final SiteSelector.Placement placement, final SiteSelector.Footprint plot, final int feetY)
    {
        final int x = site.anchor().getX() + placement.doorX();
        final int z = site.anchor().getZ() + placement.doorZ();
        return switch (site.facing())
        {
            case NORTH -> new BlockPos(x, feetY, plot.minZ() - 1);
            case SOUTH -> new BlockPos(x, feetY, plot.maxZ() + 1);
            case WEST -> new BlockPos(plot.minX() - 1, feetY, z);
            default -> new BlockPos(plot.maxX() + 1, feetY, z);
        };
    }

    static BlockPos townHallApron(final IColony colony, final ServerLevel level)
    {
        final var hall = colony.getServerBuildingManager().getTownHall();
        if (hall == null || hall.getBuildingLevel() < 1 || !level.isLoaded(hall.getID())) { return null; }
        final var grounds = ColonyGrounds.get(level);
        final var front = grounds.front(colony.getID(), hall.getID(), Direction.NORTH);
        final var box = SiteSelector.boxOf(hall);
        if (box.maxX() - box.minX() > 50 || box.maxZ() - box.minZ() > 50) { return null; }
        final var entry = GrowthDirector.builtEntrance(level, hall.getCorners(),
          hall.getID().getY() - grounds.anchorOffset(colony.getID(), hall.getID(), 1), front);
        if (entry == null) { return null; }
        final var gate = landing(new SiteSelector.Result(entry.door(), entry.side()), new SiteSelector.Placement(0, 0, 0, 0, 0, 0), box,
          entry.door().getY());
        final var one = naturalFeet(level, gate.getX(), gate.getZ());
        final var outer = gate.relative(entry.side());
        final var two = naturalFeet(level, outer.getX(), outer.getZ());
        return one != null && two != null && Math.abs(one.getY() - entry.door().getY()) <= 1 && Math.abs(one.getY() - two.getY()) <= 1
          && HousingCommutes.standable(level, one) && HousingCommutes.standable(level, two) && DistrictPlanning.claimedAnchor(colony, level, two)
          ? two : null;
    }

    private static Target connections(final ServerLevel level, final IColony colony, final BlockPos from, final BlockPos apron)
    {
        final Map<Long, Integer> known = new HashMap<>();
        for (final var route : ColonyGrounds.get(level).roadCells(colony.getID(), 32, 768))
        {
            route.forEach(floor -> addRoad(level, colony, known, floor));
        }
        final var works = PublicWorksSites.find(level);
        int scannedWorks = 0;
        if (works != null)
        {
            for (final BlockPos anchor : works.anchors(colony.getID(), 32))
            {
                if (scannedWorks == 4 || !TickBudget.optional()) { break; }
                final var project = works.get(colony.getID(), anchor);
                if (project == null || project.original() == null) { continue; }
                final var design = project.upgrade() == null ? project.original() : project.upgrade();
                final var start = design.start();
                final var end = design.end();
                if (start.distSqr(from) > 80L * 80L || Math.abs(start.getX() - end.getX()) > 24 || Math.abs(start.getZ() - end.getZ()) > 24) { continue; }
                scanRoads(level, colony, known, start.getX(), start.getZ(), end.getX(), end.getZ());
                scannedWorks++;
            }
        }
        scanRoads(level, colony, known, from.getX() - ROAD_SCAN_RADIUS, from.getZ() - ROAD_SCAN_RADIUS,
          from.getX() + ROAD_SCAN_RADIUS, from.getZ() + ROAD_SCAN_RADIUS);
        if (!known.isEmpty())
        {
            final Map<Long, Integer> nearby = new HashMap<>();
            known.entrySet().stream().filter(entry -> hasRoadNeighbor(known, entry)).sorted(Comparator.<Map.Entry<Long, Integer>>comparingLong(entry -> {
                final long x = entry.getKey().intValue() - (long) from.getX();
                final long z = (int) (entry.getKey() >>> 32) - (long) from.getZ();
                return x * x + z * z;
            }).thenComparingLong(Map.Entry::getKey)).limit(512).forEach(entry -> nearby.put(entry.getKey(), entry.getValue()));
            if (!nearby.isEmpty()) { return new Target(Map.copyOf(nearby), true); }
        }
        return apron == null ? new Target(Map.of(), false) : new Target(Map.of(column(apron), apron.getY()), false);
    }

    private static void scanRoads(final ServerLevel level, final IColony colony, final Map<Long, Integer> roads,
      final int minX, final int minZ, final int maxX, final int maxZ)
    {
        TickBudget.spend(1 + (maxX - minX + 1) * (maxZ - minZ + 1) / 32);
        for (int x = minX; x <= maxX; x++)
        {
            for (int z = minZ; z <= maxZ; z++)
            {
                final var at = naturalFeet(level, x, z);
                if (at != null) { addRoad(level, colony, roads, at.below()); }
            }
        }
    }

    private static void addRoad(final ServerLevel level, final IColony colony, final Map<Long, Integer> roads, final BlockPos floor)
    {
        if (usableRoad(level, colony, floor.above())) { roads.put(column(floor), floor.getY() + 1); }
    }

    private static boolean hasRoadNeighbor(final Map<Long, Integer> roads, final Map.Entry<Long, Integer> entry)
    {
        final int x = entry.getKey().intValue(), z = (int) (entry.getKey() >>> 32);
        for (final Direction direction : Direction.Plane.HORIZONTAL)
        {
            final Integer neighborY = roads.get(ChunkPos.asLong(x + direction.getStepX(), z + direction.getStepZ()));
            if (neighborY != null && Math.abs(neighborY - entry.getValue()) <= 1) { return true; }
        }
        return false;
    }

    private static boolean hasRoadNeighbor(final ServerLevel level, final IColony colony, final BlockPos join)
    {
        if (!usableRoad(level, colony, join)) { return false; }
        for (final Direction direction : Direction.Plane.HORIZONTAL)
        {
            final BlockPos neighbor = join.relative(direction);
            for (int dy = -1; dy <= 1; dy++)
            {
                if (usableRoad(level, colony, neighbor.offset(0, dy, 0))) { return true; }
            }
        }
        return false;
    }

    static boolean usableRoad(final ServerLevel level, final IColony colony, final BlockPos feet)
    {
        return level.isLoaded(feet) && road(level.getBlockState(feet.below())) && HousingCommutes.standable(level, feet)
          && DistrictPlanning.claimedAnchor(colony, level, feet.below());
    }

    private static BlockPos naturalFeet(final ServerLevel level, final int x, final int z)
    {
        return !level.isLoaded(new BlockPos(x, level.getMinBuildHeight(), z)) ? null
          : new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    private static long column(final BlockPos pos) { return ChunkPos.asLong(pos.getX(), pos.getZ()); }

    private static int cost(final SpatialCommitments.Plan plan, final IColony colony)
    {
        final boolean flatter = "flatter".equals(AutopilotConfig.get(colony, AutopilotConfig.COORDINATED_TERRAIN));
        int slope = 0;
        for (int step = 1; step < plan.route().size(); step++)
        {
            slope += Math.abs(plan.route().get(step).getY() - plan.route().get(step - 1).getY());
        }
        return 5 * plan.cut() + 6 * plan.fill() + plan.route().size() * 2 + slope * (flatter ? 6 : 2)
          + (plan.road() ? 0 : 12) + (plan.bridge() == null ? 0 : 32)
          + Math.min(200, HousingCommutes.estimate(colony.getCenter(), plan.site())) / 2
          + TrafficFeedback.approachPenalty(colony, plan.route());
    }

    private static SiteSelector.Footprint footprint(final SiteSelector.Result site, final SiteSelector.Placement placement)
    {
        final int x = site.anchor().getX() - placement.offsetX(), z = site.anchor().getZ() - placement.offsetZ();
        return new SiteSelector.Footprint(x, z, x + placement.sizeX() - 1, z + placement.sizeZ() - 1);
    }

    private static SiteSelector.Footprint envelope(final SiteSelector.Result site, final SiteSelector.Footprint plot, final SiteSelector.Footprint future)
    {
        if (future == null) { return plot; }
        final int x = site.anchor().getX(), z = site.anchor().getZ();
        return new SiteSelector.Footprint(Math.min(plot.minX(), x + future.minX()), Math.min(plot.minZ(), z + future.minZ()),
          Math.max(plot.maxX(), x + future.maxX()), Math.max(plot.maxZ(), z + future.maxZ()));
    }

    private static boolean overlaps(final List<SiteSelector.Footprint> shields, final SiteSelector.Footprint box)
    {
        return shields.stream().anyMatch(zone -> box.intersects(zone.minX(), zone.minZ(), zone.maxX(), zone.maxZ()));
    }
}
