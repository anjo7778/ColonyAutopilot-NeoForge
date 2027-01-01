// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildingextensions.IBuildingExtension;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobFarmer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/** Coordinates native hut ownership and keeps each shared-hut Farmer on distinct owned fields. */
public final class NativeFarmTeams
{
    private static final int MAX_BUILDINGS = 640;
    private static final int MAX_FIELDS = 192;
    private static final int FIELD_REACH_SQUARED = 48 * 48;
    private static final long ASSIGNMENT_LEASE = 40;
    private static final Map<ColonyId, Review> REVIEWS = new HashMap<>();
    private static final ThreadLocal<FieldSelection> SELECTION = new ThreadLocal<>();

    private record Review(long checked, int nextField, Set<BuildingExtensionsModule> managed,
                          Map<BlockPos, Integer> operating, Map<UUID, Assignment> fields, List<String> lines) {}

    private record Worker(IBuilding hut, BuildingFarmer.FarmerFieldsModule fields, ICitizenData citizen, int occupied) {}

    private record Plot(FarmField field, SiteSelector.Footprint footprint) {}

    private record Assignment(BlockPos hut, List<Plot> plots) {}

    private record FieldSelection(BuildingExtensionsModule module, List<IBuildingExtension> fields) {}

    public static <T> T selectFields(final BuildingExtensionsModule module, final List<IBuildingExtension> fields, final Supplier<T> nativeAction)
    {
        final var previous = SELECTION.get();
        SELECTION.set(new FieldSelection(module, fields));
        try { return nativeAction.get(); }
        finally
        {
            if (previous == null) { SELECTION.remove(); }
            else { SELECTION.set(previous); }
        }
    }

    public static List<IBuildingExtension> fieldChoices(final BuildingExtensionsModule module, final List<IBuildingExtension> owned)
    {
        final var scope = SELECTION.get();
        return scope == null || scope.module() != module ? owned : owned.stream().filter(scope.fields()::contains).toList();
    }

