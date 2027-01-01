// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.PublicWorks;
import com.backwards.colonyautopilot.SpatialWorkSafety;
import com.backwards.colonyautopilot.TemporaryScaffolding;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIStructure;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AbstractEntityAIStructure.class, priority = 1100)
abstract class AutoRoadRepairSafetyMixin
{
    @Shadow
    public abstract AbstractEntityCitizen getWorker();

    @Shadow
    protected BlockPos blockToMine;

    @Inject(method = "structureStep", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$holdUnsafeAutomaticRepairs(final CallbackInfoReturnable<IAIState> callback)
    {
        if (getWorker().getCitizenData().getWorkBuilding() instanceof BuildingBuilder builder)
        {
            final var order = builder.getWorkOrder();
            final boolean accessBlocked = SpatialWorkSafety.accessBlocked(builder, order);
            if (accessBlocked) { TemporaryScaffolding.help(getWorker(), builder, order); }
            if (PublicWorks.automaticOrder(order) && !PublicWorks.mayContinueAutomaticRepair(builder, order)
                  || PublicWorks.automaticConnectorOrder(order) && !PublicWorks.mayContinueAutomaticConnector(builder, order)
                  || PublicWorks.waterBridgeOrder(order) && !PublicWorks.mayContinueWaterBridge(builder, order)
                  || PublicWorks.preparedCorridorOrder(order) && !PublicWorks.mayContinuePreparedCorridor(builder, order)
                  || accessBlocked)
            {
                callback.setReturnValue(AIWorkerState.BUILDING_STEP);
            }
        }
    }

    @Inject(method = "doMining", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$automaticRepairsNeverMine(final CallbackInfoReturnable<IAIState> callback)
    {
        if (!(getWorker().getCitizenData().getWorkBuilding() instanceof BuildingBuilder builder)) { return; }
        final var order = builder.getWorkOrder();
        if (SpatialWorkSafety.excavationBlocked(builder, order, blockToMine))
        {
            if (SpatialWorkSafety.accessBlocked(builder, order)) { TemporaryScaffolding.help(getWorker(), builder, order); }
            // Keep the native mining target and cursor until the same site is safe again.
            callback.setReturnValue(AIWorkerState.MINE_BLOCK);
        }
        else if (PublicWorks.automaticOrder(order) || PublicWorks.waterBridgeOrder(order) || PublicWorks.preparedCorridorOrder(order)
              || PublicWorks.automaticConnectorOrder(order) && !PublicWorks.mayExcavateConnectorGround(builder, order, blockToMine))
        {
            // Release a stale native mining target so the placement step can recheck the site.
            blockToMine = null;
            callback.setReturnValue(AIWorkerState.BUILDING_STEP);
        }
    }
}
