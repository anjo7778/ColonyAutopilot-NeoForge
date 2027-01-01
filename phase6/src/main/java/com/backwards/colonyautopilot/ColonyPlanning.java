// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.registry.IBuildingRegistry;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.research.IGlobalResearch;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.research.ILocalResearch;
import com.minecolonies.api.research.ILocalResearchTree;
import com.minecolonies.api.research.IResearchRequirement;
import com.minecolonies.api.research.ResearchBranchType;
import com.minecolonies.api.research.requirements.BuildingAlternatesResearchRequirement;
import com.minecolonies.api.research.requirements.BuildingResearchRequirement;
import com.minecolonies.api.research.requirements.ResearchResearchRequirement;
import com.minecolonies.api.research.util.ResearchConstants;
import com.minecolonies.api.research.util.ResearchState;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

import static com.backwards.colonyautopilot.DependencyResolver.Decision;
import static com.backwards.colonyautopilot.DependencyResolver.State;
import static com.backwards.colonyautopilot.ResearchPlanning.*;

final class ColonyPlanning
{
    private static final int REFRESH_TICKS = 100;
    private static final int DISPLAY_GOALS = 3;
    private static final Comparator<IGlobalResearch> RESEARCH_ORDER = Comparator.comparingInt(IGlobalResearch::getDepth)
      .thenComparing(IGlobalResearch::getBranch).thenComparing(IGlobalResearch::getId);

    static int levelRaisingTarget(final WorkOrderType type, final int target)
    {
        return type == WorkOrderType.BUILD || type == WorkOrderType.UPGRADE ? target : 0;
    }

    private record Options(int lookahead, boolean place, boolean realistic, boolean upgrades, boolean research, boolean fullTree,
                           boolean growth, boolean expansion, boolean noGraves, boolean progression, boolean earlyUniversity,
                           boolean survival, boolean supplyRequests, boolean preflight, boolean hutItems, boolean researchItems,
                           boolean adaptive, boolean endless) {}
    private record Snapshot(long expires, Options options, GrowthProfiles.View profiles, List<Focus> focus) {}

    private final Map<ColonyId, Snapshot> snapshots = new HashMap<>();
    private final Map<ColonyId, String> lastProblem = new HashMap<>();
    private final DistrictPlanning districts = new DistrictPlanning();
    private final SettlementDevelopment development = new SettlementDevelopment();
    private final DevelopmentAgenda agenda = new DevelopmentAgenda();
    private final GrowthDirector growth;
    private final UpgradeDirector upgrades;
    private ColonyEconomy economy;
    private WorkforceDirector workforce;
    private CooperationDirector cooperation;
    private ResearchDirector research;

    void setResearch(final ResearchDirector research)
    {
        this.research = research;
    }

    void setEconomy(final ColonyEconomy economy)
    {
        this.economy = economy;
    }

    void setWorkforce(final WorkforceDirector workforce)
    {
        this.workforce = workforce;
    }

    void setCooperation(final CooperationDirector cooperation)
    {
        this.cooperation = cooperation;
    }

    StrategicForecast.Workforce strategyWorkforce(final IColony colony)
    {
        return workforce == null ? null : workforce.strategyForecast(colony);
    }

    StrategicForecast.Settlement strategySettlement(final IColony colony)
    {
        return development.strategyForecast(colony, economy);
    }

    List<Focus> observedFocus(final IColony colony)
    {
        final Snapshot snapshot = snapshots.get(ColonyAutopilot.colonyKey(colony));
        return snapshot == null || !AutopilotConfig.live(colony, AutopilotConfig.PLAN_RESEARCH)
          || colony.getWorld().getGameTime() > snapshot.expires() + REFRESH_TICKS ? List.of() : snapshot.focus();
    }

    String researchSupplyStatus(final IColony colony)
    {
        return upgrades.researchSupplyStatus(colony);
    }

    ConstructionPreflight constructionForecast()
    {
        return upgrades.constructionPreflight();
    }

    ColonyEconomy economy()
    {
        return economy;
    }

    List<String> workforceStatus(final IColony colony)
    {
        return workforce == null ? List.of() : workforce.status(colony);
    }

    DistrictPlanning.Snapshot districts(final IColony colony)
    {
        return districts.current(colony);
    }

    SettlementDevelopment.DashboardView developmentView(final IColony colony, final boolean allowSurvey)
    {
        return development.dashboardView(colony, economy, allowSurvey);
    }

    ColonyPlanning(final GrowthDirector growth, final UpgradeDirector upgrades)
    {
        this.growth = growth;
        this.upgrades = upgrades;
    }

    void invalidate(final ColonyId colony)
    {
        invalidateReadiness(colony);
        invalidateDistricts(colony);
    }

    void invalidateReadiness(final ColonyId colony)
    {
        snapshots.remove(colony);
    }

