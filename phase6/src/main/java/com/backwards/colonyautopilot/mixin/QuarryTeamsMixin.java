// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeQuarryTeams;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.registry.JobEntry;
import com.minecolonies.core.colony.buildings.modules.QuarryModule;
import com.minecolonies.core.util.BuildingUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(QuarryModule.class)
abstract class QuarryTeamsMixin
{
    @Redirect(method = "onColonyTick", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/util/BuildingUtils;canAutoHire(Lcom/minecolonies/api/colony/buildings/IBuilding;Lcom/minecolonies/api/colony/buildings/HiringMode;Lcom/minecolonies/api/colony/jobs/registry/JobEntry;)Z"))
    private boolean colonyautopilot$assignSeparateQuarry(final IBuilding site, final HiringMode mode, final JobEntry job)
    {
        return !NativeQuarryTeams.managesClaims(site.getColony(), site, (QuarryModule) (Object) this)
          && BuildingUtils.canAutoHire(site, mode, job);
    }
}
