// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.backwards.colonyautopilot.mixin.WorkerHiringAccessor;
import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IVisitorData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.managers.interfaces.ICitizenManager;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingRemovedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenAddedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenDiedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenJobChangedModEvent;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.TavernLivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkAtHomeBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.util.BuildingUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class WorkforceDirector
{
    private static final int MAX_BUILDINGS = 640;
    private static final int MAX_CITIZENS = 512;
    private static final int MAX_HIRES = 4;
    private static final int WAKE_TICKS = 20;
    private static final int EXTRA_WORKER_SKILL = 3;
    private static final long DAY = 24000L;
    private final ColonyRota rota = new ColonyRota();
    private final Map<ColonyId, Long> nextReviews = new HashMap<>();
    private final Map<ColonyId, Long> lastReviews = new HashMap<>();
    private final Map<ColonyId, List<String>> reports = new HashMap<>();
    private final Map<ColonyId, StrategicForecast.Workforce> strategyForecasts = new HashMap<>();
    private final CareerDirector careers;
    private final HousingDirector housing;
    private final GrowthDirector growth;
    private final ColonyEconomy economy;
    private int cadence;

    private record Vacancy(IBuilding building, WorkerBuildingModule module, int priority)
    {
        boolean essential()
        {
            return priority >= 60;
        }

        boolean additional()
        {
            return !module.getAssignedCitizen().isEmpty();
        }
    }

    private record Candidate(ICitizenData citizen, int score) {}

    private static final class CommuteBudget
    {
        private int routes;

        private CommuteBudget(final IColony colony)
        {
            routes = AutopilotConfig.get(colony, AutopilotConfig.HOUSING_ENABLED)
              ? Math.min(12, AutopilotConfig.get(colony, AutopilotConfig.HOUSING_ROUTE_CHECKS)) : 0;
        }

        private int adjust(final ServerLevel level, final ICitizenData citizen, final BlockPos work)
        {
            if (routes == 0 || citizen.getHomeBuilding() == null) { return 0; }
            final var home = citizen.getHomeBuilding();
            if (!level.isLoaded(home.getID()) || home.getBuildingLevel() < 1 || UpgradeDirector.tornDown(home))
            {
                return 0;
            }
            routes--;
            final int estimate = commute(citizen, work);
            final int actual = HousingCommutes.route(level, home.getID(), work).orElse(estimate);
            return Math.clamp(estimate, 0, 160) / 4 - Math.clamp(actual, 0, 160) / 4;
        }
    }

    WorkforceDirector(final CareerDirector careers, final HousingDirector housing, final GrowthDirector growth, final ColonyEconomy economy)
    {
        this.careers = careers;
        this.housing = housing;
        this.growth = growth;
        this.economy = economy;
    }

    public static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.live(colony, AutopilotConfig.SMART_WORKFORCE);
    }

    public static ICitizenData nativeCandidate(final ICitizenManager census, final WorkerBuildingModule module, final IColony colony)
    {
        if(reserveFoundingAdult(census,module,colony)){return null;}
        final boolean managedLibrary = module.getJobEntry() != null
          && ModJobs.STUDENT_ID.equals(module.getJobEntry().getKey())
          && AutopilotConfig.live(colony, AutopilotConfig.EDUCATION);
        return managedLibrary || manages(colony, module) || BuilderCrewPolicy.optionalHire(module) || FarmTeamStaffing.optionalHire(module)
          || ForesterTeamStaffing.optionalHire(module) || MineTeamStaffing.optionalHire(module) || StoneSmelteryTeamStaffing.optionalHire(module)
          || CourierTeamStaffing.optionalHire(module) || HandcraftTeamStaffing.optionalHire(module) || DiningTeamStaffing.optionalHire(module)
          || MetalSmelteryTeamStaffing.optionalHire(module)
          ? null : automaticCandidate(colony, module);
    }

    /** Native fallback hiring still consults the one military owner when Smart Workforce is off. */
    static ICitizenData automaticCandidate(final IColony colony, final WorkerBuildingModule module)
    {
        if (!ProviderMilitary.authoritative(colony)) { return colony.getCitizenManager().getJoblessCitizen(); }
        final var residents = colony.getCitizenManager().getCitizens();
        if (residents.size() > MAX_CITIZENS) { return null; }
        return residents.stream().filter(citizen -> availableAdult(colony, citizen))
          .filter(citizen -> assignmentAllowed(citizen, module)).findFirst().orElse(null);
    }

    /** Call again immediately before assigning; a cached planning observation cannot grant a job. */
    static boolean assignmentAllowed(final ICitizenData citizen, final WorkerBuildingModule module)
    {
        return citizen != null && module != null && ProviderMilitary.changeHold(citizen, MilitaryApi.CitizenOperation.STAFF,
          module.getJobEntry() == null ? null : module.getJobEntry().getKey(), module.getBuilding().getID()) == null;
    }

    static boolean reserveFoundingAdult(final ICitizenManager census,final WorkerBuildingModule module,final IColony colony)
    {
        if(!(module.getBuilding() instanceof com.minecolonies.core.colony.buildings.AbstractBuildingGuards)
            || !AutopilotConfig.hutProcurement(colony) || !AutopilotConfig.live(colony,AutopilotConfig.GROWTH_ENABLED)
            || GovernorSettings.mode(colony)!=GovernorSettings.Mode.AUTO
            || !GovernorSettings.permits(colony,StrategicPolicy.Category.EMPLOYMENT)
            || EmergencyDirector.active(colony,EmergencyDirector.Kind.DEFENSE)
            || !HutRecipeProcurement.withoutWarehouse(colony)){return false;}
        var hall=colony.getServerBuildingManager().getTownHall();
        int reserve=AutopilotConfig.get(colony,AutopilotConfig.WORKFORCE_RESERVE);
        if(hall==null || hall.getBuildingLevel()>0 || reserve==0){return false;}
        var foundingSites=colony.getWorkManager().getWorkOrdersOfType(com.minecolonies.core.colony.workorders.WorkOrderBuilding.class)
            .stream().limit(64).filter(order->order.getTargetLevel()==1)
            .map(order->order.getLocation()).collect(java.util.stream.Collectors.toSet());
        long essentialVacancies=colony.getServerBuildingManager().getBuildings().values().stream().limit(64)
            .filter(hut->hut.getBuildingLevel()>0 || foundingSites.contains(hut.getID())
                && StrategicGovernor.managedPlacement(colony,hut.getID(),ColonyPlanning.id(hut.getBuildingType().getBuildingBlock())))
            .flatMap(hut->hut.getModules(WorkerBuildingModule.class).stream())
            .filter(seat->seat.getAssignedCitizen().isEmpty() && seat.getJobEntry()!=null
                && rolePriority(seat.getJobEntry().getKey().getPath())>=60
                && foundingSeatMayAutoHire(colony,seat))
            .count();
        // Only intercept native automatic recruitment. Existing and manual guard
        // assignments are untouched; the normal reserve setting remains authoritative.
        return census.getCitizens().stream().filter(c->!c.isChild() && !c.isPaused() && c.getJob()==null
            && ProviderMilitary.changeHold(c,MilitaryApi.CitizenOperation.STAFF,null,null)==null)
            .limit(reserve+essentialVacancies+1L).count()<=reserve+essentialVacancies;
    }

    private static boolean foundingSeatMayAutoHire(final IColony colony,final WorkerBuildingModule seat)
    {
        if(seat.getBuilding().getBuildingLevel()>0){return BuildingUtils.canAutoHire(seat.getBuilding(),seat.getHiringMode(),seat.getJobEntry());}
        // Future seats cannot yet pass native canAssignCitizens. Retain the native
        // hiring preference and dimension/job rules without assigning anyone early.
        var mode=seat.getHiringMode();
        return !DashboardSiteSettings.protectedBuilding(colony,seat.getBuilding().getID())
            && (mode==com.minecolonies.api.colony.buildings.HiringMode.AUTO
                || mode==com.minecolonies.api.colony.buildings.HiringMode.DEFAULT
                    && colony.getSettings().getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall.AUTO_HIRING_MODE).getValue())
            && BuildingUtils.getAllowedJobs(colony.getWorld(),seat.getBuilding().getPosition()).test(seat.getJobEntry());
    }

    public static boolean manages(final IColony colony, final WorkerBuildingModule module)
    {
        return module != null && managed(module)
          && (module.getAssignedCitizen().isEmpty() && emergencyVacancy(colony, module)
            || enabled(colony) && (module.getAssignedCitizen().isEmpty()
              || AutopilotConfig.get(colony, AutopilotConfig.ADDITIONAL_WORKERS) > 0 && NativeMultiWorker.isSupported(module.getBuilding(), module)));
    }

    private static boolean emergencyVacancy(final IColony colony, final WorkerBuildingModule module)
    {
        return EmergencyDirector.staffingBoost(colony, module.getJobEntry().getKey().getPath()) > 0;
    }

    private static boolean managed(final WorkerBuildingModule module)
    {
        return !(module instanceof WorkAtHomeBuildingModule) && module.getJobEntry() != null
          && managesCivilianJob(module.getJobEntry().getKey())
          && !(module.getBuilding() instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingLibrary)
          && !(module.getBuilding() instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingSchool);
    }

    static boolean managesCivilianJob(final ResourceLocation id)
    {
        // Some addons register into the MineColonies namespace, including the Mage guard.
        return id != null && "minecolonies".equals(id.getNamespace()) && switch (id.getPath())
        {
            case "builder", "deliveryman", "miner", "lumberjack", "farmer", "fisherman", "baker", "cook", "shepherd", "cowboy",
              "swineherder", "chickenherder", "smelter", "composter", "sawmill", "blacksmith", "stonemason", "stonesmeltery",
              "crusher", "sifter", "florist", "enchanter", "researcher", "healer", "glassblower", "dyer", "fletcher", "mechanic",
              "planter", "rabbitherder", "concretemixer", "beekeeper", "netherworker", "quarrier", "alchemist", "chef", "stablemaster" -> true;
            default -> false;
        };
    }

    void subscribeToMineColonies()
    {
        final var events = IMinecoloniesAPI.getInstance().getEventBus();
        events.subscribe(BuildingConstructionModEvent.class, event -> wake(event.getColony()));
        events.subscribe(BuildingRemovedModEvent.class, event -> wake(event.getColony()));
        events.subscribe(CitizenJobChangedModEvent.class, event -> wake(event.getColony()));
        events.subscribe(CitizenDiedModEvent.class, event -> wake(event.getColony()));
        events.subscribe(CitizenAddedModEvent.class, event -> {
            final IColony colony = event.getColony();
            if (colony.getWorld() instanceof ServerLevel level && event.getCitizen() instanceof ICitizenData citizen
                  && event.getSource() != CitizenAddedModEvent.CitizenAddedSource.RESURRECTED)
            {
                WorkforceAssignments.get(level).forget(colony.getID(), citizen.getUUID());
                housing.forgetCitizen(colony, citizen.getId());
            }
            wake(colony);
        });
        events.subscribe(ColonyDeletedModEvent.class, event -> {
            final IColony colony = event.getColony();
            if (colony != null && colony.getWorld() instanceof ServerLevel level)
            {
                WorkforceAssignments.get(level).forget(colony.getID());
            }
        });
    }

    private void wake(final IColony colony)
    {
        if (colony != null && colony.getWorld() instanceof ServerLevel level)
        {
            final var id = ColonyAutopilot.colonyKey(colony);
            nextReviews.computeIfPresent(id, (key, time) -> Math.min(time, lastReviews.getOrDefault(key, 0L) + WAKE_TICKS));
            rota.add(level.getServer(), colony);
        }
    }

    @SubscribeEvent
    public void start(final ServerStartedEvent event)
    {
        reports.clear();
        strategyForecasts.clear();
        nextReviews.clear();
        lastReviews.clear();
        careers.clear();
        cadence = 0;
    }

    @SubscribeEvent
    public void tick(final ServerTickEvent.Post event)
    {
        if (!AutopilotConfig.masterOn())
        {
            return;
        }
        if (++cadence >= 100)
        {
            cadence = 0;
            final var live = rota.fill(event.getServer());
            reports.keySet().retainAll(live);
            strategyForecasts.keySet().retainAll(live);
            nextReviews.keySet().retainAll(live);
            lastReviews.keySet().retainAll(live);
            careers.retain(live);
        }
        final IColony colony = rota.next(event.getServer());
        if (colony != null && colony.getWorld() instanceof ServerLevel level && level.isLoaded(colony.getCenter()))
        {
            final var id = ColonyAutopilot.colonyKey(colony);
            final long now = level.getGameTime();
            if (now >= nextReviews.getOrDefault(id, 0L))
            {
                lastReviews.put(id, now);
                nextReviews.put(id, now + AutopilotConfig.get(colony, AutopilotConfig.WORKFORCE_REVIEW_TICKS));
                try (var trace = ColonyJobTrace.begin("workforce and education"))
                {
                    review(colony, level, now);
                }
                catch (final RuntimeException failure)
                {
                    ColonyAutopilot.LOGGER.warn("Workforce review failed for colony {}", colony.getName(), failure);
                }
            }
        }
    }

    void review(final IColony colony, final ServerLevel level, final long now)
    {
        final boolean workforce = enabled(colony);
        final boolean emergency = EmergencyDirector.enabled(colony);
        int spare = 0;
        final boolean allowed = GovernorSettings.permits(colony, StrategicPolicy.Category.EMPLOYMENT);
        final boolean forecast = GovernorSettings.enabled(colony);
        if (forecast || allowed && (workforce || emergency || AutopilotConfig.get(colony, AutopilotConfig.EDUCATION)))
        {
            spare = staff(colony, level, now, workforce, emergency, allowed, forecast, AutopilotConfig.get(colony, AutopilotConfig.WORKFORCE_RESERVE));
        }
        careers.update(colony, spare);
        try (var trace = ColonyJobTrace.begin("housing and commute"))
        {
            housing.update(colony);
        }
    }

    StrategicForecast.Workforce strategyForecast(final IColony colony)
    {
        return strategyForecasts.get(ColonyAutopilot.colonyKey(colony));
    }

    com.backwards.colonyautopilot.api.AddonApi.Result addonWorkforce(final IColony colony,
      final com.backwards.colonyautopilot.api.AddonApi.Workforce target, final com.backwards.colonyautopilot.api.AddonApi.Region region, final boolean dispatch)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.UNKNOWN, "Colony world unavailable");
        }
        final boolean staff = target.use() == com.backwards.colonyautopilot.api.AddonApi.WorkforceUse.STAFF;
        final boolean train = target.use() == com.backwards.colonyautopilot.api.AddonApi.WorkforceUse.TRAIN;
        final var saved = WorkforceAssignments.get(level);
        final var residents = colony.getCitizenManager().getCitizens().stream().limit(MAX_CITIZENS).toList();
        final var idle = residents.stream().filter(citizen -> availableAdult(citizen, saved, colony.getID())).toList();
        final List<Vacancy> options = new ArrayList<>();
        int assigned = 0;
        for (final var building : colony.getServerBuildingManager().getBuildings().values().stream().limit(MAX_BUILDINGS).toList())
        {
            if (!AddonRuntime.inside(region, building.getID()) || target.workplace() != null && !target.workplace().equals(building.getID())
                  || building.getBuildingLevel() < 1 || !level.isLoaded(building.getID()) || UpgradeDirector.tornDown(building)) { continue; }
            for (final var module : building.getModules(WorkerBuildingModule.class))
            {
                if (module.getJobEntry() != null && target.job().equals(module.getJobEntry().getKey()))
                {
                    assigned += module.getAssignedCitizen().size();
                    if (!(module instanceof WorkAtHomeBuildingModule) && (managed(module)
                          || com.backwards.colonyautopilot.api.internal.AddonRegistry.supportedJob(target.job()))
                          && !DashboardSiteSettings.protectedBuilding(colony, building.getID()) && canHire(colony, building, module)
                          && (module.getAssignedCitizen().isEmpty() || NativeMultiWorker.canFillAdditional(building, module,
                            AutopilotConfig.get(colony, AutopilotConfig.ADDITIONAL_WORKERS), region)))
                    {
                        final boolean extraCourier = !module.getAssignedCitizen().isEmpty() && CourierTeamStaffing.supported(building, module);
                        options.add(new Vacancy(building, module, extraCourier ? 30 : rolePriority(target.job().getPath())));
                    }
                }
            }
        }
        final var measured = java.util.Map.of("assigned", (long) assigned, "eligibleIdle", (long) idle.size());
        if (train)
        {
            final var training = careers.addonTraining(colony, target.job(), region, target.workplace(), target.count(), dispatch);
            final long trainees = training.matched();
            return new com.backwards.colonyautopilot.api.AddonApi.Result(trainees >= target.count()
              ? com.backwards.colonyautopilot.api.AddonApi.State.COMPLETED : !dispatch && training.ready()
                ? com.backwards.colonyautopilot.api.AddonApi.State.ACCEPTED : com.backwards.colonyautopilot.api.AddonApi.State.BLOCKED,
              "Native mentorship has " + trainees + " matching trainees. Existing placements and mentor eligibility take precedence.", java.util.Map.of("assigned", trainees));
        }
        if (assigned >= target.count())
        {
            return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.COMPLETED, "Native staffing target met", measured);
        }
        if (!enabled(colony) || options.isEmpty() || !staff && !AutopilotConfig.get(colony, AutopilotConfig.JOB_REASSIGNMENT))
        {
            return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.BLOCKED,
              "Smart Workforce, supported native job, research, vacancy or hiring policy blocks this request", measured);
        }
        if (!dispatch) { return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.ACCEPTED, "Ready for native staffing review", measured); }
        options.sort(Comparator.comparingInt(Vacancy::priority).reversed().thenComparing(vacancy -> vacancy.building().getID()));
        final int reserve = AutopilotConfig.get(colony, AutopilotConfig.WORKFORCE_RESERVE);
        final CommuteBudget commuteBudget = new CommuteBudget(colony);
        for (final var vacancy : options)
        {
            if (!staff)
            {
                if (vacancy.essential() && transfer(colony, saved, residents, vacancy, level.getGameTime())) { assigned++; break; }
                continue;
            }
            if (!vacancy.essential() && idle.size() <= reserve) { continue; }
            final var eligible = bestCandidate(idle, vacancy, level, commuteBudget);
            if (eligible != null && availableAdult(eligible, saved, colony.getID()) && assign(vacancy, eligible, region))
            {
                record(colony, saved, eligible, vacancy, level.getGameTime());
                assigned++;
                break;
            }
        }
        return new com.backwards.colonyautopilot.api.AddonApi.Result(assigned >= target.count() ? com.backwards.colonyautopilot.api.AddonApi.State.COMPLETED
          : com.backwards.colonyautopilot.api.AddonApi.State.BLOCKED, "Native staffing · " + assigned + "/" + target.count(), java.util.Map.of("assigned", (long) assigned));
    }

    private static boolean assign(final Vacancy vacancy, final ICitizenData citizen,
      final com.backwards.colonyautopilot.api.AddonApi.Region region)
    {
        if (!assignmentAllowed(citizen, vacancy.module())) { return false; }
        return vacancy.additional() && CourierTeamStaffing.supported(vacancy.building(), vacancy.module())
          ? CourierHiring.assign(vacancy.module(), citizen, region) : vacancy.module().assignCitizen(citizen);
    }

    private int staff(final IColony colony, final ServerLevel level, final long now, final boolean hire, final boolean emergency,
      final boolean allowed, final boolean forecast, final int reserve)
    {
        final List<ICitizenData> residents = colony.getCitizenManager().getCitizens().stream().limit(MAX_CITIZENS).toList();
        final var saved = WorkforceAssignments.get(level);
        final var idle = new ArrayList<>(residents.stream().filter(citizen -> availableAdult(citizen, saved, colony.getID())).toList());
        final List<Vacancy> vacancies = vacancies(colony, level);
        final List<String> details = new ArrayList<>();
        final CommuteBudget commuteBudget = new CommuteBudget(colony);
        int actions = 0;
        for (final Vacancy vacancy : allowed ? vacancies : List.<Vacancy>of())
        {
            if (actions >= MAX_HIRES)
            {
                break;
            }
            if (!hire && (!emergency || vacancy.additional() || !emergencyVacancy(colony, vacancy.module())))
            {
                continue;
            }
            if (vacancy.module().isFull() || !vacancy.essential() && idle.size() <= reserve)
            {
                continue;
            }
            final ICitizenData candidate = bestCandidate(idle, vacancy, level, commuteBudget);
            if (candidate != null && candidate.getJob() == null && candidate.getWorkBuilding() == null
                  && assign(vacancy, candidate, null))
            {
                record(colony, saved, candidate, vacancy, now);
                idle.remove(candidate);
                actions++;
                details.add("Assigned " + candidate.getName() + " to " + vacancy.building().getBuildingDisplayName());
            }
            else if (hire && candidate == null && vacancy.essential() && AutopilotConfig.get(colony, AutopilotConfig.JOB_REASSIGNMENT)
                  && transfer(colony, saved, residents, vacancy, now))
            {
                actions++;
            }
            else if (candidate == null && vacancy.additional() && details.size() < MAX_HIRES)
            {
                details.add("Staffing · additional " + vacancy.building().getBuildingDisplayName()
                  + " slot awaits an available adult at primary skill " + EXTRA_WORKER_SKILL);
            }
        }
        final int essential = (int) vacancies.stream().filter(Vacancy::essential).filter(vacancy -> vacancy.module().getAssignedCitizen().isEmpty()).count();
        if (hire || forecast)
        {
            final var existingHuts = colony.getServerBuildingManager().getBuildings().values().stream().limit(MAX_BUILDINGS)
              .map(building -> building.getBuildingType().getBuildingBlock()).collect(java.util.stream.Collectors.toSet());
            final int planned = (int) growth.planFor(colony).stream().limit(5).filter(step -> step.targetCount() > 0
              && !existingHuts.contains(step.hut())).count();
            if (forecast)
            {
                strategyForecasts.put(ColonyAutopilot.colonyKey(colony), new StrategicForecast.Workforce(essential, idle.size(), reserve, planned));
            }
            if (!hire)
            {
                return Math.max(0, idle.size() - essential - reserve);
            }
            final int unhoused = (int) residents.stream().filter(citizen -> citizen.getHomeBuilding() == null).count();
            final int hungry = (int) residents.stream().filter(citizen -> citizen.getSaturation() < 6).count();
            final int unwell = (int) residents.stream().filter(citizen -> !healthy(citizen)).count();
            final int idleAtWork = (int) residents.stream().filter(citizen -> citizen.getJob() != null && citizen.isIdleAtJob()).count();
            final int longCommutes = (int) residents.stream().filter(citizen -> citizen.getHomeBuilding() != null && citizen.getWorkBuilding() != null
              && commute(citizen, citizen.getWorkBuilding().getID()) > 80).count();
            details.addFirst("Workforce · " + essential + " essential vacancies, " + idle.size() + " eligible idle adults, reserve " + reserve
              + ", " + planned + " upcoming new hut types");
            details.add("Citizen wellbeing · " + unhoused + " without homes, " + hungry + " very hungry, " + unwell + " injured or ill, "
              + longCommutes + " long estimated commutes, " + idleAtWork + " idle at work");
            final int extraWorkers = AutopilotConfig.get(colony, AutopilotConfig.ADDITIONAL_WORKERS);
            if (extraWorkers > 0)
            {
                details.add("Additional staffing · up to " + extraWorkers + " managed extra workers within the University and enabled Builder and Farm team limits.");
                if (AutopilotConfig.get(colony, AutopilotConfig.COOP_AUTO_COURIER_TEAMS))
                {
                    details.add("Courier staffing · extra seats require an available Warehouse link and a separate stocked, reachable delivery while all linked Couriers are busy.");
                }
            }
            for (final var vacancy : vacancies.stream().filter(entry -> entry.module().getAssignedCitizen().isEmpty()).limit(3).toList())
            {
                details.add("Vacant · " + vacancy.building().getBuildingDisplayName() + " at " + vacancy.building().getID().toShortString());
            }
            final var uncovered = vacancies.stream().filter(Vacancy::essential)
              .filter(vacancy -> vacancy.module().getAssignedCitizen().isEmpty()).findFirst().orElse(null);
            if (uncovered != null && idle.isEmpty())
            {
                details.add(recruitmentOpportunity(colony, level, uncovered));
            }
            reports.put(ColonyAutopilot.colonyKey(colony), List.copyOf(details));
        }
        return Math.max(0, idle.size() - essential - reserve);
    }

    private String recruitmentOpportunity(final IColony colony, final ServerLevel level, final Vacancy vacancy)
    {
        final var census = colony.getCitizenManager();
        final var buildings = colony.getServerBuildingManager().getBuildings();
        if (census.getCurrentCitizenCount() >= Math.min(census.getMaxCitizens(), census.getPotentialMaxCitizens()) || buildings.size() > MAX_BUILDINGS
              || buildings.values().stream().filter(building -> building.getBuildingLevel() > 0 && level.isLoaded(building.getID())
                && !UpgradeDirector.tornDown(building) && !DashboardSiteSettings.protectedBuilding(colony, building.getID()))
                .flatMap(building -> building.getModules(LivingBuildingModule.class).stream())
                .noneMatch(module -> !(module instanceof TavernLivingBuildingModule) && !module.isFull()
                  && module.getBuilding().getModule(WorkAtHomeBuildingModule.class) == null
                  && HousingDirector.automatic(colony, module)))
        {
            return "Recruitment · the essential vacancy needs an available native Residence seat and population room";
        }
        final var prospects = colony.getVisitorManager().getCivilianDataMap().values().stream().limit(32)
          .filter(IVisitorData.class::isInstance).map(IVisitorData.class::cast)
          .filter(visitor -> !visitor.hasCustomTexture() && !visitor.isChild() && visitor.getRecruitCost() != null
            && !visitor.getRecruitCost().isEmpty() && visitor.getEntity().filter(entity -> entity.isAlive()).isPresent())
          .sorted(Comparator.comparingInt((IVisitorData visitor) -> fit(visitor, vacancy)).reversed().thenComparingInt(IVisitorData::getId))
          .toList();
        if (prospects.isEmpty())
        {
            return "Recruitment · no suitable loaded Tavern offer for " + vacancy.building().getBuildingDisplayName();
        }
        final var stock = economy.availableRecruitmentStock(colony);
        final var funded = prospects.stream().filter(visitor -> stock.getOrDefault(ColonyEconomy.key(visitor.getRecruitCost()), 0)
          >= visitor.getRecruitCost().getCount()).findFirst().orElse(null);
        final var offer = funded == null ? prospects.getFirst() : funded;
        final var cost = offer.getRecruitCost();
        return "Recruitment · " + offer.getName() + " fits " + vacancy.building().getBuildingDisplayName() + " for "
          + cost.getCount() + " " + cost.getHoverName().getString() + (funded == null ? ". Funding awaits verified stock." : ". Uncommitted stock covers the price.")
          + " Accept through the native Tavern interaction.";
    }

    private static List<Vacancy> vacancies(final IColony colony, final ServerLevel level)
    {
        final List<Vacancy> result = new ArrayList<>();
        for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values().stream().limit(MAX_BUILDINGS).toList())
        {
            if (building.getBuildingLevel() <= 0 || !level.isLoaded(building.getID()) || UpgradeDirector.tornDown(building))
            {
                continue;
            }
            for (final var module : building.getModules(WorkerBuildingModule.class))
            {
                if (!managed(module) || !canHire(colony, building, module) || !module.getAssignedCitizen().isEmpty()
                      && !NativeMultiWorker.canFillAdditional(building, module, AutopilotConfig.get(colony, AutopilotConfig.ADDITIONAL_WORKERS)))
                {
                    continue;
                }
                final var job = module.getJobEntry().getKey().getPath();
                final int essentialPriority = rolePriority(job) + EmergencyDirector.staffingBoost(colony, job);
                result.add(new Vacancy(building, module, module.getAssignedCitizen().isEmpty() ? essentialPriority : 30));
            }
        }
        final boolean foodResponse = StrategicGovernor.foodResponse(colony) && AdaptiveDevelopment.enabled(colony)
          && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
          && GovernorSettings.permits(colony, StrategicPolicy.Category.EMPLOYMENT)
          && !EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
          && !EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)
          && FoundingFood.provision(colony, level, colony.getServerBuildingManager().getTownHall()).transition();
        result.sort(Comparator.comparingInt((Vacancy v) -> FoundingProvision.hiringOrder(foodResponse,
          v.module().getJobEntry().getKey().getPath(), v.priority(), v.additional()))
          .reversed().thenComparing(entry -> entry.building().getID()));
        return result;
    }

    static boolean canHire(final IColony colony, final IBuilding building, final WorkerBuildingModule module)
    {
        if (!building.canAssignCitizens() || module.isFull() || !BuildingUtils.canAutoHire(building, module.getHiringMode(), module.getJobEntry()))
        {
            return false;
        }
        final var requires = ((WorkerHiringAccessor) module).colonyautopilot$getResearchRequirement();
        return requires == null || colony.getResearchManager().getResearchEffects().getEffectStrength(requires) > 0;
    }

    private static boolean eligible(final ICitizenData citizen, final WorkforceAssignments.Assignment assignment)
    {
        return !citizen.isChild() && !citizen.isPaused() && !assignment.protectedJob() && !CareerDirector.training(citizen)
          && citizen.getEntity().filter(entity -> entity.isAlive()).isPresent() && healthy(citizen) && citizen.getSaturation() >= 6
          && ProviderMilitary.changeHold(citizen, MilitaryApi.CitizenOperation.STAFF, null, null) == null;
    }

    static boolean availableAdult(final ICitizenData citizen, final WorkforceAssignments assignments, final int colony)
    {
        return citizen.getJob() == null && citizen.getWorkBuilding() == null && eligible(citizen, assignments.assignment(colony, citizen.getUUID()));
    }

    static boolean availableAdult(final IColony colony, final ICitizenData citizen)
    {
        if (!enabled(colony) || !(colony.getWorld() instanceof ServerLevel level))
        {
            if (citizen.isChild() || citizen.getJob() != null) { return false; }
            if (!ProviderMilitary.authoritative(colony)) { return true; }
            return citizen.getWorkBuilding() == null && !citizen.isPaused() && citizen.getSaturation() >= 6 && healthy(citizen)
              && citizen.getEntity().filter(entity -> entity.isAlive() && entity.level() == colony.getWorld()).isPresent()
              && ProviderMilitary.changeHold(citizen, MilitaryApi.CitizenOperation.STAFF, null, null) == null;
        }
        return availableAdult(citizen, WorkforceAssignments.get(level), colony.getID());
    }

    static boolean protectedEmployment(final IColony colony, final ICitizenData citizen)
    {
        return enabled(colony) && colony.getWorld() instanceof ServerLevel level
          && WorkforceAssignments.get(level).assignment(colony.getID(), citizen.getUUID()).protectedJob();
    }

    private static boolean healthy(final ICitizenData citizen)
    {
        final var disease = citizen.getCitizenDiseaseHandler();
        return (disease == null || disease.getDisease() == null)
          && citizen.getEntity().map(entity -> entity.getHealth() * 2 >= entity.getMaxHealth()).orElse(true);
    }

    private static int fit(final ICitizenData citizen, final Vacancy vacancy)
    {
        final var skills = citizen.getCitizenSkillHandler();
        final var primary = vacancy.module().getPrimarySkill();
        final var secondary = vacancy.module().getSecondarySkill();
        final var job = vacancy.module().getJobEntry().getKey();
        final var tool = switch (job.getPath())
        {
            case "farmer" -> ModEquipmentTypes.hoe.get();
            case "lumberjack" -> ModEquipmentTypes.axe.get();
            case "miner", "quarrier" -> ModEquipmentTypes.pickaxe.get();
            case "fisherman" -> ModEquipmentTypes.fishing_rod.get();
            default -> null;
        };
        final int ready = tool != null && GatheringSources.hasEquipment(citizen.getInventory(), tool, vacancy.building().getMaxEquipmentLevel()) ? 8 : 0;
        return ready + score(primary == null ? 0 : skills.getLevel(primary), secondary == null ? 0 : skills.getLevel(secondary),
          CareerDirector.workAffinity(citizen, job), commute(citizen, vacancy.building().getID()));
    }

    private static ICitizenData bestCandidate(final List<ICitizenData> idle, final Vacancy vacancy, final ServerLevel level,
      final CommuteBudget budget)
    {
        final Comparator<Candidate> priority = Comparator.comparingInt(Candidate::score).reversed()
          .thenComparingInt(candidate -> candidate.citizen().getId());
        // A target-specific reservation must not hide eligible adults behind a vetoed top score.
        // assign() still rechecks authority immediately before changing native employment.
        return idle.stream().filter(citizen -> qualified(citizen, vacancy))
          .filter(citizen -> assignmentAllowed(citizen, vacancy.module()))
          .map(citizen -> new Candidate(citizen, fit(citizen, vacancy))).sorted(priority).limit(3)
          .map(candidate -> new Candidate(candidate.citizen(),
            candidate.score() + budget.adjust(level, candidate.citizen(), vacancy.building().getID())))
          .min(priority).map(Candidate::citizen).orElse(null);
    }

    private static boolean qualified(final ICitizenData citizen, final Vacancy vacancy)
    {
        final var primary = vacancy.module().getPrimarySkill();
        return !vacancy.additional() || primary != null && citizen.getCitizenSkillHandler().getLevel(primary) >= EXTRA_WORKER_SKILL;
    }

    static int score(final int primary, final int secondary, final int experience, final int commute)
    {
        return primary * 5 + secondary * 3 + Math.clamp(experience, 0, 60) - Math.clamp(commute, 0, 160) / 4;
    }

    private static int commute(final ICitizenData citizen, final BlockPos work)
    {
        return citizen.getHomeBuilding() == null ? 44 : HousingDirector.estimatedWalk(citizen.getHomeBuilding().getID(), work);
    }

    static int rolePriority(final String job)
    {
        return switch (job)
        {
            case "builder" -> 95;
            case "deliveryman", "courier" -> 90;
            case "doctor", "healer" -> 85;
            case "farmer", "cook", "chef" -> 80;
            case "researcher" -> 75;
            case "lumberjack", "miner" -> 65;
            default -> 20;
        };
    }

    private static boolean transfer(final IColony colony, final WorkforceAssignments saved, final List<ICitizenData> residents,
      final Vacancy target, final long now)
    {
        final long cooldown = AutopilotConfig.get(colony, AutopilotConfig.JOB_COOLDOWN_DAYS) * DAY;
        for (final var citizen : residents)
        {
            final var assignment = saved.assignment(colony.getID(), citizen.getUUID());
            if (!eligible(citizen, assignment) || citizen.getJob() == null
                  || !(citizen.getJob().getWorkModule() instanceof WorkerBuildingModule origin) || !managed(origin)
                  || !origin.hasAssignedCitizen(citizen) || origin.getAssignedCitizen().size() < 2 || citizen.getWorkBuilding() == null
                  || !citizen.getWorkBuilding().getID().equals(assignment.workplace())
                  || !origin.getJobEntry().getKey().toString().equals(assignment.job())
                  || now - assignment.since() < cooldown || rolePriority(origin.getJobEntry().getKey().getPath())
                    + EmergencyDirector.staffingBoost(colony, origin.getJobEntry().getKey().getPath()) >= target.priority()
                  || !citizen.isIdleAtJob() || !citizen.getJob().getAsyncRequests().isEmpty()
                  || !BuildingUtils.canAutoHire(origin.getBuilding(), origin.getHiringMode(), origin.getJobEntry())
                  || CareerDirector.workAffinity(citizen, target.module().getJobEntry().getKey()) <= 0)
            {
                continue;
            }
            if (ProviderMilitary.changeHold(citizen, MilitaryApi.CitizenOperation.TRANSFER,
                  target.module().getJobEntry().getKey(), target.building().getID()) != null) { continue; }
            if (origin.removeCitizen(citizen))
            {
                citizen.setJob(null);
                if (ProviderMilitary.changeHold(citizen, MilitaryApi.CitizenOperation.TRANSFER,
                      target.module().getJobEntry().getKey(), target.building().getID()) == null
                      && target.module().assignCitizen(citizen))
                {
                    record(colony, saved, citizen, target, now);
                    return true;
                }
                citizen.setJob(null);
                if (!origin.assignCitizen(citizen))
                {
                    ColonyAutopilot.LOGGER.warn("MineColonies refused to restore the original job for {} in colony {}", citizen.getName(), colony.getName());
                }
            }
            break;
        }
        return false;
    }

    private static void record(final IColony colony, final WorkforceAssignments saved, final ICitizenData citizen, final Vacancy vacancy, final long now)
    {
        saved.assigned(colony.getID(), citizen.getUUID(), vacancy.building().getID(), vacancy.module().getJobEntry().getKey().toString(), now);
    }

    boolean setProtected(final IColony colony, final int id, final boolean protect)
    {
        final var citizen = colony.getCitizenManager().getCivilian(id);
        if (citizen == null || !(colony.getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        WorkforceAssignments.get(level).protect(colony.getID(), citizen.getUUID(), protect);
        wake(colony);
        return true;
    }

    List<String> status(final IColony colony)
    {
        final List<String> lines = new ArrayList<>();
        if (enabled(colony))
        {
            lines.addAll(reports.getOrDefault(ColonyAutopilot.colonyKey(colony), List.of("Workforce · awaiting first review")));
        }
        lines.addAll(careers.status(colony));
        lines.addAll(housing.status(colony));
        return List.copyOf(lines);
    }
}
