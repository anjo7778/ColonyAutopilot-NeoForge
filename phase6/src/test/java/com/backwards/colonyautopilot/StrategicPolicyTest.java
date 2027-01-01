// GPL-3.0. The modeled workloads exercise ranking without spawning native entities.
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static com.backwards.colonyautopilot.StrategicPolicy.Category;
import static com.backwards.colonyautopilot.StrategicPolicy.Goal;
import static com.backwards.colonyautopilot.StrategicPolicy.Horizon;
import static com.backwards.colonyautopilot.StrategicPolicy.Policy;
import static com.backwards.colonyautopilot.StrategicPolicy.State;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StrategicPolicyTest
{
    @Test
    void eachPolicyRanksItsOwnDevelopmentPriorities()
    {
        final var housing = development("residence", Category.HOUSING, State.READY, 30);
        final var placement = development("builder", Category.PLACEMENT, State.READY, 30);
        final var research = development("research", Category.RESEARCH, State.READY, 41);
        final var supplies = development("clay", Category.SPENDING, State.READY, 30);
        final var watch = development("guard-tower", Category.DEFENSE, State.READY, 30);
        final var road = development("road", Category.ROADS, State.READY, 30);
        final var candidates = List.of(housing, road, watch, research, placement, supplies);

        assertEquals(research, first(Policy.BALANCED, Map.of(), candidates));
        assertEquals(placement, first(Policy.EXPANSION, Map.of(), candidates));
        assertEquals(supplies, first(Policy.SELF_SUFFICIENCY, Map.of(), candidates));
        assertEquals(watch, first(Policy.DEFENSIVE, Map.of(), candidates));
        assertEquals(research, first(Policy.EDUCATION, Map.of(), candidates));
        assertEquals(road, first(Policy.CUSTOM, Map.of(Category.ROADS, 100), candidates));
        assertEquals(research, first(Policy.BALANCED, Map.of(Category.ROADS, 100), candidates));
        assertEquals(50, StrategicPolicy.weight(Policy.CUSTOM, Map.of(Category.ROADS, 100), Category.EMPLOYMENT));
        assertEquals(0, StrategicPolicy.weight(Policy.CUSTOM, Map.of(Category.ROADS, -5), Category.ROADS));

        for (final Policy policy : Policy.values())
        {
            assertEquals(policy, Policy.parse(policy.key()));
        }
        assertNull(Policy.parse("fastest"));
        assertNull(Policy.parse(null));
        assertEquals("defense", Category.DEFENSE.key());
    }

    @Test
    void emergencyAndMaintenanceComeBeforeDevelopmentWhenFeasible()
    {
        final var housing = development("residence", Category.PLACEMENT, State.READY, 100);
        final var repair = new Goal("repair", Category.UPGRADES, Horizon.MAINTENANCE, State.READY, 0, "Repair the Town Hall", "Existing damage");
        final var food = new Goal("food", Category.SPENDING, Horizon.IMMEDIATE, State.READY, 0, "Feed the colony", "Confirmed food shortage");
        final var blockedResearch = new Goal("research", Category.RESEARCH, Horizon.IMMEDIATE, State.BLOCKED, 100,
          "Start Woodwork", "Needs 64 planks");
        final var ranked = StrategicPolicy.rank(Policy.EXPANSION, Map.of(), List.of(housing, repair, blockedResearch, food));
        assertEquals(List.of(food, repair, housing, blockedResearch), ranked);
        assertEquals(food, StrategicPolicy.next(ranked).orElseThrow());
        assertEquals(repair, first(Policy.EXPANSION, Map.of(), List.of(housing, repair, blockedResearch)));
    }

    @Test
    void waitsForSuppliesWithoutHidingOtherReadyGoalsOrRepeatingActiveWork()
    {
        final var openUpgrade = development("builder", Category.UPGRADES, State.IN_PROGRESS, 100);
        final var blocked = new Goal("research:woodwork", Category.RESEARCH, Horizon.DEVELOPMENT, State.BLOCKED, 100,
          "Woodwork", "Needs three total Forester levels and 64 planks in the University");
        final var ready = development("farm", Category.PLACEMENT, State.READY, 25);
        final var completed = development("townhall", Category.PLACEMENT, State.COMPLETED, 100);
        assertEquals(ready, first(Policy.EDUCATION, Map.of(), List.of(blocked, ready, openUpgrade, completed)));
        assertTrue(StrategicPolicy.next(StrategicPolicy.rank(Policy.EDUCATION, Map.of(), List.of(blocked, openUpgrade, completed))).isEmpty());

        final var supplied = development(blocked.id(), blocked.category(), State.READY, blocked.urgency());
        assertEquals(supplied, first(Policy.EDUCATION, Map.of(), List.of(ready, supplied, openUpgrade)));
    }

    @Test
    void nearTiesKeepAReadyIncumbentUntilItIsOutrankedOrBlocked()
    {
        final var residence = development("residence", Category.PLACEMENT, State.READY, 53);
        final var sawmill = development("sawmill", Category.PLACEMENT, State.READY, 59);
        final var ranked = StrategicPolicy.rank(Policy.BALANCED, Map.of(), List.of(residence, sawmill));
        assertEquals(sawmill, StrategicPolicy.next(ranked).orElseThrow());
        assertEquals(residence, StrategicPolicy.next(ranked, residence.id(), Policy.BALANCED, Map.of()).orElseThrow());

        final var disabled = development(residence.id(), residence.category(), State.BLOCKED, 75);
        final var afterBlock = StrategicPolicy.rank(Policy.BALANCED, Map.of(), List.of(disabled, sawmill));
        assertEquals(sawmill, StrategicPolicy.next(afterBlock, residence.id(), Policy.BALANCED, Map.of()).orElseThrow());

        final var higherScore = development(sawmill.id(), sawmill.category(), State.READY, 73);
        final var reprioritized = StrategicPolicy.rank(Policy.BALANCED, Map.of(), List.of(residence, higherScore));
        assertEquals(higherScore, StrategicPolicy.next(reprioritized, residence.id(), Policy.BALANCED, Map.of()).orElseThrow());

        final var urgent = new Goal(sawmill.id(), sawmill.category(), Horizon.IMMEDIATE, State.READY, 0,
          "Restore a critical Sawmill", "Forester stock is accumulating without a working Sawmill");
        final var afterEmergency = StrategicPolicy.rank(Policy.BALANCED, Map.of(), List.of(residence, urgent));
        assertEquals(urgent, StrategicPolicy.next(afterEmergency, residence.id(), Policy.BALANCED, Map.of()).orElseThrow());
    }

    @ParameterizedTest(name = "{0} modeled citizens")
    @ValueSource(ints = {25, 50, 100, 250})
    void repeatedPlanningIsDeterministicAndBounded(final int population)
    {
        final List<Goal> goals = new ArrayList<>();
        final Category[] categories = Category.values();
        final State[] states = State.values();
        for (int index = 0; index < population; index++)
        {
            goals.add(development("goal-" + index, categories[index % categories.length], states[index % states.length], index % 23));
        }
        final var reference = StrategicPolicy.rank(Policy.EXPANSION, Map.of(), goals);
        final var referenceTop = StrategicPolicy.next(reference).orElseThrow();
        final var shuffled = new ArrayList<>(goals);
        final var sequence = new Random(population);
        final var memory = ManagementFactory.getMemoryMXBean();
        final long initialHeap = memory.getHeapMemoryUsage().getUsed();
        final long start = System.nanoTime();
        for (int cycle = 0; cycle < 80; cycle++)
        {
            Collections.shuffle(shuffled, sequence);
            final var refreshed = StrategicPolicy.rank(Policy.EXPANSION, Map.of(), shuffled);
            assertEquals(reference, refreshed);
            assertEquals(referenceTop, StrategicPolicy.next(refreshed).orElseThrow());
        }
        final long elapsedMillis = (System.nanoTime() - start) / 1_000_000;
        final long heapChange = memory.getHeapMemoryUsage().getUsed() - initialHeap;
        System.out.printf("Governor workload: population=%d candidates=%d cycles=80 millis=%d heapDeltaBytes=%d%n",
          population, goals.size(), elapsedMillis, heapChange);
        assertTrue(elapsedMillis < 5_000, "Repeated planning exceeded the deterministic workload budget");
    }

    private static Goal development(final String id, final Category category, final State state, final int urgency)
    {
        return new Goal(id, category, Horizon.DEVELOPMENT, state, urgency, id, "Fixture requirement");
    }

    private static Goal first(final Policy policy, final Map<Category, Integer> weights, final List<Goal> candidates)
    {
        return StrategicPolicy.next(StrategicPolicy.rank(policy, weights, candidates)).orElseThrow();
    }
}
