// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class StrategicMemoryTest
{
    private static final HolderLookup.Provider REGISTRIES = HolderLookup.Provider.create(Stream.empty());

    @Test
    void checkpointsRoundTripAndOnlyRetainABoundedSetOfDeferredIds()
    {
        final var memory = new StrategicMemory();
        final var jobs = IntStream.range(0, 20).mapToObj(i -> "focus/" + i).toList();
        final var first = new StrategicMemory.Checkpoint("education", "focus/woodwork", jobs);
        final var second = new StrategicMemory.Checkpoint("defensive", "incident/DEFENSE", List.of("project", "project"));
        memory.record(2, first);
        memory.record(4, second);
        assertTrue(memory.isDirty());

        final var loaded = StrategicMemory.load(memory.save(new CompoundTag(), REGISTRIES), REGISTRIES);
        assertEquals(first, loaded.read(2));
        assertEquals(jobs.subList(0, 12), loaded.read(2).deferred());
        assertEquals(Set.of("project"), Set.copyOf(loaded.read(4).deferred()));
        assertEquals(1, loaded.read(4).deferred().size());
        loaded.setDirty(false);
        loaded.record(2, first);
        assertFalse(loaded.isDirty(), "Repeated identical reviews should not mark saved data for another write");
        loaded.remove(2);
        assertTrue(loaded.isDirty());
        assertNull(loaded.read(2));
        assertEquals(second, loaded.read(4));
        assertNull(StrategicMemory.load(new CompoundTag(), REGISTRIES).read(2));
    }
}
