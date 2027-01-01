// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.mixin.WorkerHiringAccessor;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBarracks;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingHospital;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSchool;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.research.LocalResearchTree;
import com.minecolonies.core.util.BuildingUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

/** Uses live colony facts to advise placement and development without assigning jobs or opening projects. */
final class SettlementDevelopment
{
    private static final int REVIEW_TICKS = 160;
    private static final int MAX_BUILDINGS = 512;
    private static final int MAX_CITIZENS = 512;
    private static final int SERVICE_REACH = 48;
    private static final int ROAD_REACH = 16;
    private static final int PLOT_MARGIN = 6;
    private static final int MIN_PLOTS_FOR_CITY = 2;
    private static final Set<String> PRODUCERS = Set.of("lumberjack", "miner", "crusher");
    private static final Set<String> WORKSHOPS = Set.of("sawmill", "stonemason", "blacksmith");
    private static final Set<String> PUBLIC_SERVICES = Set.of("hospital", "cook", "kitchen");

    enum Stage
    {
        SETTLEMENT("Settlement"), VILLAGE("Village"), TOWN("Town"), CITY("City"), METROPOLIS("Metropolis");

        final String name;

        Stage(final String name)
        {
            this.name = name;
        }
    }

    enum Family
    {
        EDUCATION("Education", Set.of("university", "school", "library")),
        METALWORKING("Metalworking", Set.of("blacksmith", "smeltery", "mechanic")),
        WAREHOUSE("Warehouse and Couriers", Set.of("warehouse", "deliveryman")),
        DEFENSE("Defense", Set.of("barracks", "guardtower", "archery", "combatacademy")),
        FARMING("Farming and husbandry", Set.of("farmer", "plantation", "cowboy", "shepherd", "swineherder", "chickenherder",
          "rabbithutch", "beekeeper", "stable", "composter", "baker", "cook", "kitchen"));

        final String label;
        final Set<String> roles;

        Family(final String label, final Set<String> roles)
        {
            this.label = label;
            this.roles = roles;
        }
    }

    enum Need
    {
        HOUSING("housing"), WORKERS("workers"), FOOD("a staffed food producer"), DELIVERIES("Warehouse or Courier access"),
        PRODUCTION("a suitable local workshop"), ROADS("a tracked road approach"), DEFENSE("a staffed guard post"),
        CARE("local food service or a Hospital");

        final String label;

        Need(final String label)
        {
            this.label = label;
        }
    }

    record Hut(BlockPos at, String role, DistrictPlanning.Type district, int beds, boolean active, boolean vacant)
    {
        Hut
        {
            at = at.immutable();
        }
    }

    record Resident(BlockPos home, BlockPos workplace, boolean adult, boolean staffed, boolean hungry) {}

    record Complex(Family family, List<Hut> huts) {}

    record LinkedComplex(Hut primary, List<Hut> members) {}

    record LocalNeed(DistrictPlanning.Cell cell, int residents, int vacancies, List<Need> needs) {}

    record Development(int citizens, int buildings, int adults, int employed, int housed, int hungry, int foodSources,
                       int guards, int industry, int completedResearch, int roads, boolean logistics, boolean services,
                       boolean foodReserve, int workablePlots)
    {
        boolean workforceHealthy()
        {
            return adults > 0 && employed * 4 >= adults * 3;
        }

        boolean foodStable()
        {
            return foodSources > 0 && hungry * 10 <= citizens;
        }
    }

    private record Survey(List<Plot> workable, int dry, int water, int uneven, int sheltered, int unavailable)
    {
        private String terrain()
        {
            final List<String> terrain = new ArrayList<>();
            if (dry > 0)
            {
                terrain.add(dry + " dry");
            }
            if (water > 0)
            {
                terrain.add(water + " water or shoreline");
            }
            if (uneven > 0)
            {
                terrain.add(uneven + " steep");
            }
            if (sheltered > 0)
            {
                terrain.add(sheltered + " above the settlement");
            }
            if (unavailable > 0)
            {
                terrain.add(unavailable + " unavailable");
            }
            return String.join(", ", terrain);
        }
    }

    private record Plot(Direction direction, BlockPos at, boolean byRoad, boolean builderReach, boolean guarded)
    {
        int quality()
        {
            return (byRoad ? 2 : 0) + (builderReach ? 2 : 0) + (guarded ? 1 : 0);
        }
    }

    private record Review(Development development, List<Hut> huts, List<BlockPos> roads, List<Complex> complexes, List<LinkedComplex> linkedComplexes,
                          List<LocalNeed> localNeeds, Survey survey, int workOrders, int pendingBuildings, int freeBeds,
                          ColonyEconomy.CitySupplies supplies, List<DistrictPublicServices.District> publicServices, Supplier<List<String>> publicServiceLines) {}

    private record Cached(long expires, BlockPos origin, boolean assessPublicServices, Review review) {}

    record DashboardView(String stage, String focus, String expansion, List<ExpansionApproach> approaches, long sampledAt) {}

    record ExpansionApproach(BlockPos position, String direction, boolean nearRoad, boolean builderReach, boolean guarded) {}

    private final Map<ColonyId, Cached> cache = new HashMap<>();

    void clear()
    {
        cache.clear();
    }

    void invalidate(final ColonyId colony)
    {
        cache.remove(colony);
    }

