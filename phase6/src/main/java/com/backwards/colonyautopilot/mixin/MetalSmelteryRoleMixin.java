// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.MetalSmelteryTeamStaffing;
import com.backwards.colonyautopilot.NativeMetalSmelteryTeams;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery;
import com.minecolonies.core.colony.jobs.JobSmelter;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIUsesFurnace;
import com.minecolonies.core.entity.ai.workers.crafting.EntityAIWorkSmelter;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = EntityAIWorkSmelter.class, remap = false)
abstract class MetalSmelteryRoleMixin extends AbstractEntityAIUsesFurnace<JobSmelter, BuildingSmeltery>
{
    protected MetalSmelteryRoleMixin(final JobSmelter job)
    {
        super(job);
    }

    @Inject(method = "breakOres", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$keepNativeOreBreakingWithPrimary(final CallbackInfoReturnable<IAIState> callback)
    {
        if (MetalSmelteryTeamStaffing.assistant(building, worker.getCitizenData()))
        {
            callback.setReturnValue(AIWorkerState.START_WORKING);
        }
    }

    @Inject(method = "requestSmeltable", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$keepBulkRequestsWithPrimary(final CallbackInfo callback)
    {
        if (MetalSmelteryTeamStaffing.assistant(building, worker.getCitizenData())) { callback.cancel(); }
    }

    @WrapOperation(method = {"getSmeltAbleClass", "requestSmeltable"},
      at = @At(value = "INVOKE", target = "Lcom/minecolonies/core/colony/buildings/modules/FurnaceUserModule;getFurnaces()Ljava/util/List;"), require = 2)
    private List<BlockPos> colonyautopilot$countOnlyPrimaryFurnaces(final FurnaceUserModule module, final Operation<List<BlockPos>> original)
    {
        return NativeMetalSmelteryTeams.nativeFurnaces(building, worker.getCitizenData(), original.call(module));
    }
}
