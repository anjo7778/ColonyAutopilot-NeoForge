// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.MetalSmelterySupplies;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.requestsystem.requestable.IRequestable;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIBasic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = AbstractEntityAIBasic.class, remap = false)
abstract class MetalSmelteryRequestRetryMixin
{
    @Unique
    private boolean colonyautopilot$hasFinishedPaidMetal()
    {
        if (!((Object)this instanceof com.minecolonies.core.entity.ai.workers.crafting.EntityAIWorkSmelter ai)
          || !((Object)ai.building instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery hut)) { return false; }
        return hut.getAllAssignedCitizen().stream().anyMatch(citizen ->
          citizen.getJob() instanceof com.minecolonies.core.colony.jobs.JobSmelter job && job.getWorkerAI() == ai
            && com.backwards.colonyautopilot.NativeMetalSmelteryTeams.hasPaidOutput(hut,citizen));
    }

    @Inject(method="cleanAsync",at=@At("HEAD"),cancellable=true)
    private void colonyautopilot$deferPickupUntilPaidOutputCollected(final CallbackInfoReturnable<Boolean> callback)
    {
        // The native completed-request transition is independent of checkIfNeedsItem.
        // Leave those requests intact until this assistant has collected its paid batch.
        if(colonyautopilot$hasFinishedPaidMetal()){callback.setReturnValue(false);}
    }

    @Inject(method={"getNeededItem","waitForRequests"},at=@At("HEAD"),cancellable=true,require=2)
    private void colonyautopilot$resumeFinishedPaidBatch(final CallbackInfoReturnable<com.minecolonies.api.entity.ai.statemachine.states.IAIState> callback)
    {
        // NEEDS_ITEM executes waitForRequests, which can loop on unrelated
        // completed requests even after checkIfNeedsItem becomes false.
        if(colonyautopilot$hasFinishedPaidMetal()){
            callback.setReturnValue(com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.START_WORKING);
        }
    }

    @WrapOperation(method = "lookForRequests", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/colony/ICitizenData;createRequestAsync(Lcom/minecolonies/api/colony/requestsystem/requestable/IRequestable;)Lcom/minecolonies/api/colony/requestsystem/token/IToken;"))
    private IToken<?> colonyautopilot$keepOneSmelteryTicket(final ICitizenData citizen, final IRequestable request,
      final Operation<IToken<?>> original)
    {
        return MetalSmelterySupplies.ownsRetry(citizen, request) ? null : original.call(citizen, request);
    }
}
