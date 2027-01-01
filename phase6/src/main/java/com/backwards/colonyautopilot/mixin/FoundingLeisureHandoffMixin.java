// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.FoundingFood;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.core.entity.ai.minimal.EntityAICitizenWander;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Native leisure uses CitizenAI callbacks outside Goal MOVE arbitration. */
@Mixin(value = EntityAICitizenWander.class, remap = false)
abstract class FoundingLeisureHandoffMixin
{
    @Shadow @Final protected EntityCitizen citizen;

    @Inject(method = {"decide", "goToLeisureSite", "wanderAtLeisureSite", "readABook"}, at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$yieldLeisureDuringPhysicalErrand(final CallbackInfoReturnable<IState> callback)
    {
        if (FoundingFood.ownsMovement(citizen))
        {
            // Keep the native leisure state and targets for later. CitizenAI's
            // separate hunger, sleep and danger decisions still run normally.
            callback.setReturnValue(citizen.getCitizenAI().getState());
        }
    }
}
