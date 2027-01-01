// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.EarlyCitizenCare;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.core.entity.ai.minimal.EntityAISickTask;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Supply only the missing physical ingredient step; native disease checks and consumption retain authority. */
@Mixin(value = EntityAISickTask.class, remap = false)
abstract class EarlyCitizenCareMixin
{
    @Shadow @Final private EntityCitizen citizen;

    @Inject(method = "goToHut", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$collectPaidNativeRemedy(final CallbackInfoReturnable<IState> result)
    {
        final var next = EarlyCitizenCare.goToWorkHut(citizen);
        if (next != null) { result.setReturnValue(next); }
    }

    @Inject(method = "cure", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$preserveParcelsAtNativeConsumption(final CallbackInfo result)
    {
        // Native Hospital recovery can call cure directly after checkForCure
        // rejects a bill. Recheck the actual debit boundary as well.
        if (EarlyCitizenCare.protectNativeCure(citizen) != null) { result.cancel(); }
    }

    @Inject(method = "checkForCure", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$preserveNativeCourierParcels(final CallbackInfoReturnable<IState> result)
    {
        final var next = EarlyCitizenCare.protectNativeCure(citizen);
        if (next != null) { result.setReturnValue(next); }
    }
}
