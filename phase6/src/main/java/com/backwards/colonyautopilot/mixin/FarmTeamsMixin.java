// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeFarmTeams;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildingextensions.IBuildingExtension;
import com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

@Mixin(BuildingExtensionsModule.class)
abstract class FarmTeamsMixin
{
    @WrapOperation(method = "getBuildingExtensionToWorkOn", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/colony/buildings/modules/BuildingExtensionsModule;getOwnedExtensions()Ljava/util/List;"))
    private List<IBuildingExtension> colonyautopilot$chooseWorkerFields(final BuildingExtensionsModule module,
      final Operation<List<IBuildingExtension>> original)
    {
        return NativeFarmTeams.fieldChoices(module, original.call(module));
    }

    @Redirect(method = "onColonyTick", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/colony/buildings/modules/BuildingExtensionsModule;claimExtensions()V"))
    private void colonyautopilot$coordinatedFarmClaims(final BuildingExtensionsModule module, final IColony colony)
    {
        if (!NativeFarmTeams.managesClaims(colony, module))
        {
            module.claimExtensions();
        }
    }
}
