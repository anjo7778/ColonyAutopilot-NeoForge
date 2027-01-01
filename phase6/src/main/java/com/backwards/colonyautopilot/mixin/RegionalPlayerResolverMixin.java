// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.AddonDeliveryRoute;
import com.backwards.colonyautopilot.MetalSmelterySupplies;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.core.colony.requestsystem.resolvers.StandardPlayerRequestResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = StandardPlayerRequestResolver.class, remap = false)
abstract class RegionalPlayerResolverMixin
{
    @Inject(method = "canResolveRequest", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$regionalPlayer(final IRequestManager manager, final IRequest<?> request,
      final CallbackInfoReturnable<Boolean> result)
    {
        if (!AddonDeliveryRoute.playerFallbackAllowed(manager, request) || MetalSmelterySupplies.supplyRequest(request))
        {
            result.setReturnValue(false);
        }
    }
}
