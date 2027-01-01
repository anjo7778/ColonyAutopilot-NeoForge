// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingStable;
import com.minecolonies.core.colony.jobs.JobStablemaster;
import com.minecolonies.core.entity.ai.workers.production.herders.AbstractEntityAIHerder;
import com.minecolonies.core.entity.ai.workers.production.herders.EntityAIWorkStablemaster;
import com.minecolonies.core.entity.other.cavalry.CavalryHorseEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Keeps native stable jobs, mount ownership and resource consumption in MineColonies. */
public final class NativeStableTeams
{
    private static final int MAX_BUILDINGS = 320;
    private static final int MAX_STABLES = 24;
    private static final int ROUNDUP_RADIUS = 30;
    private static final int LEASE_TICKS = 80;
    private static final int MAX_ACTION_TICKS = 600;
    private static final String TASK_PREFIX = "stable-mount/";
    private static final Map<ColonyId, Sites> SITES = new HashMap<>();

    public enum Work { RETRIEVE, CONVERT, READY, HERD }

    private record Stable(BuildingStable hut, ICitizenData worker, boolean managed) {}
    private record Sites(IColony colony, long tick, int count, List<BuildingStable> huts) {}

    public static final class Claim implements AutoCloseable
    {
        private final CooperativeTasks.Ledger ledger;
        private final CooperativeTasks.Lease lease;
        private final long started;
        private final Work work;
        private final AbstractHorse horse;
        private boolean closed;

        private Claim(final CooperativeTasks.Ledger ledger, final CooperativeTasks.Lease lease, final long started,
          final Work work, final AbstractHorse horse)
        {
            this.ledger = ledger;
            this.lease = lease;
            this.started = started;
            this.work = work;
            this.horse = horse;
        }

        public void finish(final boolean verified)
        {
            if (verified)
            {
                ledger.complete(lease, horse.level().getGameTime(), true);
            }
            close();
        }

        @Override
        public void close()
        {
            if (!closed)
            {
                closed = true;
                ledger.release(lease);
                ledger.forget(lease.task());
            }
        }
    }

    public static final class Team
    {
        private final Stable own;
        private final List<Stable> rivals;
        private final ServerLevel level;
        private final List<SiteSelector.Footprint> protection;
        private final CooperativeTasks.Ledger ledger;
        private final Set<String> heldByOtherWorkers;
        private List<BlockPos> stalls;

        private Team(final Stable own, final List<Stable> rivals, final ServerLevel level)
        {
            this.own = own;
            this.rivals = rivals;
            this.level = level;
            protection = ProtectedZones.footprintsFor(own.hut().getColony());
            final var saved = CooperativeTasks.find(level);
            ledger = saved == null ? null : saved.ledger(own.hut().getColony().getID());
            heldByOtherWorkers = ledger == null ? Set.of() : ledger.active().stream()
              .filter(task -> task.expiresAt() > level.getGameTime() && !own.worker().getUUID().equals(task.worker()))
              .flatMap(task -> task.claims().stream())
              .filter(resource -> resource.startsWith("colony-animal/")).collect(Collectors.toUnmodifiableSet());
        }

        public boolean permits(final AbstractHorse horse, final Work work, final Claim keeping)
        {
            if (horse == null || horse.getClass() != Horse.class && horse.getClass() != CavalryHorseEntity.class
                  || !horse.isAlive() || horse.level() != level || !safeHorse(horse) || horse.isVehicle()
                  || heldByOtherWorkers.contains(animalKey(horse))
                  || horse.isLeashed() && (work != Work.RETRIEVE || horse.getLeashHolder() != own.worker().getEntity().orElse(null)))
            {
                return false;
            }
            final boolean holding = keeping != null && !keeping.closed && keeping.horse == horse && keeping.work == work
              && keeping.ledger == ledger && keeping.ledger.owns(keeping.lease)
              && level.getGameTime() < keeping.ledger.task(keeping.lease.task()).expiresAt()
              && level.getGameTime() - keeping.started < MAX_ACTION_TICKS;
            if (keeping != null && !holding)
            {
                return false;
            }
            if (work == Work.RETRIEVE && (stalls().isEmpty()
                  || !holding && (!roundupRange(own.hut(), horse) || inPen(own.hut(), horse))))
            {
                return false;
            }
            if (work != Work.RETRIEVE && !inPen(own.hut(), horse) || work == Work.CONVERT && horse.isBaby())
            {
                return false;
            }
            if (horse instanceof CavalryHorseEntity mount)
            {
                if (work == Work.CONVERT || mount.hasReservation() || mount.hasCavalryRider() || mount.getAnimalData() == null
                      || mount.getAnimalData().getHomeBuilding() != own.hut())
                {
                    return false;
                }
            }
            else if (work == Work.READY || horse.isTamed() || horse.getOwnerUUID() != null || horse.hasCustomName() || horse.isSaddled())
            {
                return false;
            }
            for (final Stable rival : rivals)
            {
                if (rival.hut() == own.hut())
                {
                    continue;
                }
                // A native-only stable never sees our claim. Leave its ordinary operating area alone.
                if (!rival.managed() && (roundupRange(rival.hut(), horse) || inPen(rival.hut(), horse)))
                {
                    return false;
                }
                if (!holding && work == Work.RETRIEVE && inPen(rival.hut(), horse))
                {
                    return false;
                }
                final boolean comparableRange = work == Work.RETRIEVE ? roundupRange(rival.hut(), horse) : inPen(rival.hut(), horse);
                if (!holding && !(horse instanceof CavalryHorseEntity) && rival.managed() && comparableRange
                      && precedes(rival.hut(), own.hut(), horse.blockPosition()))
                {
                    return false;
                }
            }
            return true;
        }

