// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeForestryTeams;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.jobs.JobLumberjack;
import com.minecolonies.core.entity.ai.workers.crafting.AbstractEntityAICrafting;
import com.minecolonies.core.entity.ai.workers.production.EntityAIWorkLumberjack;
import com.minecolonies.core.entity.pathfinding.pathresults.TreePathResult;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = EntityAIWorkLumberjack.class, remap = false)
abstract class ForestryWorkerMixin extends AbstractEntityAICrafting<JobLumberjack, BuildingLumberjack>
{
    @Shadow private TreePathResult pathResult;
    @Shadow private boolean checkedInHut;
    @Shadow private BlockPos workFrom;

    private ForestryWorkerMixin(final JobLumberjack job)
    {
        super(job);
    }

    // MineColonies records completed trees on the colony. Attribute the same native completion
    // to the working hut so the founding planner can verify this particular supplier.
    @Inject(method="chopTree",at=@At(value="INVOKE",target="Lcom/minecolonies/api/colony/managers/interfaces/IStatisticsManager;increment(Ljava/lang/String;I)V",shift=At.Shift.AFTER))
    private void colonyautopilot$recordCompletedTree(final CallbackInfoReturnable<IAIState> callback){
        var stats=building.getModule(com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule.class);
        if(stats!=null){stats.incrementBy(com.minecolonies.api.util.constant.StatisticsConstants.TREE_CUT,1);}
    }

    @Inject(method = "findTrees", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$waitForCrewSection(final CallbackInfoReturnable<IAIState> callback)
    {
        if (NativeForestryTeams.waiting(building, worker.getCitizenData()))
        {
            pathResult = null;
            setDelay(20);
            callback.setReturnValue(AIWorkerState.IDLE);
        }
    }

    @WrapOperation(method = "findTree", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/colony/buildings/workerbuildings/BuildingLumberjack;getStartRestriction()Lnet/minecraft/core/BlockPos;"))
    private BlockPos colonyautopilot$useSectionStart(final BuildingLumberjack hut, final Operation<BlockPos> original)
    {
        return NativeForestryTeams.searchCorner(hut, worker.getCitizenData(), original.call(hut), true);
    }

    @WrapOperation(method = "findTree", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/colony/buildings/workerbuildings/BuildingLumberjack;getEndRestriction()Lnet/minecraft/core/BlockPos;"))
    private BlockPos colonyautopilot$useSectionEnd(final BuildingLumberjack hut, final Operation<BlockPos> original)
    {
        return NativeForestryTeams.searchCorner(hut, worker.getCitizenData(), original.call(hut), false);
    }

    @Inject(method = "setNewTree", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$claimNativeTree(final BuildingLumberjack hut, final CallbackInfoReturnable<IAIState> callback)
    {
        if (callback.getReturnValue() == AIWorkerState.LUMBERJACK_CHOP_TREE
              && !NativeForestryTeams.allowTree(hut, worker.getCitizenData(), job.getTree()))
        {
            colonyautopilot$putDownTree();
            callback.setReturnValue(AIWorkerState.LUMBERJACK_NO_TREES_FOUND);
        }
    }

    @Inject(method = "chopTree", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$checkLiveChopTarget(final CallbackInfoReturnable<IAIState> callback)
    {
        if (NativeForestryTeams.waiting(building, worker.getCitizenData()))
        {
            // The native job owns the unfinished tree, including after loading a save.
            setDelay(20);
            callback.setReturnValue(AIWorkerState.LUMBERJACK_CHOP_TREE);
            return;
        }
        if (job.getTree() != null && !NativeForestryTeams.safeTargets(building, worker.getCitizenData(), job.getTree(), false))
        {
            colonyautopilot$putDownTree();
            callback.setReturnValue(AIWorkerState.LUMBERJACK_NO_TREES_FOUND);
        }
    }

    @Inject(method = "chopTree", at = @At("RETURN"))
    private void colonyautopilot$releaseFinishedTree(final CallbackInfoReturnable<IAIState> callback)
    {
        if (job.getTree() == null)
        {
            NativeForestryTeams.release(worker.getCitizenData(), building);
        }
    }

    @Inject(method = "tryUnstuck", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$avoidMiningOutsideTheTree(final CallbackInfo callback)
    {
        if (NativeForestryTeams.managed(building, worker.getCitizenData()) || NativeForestryTeams.waiting(building, worker.getCitizenData()))
        {
            colonyautopilot$putDownTree();
            callback.cancel();
        }
    }

    @Inject(method = "plantSapling(Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$checkLivePlantTargets(final BlockPos root, final CallbackInfoReturnable<Boolean> callback)
    {
        if (!NativeForestryTeams.safeTargets(building, worker.getCitizenData(), job.getTree(), true))
        {
            // The native caller retires this tree when replanting cannot continue.
            callback.setReturnValue(true);
        }
    }

    @Unique
    private void colonyautopilot$putDownTree()
    {
        NativeForestryTeams.release(worker.getCitizenData(), building);
        job.setTree(null);
        pathResult = null;
        workFrom = null;
        checkedInHut = false;
        setDelay(40);
    }
}
