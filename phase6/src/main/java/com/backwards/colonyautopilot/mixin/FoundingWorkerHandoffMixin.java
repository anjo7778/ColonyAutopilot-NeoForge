// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.FoundingFood;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.ai.workers.AbstractAISkeleton;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Native work advances outside Goal MOVE arbitration; yield only that work tick. */
@Mixin(value = AbstractAISkeleton.class, remap = false)
abstract class FoundingWorkerHandoffMixin
{
    @Shadow @Final protected AbstractEntityCitizen worker;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$yieldToAuthorizedFoundingTrip(final CallbackInfo callback)
    {
        if (FoundingFood.ownsMovement(worker))
        {
            // Preserve the native state machine, request tree, work order and
            // carried items. CitizenAI still decides hunger, sleep and danger.
            callback.cancel();
        }
    }
}
