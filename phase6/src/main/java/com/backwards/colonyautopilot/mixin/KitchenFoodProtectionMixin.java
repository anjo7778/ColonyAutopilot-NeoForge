// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.KitchenCrew;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingKitchen;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BuildingKitchen.class, remap = false)
abstract class KitchenFoodProtectionMixin
{
    @Inject(method = "canEat", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$protectOtherChefsRecipes(final ItemStack food, final CallbackInfoReturnable<Boolean> callback)
    {
        if (KitchenCrew.protectsFood((BuildingKitchen) (Object) this, food)) { callback.setReturnValue(false); }
    }
}
