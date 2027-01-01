// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingAddedModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingRemovedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenAddedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenJobChangedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenRemovedModEvent;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.TavernLivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkAtHomeBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.entity.pathfinding.navigation.MinecoloniesAdvancedPathNavigate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.stream.Collectors;

final class HousingDirector
{
    private static final int CITIZENS_PER_REVIEW = 20;
    private static final int PROPOSALS_PER_CITIZEN = 5;
    private static final int ROUTES_PER_COLONY = 128;
    private static final long REVIEW_INTERVAL = 300;
    private static final long WAKE_INTERVAL = 60;
    private static final long ROUTE_LIFETIME = 900;
    private static final long DAY = 24000;
    private static final int LONG_COMMUTE = 64;

    private record Home(IBuilding building, LivingBuildingModule module) implements HousingMoves.Residence<ICitizenData>
    {
        @Override
        public int capacity()
        {
            return module.getModuleMax();
        }

        @Override
        public int occupancy()
        {
            return module.getAssignedCitizen().size();
        }

        @Override
        public boolean contains(final ICitizenData citizen)
        {
            return module.hasAssignedCitizen(citizen);
        }

        @Override
        public boolean assign(final ICitizenData citizen)
        {
            return module.assignCitizen(citizen) && citizen.getHomeBuilding() == building;
        }

        @Override
        public boolean remove(final ICitizenData citizen)
        {
            return module.removeCitizen(citizen) && citizen.getHomeBuilding() == null;
        }
    }

    private record Commute(int oldLength, int newLength, boolean routed)
    {
        String display()
        {
            return oldLength + " → " + newLength + " blocks by " + (routed ? "walkable route" : "distance estimate");
        }
    }

    private record Relocation(ICitizenData citizen, IBuilding workplace, Home from, Home to, Commute commute,
                              ICitizenData partner, IBuilding partnerWorkplace, Commute partnerCommute)
    {
        int gain()
        {
            return commute.oldLength() - commute.newLength()
              + (partner == null ? 0 : partnerCommute.oldLength() - partnerCommute.newLength());
        }

        boolean routed()
        {
            return commute.routed() && (partner == null || partnerCommute.routed());
        }
    }

    private static final Comparator<Relocation> BEST_MOVE = Comparator.comparing(Relocation::routed).reversed()
      .thenComparing(Comparator.comparingInt(Relocation::gain).reversed()).thenComparingInt(move -> move.citizen().getId());

    private record RouteKey(BlockPos home, BlockPos workplace) {}
    private record CachedRoute(long expires, OptionalInt length) {}
    private record Demand(int citizen, BlockPos workplace, int length) {}
    private record PathIssue(RouteKey commute, boolean headingToWork, int observations) {}

    private static final class Review
    {
        final Map<RouteKey, CachedRoute> routes = new LinkedHashMap<>();
        final Map<Integer, Integer> distances = new HashMap<>();
        final Map<Integer, String> holds = new HashMap<>();
        final Map<Integer, Long> retryAfter = new HashMap<>();
        final Map<Integer, Demand> needs = new HashMap<>();
        final Map<Integer, PathIssue> pathIssues = new HashMap<>();
        long lastReview = -WAKE_INTERVAL;
        long nextReview;
        int cursor;
        int routeRotation;
        boolean pausedForRepair;
        String lastAction = "No relocation applied yet";
    }

    private static final class RouteBudget
    {
        int remaining;

        RouteBudget(final int remaining)
        {
            this.remaining = remaining;
        }
    }

    private final Map<ColonyId, Review> reviews = new HashMap<>();
    private WeakReference<MinecraftServer> server = new WeakReference<>(null);

    void subscribeToMineColonies()
    {
        final var events = IMinecoloniesAPI.getInstance().getEventBus();
        events.subscribe(BuildingAddedModEvent.class, event -> buildingChanged(event.getColony()));
        events.subscribe(BuildingConstructionModEvent.class, event -> buildingChanged(event.getColony()));
        events.subscribe(BuildingRemovedModEvent.class, event -> buildingChanged(event.getColony()));
        events.subscribe(CitizenAddedModEvent.class, event -> wake(event.getColony()));
        events.subscribe(CitizenRemovedModEvent.class, event -> wake(event.getColony()));
        events.subscribe(CitizenJobChangedModEvent.class, event -> wake(event.getColony()));
        events.subscribe(ColonyDeletedModEvent.class, event -> forget(event.getColony()));
    }