    public static boolean managesClaims(final IColony colony, final BuildingExtensionsModule module)
    {
        if (module.getClass() != BuildingFarmer.FarmerFieldsModule.class || module.assignManually() || !enabled(colony)
              || !(colony.getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        if (FarmTeamStaffing.enabled(colony) && module.getBuilding() instanceof BuildingFarmer farm
              && farm.getModule(BuildingModules.FARMER_CRAFT).getAssignedCitizen().size() > 1)
        {
            return true;
        }
        if (!CooperationDirector.canSchedule(colony, level)) { return false; }
        final Review review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        return review != null && review.managed().contains(module)
          && level.getGameTime() - review.checked() <= AutopilotConfig.get(colony, AutopilotConfig.COOP_REVIEW_TICKS) + 80L;
    }

    private static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.live(colony, AutopilotConfig.COOP_ENABLED) && AutopilotConfig.get(colony, AutopilotConfig.COOP_FARMS);
    }

    void clear()
    {
        REVIEWS.clear();
    }

    void retain(final Set<ColonyId> live)
    {
        REVIEWS.keySet().retainAll(live);
    }

    void review(final IColony colony)
    {
        final ColonyId key = ColonyAutopilot.colonyKey(colony);
        if (!enabled(colony) || !(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            REVIEWS.remove(key);
            return;
        }
        final long now = level.getGameTime();
        final Collection<IBuilding> buildings = colony.getServerBuildingManager().getBuildings().values();
        final boolean sameHut = FarmTeamStaffing.enabled(colony);
        if (buildings.size() > MAX_BUILDINGS || !sameHut && AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS) < 2)
        {
            REVIEWS.put(key, new Review(now, 0, Set.of(), Map.of(), Map.of(), List.of("Farm teams · cooperation is at its review limit")));
            return;
        }
        final var farms = buildings.stream().filter(hut -> hut.getClass() == BuildingFarmer.class).map(BuildingFarmer.class::cast)
          .filter(hut -> hut.getBuildingLevel() > 0 && !hut.isDeconstructed() && level.isLoaded(hut.getID()))
          .sorted(Comparator.comparing(BuildingFarmer::getID)).toList();
        final List<Worker> workers = new ArrayList<>();
        for (final var hut : farms)
        {
            final var module = hut.getModule(BuildingModules.FARMER_FIELDS);
            final var citizens = hut.getModule(BuildingModules.FARMER_CRAFT).getAssignedCitizen();
            if (module == null || module.assignManually() || !sameHut && citizens.size() != 1) { continue; }
            citizens.stream().filter(citizen -> availableWorker(colony, hut, citizen) && equipped(hut, citizen)
                && !WorkforceDirector.protectedEmployment(colony, citizen))
              .sorted(Comparator.comparingInt(ICitizenData::getId)).limit(sameHut ? FarmTeamStaffing.workingLimit(hut) : 1)
              .forEach(citizen -> workers.add(new Worker(hut, module, citizen, module.getOwnedExtensions().size())));
        }
        if (workers.size() < 2 && !sameHut)
        {
            REVIEWS.put(key, new Review(now, 0, Set.of(), Map.of(), Map.of(), List.of("Farm teams · waiting for two equipped Farmers at separate automatic huts")));
            return;
        }

        final var registered = colony.getServerBuildingManager().getBuildingExtensions(FarmField.class::isInstance);
        if (registered.size() > MAX_FIELDS)
        {
            final String reason = sameHut ? "Farm teams · shared-hut allocation waits above the field review limit"
              : "Farm teams · native field allocation is active above the review size limit";
            REVIEWS.put(key, new Review(now, 0, Set.of(), Map.of(), Map.of(), List.of(reason)));
            return;
        }
        final List<Plot> plots = registered.stream().map(FarmField.class::cast).map(field -> new Plot(field, footprint(field))).toList();
        final var obstacles = new ArrayList<>(ProtectedZones.footprintsFor(colony));
        buildings.forEach(building -> obstacles.add(SiteSelector.boxOf(building)));
        final var details = new ArrayList<String>();
        final var occupied = new HashMap<BlockPos, Integer>();
        workers.forEach(worker -> occupied.put(worker.hut().getID(), worker.occupied()));
        final Set<UUID> assigned = new java.util.HashSet<>();
        final int budget = AutopilotConfig.get(colony, AutopilotConfig.COOP_TASK_BUDGET);
        final int teamSize = AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS);
        final List<Plot> candidates = plots.stream().filter(candidate -> !candidate.field().isTaken() && !candidate.field().getSeed().isEmpty())
          .sorted(Comparator.<Plot, Boolean>comparing(candidate -> candidate.field().getFieldStage() != FarmField.Stage.PLANTED)
            .thenComparing(candidate -> candidate.field().getPosition())).toList();
        final Review previous = REVIEWS.get(key);
        final int start = previous == null || candidates.isEmpty() ? 0 : previous.nextField() % candidates.size();
        int evaluated = 0;
        int waiting = 0;
        while (evaluated < Math.min(budget, candidates.size()) && assigned.size() < teamSize && CooperationDirector.canSchedule(colony, level))
        {
            final Plot plot = candidates.get((start + evaluated++) % candidates.size());
            TickBudget.spend(1);
            if (!ready(colony, level, plot, plots, obstacles))
            {
                waiting++;
                continue;
            }
            final Worker recipient = workers.stream().filter(worker -> !assigned.contains(worker.citizen().getUUID())
                && !worker.fields().assignManually() && plot.field().getPosition().distSqr(worker.hut().getID()) <= FIELD_REACH_SQUARED
                && occupied.get(worker.hut().getID()) < worker.hut().getBuildingLevel())
              .min(Comparator.comparingInt((Worker worker) -> occupied.get(worker.hut().getID()))
                .thenComparingDouble(worker -> plot.field().getPosition().distSqr(worker.hut().getID()))
                .thenComparing(worker -> worker.hut().getID())).orElse(null);
            if (recipient == null)
            {
                waiting++;
                continue;
            }
            if (assign(colony, level, recipient, plot.field(), now, teamSize))
            {
                assigned.add(recipient.citizen().getUUID());
                occupied.merge(recipient.hut().getID(), 1, Integer::sum);
                if (details.size() < 3)
                {
                    details.add("Farm field " + plot.field().getPosition().toShortString() + " allocated to " + recipient.citizen().getName());
                }
            }
        }
        final int owned = occupied.values().stream().mapToInt(Integer::intValue).sum();
        details.addFirst("Farm teams · " + workers.size() + " native Farmers, " + owned + " existing fields, " + assigned.size()
          + " assigned this pass, " + waiting + " held for location, capacity or preparation");
        workers.stream().filter(worker -> worker.fields().getCurrentExtension() instanceof FarmField).limit(3)
          .forEach(worker -> details.add(worker.citizen().getName() + " · native field at " + worker.fields().getCurrentExtension().getPosition().toShortString()));
        final Set<BuildingExtensionsModule> managed = new java.util.HashSet<>();
        workers.forEach(worker -> managed.add(worker.fields()));
        final Map<BlockPos, Integer> operating = new HashMap<>();
        final Map<UUID, Assignment> fields = new HashMap<>();
        if (sameHut)
        {
            partition(colony, level, farms, plots, obstacles, operating, fields, details);
        }
        REVIEWS.put(key, new Review(now, evaluated == candidates.size() ? 0 : start + evaluated, Set.copyOf(managed),
          Map.copyOf(operating), Map.copyOf(fields), List.copyOf(details)));
    }

