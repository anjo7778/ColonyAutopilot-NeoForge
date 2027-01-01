// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.backwards.colonyautopilot.DependencyResolver.Decision;
import static com.backwards.colonyautopilot.DependencyResolver.Node;
import static com.backwards.colonyautopilot.DependencyResolver.State;

final class ResearchPlanning
{
    sealed interface Need permits Research, BuildingLevel, Unlock, Site, External, Population, Placement, Observation {}
    record Research(ResourceLocation branch, ResourceLocation id) implements Need {}
    record BuildingLevel(ResourceLocation hut, int level, boolean total) implements Need {}
    record Unlock(ResourceLocation hut, int level) implements Need {}
    record Site(BlockPos pos, int level) implements Need {}
    record External(String reason) implements Need {}
    record Population(List<Need> options) implements Need {}
    record Placement(ResourceLocation hut, int count) implements Need {}
    record Observation(String id, String title, State state, String evidence) implements Need
    {
        Observation(final String id, final String title) { this(id, title, null, ""); }
    }

    sealed interface Action permits Study, Place, Order {}
    record Study(Research research) implements Action {}
    record Place(ResourceLocation hut) implements Action {}
    record Order(BlockPos site, int level) implements Action {}

    record Hut(ResourceLocation type, BlockPos pos, int level, int maxLevel, int orderedLevel, boolean staffed, boolean parked) {}
    record Step(ResourceLocation hut, String name, int citizens, int count, int level) {}
    record Technology(Supplier<Decision<Action>> readiness, List<List<Need>> requirements)
    {
        Technology(final Decision<Action> decision)
        {
            this(() -> decision, List.of());
        }
    }
    record Focus(String goal, Decision<Action> decision, ResourceLocation objectiveId, int priority,
                 ResearchPolicy.Priority researchPriority)
    {
        Focus(final String goal, final Decision<Action> decision, final ResourceLocation objectiveId, final int priority)
        {
            this(goal, decision, objectiveId, priority, null);
        }

        Focus(final String goal, final Decision<Action> decision)
        {
            this(goal, decision, null, 50);
        }
    }

    interface Colony
    {
        List<Hut> huts(ResourceLocation type);
        Hut hut(BlockPos site);
        int count(ResourceLocation type);
        boolean waived(ResourceLocation type);
        boolean unlocked(ResourceLocation type, int level);
        default String unlockHold(final ResourceLocation type, final int level) { return null; }
        List<Research> unlocks(ResourceLocation type, int level);
        Technology technology(Research research);
        default List<List<Need>> declaredResearch(final Research research) { return List.of(); }
        String name(ResourceLocation type);
        int citizens();
        ResourceLocation townHall();
        ResourceLocation builderHut();
        boolean canBuild(BlockPos builder, BlockPos site);
        String siteHold(Hut hut);
        default String materialHold(final Hut hut) { return null; }
        default List<Observation> materialEvidence(final Hut hut, final String nodeId) { return List.of(); }
        default boolean builderNeedsMissingWorkshop(){return false;}
        boolean upgradesEnabled();
        Decision<Action> placement(ResourceLocation type);
        String orderProgress(BlockPos site);
    }

    private final Colony colony;
    private final DependencyResolver<Need, Action> resolver;
    private final ResearchGraphTrace graph;

    ResearchPlanning(final Colony colony)
    {
        this(colony, false);
    }

    ResearchPlanning(final Colony colony, final boolean remember)
    {
        this.colony = colony;
        graph = remember ? new ResearchGraphTrace() : null;
        resolver = remember ? new DependencyResolver<>(this::inspectAndRemember, this::label, graph::decided)
          : new DependencyResolver<>(this::inspect, this::label);
    }

    private Node<Need, Action> inspectAndRemember(final Need need)
    {
        final var node = inspect(need);
        graph.declared(need, node);
        return node;
    }

    PlanningGraph.Snapshot dependencyGraph(final long now)
    {
        return graph.finish(now, this::inspect, this::label, need -> need instanceof Research research
          ? colony.declaredResearch(research) : List.of());
    }

    private void remember(final String id, final Focus focus, final String authority, final List<Need> alternatives)
    {
        if (graph != null) { graph.root(id, focus.goal(), focus.priority(), authority, focus.decision(), alternatives); }
    }

    void recordProviderStudy(final String owner, final ResourceLocation request, final Research study,
      final int priority, final State result, final String detail)
    {
        if (graph == null) { return; }
        graph.root("goal/provider/" + owner + "/" + request, "Provider study " + study.id(), priority,
          "Addon request · " + owner, new Decision<>(result, null, detail), List.of(study));
    }

