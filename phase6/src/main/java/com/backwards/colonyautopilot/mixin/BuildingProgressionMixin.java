// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.ProviderProgression;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = AbstractBuilding.class, remap = false)
abstract class BuildingProgressionMixin
{
    @WrapOperation(method = "requestUpgrade", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/research/IGlobalResearchTree;hasResearchEffect(Lnet/minecraft/resources/ResourceLocation;)Z"), require = 2)
    private boolean colonyautopilot$useColonyPolicy(final IGlobalResearchTree tree, final ResourceLocation effect, final Operation<Boolean> original)
    {
        return !ProviderProgression.allowsNativeRequest((AbstractBuilding) (Object) this) && original.call(tree, effect);
    }
}
