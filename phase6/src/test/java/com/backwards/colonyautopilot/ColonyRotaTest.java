// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.world.level.Level;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ColonyRotaTest
{
    @ParameterizedTest(name = "{0} simulated colonies")
    @ValueSource(ints = {25, 50, 100, 250, 1000})
    void repeatedWakeRemainsFifoAndRemovedColoniesDoNotRetainQueueSlots(final int colonies)
    {
        final var due = new ColonyRota.DueColonies();
        final Set<ColonyId> live = new LinkedHashSet<>();
        for (int id = 1; id <= colonies; id++)
        {
            live.add(new ColonyId(id, Level.OVERWORLD));
        }
        final ColonyId urgent = new ColonyId(colonies, Level.NETHER);
        due.add(urgent);
        for (int cycle = 0; cycle < 100; cycle++)
        {
            live.forEach(due::add);
            due.add(urgent);
        }
        assertEquals(urgent, due.poll());
        // A stop, a deletion or an unloaded dimension can retire a queued identity.
        live.remove(new ColonyId(1, Level.OVERWORLD));
        due.retainAll(live);
        for (final ColonyId entry : live)
        {
            assertEquals(entry, due.poll());
        }
        assertNull(due.poll());
        due.add(urgent);
        due.clear();
        assertNull(due.poll());
    }
}