    void forget(final ColonyId colony)
    {
        snapshots.remove(colony);
        lastProblem.remove(colony);
        agenda.forget(colony);
        invalidateDistricts(colony);
    }

    void clear()
    {
        snapshots.clear();
        lastProblem.clear();
        districts.clear();
        development.clear();
        agenda.clear();
    }

    ToIntFunction<BlockPos> districtPreference(final IColony colony, final Block hut)
    {
        if (!AutopilotConfig.live(colony, AutopilotConfig.PLAN_DISTRICTS))
        {
            return EmergencyDirector.enabled(colony) ? development.preference(colony, hut, economy) : null;
        }
        final var preferredDistrict = districts.preference(colony, hut);
        final var nearbyServices = development.preference(colony, hut, economy);
        if (preferredDistrict == null)
        {
            return nearbyServices;
        }
        return nearbyServices == null ? preferredDistrict : site ->
          2 * preferredDistrict.applyAsInt(site) + nearbyServices.applyAsInt(site);
    }

    boolean allowsOptionalExpansion(final IColony colony, final Block hut)
    {
        return !AutopilotConfig.live(colony, AutopilotConfig.PLAN_DISTRICTS) || development.allowOptionalExpansion(colony, economy, hut);
    }

    void invalidateDistricts(final ColonyId colony)
    {
        districts.invalidate(colony);
        development.invalidate(colony);
    }

    List<Focus> current(final IColony colony)
    {
        if (!AutopilotConfig.live(colony, AutopilotConfig.PLAN_RESEARCH) || !(colony.getWorld() instanceof ServerLevel level)
              || !level.isLoaded(colony.getCenter()))
        {
            return List.of();
        }
        final ColonyId key = ColonyAutopilot.colonyKey(colony);
        final long now = level.getGameTime();
        final Options options = new Options(AutopilotConfig.get(colony, AutopilotConfig.PLAN_LOOKAHEAD),
          AutopilotConfig.get(colony, AutopilotConfig.PLAN_PLACE_PREREQUISITES), AutopilotConfig.realisticProgression(colony),
          AutopilotConfig.get(colony, AutopilotConfig.AUTO_UPGRADE_ENABLED), AutopilotConfig.get(colony, AutopilotConfig.AUTO_RESEARCH),
          AutopilotConfig.get(colony, AutopilotConfig.RESEARCH_FULL_TREE),
          AutopilotConfig.get(colony, AutopilotConfig.GROWTH_ENABLED), AutopilotConfig.get(colony, AutopilotConfig.EXPANSION_ENABLED),
          AutopilotConfig.get(colony, AutopilotConfig.NO_GRAVES), AutopilotConfig.progressionMode(colony),
          growth.earlyUniversityDue(colony), AutopilotConfig.survivalMode(), AutopilotConfig.researchSupplyRequests(colony),
          AutopilotConfig.get(colony, AutopilotConfig.CONSTRUCTION_PREFLIGHT), AutopilotConfig.requiresHutItem(colony),
          AutopilotConfig.requiresResearchItems(colony), AdaptiveDevelopment.enabled(colony),
          AutopilotConfig.get(colony, AutopilotConfig.ENDLESS_EXPANSION));
        final var profile = growth.growthProfileView(colony);
        final Snapshot saved = snapshots.get(key);
        if (saved != null && now < saved.expires() && saved.options().equals(options) && saved.profiles() == profile)
        {
            return saved.focus();
        }

        final List<Step> steps = new ArrayList<>(profile.steps().stream().filter(step -> step.origin() == null)
          .map(step -> new Step(id(step.hut()), step.name(), step.minCitizens(), step.targetCount(), step.targetLevel())).toList());
        if (options.earlyUniversity())
        {
            steps.addFirst(new Step(id(ModBlocks.blockHutUniversity), "University", 0, 1, 1));
        }
        final var census = colony.getCitizenManager();
        final List<Research> population = !options.adaptive() && !profile.steps().isEmpty() && options.growth() && options.expansion() && options.research()
              && census.getCurrentCitizenCount() >= census.maxCitizensFromResearch() ? ResearchDirector.populationResearch(colony) : List.of();
        final var planner = new ResearchPlanning(new LiveColony(colony, level), true);
        recordProviderStudies(colony, planner);
        final List<Focus> allFocus = new ArrayList<>(planner.plan(steps, options.lookahead(), population));
        if (options.growth() && options.expansion())
        {
            if (options.adaptive())
            {
                AdaptiveDevelopment.observe(colony, level, economy).stream().map(planner::observedNeed).forEach(allFocus::add);
                // A funded workload can need another worker while the current
                // native research ceiling forbids any arrival or birth. In
                // adaptive mode there may be no legacy population step at all;
                // optional background studies can also wait on that workload's
                // operating reserves. Resolve the real cap prerequisite through
                // ordinary paid research, without crossing the server limit.
                if (options.research() && census.getCurrentCitizenCount() >= census.maxCitizensFromResearch()
                      && census.getCurrentCitizenCount() < com.minecolonies.core.MineColonies.getConfig().getServer().maxCitizenPerColony.get())
                {
                    final String labor = AdaptiveDevelopment.populationResearchDemand(colony, level);
                    if (labor != null)
                    {
                        final var capacity = planner.observedPopulation(ResearchDirector.populationResearch(colony), labor);
                        if (capacity != null) { allFocus.add(capacity); }
                    }
                }
            }
            int ready = 0;
            int blocked = 0;
            for (final var step : profile.steps())
            {
                final var goal = step.origin();
                if (goal == null || GrowthProfiles.satisfied(colony, goal))
                {
                    continue;
                }
                final var focus = planner.profile(goal, GrowthProfiles.hold(colony, goal),
                  GrowthProfiles.standing(colony, goal.hut(), 0, goal.region(), List.of()) > 0,
                  site -> goal.region() == null || goal.region().contains(site));
                if (focus.decision().state() == State.ACTION || focus.decision().state() == State.IN_PROGRESS)
                {
                    if (++ready <= options.lookahead())
                    {
                        allFocus.add(focus);
                    }
                }
                else if (++blocked <= options.lookahead())
                {
                    allFocus.add(focus);
                }
                if (ready >= options.lookahead() && blocked >= options.lookahead())
                {
                    break;
                }
            }
        }
        if (options.adaptive() && options.growth() && options.expansion() && options.research() && options.endless())
        {
            allFocus.addAll(agenda.observe(colony, research, planner, economy, List.copyOf(allFocus)));
        }
        final List<Focus> focus;
        if (options.adaptive())
        {
            final var actions = new java.util.HashSet<Action>();
            focus = allFocus.stream().sorted(Comparator.comparingInt(Focus::priority).reversed())
              .filter(entry -> entry.decision().action() == null || entry.decision().action() instanceof Place
                || actions.add(entry.decision().action())).toList();
        }
        else
        {
            focus = List.copyOf(allFocus);
        }
        snapshots.put(key, new Snapshot(now + REFRESH_TICKS, options, profile, focus));
        PlanningGraph.record(level, colony.getID(), planner.dependencyGraph(now));
        final String problem = focus.stream().filter(entry -> entry.decision().state() == State.BLOCKED)
          .map(ColonyPlanning::describe).findFirst().orElse(null);
        if (problem == null)
        {
            lastProblem.remove(key);
        }
        else if (!problem.equals(lastProblem.put(key, problem)))
        {
            ColonyAutopilot.LOGGER.warn("[{}] {}", colony.getName(), problem);
        }
        return focus;
    }

