// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.management.ManagementFactory;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

final class CooperativeTasksTest
{
    private static final UUID ADA = new UUID(0, 1);
    private static final UUID BEN = new UUID(0, 2);
    private static final UUID CARA = new UUID(0, 3);

    @Test
    void reservesWorkerWorkAreaAndMaterialCommitmentUntilVerifiedCompletion()
    {
        final var ledger = new CooperativeTasks().ledger(5);
        assertTrue(ledger.offer("first", "construction", 9, Set.of("block:1", "delivery:2"), Set.of()));
        assertTrue(ledger.offer("same-block", "construction", 5, Set.of("block:1"), Set.of()));
        assertTrue(ledger.offer("same-delivery", "workshop", 7, Set.of("delivery:2"), Set.of()));
        assertTrue(ledger.offer("independent", "construction", 3, Set.of("block:2"), Set.of()));
        assertTrue(ledger.claim("first", ADA, 10, 20, 3, 3));
        assertFalse(ledger.claim("first", BEN, 10, 20, 3, 3));
        assertFalse(ledger.claim("same-block", BEN, 10, 20, 3, 3));
        assertFalse(ledger.claim("same-delivery", BEN, 10, 20, 3, 3));
        assertFalse(ledger.claim("independent", ADA, 10, 20, 3, 3));
        assertTrue(ledger.claim("independent", BEN, 10, 20, 3, 3));
        assertFalse(ledger.complete("first", ADA, false));
        assertFalse(ledger.complete("first", BEN, true));
        assertTrue(ledger.complete("first", ADA, true));
        assertFalse(ledger.claim("first", CARA, 11, 20, 3, 3));
        assertTrue(ledger.claim("same-delivery", CARA, 11, 20, 3, 3));
    }

    @Test
    void ranksReadyTasksUnderBudgetsAndWaitsForDependencies()
    {
        final var ledger = new CooperativeTasks().ledger(5);
        assertFalse(ledger.offer("invalid", "c", 1, Set.of(), Set.of("invalid")));
        assertTrue(ledger.offer("foundation", "c", 2, Set.of(), Set.of()));
        assertTrue(ledger.offer("roof", "c", 50, Set.of(), Set.of("foundation")));
        assertTrue(ledger.offer("field", "f", 10, Set.of(), Set.of()));
        assertFalse(ledger.offer("foundation", "c", 2, Set.of(), Set.of("roof")));
        assertFalse(ledger.forget("foundation"));
        assertNull(ledger.claimNext(ADA, 1, 10, 2, 2, 1, task -> task.project().equals("c")));
        assertEquals("foundation", ledger.claimNext(ADA, 1, 10, 2, 2, 2, task -> task.project().equals("c")).id());
        assertFalse(ledger.claim("roof", BEN, 1, 10, 2, 2));
        assertTrue(ledger.complete("foundation", ADA, true));
        assertEquals("roof", ledger.claimNext(BEN, 2, 10, 1, 1, 2, task -> true).id());
        assertFalse(ledger.claim("field", CARA, 2, 10, 1, 1));
    }

    @Test
    void releasableClaimsRecoverFromWorkerLossExpiryAndCancellation()
    {
        final var ledger = new CooperativeTasks().ledger(5);
        assertTrue(ledger.offer("tree", "wood", 1, Set.of("oak"), Set.of()));
        assertTrue(ledger.offer("stump", "wood", 2, Set.of("oak"), Set.of()));
        assertTrue(ledger.claim("tree", ADA, 0, 3, 1, 1));
        assertTrue(ledger.releaseWorker(ADA));
        assertTrue(ledger.claim("tree", BEN, 1, 3, 1, 1));
        assertTrue(ledger.claim("tree", BEN, 2, 10, 1, 1));
        ledger.expire(8);
        assertFalse(ledger.claim("stump", ADA, 8, 3, 1, 1));
        ledger.expire(12);
        assertTrue(ledger.claim("tree", CARA, 12, 10, 1, 1));
        assertTrue(ledger.cancel("tree"));
        assertFalse(ledger.complete("tree", CARA, true));
        assertTrue(ledger.claim("stump", ADA, 13, 10, 1, 1));
        assertTrue(ledger.forget("tree"));
    }