    private void buildingChanged(final IColony colony)
    {
        if (colony == null)
        {
            return;
        }
        final Review review = reviews.get(ColonyAutopilot.colonyKey(colony));
        if (review != null)
        {
            review.routes.clear();
        }
        wake(colony);
    }

    void wake(final IColony colony)
    {
        if (colony == null)
        {
            return;
        }
        final Review review = reviews.get(ColonyAutopilot.colonyKey(colony));
        if (review != null)
        {
            review.nextReview = Math.min(review.nextReview, review.lastReview + WAKE_INTERVAL);
        }
    }

    void forget(final IColony colony)
    {
        if (colony == null)
        {
            return;
        }
        reviews.remove(ColonyAutopilot.colonyKey(colony));
        if (colony.getWorld() instanceof ServerLevel level)
        {
            HousingData.get(level).forget(colony.getID());
        }
    }

    void forgetCitizen(final IColony colony, final int citizenId)
    {
        if (colony.getWorld() instanceof ServerLevel level)
        {
            HousingData.get(level).forget(colony.getID(), citizenId);
        }
        final Review review = reviews.get(ColonyAutopilot.colonyKey(colony));
        if (review != null)
        {
            review.needs.remove(citizenId);
            review.distances.remove(citizenId);
            review.holds.remove(citizenId);
            review.retryAfter.remove(citizenId);
            review.pathIssues.remove(citizenId);
        }
        wake(colony);
    }

