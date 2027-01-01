// Colony Autopilot - created by Backwards - https://www.curseforge.com/minecraft/mc-mods/colonyautopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.ReservedWarehouseStock;
import com.backwards.colonyautopilot.AddonDeliveryRoute;
import com.backwards.colonyautopilot.EarlyCitizenCare;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.core.colony.requestsystem.resolvers.BuildingRequestResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BuildingRequestResolver.class)
public class UniversitySupplyResolverMixin
{
    @Inject(method = "canResolveForBuilding", at = @At("HEAD"), cancellable = true, require = 0)
    private void colonyautopilot$avoidCountingUniversityStockTwice(final IRequestManager manager, final IRequest<?> request,
      final AbstractBuilding building, final CallbackInfoReturnable<Boolean> result)
    {
        if (AddonDeliveryRoute.regional(request) || building instanceof BuildingUniversity && ReservedWarehouseStock.isResearchSupply(request)
              || ReservedWarehouseStock.isHutSupply(request, building) || EarlyCitizenCare.isCareSupply(request, building))
        {
            // ResearchSupplies has already counted the items in the requesting University's racks.
            result.setReturnValue(false);
        }
    }
}