    List<String> status(final IColony colony, final ColonyEconomy economy)
    {
        boolean loaded = colony.getWorld() instanceof ServerLevel level && level.isLoaded(colony.getCenter());
        if (!loaded)
        {
            return List.of();
        }
        final Review review = current(colony, economy);
        if (review == null)
        {
            return List.of("Settlement development · waiting for a bounded colony review");
        }
        final Development data = review.development();
        final List<String> lines = new ArrayList<>();
        final Stage current = stage(data);
        lines.add("Settlement development · " + current.name + " · " + data.citizens() + " citizens, " + data.buildings()
          + " built huts, " + data.employed() + "/" + data.adults() + " adults staffed, " + data.completedResearch() + " completed research");
        final var supplies = review.supplies();
        lines.add("City services · " + review.freeBeds() + " spare beds, " + data.foodSources() + " staffed food sources, "
          + data.industry() + " staffed industrial sites, " + data.guards() + " staffed guard posts, "
          + (supplies.hasWarehouse() ? supplies.bread() + "/" + supplies.breadTarget() + " bread in unreserved Warehouse stock"
          : "Warehouse food reserve unobserved"));
        lines.add("Development focus · " + focus(current, data));
        review.linkedComplexes().stream().limit(2).forEach(complex -> lines.add("Native complex · " + label(complex.primary().role())
          + " at " + complex.primary().at().toShortString() + " · " + (complex.members().size() + 1) + " independent linked hut anchors"));
        review.complexes().stream().limit(3).forEach(complex -> lines.add("Complex · " + complex.family().label + " at "
          + complex.huts().getFirst().at().toShortString() + " · "
          + complex.huts().stream().map(Hut::role).distinct().map(SettlementDevelopment::label).collect(Collectors.joining(", "))
          + " · " + complex.huts().size() + " independent hut anchors"));
        review.localNeeds().stream().limit(3).forEach(local -> lines.add("Local services at cell " + local.cell().x() + ", "
          + local.cell().z() + " · "
          + local.needs().stream().map(need -> need == Need.WORKERS ? local.vacancies() + " workplace vacancies" : need.label)
            .collect(Collectors.joining(", "))));
        lines.add(expansion(colony, review));
        return List.copyOf(lines);
    }

    StrategicForecast.Settlement strategyForecast(final IColony colony, final ColonyEconomy economy)
    {
        final var review = current(colony, economy);
        if (review == null)
        {
            return null;
        }
        final var data = review.development();
        return new StrategicForecast.Settlement(data.citizens(), data.adults(), data.employed(), review.freeBeds(), data.foodSources(),
          data.workablePlots(), review.pendingBuildings(), data.roads(), review.localNeeds().stream().limit(3)
            .map(need -> "cell " + need.cell().x() + ", " + need.cell().z() + ": " + need.needs().stream().map(gap -> gap.label)
              .collect(Collectors.joining(", "))).toList());
    }

    DashboardView dashboardView(final IColony colony, final ColonyEconomy economy, final boolean allowSurvey)
    {
        final Cached cached = cache.get(ColonyAutopilot.colonyKey(colony));
        final Review view = allowSurvey ? current(colony, economy)
          : cached != null && colony.getWorld() != null && cached.expires() >= colony.getWorld().getGameTime()
            && cached.origin().equals(colony.getCenter()) ? cached.review() : null;
        if (view == null)
        {
            return null;
        }
        final Development data = view.development();
        final Stage stage = stage(data);
        final Cached sample = cache.get(ColonyAutopilot.colonyKey(colony));
        return new DashboardView(stage.name, focus(stage, data), expansion(colony, view),
          view.survey().workable().stream().map(plot -> new ExpansionApproach(plot.at(), plot.direction().getName(), plot.byRoad(),
            plot.builderReach(), plot.guarded())).toList(), sample == null || sample.review() != view ? -1 : sample.expires() - REVIEW_TICKS);
    }

    List<String> publicServiceStatus(final IColony colony, final ColonyEconomy economy)
    {
        if (!AutopilotConfig.live(colony, AutopilotConfig.EMERGENCY_ENABLED))
        {
            return List.of();
        }
        final Review review = current(colony, economy);
        return review == null ? List.of("Public services · waiting for a loaded, bounded colony review")
          : review.publicServiceLines().get();
    }

    ToIntFunction<BlockPos> preference(final IColony colony, final Block hut, final ColonyEconomy economy)
    {
        final String role = role(BuiltInRegistries.BLOCK.getKey(hut));
        if (role.isEmpty())
        {
            return null;
        }
        final Review review = current(colony, economy);
        if (review == null)
        {
            return null;
        }
        final List<Hut> anchors = review.huts().stream().filter(other -> other.active() && isRelated(role, other.role())).toList();
        final BlockPos origin = colony.getCenter();
        final Stage current = stage(review.development());
        final Set<DistrictPlanning.Cell> demand = review.localNeeds().stream().filter(local -> requested(role, local.needs(), current))
          .map(LocalNeed::cell).collect(Collectors.toSet());
        review.publicServices().stream().filter(district -> district.favors(role)).map(DistrictPublicServices.District::cell).forEach(demand::add);
        final int serviceReach = current == Stage.SETTLEMENT || current == Stage.VILLAGE ? 24 : SERVICE_REACH * 2 / 3;
        final int roadReach = current == Stage.SETTLEMENT || current == Stage.VILLAGE ? ROAD_REACH : ROAD_REACH + 8;
        return anchors.isEmpty() && review.roads().isEmpty() && demand.isEmpty() ? null
          : at -> near(at, anchors, serviceReach) || nearPosition(at, review.roads(), roadReach)
            || demand.contains(DistrictPlanning.Cell.forPosition(origin, at)) ? 1 : 0;
    }