    boolean setProtected(final IColony colony, final int citizenId, final boolean value)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || colony.getCitizenManager().getCivilian(citizenId) == null)
        {
            return false;
        }
        HousingData.get(level).lock(colony.getID(), citizenId, value);
        final Review review = reviews.get(ColonyAutopilot.colonyKey(colony));
        if (review != null)
        {
            review.needs.remove(citizenId);
        }
        wake(colony);
        return true;
    }

    static int estimatedWalk(final BlockPos home, final BlockPos work)
    {
        return HousingCommutes.estimate(home, work);
    }

    BlockPos housingDemand(final IColony colony)
    {
        final Review review = reviews.get(ColonyAutopilot.colonyKey(colony));
        if (review == null || !enabled(colony))
        {
            return null;
        }
        return review.needs.values().stream().filter(demand -> stillNeedsHousing(colony, demand))
          .min(Comparator.comparingInt(Demand::length).reversed().thenComparingInt(Demand::citizen))
          .map(Demand::workplace).orElse(null);
    }

    private static boolean stillNeedsHousing(final IColony colony, final Demand demand)
    {
        final ICitizenData citizen = colony.getCitizenManager().getCivilian(demand.citizen());
        if (citizen == null || citizen.isChild() || !(colony.getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        final IBuilding work = citizen.getWorkBuilding();
        final IBuilding home = citizen.getHomeBuilding();
        return work != null && availableBuilding(level, work) && work.getID().equals(demand.workplace())
          && (home == null || estimatedWalk(home.getID(), work.getID()) >= LONG_COMMUTE);
    }

    private static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.live(colony, AutopilotConfig.HOUSING_ENABLED);
    }

    void update(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            return;
        }
        if (server.get() != level.getServer())
        {
            reviews.clear();
            server = new WeakReference<>(level.getServer());
        }
        final ColonyId key = ColonyAutopilot.colonyKey(colony);
        if (!enabled(colony) || !GovernorSettings.permits(colony, StrategicPolicy.Category.HOUSING))
        {
            reviews.remove(key);
            return;
        }
        final Review review = reviews.computeIfAbsent(key, ignored -> new Review());
        final long now = level.getGameTime();
        if (review.pausedForRepair || now < review.nextReview)
        {
            return;
        }
        review.lastReview = now;
        review.nextReview = now + REVIEW_INTERVAL;

        final List<ICitizenData> citizens = colony.getCitizenManager().getCitizens().stream()
          .sorted(Comparator.comparingInt(ICitizenData::getId)).toList();
        if (review.cursor >= citizens.size())
        {
            review.cursor = 0;
        }
        if (review.cursor == 0)
        {
            final var liveIds = citizens.stream().map(ICitizenData::getId).collect(Collectors.toSet());
            review.distances.keySet().retainAll(liveIds);
            review.holds.keySet().retainAll(liveIds);
            review.needs.keySet().retainAll(liveIds);
            review.retryAfter.keySet().retainAll(liveIds);
            review.pathIssues.keySet().retainAll(liveIds);
        }
        final var options = new Planning(colony, level, now, review);
        final List<Relocation> candidates = new ArrayList<>();
        final int start = review.cursor;
        final int end = Math.min(start + CITIZENS_PER_REVIEW, citizens.size());
        for (; review.cursor < end; review.cursor++)
        {
            final int offset = (review.cursor - start + review.routeRotation) % (end - start);
            final ICitizenData citizen = citizens.get(start + offset);
            review.needs.remove(citizen.getId());
            final IBuilding work = citizen.getWorkBuilding();
            final IBuilding residence = citizen.getHomeBuilding();
            observePathIssue(review, citizen, residence, work);
            final Home from = residence == null ? null : options.homes.get(residence.getID());
            final int length = work == null || residence == null ? -1 : estimatedWalk(residence.getID(), work.getID());
            if (length >= 0)
            {
                review.distances.put(citizen.getId(), length);
            }
            else
            {
                review.distances.remove(citizen.getId());
            }
            final String hold = options.hold(citizen, work, from);
            final Relocation choice = hold == null ? options.choose(citizen, work, from, length) : null;
            if (choice != null)
            {
                candidates.add(choice);
                review.holds.remove(citizen.getId());
            }
            else
            {
                review.holds.put(citizen.getId(), hold != null ? hold : "no closer eligible vacancy or mutual swap");
                final boolean eligibleForNewHousing = (hold == null
                  || residence == null && work != null && availableBuilding(level, work) && !citizen.isChild() && !workAtHome(work)
                    && !options.data.assignment(colony.getID(), citizen.getId()).protectedByPlayer())
                  && ProviderMilitary.changeHold(citizen, MilitaryApi.CitizenOperation.HOUSING, null, null) == null;
                final int need = residence == null ? Integer.MAX_VALUE : length;
                if (eligibleForNewHousing && need >= LONG_COMMUTE)
                {
                    review.needs.put(citizen.getId(), new Demand(citizen.getId(), work.getID(), need));
                }
            }
        }
        if (review.cursor == citizens.size())
        {
            review.routeRotation = (review.routeRotation + 1) % CITIZENS_PER_REVIEW;
        }
        candidates.sort(BEST_MOVE);
        int applied = 0;
        final int limit = AutopilotConfig.get(colony, AutopilotConfig.HOUSING_MAX_MOVES);
        for (final Relocation move : candidates)
        {
            final var result = options.apply(move);
            if (result == HousingMoves.Result.INCONSISTENT || result == HousingMoves.Result.APPLIED && ++applied >= limit)
            {
                break;
            }
        }
    }

    List<String> status(final IColony colony)
    {
        if (!enabled(colony))
        {
            return List.of("Smart Housing is off");
        }
        final Review review = reviews.get(ColonyAutopilot.colonyKey(colony));
        if (review == null)
        {
            return List.of("Smart Housing is waiting for its first commute review");
        }
        final int average = (int) Math.round(review.distances.values().stream().mapToInt(Integer::intValue).average().orElse(0));
        final int longest = review.distances.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        final Map<String, Integer> reasons = new TreeMap<>();
        review.holds.values().forEach(reason -> reasons.merge(reason, 1, Integer::sum));
        final List<String> lines = new ArrayList<>(List.of(
          "Smart Housing reviewed " + review.distances.size() + " worker commutes, averaging " + average + " blocks (longest " + longest + ", estimates)",
          review.lastAction));
        if (!reasons.isEmpty())
        {
            lines.add("Housing waiting on " + String.join(", ", reasons.entrySet().stream().map(e -> e.getValue() + " " + e.getKey()).toList()));
        }
        final BlockPos demand = housingDemand(colony);
        if (demand != null)
        {
            lines.add("Housing demand near workplace at " + demand.toShortString());
        }
        final long repeated = review.pathIssues.values().stream().filter(issue -> issue.observations() >= 2).count();
        if (repeated > 0)
        {
            lines.add("MineColonies repeatedly reported navigation trouble near home or work for " + repeated + " residents");
        }
        return List.copyOf(lines);
    }

    private static void observePathIssue(final Review review, final ICitizenData citizen, final IBuilding home, final IBuilding work)
    {
        final int id = citizen.getId();
        final var entity = citizen.getEntity().orElse(null);
        if (home != null && work != null && estimatedWalk(home.getID(), work.getID()) > 12 && entity != null
              && entity.getNavigation() instanceof MinecoloniesAdvancedPathNavigate navigation)
        {
            final BlockPos target = navigation.getTargetPos();
            final var result = navigation.getPathResult();
            if (target != null && (navigation.getStuckHandler() != null && navigation.isStuck()
                  || result != null && !result.isCancelled() && result.failedToReachDestination()))
            {
                final boolean towardWork = estimatedWalk(target, work.getID()) <= 6;
                if (towardWork || estimatedWalk(target, home.getID()) <= 6)
                {
                    final RouteKey commute = new RouteKey(home.getID(), work.getID());
                    final PathIssue previous = review.pathIssues.get(id);
                    final int observations = previous != null && previous.commute().equals(commute) && previous.headingToWork() == towardWork
                      ? 2 : 1;
                    review.pathIssues.put(id, new PathIssue(commute, towardWork, observations));
                    return;
                }
            }
        }
        review.pathIssues.remove(id);
    }

    private static boolean workAtHome(final IBuilding building)
    {
        return building.getModule(WorkAtHomeBuildingModule.class) != null;
    }

    private static boolean preservesHousehold(final ICitizenData citizen, final Home home)
    {
        final ICitizenData partner = citizen.getPartner();
        return partner != null && home.contains(partner) || home.module().getAssignedCitizen().stream().anyMatch(resident ->
          resident != citizen && (citizen.getSiblings().contains(resident.getId()) || resident.getSiblings().contains(citizen.getId())
            || citizen.getChildren().contains(resident.getId()) || resident.getChildren().contains(citizen.getId())));
    }

    private static boolean automatic(final IColony colony, final Home home)
    {
        return automatic(colony, home.module());
    }

    static boolean automatic(final IColony colony, final LivingBuildingModule module)
    {
        final HiringMode mode = module.getHiringMode();
        return mode == HiringMode.AUTO || mode == HiringMode.DEFAULT
          && colony.getSettings().getSetting(BuildingTownHall.AUTO_HOUSING_MODE).getValue();
    }

    private static boolean liveHome(final ServerLevel level, final Home home)
    {
        return home != null && home.capacity() > 0 && !(home.module() instanceof TavernLivingBuildingModule)
          && availableBuilding(level, home.building()) && !workAtHome(home.building());
    }

    private static boolean availableBuilding(final ServerLevel level, final IBuilding building)
    {
        return building.getBuildingLevel() > 0 && !building.isDeconstructed() && level.isLoaded(building.getID());
    }

    private static final class Planning
    {
        private final IColony colony;
        private final ServerLevel level;
        private final long now;
        private final Review review;
        private final HousingData data;
        private final Map<BlockPos, Home> homes = new HashMap<>();
        private final int minimum;
        private final long cooldown;
        private final boolean swaps;
        private final RouteBudget budget;

        Planning(final IColony colony, final ServerLevel level, final long now, final Review review)
        {
            this.colony = colony;
            this.level = level;
            this.now = now;
            this.review = review;
            data = HousingData.get(level);
            minimum = AutopilotConfig.get(colony, AutopilotConfig.HOUSING_MIN_GAIN);
            cooldown = DAY * AutopilotConfig.get(colony, AutopilotConfig.HOUSING_COOLDOWN_DAYS);
            swaps = AutopilotConfig.live(colony, AutopilotConfig.HOUSING_SWAPS);
            budget = new RouteBudget(AutopilotConfig.get(colony, AutopilotConfig.HOUSING_ROUTE_CHECKS));
            for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values())
            {
                final LivingBuildingModule module = building.getModule(LivingBuildingModule.class);
                if (module != null)
                {
                    final Home home = new Home(building, module);
                    if (liveHome(level, home))
                    {
                        homes.put(building.getID(), home);
                    }
                }
            }
        }

        String hold(final ICitizenData citizen, final IBuilding work, final Home home)
        {
            final String military = ProviderMilitary.changeHold(citizen, MilitaryApi.CitizenOperation.HOUSING, null, null);
            if (military != null) { return military; }
            final var assignment = data.assignment(colony.getID(), citizen.getId());
            if (assignment.protectedByPlayer())
            {
                return "protected assignments";
            }
            if (citizen.isChild() || home != null && preservesHousehold(citizen, home))
            {
                return "household or child protections";
            }
            if (work == null)
            {
                return "without a workplace";
            }
            if (!availableBuilding(level, work))
            {
                return "with an unavailable workplace";
            }
            if (workAtHome(work) || citizen.getHomeBuilding() != null && workAtHome(citizen.getHomeBuilding()))
            {
                return "live-in workers";
            }
            if (home == null || !home.contains(citizen))
            {
                return "without an available residence";
            }
            if (!automatic(colony, home))
            {
                return "manual residences";
            }
            if (citizen.isPaused() || citizen.getEntity().map(entity -> entity.isSleeping()).orElse(false))
            {
                return "paused or sleeping residents";
            }
            if (!HousingMoves.eligible(false, false, false, now, assignment.lastMove(), cooldown))
            {
                return "relocation cooldowns";
            }
            if (now < review.retryAfter.getOrDefault(citizen.getId(), 0L))
            {
                return "native assignment retry delays";
            }
            review.retryAfter.remove(citizen.getId());
            return null;
        }

        Relocation choose(final ICitizenData citizen, final IBuilding work, final Home from, final int distance)
        {
            final var closer = homes.values().stream().filter(home -> !home.equals(from) && automatic(colony, home)
                  && home.capacity() >= home.occupancy() && (swaps || home.capacity() > home.occupancy()))
                .filter(home -> budget.remaining > 0 || estimatedWalk(home.building().getID(), work.getID()) < distance
                  || review.routes.containsKey(new RouteKey(home.building().getID(), work.getID())))
              .sorted(Comparator.comparingInt((Home home) -> estimatedWalk(home.building().getID(), work.getID()))
                .thenComparing(home -> home.building().getID()))
              .limit(PROPOSALS_PER_CITIZEN).toList();
            Relocation best = null;
            for (final Home to : closer)
            {
                final Commute commute = compare(work, from, to);
                if (commute == null)
                {
                    continue;
                }
                if (to.occupancy() < to.capacity())
                {
                    final Relocation move = new Relocation(citizen, work, from, to, commute, null, null, null);
                    best = best == null || BEST_MOVE.compare(move, best) < 0 ? move : best;
                }
                else
                {
                    for (final ICitizenData other : to.module().getAssignedCitizen())
                    {
                        final IBuilding otherWork = other.getWorkBuilding();
                        if (hold(other, otherWork, to) == null)
                        {
                            final Commute returnCommute = compare(otherWork, to, from);
                            if (returnCommute != null)
                            {
                                final Relocation move = new Relocation(citizen, work, from, to, commute, other, otherWork, returnCommute);
                                best = best == null || BEST_MOVE.compare(move, best) < 0 ? move : best;
                            }
                        }
                    }
                }
            }
            return best;
        }

        private Commute compare(final IBuilding work, final Home from, final Home to)
        {
            final BlockPos workplace = work.getID();
            final BlockPos currentHome = from.building().getID();
            final BlockPos proposedHome = to.building().getID();
            final CachedRoute oldRoute = checkedRoute(currentHome, workplace);
            final CachedRoute newRoute = checkedRoute(proposedHome, workplace);
            if (oldRoute != null && oldRoute.length().isPresent() && newRoute != null && newRoute.length().isEmpty())
            {
                return null;
            }
            final boolean routed = oldRoute != null && oldRoute.length().isPresent() && newRoute != null && newRoute.length().isPresent();
            final int oldLength = routed ? oldRoute.length().getAsInt() : estimatedWalk(currentHome, workplace);
            final int newLength = routed ? newRoute.length().getAsInt() : estimatedWalk(proposedHome, workplace);
            return HousingMoves.improves(oldLength, newLength, minimum) ? new Commute(oldLength, newLength, routed) : null;
        }

        private CachedRoute checkedRoute(final BlockPos home, final BlockPos work)
        {
            final RouteKey key = new RouteKey(home, work);
            final CachedRoute cached = review.routes.get(key);
            if (cached != null && cached.expires() > now)
            {
                return cached;
            }
            if (budget.remaining <= 0)
            {
                return null;
            }
            budget.remaining--;
            final CachedRoute route = new CachedRoute(now + ROUTE_LIFETIME, HousingCommutes.route(level, home, work));
            review.routes.put(key, route);
            if (review.routes.size() > ROUTES_PER_COLONY)
            {
                review.routes.remove(review.routes.keySet().iterator().next());
            }
            return route;
        }

        HousingMoves.Result apply(final Relocation relocation)
        {
            final var citizen = relocation.citizen();
            final var partner = relocation.partner();
            final Home from = relocation.from();
            final Home to = relocation.to();
            if (!enabled(colony) || !liveHome(level, from) || !liveHome(level, to) || !automatic(colony, to)
                  || citizen.getHomeBuilding() != from.building() || citizen.getWorkBuilding() != relocation.workplace()
                  || hold(citizen, relocation.workplace(), from) != null
                  || partner != null && (partner.getHomeBuilding() != to.building() || partner.getWorkBuilding() != relocation.partnerWorkplace()
                    || hold(partner, relocation.partnerWorkplace(), to) != null))
            {
                return HousingMoves.Result.REFUSED;
            }
            final var transfer = new HousingMoves.Transfer<>(citizen, from, to);
            final var changes = partner == null ? List.of(transfer) : List.of(transfer, new HousingMoves.Transfer<>(partner, to, from));
            // Both members of a swap must still be releasable at the actual destinations.
            if (ProviderMilitary.changeHold(citizen, MilitaryApi.CitizenOperation.HOUSING, null, to.building().getID()) != null
                  || partner != null && ProviderMilitary.changeHold(partner, MilitaryApi.CitizenOperation.HOUSING, null, from.building().getID()) != null)
            {
                return HousingMoves.Result.REFUSED;
            }
            final BlockPos oldBed = citizen.getBedPos();
            final BlockPos otherBed = partner == null ? null : partner.getBedPos();
            final HousingMoves.Result result = HousingMoves.apply(changes);
            if (result == HousingMoves.Result.RESTORED && (citizen.getHomeBuilding() != from.building()
                  || partner != null && partner.getHomeBuilding() != to.building()))
            {
                return inconsistent(citizen);
            }
            if (result == HousingMoves.Result.RESTORED)
            {
                citizen.setBedPos(oldBed);
                if (partner != null)
                {
                    partner.setBedPos(otherBed);
                }
            }
            if (result == HousingMoves.Result.REFUSED || result == HousingMoves.Result.RESTORED)
            {
                if (result == HousingMoves.Result.RESTORED)
                {
                    review.retryAfter.put(citizen.getId(), now + ROUTE_LIFETIME);
                    if (partner != null)
                    {
                        review.retryAfter.put(partner.getId(), now + ROUTE_LIFETIME);
                    }
                    review.lastAction = "Residence declined relocation for " + citizen.getName() + ". Original assignments restored.";
                }
                return result;
            }
            if (result == HousingMoves.Result.INCONSISTENT)
            {
                return inconsistent(citizen);
            }
            data.moved(colony.getID(), citizen.getId(), now);
            review.distances.put(citizen.getId(), estimatedWalk(to.building().getID(), relocation.workplace().getID()));
            review.needs.remove(citizen.getId());
            review.holds.remove(citizen.getId());
            review.pathIssues.remove(citizen.getId());
            if (partner != null)
            {
                data.moved(colony.getID(), partner.getId(), now);
                review.distances.put(partner.getId(), estimatedWalk(from.building().getID(), relocation.partnerWorkplace().getID()));
                review.needs.remove(partner.getId());
                review.holds.remove(partner.getId());
                review.pathIssues.remove(partner.getId());
            }
            review.lastAction = partner == null
              ? "Relocated " + citizen.getName() + " (" + relocation.commute().display() + ")"
              : "Swapped homes for " + citizen.getName() + " (" + relocation.commute().display() + ") and " + partner.getName()
                + " (" + relocation.partnerCommute().display() + ")";
            return result;
        }

        private HousingMoves.Result inconsistent(final ICitizenData citizen)
        {
            review.pausedForRepair = true;
            review.lastAction = "Housing suspended after a relocation involving " + citizen.getName()
              + " failed to restore. Check the affected residences.";
            ColonyAutopilot.LOGGER.error("[{}] {}", colony.getName(), review.lastAction);
            return HousingMoves.Result.INCONSISTENT;
        }
    }
}