    private static void partition(final IColony colony, final ServerLevel level, final List<BuildingFarmer> farms, final List<Plot> plots,
      final List<SiteSelector.Footprint> obstacles, final Map<BlockPos, Integer> operating, final Map<UUID, Assignment> assignments,
      final List<String> details)
    {
        final Map<BlockPos, List<Plot>> owned = new HashMap<>();
        for (final Plot plot : plots)
        {
            if (!CooperationDirector.canSchedule(colony, level)) { return; }
            if (!plot.field().isTaken() || plot.field().getBuildingId() == null) { continue; }
            TickBudget.spend(1);
            if (ready(colony, level, plot, plots, obstacles))
            {
                owned.computeIfAbsent(plot.field().getBuildingId(), ignored -> new ArrayList<>()).add(plot);
            }
        }
        for (final var hut : farms)
        {
            final var available = owned.getOrDefault(hut.getID(), List.of()).stream()
              .filter(plot -> plot.field().getPosition().distSqr(hut.getID()) <= FIELD_REACH_SQUARED)
              .sorted(Comparator.comparing(plot -> plot.field().getPosition())).limit(hut.getBuildingLevel()).toList();
            operating.put(hut.getID(), available.size());
            final var module = hut.getModule(BuildingModules.FARMER_FIELDS);
            final var citizens = hut.getModule(BuildingModules.FARMER_CRAFT).getAssignedCitizen();
            if (module == null || module.assignManually() || citizens.size() < 2 || available.isEmpty()) { continue; }
            final var working = citizens.stream().filter(worker -> availableWorker(colony, hut, worker))
              .sorted(Comparator.comparingInt(ICitizenData::getId)).limit(FarmTeamStaffing.workingLimit(hut)).toList();
            final int count = Math.min(working.size(), available.size());
            for (int seat = 0; seat < count; seat++)
            {
                final var fields = new ArrayList<Plot>();
                for (int plot = seat; plot < available.size(); plot += count) { fields.add(available.get(plot)); }
                final var worker = working.get(seat);
                assignments.put(worker.getUUID(), new Assignment(hut.getID(), List.copyOf(fields)));
                if (details.size() < 8)
                {
                    details.add(worker.getName() + " · farm fields " + fields.stream().map(plot -> plot.field().getPosition().toShortString())
                      .collect(java.util.stream.Collectors.joining(" / ")) + (equipped(hut, worker) ? "" : " · waiting for a usable hoe"));
                }
            }
        }
    }

    private static boolean availableWorker(final IColony colony, final IBuilding hut, final ICitizenData worker)
    {
        return worker.getJob() instanceof JobFarmer && worker.getColony() == colony && worker.getWorkBuilding() == hut && !worker.isPaused()
          && worker.getSaturation() >= 6 && worker.getEntity().filter(entity -> entity.isAlive()).isPresent()
          && (worker.getCitizenDiseaseHandler() == null || !worker.getCitizenDiseaseHandler().isSick());
    }

    public static boolean equipped(final BuildingFarmer hut, final ICitizenData worker)
    {
        return GatheringSources.hasEquipment(worker.getInventory(), ModEquipmentTypes.hoe.get(), hut.getMaxEquipmentLevel());
    }

    private static Review current(final BuildingFarmer hut)
    {
        final var colony = hut.getColony();
        final var review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        return review != null && colony.getWorld() instanceof ServerLevel level
          && level.getGameTime() - review.checked() <= AutopilotConfig.get(colony, AutopilotConfig.COOP_REVIEW_TICKS) + 80L ? review : null;
    }

    public static int operatingFields(final BuildingFarmer hut)
    {
        final var review = current(hut);
        return review == null ? 0 : review.operating().getOrDefault(hut.getID(), 0);
    }

    public static List<FarmField> fieldsFor(final BuildingFarmer hut, final ICitizenData worker)
    {
        final var colony = hut.getColony();
        if (!(colony.getWorld() instanceof ServerLevel level) || worker.getWorkBuilding() != hut || worker.isPaused()
              || worker.getSaturation() < 6 || worker.getCitizenDiseaseHandler() != null && worker.getCitizenDiseaseHandler().isSick()
              || hut.isDeconstructed() || !level.isLoaded(hut.getID())) { return List.of(); }
        final var review = current(hut);
        final var assignment = review == null ? null : review.fields().get(worker.getUUID());
        if (assignment == null || !assignment.hut().equals(hut.getID())) { return List.of(); }
        final var zones = ProtectedZones.footprintsFor(colony);
        final var registry = colony.getServerBuildingManager();
        return assignment.plots().stream().filter(plot -> hut.getID().equals(plot.field().getBuildingId()) && !plot.field().getSeed().isEmpty()
          && registry.getMatchingBuildingExtension(plot.field().getId()) == plot.field() && level.isLoaded(plot.field().getPosition())
          && plot.field().isValidPlacement(colony)
          && plot.footprint().equals(footprint(plot.field())) && loaded(level, plot.footprint())
          && insideColony(colony, level, plot.field().getPosition().getY(), plot.footprint())
          && zones.stream().noneMatch(zone -> intersects(plot.footprint(), zone)))
          .map(Plot::field).toList();
    }

