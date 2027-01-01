// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.MetalSmelterySupplies;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.core.colony.requestsystem.resolvers.StationRequestResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = StationRequestResolver.class, remap = false)
abstract class MetalSmelteryStationResolverMixin
{
    @Inject(method = "canResolveRequest", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$requireWarehouseSupply(final IRequestManager manager, final IRequest<?> request,
      final CallbackInfoReturnable<Boolean> result)
    {
        if (MetalSmelterySupplies.supplyRequest(request)) { result.setReturnValue(false); }
    }
}
