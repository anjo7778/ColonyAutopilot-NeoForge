// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MilitaryAuthorityPersistenceTest
{
    @Test
    void unreadableSavedAuthorityIsDistinctFromAnExplicitNativeChoice()
    {
        final var current = new AddonOrders();
        assertTrue(current.militaryAuthorityReadable());
        assertTrue(current.permission(7, "colonyoverhaul", AddonApi.Capability.MILITARY, true));
        assertTrue(current.selectMilitary(7, "colonyoverhaul"));
        final var saved = current.save(new CompoundTag(), null);
        saved.putInt("format", 999);
        saved.putString("futureAssignmentState", "retained original military records");
        final var unreadable = AddonOrders.read(saved, null);
        assertFalse(unreadable.militaryAuthorityReadable());
        assertFalse(unreadable.selectMilitary(7, null));
        assertFalse(unreadable.claimMilitary(7, "colonyoverhaul"));
        assertEquals(saved, unreadable.save(new CompoundTag(), null));

        final var nativeControl = new AddonOrders();
        assertTrue(nativeControl.selectMilitary(7, null));
        final var restored = AddonOrders.read(nativeControl.save(new CompoundTag(), null), null);
        assertTrue(restored.militaryAuthorityReadable());
        assertNull(restored.militaryOwner(7));
    }

    @Test
    void legacySupportedLedgerRetainsNormalNativeControl()
    {
        final var saved = new AddonOrders().save(new CompoundTag(), null);
        saved.putInt("format", 1);
        saved.remove("militaryGrants");
        final var legacy = AddonOrders.read(saved, null);
        assertTrue(legacy.militaryAuthorityReadable());
        assertNull(legacy.militaryOwner(7));
    }
}
