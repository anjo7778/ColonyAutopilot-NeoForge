// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.TemporaryScaffolding;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
abstract class ScaffoldProvenanceMixin
{
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void colonyautopilot$relinquishChangedScaffold(final BlockPos pos, final BlockState state, final boolean moving,
      final CallbackInfoReturnable<BlockState> callback)
    {
        final BlockState old = callback.getReturnValue();
        if (old != null && old != state && old.is(Blocks.SCAFFOLDING) && ((LevelChunk) (Object) this).getLevel() instanceof ServerLevel level)
        {
            TemporaryScaffolding.blockChanged(level, pos, old, state);
        }
    }
}
