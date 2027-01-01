// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class CooperativeTaskExchangeTest
{
    private static final UUID BUILDER = new UUID(0, 1);
    private static final UUID HOME_FOREMAN = new UUID(0, 2);
    private static final UUID URGENT_FOREMAN = new UUID(0, 3);
    private static final UUID OTHER_WORKER = new UUID(0, 4);
    private static final Set<String> HOME_SUPPLIES = Set.of("home-supplies");

    @Test
    void loanAndReturnRetainSourceSuppliesWhileBothForemenStayOnTheirOrders()
    {
        final var ledger = new CooperativeTasks().ledger(1);
        assertTrue(ledger.offer("home-foreman", "home", 20, Set.of("home-worksite"), Set.of()));
        assertTrue(ledger.offer("urgent-foreman", "urgent", 70, Set.of("urgent-worksite"), Set.of()));
        assertTrue(ledger.offer("home-helper", "home", 20, Set.of("home-cell", "home-supplies"), Set.of()));
        assertTrue(ledger.offer("urgent-helper", "urgent", 70, Set.of("urgent-cell", "home-supplies"), Set.of()));
        assertTrue(ledger.offer("competing-supplies", "home", 22, HOME_SUPPLIES, Set.of()));
        assertTrue(ledger.offer("unperformed-cell", "home", 20, Set.of("home-cell"), Set.of()));
        final var homeForeman = ledger.acquire("home-foreman", HOME_FOREMAN, 10, 100, 2, 3);
        final var urgentForeman = ledger.acquire("urgent-foreman", URGENT_FOREMAN, 10, 100, 2, 3);
        final var original = ledger.acquire("home-helper", BUILDER, 10, 100, 2, 3);
        assertNotNull(original);

        final var loan = ledger.exchange(original, "urgent-helper", HOME_SUPPLIES, 11, 100, 2, 3);
        assertNotNull(loan);
        assertTrue(ledger.owns(homeForeman));
        assertTrue(ledger.owns(urgentForeman));
        assertEquals(BUILDER, loan.worker());
        assertEquals(3, ledger.active().size());
        assertEquals(CooperativeTasks.State.QUEUED, ledger.task("home-helper").state());
        assertFalse(ledger.release(original));
        assertFalse(ledger.claim("competing-supplies", OTHER_WORKER, 11, 100, 2, 3));
        final var replacement = ledger.acquire("unperformed-cell", OTHER_WORKER, 11, 100, 2, 3);
        assertNotNull(replacement);
        assertTrue(ledger.release(replacement));

        final var returned = ledger.exchange(loan, "home-helper", HOME_SUPPLIES, 12, 100, 2, 3);
        assertNotNull(returned);
        assertTrue(ledger.owns(homeForeman));
        assertTrue(ledger.owns(urgentForeman));
        assertTrue(ledger.owns(returned));
        assertEquals(3, ledger.active().size());
        assertFalse(ledger.complete(loan, 12, true));
        assertFalse(ledger.complete(original, 12, true));
        assertTrue(ledger.complete(returned, 12, true));
    }

    @Test
    void exchangeRejectsConflictingOrUnretainedClaimsAndKeepsTheSourceLease()
    {
        final var ledger = new CooperativeTasks().ledger(1);
        assertTrue(ledger.offer("source", "home", 10, Set.of("home-cell", "home-supplies"), Set.of()));
        assertTrue(ledger.offer("shared-cell", "urgent", 70, Set.of("home-cell", "home-supplies"), Set.of()));
        assertTrue(ledger.offer("never-retained", "urgent", 70, Set.of("somewhere-else"), Set.of()));
        assertTrue(ledger.offer("occupied", "urgent", 70, Set.of("urgent-cell"), Set.of()));
        assertTrue(ledger.offer("destination", "urgent", 70, Set.of("urgent-cell", "home-supplies"), Set.of()));
        assertTrue(ledger.offer("dependent", "urgent", 70, HOME_SUPPLIES, Set.of("source")));
        final var original = ledger.acquire("source", BUILDER, 10, 100, 2, 2);
        final var occupied = ledger.acquire("occupied", URGENT_FOREMAN, 10, 100, 2, 2);
        assertNotNull(original);
        assertNotNull(occupied);

        assertNull(ledger.exchange(original, "shared-cell", HOME_SUPPLIES, 11, 100, 2, 2));
        assertNull(ledger.exchange(original, "never-retained", HOME_SUPPLIES, 11, 100, 2, 2));
        assertNull(ledger.exchange(original, "destination", HOME_SUPPLIES, 11, 100, 2, 2));
        assertNull(ledger.exchange(original, "dependent", HOME_SUPPLIES, 11, 100, 2, 2));
        assertTrue(ledger.owns(original));
        assertTrue(ledger.owns(occupied));
        assertEquals(CooperativeTasks.State.QUEUED, ledger.task("destination").state());

        assertTrue(ledger.release(occupied));
        assertNotNull(ledger.exchange(original, "destination", HOME_SUPPLIES, 12, 100, 2, 2));
    }

    @Test
    void exchangeAppliesProjectCapacityAfterReleaseAndPreservesWorkerCapacity()
    {
        final var ledger = new CooperativeTasks().ledger(1);
        assertTrue(ledger.offer("source", "home", 10, HOME_SUPPLIES, Set.of()));
        assertTrue(ledger.offer("destination", "urgent", 70, HOME_SUPPLIES, Set.of()));
        assertTrue(ledger.offer("home-foreman", "home", 10, Set.of("home-worksite"), Set.of()));
        assertTrue(ledger.offer("urgent-foreman", "urgent", 70, Set.of("urgent-worksite"), Set.of()));
        final var original = ledger.acquire("source", BUILDER, 10, 100, 2, 2);
        final var home = ledger.acquire("home-foreman", HOME_FOREMAN, 10, 100, 2, 2);
        assertNotNull(original);
        assertNotNull(home);

        assertNull(ledger.exchange(original, "destination", HOME_SUPPLIES, 11, 100, 1, 2));
        assertTrue(ledger.owns(original));
        assertTrue(ledger.release(home));
        final var urgent = ledger.acquire("urgent-foreman", URGENT_FOREMAN, 12, 100, 2, 2);
        assertNotNull(urgent);
        assertNull(ledger.exchange(original, "destination", HOME_SUPPLIES, 12, 100, 2, 1));
        assertTrue(ledger.owns(original));
        assertTrue(ledger.owns(urgent));

        assertTrue(ledger.release(urgent));
        assertNotNull(ledger.exchange(original, "destination", HOME_SUPPLIES, 13, 100, 1, 1));
        assertEquals(1, ledger.active().size());
    }

    @Test
    void expiredGenerationCannotExchangeTheReplacementWorkersClaim()
    {
        final var ledger = new CooperativeTasks().ledger(1);
        assertTrue(ledger.offer("source", "home", 10, HOME_SUPPLIES, Set.of()));
        assertTrue(ledger.offer("destination", "urgent", 70, HOME_SUPPLIES, Set.of()));
        final var expired = ledger.acquire("source", BUILDER, 10, 1, 1, 1);
        final var current = ledger.acquire("source", BUILDER, 11, 100, 1, 1);
        assertNotNull(expired);
        assertNotNull(current);
        assertNotEquals(expired.generation(), current.generation());

        assertNull(ledger.exchange(expired, "destination", HOME_SUPPLIES, 12, 100, 1, 1));
        assertTrue(ledger.owns(current));
        assertEquals(CooperativeTasks.State.QUEUED, ledger.task("destination").state());
        assertNotNull(ledger.exchange(current, "destination", HOME_SUPPLIES, 12, 100, 1, 1));
    }
}
