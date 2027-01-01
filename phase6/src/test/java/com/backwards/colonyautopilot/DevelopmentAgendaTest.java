// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.backwards.colonyautopilot.DependencyResolver.Decision;
import static org.junit.jupiter.api.Assertions.*;

class DevelopmentAgendaTest
{
    @Test
    void boundedObservationReachesBeyondAStableBlockedPrefixAndRetainsTheSelectedGoal()
    {
        final var choices = new ArrayList<DevelopmentAgenda.Goal>();
        for (int index = 0; index < 60; index++)
        {
            final var id = ResourceLocation.parse("test:future_" + index);
            choices.add(new DevelopmentAgenda.Goal(id, "Study " + index, "native useful study",
              new ResearchPlanning.Research(ResourceLocation.parse("test:branch"), id), ResearchPolicy.Priority.BACKGROUND));
        }
        final var first = DevelopmentAgenda.window(choices, 0, List.of(), List.of());
        assertEquals(24, first.goals().size());
        assertFalse(first.goals().contains(choices.get(24)));
        final var second = DevelopmentAgenda.window(choices, first.next(), List.of(choices.getFirst().id()), List.of());
        assertTrue(second.goals().contains(choices.get(24)), "A blocked first page must not conceal the next executable study forever");
        assertTrue(second.goals().contains(choices.getFirst()), "A fresh dispatch recheck must still inspect the previously selected goal");
        final var running = (ResearchPlanning.Research) choices.get(59).need();
        final var withRunning = DevelopmentAgenda.window(choices, 0, List.of(), List.of(running));
        assertTrue(withRunning.goals().contains(choices.get(59)), "Native paid work remains observed outside the current fresh page");
        assertEquals(25, withRunning.goals().size());
        final var third = DevelopmentAgenda.window(choices, second.next(), List.of(), List.of());
        final var seen = new java.util.HashSet<>(first.goals());
        seen.addAll(second.goals()); seen.addAll(third.goals());
        assertEquals(60, seen.size(), "Every unchanged permitted opportunity must eventually be inspected");
    }

    @Test
    void repeatedRunningPrerequisitesCannotHideIndependentExecutableWork()
    {
        final var observed = new ArrayList<ResearchPlanning.Focus>();
        for (int index = 0; index < 4; index++)
        {
            observed.add(new ResearchPlanning.Focus("Later goal " + index, Decision.inProgress("the same native University upgrade"),
              ResourceLocation.parse("test:waiting_" + index), 40, ResearchPolicy.Priority.IMPROVEMENT));
        }
        final var action = new ResearchPlanning.Place(ResourceLocation.parse("minecolonies:blockhutminer"));
        final var ready = new ResearchPlanning.Focus("Independent useful prerequisite", Decision.act(action, "native checks passed"),
          ResourceLocation.parse("test:ready"), 25, ResearchPolicy.Priority.BACKGROUND);
        observed.add(ready);
        observed.add(new ResearchPlanning.Focus("Another goal sharing that prerequisite", ready.decision(),
          ResourceLocation.parse("test:duplicate"), 25, ResearchPolicy.Priority.BACKGROUND));
        final var selected = DevelopmentAgenda.select(observed);
        assertEquals(ready, selected.getFirst());
        assertEquals(1, selected.stream().filter(focus -> action.equals(focus.decision().action())).count());
        assertTrue(selected.stream().anyMatch(focus -> focus.decision().state() == DependencyResolver.State.IN_PROGRESS));
        assertEquals(3, selected.size());
    }
}