    private void siteCheck(final Site site, final String id, final String title, final State state, final String evidence)
    {
        if (graph != null)
        {
            graph.fact(site, new Observation(ResearchGraphTrace.key(site) + "/" + id, title, state, evidence));
        }
    }

    static Decision<Action> readyToStudy(final Research research, final String name, final int workers,
      final boolean slotAvailable, final Supplier<String> missingSupplies)
    {
        if (workers == 0)
        {
            return Decision.waitFor(name + " needs a researcher assigned at the University");
        }
        if (!slotAvailable)
        {
            return Decision.waitFor(name + " is waiting for a free University research slot");
        }
        final String shortage = missingSupplies.get();
        return shortage == null ? Decision.act(new Study(research), "start research " + name)
          : Decision.waitFor(new Study(research), name + " needs " + shortage);
    }

    static <T, K> List<T> prefer(final List<T> priority, final List<T> background, final Function<T, K> key)
    {
        final var ordered = new LinkedHashMap<K, T>();
        priority.forEach(entry -> ordered.putIfAbsent(key.apply(entry), entry));
        background.forEach(entry -> ordered.putIfAbsent(key.apply(entry), entry));
        return List.copyOf(ordered.values());
    }

    List<Focus> plan(final List<Step> steps, final int lookahead, final List<Research> populationResearch)
    {
        final List<Focus> focus = new ArrayList<>();
        if (!populationResearch.isEmpty())
        {
            final Need goal = new Population(new ArrayList<>(populationResearch));
            final Decision<Action> decision = resolver.resolve(goal);
            if (decision.state() != State.DONE)
            {
                final var selected = new Focus("Population capacity", decision, null, 90);
                focus.add(selected);
                remember("goal/legacy/population", selected, "MineColonies population research", List.of(goal));
            }
        }
        int remaining = lookahead;
        for (final Step step : steps)
        {
            if (colony.waived(step.hut()))
            {
                continue;
            }
            final BuildingLevel level = new BuildingLevel(step.hut(), step.level(), false);
            if (step.level() > 0 ? currentLevel(level) >= step.level() : colony.count(step.hut()) >= step.count())
            {
                continue;
            }
            final String goalId = "goal/legacy/" + step.hut() + "/" + step.level() + "/" + step.count();
            final String title = step.level() > 0 ? step.name() + " level " + step.level() : step.name();
            final Need need = step.level() > 0 ? level : new Unlock(step.hut(), 1);
            if (colony.citizens() < step.citizens() || step.level() == 0 && step.hut().equals(colony.townHall()))
            {
                final String reason = colony.citizens() < step.citizens() ? "waits for " + step.citizens() + " citizens"
                  : "waits for its founder to place the Town Hall";
                remember(goalId, new Focus(title, Decision.waitFor(reason)), "Configured legacy plan", List.of(need));
                break;
            }
            if (remaining-- <= 0) { break; }
            final Decision<Action> decision = resolver.resolve(need);
            if (decision.state() != State.DONE)
            {
                final var selected = new Focus(title, decision);
                focus.add(selected);
                remember(goalId, selected, "Configured legacy plan", List.of(need));
            }
        }
        return List.copyOf(focus);
    }

    /** A native citizen ceiling can be an essential prerequisite of observed labor, even with no legacy build list. */
    Focus observedPopulation(final List<Research> populationResearch, final String observation)
    {
        if (observation == null || populationResearch.isEmpty()) { return null; }
        final Need need = new Population(new ArrayList<>(populationResearch));
        final Decision<Action> decision = resolver.resolve(need);
        if (decision.state() == State.DONE) { return null; }
        final var selected = new Focus("Population capacity",
          new Decision<>(decision.state(), decision.action(), observation + " · " + decision.reason()),
          ResourceLocation.fromNamespaceAndPath("colonyautopilot", "need/population_capacity"), 90);
        remember("goal/observed/population_capacity", selected, "Observed labor at the native population limit", List.of(need));
        return selected;
    }

