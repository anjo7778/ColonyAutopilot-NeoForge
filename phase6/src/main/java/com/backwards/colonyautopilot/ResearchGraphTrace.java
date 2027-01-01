// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.backwards.colonyautopilot.ResearchPlanning.*;

/** Captures checked results and declared topology without evaluating unchosen readiness suppliers. */
final class ResearchGraphTrace
{
    private record Root(PlanningGraph.Goal goal, DependencyResolver.Decision<Action> decision, List<Need> alternatives) {}
    private record Named(Need need, int depth) {}

    private final Map<String, Root> roots = new LinkedHashMap<>();
    private final Map<Need, DependencyResolver.Node<Need, Action>> declarations = new HashMap<>();
    private final Map<Need, DependencyResolver.Decision<Action>> decisions = new HashMap<>();
    private final Map<Need, Map<String, Observation>> facts = new HashMap<>();
    private boolean limited;

    void declared(final Need need, final DependencyResolver.Node<Need, Action> node)
    {
        if (declarations.size() < PlanningGraph.MAX_NODES || declarations.containsKey(need)) { declarations.put(need, node); }
        else { limited = true; }
    }

    void decided(final Need need, final DependencyResolver.Decision<Action> decision)
    {
        if (decisions.size() < PlanningGraph.MAX_NODES || decisions.containsKey(need)) { decisions.put(need, decision); }
        else { limited = true; }
    }

    void fact(final Need need, final Observation observation)
    {
        if (facts.size() < PlanningGraph.MAX_NODES || facts.containsKey(need))
        {
            facts.computeIfAbsent(need, ignored -> new LinkedHashMap<>()).put(observation.id(), observation);
        }
        else { limited = true; }
    }

    void root(final String id, final String title, final int priority, final String authority,
      final DependencyResolver.Decision<Action> decision, final List<Need> alternatives)
    {
        if (roots.size() >= PlanningGraph.MAX_GOALS) { limited = true; return; }
        final String key = PlanningGraph.boundedId(id);
        roots.putIfAbsent(key, new Root(new PlanningGraph.Goal(key, PlanningGraph.text(title), priority, authority), decision, List.copyOf(alternatives)));
    }

    PlanningGraph.Snapshot finish(final long now, final Function<Need, DependencyResolver.Node<Need, Action>> inspect,
      final Function<Need, String> label, final Function<Need, List<List<Need>>> observedRequirements)
    {
        final Map<String, PlanningGraph.Node> nodes = new LinkedHashMap<>();
        final var pending = new ArrayDeque<Named>();
        final var admitted = new LinkedHashSet<>(roots.keySet());
        final var budget = new int[] { PlanningGraph.MAX_EDGES };
        roots.forEach((key, root) -> nodes.put(key, node(key, root.goal().title(), root.decision(),
          groups(List.of(root.alternatives()), admitted, pending, 0, budget))));
        while (!pending.isEmpty())
        {
            final var next = pending.removeFirst();
            final String id = key(next.need());
            final String title = label.apply(next.need());
            if (next.need() instanceof Observation evidence)
            {
                nodes.put(id, new PlanningGraph.Node(id, PlanningGraph.text(title), evidence.state() == null ? "UNREVIEWED" : evidence.state().name(),
                  PlanningGraph.text(evidence.evidence()), "", List.of()));
                continue;
            }
            final var decision = decisions.get(next.need());
            var declaration = declarations.get(next.need());
            try
            {
                if (declaration == null && next.depth() < DependencyResolver.MAX_DEPTH && TickBudget.has())
                {
                    TickBudget.spend(1);
                    declaration = inspect.apply(next.need());
                }
                if (declaration != null && next.depth() < DependencyResolver.MAX_DEPTH)
                {
                    final var requirements = new LinkedHashSet<>(declaration.requirements());
                    requirements.addAll(observedRequirements.apply(next.need()));
                    for (final var fact : facts.getOrDefault(next.need(), Map.of()).values()) { requirements.add(List.of(fact)); }
                    nodes.put(id, node(id, title, decision, groups(List.copyOf(requirements), admitted, pending, next.depth(), budget)));
                    continue;
                }
            }
            catch (final RuntimeException failure)
            {
                // A diagnostic branch can be unavailable even when the selected live decision is valid.
            }
            limited = true;
            nodes.put(id, node(id, title, decision, List.of()));
        }
        return new PlanningGraph.Snapshot(now, limited, roots.values().stream().map(Root::goal).toList(), nodes);
    }

    private List<List<String>> groups(final List<List<Need>> required, final LinkedHashSet<String> admitted,
      final ArrayDeque<Named> pending, final int depth, final int[] budget)
    {
        final List<List<String>> result = new ArrayList<>();
        for (final var options : required)
        {
            if (budget[0] <= 0) { limited = true; break; }
            final List<String> alternatives = new ArrayList<>();
            final var seen = new java.util.HashSet<String>();
            for (final Need need : options)
            {
                if (budget[0] <= 0) { limited = true; break; }
                final String child = key(need);
                if (!seen.add(child)) { continue; }
                if (!admitted.contains(child))
                {
                    if (admitted.size() == PlanningGraph.MAX_NODES) { limited = true; continue; }
                    admitted.add(child);
                    pending.addLast(new Named(need, depth + 1));
                }
                alternatives.add(child);
                budget[0]--;
            }
            if (!alternatives.isEmpty()) { result.add(alternatives); }
        }
        return result;
    }

    static String key(final Need need)
    {
        return PlanningGraph.boundedId(switch (need)
        {
            case Research r -> "research/" + r.branch() + "/" + r.id();
            case BuildingLevel b -> "building/" + b.hut() + "/" + b.level() + "/" + (b.total() ? "total" : "single");
            case Unlock u -> "unlock/" + u.hut() + "/" + u.level();
            case Site s -> "site/" + s.pos().getX() + "/" + s.pos().getY() + "/" + s.pos().getZ() + "/" + s.level();
            case External e -> "external/" + e.reason();
            case Population ignored -> "population";
            case Placement p -> "placement/" + p.hut() + "/" + p.count();
            case Observation o -> "observation/" + o.id();
        });
    }

    private static PlanningGraph.Node node(final String id, final String label, final DependencyResolver.Decision<Action> decision,
      final List<List<String>> groups)
    {
        return new PlanningGraph.Node(id, PlanningGraph.text(label), decision == null ? "UNREVIEWED" : decision.state().name(),
          decision == null ? "" : PlanningGraph.text(decision.reason()), decision == null ? "" : action(decision.action()), groups);
    }

    private static String action(final Action action)
    {
        return action == null ? "" : PlanningGraph.text(switch (action)
        {
            case Study study -> "study/" + key(study.research());
            case Place place -> "place/" + place.hut();
            case Order order -> "order/" + key(new Site(order.site(), order.level()));
        });
    }
}
