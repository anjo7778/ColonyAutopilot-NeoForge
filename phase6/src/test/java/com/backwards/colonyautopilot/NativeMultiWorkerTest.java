// GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NativeMultiWorkerTest
{
    @Test
    void requiresBothOptInAndExtraNativeCapacity()
    {
        assertEquals(0, NativeMultiWorker.additionalCapacity(1, 4));
        assertEquals(0, NativeMultiWorker.additionalCapacity(0, 4));
        assertEquals(0, NativeMultiWorker.additionalCapacity(3, 0));
        assertEquals(0, NativeMultiWorker.additionalCapacity(3, -1));
    }

    @Test
    void appliesTheLowerLimitAfterReservingThePrimarySlot()
    {
        assertEquals(1, NativeMultiWorker.additionalCapacity(2, 4));
        assertEquals(2, NativeMultiWorker.additionalCapacity(5, 2));
        assertEquals(4, NativeMultiWorker.additionalCapacity(5, Integer.MAX_VALUE));
    }
}
