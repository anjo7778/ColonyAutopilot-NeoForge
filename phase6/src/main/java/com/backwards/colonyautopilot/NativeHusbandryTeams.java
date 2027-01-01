// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.core.colony.buildings.modules.AnimalHerdingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingChickenHerder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCowboy;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingRabbitHutch;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingShepherd;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSwineHerder;
import com.minecolonies.core.colony.jobs.JobChickenHerder;
import com.minecolonies.core.colony.jobs.JobCowboy;
import com.minecolonies.core.colony.jobs.JobRabbitHerder;
import com.minecolonies.core.colony.jobs.JobShepherd;
import com.minecolonies.core.colony.jobs.JobSwineHerder;
import com.minecolonies.core.entity.ai.workers.production.herders.AbstractEntityAIHerder;
import com.minecolonies.core.entity.ai.workers.production.herders.EntityAIWorkChickenHerder;
import com.minecolonies.core.entity.ai.workers.production.herders.EntityAIWorkCowboy;
import com.minecolonies.core.entity.ai.workers.production.herders.EntityAIWorkRabbitHerder;
import com.minecolonies.core.entity.ai.workers.production.herders.EntityAIWorkShepherd;
import com.minecolonies.core.entity.ai.workers.production.herders.EntityAIWorkSwineHerder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Coordinates native animal selection and action ownership in registered, compatible pens. */
public final class NativeHusbandryTeams
{
    private static final int MAX_BUILDINGS = 320;
    private static final int MAX_PENS = 24;
    private static final int MAX_SIDE = 48;
    private static final long ACTION_LEASE = 20;
    private static final long FEED_COOLDOWN = 6_000;
    private static final String LAST_FED = "colonyautopilot_herder_fed";
    private static final String TASK_PREFIX = "husbandry-action/";
    private static final Map<ColonyId, Review> REVIEWS = new HashMap<>();

    private record Role(Class<?> hut, Class<?> job, Class<?> ai) {}
    private static final List<Role> ROLES = List.of(
      new Role(BuildingCowboy.class, JobCowboy.class, EntityAIWorkCowboy.class),
      new Role(BuildingShepherd.class, JobShepherd.class, EntityAIWorkShepherd.class),
      new Role(BuildingSwineHerder.class, JobSwineHerder.class, EntityAIWorkSwineHerder.class),
      new Role(BuildingChickenHerder.class, JobChickenHerder.class, EntityAIWorkChickenHerder.class),
      new Role(BuildingRabbitHutch.class, JobRabbitHerder.class, EntityAIWorkRabbitHerder.class));

    private record Pen(IBuilding hut, ICitizenData citizen, AABB bounds, Role role, List<AnimalHerdingModule> modules)
    {
        boolean accepts(final Animal animal)
        {
            return modules.stream().anyMatch(module -> module.isCompatible(animal));
        }
    }

    private record Review(Map<BlockPos, Pen> managed, List<Pen> competing)
    {
        private static final Review EMPTY = new Review(Map.of(), List.of());
    }

    public static final class Action implements AutoCloseable
    {
        private final CooperativeTasks.Ledger ledger;
        private final CooperativeTasks.Lease lease;
        private final long now;
        private boolean verified;

        private Action(final CooperativeTasks.Ledger ledger, final CooperativeTasks.Lease lease, final long now)
        {
            this.ledger = ledger;
            this.lease = lease;
            this.now = now;
        }

        public void verify(final boolean value)
        {
            verified = value;
        }

        @Override
        public void close()
        {
            if (verified)
            {
                ledger.complete(lease, now, true);
            }
            ledger.release(lease);
            ledger.forget(lease.task());
        }
    }

    public interface Worker
    {
        ICitizenData colonyautopilot$husbandryCitizen();
    }

    private NativeHusbandryTeams() {}

