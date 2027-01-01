// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** Quantity policy only. Inventory, reservations and production remain owned by the native economy. */
record FiniteStockPolicy(String name, String item, int minimum, int target, int maximum)
{
    static final int LIMIT = 128;
    static final int QUANTITY_LIMIT = 1_000_000;

    FiniteStockPolicy
    {
        if (name == null || !name.matches("[a-z0-9_.-]{1,48}") || item == null
              || !item.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
              || minimum < 0 || target < minimum || maximum < target || maximum > QUANTITY_LIMIT)
        {
            throw new IllegalArgumentException("Use a policy name, registered item and 0 <= minimum <= target <= maximum <= 1000000.");
        }
    }

    record Band(int minimum, int target, int maximum)
    {
        Band withOperatingFloor(final int floor)
        {
            // Survival/active operations cannot be disabled by an optional stock cap.
            return new Band(Math.max(minimum, floor), Math.max(target, floor), Math.max(maximum, floor));
        }
    }

    record Decision(boolean replenishing, int order, boolean capped) {}

    static Map<String, Band> reconcile(final Collection<FiniteStockPolicy> policies)
    {
        final Map<String, Band> merged = new LinkedHashMap<>();
        for (final var policy : policies)
        {
            merged.merge(policy.item(), new Band(policy.minimum(), policy.target(), policy.maximum()), (left, right) -> {
                final int minimum = Math.max(left.minimum(), right.minimum());
                final int maximum = Math.min(left.maximum(), right.maximum());
                if (minimum > maximum)
                {
                    throw new IllegalArgumentException("Overlapping policies for " + policy.item() + " have incompatible minimum/maximum quantities.");
                }
                return new Band(minimum, Math.min(maximum, Math.max(left.target(), right.target())), maximum);
            });
        }
        return Map.copyOf(merged);
    }

    static Decision decide(final Band band, final int available, final int physical, final int alreadyOrdered,
      final boolean replenishing)
    {
        final long ready = Math.max(0, available);
        final long incoming = Math.max(0, alreadyOrdered);
        final boolean active = ready < band.target() && (replenishing || ready < band.minimum());
        final long room = Math.max(0L, (long) band.maximum() - Math.max(0, physical) - incoming);
        final long shortage = Math.max(0L, (long) band.target() - ready - incoming);
        return new Decision(active, active ? (int) Math.min(room, shortage) : 0, active && room == 0 && shortage > 0);
    }
}