        public Claim claim(final AbstractHorse horse, final Work work, final Claim keeping)
        {
            if (!permits(horse, work, keeping))
            {
                return null;
            }
            return claim(horse, work, keeping, Set.of(animalKey(horse)));
        }

        public Claim claimHerd(final List<Animal> parents)
        {
            final Set<String> animals = parents.stream().map(AbstractHorse.class::cast).map(NativeStableTeams::animalKey)
              .collect(Collectors.toSet());
            return claim((AbstractHorse) parents.getFirst(), Work.HERD, null, animals);
        }

        private Claim claim(final AbstractHorse horse, final Work work, final Claim keeping, final Set<String> animals)
        {
            final IColony colony = own.hut().getColony();
            if (keeping == null && !CooperationDirector.canSchedule(colony, level))
            {
                return null;
            }
            final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
            final var worker = own.worker().getUUID();
            final String id = TASK_PREFIX + worker;
            if (keeping == null)
            {
                ledger.forget(id);
                if (!ledger.offer(id, "stable-mounts", 25, animals, Set.of()))
                {
                    return null;
                }
            }
            final long now = level.getGameTime();
            final var lease = ledger.acquire(id, worker, now, LEASE_TICKS, AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS),
              AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS));
            if (lease == null)
            {
                ledger.forget(id);
                return null;
            }
            return keeping == null ? new Claim(ledger, lease, now, work, horse) : keeping;
        }

        private boolean territory(final BlockPos pos)
        {
            return level.isLoaded(pos) && IColonyManager.getInstance().getColonyByPosFromWorld(level, pos) == own.hut().getColony();
        }

        private boolean safeHorse(final AbstractHorse horse)
        {
            final AABB bounds = horse.getBoundingBox();
            return territory(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ))
              && territory(BlockPos.containing(bounds.minX, bounds.minY, bounds.maxZ))
              && territory(BlockPos.containing(bounds.maxX, bounds.minY, bounds.minZ))
              && territory(BlockPos.containing(bounds.maxX, bounds.minY, bounds.maxZ))
              && protection.stream().noneMatch(box -> bounds.maxX > box.minX()
              && bounds.minX < box.maxX() + 1.0 && bounds.maxZ > box.minZ() && bounds.minZ < box.maxZ() + 1.0);
        }

        private List<BlockPos> stalls()
        {
            if (stalls == null)
            {
                final var registered = own.hut().getLocationsFromTag("stall");
                stalls = registered.size() <= 32 && registered.stream().allMatch(pos -> territory(pos)
                  && protection.stream().noneMatch(box -> box.intersects(pos.getX() - 1, pos.getZ() - 1, pos.getX() + 1, pos.getZ() + 1)))
                  ? registered : List.of();
            }
            return stalls;
        }

        public boolean delivered(final AbstractHorse horse)
        {
            return stalls().stream().anyMatch(stall -> stall.distSqr(horse.blockPosition()) <= 16);
        }
    }

    private NativeStableTeams() {}

    private static String animalKey(final AbstractHorse horse)
    {
        return "colony-animal/" + horse.getUUID();
    }

    private static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_STABLES)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS) >= 2;
    }

    public static Team team(final AbstractEntityAIHerder<?, ?> ai, final ICitizenData worker)
    {
        if (ai.getClass() != EntityAIWorkStablemaster.class || worker == null || !(worker.getWorkBuilding() instanceof BuildingStable hut)
              || !enabled(worker.getColony()) || !(worker.getColony().getWorld() instanceof ServerLevel level))
        {
            return null;
        }
        final var stables = staffed(worker.getColony());
        if (stables.size() < 2)
        {
            return null;
        }
        for (final Stable stable : stables)
        {
            if (stable.hut() == hut && stable.worker() == worker && stable.managed())
            {
                return new Team(stable, stables, level);
            }
        }
        return null;
    }

    public static Predicate<Animal> filterHerd(final AbstractEntityAIHerder<?, ?> ai, final ICitizenData worker, final Predicate<Animal> original)
    {
        final Team team = team(ai, worker);
        return team == null ? original : animal -> (original == null || original.test(animal))
          && animal instanceof AbstractHorse horse && team.permits(horse, Work.HERD, null);
    }

    private static List<Stable> staffed(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return List.of();
        }
        final var manager = colony.getServerBuildingManager();
        final var buildings = manager.getBuildings();
        if (buildings.size() > MAX_BUILDINGS)
        {
            return List.of();
        }
        final var key = ColonyAutopilot.colonyKey(colony);
        final long now = level.getGameTime();
        Sites sites = SITES.get(key);
        if (sites == null || sites.colony() != colony || sites.tick() != now || sites.count() != buildings.size())
        {
            final var huts = buildings.values().stream().filter(BuildingStable.class::isInstance).map(BuildingStable.class::cast)
              .limit(MAX_STABLES + 1L).toList();
            sites = new Sites(colony, now, buildings.size(), huts);
            SITES.put(key, sites);
        }
        if (sites.huts().size() > MAX_STABLES)
        {
            return List.of();
        }
        final List<Stable> stables = new ArrayList<>();
        for (final var hut : sites.huts())
        {
            if (manager.getBuilding(hut.getID()) != hut || hut.getBuildingLevel() < 1 || hut.isDeconstructed())
            {
                continue;
            }
            final var staffing = hut.getModule(BuildingModules.STABLEMASTER_WORK);
            final var workers = staffing == null ? hut.getAllAssignedCitizen() : staffing.getAssignedCitizen();
            for (final ICitizenData worker : workers)
            {
                if (worker.getWorkBuilding() != hut || worker.getJob() == null || worker.isPaused()
                      || worker.getEntity().filter(entity -> entity.isAlive()).isEmpty()
                      || worker.getCitizenDiseaseHandler() != null && worker.getCitizenDiseaseHandler().isSick())
                {
                    continue;
                }
                if (stables.size() >= MAX_STABLES)
                {
                    return List.of();
                }
                stables.add(new Stable(hut, worker, hut.getClass() == BuildingStable.class && workers.size() == 1
                  && worker.getJob().getClass() == JobStablemaster.class && !WorkforceDirector.protectedEmployment(colony, worker)));
            }
        }
        return stables;
    }

    private static boolean roundupRange(final BuildingStable hut, final AbstractHorse horse)
    {
        final BlockPos pos = hut.getID();
        return horse.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= ROUNDUP_RADIUS * ROUNDUP_RADIUS;
    }

    private static boolean inPen(final BuildingStable hut, final AbstractHorse horse)
    {
        final var corners = hut.getCorners();
        final AABB bounds = new AABB(corners.getA().getX(), corners.getA().getY(), corners.getA().getZ(),
          corners.getB().getX(), corners.getB().getY(), corners.getB().getZ());
        final var horseBox = horse.getBoundingBox();
        return horseBox.minX >= bounds.minX && horseBox.maxX <= bounds.maxX && horseBox.minY >= bounds.minY
          && horseBox.maxY <= bounds.maxY && horseBox.minZ >= bounds.minZ && horseBox.maxZ <= bounds.maxZ;
    }

    private static boolean precedes(final BuildingStable first, final BuildingStable second, final BlockPos horse)
    {
        final int order = Double.compare(first.getID().distSqr(horse), second.getID().distSqr(horse));
        return order < 0 || order == 0 && first.getID().compareTo(second.getID()) < 0;
    }

    static void review(final IColony colony)
    {
        if (colony.getWorld() instanceof ServerLevel level)
        {
            final var saved = CooperativeTasks.find(level);
            if (saved != null)
            {
                final var ledger = saved.ledger(colony.getID());
                ledger.tasks().stream().filter(task -> task.id().startsWith(TASK_PREFIX) && task.state() != CooperativeTasks.State.ACTIVE)
                  .forEach(task -> ledger.forget(task.id()));
            }
        }
    }

    static void clear()
    {
        SITES.clear();
    }

    static void retain(final Set<ColonyId> live)
    {
        SITES.keySet().retainAll(live);
    }

    static List<String> status(final IColony colony)
    {
        if (!enabled(colony) || !(colony.getWorld() instanceof ServerLevel level))
        {
            return List.of();
        }
        final long staffed = staffed(colony).stream().filter(Stable::managed).count();
        final var saved = CooperativeTasks.find(level);
        final long claims = saved == null ? 0 : saved.ledger(colony.getID()).active().stream().filter(task -> task.id().startsWith(TASK_PREFIX)).count();
        return List.of("Stables · " + staffed + " eligible native Stablemasters, " + claims + " active mount claims");
    }
}
