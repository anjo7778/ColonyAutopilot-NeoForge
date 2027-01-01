// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.entity.pathfinding.IMinecoloniesNavigator;
import com.minecolonies.core.colony.workorders.WorkOrderDecoration;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Bounded observations from native navigation and short-lived passage reservations. Server thread only. */
public final class TrafficFeedback
{
    static final int MAX_SITES = 48;
    static final int HISTORY_TICKS = 6_000;
    static final int OBSERVATION_INTERVAL = 80;
    static final int YIELD_TICKS = 12;
    private static final int YIELD_RETRY = 120;
    private static final int MAX_CITIZENS = 8;
    private static final int HOT_AFTER = 3;
    private static final int REVIEWS_PER_TICK = 16;
    private static final Map<IColony, History> HISTORIES = new WeakHashMap<>();
    private static long reviewTick;
    private static int reviews;

    enum Kind
    {
        DOORWAY("Doorway", "check the door swing, landing and alternate entry"),
        BRIDGE("Bridge", "check the deck, both banks and alternate crossing"),
        WAREHOUSE("Warehouse approach", "check rack access and the Courier entrance");

        final String label;
        final String check;

        Kind(final String label, final String check)
        {
            this.label = label;
            this.check = check;
        }
    }

    record Site(Kind kind, BlockPos passage, BlockPos structure) {}

    record Passage(UUID owner, BlockPos destination, long start)
    {
        boolean live(final long now) { return now >= start && now - start < YIELD_TICKS; }
    }

    static final class Bottleneck
    {
        final Site site;
        final Map<UUID, Long> lastByCitizen = new LinkedHashMap<>();
        long first;
        int stalls;
        Passage passage;
        long tried = -YIELD_RETRY;
        int yields;

        Bottleneck(final Site site, final long now)
        {
            this.site = site;
            first = now;
        }

        void record(final UUID citizen, final long now)
        {
            if (expired(now))
            {
                lastByCitizen.clear();
                first = now;
                stalls = 0;
                passage = null;
                tried = now - YIELD_RETRY;
                yields = 0;
            }
            final Long previous = lastByCitizen.get(citizen);
            if (previous != null && now - previous < OBSERVATION_INTERVAL) { return; }
            if (previous == null && lastByCitizen.size() == MAX_CITIZENS)
            {
                lastByCitizen.remove(lastByCitizen.keySet().iterator().next());
            }
            lastByCitizen.put(citizen, now);
            stalls = Math.min(255, stalls + 1);
        }

        boolean expired(final long now) { return now < first || now - first >= HISTORY_TICKS; }

        boolean hot(final long now) { return !expired(now) && stalls >= HOT_AFTER; }

        boolean reserve(final UUID owner, final BlockPos destination, final long now)
        {
            if (!hot(now) || now - tried < YIELD_RETRY) { return false; }
            passage = new Passage(owner, destination.immutable(), now);
            tried = now;
            return true;
        }
    }

    static final class History
    {
        final Map<BlockPos, Bottleneck> sites = new LinkedHashMap<>();
        final Map<UUID, Long> checks = new LinkedHashMap<>();

        boolean check(final UUID citizen, final long now)
        {
            final Long previous = checks.get(citizen);
            if (previous != null && now >= previous && now - previous < OBSERVATION_INTERVAL) { return false; }
            if (previous == null && checks.size() == MAX_SITES * 2)
            {
                checks.remove(checks.keySet().iterator().next());
            }
            checks.put(citizen, now);
            return true;
        }

        void record(final Site site, final UUID citizen, final long now)
        {
            final var previous = sites.get(site.passage());
            if (previous == null || !previous.site.equals(site))
            {
                if (previous == null && sites.size() == MAX_SITES) { sites.remove(sites.keySet().iterator().next()); }
                sites.put(site.passage(), new Bottleneck(site, now));
            }
            sites.get(site.passage()).record(citizen, now);
        }
    }

    private TrafficFeedback() {}

