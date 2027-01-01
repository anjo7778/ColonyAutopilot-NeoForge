// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeQuarryTeams;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.jobs.JobQuarrier;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIStructureWithWorkOrder;
import com.minecolonies.core.entity.ai.workers.production.EntityAIQuarrier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = EntityAIQuarrier.class, remap = false)
abstract class QuarryExcavationSafetyMixin extends AbstractEntityAIStructureWithWorkOrder<JobQuarrier, BuildingMiner>
{
    protected QuarryExcavationSafetyMixin(final JobQuarrier job)
    {
        super(job);
    }

    @Inject(method = "structureStep", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$holdProtectedQuarry(final CallbackInfoReturnable<IAIState> result)
    {
        if (NativeQuarryTeams.holdExcavation(worker.getCitizenData(), null))
        {
            result.setReturnValue(AIWorkerState.BUILDING_STEP);
        }
    }

    @Inject(method = "doMining", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$checkMiningCell(final CallbackInfoReturnable<IAIState> result)
    {
        if (NativeQuarryTeams.holdExcavation(worker.getCitizenData(), blockToMine))
        {
            result.setReturnValue(AIWorkerState.MINE_BLOCK);
        }
    }
}