    static boolean requested(final String role, final List<Need> needs, final Stage stage)
    {
        return needs.stream().anyMatch(need -> switch (need)
        {
            case HOUSING -> role.equals("citizen");
            case FOOD -> producesFood(role);
            case DELIVERIES -> Family.WAREHOUSE.roles.contains(role);
            case PRODUCTION -> WORKSHOPS.contains(role);
            case DEFENSE -> stage.ordinal() >= Stage.VILLAGE.ordinal() && hasGuards(role);
            case CARE -> stage.ordinal() >= Stage.TOWN.ordinal() && PUBLIC_SERVICES.contains(role);
            case WORKERS, ROADS -> false;
        });
    }

    boolean allowOptionalExpansion(final IColony colony, final ColonyEconomy economy, final Block hut)
    {
        final String role = role(BuiltInRegistries.BLOCK.getKey(hut));
        final Review review = current(colony, economy);
        return review == null || optionalExpansionHold(role, review.development(), review.supplies().construction(),
          review.workOrders(), review.pendingBuildings()) == null;
    }

    static String optionalExpansionHold(final String role, final Development data, final ColonyEconomy.ConstructionSupply supplies,
      final int workOrders, final int pendingBuildings)
    {
        if (!role.equals("builder") && !role.equals("guardtower"))
        {
            return null;
        }
        if (pendingBuildings >= 4)
        {
            return "finish the existing unbuilt workplaces";
        }
        if (supplies == ColonyEconomy.ConstructionSupply.BLOCKED)
        {
            return "resolve a blocked construction material forecast";
        }
        if (!data.foodStable() || data.adults() <= data.employed())
        {
            return "stabilize food supply and retain an available adult";
        }
        if (role.equals("guardtower") && stage(data).ordinal() < Stage.TOWN.ordinal())
        {
            return "additional population-based towers are considered once Town services are established";
        }
        if (role.equals("builder") && workOrders == 0)
        {
            return "existing crews have no current construction queue";
        }
        return null;
    }

    private static boolean isRelated(final String role, final String other)
    {
        if (role.equals(other))
        {
            return false;
        }
        return switch (role)
        {
            case "sawmill" -> other.equals("lumberjack") || Family.WAREHOUSE.roles.contains(other);
            case "stonemason", "stonesmeltery" -> other.equals("miner") || other.equals("crusher") || Family.WAREHOUSE.roles.contains(other);
            case "baker", "cook", "kitchen" -> producesFood(other) || Family.WAREHOUSE.roles.contains(other);
            default -> java.util.Arrays.stream(Family.values()).anyMatch(family -> family.roles.contains(role) && family.roles.contains(other));
        };
    }

    private static String expansion(final IColony colony, final Review review)
    {
        final var data = review.development();
        final String reason;
        if (!AutopilotConfig.get(colony, AutopilotConfig.GROWTH_ENABLED) || !AutopilotConfig.get(colony, AutopilotConfig.EXPANSION_ENABLED))
        {
            reason = "automatic growth or expansion is disabled";
        }
        else if (review.workOrders() >= 2 + Math.max(1, data.employed() / 8) || review.pendingBuildings() >= 4)
        {
            reason = "finish the existing construction queue";
        }
        else if (data.citizens() > 0 && !data.foodStable())
        {
            reason = "establish a dependable food supply";
        }
        else if (review.supplies().construction() == ColonyEconomy.ConstructionSupply.BLOCKED)
        {
            reason = "resolve a blocked building material forecast";
        }
        else if (review.freeBeds() == 0 && data.citizens() > 0)
        {
            reason = "add housing where current workplaces can be served";
        }
        else if (data.employed() == data.adults() && data.adults() > 0)
        {
            reason = "staffing is tight for additional workplaces";
        }
        else if (review.survey().workable().isEmpty())
        {
            reason = "no clear loaded approach in this land survey";
        }
        else
        {
            final Plot next = review.survey().workable().getFirst();
            reason = "inspect the " + next.direction().getName() + " approach at " + next.at().toShortString()
              + (next.byRoad() ? " near a tracked road" : " for road access")
              + (next.builderReach() ? "" : " and Builder reach") + (next.guarded() ? "" : " and guard coverage");
        }
        return "Expansion outlook · " + reason + " · " + review.workOrders() + " construction orders · "
          + review.survey().workable().size() + " clear sampled approaches (" + review.survey().terrain() + ")"
          + optionalGrowthStatus(review);
    }

    private static String optionalGrowthStatus(final Review review)
    {
        final String reason = optionalExpansionHold("guardtower", review.development(), review.supplies().construction(),
          review.workOrders(), review.pendingBuildings());
        return reason == null ? "" : " · extra towers: " + reason;
    }

