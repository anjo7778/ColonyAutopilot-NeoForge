// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Ranks proposals after their owners report feasibility. No policy can make a blocked goal eligible. */
final class StrategicPolicy
{
    private static final int DEFAULT_WEIGHT = 50;
    private static final int RETAIN_MARGIN = 8;

    enum Category
    {
        PLACEMENT, UPGRADES, RESEARCH, SPENDING, HOUSING, EMPLOYMENT, ROADS, DEMOLITION, DEFENSE;

        String key()
        {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    enum Policy
    {
        BALANCED("Balanced Development", Map.of()),
        EXPANSION("Rapid Expansion", Map.of(Category.PLACEMENT, 90, Category.HOUSING, 80, Category.UPGRADES, 70,
          Category.EMPLOYMENT, 65)),
        SELF_SUFFICIENCY("Maximum Self-Sufficiency", Map.of(Category.SPENDING, 90, Category.UPGRADES, 70,
          Category.EMPLOYMENT, 65, Category.PLACEMENT, 35)),
        DEFENSIVE("Defensive Development", Map.of(Category.DEFENSE, 90, Category.ROADS, 76, Category.UPGRADES, 66,
          Category.PLACEMENT, 40)),
        EDUCATION("Research & Education", Map.of(Category.RESEARCH, 90, Category.EMPLOYMENT, 74, Category.UPGRADES, 63,
          Category.PLACEMENT, 45)),
        CUSTOM("Custom Strategy", Map.of());

        private final String label;
        private final Map<Category, Integer> weights;

        Policy(final String label, final Map<Category, Integer> weights)
        {
            this.label = label;
            this.weights = weights;
        }

        String key()
        {
            return name().toLowerCase(Locale.ROOT).replace('_', '-');
        }

        String label()
        {
            return label;
        }

        static Policy parse(final String value)
        {
            if (value != null)
            {
                final String key = value.strip().toLowerCase(Locale.ROOT);
                for (final Policy policy : values())
                {
                    if (policy.key().equals(key))
                    {
                        return policy;
                    }
                }
            }
            return null;
        }
    }

    enum Horizon
    {
        IMMEDIATE, MAINTENANCE, DEVELOPMENT, LONG_TERM
    }

    enum State
    {
        READY, IN_PROGRESS, BLOCKED, COMPLETED
    }

    record Goal(String id, Category category, Horizon horizon, State state, int urgency, String title, String reason)
    {
        Goal
        {
            Objects.requireNonNull(id);
            Objects.requireNonNull(category);
            Objects.requireNonNull(horizon);
            Objects.requireNonNull(state);
            Objects.requireNonNull(title);
            Objects.requireNonNull(reason);
            urgency = Math.clamp(urgency, 0, 100);
        }
    }

    private StrategicPolicy()
    {
    }

    static int weight(final Policy policy, final Map<Category, Integer> customWeights, final Category category)
    {
        final int value = policy == Policy.CUSTOM ? customWeights.getOrDefault(category, DEFAULT_WEIGHT)
          : policy.weights.getOrDefault(category, DEFAULT_WEIGHT);
        return Math.clamp(value, 0, 100);
    }

    private static int score(final Goal goal, final Policy policy, final Map<Category, Integer> customWeights)
    {
        return goal.urgency() + weight(policy, customWeights, goal.category());
    }

    static List<Goal> rank(final Policy policy, final Map<Category, Integer> customWeights, final List<Goal> goals)
    {
        return goals.stream()
          .sorted(Comparator.comparing(Goal::state).thenComparing(Goal::horizon)
            .thenComparing(Comparator.comparingInt((Goal goal) -> score(goal, policy, customWeights)).reversed())
            .thenComparing(Goal::id).thenComparing(Goal::category).thenComparing(Goal::title).thenComparing(Goal::reason))
          .toList();
    }

    static Optional<Goal> next(final List<Goal> ranked)
    {
        return ranked.stream().filter(goal -> goal.state() == State.READY).findFirst();
    }

    /** Keep an eligible prior goal through small score changes. Higher horizons and new blockers still take effect immediately. */
    static Optional<Goal> next(final List<Goal> ranked, final String incumbentId, final Policy policy,
      final Map<Category, Integer> customWeights)
    {
        final var best = next(ranked);
        if (best.isEmpty() || incumbentId == null)
        {
            return best;
        }
        final Goal challenger = best.get();
        return ranked.stream().filter(goal -> goal.state() == State.READY && goal.id().equals(incumbentId)
          && goal.horizon() == challenger.horizon() && score(challenger, policy, customWeights) - score(goal, policy, customWeights) <= RETAIN_MARGIN)
          .findFirst().or(() -> best);
    }
}
