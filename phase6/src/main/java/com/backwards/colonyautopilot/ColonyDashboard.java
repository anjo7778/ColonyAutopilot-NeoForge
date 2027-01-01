// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.colonyEvents.IColonyRaidEvent;
import com.minecolonies.api.colony.workorders.IServerWorkOrder;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderDecoration;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.stream.Collectors;

/** Read-only views of native colony state and the existing planners' most recent observations. */
public final class ColonyDashboard
{
    public static final int SECTION_LIMIT = 6;
    public static final int LINE_LIMIT = 8;
    public static final int MARKER_LIMIT = 184;
    public static final int TEXT_LIMIT = 240;
    private static final int NATIVE_LIMIT = 512;
    private static final int ORDER_MARKERS = 20;
    private static final int ROAD_MARKERS = 24;
    private static final int CACHE_TICKS = 40;
    private static final Map<IColony, Cached> CACHE = new WeakHashMap<>();
    private static final Map<IColony, Summary> SUMMARIES = new WeakHashMap<>();

    public record Section(String title, List<String> lines)
    {
        public Section
        {
            title = cut(title);
            lines = lines.stream().filter(line -> line != null && !line.isBlank()).limit(LINE_LIMIT).map(ColonyDashboard::cut).toList();
        }
    }

    /**
     * District/protected regions use opposite corners. Roads, bridges and tunnels may use line endpoints.
     * Other features are points at their recorded coordinates.
     */
    public record Marker(String kind, BlockPos position, BlockPos end, String title, String detail)
    {
        public Marker
        {
            kind = cut(kind);
            position = position.immutable();
            end = end.immutable();
            title = cut(title);
            detail = cut(detail);
        }
    }

    public record Snapshot(BlockPos origin, List<Section> sections, List<Marker> markers)
    {
        public Snapshot
        {
            origin = origin.immutable();
            sections = sections.stream().limit(SECTION_LIMIT).toList();
            markers = markers.stream().limit(MARKER_LIMIT).toList();
        }
    }

    private record Cached(long sampledAt, Snapshot view) {}
    private record Summary(long sampledAt, List<String> lines) {}

    private ColonyDashboard() {}

    static void subscribeToMineColonies()
    {
        final var events = com.minecolonies.api.IMinecoloniesAPI.getInstance().getEventBus();
        events.subscribe(com.minecolonies.api.eventbus.events.colony.buildings.BuildingAddedModEvent.class, event -> invalidate(event.getColony()));
        events.subscribe(com.minecolonies.api.eventbus.events.colony.buildings.BuildingRemovedModEvent.class, event -> invalidate(event.getColony()));
        events.subscribe(com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent.class, event -> invalidate(event.getColony()));
        events.subscribe(com.minecolonies.api.eventbus.events.colony.citizens.CitizenJobChangedModEvent.class, event -> {
            if (event.getCitizen() instanceof com.minecolonies.api.colony.ICitizenData citizen) { ToolIncidents.requested(citizen); }
            invalidate(event.getColony());
        });
    }

