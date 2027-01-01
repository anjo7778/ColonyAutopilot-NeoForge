// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.EarlyCitizenCare;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AbstractBuilding.class, remap = false)
abstract class FarmMedicalDeliveryMixin {
    @Inject(method = "overruleNextOpenRequestWithStack", at = @At("HEAD"), cancellable = true, require = 1)
    private void colonyautopilot$keepMedicalDeliverySeparate(ItemStack stack, CallbackInfo result) {
        if (EarlyCitizenCare.medicalDeposit((AbstractBuilding)(Object)this, stack)) { result.cancel(); }
    }
}
