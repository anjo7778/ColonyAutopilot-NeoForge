// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class WorkforcePlanningTest
{
    @Test
    void managedCivilianJobsExcludeAddonAndMilitaryRolesEvenInNativeNamespace()
    {
        for (final String name : List.of("minecolonies:builder", "minecolonies:researcher", "minecolonies:farmer", "minecolonies:quarrier"))
        {
            assertTrue(WorkforceDirector.managesCivilianJob(ResourceLocation.parse(name)), name);
        }
        for (final String name : List.of("minecolonies:mage", "minecolonies:knight", "minecolonies:student", "addon:farmer"))
        {
            assertFalse(WorkforceDirector.managesCivilianJob(ResourceLocation.parse(name)), name);
        }
    }

    @Test
    void jobFitUsesNativeSkillsExperienceAndCommute()
    {
        assertTrue(WorkforceDirector.score(15, 5, 0, 32) > WorkforceDirector.score(8, 6, 0, 4));
        assertTrue(WorkforceDirector.score(8, 6, 18, 24) > WorkforceDirector.score(8, 6, 0, 4));
        assertTrue(WorkforceDirector.score(8, 6, 0, 8) > WorkforceDirector.score(8, 6, 0, 40));
        assertTrue(WorkforceDirector.rolePriority("builder") > WorkforceDirector.rolePriority("researcher"));
        assertTrue(WorkforceDirector.rolePriority("researcher") > WorkforceDirector.rolePriority("sawmill"));
    }

    @Test
    void protectionAssignmentAndCooldownRoundTripAndClearOnReuse()
    {
        final var saved = new WorkforceAssignments();
        final var id = new UUID(7, 3);
        final var another = new UUID(7, 4);
        final BlockPos university = new BlockPos(12, 64, -8);
        final HolderLookup.Provider registries = HolderLookup.Provider.create(Stream.empty());
        saved.assigned(2, id, university, "minecolonies:researcher", 87654L);
        saved.protect(2, id, true);
        saved.protect(2, another, true);
        saved.protect(3, id, true);
        final var loaded = WorkforceAssignments.load(saved.save(new CompoundTag(), registries), registries);
        assertEquals(new WorkforceAssignments.Assignment(true, university, "minecolonies:researcher", 87654L), loaded.assignment(2, id));
        assertTrue(loaded.assignment(2, another).protectedJob());
        loaded.protect(2, id, false);
        assertEquals(university, loaded.assignment(2, id).workplace());
        loaded.forget(2, id);
        assertEquals(WorkforceAssignments.Assignment.EMPTY, loaded.assignment(2, id));
        assertTrue(loaded.assignment(3, id).protectedJob());
    }

    @ParameterizedTest(name = "{0} synthetic workforce candidates")
    @ValueSource(ints = {25, 50, 100, 250})
    void candidateRankingRemainsStableAcrossRepeatedOffers(final int count)
    {
        final long began = System.nanoTime();
        final var candidates = IntStream.range(0, count).mapToObj(id -> new Candidate(id,
          id == 5 || id == 7 ? 60 : WorkforceDirector.score(id % 9, id % 7, id % 9, 36 + id % 46))).toList();
        final var order = Comparator.comparingInt(Candidate::fit).reversed().thenComparingInt(Candidate::id);
        for (int review = 0; review < 200; review++)
        {
            final var selected = candidates.stream().filter(candidate -> candidate.id() != 1).min(order).orElseThrow();
            assertEquals(5, selected.id());
        }
        assertTrue(System.nanoTime() - began < 3_000_000_000L, "candidate scoring exceeded the workload budget");
    }

    private record Candidate(int id, int fit) {}
}
