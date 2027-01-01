// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import java.util.List;

final class WarehouseReserves
{
    record Draw(int leaveBehind, int availableFromOneWarehouse) {}

    private WarehouseReserves() {}

    /**
     * MineColonies applies one leftover value separately to each Warehouse. Find the smallest
     * shared value that preserves the colony-wide commitment regardless of which resolver wins.
     */
    static Draw draw(final List<Integer> warehouseCounts, final int committed)
    {
        final int largest = warehouseCounts.stream().mapToInt(Integer::intValue).max().orElse(0);
        int low = 0;
        int high = largest;
        while (low < high)
        {
            final int middle = low + (high - low) / 2;
            final long retained = warehouseCounts.stream().mapToLong(count -> Math.min(count, middle)).sum();
            if (retained >= committed)
            {
                high = middle;
            }
            else
            {
                low = middle + 1;
            }
        }
        return new Draw(low, largest - low);
    }
}
