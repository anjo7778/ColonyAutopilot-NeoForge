// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.backwards.colonyautopilot.net.DashboardPayloads.Proposal;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingRemovedModEvent;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.research.util.ResearchState;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.backwards.colonyautopilot.StrategicPolicy.*;

/** Reads the existing planners on a rota. Directors still validate and execute their own work. */
public final class StrategicGovernor
{
    private static final int CADENCE = 200;
    private static final int MAX_ENTRIES = 512;
    private static final int MAX_WORK_ORDERS = 256;
    private static final Map<ColonyId, Review> REVIEWS = new HashMap<>();
    private static StrategicGovernor activeInstance;
    private static final Set<String> SUPPLIERS = Set.of("warehouse", "deliveryman", "farmer", "fisherman", "lumberjack", "miner",
      "sawmill", "stonesmeltery", "stonemason", "blacksmith", "smeltery", "baker", "cook", "kitchen");

    private record Choice(StrategicAction action, Goal goal) {}
    private record Review(long expires, Policy policy, Goal selected, List<Goal> goals, Map<String, Choice> choices, List<String> forecast, SettlementResponse response) {}

    private final ColonyRota rota = new ColonyRota();
    private final ColonyPlanning planning;
    private final ColonyEconomy economy;
    private final PublicWorks publicWorks;
    private int ticks;

    StrategicGovernor(final ColonyPlanning planning, final ColonyEconomy economy, final PublicWorks publicWorks)
    {
        this.planning = planning;
        this.economy = economy;
        this.publicWorks = publicWorks;
        activeInstance = this;
    }

    void subscribeToMineColonies()
    {
        com.minecolonies.api.IMinecoloniesAPI.getInstance().getEventBus().subscribe(ColonyDeletedModEvent.class, event -> {
            final var colony = event.getColony();
            if (colony != null && colony.getWorld() instanceof ServerLevel level)
            {
                DashboardSiteSettings.forget(colony);
                AddonRuntime.forget(colony);
                REVIEWS.remove(ColonyAutopilot.colonyKey(colony));
                final var memory = StrategicMemory.find(level);
                if (memory != null)
                {
                    memory.remove(colony.getID());
                }
            }
        });
        com.minecolonies.api.IMinecoloniesAPI.getInstance().getEventBus().subscribe(BuildingRemovedModEvent.class, event -> {
            if (event.getColony() != null && event.getBuilding() != null)
            {
                DashboardSiteSettings.forgetBuilding(event.getColony(), event.getBuilding().getID());
                ColonyDashboard.invalidate(event.getColony());
            }
        });
        com.minecolonies.api.IMinecoloniesAPI.getInstance().getEventBus().subscribe(
          com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent.class, event -> {
              if (event.getColony() != null && event.getColony().getWorld() instanceof ServerLevel level)
              {
                  reconcile(event.getColony(), level);
              }
          });
    }

    @SubscribeEvent
    public void stopped(final ServerStoppedEvent event)
    {
        REVIEWS.clear();
        ticks = 0;
    }

    @SubscribeEvent
    public void tick(final ServerTickEvent.Post event)
    {
        if (!AutopilotConfig.masterOn())
        {
            REVIEWS.clear();
            return;
        }
        final int interval = TickBudget.optionalInterval(CADENCE);
        if (++ticks >= interval)
        {
            ticks = 0;
            REVIEWS.keySet().retainAll(rota.fill(event.getServer()));
        }
        final IColony colony = rota.next(event.getServer());
        if (colony == null)
        {
            return;
        }
        if (!GovernorSettings.enabled(colony))
        {
            REVIEWS.remove(ColonyAutopilot.colonyKey(colony));
            if (colony.getWorld() instanceof ServerLevel level && level.isLoaded(colony.getCenter()))
            {
                reconcile(colony, level);
            }
        }
        else if (colony.getWorld() instanceof ServerLevel level && level.isLoaded(colony.getCenter()))
        {
            if (!TickBudget.optional())
            {
                rota.add(event.getServer(), colony);
                reconcile(colony, level);
                return;
            }
            try (var trace = ColonyJobTrace.begin("strategy"))
            {
                review(colony, level);
            }
            catch (final RuntimeException failure)
            {
                ColonyAutopilot.LOGGER.warn("Strategic review failed for colony {}", colony.getName(), failure);
            }
        }
    }

