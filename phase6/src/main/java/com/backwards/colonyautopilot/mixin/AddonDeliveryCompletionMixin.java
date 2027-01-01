// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.ColonyJournal;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AbstractBuilding.class, remap = false)
abstract class AddonDeliveryCompletionMixin
{
    @Inject(method = "onRequestedRequestComplete", at = @At("HEAD"))
    private void colonyautopilot$recordNativeDelivery(final IRequestManager manager, final IRequest<?> request, final CallbackInfo callback)
    {
        // MineColonies can mark a building-owned request RECEIVED and erase its token in this callback.
        ColonyJournal.nativeDeliveryCompleted(((AbstractBuilding) (Object) this), request);
    }
}