    private static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_HUSBANDRY)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS) >= 2;
    }

    static void clear()
    {
        REVIEWS.clear();
    }

    static void retain(final Set<ColonyId> live)
    {
        REVIEWS.keySet().retainAll(live);
    }

    static void review(final IColony colony)
    {
        final var key = ColonyAutopilot.colonyKey(colony);
        if (!enabled(colony) || !(colony.getWorld() instanceof ServerLevel level))
        {
            REVIEWS.remove(key);
            return;
        }
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        if (buildings.size() > MAX_BUILDINGS)
        {
            REVIEWS.put(key, Review.EMPTY);
            return;
        }
        final List<Pen> pens = new ArrayList<>();
        TickBudget.spend(buildings.size());
        for (final IBuilding hut : buildings)
        {
            if (hut.getBuildingLevel() <= 0 || hut.isDeconstructed() || hut.getAllAssignedCitizen().isEmpty())
            {
                continue;
            }
            final Role role = ROLES.stream().filter(rule -> rule.hut() == hut.getClass()).findFirst().orElse(null);
            final List<AnimalHerdingModule> modules = hut.getModulesByType(AnimalHerdingModule.class);
            if (modules.isEmpty())
            {
                continue;
            }
            if (pens.size() >= MAX_PENS)
            {
                REVIEWS.put(key, Review.EMPTY);
                return;
            }
            final var assigned = hut.getAllAssignedCitizen();
            final ICitizenData citizen = assigned.size() == 1 ? assigned.iterator().next() : null;
            pens.add(new Pen(hut, citizen, bounds(hut), role, List.copyOf(modules)));
        }
        TickBudget.spend(pens.size() * Math.max(1, pens.size()));
        final var managed = new HashMap<BlockPos, Pen>();
        for (final Pen pen : pens)
        {
            if (qualified(pen, colony, level) && pens.stream().anyMatch(other -> other != pen && pen.role() == other.role()
                  && qualified(other, colony, level)))
            {
                managed.put(pen.hut().getID(), pen);
            }
        }
        REVIEWS.put(key, new Review(Map.copyOf(managed), List.copyOf(pens)));
    }

    private static AABB bounds(final IBuilding hut)
    {
        final var corners = hut.getCorners();
        return new AABB(corners.getA().getX(), corners.getA().getY(), corners.getA().getZ(),
          corners.getB().getX(), corners.getB().getY(), corners.getB().getZ());
    }

    private static boolean qualified(final Pen pen, final IColony colony, final ServerLevel level)
    {
        final ICitizenData worker = pen.citizen();
        final AABB box = pen.bounds();
        return pen.role() != null && worker != null && worker.getWorkBuilding() == pen.hut()
          && worker.getJob() != null && worker.getJob().getClass() == pen.role().job()
          && !WorkforceDirector.protectedEmployment(colony, worker) && !pen.hut().isDeconstructed()
          && level.isLoaded(pen.hut().getID()) && box.getXsize() >= 2 && box.getZsize() >= 2 && box.getYsize() >= 2
          && box.getXsize() <= MAX_SIDE && box.getZsize() <= MAX_SIDE && box.getYsize() <= MAX_SIDE;
    }

    private static Pen managedPen(final AbstractEntityAIHerder<?, ?> ai)
    {
        final ICitizenData citizen = ((Worker) ai).colonyautopilot$husbandryCitizen();
        if (citizen == null || citizen.getWorkBuilding() == null || !enabled(citizen.getColony()))
        {
            return null;
        }
        final var review = REVIEWS.get(ColonyAutopilot.colonyKey(citizen.getColony()));
        final Pen pen = review == null ? null : review.managed().get(citizen.getWorkBuilding().getID());
        return pen != null && pen.citizen() == citizen && ai.getClass() == pen.role().ai()
          && citizen.getJob() != null && citizen.getJob().getClass() == pen.role().job()
          && !WorkforceDirector.protectedEmployment(citizen.getColony(), citizen) ? pen : null;
    }

    public static boolean managed(final AbstractEntityAIHerder<?, ?> ai)
    {
        return managedPen(ai) != null;
    }

    public static Predicate<Animal> filter(final AbstractEntityAIHerder<?, ?> ai, final Predicate<Animal> original)
    {
        final Pen pen = managedPen(ai);
        return pen == null ? original : animal -> (original == null || original.test(animal)) && owns(pen, animal);
    }

    public static boolean owns(final AbstractEntityAIHerder<?, ?> ai, final Animal animal)
    {
        final Pen pen = managedPen(ai);
        return pen == null || owns(pen, animal);
    }

    private static boolean owns(final Pen pen, final Animal animal)
    {
        final IColony colony = pen.hut().getColony();
        if (animal == null || !animal.isAlive() || !(animal.level() instanceof ServerLevel level) || level != colony.getWorld()
              || !level.isLoaded(animal.blockPosition()) || IColonyManager.getInstance().getColonyByPosFromWorld(level, animal.blockPosition()) != colony)
        {
            return false;
        }
        final AABB target = animal.getBoundingBox();
        if (!contains(bounds(pen.hut()), target) || !pen.accepts(animal) || ProtectedZones.get(level).boxesFor(colony.getID()).stream()
              .anyMatch(plot -> target.maxX > plot.minX() && target.minX < plot.maxX() + 1.0
                && target.maxZ > plot.minZ() && target.minZ < plot.maxZ() + 1.0))
        {
            return false;
        }
        final Review review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        final Comparator<Pen> priority = Comparator.comparingDouble((Pen candidate) ->
          candidate.hut().getID().distSqr(animal.blockPosition())).thenComparing(candidate -> candidate.hut().getID());
        for (final Pen rival : review.competing())
        {
            if (rival == pen || colony.getServerBuildingManager().getBuilding(rival.hut().getID()) != rival.hut()
                  || rival.hut().isDeconstructed() || rival.hut().getAllAssignedCitizen().isEmpty() || !rival.accepts(animal))
            {
                continue;
            }
            final AABB rivalBounds = bounds(rival.hut());
            if (!rivalBounds.intersects(target))
            {
                continue;
            }
            // A manually protected or unsupported worker keeps its whole normal search area.
            if (review.managed().get(rival.hut().getID()) != rival || !qualified(rival, colony, level)
                  || contains(rivalBounds, target) && priority.compare(rival, pen) < 0)
            {
                return false;
            }
        }
        return true;
    }

    private static boolean contains(final AABB outer, final AABB inner)
    {
        return inner.minX >= outer.minX && inner.maxX <= outer.maxX && inner.minY >= outer.minY
          && inner.maxY <= outer.maxY && inner.minZ >= outer.minZ && inner.maxZ <= outer.maxZ;
    }

    public static Action claim(final AbstractEntityAIHerder<?, ?> ai, final List<? extends Animal> animals)
    {
        final Pen pen = managedPen(ai);
        if (pen == null || animals.isEmpty() || animals.stream().anyMatch(animal -> !owns(pen, animal)))
        {
            return null;
        }
        final IColony colony = pen.hut().getColony();
        final ServerLevel level = (ServerLevel) colony.getWorld();
        if (!CooperationDirector.canSchedule(colony, level))
        {
            return null;
        }
        final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
        final UUID worker = pen.citizen().getUUID();
        final String id = TASK_PREFIX + worker;
        final Set<String> claims = animals.stream().map(animal -> "colony-animal/" + animal.getUUID()).collect(Collectors.toSet());
        ledger.forget(id);
        if (!ledger.offer(id, "husbandry/" + pen.role().job().getSimpleName(), 25, claims, Set.of()))
        {
            return null;
        }
        final long now = level.getGameTime();
        final var lease = ledger.acquire(id, worker, now, ACTION_LEASE,
          AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS), AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS));
        if (lease == null)
        {
            ledger.forget(id);
            return null;
        }
        return new Action(ledger, lease, now);
    }

    public static boolean feedReady(final Animal animal)
    {
        final var data = animal.getPersistentData();
        return !data.contains(LAST_FED) || animal.level().getGameTime() - data.getLong(LAST_FED) > FEED_COOLDOWN;
    }

    public static void recordFeed(final Animal animal)
    {
        animal.getPersistentData().putLong(LAST_FED, animal.level().getGameTime());
    }

    static List<String> status(final IColony colony)
    {
        if (!enabled(colony))
        {
            return List.of();
        }
        final var review = REVIEWS.getOrDefault(ColonyAutopilot.colonyKey(colony), Review.EMPTY);
        if (review.managed().isEmpty())
        {
            return List.of("Animal husbandry · waiting for two staffed native pens for the same animals");
        }
        final List<String> lines = new ArrayList<>();
        lines.add("Animal husbandry · " + review.managed().size() + " native pens with exclusive animal selection");
        review.managed().values().stream().sorted(Comparator.comparing(pen -> pen.hut().getID())).limit(3)
          .forEach(pen -> lines.add("Animal husbandry · " + pen.citizen().getName() + " at " + pen.hut().getID().toShortString()));
        return List.copyOf(lines);
    }
}