    private Review current(final IColony colony, final ColonyEconomy economy)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            return null;
        }
        final long now = level.getGameTime();
        final ColonyId key = ColonyAutopilot.colonyKey(colony);
        final boolean assessPublicServices = AutopilotConfig.live(colony, AutopilotConfig.EMERGENCY_ENABLED);
        final Cached previous = cache.get(key);
        if (previous != null && now < previous.expires() && previous.origin().equals(colony.getCenter())
              && previous.assessPublicServices() == assessPublicServices)
        {
            return previous.review();
        }
        final var census = colony.getCitizenManager();
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        if (buildings.size() > MAX_BUILDINGS || census.getCurrentCitizenCount() > MAX_CITIZENS || !TickBudget.has())
        {
            return null;
        }
        TickBudget.spend(24 + buildings.size() / 4 + census.getCurrentCitizenCount() / 4);

        final List<Hut> huts = new ArrayList<>();
        final Map<BlockPos, Set<BlockPos>> linked = new HashMap<>();
        final Map<BlockPos, BlockPos> parents = new HashMap<>();
        final List<Hut> observedHuts = new ArrayList<>();
        final List<DistrictPublicServices.Facility> hospitals = new ArrayList<>();
        final List<DistrictPublicServices.Facility> schools = new ArrayList<>();
        final List<SiteSelector.Footprint> occupied = new ArrayList<>(ProtectedZones.footprintsFor(colony));
        occupied.addAll(UpgradeFootprints.existing(colony));
        int pending = 0;
        for (final var building : buildings)
        {
            if (building.isDeconstructed())
            {
                continue;
            }
            occupied.add(SiteSelector.boxOf(building));
            if (building.getBuildingLevel() < 1)
            {
                pending++;
                continue;
            }
            final var block = BuiltInRegistries.BLOCK.getKey(building.getBuildingType().getBuildingBlock());
            final var role = role(block);
            final int beds = building.getModules(LivingBuildingModule.class).stream().mapToInt(LivingBuildingModule::getModuleMax).sum();
            final boolean loaded = level.isLoaded(building.getID());
            final boolean active = loaded
              && building.getAllAssignedCitizen().stream().anyMatch(citizen -> !citizen.isPaused() && citizen.getWorkBuilding() == building
                && citizen.getEntity().filter(entity -> entity.isAlive()).isPresent());
            final boolean vacancy = loaded
              && building.getModules(WorkerBuildingModule.class).stream().anyMatch(module -> module.getAssignedCitizen().isEmpty());
            final BlockPos anchor = building.getID();
            final Hut hut = new Hut(anchor, role, DistrictPlanning.type(block), beds, active, vacancy);
            huts.add(hut);
            if (assessPublicServices && loaded && DistrictPlanning.claimedAnchor(colony, level, anchor))
            {
                final boolean foodService = switch (role)
                {
                    case "cook" -> staffed(building, ModJobs.COOK_ID);
                    case "kitchen" -> staffed(building, ModJobs.CHEF_ID);
                    default -> false;
                };
                observedHuts.add(new Hut(anchor, role, hut.district(), beds, foodService, availableWorkplace(colony, building)));
                if (building instanceof BuildingHospital hospital)
                {
                    hospitals.add(hospital(hospital, level));
                }
                else if (building instanceof BuildingSchool school)
                {
                    schools.add(school(school));
                }
            }
            final var children = building.getChildren();
            if (children != null && !children.isEmpty())
            {
                linked.put(anchor, children.stream().limit(MAX_BUILDINGS).collect(Collectors.toSet()));
            }
            if (building instanceof BuildingBarracks barracks && !barracks.getTowers().isEmpty())
            {
                linked.computeIfAbsent(anchor, ignored -> new java.util.HashSet<>()).addAll(barracks.getTowers().stream().limit(MAX_BUILDINGS).toList());
            }
            if (building.hasParent() && building.getParent() != null && !BlockPos.ZERO.equals(building.getParent()))
            {
                parents.put(anchor, building.getParent());
            }
        }
        final var citizens = census.getCitizens().stream().limit(MAX_CITIZENS).toList();
        final var residents = citizens.stream().map(citizen -> new Resident(
          citizen.getHomeBuilding() == null ? null : citizen.getHomeBuilding().getID(),
          citizen.getWorkBuilding() == null ? null : citizen.getWorkBuilding().getID(), !citizen.isChild(),
          citizen.getJob() != null && !citizen.isPaused(), citizen.getSaturation() < 6)).toList();
        final var supplies = economy == null ? ColonyEconomy.CitySupplies.UNKNOWN : economy.citySupplies(colony);
        final var roads = roads(colony, level);
        final List<DistrictPublicServices.District> services;
        if (assessPublicServices)
        {
            final var guardCoverage = EmergencyDefense.assess(colony);
            final var observedResidents = citizens.stream().map(citizen -> serviceResident(citizen, colony, level)).filter(java.util.Objects::nonNull).toList();
            final var serviceRoads = roads.stream().filter(road -> DistrictPlanning.claimedAnchor(colony, level, road))
              .filter(road -> HousingCommutes.standable(level, road.above())).toList();
            services = DistrictPublicServices.assess(colony.getCenter(), observedHuts, observedResidents, hospitals, schools,
              serviceRoads, guardCoverage.surveyed() ? guardCoverage::readyAt : null);
        }
        else
        {
            services = List.of();
        }
        final Survey survey;
        try (var trace = ColonyJobTrace.begin("district terrain survey"))
        {
            survey = survey(colony, level, occupied, huts, roads);
        }
        final int completed = colony.getResearchManager().getResearchTree() instanceof LocalResearchTree research ? research.getCompletedList().size() : 0;
        final int construction = (int) colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class).stream()
          .filter(order -> order.getWorkOrderType() == WorkOrderType.BUILD || order.getWorkOrderType() == WorkOrderType.UPGRADE).count();
        final int housed = count(residents, person -> person.home() != null);
        final Development development = new Development(census.getCurrentCitizenCount(), huts.size(), count(residents, Resident::adult),
          count(residents, person -> person.adult() && person.staffed()), housed, count(residents, Resident::hungry),
          count(huts, hut -> hut.active() && producesFood(hut.role())), count(huts, hut -> hut.active() && hasGuards(hut.role())),
          count(huts, hut -> hut.active() && hut.district() == DistrictPlanning.Type.INDUSTRIAL && !hut.role().equals("builder")),
          completed, roads.size(), count(huts, hut -> hut.role().equals("warehouse")) > 0
            && count(huts, hut -> hut.active() && hut.role().equals("deliveryman")) > 0,
          count(huts, hut -> hut.active() && PUBLIC_SERVICES.contains(hut.role())) > 0,
          supplies.foodReserveMet(), survey.workable().size());
        final Review review = new Review(development, List.copyOf(huts), roads, complexes(huts), linkedComplexes(huts, linked, parents),
          localNeeds(colony.getCenter(), huts, residents, roads),
          survey, construction, pending, Math.max(0, huts.stream().mapToInt(Hut::beds).sum() - housed), supplies, services,
          com.google.common.base.Suppliers.memoize(() -> DistrictPublicServices.status(services)));
        cache.put(key, new Cached(now + REVIEW_TICKS, colony.getCenter().immutable(), assessPublicServices, review));
        return review;
    }

    private static DistrictPublicServices.Resident serviceResident(final ICitizenData citizen, final IColony colony, final ServerLevel level)
    {
        final IBuilding home = citizen.getHomeBuilding();
        final boolean housed = home != null && home.getBuildingLevel() > 0 && !home.isDeconstructed();
        final BlockPos anchor = housed ? home.getID()
          : citizen.getEntity().filter(entity -> entity.isAlive() && entity.level() == level)
            .map(entity -> entity.blockPosition()).orElse(colony.getCenter());
        if (!DistrictPlanning.claimedAnchor(colony, level, anchor))
        {
            return null;
        }
        final var disease = citizen.getCitizenDiseaseHandler();
        final boolean pupil = citizen.getWorkBuilding() instanceof BuildingSchool && citizen.getJob() != null
          && ModJobs.PUPIL_ID.equals(citizen.getJob().getJobRegistryEntry().getKey());
        return new DistrictPublicServices.Resident(anchor, housed, !citizen.isChild(), citizen.getJob() != null,
          citizen.getSaturation() < 6, disease != null && (disease.isSick() || disease.isHurt()), pupil);
    }

    private static DistrictPublicServices.Facility hospital(final BuildingHospital hospital, final ServerLevel level)
    {
        final boolean healer = staffed(hospital, ModJobs.HEALER_ID);
        int openBeds = 0;
        for (final BlockPos bed : hospital.getBedList())
        {
            if (level.isLoaded(bed) && level.getBlockState(bed).getBlock() instanceof BedBlock
                  && !level.getBlockState(bed).getValue(BedBlock.OCCUPIED))
            {
                openBeds++;
            }
        }
        return new DistrictPublicServices.Facility(hospital.getID(), healer, openBeds);
    }

    private static DistrictPublicServices.Facility school(final BuildingSchool school)
    {
        final var pupils = school.getModule(BuildingModules.PUPIL_WORK);
        final int places = pupils == null || pupils.isFull() ? 0 : Math.max(0, pupils.getModuleMax() - pupils.getAssignedCitizen().size());
        return new DistrictPublicServices.Facility(school.getID(), staffed(school, ModJobs.TEACHER_ID), places);
    }

    private static boolean staffed(final IBuilding building, final ResourceLocation job)
    {
        return building.getAllAssignedCitizen().stream().anyMatch(citizen -> !citizen.isPaused() && citizen.getWorkBuilding() == building
          && citizen.getJob() != null && job.equals(citizen.getJob().getJobRegistryEntry().getKey())
          && (citizen.getCitizenDiseaseHandler() == null || !citizen.getCitizenDiseaseHandler().isSick())
          && citizen.getEntity().filter(entity -> entity.isAlive()).isPresent());
    }

    private static boolean availableWorkplace(final IColony colony, final IBuilding building)
    {
        return building.canAssignCitizens() && building.getModules(WorkerBuildingModule.class).stream().anyMatch(module -> {
            final var job = module.getJobEntry();
            if (job == null || ModJobs.PUPIL_ID.equals(job.getKey()) || ModJobs.STUDENT_ID.equals(job.getKey())
                  || module.isFull() || !BuildingUtils.canAutoHire(building, module.getHiringMode(), job))
            {
                return false;
            }
            final var requirement = ((WorkerHiringAccessor) module).colonyautopilot$getResearchRequirement();
            return requirement == null || colony.getResearchManager().getResearchEffects().getEffectStrength(requirement) > 0;
        });
    }

    private static List<BlockPos> roads(final IColony colony, final ServerLevel level)
    {
        return ColonyGrounds.get(level).roadSamples(colony.getID(), 64).stream().distinct().filter(level::isLoaded)
          .filter(pos -> level.getBlockState(pos).is(Blocks.DIRT_PATH) || level.getBlockState(pos).is(Blocks.GLOWSTONE)).toList();
    }

    static Stage stage(final Development data)
    {
        if (data.citizens() < 8 || data.buildings() < 5 || !data.foodStable() || data.housed() < Math.ceilDiv(data.citizens(), 2))
        {
            return Stage.SETTLEMENT;
        }
        if (data.citizens() < 20 || data.buildings() < 10 || !data.workforceHealthy() || data.completedResearch() == 0
              || data.industry() == 0 || !data.logistics() || data.roads() == 0)
        {
            return Stage.VILLAGE;
        }
        if (data.citizens() < 50 || data.buildings() < 20 || data.housed() * 5 < data.citizens() * 4 || data.completedResearch() < 4
              || data.foodSources() < 2 || data.guards() == 0 || !data.services())
        {
            return Stage.TOWN;
        }
        if (data.citizens() < 100 || data.buildings() < 36 || data.housed() < data.citizens() || data.completedResearch() < 10
              || data.industry() < 4 || data.guards() < 2 || data.roads() < 8 || !data.foodReserve() || data.workablePlots() < MIN_PLOTS_FOR_CITY)
        {
            return Stage.CITY;
        }
        return Stage.METROPOLIS;
    }

    static String focus(final Stage stage, final Development data)
    {
        return switch (stage)
        {
            case SETTLEMENT -> data.foodStable() ? "provide homes and a staffed Builder before spreading out"
              : "staff food production and house the first households";
            case VILLAGE -> !data.workforceHealthy() ? "fill existing jobs and shorten commutes"
              : "connect industry, Warehouse delivery and the University";
            case TOWN -> data.guards() == 0 || !data.services() ? "add guard coverage and ordinary local services"
              : "diversify food production and finish links between workplaces";
            case CITY -> data.foodReserve() ? "consolidate services and survey the next expansion approaches"
              : "establish a dependable Warehouse food reserve";
            case METROPOLIS -> "maintain connected local services and prepare space around mature workplace groups";
        };
    }

    static List<Complex> complexes(final Collection<Hut> huts)
    {
        final List<Complex> result = new ArrayList<>();
        for (final Family family : Family.values())
        {
            final List<Hut> remaining = new ArrayList<>(huts.stream().filter(hut -> family.roles.contains(hut.role()))
              .sorted(Comparator.comparing(Hut::at)).toList());
            if (remaining.stream().map(Hut::role).distinct().limit(2).count() < 2)
            {
                continue;
            }
            while (remaining.size() > 1)
            {
                final Hut lead = remaining.removeFirst();
                final Map<BlockPos, Hut> nearby = new LinkedHashMap<>();
                nearby.put(lead.at(), lead);
                remaining.stream().filter(hut -> close(lead.at(), hut.at(), SERVICE_REACH)).forEach(hut -> nearby.putIfAbsent(hut.at(), hut));
                if (nearby.values().stream().map(Hut::role).distinct().limit(2).count() == 2)
                {
                    remaining.removeIf(hut -> nearby.containsKey(hut.at()));
                    result.add(new Complex(family, List.copyOf(nearby.values())));
                }
            }
        }
        return result.stream().sorted(Comparator.<Complex>comparingInt(complex -> complex.huts().size()).reversed()
          .thenComparing(complex -> complex.family().ordinal()).thenComparing(complex -> complex.huts().getFirst().at())).toList();
    }

    static List<LinkedComplex> linkedComplexes(final Collection<Hut> huts, final Map<BlockPos, Set<BlockPos>> children,
      final Map<BlockPos, BlockPos> parents)
    {
        final Map<BlockPos, Hut> byAnchor = new HashMap<>();
        huts.forEach(hut -> byAnchor.putIfAbsent(hut.at(), hut));
        final List<LinkedComplex> result = new ArrayList<>();
        for (final var entry : children.entrySet())
        {
            final Hut primary = byAnchor.get(entry.getKey());
            if (primary == null || primary.role().isEmpty())
            {
                continue;
            }
            final var members = entry.getValue().stream().map(byAnchor::get).filter(java.util.Objects::nonNull)
              .filter(child -> !child.at().equals(primary.at()) && close(child.at(), primary.at(), SERVICE_REACH)
                 && (primary.at().equals(parents.get(child.at()))
                   || primary.role().equals("barracks") && child.role().equals("barrackstower"))
                 && !child.at().equals(parents.get(primary.at())))
              .sorted(Comparator.comparing(Hut::at)).toList();
            if (!members.isEmpty())
            {
                result.add(new LinkedComplex(primary, members));
            }
        }
        return result.stream().sorted(Comparator.<LinkedComplex>comparingInt(complex -> complex.members().size()).reversed()
          .thenComparing(complex -> complex.primary().at())).toList();
    }

    static List<LocalNeed> localNeeds(final BlockPos origin, final List<Hut> huts, final List<Resident> residents, final List<BlockPos> roads)
    {
        final Map<DistrictPlanning.Cell, List<Hut>> cells = new HashMap<>();
        huts.forEach(hut -> cells.computeIfAbsent(DistrictPlanning.Cell.forPosition(origin, hut.at()), ignored -> new ArrayList<>()).add(hut));
        final Set<DistrictPlanning.Cell> roadCells = roads.stream().map(road -> DistrictPlanning.Cell.forPosition(origin, road)).collect(Collectors.toUnmodifiableSet());
        final Map<DistrictPlanning.Cell, Integer> nearbyHomes = new HashMap<>();
        final Map<DistrictPlanning.Cell, Integer> housingDemand = new HashMap<>();
        for (final Resident person : residents)
        {
            if (person.home() != null)
            {
                nearbyHomes.merge(DistrictPlanning.Cell.forPosition(origin, person.home()), 1, Integer::sum);
            }
            if (person.workplace() != null && (person.home() == null || !close(person.home(), person.workplace(), SERVICE_REACH)))
            {
                housingDemand.merge(DistrictPlanning.Cell.forPosition(origin, person.workplace()), 1, Integer::sum);
            }
        }
        final List<LocalNeed> result = new ArrayList<>();
        for (final var entry : cells.entrySet())
        {
            final DistrictPlanning.Cell cell = entry.getKey();
            final List<Hut> local = entry.getValue();
            final int residentsHere = nearbyHomes.getOrDefault(cell, 0);
            final int vacancies = count(local, Hut::vacant);
            final int currentBeds = local.stream().mapToInt(Hut::beds).sum();
            final int additionalBeds = housingDemand.getOrDefault(cell, 0);
            final BlockPos center = origin.offset(cell.x() * DistrictPlanning.CELL_SIZE + DistrictPlanning.CELL_SIZE / 2, 0,
              cell.z() * DistrictPlanning.CELL_SIZE + DistrictPlanning.CELL_SIZE / 2);
            final List<Hut> nearby = localServices(cells, cell, center);
            final List<Need> needs = new ArrayList<>();
            if (additionalBeds > Math.max(0, currentBeds - residentsHere))
            {
                needs.add(Need.HOUSING);
            }
            if (vacancies > 0)
            {
                needs.add(Need.WORKERS);
            }
            if (residentsHere > 0 && nearby.stream().noneMatch(hut -> hut.active() && producesFood(hut.role())))
            {
                needs.add(Need.FOOD);
            }
            if (local.stream().anyMatch(hut -> hut.district() == DistrictPlanning.Type.INDUSTRIAL || hut.district() == DistrictPlanning.Type.AGRICULTURAL)
                  && nearby.stream().noneMatch(hut -> hut.role().equals("warehouse") || hut.active() && hut.role().equals("deliveryman")))
            {
                needs.add(Need.DELIVERIES);
            }
            if (local.stream().anyMatch(hut -> PRODUCERS.contains(hut.role()))
                  && nearby.stream().noneMatch(hut -> hut.active() && WORKSHOPS.contains(hut.role())))
            {
                needs.add(Need.PRODUCTION);
            }
            if (local.size() >= 2 && !roadCells.contains(cell))
            {
                needs.add(Need.ROADS);
            }
            if (residentsHere >= 4 && nearby.stream().noneMatch(hut -> hut.active() && hasGuards(hut.role())))
            {
                needs.add(Need.DEFENSE);
            }
            if (residentsHere >= 4 && nearby.stream().noneMatch(hut -> hut.active() && PUBLIC_SERVICES.contains(hut.role())))
            {
                needs.add(Need.CARE);
            }
            if (!needs.isEmpty())
            {
                result.add(new LocalNeed(cell, residentsHere, vacancies, List.copyOf(needs)));
            }
        }
        return result.stream().sorted(Comparator.<LocalNeed>comparingInt(need -> need.needs().size()).reversed()
          .thenComparing(Comparator.comparingInt(LocalNeed::residents).reversed()).thenComparingInt(need -> need.cell().x())
          .thenComparingInt(need -> need.cell().z())).toList();
    }

    private static List<Hut> localServices(final Map<DistrictPlanning.Cell, List<Hut>> cells, final DistrictPlanning.Cell cell, final BlockPos center)
    {
        final int span = Math.ceilDiv(SERVICE_REACH, DistrictPlanning.CELL_SIZE);
        final List<Hut> nearby = new ArrayList<>();
        for (int x = cell.x() - span; x <= cell.x() + span; x++)
        {
            for (int z = cell.z() - span; z <= cell.z() + span; z++)
            {
                for (final Hut hut : cells.getOrDefault(new DistrictPlanning.Cell(x, z), List.of()))
                {
                    if (close(center, hut.at(), SERVICE_REACH))
                    {
                        nearby.add(hut);
                    }
                }
            }
        }
        return nearby;
    }

    private static Survey survey(final IColony colony, final ServerLevel level, final List<SiteSelector.Footprint> occupied,
      final List<Hut> huts, final List<BlockPos> roads)
    {
        final var origin = colony.getCenter();
        final int distance = Math.min(64, AutopilotConfig.get(colony, AutopilotConfig.SEARCH_RADIUS_BLOCKS));
        final int roughness = AutopilotConfig.get(colony, AutopilotConfig.MAX_SURFACE_VARIANCE) + 2;
        final List<Hut> builders = huts.stream().filter(hut -> hut.active() && hut.role().equals("builder")).toList();
        final List<Hut> guards = huts.stream().filter(hut -> hut.active() && hasGuards(hut.role())).toList();
        final List<Plot> plots = new ArrayList<>();
        int dry = 0;
        int water = 0;
        int steep = 0;
        int sheltered = 0;
        int unavailable = 0;
        for (final Direction direction : Direction.Plane.HORIZONTAL)
        {
            for (final int radius : new int[]{Math.max(12, distance / 2), distance})
            {
                final BlockPos at = origin.relative(direction, radius);
                if (occupied.stream().anyMatch(box -> box.intersects(at.getX() - PLOT_MARGIN, at.getZ() - PLOT_MARGIN,
                      at.getX() + PLOT_MARGIN, at.getZ() + PLOT_MARGIN)))
                {
                    unavailable++;
                    continue;
                }
                final BlockPos[] columns = {at, at.offset(-PLOT_MARGIN, 0, -PLOT_MARGIN), at.offset(-PLOT_MARGIN, 0, PLOT_MARGIN),
                  at.offset(PLOT_MARGIN, 0, -PLOT_MARGIN), at.offset(PLOT_MARGIN, 0, PLOT_MARGIN)};
                if (java.util.Arrays.stream(columns).anyMatch(pos -> !level.isLoaded(pos)
                      || IColonyManager.getInstance().getColonyByPosFromWorld(level, pos) != colony))
                {
                    unavailable++;
                    continue;
                }
                final int y = sampleHeight(level, at);
                if (y > origin.getY() + 16)
                {
                    sheltered++;
                    continue;
                }
                int min = y;
                int max = y;
                boolean wet = false;
                boolean hazard = false;
                for (final BlockPos column : columns)
                {
                    final int surface = sampleHeight(level, column);
                    min = Math.min(min, surface);
                    max = Math.max(max, surface);
                    final BlockPos ground = column.atY(surface - 1);
                    final var material = level.getBlockState(ground);
                    final var above = level.getBlockState(ground.above());
                    wet |= material.getFluidState().is(net.minecraft.tags.FluidTags.WATER);
                    hazard |= material.isAir() || material.is(Blocks.POWDER_SNOW) || above.is(Blocks.POWDER_SNOW)
                      || material.is(Blocks.MAGMA_BLOCK) || above.is(BlockTags.FIRE)
                      || material.getFluidState().is(net.minecraft.tags.FluidTags.LAVA) || above.getFluidState().is(net.minecraft.tags.FluidTags.LAVA);
                }
                if (hazard)
                {
                    unavailable++;
                }
                else if (wet)
                {
                    water++;
                }
                else if (max - min > roughness)
                {
                    steep++;
                }
                else
                {
                    dry++;
                    final BlockPos site = at.atY(y);
                    plots.add(new Plot(direction, site, nearPosition(site, roads, 32), near(site, builders, 100),
                      near(site, guards, SERVICE_REACH)));
                }
            }
        }
        return new Survey(plots.stream().sorted(Comparator.comparingInt(Plot::quality).reversed()
          .thenComparingInt(plot -> plot.direction().ordinal()).thenComparing(plot -> plot.at())).toList(),
          dry, water, steep, sheltered, unavailable);
    }

    private static int sampleHeight(final ServerLevel level, final BlockPos column)
    {
        final int floor = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
        return SiteSelector.groundHeightBelow(level, column.getX(), column.getZ(), floor);
    }

    private static boolean near(final BlockPos at, final List<Hut> huts, final int distance)
    {
        return huts.stream().anyMatch(hut -> close(at, hut.at(), distance));
    }

    private static boolean nearPosition(final BlockPos at, final List<BlockPos> points, final int distance)
    {
        return points.stream().anyMatch(point -> close(at, point, distance));
    }

    private static boolean close(final BlockPos a, final BlockPos b, final int distance)
    {
        return Math.abs(a.getY() - b.getY()) <= 10 && a.distSqr(b) <= (long) distance * distance;
    }

    private static <T> int count(final Collection<T> items, final java.util.function.Predicate<T> condition)
    {
        return (int) items.stream().filter(condition).count();
    }

    private static String role(final ResourceLocation block)
    {
        return "minecolonies".equals(block.getNamespace()) && block.getPath().startsWith("blockhut")
          ? block.getPath().substring("blockhut".length()) : "";
    }

    private static String label(final String role)
    {
        return switch (role)
        {
            case "deliveryman" -> "Courier's Hut";
            case "guardtower" -> "Guard Tower";
            case "combatacademy" -> "Combat Academy";
            case "cowboy" -> "Cowhand";
            case "rabbithutch" -> "Rabbit Hutch";
            default -> Character.toUpperCase(role.charAt(0)) + role.substring(1);
        };
    }

    private static boolean producesFood(final String role)
    {
        return Family.FARMING.roles.contains(role) && !role.equals("composter") && !role.equals("stable") || role.equals("fisherman");
    }

    private static boolean hasGuards(final String role)
    {
        return role.equals("guardtower") || role.equals("barracks") || role.equals("barrackstower");
    }
}
