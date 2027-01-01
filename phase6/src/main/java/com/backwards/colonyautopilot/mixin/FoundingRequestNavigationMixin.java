// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.FoundingFood;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIBasic;
import com.minecolonies.core.entity.ai.workers.AbstractAISkeleton;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Request state/acceptance stays native while a real prerequisite owns its worker's trip. */
@Mixin(value=AbstractEntityAIBasic.class,remap=false)
abstract class FoundingRequestNavigationMixin extends AbstractAISkeleton<IJob<?>> {
    protected FoundingRequestNavigationMixin(IJob<?> job){super(job);}

    @WrapOperation(method="lookForRequests",at=@At(value="INVOKE",
        target="Lcom/minecolonies/core/entity/ai/workers/AbstractEntityAIBasic;walkToBuilding()Z"))
    private boolean colonyautopilot$waitAtCurrentErrand(AbstractEntityAIBasic<?,?> ai,Operation<Boolean> original){
        return !FoundingFood.ownsMovement(worker) && original.call(ai);
    }

    @WrapOperation(method="lookForRequests",at=@At(value="INVOKE",
        target="Lcom/minecolonies/core/entity/ai/workers/AbstractEntityAIBasic;walkToWorkPos(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean colonyautopilot$finishCurrentErrandBeforePickup(AbstractEntityAIBasic<?,?> ai,BlockPos target,Operation<Boolean> original){
        return !FoundingFood.ownsMovement(worker) && original.call(ai,target);
    }
}
