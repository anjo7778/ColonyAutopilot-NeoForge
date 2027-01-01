// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.AutopilotConfig;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingNetherWorker;
import com.minecolonies.core.colony.jobs.JobNetherWorker;
import com.minecolonies.core.entity.ai.workers.crafting.AbstractEntityAICrafting;
import com.minecolonies.core.entity.ai.workers.production.EntityAIWorkNether;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityAIWorkNether.class)
abstract class EntityAIWorkNetherMixin extends AbstractEntityAICrafting<JobNetherWorker, BuildingNetherWorker>
{
    private EntityAIWorkNetherMixin(final JobNetherWorker job)
    {
        super(job);
    }

    @Inject(method = "hasWorkToDo", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$resumeExpedition(final CallbackInfoReturnable<Boolean> callback)
    {
        // A departing citizen spends the native trip quota before it respawns. Keep the existing native task runnable
        // so decide() can resume and return its loot after the trip, even when the quota prevents another departure.
        if (!callback.getReturnValueZ() && job.isInNether() && AutopilotConfig.masterOn()
              && AutopilotConfig.productionPlanning(job.getColony()))
        {
            callback.setReturnValue(true);
        }
    }
}