    @Test
    void savesVerifiedProgressAndRevalidatesActiveClaimsOnReload()
    {
        final var saved = new CooperativeTasks();
        final var ledger = saved.ledger(5);
        ledger.offer("done", "site", 20, Set.of("square"), Set.of());
        ledger.offer("active", "site", 10, Set.of("square"), Set.of("done"));
        ledger.offer("cancelled", "site", 5, Set.of(), Set.of());
        ledger.offer("dependent-cancelled", "site", 3, Set.of(), Set.of("cancelled"));
        assertTrue(ledger.claim("done", ADA, 2, 40, 2, 2));
        assertTrue(ledger.complete("done", ADA, true));
        assertTrue(ledger.claim("active", BEN, 3, 40, 2, 2));
        assertTrue(ledger.cancel("cancelled"));
        final var registries = HolderLookup.Provider.create(Stream.empty());
        final var loaded = CooperativeTasks.load(saved.save(new CompoundTag(), registries), registries);
        assertEquals(CooperativeTasks.State.COMPLETED, loaded.ledger(5).task("done").state());
        assertEquals(CooperativeTasks.State.CANCELLED, loaded.ledger(5).task("cancelled").state());
        assertEquals(CooperativeTasks.State.CANCELLED, loaded.ledger(5).task("dependent-cancelled").state());
        assertEquals(CooperativeTasks.State.QUEUED, loaded.ledger(5).task("active").state());
        assertTrue(loaded.ledger(5).claim("active", CARA, 4, 20, 2, 2));
        assertNull(loaded.ledger(9).task("done"));
        assertFalse(loaded.ledger(5).complete("active", BEN, true));
    }

    @Test
    void expiredReservationIsAvailableAtClaimAndAnOldCallbackCannotCloseTheSameWorkersNewLease()
    {
        final var ledger = new CooperativeTasks().ledger(5);
        assertTrue(ledger.offer("old", "construction", 4, Set.of("reserved-site"), Set.of()));
        assertTrue(ledger.offer("next", "construction", 3, Set.of("reserved-site"), Set.of()));
        final var previous = ledger.acquire("old", ADA, 0, 5, 1, 1);
        assertNotNull(previous);
        assertSame(previous, ledger.acquire("old", ADA, 1, 2, 1, 1));
        final var replacement = ledger.acquire("next", BEN, 5, 5, 1, 1);
        assertNotNull(replacement);
        assertFalse(ledger.complete(previous, 5, true));
        assertTrue(ledger.complete(replacement, 5, true));
        final var current = ledger.acquire("old", ADA, 6, 5, 1, 1);
        assertNotNull(current);
        assertNotEquals(previous.generation(), current.generation());
        assertFalse(ledger.release(previous));
        assertFalse(ledger.complete(previous, 6, true));
        assertTrue(ledger.complete(current, 6, true));
    }

    @Test
    void loadDoesNotAcceptAnAuthorityIssuedByAnotherLedger()
    {
        final var first = new CooperativeTasks().ledger(5);
        final var second = new CooperativeTasks().ledger(6);
        assertTrue(first.offer("site", "project", 1, Set.of(), Set.of()));
        assertTrue(second.offer("site", "project", 1, Set.of(), Set.of()));
        final var previous = first.acquire("site", ADA, 20, 5, 1, 1);
        final var current = second.acquire("site", ADA, 20, 5, 1, 1);
        assertNotNull(previous);
        assertNotNull(current);
        assertFalse(second.complete(previous, 20, true));
        assertFalse(second.complete(current, 25, true));
        assertEquals(CooperativeTasks.State.QUEUED, second.task("site").state());
    }

    @ParameterizedTest(name = "{0} synthetic citizens")
    @ValueSource(ints = {25, 50, 100, 250})
    void boundsRepeatedSchedulingUnderLoad(final int population)
    {
        final var ledger = new CooperativeTasks().ledger(1);
        final long heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        final long start = System.nanoTime();
        int completions = 0;
        final var workers = java.util.stream.IntStream.range(0, population).mapToObj(index -> new UUID(5, index)).toList();
        for (int pass = 0; pass < 80; pass++)
        {
            for (int index = 0; index < population; index++)
            {
                assertTrue(ledger.offer("task:" + index, "project:" + index / 8, index % 12, Set.of("area:" + index / 2), Set.of()));
                ledger.claim("task:" + index, workers.get(index), pass, 10, 4, 4);
            }
            assertTrue(ledger.active().size() <= 16);
            final var active = ledger.active();
            assertEquals(active.size(), active.stream().flatMap(task -> task.claims().stream()).distinct().count());
            for (final var task : active)
            {
                assertTrue(ledger.complete(task.id(), task.worker(), true));
                assertTrue(ledger.forget(task.id()));
                completions++;
            }
        }
        final long millis = (System.nanoTime() - start) / 1_000_000;
        final long heapDelta = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() - heap;
        System.out.printf("Cooperative simulation citizens=%d passes=80 completions=%d elapsedMs=%d heapDeltaBytes=%d%n",
          population, completions, millis, heapDelta);
        assertTrue(completions >= 800);
        assertTrue(millis < 5_000, "scheduling exceeded the workload budget");
    }
}