    Focus observedNeed(final AdaptiveDevelopment.Goal goal)
    {
        Decision<Action> best = null;
        final List<Need> alternatives = new ArrayList<>();
        for (final var target : goal.choices())
        {
            final Need need = target.site() != null ? new Site(target.site(), target.level())
              : target.level() > 0 ? new BuildingLevel(target.hut(), target.level(), false) : new Placement(target.hut(), target.count());
            final Decision<Action> option;
            if (colony.waived(target.hut()))
            {
                option = Decision.blocked(colony.name(target.hut()) + " is excluded or its design is unavailable");
                if (graph != null) { graph.declared(need, new Node<>(option)); graph.decided(need, option); }
            }
            else if (target.site() != null)
            {
                final Hut hut = colony.hut(target.site());
                option = hut == null || !hut.type().equals(target.hut()) || hut.maxLevel() < target.level()
                  ? Decision.blocked("the selected site is no longer eligible") : resolver.resolve(new Site(target.site(), target.level()));
            }
            else
            {
                option = resolver.resolve(need);
            }
            alternatives.add(need);
            if (best == null || option.state().ordinal() < best.state().ordinal())
            {
                best = option;
            }
        }
        final var decision = best == null ? Decision.<Action>waitFor(goal.observation())
          : best.state() == State.DONE ? Decision.<Action>waitFor(goal.observation() + " · verify the native service is working")
            : new Decision<>(best.state(), best.action(), goal.observation() + " · " + best.reason());
        final var selected = new Focus(goal.result(), decision, ResourceLocation.fromNamespaceAndPath("colonyautopilot", "need/" + goal.id().replace(':', '/')), goal.urgency());
        remember("goal/observed/" + goal.id(), selected, "Observed live service need", alternatives);
        return selected;
    }

    /** Optional future work uses the ordinary native dependency graph without inheriting essential spending priority. */
    Focus observedIntent(final DevelopmentAgenda.Goal goal, final String hold)
    {
        final Decision<Action> resolved = resolver.resolve(goal.need());
        if (resolved.state() == State.DONE) { return null; }
        // Holds cover prerequisite placement/upgrades and supply-bearing Study actions alike.
        // Already running native projects remain observed; their ownership and payment are unchanged.
        final Decision<Action> decision = hold != null && resolved.state() != State.IN_PROGRESS
          ? Decision.waitFor(goal.observation() + " · " + hold)
          : new Decision<>(resolved.state(), resolved.action(), goal.observation() + " · " + resolved.reason());
        final var selected = new Focus(goal.result(), decision, goal.id(), goal.urgency(), goal.priority());
        remember("goal/intent/" + goal.id(), selected, "Colony endless-expansion intent · useful native research", List.of(goal.need()));
        return selected;
    }

    Focus profile(final GrowthProfiles.Objective objective, final String hold, final boolean hasPlacement,
      final java.util.function.Predicate<BlockPos> eligibleSite)
    {
        final Decision<Action> decision;
        List<Need> alternatives = List.of(new Placement(objective.hut(), objective.count()));
        if (hold != null)
        {
            decision = Decision.waitFor(hold);
        }
        else if (objective.level() > 0 && hasPlacement)
        {
            final var sites = colony.huts(objective.hut()).stream().filter(hut -> eligibleSite.test(hut.pos()))
              .filter(hut -> hut.maxLevel() >= objective.level())
              .sorted(Comparator.comparing((Hut hut) -> hut.orderedLevel() <= hut.level())
                .thenComparing(Hut::parked).thenComparing(Comparator.comparingInt(Hut::level).reversed()).thenComparing(Hut::pos))
              .toList();
            alternatives = sites.stream().<Need>map(hut -> new Site(hut.pos(), objective.level())).toList();
            decision = sites.isEmpty() ? Decision.blocked("No eligible hut has a schematic level " + objective.level())
              : bestSite(sites, objective.level());
        }
        else if (objective.hut().equals(colony.townHall()))
        {
            decision = Decision.waitFor("the colony needs its founder to place its Town Hall");
        }
        else if (colony.unlocked(objective.hut(), 1))
        {
            decision = colony.placement(objective.hut());
            if (graph != null) { graph.decided(alternatives.getFirst(), decision); }
        }
        else
        {
            final Need unlock = new Unlock(objective.hut(), 1);
            alternatives = List.of(unlock);
            decision = resolver.resolve(unlock);
        }
        final var selected = new Focus(objective.name(), decision, objective.id(), objective.priority());
        remember("goal/profile/" + objective.id(), selected, "Colony-selected growth profile", alternatives);
        return selected;
    }

    private Decision<Action> bestSite(final List<Hut> sites, final int target)
    {
        Decision<Action> best = null;
        for (final Hut hut : sites)
        {
            final Decision<Action> candidate = resolver.resolve(new Site(hut.pos(), target));
            if (best == null || candidate.state().ordinal() < best.state().ordinal())
            {
                best = candidate;
            }
            if (candidate.state() == State.DONE || candidate.state() == State.IN_PROGRESS || candidate.state() == State.ACTION)
            {
                break;
            }
        }
        return best;
    }

