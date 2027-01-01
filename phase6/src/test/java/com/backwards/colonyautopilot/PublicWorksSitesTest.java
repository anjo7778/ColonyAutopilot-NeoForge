// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublicWorksSitesTest
{
    @Test
    void aRoadMayAdvanceOnlyToTheNextAuthoredTierInItsOwnFamily()
    {
        assertTrue(PublicWorks.nextTier("infrastructure/roads/urban/cross1.blueprint", "infrastructure/roads/urban/cross2.blueprint"));
        assertFalse(PublicWorks.nextTier("infrastructure/roads/urban/cross1.blueprint", "infrastructure/roads/urban/cross3.blueprint"));
        assertFalse(PublicWorks.nextTier("infrastructure/roads/urban/cross1.blueprint", "infrastructure/roads/../cross2.blueprint"));
        assertFalse(PublicWorks.nextTier("infrastructure/roads/urban/cross1.blueprint", "infrastructure/roads/rural/cross2.blueprint"));
        assertFalse(PublicWorks.nextTier("infrastructure/bridges/cross1.blueprint", "infrastructure/bridges/cross2.blueprint"));
    }

    @Test
    void approvalRetainsPreviousAndTargetUntilTheNativeControllerUpdates()
    {
        final var registries = HolderLookup.Provider.create(Stream.empty());
        final var data = new PublicWorksSites();
        final BlockPos anchor = new BlockPos(14, -21, 16);
        final var original = new PublicWorksSites.Design("Test", "infrastructure/roads/cross1.blueprint", "NONE",
          anchor.north(3).below(2), anchor.south(3).above(1));
        final var next = new PublicWorksSites.Design(original.pack(), "infrastructure/roads/cross2.blueprint", original.rotation(),
          original.start(), original.end());
        data.put(5, anchor, new PublicWorksSites.Site(original, next));
        final var loaded = PublicWorksSites.load(data.save(new CompoundTag(), registries), registries);
        final var site = loaded.get(5, anchor);
        assertEquals(original, site.current(original.pack(), original.path(), original.rotation()));
        assertEquals(next, site.current(next.pack(), next.path(), next.rotation()));
        assertNull(site.current("Different", next.path(), next.rotation()));
        assertNull(loaded.get(6, anchor));
        loaded.prune(5, Set.of());
        assertNull(loaded.get(5, anchor));
    }

    @Test
    void recordsAnAutomaticAttemptAcrossReloadAndRotatesTrackedSites()
    {
        final var registries = HolderLookup.Provider.create(Stream.empty());
        final var data = new PublicWorksSites();
        final BlockPos first = new BlockPos(4, 50, 2);
        final BlockPos second = first.east(12);
        final var road = new PublicWorksSites.Design("Test", "infrastructure/roads/cross1.blueprint", "NONE", first, first.east());
        data.put(4, second, new PublicWorksSites.Site(road, null));
        data.put(4, first, new PublicWorksSites.Site(road, null));
        data.automaticAttempted(4, first, true);
        data.purpose(4, first, PublicWorksSites.Purpose.RESIDENTIAL);
        final var connection = PublicWorksSites.Connection.between(second, first);
        data.recordConnection(4, connection);
        final var loaded = PublicWorksSites.load(data.save(new CompoundTag(), registries), registries);
        assertEquals(first, loaded.nextAnchor(4, null));
        assertEquals(second, loaded.nextAnchor(4, first));
        assertEquals(first, loaded.nextAnchor(4, second));
        assertTrue(loaded.get(4, first).automaticAttempted());
        assertFalse(loaded.get(4, second).automaticAttempted());
        assertEquals(PublicWorksSites.Purpose.RESIDENTIAL, loaded.get(4, first).purpose());
        assertEquals(PublicWorksSites.Purpose.UNCLASSIFIED, loaded.get(4, second).purpose());
        assertEquals(Set.of(connection), loaded.attemptedConnections(4));
        loaded.prune(4, Set.of());
        assertEquals(Set.of(connection), loaded.attemptedConnections(4));
        loaded.removeColony(4);
        assertTrue(loaded.attemptedConnections(4).isEmpty());
        data.automaticAttempted(4, first, false);
        assertFalse(data.get(4, first).automaticAttempted());
    }
}
