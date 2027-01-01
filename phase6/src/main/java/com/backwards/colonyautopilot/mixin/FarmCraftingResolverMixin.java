// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.FarmTeamStaffing;
import com.backwards.colonyautopilot.ForesterTeamStaffing;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.core.colony.buildings.modules.CraftingWorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.requestsystem.resolvers.PublicWorkerCraftingProductionResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(value = PublicWorkerCraftingProductionResolver.class, remap = false)
abstract class FarmCraftingResolverMixin
{
    @WrapOperation(method = {"canBuildingCraftStack", "onAssignedToThisResolverForBuilding"}, at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/colony/buildings/modules/CraftingWorkerBuildingModule;getAssignedCitizen()Ljava/util/List;"), require = 2)
    private List<ICitizenData> colonyautopilot$keepNewCraftingWithPrimary(final CraftingWorkerBuildingModule module,
      final Operation<List<ICitizenData>> original)
    {
        final List<ICitizenData> residents = original.call(module);
        if (residents.size() < 2) { return residents; }
        final var building = module.getBuilding();
        final boolean managedFarm = building instanceof BuildingFarmer farm && FarmTeamStaffing.supported(farm, module) && FarmTeamStaffing.guardsWork(farm);
        final boolean managedForester = building instanceof BuildingLumberjack hut && ForesterTeamStaffing.supported(hut, module) && ForesterTeamStaffing.guardsWork(hut);
        // Completion and cancellation still inspect all native residents, including earlier assigned requests.
        return managedFarm || managedForester ? List.of(residents.getFirst()) : residents;
    }
}
