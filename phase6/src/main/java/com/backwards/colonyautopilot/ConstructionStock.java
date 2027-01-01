// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

final class ConstructionStock
{
    private ConstructionStock() {}

    /** A replenishment floor is not a limit on a separately verified bill. */
    static int extraBatch(int stacks, int stackSize, int currentFloor, int stored, int forecast, int outstanding) {
        if (stacks <= 0 || stackSize <= 0 || (long)stacks * stackSize != currentFloor
              || stored < currentFloor || forecast <= 0 || outstanding <= 0) { return 0; }
        return Math.min(stackSize, Math.min(forecast, outstanding));
    }

    // Only standard same-species recipes imply a specific log. Ignore
    // interchangeable ingredients and addon wood with unknown conversions.
    static int charcoalLoad(int usableLogs, boolean burningOneLog, int burnTicks, int cookTicks) {
        if (usableLogs <= 0 || burnTicks <= 0 || cookTicks <= 0) { return 0; }
        return Math.min(8, Math.min(usableLogs - (burningOneLog ? 1 : 0), burnTicks / cookTicks));
    }

    static int plankCost(String item, int count)
    {
        if (count <= 0 || logFor(item) == null) { return 0; }
        long planks = item.endsWith("_log") ? count * 4L
          : item.endsWith("_stairs") ? Math.ceilDiv((long) count, 4L) * 6L
          : item.endsWith("_slab") ? Math.ceilDiv((long) count, 6L) * 3L
          : item.endsWith("_fence") ? Math.ceilDiv((long) count, 3L) * 4L
          : count;
        return (int) Math.min(planks, Integer.MAX_VALUE);
    }

    /** A fixed-species sawmill recipe cannot use another tree, even when the generic recipe can. */
    static String preferredTimber(Map<String, Integer> construction, Map<String, Integer> toolBoards, Map<String, Integer> logOrders)
    {
        final var low = toolBoards.entrySet().stream().filter(e -> e.getValue() < 24)
          .min(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()));
        if (low.isPresent()) { return low.get().getKey(); }
        for (var costs : java.util.List.of(logOrders, construction)) {
            var needed = costs.entrySet().stream().filter(e -> e.getValue() > 0)
              .max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()));
            if (needed.isPresent()) { return needed.get().getKey(); }
        }
        return null;
    }

    static String logFor(String item)
    {
        for (String suffix : java.util.List.of("_log", "_planks", "_stairs", "_fence", "_slab"))
        {
            if (!item.endsWith(suffix)) { continue; }
            String species = item.substring(0, item.length() - suffix.length());
            if (java.util.Set.of("oak", "birch", "spruce", "jungle", "acacia", "dark_oak", "cherry", "mangrove").contains(species))
            {
                return species + "_log";
            }
        }
        return null;
    }

    // Ranking only. A full grid of coarse dirt consumes two of each.
    // Keep direct placements separate, and never count another crew's rack.
    static int coarseDirtInputGap(int units, int placedDirt, int placedGravel,
                                  long availableDirt, long availableGravel) {
        if (units <= 0) { return 0; }
        long perMaterial = 2 * Math.ceilDiv((long)units, 4L);
        long dirt = Math.max(0L, availableDirt - placedDirt);
        long gravel = Math.max(0L, availableGravel - placedGravel);
        return (int)Math.min(Integer.MAX_VALUE, Math.max(0L, perMaterial - dirt)
              + Math.max(0L, perMaterial - gravel));
    }

    static int projectLimit(int horizon, int studies, boolean essentialWorkplace)
    {
        int available = Math.max(0, horizon - studies);
        return essentialWorkplace ? Math.min(1, available) : available;
    }

    /** A courier can cover several identical table recipes with one trip.
     * Count only unpaid batches. Never promise more than one free stack. */
    static int ingredientLoad(int need, int yield, int input, int local, int free, int stack)
    {
        if (need <= 0 || yield <= 0 || input <= 0 || local < 0 || free <= 0 || stack <= 0) { return 0; }
        long batches = Math.ceilDiv((long) need, yield);
        long outstanding = Math.max(0L, batches * input - local);
        return (int) Math.min(outstanding, Math.min(free, stack));
    }

    static boolean hutAnchor(final boolean anchor, final boolean blueprintHut, final boolean existingHut, final boolean prePlacement)
    {
        return anchor && blueprintHut && (existingHut || prePlacement);
    }

    static <T> Map<T, Integer> missing(final Map<T, Integer> needed, final Map<T, Integer> warehouse,
      final Map<T, Integer> builder)
    {
        final Map<T, Integer> shortages = new HashMap<>();
        needed.forEach((item, amount) -> {
            final int shortfall = amount - warehouse.getOrDefault(item, 0) - builder.getOrDefault(item, 0);
            if (shortfall > 0)
            {
                shortages.put(item, shortfall);
            }
        });
        return shortages;
    }

    static <T> void reserve(final Map<T, Integer> warehouse, final Map<T, Integer> promised)
    {
        promised.forEach((item, amount) -> warehouse.computeIfPresent(item, (key, stocked) -> Math.max(0, stocked - amount)));
    }

    static <T> Map<T, Integer> bestShortage(final Map<T, Integer> needed, final Map<T, Integer> warehouse,
      final Collection<Map<T, Integer>> eligibleBuilders)
    {
        Map<T, Integer> best = missing(needed, warehouse, Map.of());
        for (final Map<T, Integer> builder : eligibleBuilders)
        {
            final Map<T, Integer> shortage = missing(needed, warehouse, builder);
            if (shortage.isEmpty())
            {
                return shortage;
            }
            if (total(shortage) < total(best))
            {
                best = shortage;
            }
        }
        return best;
    }

    static <T> Map<T, Integer> forecast(final Collection<Map<T, Integer>> warehouseBills, final Map<T, Integer> available)
    {
        final Map<T, Integer> deficits = new HashMap<>();
        for (final var bill : warehouseBills)
        {
            missing(bill, available, Map.of()).forEach((item, shortage) -> deficits.merge(item, shortage, Integer::sum));
            reserve(available, bill);
        }
        return deficits;
    }

    static int total(final Map<?, Integer> amounts)
    {
        return amounts.values().stream().mapToInt(Integer::intValue).sum();
    }
}