    private Node<Need, Action> inspect(final Need need)
    {
        return switch (need)
        {
            case Unlock unlock -> inspectUnlock(unlock);
            case BuildingLevel building -> inspectBuilding(building);
            case Site site -> inspectSite(site);
            case Research research ->
            {
                final Technology tech = colony.technology(research);
                yield new Node<>(tech.readiness(), tech.requirements());
            }
            case External external -> new Node<>(Decision.waitFor(external.reason()));
            case Population population -> new Node<>(Decision.waitFor("waiting for the population-cap effect"), List.of(population.options()));
            case Placement placement when colony.count(placement.hut()) >= placement.count() -> new Node<>(Decision.done());
            case Placement placement -> new Node<>(() -> colony.placement(placement.hut()), List.of(List.of(new Unlock(placement.hut(), 1))));
            case Observation observation -> new Node<>(Decision.waitFor(observation.title()));
        };
    }

    private Node<Need, Action> inspectUnlock(final Unlock unlock)
    {
        if (colony.unlocked(unlock.hut(), unlock.level()))
        {
            return new Node<>(Decision.done());
        }
        final String policyHold = colony.unlockHold(unlock.hut(), unlock.level());
        if (policyHold != null)
        {
            return new Node<>(Decision.blocked(policyHold));
        }
        final List<Need> options = new ArrayList<>(colony.unlocks(unlock.hut(), unlock.level()));
        if (options.isEmpty())
        {
            return new Node<>(Decision.blocked("no available research grants " + label(unlock)));
        }
        return new Node<>(Decision.waitFor("waiting for the research effect for " + label(unlock)), List.of(options));
    }

    private int currentLevel(final BuildingLevel building)
    {
        final var levels = colony.huts(building.hut()).stream().mapToInt(Hut::level);
        return building.total() ? levels.sum() : levels.max().orElse(0);
    }

    private Node<Need, Action> inspectBuilding(final BuildingLevel building)
    {
        final int current = currentLevel(building);
        if (current >= building.level())
        {
            return new Node<>(Decision.done());
        }
        final String name = label(building);
        final String context = building.total()
          ? colony.name(building.hut()) + " " + current + "/" + building.level() + " completed levels" : "";
        if (colony.waived(building.hut()))
        {
            return new Node<>(() -> Decision.blocked(name + " is disabled or has no blueprint in this colony"), List.of(), context);
        }
        final int needed = building.level() - current;
        final List<Need> sites = colony.huts(building.hut()).stream()
          .filter(hut -> hut.level() < hut.maxLevel() && (building.total() || hut.maxLevel() >= building.level()))
          .sorted(Comparator.comparing((Hut hut) -> hut.orderedLevel() <= hut.level())
            .thenComparing(Hut::parked).thenComparing(Comparator.comparingInt(Hut::level).reversed()).thenComparing(Hut::pos))
          .<Need>map(hut -> new Site(hut.pos(), building.total() ? Math.min(hut.maxLevel(), hut.level() + needed) : building.level()))
          .toList();
        if (!sites.isEmpty())
        {
            // A total-level research gate also accepts another level-one hut when the
            // first Builder upgrade itself owes materials from a locked workshop.
            var huts=colony.huts(building.hut());
            if(building.total() && huts.size()<building.level() && huts.stream().allMatch(h->h.level()>0 && !h.parked() && h.orderedLevel()<=h.level() && colony.siteHold(h)==null)
                && colony.builderNeedsMissingWorkshop()){
                var options=new ArrayList<>(sites);
                options.add(new Placement(building.hut(),huts.size()+1));
                return new Node<>(()->Decision.waitFor(name+" is still below the required total"),List.of(options),context);
            }
            return new Node<>(() -> Decision.waitFor(name + " is still below the required level"), List.of(sites), context);
        }
        if (building.hut().equals(colony.townHall()) && !colony.huts(building.hut()).isEmpty())
        {
            return new Node<>(() -> Decision.blocked(name + " exceeds the Town Hall blueprint's maximum level"), List.of(), context);
        }
        if (!colony.huts(building.hut()).isEmpty() && !building.total())
        {
            return new Node<>(Decision.blocked(name + " exceeds the existing blueprint's maximum level"));
        }
        if (building.hut().equals(colony.townHall()))
        {
            return new Node<>(Decision.waitFor("the colony needs a Town Hall placed by its founder"));
        }
        return new Node<>(() -> colony.placement(building.hut()), List.of(List.of(new Unlock(building.hut(), 1))), context);
    }

