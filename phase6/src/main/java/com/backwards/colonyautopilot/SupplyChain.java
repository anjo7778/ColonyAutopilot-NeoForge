// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;

final class SupplyChain<K, T>
{
    enum State
    {
        AVAILABLE, PRODUCIBLE, BLOCKED_BY_PROGRESSION, PLAYER_ACTION_REQUIRED, UNKNOWN
    }

    record Recipe<K, T>(T source, int output, Map<K, Integer> inputs, K fuel, IntUnaryOperator fuelUnits)
    {
        Recipe(final T source, final int output, final Map<K, Integer> inputs)
        {
            this(source, output, inputs, null, null);
        }
    }
    record Sources<K, T>(List<Recipe<K, T>> recipes, State fallback, String why) {}
    record Decision<T>(State state, List<T> recipes, String why)
    {
        boolean feasible()
        {
            return state == State.AVAILABLE || state == State.PRODUCIBLE;
        }

        boolean deterministic()
        {
            return state == State.AVAILABLE || state == State.PRODUCIBLE && why.isEmpty();
        }
    }

    private static final int MAX_DEPTH = 12;
    private static final int MAX_VISITS = 128;
    private final Function<K, Sources<K, T>> lookup;
    private final Function<K, String> label;
    private final Map<K, Sources<K, T>> cached = new HashMap<>();
    private int visits;

    SupplyChain(final Function<K, Sources<K, T>> lookup, final Function<K, String> label)
    {
        this.lookup = lookup;
        this.label = label;
    }

    Decision<T> plan(final K item, final int count, final Map<K, Integer> stock)
    {
        visits = 0;
        return resolve(item, count, new Stock<>(stock), new LinkedHashSet<>());
    }

    List<Decision<T>> planProjects(final List<Map<K, Integer>> projects, final Map<K, Integer> stock)
    {
        return planProjects(projects, stock, ignored -> false);
    }

    List<Decision<T>> planProjects(final List<Map<K, Integer>> projects, final Map<K, Integer> stock,
      final java.util.function.IntPredicate additionalOutputs)
    {
        visits = 0;
        final var remaining = new Stock<>(stock);
        final Set<K> path = new LinkedHashSet<>();
        final List<Decision<T>> answers = new ArrayList<>();
        int index = 0;
        for (final Map<K, Integer> project : projects)
        {
            final boolean additional = additionalOutputs.test(index++);
            final Set<T> route = new LinkedHashSet<>();
            Decision<T> verdict = new Decision<>(State.AVAILABLE, List.of(), "");
            for (final var item : project.entrySet())
            {
                // A stock refill is an additional quantity. Its existing buffer
                // cannot satisfy its own deficit a second time. Keep these units
                // in this transaction so failure still rolls the reservation back.
                if (additional) { remaining.take(item.getKey(), Integer.MAX_VALUE); }
                final Decision<T> result = resolve(item.getKey(), item.getValue(), remaining, path);
                if (!result.deterministic())
                {
                    verdict = result;
                    break;
                }
                route.addAll(result.recipes());
            }
            if (verdict.deterministic())
            {
                verdict = route.isEmpty() ? verdict : new Decision<>(State.PRODUCIBLE, List.copyOf(route), "");
            }
            else
            {
                remaining.rollback(0);
            }
            remaining.commit();
            answers.add(verdict);
        }
        return List.copyOf(answers);
    }

    private Decision<T> resolve(final K item, final int count, final Stock<K> stock, final Set<K> path)
    {
        final int held = stock.take(item, count);
        if (held >= count)
        {
            return new Decision<>(State.AVAILABLE, List.of(), "");
        }
        if (path.contains(item))
        {
            return new Decision<>(State.UNKNOWN, List.of(), "production dependency cycle at " + label.apply(item));
        }
        if (++visits > MAX_VISITS || path.size() >= MAX_DEPTH)
        {
            return new Decision<>(State.UNKNOWN, List.of(), "production search limit reached at " + label.apply(item));
        }
        path.add(item);
        try
        {
            final Sources<K, T> sources = cached.computeIfAbsent(item, lookup);
            Decision<T> failed = new Decision<>(sources.fallback(), List.of(), sources.why());
            for (final Recipe<K, T> recipe : sources.recipes())
            {
                if (recipe.output() <= 0 || recipe.inputs().isEmpty())
                {
                    continue;
                }
                final int batches = 1 + (count - held - 1) / recipe.output();
                final int checkpoint = stock.checkpoint();
                final List<T> route = new ArrayList<>();
                Decision<T> blocked = null;
                final Map<K, Integer> batch = new java.util.LinkedHashMap<>();
                for (final var input : recipe.inputs().entrySet())
                {
                    batch.put(input.getKey(), saturated((long) input.getValue() * batches));
                }
                if (recipe.fuel() != null)
                {
                    batch.merge(recipe.fuel(), recipe.fuelUnits().applyAsInt(batches),
                      (first, second) -> saturated((long) first + second));
                }
                for (final var required : batch.entrySet())
                {
                    final Decision<T> dependency = resolve(required.getKey(), required.getValue(), stock, path);
                    if (!dependency.deterministic())
                    {
                        blocked = dependency.feasible()
                          ? new Decision<>(State.UNKNOWN, List.of(), dependency.why()) : dependency;
                        break;
                    }
                    route.addAll(dependency.recipes());
                }
                if (blocked == null)
                {
                    final int extra = saturated((long) batches * recipe.output() - (count - held));
                    stock.credit(item, extra);
                    route.add(recipe.source());
                    return new Decision<>(State.PRODUCIBLE, List.copyOf(new LinkedHashSet<>(route)), "");
                }
                stock.rollback(checkpoint);
                if (failed.why().equals(sources.why()) || blocked.state().ordinal() < failed.state().ordinal())
                {
                    failed = new Decision<>(blocked.state(), List.of(), label.apply(item) + " needs " + blocked.why());
                }
                if (visits >= MAX_VISITS)
                {
                    break;
                }
            }
            return failed;
        }
        finally
        {
            path.remove(item);
        }
    }

    /** Transaction-local stock overlay. A failed recipe rolls back only the entries it touched. */
    private static final class Stock<K>
    {
        private record Change<K>(K item, Integer previous) {}

        private final Map<K, Integer> initial;
        private final Map<K, Integer> changed = new HashMap<>();
        private final List<Change<K>> history = new ArrayList<>();

        Stock(final Map<K, Integer> initial)
        {
            this.initial = initial;
        }

        int take(final K item, final int count)
        {
            final int available = amount(item);
            final int taken = Math.max(0, Math.min(count, available));
            if (taken > 0)
            {
                set(item, available - taken);
            }
            return taken;
        }

        void credit(final K item, final int count)
        {
            if (count > 0)
            {
                set(item, saturated((long) amount(item) + count));
            }
        }

        private int amount(final K item)
        {
            final Integer value = changed.get(item);
            return value == null ? Math.max(0, initial.getOrDefault(item, 0)) : value;
        }

        private void set(final K item, final int amount)
        {
            history.add(new Change<>(item, changed.put(item, amount)));
        }

        int checkpoint()
        {
            return history.size();
        }

        void rollback(final int checkpoint)
        {
            while (history.size() > checkpoint)
            {
                final Change<K> change = history.removeLast();
                if (change.previous() == null)
                {
                    changed.remove(change.item());
                }
                else
                {
                    changed.put(change.item(), change.previous());
                }
            }
        }

        void commit()
        {
            history.clear();
        }
    }

    private static int saturated(final long amount)
    {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, amount));
    }
}