    public static Snapshot capture(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            CACHE.remove(colony);
            SUMMARIES.remove(colony);
            return new Snapshot(colony.getCenter(), List.of(new Section("Strategy", List.of("Waiting for the colony center to load."))), List.of());
        }
        final long now = level.getGameTime();
        final Cached previous = CACHE.get(colony);
        if (previous != null && now >= previous.sampledAt() && now - previous.sampledAt() < CACHE_TICKS
              && previous.view().origin().equals(colony.getCenter()))
        {
            return previous.view();
        }
        try (var trace = ColonyJobTrace.begin("dashboard refresh"))
        {
            final Observation data = observation(colony, true);
            final var snapshot = new Snapshot(colony.getCenter(), sections(data), markers(data, level));
            CACHE.put(colony, new Cached(now, snapshot));
            LedgerFreshness.record(colony, now, data.economy(), data.logistics(), data.production(), data.settlement(), data.defense());
            SUMMARIES.put(colony, new Summary(now, sectionHeadings(snapshot.sections())));
            return snapshot;
        }
    }

    static void invalidate(final IColony colony)
    {
        if (colony == null) { return; }
        CACHE.remove(colony);
        SUMMARIES.remove(colony);
        com.backwards.colonyautopilot.net.LiveDashboardPayloads.invalidate(colony);
    }

    public static int sampleAge(final IColony colony)
    {
        final var cached = CACHE.get(colony);
        return cached == null || !(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter())
          ? 0 : (int) Math.clamp(level.getGameTime() - cached.sampledAt(), 0, Integer.MAX_VALUE);
    }

    static List<String> summaries(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            return List.of("Waiting for the colony center to load.");
        }
        final long now = level.getGameTime();
        final var previous = SUMMARIES.get(colony);
        if (previous != null && now >= previous.sampledAt() && now - previous.sampledAt() < CACHE_TICKS)
        {
            return previous.lines();
        }
        final var data = observation(colony, false);
        final var lines = sectionHeadings(sections(data));
        SUMMARIES.put(colony, new Summary(now, lines));
        return lines;
    }

    static String populationSummary(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            return "Waiting for the colony center to load.";
        }
        final long now = level.getGameTime();
        final var previous = SUMMARIES.get(colony);
        if (previous != null && now >= previous.sampledAt() && now - previous.sampledAt() < CACHE_TICKS)
        {
            return previous.lines().getFirst();
        }
        return "Population · " + populationHeadline(colony, colony.getServerBuildingManager().getBuildings().values());
    }

    private static List<String> sectionHeadings(final List<Section> sections)
    {
        return sections.stream()
          .filter(section -> !section.lines().isEmpty()).map(section -> section.title() + " · " + section.lines().getFirst()).toList();
    }

    private record Observation(IColony colony, GrowthDirector growth, ColonyPlanning planning, ColonyEconomy economy,
                               Collection<IBuilding> buildings, Collection<IServerWorkOrder> orders, List<ResearchPlanning.Focus> focus,
                               ColonyLogistics.Snapshot logistics, StrategicForecast.Economy production,
                               SettlementDevelopment.DashboardView settlement, EmergencyDefense.Assessment defense,
                               List<ConstructionPreflight.Project> future) {}

    private static Observation observation(final IColony colony, final boolean full)
    {
        final GrowthDirector growth = GrowthDirector.active();
        final ColonyPlanning planning = growth == null ? null : growth.colonyPlanning();
        final ColonyEconomy economy = planning == null ? null : planning.economy();
        final Collection<IBuilding> buildings = colony.getServerBuildingManager().getBuildings().values();
        final Collection<IServerWorkOrder> orders = colony.getWorkManager().getWorkOrders().values();
        return new Observation(colony, growth, planning, economy, buildings, orders, planning == null || !full ? List.of() : planning.observedFocus(colony),
          economy == null ? null : economy.dashboardLogistics(colony, full), economy == null ? null : economy.strategyForecast(colony),
          planning == null ? null : planning.developmentView(colony, full), EmergencyDefense.dashboardAssessment(colony, full),
          planning == null || !full ? List.of() : planning.constructionForecast().upcoming(colony, 8));
    }

    private static List<Section> sections(final Observation data)
    {
        return List.of(population(data), research(data), production(data), construction(data), defense(data), strategy(data));
    }

    private static Section population(final Observation data)
    {
        final var manager = data.colony().getCitizenManager();
        final long paused = manager.getCitizens().stream().limit(NATIVE_LIMIT)
          .filter(citizen -> !citizen.isChild() && citizen.getJob() != null && citizen.isPaused()).count();
        final List<String> lines = new ArrayList<>();
        lines.add(populationHeadline(data.colony(), data.buildings()));
        lines.add(paused + " paused workers · native population cap " + manager.getMaxCitizens() + " · research cap "
          + (int) manager.maxCitizensFromResearch());
        if (data.planning() != null)
        {
            final var workforce = data.planning().strategyWorkforce(data.colony());
            if (workforce != null)
            {
                lines.add("Staffing forecast · " + workforce.vacancies() + " essential vacancies · " + workforce.availableAdults()
                  + " available adults · reserve " + workforce.reserve());
            }
            final var status = data.planning().workforceStatus(data.colony());
            status.stream().filter(line -> line.startsWith("Workforce") || line.startsWith("Citizen wellbeing")).limit(2).forEach(lines::add);
            status.stream().filter(line -> startsWithAny(line, "Education", "Training", "Internship", "Apprentice", "Careers"))
              .limit(3).forEach(lines::add);
        }
        return new Section("Population", lines);
    }

    private static String populationHeadline(final IColony colony, final Collection<IBuilding> buildings)
    {
        final var manager = colony.getCitizenManager();
        int observed = 0;
        int adults = 0;
        int employed = 0;
        for (final var citizen : manager.getCitizens())
        {
            if (observed >= NATIVE_LIMIT)
            {
                break;
            }
            observed++;
            if (!citizen.isChild())
            {
                adults++;
                if (citizen.getJob() != null && citizen.getWorkBuilding() != null)
                {
                    employed++;
                }
            }
        }
        final int freeBeds = buildings.stream().limit(NATIVE_LIMIT).filter(building -> building.getBuildingLevel() > 0 && !building.isDeconstructed())
          .flatMap(building -> building.getModules(LivingBuildingModule.class).stream())
          .mapToInt(module -> Math.max(0, module.getModuleMax() - module.getAssignedCitizen().size())).sum();
        final boolean partial = observed < manager.getCurrentCitizenCount() || buildings.size() > NATIVE_LIMIT;
        return manager.getCurrentCitizenCount() + " citizens · " + freeBeds + " free residence beds · "
          + employed + " employed adults · " + (adults - employed) + " unemployed adults" + (partial ? " · partial review" : "");
    }

    private static Section research(final Observation data)
    {
        final var tree = IGlobalResearchTree.getInstance();
        final var active = data.colony().getResearchManager().getResearchTree().getResearchInProgress();
        final List<String> nativeStudies = new ArrayList<>();
        final List<String> lines = new ArrayList<>();
        active.stream().limit(3).forEach(study -> {
            final var global = tree.getResearch(study.getBranch(), study.getId());
            final String name = global == null ? study.getId().getPath() : MutableComponent.create(global.getName()).getString();
            nativeStudies.add(name);
            final var branch = tree.getBranchData(study.getBranch());
            final int required = branch == null ? 0 : branch.getBaseTime(study.getDepth());
            if (required > 0)
            {
                final int percent = (int) Math.clamp(100L * study.getProgress() / required, 0, 100);
                lines.add(name + " · " + percent + "% native research progress");
            }
        });
        lines.addFirst(active.size() + " active studies" + (nativeStudies.isEmpty() ? "" : " · " + String.join(", ", nativeStudies)));
        final var dependencies = PlanningGraph.lastSaved(data.colony());
        if (dependencies != null && !dependencies.goals().isEmpty())
        {
            lines.add("Saved dependencies · " + dependencies.goals().size() + " goals · " + dependencies.nodes().size() + " nodes · tick "
              + dependencies.observedAt() + (dependencies.limited() ? " · partial review" : ""));
        }
        if (data.planning() != null)
        {
            final String supply = data.planning().researchSupplyStatus(data.colony());
            if (supply != null)
            {
                lines.add(supply);
            }
        }
        final var forecast = data.production();
        if (forecast != null && !forecast.studyNames().isEmpty())
        {
            lines.add("Planned studies · " + String.join(", ", forecast.studyNames()));
            lines.add("Forecast materials · " + forecast.researchMaterials());
        }
        data.focus().stream().filter(focus -> !(focus.decision().action() instanceof ResearchPlanning.Order))
          .limit(Math.max(0, LINE_LIMIT - lines.size())).map(ColonyDashboard::focusLine).forEach(lines::add);
        if (lines.size() == 1)
        {
            lines.add("No active study details or recent research forecast.");
        }
        return new Section("Research", lines);
    }

    private static Section production(final Observation data)
    {
        final List<String> lines = new ArrayList<>();
        final var logistics = data.logistics();
        final var forecast = data.production();
        if (logistics == null)
        {
            lines.add("Awaiting a Warehouse and delivery observation.");
        }
        else if (logistics.warehouseCount() == 0)
        {
            lines.add("No built Warehouse found · " + logistics.deliveries() + " open deliveries");
        }
        else
        {
            lines.add(logistics.emptySlots() + " empty of " + logistics.slots() + " scanned Warehouse slots · "
              + logistics.deliveries() + " open deliveries · " + logistics.availableCouriers() + " available Couriers"
              + (logistics.storageLimited() || logistics.requestsLimited() ? " · partial review" : ""));
            if (logistics.slots() > 0)
            {
                final Map<Item, Integer> targets = forecast == null ? Map.of() : forecast.reserveTargets();
                final var stock = ColonyLogistics.dashboardStock();
                lines.add((targets.isEmpty() ? "Warehouse stocks · " : "Physical Warehouse stock / target · ")
                  + stockLine(stock.subList(0, 6), logistics.trackedStock(), targets));
                lines.add("Warehouse tools · " + stockLine(stock.subList(6, stock.size()), logistics.trackedStock(), targets));
            }
        }
        if (forecast != null)
        {
            var outlook = forecast.outlook();
            var summary = outlook.lines();
            lines.add(summary.getFirst());
            lines.add(summary.get(1));
            lines.add("Forecast · " + forecast.reserveGaps() + " reserve gaps · " + forecast.workerSupplyGaps()
              + " worker supply gaps · " + forecast.feasibleSupplyLines() + " craftable supply lines");
            lines.add("Construction demand · " + forecast.buildingMaterials() + " · research demand · " + forecast.researchMaterials());
        }
        if (data.economy() != null)
        {
            data.economy().observedProduction(data.colony()).stream().filter(line -> startsWithAny(line,
              "Citizen wood conversion", "emergency reserve", "worker supply", "construction forecast", "future research stock", "Production"))
              .limit(Math.max(0, LINE_LIMIT - lines.size())).forEach(lines::add);
        }
        return new Section("Production", lines);
    }

    private static String stockLine(final List<Item> items, final Map<Item, Integer> stock, final Map<Item, Integer> targets)
    {
        return items.stream().map(item -> {
            final Integer target = targets.get(item);
            return new ItemStack(item).getHoverName().getString() + " " + stock.getOrDefault(item, 0) + (target == null ? "" : "/" + target);
        }).collect(Collectors.joining(" · "));
    }

    private static Section construction(final Observation data)
    {
        final List<String> lines = new ArrayList<>();
        final var crews = data.buildings().stream().limit(NATIVE_LIMIT).filter(BuildingBuilder.class::isInstance).map(BuildingBuilder.class::cast)
          .filter(crew -> crew.getBuildingLevel() > 0 && !crew.isDeconstructed()).toList();
        final long idleCrews = crews.stream().filter(crew -> !crew.hasWorkOrder()
          && crew.getAllAssignedCitizen().stream().anyMatch(citizen -> !citizen.isPaused())).count();
        final long assigned = data.orders().stream().limit(NATIVE_LIMIT).filter(IServerWorkOrder::isClaimed).count();
        lines.add(data.orders().size() + " open native orders · " + assigned + " claimed · " + idleCrews + " staffed idle Builder huts"
          + (data.orders().size() > NATIVE_LIMIT || data.buildings().size() > NATIVE_LIMIT ? " · partial review" : ""));
        if(data.economy()!=null){
            data.economy().observedProduction(data.colony()).stream().filter(line->line.startsWith("First Builder supplies"))
                .findFirst().ifPresent(lines::add);
        }
        lines.addAll(ToolIncidents.lines(data.colony()));
        orders(data.orders()).stream().limit(3).map(order -> order.getDisplayName().getString() + " · " + orderDetail(data.colony(), order))
          .forEach(lines::add);
        final var forecast = data.production();
        if (forecast != null)
        {
            lines.add("Blueprint forecast · " + forecast.projects() + " projects · " + forecast.buildingMaterials());
        }
        data.focus().stream().filter(focus -> !(focus.decision().action() instanceof ResearchPlanning.Study))
          .limit(Math.max(0, LINE_LIMIT - lines.size() - 1)).map(ColonyDashboard::focusLine).forEach(lines::add);
        final String hold = BuilderCap.holdText(data.colony());
        if (!hold.isEmpty())
        {
            lines.add(hold);
        }
        else if (lines.size() == 1 && data.growth() != null)
        {
            lines.add(data.growth().growthStatus(data.colony()));
        }
        return new Section("Construction", lines);
    }

    private static Section defense(final Observation data)
    {
        final List<String> lines = new ArrayList<>(data.defense().report());
        if (data.defense().raidActive())
        {
            lines.addFirst("Native raid active · defensive assignments remain with MineColonies");
        }
        if (data.defense().surveyed())
        {
            lines.add("Coverage · " + data.defense().exposedSites() + " sampled sites outside ready guard coverage.");
        }
        data.focus().stream().filter(focus -> {
            final var action = focus.decision().action();
            return action instanceof ResearchPlanning.Place place
              && StrategicGovernor.defenseHut(BuiltInRegistries.BLOCK.get(place.hut()));
        }).limit(1).map(ColonyDashboard::focusLine).forEach(lines::add);
        return new Section("Defense", lines);
    }

    private static Section strategy(final Observation data)
    {
        final List<String> lines = new ArrayList<>();
        final var governor = StrategicGovernor.status(data.colony());
        final var settlement = data.settlement();
        lines.add((settlement == null ? "Awaiting a settlement review" : settlement.stage())
          + " · " + (governor.isEmpty() ? "strategic governor off" : governor.getFirst()));
        EmergencyDirector.status(data.colony()).stream().limit(2).forEach(lines::add);
        if (data.production() != null && !governor.isEmpty()) {
            // Reserve space before the eight-line cap. Full forecast figures
            // stay on Supplies even when several emergency lines are active.
            data.production().outlook().lines().stream().skip(2).limit(2).forEach(lines::add);
        }
        if (settlement != null)
        {
            lines.add(settlement.focus());
            lines.add(settlement.expansion());
        }
        governor.stream().skip(1).limit(Math.min(2, Math.max(0, LINE_LIMIT - lines.size()))).forEach(lines::add);
        lines.addAll(AddonRuntime.statusLines(data.colony(), 3));
        governor.stream().skip(3).limit(Math.max(0, LINE_LIMIT - lines.size())).forEach(lines::add);
        if (governor.isEmpty() && data.growth() != null)
        {
            lines.add(data.growth().growthStatus(data.colony()));
        }
        return new Section("Strategy", lines);
    }

    private static String focusLine(final ResearchPlanning.Focus focus)
    {
        return focus.goal() + " · " + focus.decision().reason();
    }

    private static List<Marker> markers(final Observation data, final ServerLevel level)
    {
        final var colony = data.colony();
        final BlockPos origin = colony.getCenter();
        final List<Marker> layers = new ArrayList<>();
        for (final IServerWorkOrder order : orders(data.orders()).stream().limit(ORDER_MARKERS).toList())
        {
            final BlockPos at = order.getLocation();
            layers.add(point("construction", at, order.getDisplayName().getString(), orderDetail(colony, order)));
        }
        DashboardSiteSettings.plots(colony).entrySet().stream().sorted(Map.Entry.comparingByKey()).limit(12).forEach(entry -> {
            final String name = BuiltInRegistries.BLOCK.getOptional(entry.getKey()).map(block -> block.getName().getString())
              .orElse(entry.getKey().toString());
            layers.add(point("planned", entry.getValue(), "Player-selected " + name,
              "Exact plot requested by a colony manager. Existing site protection and feasibility checks still apply."));
        });
        for (final var project : data.future())
        {
            if (!level.isLoaded(project.position()))
            {
                continue;
            }
            final String material = project.needed().stream().sorted(Comparator.comparingInt(ItemStack::getCount).reversed()).limit(3)
              .map(stack -> stack.getCount() + " × " + stack.getHoverName().getString()).collect(Collectors.joining(", "));
            layers.add(point("planned", project.position(), project.hut().getName().getString() + " · level " + project.level(),
              "Blueprint candidate awaiting native order. " + (material.isEmpty() ? "No material lines in this estimate." : "Estimate includes " + material + ".")));
        }
        DashboardSiteSettings.rejectedPlots(colony).stream().limit(12).forEach(at ->
          layers.add(point("rejected_plot", at, "Rejected automatic plot", "A colony manager excluded this column from new automatic hut placements.")));
        DashboardSiteSettings.pinnedRoads(colony).stream().limit(12).forEach(pin ->
          layers.add(new Marker("road_pin", pin.first(), pin.last(), "Pinned road surface",
            "Player pin protects the route from automatic changes. The planner still checks the current path before reuse.")));
        addDistricts(layers, data, level);
        WallSurvey.addPreview(layers, colony, level);
        ProtectedZones.savedBoxes(level, colony.getID()).stream().limit(12)
          .forEach(box -> layers.add(area("protected", origin.getY(), box, "Player-marked protected area",
            AutopilotConfig.get(colony, AutopilotConfig.ZONES_ENABLED) ? "Growth and Public Works avoid this area." : "Zone protection is disabled.")));
        UpgradeFootprints.surveyed(colony).stream().limit(10)
          .forEach(box -> layers.add(area("protected", origin.getY(), box, "Future upgrade footprint",
            "Space reserved by the current blueprint survey for later building levels.")));
        addSpatialLayers(layers, colony, level);
        addPublicWorks(layers, data, level);
        addRoadCells(layers, colony, level);
        addThreats(layers, data, level);
        if (data.settlement() != null)
        {
            data.settlement().approaches().stream().limit(8).forEach(plot -> layers.add(point("expansion", plot.position(),
              "Sampled " + plot.direction() + " expansion approach",
              "Land survey candidate. " + (plot.nearRoad() ? "Near a tracked road" : "Needs road access") + " · "
                + (plot.builderReach() ? "within Builder reach" : "needs Builder reach") + " · "
                + (plot.guarded() ? "within defensive coverage" : "needs coverage") + ".")));
        }
        final Comparator<IBuilding> nearest = Comparator.comparingDouble((IBuilding building) -> building.getID().distSqr(origin))
          .thenComparing(IBuilding::getID);
        data.buildings().stream().limit(NATIVE_LIMIT).sorted(nearest).limit(Math.max(0, MARKER_LIMIT - layers.size())).forEach(building -> {
            final var at = building.getID();
            final boolean protectedBuilding = DashboardSiteSettings.protectedBuilding(colony, at);
            final String state = building.isDeconstructed() ? "Deconstructed hut" : building.getBuildingLevel() <= 0
              ? "Placed hut awaiting construction" : "Built level " + building.getBuildingLevel();
            layers.add(point(protectedBuilding ? "protected_building" : building.getBuildingLevel() > 0 ? "building" : "planned_building",
              at, SiteSelector.plainName(building), state + (level.isLoaded(at) ? "" : " · unloaded")
                + (protectedBuilding ? " · protected from new automated orders" : "")));
        });
        return List.copyOf(layers);
    }

    private static void addSpatialLayers(final List<Marker> markers, final IColony colony, final ServerLevel level)
    {
        if (!CoordinatedSites.enabled(colony)) { return; }
        final var saved = SpatialCommitments.find(level);
        if (saved != null)
        {
            final var manager = colony.getServerBuildingManager();
            final List<SpatialCommitments.Plan> plans = saved.plans(colony.getID()).stream()
              .sorted(Comparator.comparingDouble((SpatialCommitments.Plan row) -> row.site().distSqr(colony.getCenter()))
                .thenComparing(SpatialCommitments.Plan::site)).limit(4).toList();
            for (final var original : plans)
            {
                final var hut = manager.getBuilding(original.site());
                if (hut == null) { continue; }
                final var alternate = saved.activeUpgrade(colony, original.site());
                final var plan = alternate == null ? original : alternate.plan();
                final boolean loaded = level.isLoaded(plan.site()) && plan.route().stream().allMatch(level::isLoaded);
                final String hold = loaded ? CoordinatedSites.planHold(colony, hut, level, plan) : "Some reserved cells are unloaded";
                addSpatialPlan(markers, plan, SiteSelector.plainName(hut), loaded, hold, alternate == null ? null : alternate.order());
            }
        }
        for (final var area : CoordinatedSites.operatingAreas(colony, level, 8))
        {
            markers.add(area("operating_area", colony.getCenter().getY(), area, "Active workplace area",
              "A loaded operating area protected by coordinated site and route checks."));
        }
        markers.addAll(TrafficFeedback.dashboardMarkers(colony));
    }

    static void addSpatialPlan(final List<Marker> markers, final SpatialCommitments.Plan plan, final String name,
      final boolean loaded, final String hold, final Integer alternateOrder)
    {
        final String identity = alternateOrder == null ? "Scheduled building" : "Alternate for native upgrade #" + alternateOrder;
        final String terrain = identity + " · estimated cut " + plan.cut() + " blocks · estimated foundation fill " + plan.fill()
          + " blocks · " + plan.pack();
        markers.add(area("terrain", plan.site().getY(), plan.plot(), name, terrain));
        final BlockPos entrance = plan.route().getFirst();
        final String access = !loaded ? "Last reserved approach · actual access unavailable while unloaded"
          : hold == null ? "Loaded approach verified against current claims, protection and ground" : "Reserved approach held · " + hold;
        final String destination = (plan.road() ? "road join " : "Town Hall approach ") + plan.join().toShortString();
        markers.add(point("entrance", entrance, name + " entrance", access + " · " + destination));
        roadRuns(plan.route(), ignored -> true, 6).forEach(run ->
          markers.add(new Marker("corridor", run.position(), run.end(), name + " approach", access + " · " + destination)));
        if (loaded && hold != null)
        {
            markers.add(point("obstruction", entrance, name + " access", hold));
        }
    }

    private static void addDistricts(final List<Marker> markers, final Observation data, final ServerLevel level)
    {
        final var colony = data.colony();
        final var origin = colony.getCenter();
        DistrictPlanning.Snapshot view = data.planning() == null ? null : data.planning().districts(colony);
        if (view == null)
        {
            view = new DistrictPlanning.Snapshot(origin, Map.of(), false).withDesignations(DistrictDesignations.get(level, colony.getID()));
        }
        view.districts().values().stream().sorted(Comparator.comparing(DistrictPlanning.District::manual).reversed()
          .thenComparingInt(entry -> entry.cell().x()).thenComparingInt(entry -> entry.cell().z())).limit(20).forEach(district -> {
              final int size = DistrictPlanning.CELL_SIZE;
              final var start = origin.offset(district.cell().x() * size, 0, district.cell().z() * size);
              final var end = start.offset(size - 1, 0, size - 1);
              markers.add(new Marker("district", start, end, district.type().label + " district",
                (district.manual() ? "Player-designated" : "Inferred from existing huts") + " · " + district.buildings() + " classified buildings."));
          });
    }

    private static void addPublicWorks(final List<Marker> markers, final Observation data, final ServerLevel level)
    {
        final var colony = data.colony();
        final var sites = PublicWorksSites.find(level);
        if (sites == null)
        {
            return;
        }
        final Map<BlockPos, IServerWorkOrder> orders = data.orders().stream().limit(NATIVE_LIMIT).filter(WorkOrderDecoration.class::isInstance)
          .collect(Collectors.toMap(IServerWorkOrder::getLocation, order -> order, (first, next) -> first));
        int accepted = 0;
        for (final BlockPos anchor : sites.anchors(colony.getID(), 64))
        {
            if (!level.isLoaded(anchor))
            {
                continue;
            }
            final var order = orders.get(anchor);
            final var recorded = sites.get(colony.getID(), anchor);
            final var design = order == null ? PublicWorks.installedSite(colony, level, anchor)
              : recorded.current(order.getStructurePack(), order.getStructurePath().replace('\\', '/'), order.getRotationMirror().name());
            if (design == null)
            {
                continue;
            }
            final String kind = PublicWorks.dashboardKind(design.path());
            if (kind == null)
            {
                continue;
            }
            final String detail = (order == null ? "Installed schematic" : "Open native infrastructure order #" + order.getID()) + " · "
              + design.pack() + " · " + design.path();
            markers.add(infrastructureMark(kind, anchor, design, detail));
            if (++accepted >= 16)
            {
                break;
            }
        }
    }

    private static Marker infrastructureMark(final String kind, final BlockPos anchor, final PublicWorksSites.Design design, final String detail)
    {
        final BlockPos start = design.start();
        final BlockPos end = design.end();
        final int dx = end.getX() - start.getX();
        final int dz = end.getZ() - start.getZ();
        final String title = switch (kind)
        {
            case "bridge" -> "Schematic bridge";
            case "tunnel" -> "Schematic stair or corridor";
            default -> "Schematic road";
        };
        if (dx > dz + 3)
        {
            final int z = start.getZ() + dz / 2;
            return new Marker(kind, new BlockPos(start.getX(), anchor.getY(), z), new BlockPos(end.getX(), anchor.getY(), z),
              title, detail + " · footprint axis");
        }
        if (dz > dx + 3)
        {
            final int x = start.getX() + dx / 2;
            return new Marker(kind, new BlockPos(x, anchor.getY(), start.getZ()), new BlockPos(x, anchor.getY(), end.getZ()),
              title, detail + " · footprint axis");
        }
        return point(kind, anchor, title, detail + " · controller location");
    }

    private static void addRoadCells(final List<Marker> markers, final IColony colony, final ServerLevel level)
    {
        final var grounds = ColonyGrounds.find(level);
        if (grounds == null)
        {
            return;
        }
        int allowed = ROAD_MARKERS;
        for (final List<BlockPos> route : grounds.roadCells(colony.getID(), 24, 1_536))
        {
            final List<Marker> runs = roadRuns(route, at -> {
                if (!level.isLoaded(at))
                {
                    return false;
                }
                final var state = level.getBlockState(at);
                return state.is(Blocks.DIRT_PATH) || state.is(Blocks.GLOWSTONE);
            }, Math.min(allowed, 5));
            markers.addAll(runs);
            allowed -= runs.size();
            if (allowed <= 0)
            {
                break;
            }
        }
    }

    /** Merge consecutive straight road cells, without drawing across erased, unloaded or disconnected cells. */
    static List<Marker> roadRuns(final List<BlockPos> route, final java.util.function.Predicate<BlockPos> observed, final int cap)
    {
        final List<Marker> runs = new ArrayList<>();
        BlockPos first = null;
        BlockPos previous = null;
        int directionX = 0;
        int directionZ = 0;
        for (final BlockPos cell : route)
        {
            final boolean present = observed.test(cell);
            if (present && previous != null && previous.equals(cell))
            {
                continue;
            }
            final int dx = previous == null ? 0 : cell.getX() - previous.getX();
            final int dz = previous == null ? 0 : cell.getZ() - previous.getZ();
            final boolean linked = present && previous != null && Math.abs(dx) + Math.abs(dz) == 1
              && Math.abs(cell.getY() - previous.getY()) <= 1;
            if (linked && (first.equals(previous) || directionX == dx && directionZ == dz))
            {
                directionX = dx;
                directionZ = dz;
            }
            else
            {
                addRoadRun(runs, first, previous, cap);
                if (runs.size() >= cap)
                {
                    return List.copyOf(runs);
                }
                first = linked ? previous : present ? cell : null;
                directionX = dx;
                directionZ = dz;
            }
            previous = present ? cell : null;
        }
        addRoadRun(runs, first, previous, cap);
        return List.copyOf(runs);
    }

    private static void addRoadRun(final List<Marker> runs, final BlockPos first, final BlockPos last, final int cap)
    {
        if (first != null && last != null && runs.size() < cap)
        {
            runs.add(new Marker("road", first, last, "Tracked village path", "Loaded road cells verified against the world's current blocks."));
        }
    }

    private static void addThreats(final List<Marker> markers, final Observation data, final ServerLevel level)
    {
        final Set<BlockPos> recorded = new HashSet<>();
        if (data.defense().raidActive())
        {
            data.colony().getEventManager().getEvents().values().stream().limit(16).filter(IColonyRaidEvent.class::isInstance)
              .map(IColonyRaidEvent.class::cast).filter(IColonyRaidEvent::isRaidActive).limit(4).forEach(raid -> {
                  final BlockPos at = raid.getSpawnPos();
                  if (at != null && level.isLoaded(at) && recorded.add(at))
                  {
                      markers.add(point("threat", at, "Active raid approach", "Spawn position reported by the live MineColonies raid."));
                  }
              });
        }
        data.defense().exposed().stream().filter(site -> !recorded.contains(site.position())).limit(8).forEach(site ->
          markers.add(point("threat", site.position(), site.type() == EmergencyDefense.Asset.RECENT_RAID ? "Recent raid location" : "Coverage gap",
            "Defense review sampled this " + readable(site.type().name()) + " outside ready guard coverage.")));
    }

    private static Marker area(final String kind, final int y, final SiteSelector.Footprint bounds, final String name, final String detail)
    {
        return new Marker(kind, new BlockPos(bounds.minX(), y, bounds.minZ()), new BlockPos(bounds.maxX(), y, bounds.maxZ()), name, detail);
    }

    private static Marker point(final String kind, final BlockPos position, final String name, final String detail)
    {
        return new Marker(kind, position, position, name, detail);
    }

    private static List<IServerWorkOrder> orders(final Collection<IServerWorkOrder> orders)
    {
        return orders.stream().limit(NATIVE_LIMIT)
          .sorted(Comparator.comparing(IServerWorkOrder::isClaimed).reversed()
            .thenComparing(Comparator.comparingInt(IServerWorkOrder::getPriority).reversed()).thenComparingInt(IServerWorkOrder::getID)).toList();
    }

    private static String orderDetail(final IColony colony, final IServerWorkOrder order)
    {
        String detail = "Order #" + order.getID() + " · " + readable(order.getWorkOrderType().name()) + " at " + order.getLocation().toShortString();
        if (order.getTargetLevel() > 0)
        {
            detail += " · target level " + order.getTargetLevel();
        }
        final String protection = DashboardSiteSettings.protectedBuilding(colony, order.getLocation()) ? " · protected from new automation" : "";
        final var builder = order.isClaimed() ? colony.getServerBuildingManager().getBuilding(order.getClaimedBy()) : null;
        if (!(builder instanceof BuildingBuilder hut) || hut.getWorkOrder() != order)
        {
            return detail + (order.isClaimed() ? " · assigned" : " · waiting for a Builder") + protection;
        }
        final var progress = hut.getProgress();
        final var stage = progress != null && progress.getB() != null ? progress.getB() : order.getStage();
        final String shortage = hut.getNeededResources().values().stream().limit(128)
          .filter(resource -> resource.getAmount() > resource.getAvailable())
          .sorted(Comparator.comparingInt((com.minecolonies.core.colony.buildings.utils.BuildingBuilderResource resource) ->
            resource.getAmount() - resource.getAvailable()).reversed()).limit(3)
          .map(resource -> (resource.getAmount() - resource.getAvailable()) + " × " + resource.getItemStack().getHoverName().getString())
          .collect(Collectors.joining(", "));
        return detail + " · " + (stage == null ? "preparing" : readable(stage.name()))
          + (shortage.isEmpty() ? "" : " · Builder still needs " + shortage) + protection;
    }

    private static boolean startsWithAny(final String line, final String... prefixes)
    {
        for (final String prefix : prefixes)
        {
            if (line.startsWith(prefix))
            {
                return true;
            }
        }
        return false;
    }

    private static String readable(final String value)
    {
        return value.toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static String cut(final String value)
    {
        if (value == null)
        {
            return "";
        }
        final String clean = value.replace('\n', ' ').replace('\r', ' ');
        if (clean.length() <= TEXT_LIMIT)
        {
            return clean;
        }
        final int end = TEXT_LIMIT - (Character.isHighSurrogate(clean.charAt(TEXT_LIMIT - 2)) ? 2 : 1);
        return clean.substring(0, end) + "…";
    }
}