    private Node<Need, Action> inspectSite(final Site site)
    {
        final Hut hut = colony.hut(site.pos());
        final String name = label(site);
        if (hut == null) { return new Node<>(Decision.blocked(name + " no longer has a registered hut")); }
        if (hut.level() >= site.level())
        {
            return new Node<>(Decision.done());
        }
        if (hut.orderedLevel() > hut.level())
        {
            return new Node<>(Decision.inProgress(name + " has a work order to reach level " + hut.orderedLevel()
              + colony.orderProgress(hut.pos())));
        }
        siteCheck(site, "site", "Native site, style and commitment permit the work", null, "");
        siteCheck(site, "crew", "Native Builder is staffed and can reach the site", null, "");
        siteCheck(site, "materials", "Blueprint materials are available for admission review", null, "");
        if (!colony.upgradesEnabled())
        {
            return new Node<>(Decision.waitFor(name + " needs a work order (autoupgrade.enabled is off)"));
        }
        if (hut.parked())
        {
            return new Node<>(Decision.waitFor(name + " is waiting for its work-order retry"));
        }
        final int nextLevel = hut.level() + 1;
        final String hold = colony.siteHold(hut);
        siteCheck(site, "site", "Native site, style and commitment permit the work", hold == null ? State.DONE : State.WAIT,
          hold == null ? "" : hold);
        if (hold != null)
        {
            return new Node<>(Decision.waitFor(name + " " + hold));
        }

        final List<List<Need>> requirements = new ArrayList<>();
        requirements.add(List.of(new Unlock(hut.type(), nextLevel)));
        if (!hut.type().equals(colony.townHall()) && nextLevel > 1)
        {
            requirements.add(List.of(new BuildingLevel(colony.townHall(), nextLevel - 1, false)));
        }

        final List<Hut> crews = colony.huts(colony.builderHut()).stream()
          .filter(crew -> crew.staffed() && colony.canBuild(crew.pos(), hut.pos()))
          .sorted(Comparator.comparingInt(Hut::level).reversed().thenComparing(Hut::pos))
          .toList();
        final boolean selfBuild = hut.type().equals(colony.builderHut()) && (hut.staffed() || nextLevel == 1);
        final boolean qualifiedCrew = crews.stream().anyMatch(crew -> crew.level() >= nextLevel || crew.level() >= crew.maxLevel() && crew.level() >= 5);
        siteCheck(site, "crew", "Native Builder is staffed and can reach the site", qualifiedCrew ? State.DONE : State.WAIT,
          qualifiedCrew ? "" : selfBuild ? "Native first Builder rules can proceed while staffing is verified" : "No eligible Builder at the required tier and range");
        if (selfBuild || qualifiedCrew)
        {
            return new Node<>(() ->
            {
                final String material = colony.materialHold(hut);
                siteCheck(site, "materials", "Blueprint materials are available for admission review", material == null ? null : State.WAIT,
                  material == null ? "No material hold was found in the current checks" : material);
                if (graph != null)
                {
                    colony.materialEvidence(hut, ResearchGraphTrace.key(site)).forEach(observation -> graph.fact(site, observation));
                }
                return material == null ? Decision.act(new Order(hut.pos(), nextLevel),
                  "queue " + (nextLevel == 1 ? "construction of " : "an upgrade for ") + colony.name(hut.type()) + " to level " + nextLevel)
                  : Decision.waitFor(name + " has a material hold (" + material + ")");
            }, requirements);
        }
        if (crews.isEmpty())
        {
            return new Node<>(Decision.waitFor(name + " needs a staffed builder within range"), requirements);
        }
        final List<Need> upgrades = crews.stream().filter(crew -> crew.maxLevel() >= nextLevel)
          .<Need>map(crew -> new Site(crew.pos(), nextLevel)).toList();
        if (upgrades.isEmpty())
        {
            return new Node<>(Decision.waitFor(name + " needs a builder that can reach level " + nextLevel), requirements);
        }
        requirements.add(upgrades);
        return new Node<>(Decision.waitFor(name + " is waiting for a higher-level builder"), requirements);
    }

    private String label(final Need need)
    {
        return switch (need)
        {
            case BuildingLevel b -> colony.name(b.hut()) + (b.total() ? " total level " : " level ") + b.level();
            case Unlock u -> colony.name(u.hut()) + " level " + u.level() + " unlock";
            case Site s ->
            {
                final var hut = colony.hut(s.pos());
                yield (hut == null ? "Hut" : colony.name(hut.type())) + " level " + s.level() + " at " + s.pos().toShortString();
            }
            case Research r -> r.id().toString();
            case External e -> e.reason();
            case Population p -> "population capacity";
            case Placement p -> colony.name(p.hut()) + " count " + p.count();
            case Observation observation -> observation.title();
        };
    }
}
