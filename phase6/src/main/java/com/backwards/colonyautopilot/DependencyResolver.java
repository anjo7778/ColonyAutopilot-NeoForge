// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

final class DependencyResolver<N, A>
{
    static final int MAX_DEPTH = 48;
    private static final int MAX_VISITS = 512;

    enum State
    {
        DONE, IN_PROGRESS, ACTION, WAIT, BLOCKED
    }

    record Decision<A>(State state, A action, String reason)
    {
        static <A> Decision<A> done()
        {
            return new Decision<>(State.DONE, null, "");
        }

        static <A> Decision<A> act(final A action, final String reason)
        {
            return new Decision<>(State.ACTION, action, reason);
        }

        static <A> Decision<A> inProgress(final String reason)
        {
            return new Decision<>(State.IN_PROGRESS, null, reason);
        }

        static <A> Decision<A> waitFor(final String reason)
        {
            return new Decision<>(State.WAIT, null, reason);
        }

        static <A> Decision<A> waitFor(final A action, final String reason)
        {
            return new Decision<>(State.WAIT, action, reason);
        }

        static <A> Decision<A> blocked(final String reason)
        {
            return new Decision<>(State.BLOCKED, null, reason);
        }
    }

    // Every group must be satisfied. Within a group, any one option is sufficient.
    record Node<N, A>(Supplier<Decision<A>> whenReady, List<List<N>> requirements, String context)
    {
        Node(final Supplier<Decision<A>> whenReady, final List<List<N>> requirements)
        {
            this(whenReady, requirements, "");
        }

        Node(final Decision<A> decision)
        {
            this(() -> decision, List.of());
        }

        Node(final Decision<A> decision, final List<List<N>> requirements)
        {
            this(() -> decision, requirements);
        }

        Decision<A> describe(final Decision<A> decision)
        {
            return context.isEmpty() || decision.state() == State.DONE ? decision
              : new Decision<>(decision.state(), decision.action(), context + " · " + decision.reason());
        }
    }

    private final Function<N, Node<N, A>> inspect;
    private final Function<N, String> label;
    private final BiConsumer<N, Decision<A>> observation;
    private final Set<N> path = new LinkedHashSet<>();
    private int visits;

    DependencyResolver(final Function<N, Node<N, A>> inspect, final Function<N, String> label)
    {
        this(inspect, label, (ignored, decision) -> {});
    }

    DependencyResolver(final Function<N, Node<N, A>> inspect, final Function<N, String> label, final BiConsumer<N, Decision<A>> observation)
    {
        this.inspect = inspect;
        this.label = label;
        this.observation = observation;
    }

    Decision<A> resolve(final N goal)
    {
        final Decision<A> decision = evaluate(goal);
        observation.accept(goal, decision);
        return decision;
    }

    private Decision<A> evaluate(final N goal)
    {
        if (path.contains(goal))
        {
            return Decision.blocked("dependency cycle: " + path.stream().dropWhile(node -> !node.equals(goal))
              .map(label).collect(Collectors.joining(" → ")) + " → " + label.apply(goal));
        }
        if (++visits > MAX_VISITS || path.size() >= MAX_DEPTH)
        {
            return Decision.waitFor("dependency scan limit reached at " + label.apply(goal));
        }
        path.add(goal);
        try
        {
            final Node<N, A> node = inspect.apply(goal);
            Decision<A> pending = null;
            for (final List<N> alternatives : node.requirements())
            {
                final Decision<A> choice = choose(alternatives);
                if (choice.state() == State.BLOCKED)
                {
                    return node.describe(choice);
                }
                if (choice.state() != State.DONE && (pending == null
                      || choice.state() == State.ACTION && pending.state() != State.ACTION))
                {
                    pending = choice;
                }
            }
            return node.describe(pending == null ? node.whenReady().get() : pending);
        }
        finally
        {
            path.remove(goal);
        }
    }

    private Decision<A> choose(final List<N> alternatives)
    {
        Decision<A> best = Decision.blocked("research has no viable prerequisite");
        boolean first = true;
        for (final N alternative : alternatives)
        {
            final Decision<A> decision = resolve(alternative);
            if (decision.state() == State.DONE)
            {
                return decision;
            }
            if (first || decision.state().ordinal() < best.state().ordinal())
            {
                best = decision;
            }
            first = false;
        }
        return best;
    }
}