    private void review(final IColony colony, final ServerLevel level)
    {
        final var key = ColonyAutopilot.colonyKey(colony);
        final var registry = colony.getServerBuildingManager().getBuildings();
        final var census = colony.getCitizenManager();
        if (registry.size() > MAX_ENTRIES || census.getCurrentCitizenCount() > MAX_ENTRIES
              || colony.getWorkManager().getWorkOrders().size() > MAX_WORK_ORDERS)
        {
            REVIEWS.remove(key);
            return;
        }
        TickBudget.spend(8 + (registry.size() + census.getCurrentCitizenCount()) / 8);
        reconcile(colony, level);
        final var candidates = new ArrayList<Goal>();
        final Map<String, Choice> choices = new LinkedHashMap<>();
        for (final var focus : planning.current(colony))
        {
            final var decision = focus.decision();
            final var category = switch (decision.action())
            {
                case ResearchPlanning.Place ignored -> Category.PLACEMENT;
                case ResearchPlanning.Order ignored -> Category.UPGRADES;
                case ResearchPlanning.Study ignored -> Category.RESEARCH;
                case null -> Category.RESEARCH;
            };
            final var state = switch (decision.state())
            {
                case ACTION -> State.READY;
                case DONE -> State.COMPLETED;
                case IN_PROGRESS -> State.IN_PROGRESS;
                case WAIT, BLOCKED -> State.BLOCKED;
            };
            final var goal = goal(colony, focusId(focus), category, Horizon.DEVELOPMENT, state, focus.priority(), focus.goal(), decision.reason());
            final StrategicAction action = fromFocus(colony, focus);
            if (action != null)
            {
                final boolean guard = decision.action() instanceof ResearchPlanning.Place place && defenseHut(BuiltInRegistries.BLOCK.get(place.hut()))
                  || decision.action() instanceof ResearchPlanning.Order order && registry.containsKey(order.site())
                    && defenseHut(registry.get(order.site()).getBuildingType().getBuildingBlock());
                final var concrete = guard && !GovernorSettings.delegated(colony, Category.DEFENSE)
                  ? new Goal(goal.id(), goal.category(), goal.horizon(), State.BLOCKED, goal.urgency(), goal.title(), "defense authority withheld") : goal;
                choices.merge(action.id(), new Choice(action, concrete), (old, next) -> next.goal().state() == State.READY ? next : old);
                candidates.add(concrete);
            }
            else
            {
                candidates.add(goal);
            }
        }

        for (final var order : colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class).stream().limit(8).toList())
        {
            final Category category = switch (order.getWorkOrderType())
            {
                case REMOVE -> Category.DEMOLITION;
                case BUILD -> Category.PLACEMENT;
                default -> Category.UPGRADES;
            };
            candidates.add(new Goal("native-order/" + order.getID(), category, Horizon.MAINTENANCE, State.IN_PROGRESS, 50,
              "Native order #" + order.getID(), order.getWorkOrderType().name().toLowerCase(Locale.ROOT) + " at " + order.getLocation().toShortString()
                + (order.isClaimed() ? " · claimed by a Builder" : " · waiting for a Builder")));
        }
        final int research = colony.getResearchManager().getResearchTree().getResearchInProgress().size();
        if (research > 0)
        {
            candidates.add(new Goal("native-research", Category.RESEARCH, Horizon.MAINTENANCE, State.IN_PROGRESS, 50,
              "Native research", research + " active; the University retains ownership"));
        }

        final var supply = economy.citySupplies(colony);
        if (supply.hasWarehouse() && supply.bread() < supply.breadTarget())
        {
            candidates.add(goal(colony, "food-stock", Category.SPENDING, Horizon.MAINTENANCE, State.BLOCKED, 80,
              "Restore food reserves", supply.bread() + "/" + supply.breadTarget() + " unreserved bread; see the production forecast for sources"));
        }
        final var logistics = economy.emergencyLogistics(colony);
        if (logistics != null && !logistics.requestsLimited() && logistics.deliveries() > 0 && logistics.availableCouriers() == 0)
        {
            candidates.add(goal(colony, "courier-capacity", Category.EMPLOYMENT, Horizon.MAINTENANCE, State.BLOCKED, 75,
              "Restore Courier capacity", logistics.deliveries() + " deliveries waiting with no available Courier"));
        }
        if (census.getMaxCitizens() > 0 && census.getCurrentCitizenCount() >= census.getMaxCitizens())
        {
            candidates.add(goal(colony, "housing-capacity", Category.HOUSING, Horizon.LONG_TERM, State.BLOCKED, 50,
              "Make room for more citizens", "housing is at capacity; check residence and population prerequisites"));
        }
        for (final var incident : EmergencyDirector.Kind.values())
        {
            if (EmergencyDirector.active(colony, incident))
            {
                final Category category = switch (incident)
                {
                    case DEFENSE -> Category.DEFENSE;
                    case INFRASTRUCTURE -> Category.ROADS;
                    case HOUSING -> Category.HOUSING;
                    case LOGISTICS, STAFFING, INDUSTRY -> Category.EMPLOYMENT;
                    case FOOD, MEDICAL, MATERIALS -> Category.SPENDING;
                    case CONSTRUCTION -> Category.UPGRADES;
                };
                candidates.add(goal(colony, "incident/" + incident.name(), category, Horizon.IMMEDIATE, State.READY, 100,
                  incident.label + " emergency", incident.response));
            }
        }

