// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.ProviderResearch;
import com.minecolonies.api.research.ILocalResearchTree;
import com.minecolonies.api.research.IResearchEffectManager;
import com.minecolonies.core.research.LocalResearch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = LocalResearch.class, remap = false)
abstract class ProviderResearchProgressMixin
{
    @Inject(method = "research", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$preserveOrphanedProgress(final IResearchEffectManager effects, final ILocalResearchTree tree,
      final CallbackInfoReturnable<Boolean> callback)
    {
        if (ProviderResearch.parked(tree, (LocalResearch) (Object) this)) { callback.setReturnValue(false); }
    }
}
