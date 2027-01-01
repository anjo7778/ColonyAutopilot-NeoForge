// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.ProviderResearch;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.research.IGlobalResearch;
import com.minecolonies.core.colony.managers.ResearchManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ResearchManager.class, remap = false)
abstract class ProviderResearchAutostartMixin
{
    @Shadow @Final private IColony colony;

    @Inject(method = "startCostlessResearch", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$excludeProviderStudies(final IGlobalResearch research, final CallbackInfo callback)
    {
        if (!ProviderResearch.permitsNativeAutostart(colony, research)) { callback.cancel(); }
    }
}
