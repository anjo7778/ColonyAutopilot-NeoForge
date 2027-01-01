// GPL-3.0. Deterministic planning workload, separate from the native citizen fixture.
package com.backwards.colonyautopilot;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColonyPopulationStressTest
{
    private record Citizen(int id, int home, int workplace, boolean employed) {}
    private record Workplace(int id, int workers, Map<String, Integer> materials) {}

    @ParameterizedTest(name = "{0} simulated citizens")
    @ValueSource(ints = {25, 50, 100, 250})
    void repeatedPlanningKeepsAllocationsAndRecoveryBounded(final int population)
    {
        final var citizens = new ArrayList<Citizen>();
        final var roster = new HashMap<Integer, Integer>();
        final var occupied = new HashMap<Integer, Integer>();
        final var initialRequests = new HashMap<String, Long>();
        for (int index = 0; index < population; index++)
        {
            citizens.add(new Citizen(index, index / 4, index / 5, index % 5 != 4));
            initialRequests.put("delivery-" + index, (long) index);
        }
        for (final Citizen citizen : citizens)
        {
            occupied.merge(citizen.home(), 1, Integer::sum);
            if (citizen.employed())
            {
                roster.merge(citizen.workplace(), 1, Integer::sum);
            }
        }
        final List<Workplace> workplaces = roster.entrySet().stream()
          .map(entry -> new Workplace(entry.getKey(), entry.getValue(), Map.of("planks", 4, "tools", 2))).toList();
        assertTrue(occupied.values().stream().allMatch(size -> size <= 4));
        assertEquals(population, occupied.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(0, population % 5);
        assertEquals(population * 4 / 5, roster.values().stream().mapToInt(Integer::intValue).sum());
        final List<Map<String, Integer>> projects = workplaces.stream().map(Workplace::materials).toList();
        final List<Map<String, Integer>> research = List.of(Map.of("planks", 64), Map.of("books", 3), Map.of("iron", 1));
        final long memoryBefore = usedHeap();
        final long began = System.nanoTime();
        for (int cycle = 0; cycle < 80; cycle++)
        {
            final Map<String, Integer> stock = new LinkedHashMap<>(Map.of("planks", workplaces.size() * 2, "tools", workplaces.size() * 2,
              "logs", 18, "iron", 1));
            final var forecast = ConstructionStock.forecast(projects, stock);
            assertEquals(Map.of("planks", workplaces.size() * 2), forecast);
            final var chain = new SupplyChain<String, String>(material -> new SupplyChain.Sources<>(material.equals("planks")
              ? List.of(new SupplyChain.Recipe<>("Sawmill", 4, Map.of("logs", 1))) : List.of(), SupplyChain.State.UNKNOWN,
              "no native supplier in this scenario"), material -> material);
            final var outcomes = chain.planProjects(research, stock);
            assertEquals(List.of(SupplyChain.State.PRODUCIBLE, SupplyChain.State.UNKNOWN, SupplyChain.State.AVAILABLE),
              outcomes.stream().map(SupplyChain.Decision::state).toList());
            final Set<String> stillOpen = new java.util.HashSet<>(initialRequests.keySet());
            stillOpen.remove("delivery-0");
            assertEquals(population - 1, ColonyLogistics.firstSeen(initialRequests, stillOpen, population + cycle, false).size());
        }
        final long elapsedMillis = (System.nanoTime() - began) / 1_000_000;
        final long heapChange = usedHeap() - memoryBefore;
        System.out.printf("Simulated citizens=%d homes=%d workplaces=%d requests=%d research=%d cycles=80 ms=%d heapDeltaBytes=%d%n",
          population, occupied.size(), workplaces.size(), initialRequests.size(), research.size(), elapsedMillis, heapChange);
        assertTrue(elapsedMillis < 5_000, "Planning loop exceeded a generous regression bound");
    }

    private static long usedHeap()
    {
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }
}