    private static boolean ready(final IColony colony, final ServerLevel level, final Plot plot, final List<Plot> fields,
      final List<SiteSelector.Footprint> obstacles)
    {
        final BlockPos center = plot.field().getPosition();
        final SiteSelector.Footprint area = plot.footprint();
        if (plot.field().getSeed().isEmpty() || !level.isLoaded(center) || !plot.field().isValidPlacement(colony)
              || obstacles.stream().anyMatch(box -> intersects(area, box))
              || fields.stream().anyMatch(other -> other != plot && intersects(area, other.footprint())))
        {
            return false;
        }
        return loaded(level, area) && insideColony(colony, level, center.getY(), area);
    }

    static boolean observableCommissioningField(final BuildingFarmer hut, final ServerLevel level, final FarmField field)
    {
        return hut.getID().equals(field.getBuildingId()) && suitableFieldFootprint(hut,level,field);
    }

    static boolean suitableFieldFootprint(final BuildingFarmer hut, final ServerLevel level, final FarmField field)
    {
        final var colony = hut.getColony();
        final var area = footprint(field);
        final var center = field.getPosition();
        return !field.getSeed().isEmpty()
          && Math.max(area.maxX() - area.minX(), area.maxZ() - area.minZ()) <= 64
          && level.isLoaded(center) && loaded(level, area) && insideColony(colony, level, center.getY(), area)
          && field.isValidPlacement(colony) && ProtectedZones.footprintsFor(colony).stream().noneMatch(zone -> intersects(area, zone));
    }

    private static boolean insideColony(final IColony colony, final ServerLevel level, final int y, final SiteSelector.Footprint area)
    {
        final var colonies = IColonyManager.getInstance();
        return colonies.getColonyByPosFromWorld(level, new BlockPos(area.minX(), y, area.minZ())) == colony
          && colonies.getColonyByPosFromWorld(level, new BlockPos(area.minX(), y, area.maxZ())) == colony
          && colonies.getColonyByPosFromWorld(level, new BlockPos(area.maxX(), y, area.minZ())) == colony
          && colonies.getColonyByPosFromWorld(level, new BlockPos(area.maxX(), y, area.maxZ())) == colony;
    }

    private static boolean loaded(final ServerLevel level, final SiteSelector.Footprint area)
    {
        for (int x = area.minX() >> 4; x <= area.maxX() >> 4; x++)
        {
            for (int z = area.minZ() >> 4; z <= area.maxZ() >> 4; z++)
            {
                if (!level.getChunkSource().hasChunk(x, z))
                {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean assign(final IColony colony, final ServerLevel level, final Worker worker, final FarmField field,
      final long now, final int teamSize)
    {
        final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
        final String id = "farm-field:" + field.getPosition().asLong();
        final UUID owner = worker.citizen().getUUID();
        if (!ledger.offer(id, "farms", 30, Set.of(id), Set.of()))
        {
            return false;
        }
        final var lease = ledger.acquire(id, owner, now, ASSIGNMENT_LEASE, AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS), teamSize);
        if (lease == null)
        {
            ledger.forget(id);
            return false;
        }
        try
        {
            if (!field.isTaken() && worker.fields().assignExtension(field) && worker.hut().getID().equals(field.getBuildingId()))
            {
                ledger.complete(lease, now, true);
                return true;
            }
            return false;
        }
        finally
        {
            ledger.release(lease);
            ledger.forget(id);
        }
    }

    static SiteSelector.Footprint footprint(final FarmField field)
    {
        final BlockPos pos = field.getPosition();
        return new SiteSelector.Footprint(pos.getX() - field.getRadius(Direction.WEST), pos.getZ() - field.getRadius(Direction.NORTH),
          pos.getX() + field.getRadius(Direction.EAST), pos.getZ() + field.getRadius(Direction.SOUTH));
    }

    private static boolean intersects(final SiteSelector.Footprint first, final SiteSelector.Footprint second)
    {
        return first.intersects(second.minX(), second.minZ(), second.maxX(), second.maxZ());
    }

    List<String> status(final IColony colony)
    {
        if (!enabled(colony))
        {
            return List.of();
        }
        final Review review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        return review == null ? List.of("Farm teams · awaiting the first field review") : review.lines();
    }
}
