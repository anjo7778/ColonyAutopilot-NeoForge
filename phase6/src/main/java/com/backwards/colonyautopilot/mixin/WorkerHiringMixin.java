// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.WorkforceDirector;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.managers.interfaces.ICitizenManager;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(WorkerBuildingModule.class)
abstract class WorkerHiringMixin
{
    @Redirect(method = "onColonyTick", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/colony/managers/interfaces/ICitizenManager;getJoblessCitizen()Lcom/minecolonies/api/colony/ICitizenData;"))
    private ICitizenData colonyautopilot$chooseManagedCandidate(final ICitizenManager census, final IColony colony)
    {
        return WorkforceDirector.nativeCandidate(census, (WorkerBuildingModule) (Object) this, colony);
    }
}