        for (final var candidate : AddonRuntime.candidates(colony))
        {
            final var state = switch (candidate.state())
            {
                case ACCEPTED -> State.READY;
                case STARTED -> State.IN_PROGRESS;
                default -> State.BLOCKED;
            };
            final var goal = goal(colony, candidate.action().id(), candidate.action().category(), Horizon.DEVELOPMENT, state,
              candidate.priority(), candidate.title(), candidate.reason());
            candidates.add(goal);
            choices.put(candidate.action().id(), new Choice(candidate.action(), goal));
        }
        final var policy = GovernorSettings.policy(colony);
        final var weights = policy == Policy.CUSTOM ? GovernorSettings.weights(colony) : Map.<Category, Integer>of();
        final var memory = StrategicMemory.get(level);
        final var checkpoint = memory.read(colony.getID());
        final String incumbent = checkpoint != null && checkpoint.policy().equals(policy.key()) ? checkpoint.goal() : null;
        final var forecast = forecast(colony, candidates);
        final var ledger = memory.projects(colony.getID());
        final var dismissedGoals = choices.values().stream().filter(choice -> ledger.dismissed(choice.action().id()))
          .map(choice -> choice.goal().id()).collect(java.util.stream.Collectors.toSet());
        final var eligible = dismissedGoals.isEmpty() ? candidates : candidates.stream()
          .filter(goal -> !dismissedGoals.contains(goal.id())).toList();
        int hungry = 0, present = 0;
        for (var citizen : census.getCitizens())
        {
            if (citizen.getEntity().filter(e -> e.isAlive() && e.level() == level).isEmpty()) { continue; }
            present++;
            if (citizen.getSaturation() < 6) { hungry++; }
        }
        final var response = SettlementResponse.assess(AdaptiveDevelopment.enabled(colony) && policy != Policy.CUSTOM,
          EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE) || EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL),
          EmergencyDirector.active(colony, EmergencyDirector.Kind.FOOD), hungry, present, census.getCitizens().size(),
          census.getMaxCitizens(), eligible.stream().anyMatch(g -> g.state() == State.READY
            && g.id().equals("focus/colonyautopilot:need/housing")));
        final var ranked = response.order(StrategicPolicy.rank(policy, weights, eligible));
        final Goal selected = StrategicPolicy.next(ranked, response.retain(incumbent, ranked), policy, weights).orElse(null);
        ColonyJournal.recordReview(colony, level, policy, selected);
        memory.record(colony.getID(), new StrategicMemory.Checkpoint(policy.key(), selected == null ? "" : selected.id(), ranked.stream()
          .filter(goal -> goal.state() == State.BLOCKED).limit(12).map(Goal::id).toList()));
        ledger.propose(choices.values().stream().map(StrategicGovernor::proposal).toList(), level.getGameTime());
        REVIEWS.put(key, new Review(level.getGameTime() + 3L * TickBudget.optionalInterval(CADENCE), policy, selected, ranked,
          java.util.Collections.unmodifiableMap(new LinkedHashMap<>(choices)), forecast, response));
        final boolean advisory = GovernorSettings.mode(colony) == GovernorSettings.Mode.ADVISORY;
        if (selected == null || selected.horizon() != Horizon.IMMEDIATE)
        {
            // Native directors already use the review to order their work. Give the addon queue one
            // opportunity per non-emergency review, even while a standing native goal leads the forecast.
            ranked.stream().filter(goal -> goal.state() == State.READY && (!advisory || ledger.approved(goal.id())))
              .map(goal -> choices.get(goal.id())).filter(java.util.Objects::nonNull).map(Choice::action).filter(AddonRuntime::external)
              .filter(action -> permits(colony, action) && AddonRuntime.stillReady(colony, action))
              .min(java.util.Comparator.comparingLong(action -> AddonRuntime.lastReviewed(colony, action)))
              .ifPresent(action -> AddonRuntime.dispatch(colony, action));
        }
    }

    private static Goal goal(final IColony colony, final String id, final Category category, final Horizon horizon,
      final State state, final int priority, final String title, final String reason)
    {
        if ((state == State.READY || state == State.BLOCKED) && (!GovernorSettings.delegated(colony, category)
              || spendsFor(category) && !GovernorSettings.delegated(colony, Category.SPENDING)))
        {
            return new Goal(id, category, horizon, State.BLOCKED, priority, title, "category authority withheld · " + reason);
        }
        return new Goal(id, category, horizon, state, priority, title, reason);
    }

    private static boolean spendsFor(final Category category)
    {
        return category == Category.PLACEMENT || category == Category.UPGRADES || category == Category.RESEARCH || category == Category.ROADS;
    }

    private List<String> forecast(final IColony colony, final List<Goal> candidates)
    {
        final var lines = new ArrayList<String>();
        final var economyForecast = economy.strategyForecast(colony);
        if (economyForecast != null)
        {
            lines.addAll(economyForecast.outlook().lines());
            lines.add("Governor forecast · construction " + economyForecast.projects() + " (" + economyForecast.buildingMaterials()
              + "), research " + economyForecast.studies() + " (" + economyForecast.researchMaterials() + ")");
            lines.add("Governor forecast · " + economyForecast.reserveGaps() + " reserve gaps, " + economyForecast.workerSupplyGaps()
              + " tool/fuel supply gaps, " + economyForecast.feasibleSupplyLines() + " craftable supply lines"
              + (economyForecast.storageRoom() ? "" : " · Warehouse space needed"));
            if (!economyForecast.storageRoom() && economyForecast.reserveGaps() + economyForecast.workerSupplyGaps() > 0)
            {
                candidates.add(goal(colony, "storage-capacity", Category.SPENDING, Horizon.MAINTENANCE,
                  State.BLOCKED, 70, "Restore Warehouse capacity", "forecast supplies need a loaded Warehouse with free space"));
            }
        }
        else
        {
            lines.add("Governor forecast · construction and production stock estimates await the economy review");
        }
        final var workers = planning.strategyWorkforce(colony);
        if (workers != null)
        {
            lines.add("Governor forecast · " + workers.vacancies() + " essential vacancies, " + workers.availableAdults() + " available adults, "
              + workers.reserve() + " staffing reserve, " + workers.upcomingWorkplaces() + " upcoming workplace types");
            if (workers.vacancies() > 0 && workers.availableAdults() == 0)
            {
                candidates.add(goal(colony, "staffing-capacity", Category.EMPLOYMENT, Horizon.MAINTENANCE,
                  State.BLOCKED, 72, "Restore essential staffing", "no eligible idle adults; preserve housing and existing assignments"));
            }
        }
        final var settlement = planning.strategySettlement(colony);
        if (settlement != null)
        {
            lines.add("Governor forecast · " + settlement.citizens() + " citizens, " + settlement.spareBeds() + " spare beds, "
              + settlement.foodSources() + " staffed food sources, " + settlement.pendingBuildings() + " pending buildings, "
              + settlement.workablePlots() + " sampled plots, " + settlement.roadSamples() + " tracked road samples");
            settlement.localNeeds().forEach(line -> lines.add("Governor forecast · " + line));
        }
        final var logistics = economy.emergencyLogistics(colony);
        if (logistics != null)
        {
            lines.add("Governor forecast · " + logistics.emptySlots() + " empty Warehouse slots, " + logistics.availableCouriers()
              + " available Couriers, " + logistics.deliveries() + " open deliveries, " + logistics.crafting() + " native crafting tasks"
              + (logistics.requestsLimited() || logistics.storageLimited() ? " · partial scan" : ""));
        }
        final var defense = EmergencyDefense.assess(colony);
        if (defense.surveyed())
        {
            lines.add("Governor forecast · " + defense.readyGuards() + " ready native guards, " + defense.exposedSites()
              + " exposed sites, " + defense.availablePosts() + " available posts");
        }
        final var roads = publicWorks.strategyForecast(colony);
        if (roads != null)
        {
            lines.add("Governor forecast · " + roads.loadedPieces() + " verified road pieces, " + roads.separatedGroups() + " walkable groups"
              + (roads.nearestGap() > 0 ? " · nearest prepared-road candidate is " + roads.nearestGap() + " cells" : "")
              + (roads.confirmedDamage() ? " · an approved road needs repair" : ""));
            if (roads.nearestGap() > 0)
            {
                candidates.add(goal(colony, "road-connection", Category.ROADS, Horizon.LONG_TERM, State.BLOCKED, 50,
                  "Connect established roads", "Public Works must verify the " + roads.nearestGap() + "-cell gap, protection and native Builder capacity"));
            }
        }
        return List.copyOf(lines);
    }

    static StrategicAction placement(final IColony colony, final Block hut)
    {
        final var id = ColonyPlanning.id(hut);
        final int standing = (int) colony.getServerBuildingManager().getBuildings().values().stream()
          .filter(building -> building.getBuildingType().getBuildingBlock() == hut && !UpgradeDirector.tornDown(building)).count();
        return StrategicAction.placement(id, standing + 1);
    }

    static StrategicAction placement(final IColony colony, final Block hut, final GrowthDirector.ResolvedStep step)
    {
        final var ordinary = placement(colony, hut);
        if (step.origin() == null) { return ordinary; }
        final String identity = java.util.UUID.nameUUIDFromBytes(step.origin().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        return new StrategicAction(Category.PLACEMENT, ordinary.key() + "|" + identity);
    }

    private static StrategicProjects.Proposal proposal(final Choice choice)
    {
        return new StrategicProjects.Proposal(choice.action().id(), choice.action().category(), choice.goal().title());
    }

    private static StrategicAction fromFocus(final IColony colony, final ResearchPlanning.Focus focus)
    {
        return switch (focus.decision().action())
        {
            case ResearchPlanning.Study study -> StrategicAction.study(study.research().branch(), study.research().id());
            case ResearchPlanning.Place place -> {
                final Block hut = BuiltInRegistries.BLOCK.get(place.hut());
                final var step = focus.objectiveId() == null ? null : GrowthProfiles.placementStep(colony, hut, focus.objectiveId());
                yield step == null ? placement(colony, hut) : placement(colony, hut, step);
            }
            case ResearchPlanning.Order order -> {
                final var hut = colony.getServerBuildingManager().getBuilding(order.site());
                yield hut == null ? null : StrategicAction.upgrade(order.site(), ColonyPlanning.id(hut.getBuildingType().getBuildingBlock()), order.level());
            }
            case null -> null;
        };
    }

    private static boolean stillReady(final IColony colony, final StrategicAction action)
    {
        if (AddonRuntime.external(action))
        {
            return AddonRuntime.stillReady(colony, action);
        }
        // Native directors validate again at dispatch. Invalidating the dependency snapshot here keeps the
        // approval decision current when the player has just changed stock, staffing, or a native order.
        final var governor = activeInstance;
        if (governor == null || !(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter())
              || !TickBudget.has() || colony.getServerBuildingManager().getBuildings().size() > MAX_ENTRIES
              || colony.getWorkManager().getWorkOrders().size() > MAX_WORK_ORDERS)
        {
            return false;
        }
        TickBudget.spend(8 + colony.getServerBuildingManager().getBuildings().size() / 8);
        return governor.planning.refreshStrategyChoices(colony).stream()
          .anyMatch(focus -> focus.decision().state() == DependencyResolver.State.ACTION && action.equals(fromFocus(colony, focus)));
    }

    private static StrategicProjects projects(final IColony colony, final boolean create)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return null;
        }
        final var memory = create ? StrategicMemory.get(level) : StrategicMemory.find(level);
        return memory == null ? null : create ? memory.projects(colony.getID()) : memory.findProjects(colony.getID());
    }

    static List<String> projects(final IColony colony)
    {
        final var ledger = projects(colony, false);
        final var review = current(colony);
        final List<String> result = new ArrayList<>();
        if (review != null)
        {
            for (final var choice : review.choices().values())
            {
                final String id = choice.action().id();
                final var entry = ledger == null ? null : ledger.entry(id);
                final String state = ledger != null && ledger.dismissed(id) ? "dismissed"
                  : entry == null || entry.status() == StrategicProjects.Status.PROPOSED ? choice.goal().state().name().toLowerCase(Locale.ROOT)
                  : entry.status().name().toLowerCase(Locale.ROOT);
                result.add(id + " · " + state + " · " + explain(choice.goal()));
            }
        }
        if (ledger != null)
        {
            ledger.current().stream().filter(entry -> entry.status() != StrategicProjects.Status.PROPOSED
                  && (review == null || !review.choices().containsKey(entry.proposal().id())))
              .map(StrategicGovernor::format).forEach(result::add);
            ledger.dismissed().stream().filter(id -> review == null || !review.choices().containsKey(id))
              .forEach(id -> result.add(id + " · dismissed · resume to return it to planning"));
        }
        return List.copyOf(result);
    }

    static List<String> history(final IColony colony)
    {
        final var ledger = projects(colony, false);
        return ledger == null ? List.of() : ledger.history().stream().map(StrategicGovernor::format).toList();
    }

    private static String format(final StrategicProjects.Entry entry)
    {
        return entry.proposal().id() + " · " + entry.status().name().toLowerCase(Locale.ROOT) + " · " + entry.proposal().detail()
          + " · tick " + entry.changedAt();
    }

    static String approve(final IColony colony, final String id)
    {
        if (!GovernorSettings.enabled(colony) || GovernorSettings.mode(colony) != GovernorSettings.Mode.ADVISORY)
        {
            return "Enable the governor in Advisory mode to approve a project.";
        }
        final var review = current(colony);
        final var choice = review == null ? null : review.choices().get(id);
        if (choice == null || choice.goal().state() != State.READY || !delegatesAction(colony, choice.action()) || !stillReady(colony, choice.action()))
        {
            return "That project is not currently eligible. Use strategy list to review ready projects.";
        }
        final var ledger = projects(colony, false);
        return ledger != null && ledger.approve(id, colony.getWorld().getGameTime()) ? null : "That project is no longer offered or the approval list is full.";
    }

    static boolean revoke(final IColony colony, final String id)
    {
        final var ledger = projects(colony, false);
        return ledger != null && ledger.revoke(id, colony.getWorld().getGameTime());
    }

    static boolean reject(final IColony colony, final String id)
    {
        final var review = current(colony);
        final var ledger = projects(colony, false);
        if (review == null || !review.choices().containsKey(id) || ledger == null || !ledger.dismiss(id, colony.getWorld().getGameTime()))
        {
            return false;
        }
        return true;
    }

    static boolean resume(final IColony colony, final String id)
    {
        final var ledger = projects(colony, false);
        return ledger != null && ledger.resume(id);
    }

    static List<Proposal> dashboardProposals(final IColony colony)
    {
        final var review = current(colony);
        final var ledger = projects(colony, false);
        if (review == null && ledger == null)
        {
            return List.of();
        }
        final List<Proposal> result = new ArrayList<>();
        final Set<String> shown = new java.util.HashSet<>();
        if (review != null)
        {
            review.choices().forEach((id, choice) -> {
                shown.add(id);
                final var entry = ledger == null ? null : ledger.entry(id);
                final String status = ledger != null && ledger.dismissed(id) ? "dismissed"
                  : entry != null && entry.status() == StrategicProjects.Status.DISPATCHED ? "dispatched"
                  : ledger != null && ledger.approved(id) ? "approved"
                  : choice.goal().state() == State.READY && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
                    && permits(colony, choice.action()) ? "automatic"
                  : choice.goal().state() == State.READY && delegatesAction(colony, choice.action())
                    && GovernorSettings.mode(colony) == GovernorSettings.Mode.ADVISORY ? "ready" : "blocked";
                String detail = choice.goal().reason();
                if (choice.goal().state() == State.READY && status.equals("blocked"))
                {
                    if (GovernorSettings.mode(colony) == GovernorSettings.Mode.PAUSED) { detail += " · governor paused"; }
                    else if (!delegatesAction(colony, choice.action())) { detail += " · required project or spending authority is disabled"; }
                    else { detail += " · waiting for the existing project record to allow dispatch"; }
                }
                result.add(new Proposal(id, choice.goal().title(), detail, status));
            });
        }
        if (ledger != null)
        {
            ledger.current().stream().filter(entry -> entry.status() != StrategicProjects.Status.PROPOSED && shown.add(entry.proposal().id()))
              .forEach(entry -> result.add(new Proposal(entry.proposal().id(),
                entry.proposal().detail(), "Recorded native project", entry.status().name().toLowerCase(Locale.ROOT))));
            ledger.dismissed().stream().filter(shown::add).forEach(id -> result.add(new Proposal(id,
              id, "Rejected by a colony manager. Resuming lets the normal eligibility checks consider it again.", "dismissed")));
        }
        return List.copyOf(result);
    }

    private static boolean delegatesAction(final IColony colony, final StrategicAction action)
    {
        if (!GovernorSettings.delegated(colony, action.category()) || !GovernorSettings.delegated(colony, Category.SPENDING))
        {
            return false;
        }
        if (AddonRuntime.external(action))
        {
            return !AddonRuntime.defense(colony, action) || GovernorSettings.delegated(colony, Category.DEFENSE);
        }
        final String[] parts = action.key().split("\\|", -1);
        return (action.category() != Category.PLACEMENT && action.category() != Category.UPGRADES)
          || !defenseHut(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(parts[action.category() == Category.PLACEMENT ? 0 : 1])))
          || GovernorSettings.delegated(colony, Category.DEFENSE);
    }

    static boolean permits(final IColony colony, final StrategicAction action)
    {
        if (!GovernorSettings.enabled(colony))
        {
            final var ledger = AdaptiveDevelopment.enabled(colony) ? projects(colony, false) : null;
            return ledger == null || ledger.canDispatch(action.id());
        }
        if (GovernorSettings.mode(colony) == GovernorSettings.Mode.PAUSED || !delegatesAction(colony, action))
        {
            return false;
        }
        final var ledger = projects(colony, false);
        return (ledger == null || ledger.canDispatch(action.id()))
          && (GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO || ledger != null && ledger.approved(action.id()));
    }

    static boolean mayDispatch(final IColony colony, final Category category)
    {
        if (GovernorSettings.permits(colony, category) && GovernorSettings.permits(colony, Category.SPENDING))
        {
            return true;
        }
        if (!GovernorSettings.enabled(colony) || GovernorSettings.mode(colony) != GovernorSettings.Mode.ADVISORY
              || !GovernorSettings.delegated(colony, category) || !GovernorSettings.delegated(colony, Category.SPENDING))
        {
            return false;
        }
        final var ledger = projects(colony, false);
        return ledger != null && ledger.current().stream().anyMatch(entry -> entry.status() == StrategicProjects.Status.APPROVED
          && entry.proposal().category() == category);
    }

    static void dispatched(final IColony colony, final StrategicAction action, final String title, final long now, final String nativeKey)
    {
        if (GovernorSettings.enabled(colony) || AdaptiveDevelopment.enabled(colony))
        {
            final var ledger = projects(colony, true);
            final var entry = ledger.entry(action.id());
            final var proposal = entry == null ? new StrategicProjects.Proposal(action.id(), action.category(), title) : entry.proposal();
            ledger.dispatched(proposal, new StrategicProjects.Identity(action.category().key(), nativeKey), now);
        }
    }

    static boolean managedPlacement(final IColony colony, final BlockPos site, final ResourceLocation type)
    {
        final var ledger = projects(colony, false);
        if (ledger == null)
        {
            return false;
        }
        final var identity = new StrategicProjects.Identity("placement", site.asLong() + "|" + type + "|1|-1");
        return ledger.hasIdentity(identity);
    }

    static void consumeAddonApproval(final IColony colony, final StrategicAction action)
    {
        final var ledger = projects(colony, false);
        if (ledger != null) { ledger.revoke(action.id(), colony.getWorld().getGameTime()); }
    }

    private static void reconcile(final IColony colony, final ServerLevel level)
    {
        final var ledger = projects(colony, false);
        if (ledger != null)
        {
            ledger.observe(entry -> evidence(colony, level, entry.identity()), level.getGameTime());
        }
    }

    /** Called only after MineColonies has executed a player's explicit work-order removal. */
    public static void nativeOrderCancelled(final IColony colony, final int orderId)
    {
        final var ledger = projects(colony, false);
        if (ledger == null || colony.getWorkManager().getWorkOrder(orderId) != null)
        {
            return;
        }
        ledger.current().stream().filter(entry -> entry.identity() != null && entry.identity().type().equals("upgrades")
              && entry.identity().key().endsWith("|" + orderId)).findFirst().ifPresent(entry ->
        {
            if (ledger.finish(entry.identity(), StrategicProjects.Observation.CANCELLED, colony.getWorld().getGameTime())
                  && AdaptiveDevelopment.enabled(colony))
            {
                ledger.retainManualCancellation(entry.proposal().id());
            }
        });
    }

    private static StrategicProjects.Observation evidence(final IColony colony, final ServerLevel level, final StrategicProjects.Identity identity)
    {
        try
        {
            final String[] parts = identity.key().split("\\|", -1);
            if (identity.type().equals("research") && parts.length == 2)
            {
                final var study = colony.getResearchManager().getResearchTree().getResearch(ResourceLocation.parse(parts[0]), ResourceLocation.parse(parts[1]));
                return study == null ? StrategicProjects.Observation.MISSING : study.getState() == ResearchState.FINISHED
                  ? StrategicProjects.Observation.COMPLETED : StrategicProjects.Observation.ACTIVE;
            }
            if ((identity.type().equals("placement") || identity.type().equals("upgrades")) && parts.length == 4)
            {
                final BlockPos site = BlockPos.of(Long.parseLong(parts[0]));
                if (!level.isLoaded(site))
                {
                    return StrategicProjects.Observation.UNKNOWN;
                }
                final var building = colony.getServerBuildingManager().getBuilding(site);
                final boolean matching = building != null && ColonyPlanning.id(building.getBuildingType().getBuildingBlock()).toString().equals(parts[1]);
                final int target = Integer.parseInt(parts[2]);
                final int orderId = Integer.parseInt(parts[3]);
                if (matching && building.getBuildingLevel() >= target)
                {
                    return StrategicProjects.Observation.COMPLETED;
                }
                if (identity.type().equals("placement") && matching)
                {
                    return StrategicProjects.Observation.ACTIVE;
                }
                return orderId >= 0 && colony.getWorkManager().getWorkOrder(orderId) instanceof WorkOrderBuilding order
                  && order.getLocation().equals(site) && order.getTargetLevel() == target
                  ? StrategicProjects.Observation.ACTIVE : StrategicProjects.Observation.MISSING;
            }
        }
        catch (final IllegalArgumentException ignored)
        {
            // An unrecognized record cannot be used as completion evidence.
        }
        return StrategicProjects.Observation.UNKNOWN;
    }

    private static Review current(final IColony colony)
    {
        if (!GovernorSettings.enabled(colony) || !(colony.getWorld() instanceof ServerLevel level))
        {
            return null;
        }
        final var review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        return review != null && level.getGameTime() < review.expires() && review.policy() == GovernorSettings.policy(colony) ? review : null;
    }

    static boolean foodResponse(final IColony colony)
    {
        final var review = current(colony);
        return review != null && review.response().need() == SettlementResponse.Need.FOOD;
    }

    static List<String> status(final IColony colony)
    {
        if (!GovernorSettings.enabled(colony))
        {
            return List.of();
        }
        final var mode = GovernorSettings.mode(colony);
        final var lines = new ArrayList<String>();
        lines.add("Governor · " + GovernorSettings.policy(colony).label() + " · " + mode.key());
        final var review = current(colony);
        if (review == null)
        {
            lines.add("Governor · awaiting a bounded review of the loaded colony");
            return List.copyOf(lines);
        }
        var founders = FoundingFood.provisionStatus(colony);
        if (!founders.isBlank()) { lines.add(founders); }
        var kitchen = HutRecipeProcurement.kitchenStatus(colony);
        if (!kitchen.isBlank()) { lines.add(kitchen); }
        if (review.response().need() != SettlementResponse.Need.NORMAL)
        {
            lines.add(review.response().message());
        }
        if (review.selected() != null)
        {
            lines.add("Governor · " + (mode == GovernorSettings.Mode.AUTO ? "priority" : "recommendation") + " · " + explain(review.selected()));
        }
        review.goals().stream().filter(goal -> goal.state() == State.BLOCKED).limit(2)
          .forEach(goal -> lines.add("Governor · blocked · " + explain(goal)));
        review.goals().stream().filter(goal -> goal.state() == State.IN_PROGRESS).limit(2)
          .forEach(goal -> lines.add("Governor · in progress · " + explain(goal)));
        lines.addAll(review.forecast());
        final var ledger = projects(colony, false);
        if (ledger != null)
        {
            final long approved = ledger.current().stream().filter(entry -> entry.status() == StrategicProjects.Status.APPROVED).count();
            lines.add("Governor · " + approved + " approved projects, " + ledger.history().size() + " recorded outcomes · strategy list / history");
        }
        return List.copyOf(lines);
    }

    private static String explain(final Goal goal)
    {
        return goal.title() + " · " + goal.reason();
    }

    private static String focusId(final ResearchPlanning.Focus focus)
    {
        // Goal title comes from the active growth plan, to retain identity through changing blockers and prerequisites.
        return "focus/" + (focus.objectiveId() == null ? focus.goal() : focus.objectiveId());
    }

    static List<ResearchPlanning.Focus> orderFocus(final IColony colony, final List<ResearchPlanning.Focus> focus)
    {
        final var review = current(colony);
        if (review == null || review.selected() == null || focus.size() < 2)
        {
            return focus;
        }
        return focus.stream().sorted(Comparator
          .comparing((ResearchPlanning.Focus entry) -> !focusId(entry).equals(review.selected().id()))
          .thenComparing(entry -> !review.response().supports(focusId(entry)))).toList();
    }

    /** Controls new forecast spending only; active orders and shared reservations retain their native owners. */
    static boolean researchFirst(final IColony colony)
    {
        final var review = current(colony);
        if (review == null)
        {
            return false;
        }
        final var ledger = projects(colony, false);
        if (ledger != null && GovernorSettings.mode(colony) == GovernorSettings.Mode.ADVISORY)
        {
            return ledger.current().stream().anyMatch(entry -> entry.status() == StrategicProjects.Status.APPROVED
              && entry.proposal().category() == Category.RESEARCH);
        }
        return review.selected() != null && review.selected().category() == Category.RESEARCH;
    }

    static boolean defenseHut(final Block hut)
    {
        return hut == ModBlocks.blockHutGuardTower || hut == ModBlocks.blockHutBarracks || hut == ModBlocks.blockHutBarracksTower;
    }

    /** Policy weights only change the order of peers within a director's existing eligibility gates. */
    static java.util.function.ToIntFunction<Block> hutPriority(final IColony colony, final Category fallback)
    {
        if (!GovernorSettings.enabled(colony))
        {
            return hut -> 0;
        }
        final var policy = GovernorSettings.policy(colony);
        final var weights = policy == Policy.CUSTOM ? GovernorSettings.weights(colony) : Map.<Category, Integer>of();
        final var review = current(colony);
        final var response = review == null ? SettlementResponse.NORMAL : review.response();
        return hut -> {
            boolean priority = switch (response.need())
            {
                case FOOD -> hut == ModBlocks.blockHutFarmer || hut == ModBlocks.blockHutCook || hut == ModBlocks.blockHutDeliveryman;
                case HOUSING -> hut == ModBlocks.blockHutHome;
                default -> false;
            };
            return (priority ? 101 : 0) + StrategicPolicy.weight(policy, weights, hutCategory(hut, fallback));
        };
    }

    private static Category hutCategory(final Block hut, final Category fallback)
    {
        final var id = BuiltInRegistries.BLOCK.getKey(hut);
        return defenseHut(hut) ? Category.DEFENSE
          : hut == ModBlocks.blockHutHome ? Category.HOUSING
          : hut == ModBlocks.blockHutUniversity || hut == ModBlocks.blockHutSchool || hut == ModBlocks.blockHutLibrary ? Category.RESEARCH
          : "minecolonies".equals(id.getNamespace()) && id.getPath().startsWith("blockhut") && SUPPLIERS.contains(id.getPath().substring(8))
            ? Category.SPENDING : fallback;
    }
}
