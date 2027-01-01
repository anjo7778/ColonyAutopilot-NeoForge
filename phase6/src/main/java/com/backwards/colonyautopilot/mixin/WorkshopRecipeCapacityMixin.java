// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.AutopilotConfig;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Changes only storage capacity, not canLearn or native recipe validation. */
@Mixin(value = AbstractCraftingBuildingModule.class, remap = false)
abstract class WorkshopRecipeCapacityMixin {
    @Inject(method = "getMaxRecipes", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$recipeCapacity(CallbackInfoReturnable<Integer> callback) {
        var module = (AbstractCraftingBuildingModule)(Object)this;
        var building = module.getBuilding();
        if (building != null && AutopilotConfig.live(building.getColony(), AutopilotConfig.UNLIMITED_RECIPES)) {
            callback.setReturnValue(Integer.MAX_VALUE);
        }
    }
}
