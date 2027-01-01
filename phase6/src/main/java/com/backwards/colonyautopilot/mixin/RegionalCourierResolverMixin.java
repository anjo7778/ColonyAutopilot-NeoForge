// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.AddonDeliveryRoute;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.resolver.IRequestResolver;
import com.minecolonies.core.colony.requestsystem.resolvers.DeliveryRequestResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = DeliveryRequestResolver.class, remap = false)
abstract class RegionalCourierResolverMixin
{
    @Inject(method = "canResolveRequest", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$regionalCourier(final IRequestManager manager, final IRequest<?> request,
      final CallbackInfoReturnable<Boolean> result)
    {
        if (result.getReturnValueZ() && !AddonDeliveryRoute.courierAllowed(manager, request, ((IRequestResolver<?>) (Object) this).getLocation()))
        {
            result.setReturnValue(false);
        }
    }
}
