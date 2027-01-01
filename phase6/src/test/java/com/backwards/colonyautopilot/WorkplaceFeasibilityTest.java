// GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class WorkplaceFeasibilityTest
{
    @Test
    void workplaceWaitsForHousingAndAnAdultAndResumesWithAvailableStaff()
    {
        assertEquals("housing room and an available adult worker", WorkplaceFeasibility.staffingHold(0, 0, 8, 8));
        assertEquals("an available adult worker", WorkplaceFeasibility.staffingHold(0, 0, 8, 10));
        assertEquals("an available adult after staffing the existing workplace", WorkplaceFeasibility.staffingHold(1, 1, 8, 10));
        assertNull(WorkplaceFeasibility.staffingHold(2, 1, 8, 10));
    }
}
