// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** The approval applies to an owner action and its exact milestone, not a translated goal label. */
record StrategicAction(StrategicPolicy.Category category, String key)
{
    static StrategicAction study(final ResourceLocation branch, final ResourceLocation study)
    {
        return new StrategicAction(StrategicPolicy.Category.RESEARCH, branch + "|" + study);
    }

    static StrategicAction upgrade(final BlockPos position, final ResourceLocation hut, final int level)
    {
        return new StrategicAction(StrategicPolicy.Category.UPGRADES, position.asLong() + "|" + hut + "|" + level);
    }

    static StrategicAction placement(final ResourceLocation hut, final int milestone)
    {
        return new StrategicAction(StrategicPolicy.Category.PLACEMENT, hut + "|" + milestone);
    }

    String id()
    {
        return category.key() + "-" + UUID.nameUUIDFromBytes((category.key() + "|" + key).getBytes(StandardCharsets.UTF_8));
    }
}
