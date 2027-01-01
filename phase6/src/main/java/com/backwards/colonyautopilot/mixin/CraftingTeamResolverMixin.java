// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeProfessionTeams;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.resolver.IRequestResolver;
import com.minecolonies.core.colony.requestsystem.resolvers.core.AbstractCraftingRequestResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractCraftingRequestResolver.class)
abstract class CraftingTeamResolverMixin
{
    @Inject(method = "getSuitabilityMetric", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$preferReadyWorkshop(final IRequestManager manager, final IRequest<? extends IDeliverable> request,
      final CallbackInfoReturnable<Integer> result)
    {
        final int nativeMetric = result.getReturnValueI();
        final int suitability = NativeProfessionTeams.suitability(nativeMetric, (IRequestResolver<?>) (Object) this, manager, request);
        if (suitability != nativeMetric)
        {
            result.setReturnValue(suitability);
        }
    }
}
