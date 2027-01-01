// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.AddonDeliveryRoute;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = JobDeliveryman.class, remap = false)
abstract class RegionalCourierGroupMixin
{
    @Inject(method = "getTaskListWithSameDestination", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$keepRegionalCargoSeparate(final IRequest<? extends Delivery> task,
      final CallbackInfoReturnable<List<IRequest<? extends Delivery>>> result)
    {
        if (result.getReturnValue().size() <= 1) { return; }
        final var manager = ((JobDeliveryman) (Object) this).getColony().getRequestManager();
        result.setReturnValue(AddonDeliveryRoute.regionalChild(manager, task) ? List.of(task)
          : result.getReturnValue().stream().filter(other -> !AddonDeliveryRoute.regionalChild(manager, other)).toList());
    }
}