    List<Focus> refreshStrategyChoices(final IColony colony)
    {
        snapshots.remove(ColonyAutopilot.colonyKey(colony));
        return current(colony);
    }

    private static void recordProviderStudies(final IColony colony, final ResearchPlanning planner)
    {
        final var orders = AddonRuntime.store(colony);
        if (orders == null) { return; }
        int recorded = 0;
        for (final var entry : orders.entries(colony.getID()))
        {
            if (entry.result().state().terminal() || !(AddonRuntime.unwrap(entry.request().objective())
                  instanceof com.backwards.colonyautopilot.api.AddonApi.Research study)) { continue; }
            final State evidence = switch (entry.result().state())
            {
                case STARTED -> State.IN_PROGRESS;
                case BLOCKED -> State.BLOCKED;
                default -> State.WAIT;
            };
            planner.recordProviderStudy(entry.key().owner(), entry.key().id(), new Research(study.branch(), study.study()),
              entry.request().priority(), evidence, entry.result().detail());
            if (++recorded == AddonOrders.MAX_PER_OWNER) { break; }
        }
    }

    List<String> status(final IColony colony)
    {
        final List<String> citizenStatus = new ArrayList<>();
        citizenStatus.addAll(StrategicGovernor.status(colony));
        citizenStatus.addAll(ToolIncidents.lines(colony));
        if (EmergencyDirector.enabled(colony))
        {
            citizenStatus.addAll(EmergencyDirector.status(colony));
            citizenStatus.addAll(EmergencyDefense.assess(colony).report());
            citizenStatus.addAll(development.publicServiceStatus(colony, economy));
            if (economy != null)
            {
                citizenStatus.addAll(economy.emergencySupplyStatus(colony));
            }
        }
        citizenStatus.addAll(districts.status(colony));
        if (AutopilotConfig.live(colony, AutopilotConfig.PLAN_DISTRICTS))
        {
            citizenStatus.addAll(development.status(colony, economy));
        }
        citizenStatus.addAll(UpgradeFootprints.status(colony));
        if (cooperation != null)
        {
            citizenStatus.addAll(cooperation.status(colony));
        }
        if (workforce != null)
        {
            citizenStatus.addAll(workforce.status(colony));
        }
        citizenStatus.addAll(WorkplaceCommissioning.status(colony));
        citizenStatus.addAll(CoordinatedSites.status(colony));
        citizenStatus.addAll(TrafficFeedback.status(colony));
        citizenStatus.addAll(FoundingSupplies.status(colony));
        if (growth != null) { citizenStatus.addAll(growth.hutItemStatus(colony)); }
        final String graphIssue = PlanningGraph.saveIssue(colony);
        if (graphIssue != null) { citizenStatus.add(graphIssue); }
        if (!AutopilotConfig.live(colony, AutopilotConfig.PLAN_RESEARCH))
        {
            final List<String> lines = new ArrayList<>(citizenStatus);
            lines.add("Research planning is off");
            return List.copyOf(lines);
        }
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            return List.of("Research planning is waiting for the colony to load");
        }
        final List<Focus> focus = current(colony);
        final List<String> lines = new ArrayList<>(focus.stream().limit(DISPLAY_GOALS).map(ColonyPlanning::describe).toList());
        final var graph = PlanningGraph.lastSaved(colony);
        if (graph != null && !graph.goals().isEmpty())
        {
            lines.add("Saved dependencies · " + graph.goals().size() + " goals · " + graph.nodes().size() + " nodes · reviewed at tick "
              + graph.observedAt() + (graph.limited() ? " · observation limit reached" : ""));
        }
        if (AdaptiveDevelopment.enabled(colony))
        {
            lines.addFirst("Needs-driven development · " + (focus.isEmpty() ? "no verified work is needed" : "priorities from colony observations and selected goals"));
        }
        if (AutopilotConfig.survivalMode())
        {
            lines.addFirst("Survival Mode is active");
        }
        if (focus.isEmpty())
        {
            lines.add("Research planning has no eligible goal waiting on prerequisites");
        }
        lines.addAll(citizenStatus);
        final String supply = upgrades.researchSupplyStatus(colony);
        if (supply != null && AutopilotConfig.get(colony, AutopilotConfig.AUTO_RESEARCH) && AutopilotConfig.researchSupplyRequests(colony))
        {
            lines.add(supply);
        }
        if (economy != null)
        {
            lines.addAll(economy.status(colony));
        }
        if (AutopilotConfig.get(colony, AutopilotConfig.CONSTRUCTION_PREFLIGHT) && AutopilotConfig.realisticProgression(colony))
        {
            final var forecast = upgrades.constructionPreflight();
            focus.stream().map(entry -> entry.decision().action()).filter(Order.class::isInstance).map(Order.class::cast)
              .map(order -> colony.getServerBuildingManager().getBuilding(order.site())).filter(java.util.Objects::nonNull)
              .map(hut -> forecast.unavailableStatus(colony, hut)).filter(java.util.Objects::nonNull)
              .distinct().limit(1).forEach(lines::add);
        }
        focus.stream().filter(entry -> entry.decision().state() == State.BLOCKED).map(ColonyPlanning::describe).findFirst()
          .filter(problem -> !lines.contains(problem)).ifPresent(lines::add);
        final String hold = BuilderCap.holdText(colony);
        if (!hold.isEmpty())
        {
            lines.add(hold);
        }
        return List.copyOf(lines);
    }

    private static String describe(final Focus focus)
    {
        return focus.goal() + " → " + focus.decision().reason();
    }

    static ResourceLocation id(final Block hut)
    {
        return BuiltInRegistries.BLOCK.getKey(hut);
    }

    static boolean unlocked(final IColony colony, final Block hut, final int level)
    {
        return switch (ProviderProgression.building(colony, hut, level))
        {
            case ALLOW -> true;
            case DENY -> false;
            case NATIVE -> nativeUnlocked(colony, hut, level);
        };
    }

    static boolean nativeUnlocked(final IColony colony, final Block hut, final int level)
    {
        final ResourceLocation effect = colony.getResearchManager().getResearchEffectIdFrom(hut);
        return !IGlobalResearchTree.getInstance().hasResearchEffect(effect)
          || effectAllows(colony.getResearchManager().getResearchEffects().getEffectStrength(effect), level);
    }

    static boolean effectAllows(final double strength, final int level)
    {
        return strength >= 1 && strength > level - 1;
    }

    private final class LiveColony implements ResearchPlanning.Colony
    {
        private final IColony colony;
        private final ServerLevel level;
        private final IGlobalResearchTree tree = IGlobalResearchTree.getInstance();
        private final ILocalResearchTree local;
        private final Map<ResourceLocation, List<Hut>> huts = new HashMap<>();
        private final Map<ResourceLocation, Integer> counts = new HashMap<>();
        private final Map<BlockPos, Hut> byPos = new HashMap<>();
        private final Map<BlockPos, WorkOrderBuilding> orders = new HashMap<>();
        private final Map<Research, Technology> technologies = new HashMap<>();
        private final Map<Research, StudyObservation> studyObservations = new HashMap<>();
        private final List<BuildingUniversity> universities;

        private record StudyObservation(int researchers, boolean slot, boolean materialsChecked, String shortage) {}
        private final int citizens;

        LiveColony(final IColony colony, final ServerLevel level)
        {
            this.colony = colony;
            this.level = level;
            local = colony.getResearchManager().getResearchTree();
            universities = ResearchDirector.researchUniversities(colony);
            citizens = colony.getCitizenManager().getCurrentCitizenCount();
            for (final WorkOrderBuilding order : colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class))
            {
                if (order.getWorkOrderType() != WorkOrderType.REMOVE)
                {
                    orders.put(order.getLocation(), order);
                }
            }
            for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values())
            {
                final ResourceLocation type = id(building.getBuildingType().getBuildingBlock());
                counts.merge(type, 1, Integer::sum);
                if (UpgradeDirector.tornDown(building))
                {
                    continue;
                }
                final BlockPos site = building.getID();
                final WorkOrderBuilding order = orders.get(site);
                final int target = order == null ? 0 : levelRaisingTarget(order.getWorkOrderType(), order.getTargetLevel());
                final Hut hut = new Hut(type, site, building.getBuildingLevel(), building.getMaxBuildingLevel(), target,
                  !building.getAllAssignedCitizen().isEmpty(), upgrades.planningParked(colony, site));
                huts.computeIfAbsent(type, ignored -> new ArrayList<>()).add(hut);
                byPos.put(site, hut);
            }
        }

        @Override public List<Hut> huts(final ResourceLocation type) { return huts.getOrDefault(type, List.of()); }
        @Override public Hut hut(final BlockPos pos) { return byPos.get(pos); }
        @Override public int citizens() { return citizens; }
        @Override public ResourceLocation townHall() { return id(ModBlocks.blockHutTownHall); }
        @Override public ResourceLocation builderHut() { return id(ModBlocks.blockHutBuilder); }
        @Override public boolean upgradesEnabled() { return AutopilotConfig.get(colony, AutopilotConfig.AUTO_UPGRADE_ENABLED); }

        @Override
        public int count(final ResourceLocation type)
        {
            return counts.getOrDefault(type, 0) + (type.equals(id(ModBlocks.blockHutGuardTower))
              ? counts.getOrDefault(id(ModBlocks.blockHutBarracks), 0) : 0);
        }

        @Override
        public boolean waived(final ResourceLocation type)
        {
            return GrowthProfiles.excluded(colony, type) || growth.planningWaived(colony, BuiltInRegistries.BLOCK.get(type));
        }

        @Override
        public boolean canBuild(final BlockPos builder, final BlockPos site)
        {
            return builder.distSqr(site) <= SiteSelector.BUILDER_RANGE_SQ;
        }

        @Override
        public String siteHold(final Hut hut)
        {
            if (hut.type().equals(townHall()) && !growth.hallRungAvailable(colony, hut.level()))
            {
                return "is waiting for the Town Hall's next population milestone";
            }
            final IBuilding building = colony.getServerBuildingManager().getBuilding(hut.pos());
            if (AdaptiveDevelopment.enabled(colony) && (!level.isLoaded(hut.pos()) || DashboardSiteSettings.protectedBuilding(colony, hut.pos())))
            {
                return "is unloaded or protected by a colony manager";
            }
            if (building instanceof BuildingUniversity && hut.level() == 0)
            {
                final String staffing = GrowthDirector.universityStaffingHold(colony);
                if (staffing != null)
                {
                    return "needs " + staffing;
                }
            }
            final WorkOrderBuilding order = orders.get(hut.pos());
            if (AdaptiveDevelopment.enabled(colony) && hut.level() == 0 && !hut.type().equals(townHall()) && order == null
                  && !StrategicGovernor.managedPlacement(colony, hut.pos(), hut.type()))
            {
                return "needs a player-issued work order for this manual placement";
            }
            if (order != null && order.getWorkOrderType() == WorkOrderType.REPAIR)
            {
                return "is waiting for repairs to finish before it can be upgraded" + orderProgress(hut.pos());
            }
            return building == null ? "no longer exists" : upgrades.planningSiteHold(colony, building);
        }

        @Override
        public String materialHold(final Hut hut)
        {
            final IBuilding building = colony.getServerBuildingManager().getBuilding(hut.pos());
            return building == null ? "the building no longer exists" : upgrades.materialHold(colony, building);
        }

        @Override
        public boolean builderNeedsMissingWorkshop(){
            var crews=colony.getServerBuildingManager().getBuildings().values().stream()
                .filter(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder.class::isInstance)
                .filter(b->!b.isDeconstructed() && !b.getAllAssignedCitizen().isEmpty()).toList();
            return !crews.isEmpty() && crews.stream().allMatch(b->upgrades.constructionPreflight().heldBuilderUpgrade(colony,b,level.getGameTime()));
        }

        @Override
        public List<Observation> materialEvidence(final Hut hut, final String id)
        {
            final IBuilding building = colony.getServerBuildingManager().getBuilding(hut.pos());
            final var bill = building == null ? null : upgrades.constructionPreflight().checkedMaterials(colony, building);
            if (bill == null) { return List.of(); }
            final List<Observation> facts = new ArrayList<>();
            facts.add(new Observation(id + "/materials", "Blueprint materials are available for admission review",
              bill.missing().isEmpty() ? State.DONE : State.WAIT,
              bill.missing().isEmpty() ? "The current blueprint bill is covered" : "The current blueprint bill is short"));
            int index = 0;
            for (final var entry : bill.needed().entrySet())
            {
                if (index >= 64)
                {
                    facts.add(new Observation(id + "/materials/remaining", bill.needed().size() - index + " additional material lines in the native estimate"));
                    break;
                }
                final var stack = entry.getKey().getItemStack();
                final int missing = bill.missing().getOrDefault(entry.getKey(), 0);
                facts.add(new Observation(id + "/materials/" + BuiltInRegistries.ITEM.getKey(stack.getItem()) + "/" + index++,
                  entry.getValue() + " × " + stack.getHoverName().getString(), missing == 0 ? State.DONE : State.WAIT,
                  missing == 0 ? "Verified against current stock" : "Missing " + missing));
            }
            return List.copyOf(facts);
        }

        @Override
        public String name(final ResourceLocation type)
        {
            return BuiltInRegistries.BLOCK.getOptional(type).map(block -> block.getName().getString()).orElse(type.toString());
        }

        @Override
        public boolean unlocked(final ResourceLocation type, final int target)
        {
            return ColonyPlanning.unlocked(colony, BuiltInRegistries.BLOCK.get(type), target);
        }

        @Override
        public String unlockHold(final ResourceLocation type, final int target)
        {
            return ProviderProgression.buildingHold(colony, BuiltInRegistries.BLOCK.get(type), target);
        }

        private int requiredUniversityLevel(final int depth)
        {
            // MineColonies lets a University at its blueprint maximum research all depths.
            return Math.max(1, huts(id(ModBlocks.blockHutUniversity)).stream().mapToInt(Hut::maxLevel)
              .filter(max -> max > 0).map(max -> Math.min(max, depth)).min().orElse(Math.min(5, depth)));
        }

        @Override
        public List<Research> unlocks(final ResourceLocation type, final int target)
        {
            final ResourceLocation id = colony.getResearchManager().getResearchEffectIdFrom(BuiltInRegistries.BLOCK.get(type));
            final var sources = tree.getResearchForEffect(id);
            if (sources == null)
            {
                return List.of();
            }
            return sources.stream().filter(research -> ProviderResearch.available(colony, research.getBranch(), research.getId()))
              .filter(research -> research.getEffects().stream().anyMatch(effect -> id.equals(effect.getId())
              && effectAllows(effect.getEffect(), target))).sorted(RESEARCH_ORDER)
              .map(research -> new Research(research.getBranch(), research.getId())).toList();
        }

        @Override
        public Technology technology(final Research key)
        {
            return technologies.computeIfAbsent(key, this::inspectResearch);
        }

        @Override
        public List<List<Need>> declaredResearch(final Research key)
        {
            final IGlobalResearch research = tree.getResearch(key.branch(), key.id());
            if (research == null) { return List.of(); }
            final List<List<Need>> declared = new ArrayList<>();
            if (research.getParent() != null) { declared.add(List.of(new Research(key.branch(), research.getParent()))); }
            final boolean autostarts = research.isAutostart() && research.getCostList().isEmpty();
            if (!autostarts || tree.getBranchData(key.branch()).getType() != ResearchBranchType.UNLOCKABLES)
            {
                declared.add(List.of(new BuildingLevel(id(ModBlocks.blockHutUniversity), autostarts ? research.getDepth()
                  : requiredUniversityLevel(research.getDepth()), false)));
            }
            for (final IResearchRequirement entry : research.getResearchRequirements()) { declared.add(requirement(entry)); }

            final String study = ResearchGraphTrace.key(key);
            final StudyObservation checked = studyObservations.get(key);
            final String shortage = checked == null ? null : checked.shortage();
            for (int index = 0; index < research.getCostList().size(); index++)
            {
                final var ingredient = research.getCostList().get(index);
                final var accepted = ingredient.getItems();
                final int choices = accepted == null ? 0 : accepted.length;
                final String item = choices == 1 ? BuiltInRegistries.ITEM.getKey(accepted[0].getItem()).toString()
                  : "study ingredients (" + choices + " listed items)";
                final String title = "Current supply must cover " + ingredient.count() + " × " + item;
                final State state = checked == null || !checked.materialsChecked() ? null : shortage == null ? State.DONE
                  : research.getCostList().size() == 1 ? State.WAIT : null;
                declared.add(List.of(new Observation(study + "/materials/" + index, title, state,
                  state == State.WAIT ? shortage : "")));
            }
            if (!autostarts)
            {
                declared.add(List.of(new Observation(study + "/researcher", "Eligible University researcher available",
                  checked == null ? null : checked.researchers() > 0 ? State.DONE : State.WAIT,
                  checked == null ? "" : checked.researchers() + " eligible native researchers")));
                declared.add(List.of(new Observation(study + "/slot", "Native University research slot available",
                  checked == null ? null : checked.slot() ? State.DONE : State.WAIT,
                  checked == null ? "" : checked.slot() ? "A native slot is available" : "No eligible native slot")));
                if (research.getCostList().size() > 1)
                {
                    declared.add(List.of(new Observation(study + "/supply", "All native research costs covered",
                      checked == null || !checked.materialsChecked() ? null : shortage == null ? State.DONE : State.WAIT,
                      shortage == null ? "" : shortage)));
                }
            }
            return List.copyOf(declared);
        }

        private Technology inspectResearch(final Research key)
        {
            final IGlobalResearch research = tree.getResearch(key.branch(), key.id());
            if (research == null)
            {
                return new Technology(Decision.blocked("research definition " + key.id() + " is missing"));
            }
            final String name = MutableComponent.create(research.getName()).getString();
            final ILocalResearch entry = local.getResearch(key.branch(), key.id());
            if (entry != null && entry.getState() == ResearchState.FINISHED)
            {
                return new Technology(Decision.done());
            }
            if (entry != null)
            {
                return new Technology(Decision.inProgress(name + " is in progress"
                  + (universities.stream().noneMatch(university -> ResearchDirector.researcherCount(university) > 0)
                    ? " and needs a University researcher" : "")));
            }
            final String authorization = ProviderResearch.admissionHold(colony, null, key.branch(), key.id());
            if (authorization != null) { return new Technology(Decision.blocked(authorization)); }
            if (ProviderResearch.owner(colony, key.branch(), key.id()) != null)
            {
                final String definition = ProviderResearch.definitionHold(research);
                if (definition != null) { return new Technology(Decision.blocked(definition)); }
            }
            final ResourceLocation parentId = research.getParent();
            if (parentId != null)
            {
                final IGlobalResearch parent = tree.getResearch(key.branch(), parentId);
                if (parent != null && parent.hasOnlyChild() && parent.getChildren().stream().anyMatch(child ->
                  !child.equals(key.id()) && local.getResearch(key.branch(), child) != null))
                {
                    return new Technology(Decision.blocked(name + " is locked by the colony's choice at " + parentId));
                }
                if (parent != null && parent.hasOnlyChild() && !ResearchDirector.hasStandingChoice(colony, key.id()))
                {
                    return new Technology(Decision.waitFor(name + " needs a player or configured choice at " + parentId));
                }
            }
            if (research.getDepth() >= ResearchConstants.MAX_DEPTH && local.branchFinishedHighestLevel(key.branch()))
            {
                return new Technology(Decision.blocked(name + " is locked by the colony's existing capstone"));
            }
            if (research.getDepth() >= ResearchConstants.MAX_DEPTH && !ResearchDirector.hasStandingChoice(colony, key.id()))
            {
                return new Technology(Decision.waitFor(name + " needs a player or configured capstone choice"));
            }

            final List<List<Need>> requirements = new ArrayList<>();
            if (parentId != null)
            {
                requirements.add(List.of(new Research(key.branch(), parentId)));
            }
            final boolean autostarts = research.isAutostart() && research.getCostList().isEmpty();
            final boolean requiresUniversity = !autostarts
              || tree.getBranchData(key.branch()).getType() != ResearchBranchType.UNLOCKABLES;
            final int depth = requiredUniversityLevel(research.getDepth());
            final boolean hasUniversity = universities.stream().anyMatch(university -> autostarts ? university.getBuildingLevel() >= research.getDepth()
              : research.canDisplay(ResearchDirector.universityResearchDepth(university)));
            if (requiresUniversity && !hasUniversity)
            {
                requirements.add(List.of(new BuildingLevel(id(ModBlocks.blockHutUniversity), autostarts ? research.getDepth() : depth, false)));
            }
            for (final IResearchRequirement requirement : research.getResearchRequirements())
            {
                if (!requirement.isFulfilled(colony))
                {
                    requirements.add(requirement(requirement));
                }
            }
            return new Technology(() -> ready(key, research, name, autostarts), List.copyOf(requirements));
        }

        private Decision<Action> ready(final Research key, final IGlobalResearch research, final String name, final boolean autostarts)
        {
            if (autostarts)
            {
                return Decision.inProgress(name + " starts automatically through MineColonies");
            }
            if (!AutopilotConfig.get(colony, AutopilotConfig.AUTO_RESEARCH))
            {
                return Decision.waitFor(name + " needs research (research.autoResearch is off)");
            }
            if (universities.isEmpty())
            {
                return Decision.waitFor(name + " needs a working University");
            }
            final int running = local.getResearchInProgress().size();
            final var supplied = AutopilotConfig.requiresResearchItems(colony) && AutopilotConfig.researchSupplyRequests(colony)
              ? ResearchDirector.suppliedUniversity(colony, universities, research, local, running) : null;
            final BuildingUniversity university = supplied != null ? supplied.university()
              : ResearchDirector.researchUniversity(universities, research, local);
            if (university == null)
            {
                return Decision.waitFor(name + " is waiting for MineColonies' research eligibility checks");
            }
            final int workers = ResearchDirector.researcherCount(university);
            final boolean slot = ResearchDirector.hasResearchSlot(university.getBuildingLevel(), workers, running);
            studyObservations.put(key, new StudyObservation(workers, slot, false, null));
            return readyToStudy(key, name, workers, slot, () -> {
                final String shortage = supplied == null ? ResearchDirector.planningShortage(colony, university, research)
                  : ResearchDirector.planningShortage(colony, research, supplied.readiness().shortage());
                studyObservations.put(key, new StudyObservation(workers, slot, true, shortage));
                return shortage;
            });
        }

        private List<Need> requirement(final IResearchRequirement requirement)
        {
            if (requirement instanceof ResearchResearchRequirement cross)
            {
                final IGlobalResearch needed = tree.getResearch(cross.getResearchId());
                return List.of(new Research(needed == null ? cross.getResearchId() : needed.getBranch(), cross.getResearchId()));
            }
            if (requirement instanceof BuildingResearchRequirement building)
            {
                final var entry = IBuildingRegistry.getInstance().get(building.getBuilding());
                if (entry == null)
                {
                    return List.of(new External("building type " + building.getBuilding() + " is unavailable"));
                }
                final ResourceLocation hut = id(entry.getBuildingBlock());
                // MineColonies shares a requirement class for both types and exposes the distinction in the description key.
                final var contents = building.getDesc().getContents();
                final String key = contents instanceof TranslatableContents translated ? translated.getKey() : "";
                final boolean total = switch (key)
                {
                    case "com.minecolonies.coremod.research.requirement.building.single.level" -> false;
                    case "com.minecolonies.coremod.research.requirement.building.level" -> true;
                    default -> !colony.getCommonBuildingManager().hasBuilding(building.getBuilding(), building.getBuildingLevel(), false);
                };
                return List.of(new BuildingLevel(hut, building.getBuildingLevel(), total));
            }
            if (requirement instanceof BuildingAlternatesResearchRequirement alternates)
            {
                return alternates.getBuildings().stream().sorted().map(type -> buildingNeed(type, alternates.getBuildingLevel(), true)).toList();
            }
            return List.of(new External("MineColonies requirement pending: " + requirement.getDesc().getString()));
        }

        private Need buildingNeed(final ResourceLocation type, final int target, final boolean total)
        {
            final var building = IBuildingRegistry.getInstance().get(type);
            return building == null ? new External("building type " + type + " is unavailable")
              : new BuildingLevel(id(building.getBuildingBlock()), target, total);
        }

        @Override
        public Decision<Action> placement(final ResourceLocation type)
        {
            final Block block = BuiltInRegistries.BLOCK.get(type);
            if (GrowthProfiles.excluded(colony, type))
            {
                return Decision.waitFor("the colony's growth profile excludes " + name(type));
            }
            if (block == ModBlocks.blockHutBarracksTower)
            {
                return Decision.waitFor("Barracks Towers must be placed through their parent Barracks");
            }
            final String hold = growth.prerequisitePlacementHold(colony, level, block);
            return hold == null ? Decision.act(new Place(type), "place " + name(type) + " for colony development")
              : Decision.waitFor(name(type) + " needs " + hold);
        }

        @Override
        public String orderProgress(final BlockPos site)
        {
            return upgrades.planningOrderProgress(colony, orders.get(site));
        }
    }
}
