// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.BuilderCrewPolicy;
import com.backwards.colonyautopilot.MineTeamStaffing;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIStructureWithWorkOrder;
import com.minecolonies.core.entity.ai.workers.builder.EntityAIStructureBuilder;
import com.minecolonies.core.entity.ai.workers.production.EntityAIStructureMiner;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AbstractEntityAIStructureWithWorkOrder.class, remap = false)
abstract class BuilderCrewStateMixin
{
    @Shadow protected BlockPos requestProgress;
    @Shadow private boolean recalculated;

    @Inject(method = "loadRequirements", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$protectSharedMaterials(final CallbackInfoReturnable<IAIState> result)
    {
        if ((Object) this instanceof EntityAIStructureBuilder builder && !BuilderCrewPolicy.isForeman(builder.getWorker().getCitizenData())
              || (Object) this instanceof EntityAIStructureMiner miner && MineTeamStaffing.assistant(miner.getWorker().getCitizenData()))
        {
            result.setReturnValue(AIWorkerState.START_WORKING);
        }
    }

    @WrapOperation(method = "loadStructure()V", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/colony/workorders/IBuilderWorkOrder;setRequested(Z)V"))
    private void colonyautopilot$keepRequestedMaterialPlan(final IBuilderWorkOrder order, final boolean requested, final Operation<Void> original)
    {
        original.call(order, requested || order.isRequested() && colonyautopilot$retainsBucket(order));
    }

    @WrapOperation(method = "loadStructure()V", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/colony/workorders/IBuilderWorkOrder;setCleared(Z)V"))
    private void colonyautopilot$keepClearedProgress(final IBuilderWorkOrder order, final boolean cleared, final Operation<Void> original)
    {
        original.call(order, cleared || order.isCleared() && colonyautopilot$retainsBucket(order));
    }

    @org.spongepowered.asm.mixin.Unique
    private boolean colonyautopilot$retainsBucket(final IBuilderWorkOrder order)
    {
        return (Object) this instanceof EntityAIStructureBuilder builder
          && builder.getWorker().getCitizenData().getWorkBuilding() instanceof BuildingBuilder hut
          && BuilderCrewPolicy.ownsIterator(hut) && hut.getWorkOrder() == order && hut.getRequiredResources() != null;
    }

    @Inject(method = "checkIfCanceled", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$protectNativeOrderDuringHandoff(final CallbackInfoReturnable<Boolean> result)
    {
        if (!((Object) this instanceof EntityAIStructureBuilder builder)) { return; }
        final var citizen = builder.getWorker().getCitizenData();
        if (!(citizen.getWorkBuilding() instanceof BuildingBuilder hut) || !BuilderCrewPolicy.ownsIterator(hut)) { return; }
        final boolean foreman = BuilderCrewPolicy.isForeman(citizen);
        final var structure = (BuilderCrewPolicy.StructureOwnership) (Object) this;
        final boolean released = structure.colonyautopilot$discardStructure(foreman ? BuilderCrewPolicy.tenure(hut) : -1);
        if (released)
        {
            // The native cancel routine clears the hut cursor and work order. Drop only this AI's local state.
            requestProgress = null;
            recalculated = false;
            citizen.setStatusPosition(null);
            result.setReturnValue(true);
        }
        else if (!foreman) { result.setReturnValue(false); }
    }
}
