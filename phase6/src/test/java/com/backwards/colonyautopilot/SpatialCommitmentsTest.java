// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

final class SpatialCommitmentsTest
{
    private static final BlockPos SITE = new BlockPos(40, 66, 40);
    private static final ResourceLocation HUT = ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhuthome");
    private static final SiteSelector.Footprint ORIGINAL = new SiteSelector.Footprint(38, 38, 42, 42);
    private static final SiteSelector.Footprint EXPANSION = new SiteSelector.Footprint(38, 38, 44, 42);

    @Test
    void reloadKeepsAnAlternateOnlyForTheExactNativeUpgrade()
    {
        final var original = plan(ORIGINAL, List.of(SITE.east(3), SITE.east(4)), null);
        final var alternative = plan(EXPANSION, List.of(SITE.north(3), SITE.north(4), SITE.north(5)), SITE.north(4));
        final var tag = encode(original);
        final var row = tag.getList("plans", Tag.TAG_COMPOUND).getCompound(0);
        final var staged = encode(alternative).getList("plans", Tag.TAG_COMPOUND).getCompound(0);
        staged.putInt("order", 19);
        staged.putInt("target", 2);
        row.put("alternate", staged);
        final var decoded = SpatialCommitments.load(tag, null);
        assertEquals(original, decoded.getPlan(1, SITE));
        assertEquals(alternative, decoded.getWorkPlan(1, SITE, 19, 2));
        assertEquals(original, decoded.getWorkPlan(1, SITE, 20, 2));
        assertEquals(original, decoded.getWorkPlan(1, SITE, 19, 3));
        assertNull(decoded.getWorkPlan(2, SITE, 19, 2));
        assertEquals(alternative, SpatialCommitments.load(decoded.save(new CompoundTag(), null), null).getWorkPlan(1, SITE, 19, 2));
    }

    @Test
    void corruptOrUnsafeRoutesCannotReserveWorldSpace()
    {
        assertFalse(SpatialCommitments.valid(plan(ORIGINAL, List.of(SITE.east(3), SITE.east(5)), null)));
        assertFalse(SpatialCommitments.valid(plan(ORIGINAL, List.of(SITE.east(3), SITE.east(4).above(2)), null)));
        assertFalse(SpatialCommitments.valid(plan(ORIGINAL, List.of(SITE.east(2), SITE.east(3)), null)));
        assertFalse(SpatialCommitments.valid(plan(ORIGINAL, List.of(SITE.east(3)), SITE.east(161))));
    }

    private static SpatialCommitments.Plan plan(final SiteSelector.Footprint plot, final List<BlockPos> route, final BlockPos bridge)
    {
        return new SpatialCommitments.Plan(SITE, HUT, "Caledonia", plot, EXPANSION, route, true, 2, 3, bridge);
    }

    private static CompoundTag encode(final SpatialCommitments.Plan plan)
    {
        final var data = new SpatialCommitments();
        data.put(1, plan);
        return data.save(new CompoundTag(), null);
    }
}
