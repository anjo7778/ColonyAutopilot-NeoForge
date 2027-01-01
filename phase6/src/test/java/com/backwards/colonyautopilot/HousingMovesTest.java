// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HousingMovesTest
{
    private static final long DAY = 24000;

    @Test
    void movesIntoARealVacancy()
    {
        final var origin = new Residence(1, "Alex");
        final var nearer = new Residence(2, "Blair");

        assertEquals(HousingMoves.Result.APPLIED, HousingMoves.apply(List.of(new HousingMoves.Transfer<>("Alex", origin, nearer))));
        assertEquals(Set.of(), origin.residents);
        assertEquals(Set.of("Alex", "Blair"), nearer.residents);
    }

    @Test
    void refusesToOverfillAResidence()
    {
        final var origin = new Residence(1, "Alex");
        final var full = new Residence(1, "Blair");

        assertEquals(HousingMoves.Result.REFUSED, HousingMoves.apply(List.of(new HousingMoves.Transfer<>("Alex", origin, full))));
        assertEquals(Set.of("Alex"), origin.residents);
        assertEquals(Set.of("Blair"), full.residents);
    }

    @Test
    void swapsTwoFullHomesWithoutCrossingCapacity()
    {
        final var west = new Residence(1, "Alex");
        final var east = new Residence(1, "Blair");

        assertEquals(HousingMoves.Result.APPLIED, HousingMoves.apply(List.of(
          new HousingMoves.Transfer<>("Alex", west, east), new HousingMoves.Transfer<>("Blair", east, west))));
        assertEquals(Set.of("Blair"), west.residents);
        assertEquals(Set.of("Alex"), east.residents);
    }

    @Test
    void restoresBothCitizensIfTheSecondAssignmentDeclines()
    {
        final var west = new Residence(1, "Alex");
        final var east = new Residence(1, "Blair");
        west.reject = "Blair";

        assertEquals(HousingMoves.Result.RESTORED, HousingMoves.apply(List.of(
          new HousingMoves.Transfer<>("Alex", west, east), new HousingMoves.Transfer<>("Blair", east, west))));
        assertEquals(Set.of("Alex"), west.residents);
        assertEquals(Set.of("Blair"), east.residents);
    }

    @Test
    void restoresBothCitizensIfNativeNotificationThrowsAfterAssignment()
    {
        final var west = new Residence(1, "Alex");
        final var east = new Residence(1, "Blair");
        east.throwAfterAssigning = "Alex";

        assertEquals(HousingMoves.Result.RESTORED, HousingMoves.apply(List.of(
          new HousingMoves.Transfer<>("Alex", west, east), new HousingMoves.Transfer<>("Blair", east, west))));
        assertEquals(Set.of("Alex"), west.residents);
        assertEquals(Set.of("Blair"), east.residents);
    }

    @Test
    void enforcesPlayerProtectionFamilyProtectionAndCooldown()
    {
        assertFalse(HousingMoves.eligible(true, false, false, 10 * DAY, -1, 2 * DAY));
        assertFalse(HousingMoves.eligible(false, true, false, 10 * DAY, -1, 2 * DAY));
        assertFalse(HousingMoves.eligible(false, false, true, 10 * DAY, -1, 2 * DAY));
        assertFalse(HousingMoves.eligible(false, false, false, 10 * DAY - 1, 8 * DAY, 2 * DAY));
        assertFalse(HousingMoves.eligible(false, false, false, 7 * DAY, 8 * DAY, 2 * DAY));
        assertTrue(HousingMoves.eligible(false, false, false, 10 * DAY, 8 * DAY, 2 * DAY));
        assertTrue(HousingMoves.eligible(false, false, false, 10 * DAY, -1, 2 * DAY));
        assertFalse(HousingMoves.improves(16, 10, 12));
        assertFalse(HousingMoves.improves(100, 81, 12));
        assertTrue(HousingMoves.improves(100, 80, 12));
    }

    @Test
    void protectionAndCooldownSurviveReloadAndCanBeClearedForNewCitizenIds()
    {
        final var saved = new HousingData();
        saved.lock(1, 12, true);
        saved.moved(1, 12, 2 * DAY);
        saved.moved(1, 13, 3 * DAY);
        saved.lock(2, 12, true);

        final var restored = HousingData.load(saved.save(new CompoundTag(), null), null);
        assertEquals(new HousingData.Assignment(true, 2 * DAY), restored.assignment(1, 12));
        assertEquals(new HousingData.Assignment(false, 3 * DAY), restored.assignment(1, 13));
        assertEquals(new HousingData.Assignment(true, -1), restored.assignment(2, 12));
        restored.lock(1, 12, false);
        assertEquals(new HousingData.Assignment(false, 2 * DAY), restored.assignment(1, 12));
        restored.forget(1, 12);
        restored.forget(2);
        assertEquals(new HousingData.Assignment(false, -1), restored.assignment(1, 12));
        assertEquals(new HousingData.Assignment(false, -1), restored.assignment(2, 12));
        assertEquals(new HousingData.Assignment(false, 3 * DAY), restored.assignment(1, 13));
    }

    private static final class Residence implements HousingMoves.Residence<String>
    {
        private final int capacity;
        private final Set<String> residents;
        private String reject;
        private String throwAfterAssigning;

        Residence(final int capacity, final String... residents)
        {
            this.capacity = capacity;
            this.residents = new HashSet<>(List.of(residents));
        }

        @Override
        public int capacity()
        {
            return capacity;
        }

        @Override
        public int occupancy()
        {
            return residents.size();
        }

        @Override
        public boolean contains(final String citizen)
        {
            return residents.contains(citizen);
        }

        @Override
        public boolean assign(final String citizen)
        {
            assertTrue(occupancy() < capacity, "Attempted to fill an occupied native slot");
            if (citizen.equals(reject))
            {
                return false;
            }
            final boolean assigned = residents.add(citizen);
            if (citizen.equals(throwAfterAssigning))
            {
                throw new IllegalStateException("Native assignment notification failed");
            }
            return assigned;
        }

        @Override
        public boolean remove(final String citizen)
        {
            return residents.remove(citizen);
        }
    }
}
