// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.minecolonies.core.entity.ai.workers.util.Tree;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.LinkedList;

@Mixin(value = Tree.class, remap = false)
public interface ForestryTreeAccessor
{
    @Accessor("woodBlocks")
    LinkedList<BlockPos> colonyautopilot$logs();

    @Accessor("leaves")
    LinkedList<BlockPos> colonyautopilot$leaves();
}
