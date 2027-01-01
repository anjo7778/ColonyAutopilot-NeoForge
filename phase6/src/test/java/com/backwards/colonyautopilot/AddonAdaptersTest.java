// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class AddonAdaptersTest
{
    private static final ResourceLocation LOG = ResourceLocation.parse("minecraft:oak_log");
    private static final ResourceLocation PLANKS = ResourceLocation.parse("minecraft:oak_planks");

    @Test
    void aReceiptNeedsAnExactCorrelatedWithdrawalAndArrival()
    {
        final BlockPos source = new BlockPos(0, 64, 0);
        final BlockPos destination = source.east();
        final var before = new AddonAdapters.Baseline(source, destination, PLANKS, ResourceLocation.parse("testmod:planks"),
          "00000000-0000-0000-0000-000000000000", 2, 4, Map.of(LOG, new AddonAdapters.Input(7, 1)), 200);
        assertTrue(before.conflicts(destination, source.east(2)));
        assertFalse(before.conflicts(source.east(3), source.east(2)));
        assertFalse(before.fulfilled(Map.of(LOG, 7), 6), "Unmatched output must not be credited");
        assertFalse(before.fulfilled(Map.of(LOG, 6), 5), "Partial output must wait for the same transaction");
        assertFalse(before.fulfilled(Map.of(), 6), "Unread input must not count as an empty slot");
        assertFalse(before.fulfilled(Map.of(LOG, 5), 6), "Unexplained consumption exceeds the approved bill");
        assertTrue(before.overdrawn(Map.of(LOG, 5), 6));
        assertTrue(before.overdrawn(Map.of(LOG, 6), 7));
        assertTrue(before.fulfilled(Map.of(LOG, 6), 6));
    }

    @Test
    void reloadPreservesOriginalPhysicalEvidenceAndRejectsMalformedSibling()
    {
        final var input = new CompoundTag();
        input.putString("item", LOG.toString());
        input.putInt("before", 8);
        input.putInt("required", 2);
        final var job = new CompoundTag();
        job.putInt("colony", 2);
        job.putString("id", "testmod:job");
        job.putLong("source", new BlockPos(14, 64, 10).asLong());
        job.putLong("dest", new BlockPos(22, 64, 10).asLong());
        job.putString("item", PLANKS.toString());
        job.putString("adapter", "testmod:recipes");
        job.putString("contract", "00000000-0000-0000-0000-000000000000");
        job.putInt("before", 4);
        job.putInt("required", 8);
        job.putLong("until", 4_000);
        final var inputs = new ListTag();
        inputs.add(input);
        job.put("inputs", inputs);
        final var invalid = job.copy();
        invalid.putString("id", "othermod:invalid");
        final var jobs = new ListTag();
        jobs.add(job);
        jobs.add(invalid);
        final var root = new CompoundTag();
        root.putInt("format", 1);
        root.put("jobs", jobs);
        final var recovered = AddonAdapters.load(root, null).save(new CompoundTag(), null).getList("jobs", Tag.TAG_COMPOUND);
        assertEquals(1, recovered.size());
        assertEquals(job, recovered.getCompound(0));
    }
}
