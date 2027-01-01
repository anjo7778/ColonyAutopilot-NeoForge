// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.client;

import com.backwards.colonyautopilot.ColonyDashboard.Section;
import com.backwards.colonyautopilot.ColonyDashboard.Snapshot;
import com.backwards.colonyautopilot.net.DashboardPayloads.DashboardSnapshot;
import com.backwards.colonyautopilot.net.LiveDashboardPayloads.Revision;
import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DashboardLiveObservationTest
{
    @Test
    void rejectsAnOlderBlockerEvenIfItBelongsToTheCurrentWatch()
    {
        final var colony = new ColonyId(31, Level.OVERWORLD);
        final var waiting = snapshot(colony, "Worker #1 · missing usable axe");
        final var recovered = snapshot(colony, "Worker #1 · equipment recovered");
        final int nonce = 7;
        final Revision fresh = new Revision(nonce, 12, 0, recovered);
        assertTrue(DashboardScreen.acceptsRevision(colony, nonce, -1, false, fresh));
        assertFalse(DashboardScreen.acceptsRevision(colony, nonce, 12, false, new Revision(nonce, 11, 0, waiting)));
        assertFalse(DashboardScreen.acceptsRevision(colony, nonce, 12, false, new Revision(nonce, 12, 0, waiting)));
        assertFalse(DashboardScreen.acceptsRevision(colony, nonce, 12, false, new Revision(nonce - 1, 14, 0, waiting)));
        assertFalse(DashboardScreen.acceptsRevision(colony, nonce, 12, false,
          new Revision(nonce, 14, 0, snapshot(new ColonyId(32, Level.OVERWORLD), "Worker #1 · missing usable axe"))));
    }

    @Test
    void lateUnversionedSnapshotCannotReplaceRecoveryInTheObservationCache()
    {
        final var colony = new ColonyId(31, Level.OVERWORLD);
        final var waiting = snapshot(colony, "Worker #1 · missing usable axe");
        final var recovered = snapshot(colony, "Worker #1 · equipment recovered");
        try
        {
            ClientSettingsCache.onDashboardSnapshot(waiting);
            assertSame(waiting, ClientSettingsCache.latestDashboard(colony));
            ClientSettingsCache.rememberDashboardRevision(recovered);
            ClientSettingsCache.onDashboardSnapshot(waiting);
            assertSame(recovered, ClientSettingsCache.latestDashboard(colony));
            ClientSettingsCache.clear();
            assertNull(ClientSettingsCache.latestDashboard(colony));
            ClientSettingsCache.onDashboardSnapshot(waiting);
            assertSame(waiting, ClientSettingsCache.latestDashboard(colony));
        }
        finally
        {
            ClientSettingsCache.clear();
        }
    }

    private static DashboardSnapshot snapshot(final ColonyId colony, final String state)
    {
        return new DashboardSnapshot(colony, true, true, new Snapshot(BlockPos.ZERO,
          List.of(new Section("Construction", List.of(state))), List.of()), List.of(), List.of(), "");
    }
}
