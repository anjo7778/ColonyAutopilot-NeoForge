// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.util.ColonyUtils;
import com.minecolonies.core.colony.buildings.DefaultBuildingInstance;
import com.minecolonies.core.colony.buildings.modules.QuarryModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.jobs.JobQuarrier;
import com.minecolonies.core.colony.workorders.WorkOrderMiner;
import com.minecolonies.core.util.BuildingUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Allocates distinct, already-built native quarry stations. The native Quarrier owns excavation and Mine resources. */
public final class NativeQuarryTeams
{
    private static final int MAX_BUILDINGS = 640;
    private static final int MAX_SITES = 24;
    private static final int MAX_SHAFT_SIDE = 32;
    private static final int MAX_TRAVEL = 48 * 48;
    private static final int MAX_DESIGNS = 64;
    private static final int SNAPSHOT_TICKS = 6_000;
    private static final int STARTUP_GRACE_TICKS = 600;
    private static final long ASSIGNMENT_LEASE = 40;
    private static final Map<ColonyId, Review> REVIEWS = new HashMap<>();
    private static final Map<ColonyId, Long> FIRST_PENDING = new HashMap<>();
    private final Map<Design, Preview> previews = new LinkedHashMap<>();

    private record Review(boolean manages, Set<BlockPos> held, Map<BlockPos, SiteSelector.Footprint> activeAreas, List<String> report) {}
    private record Station(IBuilding site, QuarryModule module, SiteSelector.Footprint footprint) {}
    private record Design(String pack, String path, RotationMirror rotation) {}
    private record Worker(BuildingMiner mine, ICitizenData citizen) {}
    private record OccupiedPlot(BlockPos position, SiteSelector.Footprint footprint) {}

    private static final class Preview
    {
        final CompletableFuture<Blueprint> future;
        final long expires;
        SiteSelector.Footprint relative;
        boolean checked;

        Preview(final ServerLevel level, final Design design)
        {
            future = StructurePacks.getBlueprintFuture(design.pack(), design.path(), level.registryAccess()).orTimeout(10, TimeUnit.SECONDS);
            expires = level.getGameTime() + SNAPSHOT_TICKS;
        }
    }

    public static boolean managesClaims(final IColony colony, final IBuilding site, final QuarryModule module)
    {
        if (!enabled(colony) || !nativeStation(site, module) || !(colony.getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        final var key = ColonyAutopilot.colonyKey(colony);
        final Review review = REVIEWS.get(key);
        if (review != null)
        {
            return review.manages() || review.held().contains(site.getID());
        }
        // Give a loaded colony time for its first bounded geometry review. Verified unsafe sites stay held during lag.
        return level.isLoaded(colony.getCenter()) && level.getGameTime() - FIRST_PENDING.computeIfAbsent(key, ignored -> level.getGameTime()) < STARTUP_GRACE_TICKS;
    }

    private static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_QUARRIES);
    }

    public static boolean holdExcavation(final ICitizenData citizen, final BlockPos miningTarget)
    {
        final IColony colony = citizen.getColony();
        if (!enabled(colony) || !(colony.getWorld() instanceof ServerLevel level) || !(citizen.getJob() instanceof JobQuarrier)
              || !(citizen.getWorkBuilding() instanceof BuildingMiner mine) || !(mine.getWorkOrder() instanceof WorkOrderMiner order))
        {
            return false;
        }
        final Review review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        if (review == null)
        {
            return false;
        }
        // Shaft orders are anchored two blocks below their native surface station.
        final BlockPos station = order.getLocation().above(2);
        final var footprint = review.activeAreas().get(station);
        final IBuilding surface = colony.getServerBuildingManager().getBuilding(station);
        final QuarryModule module = surface == null ? null : surface.getModule(QuarryModule.class);
        if (footprint == null || module == null || !nativeStation(surface, module) || module.getHiringMode() == HiringMode.MANUAL)
        {
            return false;
        }
        if (review.held().contains(station)
              || ProtectedZones.get(level).boxesFor(colony.getID()).stream().anyMatch(plot -> intersects(footprint, plot)))
        {
            return true;
        }
        if (miningTarget == null)
        {
            return false;
        }
        // A native quarry can also replace fluid immediately next to its mining target.
        return miningTarget.getX() <= footprint.minX() || miningTarget.getX() >= footprint.maxX()
          || miningTarget.getZ() <= footprint.minZ() || miningTarget.getZ() >= footprint.maxZ()
          || !workCell(colony, level, miningTarget)
          || !workCell(colony, level, miningTarget.north()) || !workCell(colony, level, miningTarget.south())
          || !workCell(colony, level, miningTarget.west()) || !workCell(colony, level, miningTarget.east());
    }

