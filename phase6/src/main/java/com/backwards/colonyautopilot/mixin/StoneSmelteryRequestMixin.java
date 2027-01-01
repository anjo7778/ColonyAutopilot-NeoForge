// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeStoneSmelteryTeams;
import com.backwards.colonyautopilot.NativeHandcraftTeams;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.modules.CraftingWorkerBuildingModule;
import com.minecolonies.core.colony.requestsystem.resolvers.PublicWorkerCraftingProductionResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(value = PublicWorkerCraftingProductionResolver.class, remap = false)
abstract class StoneSmelteryRequestMixin
{
    @WrapOperation(method = "onAssignedToThisResolverForBuilding", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/colony/buildings/modules/CraftingWorkerBuildingModule;getAssignedCitizen()Ljava/util/List;"))
    private List<ICitizenData> colonyautopilot$chooseEligibleFurnaceWorkers(final CraftingWorkerBuildingModule workers,
      final Operation<List<ICitizenData>> original, final IRequestManager manager, final IRequest<? extends PublicCrafting> request,
      final boolean simulation, final AbstractBuilding building)
    {
        final var residents = NativeStoneSmelteryTeams.eligible(workers, original.call(workers), request);
        return NativeHandcraftTeams.eligible(workers, residents, request);
    }
}
