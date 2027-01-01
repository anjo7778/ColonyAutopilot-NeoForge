// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import net.minecraft.server.level.ServerLevel;

import java.util.EnumMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Ages belong to the evidence used by a captured view, not to the time a packet arrives. */
public record LedgerFreshness(State state, Map<Source, Integer> ages)
{
    public enum State { LIVE, PAUSED, UNLOADED, UNAVAILABLE }

    public enum Source { NATIVE, SUPPLIES, FORECAST, DEPENDENCIES, DEFENSE, SITES }

    private static final Map<IColony, Samples> observations = new WeakHashMap<>();

    private record Samples(Map<Source, Long> ticks)
    {
        LedgerFreshness at(final State state, final long now)
        {
            final Map<Source, Integer> ages = new EnumMap<>(Source.class);
            ticks.forEach((source, sample) -> {
                if (sample >= 0 && sample <= now) { ages.put(source, (int) Math.min(Integer.MAX_VALUE, now - sample)); }
            });
            return new LedgerFreshness(state, ages);
        }
    }

    public LedgerFreshness
    {
        ages = Map.copyOf(ages);
    }

    /** Returns game ticks when the server knows the observation time, otherwise -1. */
    public int age(final Source source) { return ages.getOrDefault(source, -1); }

    public LedgerFreshness unloaded(final long elapsed)
    {
        final Map<Source, Integer> older = new EnumMap<>(Source.class);
        ages.forEach((source, age) -> {
            if (age >= 0) { older.put(source, age + (int) Math.clamp(elapsed, 0, Integer.MAX_VALUE - age)); }
        });
        return new LedgerFreshness(State.UNLOADED, older);
    }

    static void record(final IColony colony, final long now, final ColonyEconomy economy, final ColonyLogistics.Snapshot logistics,
      final StrategicForecast.Economy forecast, final SettlementDevelopment.DashboardView sites,
      final EmergencyDefense.Assessment defense)
    {
        final Map<Source, Long> times = new EnumMap<>(Source.class);
        times.put(Source.NATIVE, now);
        if (economy != null && logistics != null) { times.put(Source.SUPPLIES, economy.dashboardLogisticsTick(colony, logistics, now)); }
        if (forecast != null) { times.put(Source.FORECAST, forecast.sampledAt()); }
        final var graph = PlanningGraph.lastSaved(colony);
        if (graph != null && !graph.goals().isEmpty()) { times.put(Source.DEPENDENCIES, graph.observedAt()); }
        if (defense != null && defense.surveyed()) { times.put(Source.DEFENSE, EmergencyDefense.dashboardSurveyTick(colony, defense)); }
        if (sites != null) { times.put(Source.SITES, sites.sampledAt()); }
        observations.put(colony, new Samples(Map.copyOf(times)));
    }

    public static LedgerFreshness current(final IColony colony, final boolean loaded)
    {
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level))
        {
            return new LedgerFreshness(State.UNAVAILABLE, Map.of());
        }
        final State state = state(colony, loaded);
        final var sample = observations.get(colony);
        return sample != null && loaded ? sample.at(state, level.getGameTime()) : new LedgerFreshness(state, Map.of());
    }

    private static State state(final IColony colony, final boolean loaded)
    {
        if (!loaded) { return State.UNLOADED; }
        return !AutopilotConfig.masterOn() || GovernorSettings.enabled(colony) && GovernorSettings.mode(colony) == GovernorSettings.Mode.PAUSED
          ? State.PAUSED : State.LIVE;
    }

    public static void clear() { observations.clear(); }
}
