// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Purpose-backed continuation of the colony's existing endless-expansion intent. */
final class DevelopmentAgenda
{
    private static final int MAX_OBSERVED_STUDIES = 24;
    private static final int MAX_GOALS = 3;
    private final Map<ColonyId, Cursor> cursors = new HashMap<>();

    private record Cursor(int next, List<ResourceLocation> selected) {}
    record Window(int next, List<Goal> goals) {}

    record Goal(ResourceLocation id, String result, String observation, ResearchPlanning.Need need,
                ResearchPolicy.Priority priority)
    {
        int urgency() { return priority == ResearchPolicy.Priority.IMPROVEMENT ? 40 : 25; }
    }

    List<ResearchPlanning.Focus> observe(final IColony colony, final ResearchDirector research,
      final ResearchPlanning planner, final ColonyEconomy economy, final List<ResearchPlanning.Focus> immediate)
    {
        if (research == null) { return List.of(); }
        final ColonyId key = ColonyAutopilot.colonyKey(colony);
        final var cursor = cursors.getOrDefault(key, new Cursor(0, List.of()));
        final var running = colony.getResearchManager().getResearchTree().getResearchInProgress().stream().limit(16)
          .map(study -> new ResearchPlanning.Research(study.getBranch(), study.getId())).toList();
        final var window = window(research.developmentStudies(colony), cursor.next(), cursor.selected(), running);
        final String hold = !GovernorSettings.permits(colony, StrategicPolicy.Category.RESEARCH)
          || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
            ? "continued development awaits delegated research and spending authority"
            : downtimeHold(colony, economy, immediate);
        final var observed = new ArrayList<ResearchPlanning.Focus>();
        for (final var goal : window.goals())
        {
            final var focus = planner.observedIntent(goal, hold);
            if (focus != null) { observed.add(focus); }
        }
        if (observed.isEmpty())
        {
            final String boundary = "no additional useful permitted research is available under current settings and native limits";
            observed.add(planner.observedIntent(new Goal(
              ResourceLocation.fromNamespaceAndPath("colonyautopilot", "development/available_research"),
              "Continue useful development", boundary, new ResearchPlanning.External(boundary), ResearchPolicy.Priority.BACKGROUND), hold));
        }
        final var selected = select(observed);
        cursors.put(key, new Cursor(window.next(), selected.stream().map(ResearchPlanning.Focus::objectiveId).toList()));
        return selected;
    }

    /** Fair bounded observation, retaining dispatched candidates for revalidation and native running ownership. */
    static Window window(final List<Goal> choices, final int offset, final List<ResourceLocation> selected,
      final List<ResearchPlanning.Research> running)
    {
        if (choices.isEmpty()) { return new Window(0, List.of()); }
        final var observed = new LinkedHashMap<ResourceLocation, Goal>();
        choices.stream().filter(goal -> selected.contains(goal.id()) || running.contains(goal.need()))
          .limit(MAX_GOALS + 16).forEach(goal -> observed.put(goal.id(), goal));
        final int start = Math.floorMod(offset, choices.size());
        final int count = Math.min(MAX_OBSERVED_STUDIES, choices.size());
        for (int index = 0; index < count; index++)
        {
            final var goal = choices.get((start + index) % choices.size());
            observed.putIfAbsent(goal.id(), goal);
        }
        return new Window((start + count) % choices.size(), List.copyOf(observed.values()));
    }

    static List<ResearchPlanning.Focus> select(final List<ResearchPlanning.Focus> observed)
    {
        final var actions = new java.util.HashSet<ResearchPlanning.Action>();
        // Several goals can wait on the same paid prerequisite. They must not occupy every
        // focus slot while independent optional work can already proceed.
        return observed.stream().sorted(Comparator.comparingInt((ResearchPlanning.Focus focus) -> switch (focus.decision().state())
          {
              case ACTION -> 0;
              case IN_PROGRESS -> 1;
              case WAIT -> 2;
              case BLOCKED -> 3;
              case DONE -> 4;
          }).thenComparing(Comparator.comparingInt(ResearchPlanning.Focus::priority).reversed()))
          .filter(focus -> focus.decision().action() == null || actions.add(focus.decision().action())).limit(MAX_GOALS).toList();
    }

    void forget(final ColonyId colony) { cursors.remove(colony); }
    void clear() { cursors.clear(); }

    /** Cached observations only: never call planning.current() from inside an agenda review. */
    static String downtimeHold(final IColony colony, final ColonyEconomy economy, final List<ResearchPlanning.Focus> immediate)
    {
        final var forecast = economy == null ? null : economy.strategyForecast(colony);
        final boolean hungry = colony.getCitizenManager().getCitizens().stream().limit(512)
          .anyMatch(citizen -> citizen.getSaturation() < 6 && citizen.getEntity().filter(entity -> entity.isAlive()).isPresent());
        final boolean urgent = immediate.stream().anyMatch(focus -> focus.priority() >= ResearchPolicy.ESSENTIAL_URGENCY
          && focus.decision().state() == DependencyResolver.State.ACTION
          && !(focus.decision().action() instanceof ResearchPlanning.Study));
        return ResearchPolicy.downtimeHold(EmergencyDirector.deferOptional(colony), hungry,
          forecast == null ? 0 : forecast.reserveGaps(), forecast == null ? 0 : forecast.workerSupplyGaps(), urgent,
          AutopilotConfig.productionPlanning(colony) && forecast == null);
    }

    DevelopmentAgenda() {}
}