    private static boolean workCell(final IColony colony, final ServerLevel level, final BlockPos pos)
    {
        return level.isLoaded(pos) && IColonyManager.getInstance().getColonyByPosFromWorld(level, pos) == colony;
    }

    private static boolean nativeStation(final IBuilding site, final QuarryModule module)
    {
        return site.getClass() == DefaultBuildingInstance.class && module.getClass() == QuarryModule.class
          && (site.getBuildingType().getBuildingBlock() == ModBlocks.blockSimpleQuarry || site.getBuildingType().getBuildingBlock() == ModBlocks.blockMediumQuarry);
    }

    void clear()
    {
        REVIEWS.clear();
        FIRST_PENDING.clear();
        previews.clear();
    }

    void retain(final Set<ColonyId> live)
    {
        REVIEWS.keySet().retainAll(live);
        FIRST_PENDING.keySet().retainAll(live);
    }

    void review(final IColony colony)
    {
        final var key = ColonyAutopilot.colonyKey(colony);
        if (!enabled(colony) || !(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            REVIEWS.remove(key);
            return;
        }
        final long now = level.getGameTime();
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        if (buildings.size() > MAX_BUILDINGS || AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS) < 2)
        {
            report(key, now, false, "native workstations remain in charge at this review size");
            return;
        }
        final var sites = buildings.stream().filter(site -> site.getModule(QuarryModule.class) != null && site.getBuildingLevel() > 0
          && !site.isDeconstructed()).sorted(Comparator.comparing(IBuilding::getID)).toList();
        if (sites.size() < 2 || sites.size() > MAX_SITES || sites.stream().anyMatch(site -> !nativeStation(site, site.getModule(QuarryModule.class))))
        {
            report(key, now, false, "waiting for two compatible existing quarry stations within the review limit");
            return;
        }

        final int budget = AutopilotConfig.get(colony, AutopilotConfig.COOP_TASK_BUDGET);
        final var stations = new ArrayList<Station>();
        int loads = 0;
        for (final IBuilding site : sites)
        {
            final Design design = design(site);
            if (design == null)
            {
                report(key, now, false, "a custom or unloaded shaft uses native allocation");
                return;
            }
            final var former = previews.get(design);
            if (former == null || now >= former.expires)
            {
                if (loads++ >= budget || !CooperationDirector.canSchedule(colony, level))
                {
                    report(key, now, true, "shaft footprint reading deferred by the review budget");
                    return;
                }
                if (previews.size() >= MAX_DESIGNS && former == null)
                {
                    previews.remove(previews.keySet().iterator().next());
                }
                previews.put(design, new Preview(level, design));
            }
            final var preview = previews.get(design);
            if (!preview.future.isDone())
            {
                report(key, now, true, "reading native shaft footprints");
                continue;
            }
            final var relative = footprint(level, design, preview);
            if (relative == null)
            {
                report(key, now, false, "shaft geometry unavailable, using native allocation");
                return;
            }
            final BlockPos anchor = site.getID();
            final var surface = SiteSelector.boxOf(site);
            stations.add(new Station(site, site.getModule(QuarryModule.class), new SiteSelector.Footprint(
              Math.min(surface.minX() - 1, anchor.getX() + relative.minX()), Math.min(surface.minZ() - 1, anchor.getZ() + relative.minZ()),
              Math.max(surface.maxX() + 1, anchor.getX() + relative.maxX()), Math.max(surface.maxZ() + 1, anchor.getZ() + relative.maxZ()))));
        }
        if (stations.size() != sites.size())
        {
            return;
        }

        final var protectedPlots = ProtectedZones.get(level).boxesFor(colony.getID());
        final Set<BlockPos> occupiedSites = Set.copyOf(sites.stream().map(IBuilding::getID).toList());
        final var others = buildings.stream().filter(site -> !occupiedSites.contains(site.getID()) && !site.isDeconstructed())
          .map(building -> new OccupiedPlot(building.getID(), SiteSelector.boxOf(building))).toList();
        final Map<BlockPos, String> unsafe = new LinkedHashMap<>();
        final Map<BlockPos, SiteSelector.Footprint> areas = new HashMap<>();
        for (final var station : stations)
        {
            TickBudget.spend(1 + others.size() + stations.size());
            if (station.module().getHiringMode() != HiringMode.MANUAL)
            {
                areas.put(station.site().getID(), station.footprint());
            }
            final String reason = obstruction(colony, level, station, stations, protectedPlots, others);
            if (reason != null)
            {
                unsafe.put(station.site().getID(), reason);
            }
        }
        final var workers = buildings.stream().filter(building -> building.getClass() == BuildingMiner.class)
          .map(building -> worker(colony, level, (BuildingMiner) building)).filter(java.util.Objects::nonNull).toList();
        if (workers.size() < 2)
        {
            report(key, false, unsafe, areas, "one or no equipped Quarriers from staffed native Mines, using native allocation for verified clear sites");
            return;
        }
        final Set<UUID> assigned = new HashSet<>();
        stations.forEach(station -> station.module().getAssignedCitizen().forEach(citizen -> assigned.add(citizen.getUUID())));
        final int prior = assigned.size();
        int checked = 0;
        for (final Station station : stations)
        {
            if (assigned.size() - prior >= AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS)
                  || checked++ >= budget || !CooperationDirector.canSchedule(colony, level))
            {
                break;
            }
            if (station.module().isFull() || station.module().isFinished()
                  || unsafe.containsKey(station.site().getID())
                  || !BuildingUtils.canAutoHire(station.site(), station.module().getHiringMode(), station.module().getJobEntry()))
            {
                continue;
            }
            final var selected = workers.stream().filter(worker -> !assigned.contains(worker.citizen().getUUID())
                  && worker.mine().getWorkOrder() == null && worker.mine().getID().distSqr(station.site().getID()) <= MAX_TRAVEL)
              .min(Comparator.comparingDouble((Worker worker) -> worker.mine().getID().distSqr(station.site().getID()))
                .thenComparing(worker -> worker.citizen().getUUID())).orElse(null);
            if (selected != null && assign(colony, level, station, selected, now))
            {
                assigned.add(selected.citizen().getUUID());
            }
        }
        report(key, true, unsafe, areas, assigned.size() + " occupied stations, " + (assigned.size() - prior) + " assigned this pass, "
          + unsafe.size() + " held for overlapping, protected or unloaded work areas");
    }

    private static Design design(final IBuilding site)
    {
        final var tile = site.getTileEntity();
        if (tile == null || tile.getPositionedTags().getOrDefault(BlockPos.ZERO, List.of()).stream().anyMatch(tag -> tag.startsWith("shaft=")))
        {
            return null;
        }
        final String nativePath = site.getBlueprintPath();
        if (nativePath == null || !nativePath.endsWith("1.blueprint") || site.getStructurePack() == null)
        {
            return null;
        }
        // WorkOrderMiner retains the surface rotation and strips its mirror for a native Quarrier's shaft.
        final RotationMirror shaftRotation = RotationMirror.NONE.rotate(site.getRotationMirror().rotation());
        return new Design(site.getStructurePack(), nativePath.replace('\\', '/').replace("1.blueprint", "shaft1.blueprint"), shaftRotation);
    }

    private static SiteSelector.Footprint footprint(final ServerLevel level, final Design design, final Preview preview)
    {
        if (!preview.checked)
        {
            preview.checked = true;
            final Blueprint shaft = preview.future.isCompletedExceptionally() ? null : preview.future.getNow(null);
            if (shaft == null || shaft.getSizeX() <= 0 || shaft.getSizeZ() <= 0 || shaft.getSizeX() > MAX_SHAFT_SIDE || shaft.getSizeZ() > MAX_SHAFT_SIDE)
            {
                return null;
            }
            final var corners = ColonyUtils.calculateCorners(BlockPos.ZERO, level, shaft, design.rotation());
            final BlockPos min = corners.getA();
            final BlockPos max = corners.getB();
            // Native fluid handling can backfill the block next to a mined block, so include a one-block border.
            preview.relative = new SiteSelector.Footprint(Math.min(min.getX(), max.getX()) - 1, Math.min(min.getZ(), max.getZ()) - 1,
              Math.max(min.getX(), max.getX()) + 1, Math.max(min.getZ(), max.getZ()) + 1);
        }
        return preview.relative;
    }

    private static Worker worker(final IColony colony, final ServerLevel level, final BuildingMiner mine)
    {
        if (mine.getBuildingLevel() < 1 || mine.isDeconstructed() || !level.isLoaded(mine.getID()) || mine.getAllAssignedCitizen().size() != 1)
        {
            return null;
        }
        final ICitizenData citizen = mine.getAllAssignedCitizen().iterator().next();
        if (citizen.getWorkBuilding() != mine || citizen.getJob() == null || citizen.getJob().getClass() != JobQuarrier.class
              || citizen.isPaused() || citizen.getSaturation() < 6 || citizen.getEntity().filter(entity -> entity.isAlive()).isEmpty()
              || citizen.getCitizenDiseaseHandler() != null && citizen.getCitizenDiseaseHandler().isSick()
              || WorkforceDirector.protectedEmployment(colony, citizen)
              || !GatheringSources.hasEquipment(citizen.getInventory(), ModEquipmentTypes.pickaxe.get(), mine.getMaxEquipmentLevel()))
        {
            return null;
        }
        return new Worker(mine, citizen);
    }

    private static String obstruction(final IColony colony, final ServerLevel level, final Station station, final List<Station> sites,
      final List<SiteSelector.Footprint> protectedPlots, final List<OccupiedPlot> otherBuildings)
    {
        final var area = station.footprint();
        if (protectedPlots.stream().anyMatch(plot -> intersects(area, plot)))
        {
            return "protected plot";
        }
        for (final var plot : otherBuildings)
        {
            if (intersects(area, plot.footprint()))
            {
                return "registered building at " + plot.position().toShortString();
            }
        }
        for (final var other : sites)
        {
            if (station != other && intersects(area, other.footprint()))
            {
                return "quarry at " + other.site().getID().toShortString();
            }
        }
        for (int x = area.minX() >> 4; x <= area.maxX() >> 4; x++)
        {
            for (int z = area.minZ() >> 4; z <= area.maxZ() >> 4; z++)
            {
                final var cell = new BlockPos(x << 4, station.site().getID().getY(), z << 4);
                if (!level.isLoaded(cell))
                {
                    return "unloaded chunk at " + x + ", " + z;
                }
                if (IColonyManager.getInstance().getColonyByPosFromWorld(level, cell) != colony)
                {
                    return "land outside the colony at chunk " + x + ", " + z;
                }
            }
        }
        return null;
    }

    private static boolean intersects(final SiteSelector.Footprint first, final SiteSelector.Footprint second)
    {
        return first.intersects(second.minX(), second.minZ(), second.maxX(), second.maxZ());
    }

    private static boolean assign(final IColony colony, final ServerLevel level, final Station station, final Worker worker, final long now)
    {
        final var job = (JobQuarrier) worker.citizen().getJob();
        if (job.findQuarry() != null || station.module().isFull())
        {
            return false;
        }
        final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
        final String id = "quarry-station:" + station.site().getID().asLong();
        if (!ledger.offer(id, "quarries", 30, Set.of(id), Set.of()))
        {
            return false;
        }
        final var lease = ledger.acquire(id, worker.citizen().getUUID(), now, ASSIGNMENT_LEASE,
          AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS), AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS));
        if (lease == null)
        {
            ledger.forget(id);
            return false;
        }
        try
        {
            if (!station.module().assignCitizen(worker.citizen()))
            {
                return false;
            }
            final boolean verified = job.findQuarry() == station.site() && worker.citizen().getWorkBuilding() == worker.mine();
            if (!verified)
            {
                station.module().removeCitizen(worker.citizen());
                return false;
            }
            return ledger.complete(lease, level.getGameTime(), true);
        }
        finally
        {
            ledger.release(lease);
            ledger.forget(id);
        }
    }

    private static void report(final ColonyId key, final long now, final boolean managed, final String message)
    {
        final var previous = REVIEWS.get(key);
        final long pendingSince = FIRST_PENDING.computeIfAbsent(key, ignored -> now);
        REVIEWS.put(key, new Review(managed && now - pendingSince < STARTUP_GRACE_TICKS,
          previous == null ? Set.of() : previous.held(), previous == null ? Map.of() : previous.activeAreas(), List.of("Quarry teams · " + message)));
    }

    private static void report(final ColonyId key, final boolean managed, final Map<BlockPos, String> held,
      final Map<BlockPos, SiteSelector.Footprint> areas, final String message)
    {
        final List<String> lines = new ArrayList<>();
        lines.add("Quarry teams · " + message);
        held.entrySet().stream().limit(4).forEach(site -> lines.add("Quarry at " + site.getKey().toShortString() + " waits for " + site.getValue()));
        REVIEWS.put(key, new Review(managed, Set.copyOf(held.keySet()), Map.copyOf(areas), List.copyOf(lines)));
    }

    List<String> status(final IColony colony)
    {
        if (!enabled(colony))
        {
            return List.of();
        }
        final var review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        return review == null ? List.of("Quarry teams · awaiting the first review") : review.report();
    }
}