    static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.SPEC.isLoaded() && AutopilotConfig.masterOn() && CoordinatedSites.enabled(colony)
          && AutopilotConfig.get(colony, AutopilotConfig.TRAFFIC_FEEDBACK);
    }

    public static void nativeStall(final AbstractEntityCitizen citizen, final PathNavigation navigation, final BlockPos destination)
    {
        if (!(citizen.level() instanceof ServerLevel level) || citizen.getCitizenData() == null || !citizen.isAlive()
              || citizen.getCitizenData().isAsleep() || citizen.getCitizenData().isPaused() || !validDestination(citizen, destination)) { return; }
        final IColony colony = citizen.getCitizenData().getColony();
        if (colony == null || !enabled(colony) || military(citizen) || citizen.getTarget() != null || !TickBudget.optional()) { return; }
        final long now = level.getGameTime();
        final var observations = HISTORIES.computeIfAbsent(colony, ignored -> new History());
        if (!observations.check(citizen.getUUID(), now)) { return; }
        final long serverTick = level.getServer().getTickCount();
        if (serverTick != reviewTick)
        {
            reviewTick = serverTick;
            reviews = 0;
        }
        if (reviews++ >= REVIEWS_PER_TICK) { return; }
        final BlockPos current = citizen.blockPosition();
        final BlockPos next = next(navigation);
        final BlockPos near = next != null && next.distSqr(current) <= 9 ? next : current;
        if (!DistrictPlanning.claimedAnchor(colony, level, current) || !DistrictPlanning.claimedAnchor(colony, level, near)) { return; }
        final Site site = identify(colony, level, current, near, destination);
        TickBudget.spend(8);
        if (site != null) { observations.record(site, citizen.getUUID(), now); }
    }

    static Site identify(final IColony colony, final ServerLevel level, final BlockPos current, final BlockPos near, final BlockPos destination)
    {
        final BlockPos door = door(level, near);
        if (door != null && DistrictPlanning.claimedAnchor(colony, level, door)) { return new Site(Kind.DOORWAY, door, door); }
        final BlockPos presentDoor = door(level, current);
        if (presentDoor != null && DistrictPlanning.claimedAnchor(colony, level, presentDoor))
        {
            return new Site(Kind.DOORWAY, presentDoor, presentDoor);
        }

        final PublicWorksSites books = PublicWorksSites.find(level);
        if (books != null && HousingCommutes.standable(level, near))
        {
            for (final BlockPos anchor : books.anchors(colony.getID(), 64))
            {
                if (anchor.distSqr(near) > 20 * 20) { continue; }
                final var design = PublicWorks.installedSite(colony, level, anchor);
                if (bridge(design, near) && !inProgress(colony, anchor)) { return new Site(Kind.BRIDGE, near, anchor); }
            }
        }

        if (destination != null)
        {
            final IBuilding hut = colony.getServerBuildingManager().getBuilding(destination);
            if (warehouse(level, hut, near)) { return new Site(Kind.WAREHOUSE, near, hut.getID()); }
        }
        int inspected = 0;
        for (final var hut : colony.getServerBuildingManager().getBuildings().values())
        {
            if (inspected++ == 96) { break; }
            if (warehouse(level, hut, near)) { return new Site(Kind.WAREHOUSE, near, hut.getID()); }
        }
        return null;
    }

    private static boolean inProgress(final IColony colony, final BlockPos anchor)
    {
        return colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class)
          .stream().anyMatch(order -> order.getLocation().equals(anchor));
    }

    private static boolean bridge(final PublicWorksSites.Design design, final BlockPos at)
    {
        return design != null && "bridge".equals(PublicWorks.dashboardKind(design.path()))
          && inside(at, design.start(), design.end(), 0);
    }

    private static boolean warehouse(final ServerLevel level, final IBuilding hut, final BlockPos at)
    {
        if (hut == null || hut.getBuildingType().getBuildingBlock() != ModBlocks.blockHutWareHouse || hut.getBuildingLevel() == 0
              || !level.isLoaded(hut.getID())) { return false; }
        final var corners = hut.getCorners();
        return corners != null && corners.getA() != null && corners.getB() != null
          && inside(at, corners.getA(), corners.getB(), 3);
    }

    private static boolean inside(final BlockPos at, final BlockPos a, final BlockPos b, final int margin)
    {
        return at.getX() >= Math.min(a.getX(), b.getX()) - margin && at.getX() <= Math.max(a.getX(), b.getX()) + margin
          && at.getY() >= Math.min(a.getY(), b.getY()) - margin && at.getY() <= Math.max(a.getY(), b.getY()) + margin
          && at.getZ() >= Math.min(a.getZ(), b.getZ()) - margin && at.getZ() <= Math.max(a.getZ(), b.getZ()) + margin;
    }

    private static BlockPos door(final ServerLevel level, final BlockPos at)
    {
        if (!level.isLoaded(at)) { return null; }
        final var state = level.getBlockState(at);
        if (!(state.getBlock() instanceof DoorBlock)) { return null; }
        return (state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? at.below() : at).immutable();
    }

    /** Native nav still owns and follows the same path. We may delay one already-started approach briefly. */
    public static boolean yield(final AbstractEntityCitizen citizen, final PathNavigation navigation, final BlockPos destination)
    {
        if (HISTORIES.isEmpty() || !(citizen.level() instanceof ServerLevel level) || citizen.getCitizenData() == null) { return false; }
        final IColony colony = citizen.getCitizenData().getColony();
        final var observations = HISTORIES.get(colony);
        if (observations == null || observations.sites.isEmpty()) { return false; }
        final BlockPos next = next(navigation);
        if (next == null) { return false; }
        final var site = observations.sites.get(next);
        final long now = level.getGameTime();
        if (site == null || !site.hot(now) || !enabled(colony) || protectedTravel(colony, citizen)
              || !validDestination(citizen, destination)) { return false; }

        final BlockPos at = citizen.blockPosition();
        final BlockPos passage = site.site.passage();
        final boolean walking = at.equals(passage) || at.getY() == passage.getY() && at.distManhattan(passage) == 1;
        if (!walking || !current(colony, level, site.site)) { return false; }
        if (site.site.kind() == Kind.DOORWAY && !level.getBlockState(passage).getValue(DoorBlock.OPEN))
        {
            // Let the native navigator open the door or wait for the gate. Yielding cannot help a physical closure.
            site.passage = null;
            return false;
        }
        final var reservation = site.passage;
        if (reservation == null || !reservation.live(now))
        {
            site.reserve(citizen.getUUID(), destination, now);
            return false;
        }
        if (reservation.owner().equals(citizen.getUUID()) || at.equals(passage)) { return false; }
        if (!(level.getEntity(reservation.owner()) instanceof AbstractEntityCitizen owner)
              || !(owner.getNavigation() instanceof IMinecoloniesNavigator ownerNavigator)
              || !reservation.destination().equals(ownerNavigator.getSafeDestination()) || protectedTravel(colony, owner))
        {
            site.passage = null;
            return false;
        }
        final BlockPos ownerAt = owner.blockPosition();
        final BlockPos ownerNext = next(owner.getNavigation());
        // A second citizen should never wait in the first citizen's route or on the passage itself.
        if (ownerNext == null || !ownerAt.equals(passage) && (ownerAt.distManhattan(passage) != 1 || !ownerNext.equals(passage)))
        {
            site.passage = null;
            return false;
        }
        if (ownerNext.equals(at) || exitsThrough(owner.getNavigation(), at) || !safeWaitingSpace(level, at, passage)) { return false; }
        if (site.yields < Integer.MAX_VALUE) { site.yields++; }
        return true;
    }

    private static boolean exitsThrough(final PathNavigation navigation, final BlockPos at)
    {
        final var path = navigation.getPath();
        if (path == null || path.isDone()) { return false; }
        final int following = path.getNextNodeIndex() + 1;
        return following < path.getNodeCount() && at.equals(path.getNodePos(following));
    }

    private static boolean safeWaitingSpace(final ServerLevel level, final BlockPos at, final BlockPos passage)
    {
        if (!HousingCommutes.standable(level, at)) { return false; }
        final Direction towards = Direction.fromDelta(passage.getX() - at.getX(), 0, passage.getZ() - at.getZ());
        if (towards == null || !towards.getAxis().isHorizontal()) { return false; }
        return HousingCommutes.standable(level, at.relative(towards.getClockWise()))
          || HousingCommutes.standable(level, at.relative(towards.getCounterClockWise()));
    }

    private static boolean protectedTravel(final IColony colony, final AbstractEntityCitizen citizen)
    {
        final var data = citizen.getCitizenData();
        if (data == null || data.getColony() != colony || !citizen.isAlive() || !citizen.onGround() || citizen.isPassenger()
              || citizen.isInWaterOrBubble() || citizen.getHealth() < citizen.getMaxHealth() * 0.7F || citizen.getTarget() != null
              || data.isChild() || data.isPaused() || data.isAsleep()) { return true; }
        final var job = data.getJob();
        final var key = job == null ? null : job.getJobRegistryEntry().getKey();
        return military(citizen) || ModJobs.HEALER_ID.equals(key) || EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
          || EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)
          || EmergencyDirector.active(colony, EmergencyDirector.Kind.FOOD);
    }

    private static boolean military(final AbstractEntityCitizen citizen)
    {
        final var job = citizen.getCitizenData().getJob();
        final var key = job == null ? null : job.getJobRegistryEntry().getKey();
        return ModJobs.KNIGHT_ID.equals(key) || ModJobs.ARCHER_ID.equals(key) || ModJobs.DRUID_ID.equals(key);
    }

    private static boolean validDestination(final AbstractEntityCitizen citizen, final BlockPos destination)
    {
        return destination != null && !BlockPos.ZERO.equals(destination) && destination.distSqr(citizen.blockPosition()) > 9;
    }

    private static BlockPos next(final PathNavigation navigation)
    {
        final var path = navigation.getPath();
        return path != null && !path.isDone() ? path.getNextNodePos() : null;
    }

    private static boolean current(final IColony colony, final ServerLevel level, final Site site)
    {
        if (!DistrictPlanning.claimedAnchor(colony, level, site.passage())) { return false; }
        return switch (site.kind())
        {
            case DOORWAY -> site.passage().equals(door(level, site.passage()));
            case BRIDGE -> HousingCommutes.standable(level, site.passage())
              && bridge(PublicWorks.installedSite(colony, level, site.structure()), site.passage());
            case WAREHOUSE -> warehouse(level, colony.getServerBuildingManager().getBuilding(site.structure()), site.passage());
        };
    }

    static int approachPenalty(final IColony colony, final List<BlockPos> route)
    {
        final var observations = HISTORIES.get(colony);
        if (observations == null || route.isEmpty() || !enabled(colony) || !(colony.getWorld() instanceof ServerLevel level)) { return 0; }
        int added = 0;
        for (final var row : observations.sites.values())
        {
            if (row.hot(level.getGameTime()) && route.contains(row.site.passage()) && current(colony, level, row.site))
            {
                added += 8;
                if (added == 24) { break; }
            }
        }
        return added;
    }

    static List<String> status(final IColony colony)
    {
        return dashboardMarkers(colony).stream().map(ColonyDashboard.Marker::detail).toList();
    }

    static List<ColonyDashboard.Marker> dashboardMarkers(final IColony colony)
    {
        final var history = HISTORIES.get(colony);
        if (history == null || !enabled(colony) || !(colony.getWorld() instanceof ServerLevel level)) { return List.of(); }
        final long now = level.getGameTime();
        final List<ColonyDashboard.Marker> lines = new ArrayList<>();
        for (final var row : history.sites.values())
        {
            if (!row.hot(now) || !current(colony, level, row.site)) { continue; }
            final String detail = "Traffic · " + row.site.kind().label + " at " + row.site.passage().toShortString() + " · " + row.stalls
              + " native stall observations" + (row.yields == 0 ? "" : " · " + row.yields + " yielding ticks") + " · " + row.site.kind().check;
            final var pos = row.site.passage();
            lines.add(new ColonyDashboard.Marker("traffic", pos, pos, row.site.kind().label, detail));
            if (lines.size() == 3) { break; }
        }
        return List.copyOf(lines);
    }
}
