// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.CooperativePathBudget;
import com.backwards.colonyautopilot.MineTeamStaffing;
import com.backwards.colonyautopilot.NativeMineTeams;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.jobs.JobMiner;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIStructureWithWorkOrder;
import com.minecolonies.core.entity.ai.workers.production.EntityAIStructureMiner;
import com.minecolonies.core.entity.pathfinding.navigation.MinecoloniesAdvancedPathNavigate;
import com.minecolonies.core.entity.pathfinding.pathresults.PathResult;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = EntityAIStructureMiner.class, remap = false)
abstract class MineBranchWorkerMixin extends AbstractEntityAIStructureWithWorkOrder<JobMiner, BuildingMiner>
{
    @Unique private BlockPos colonyautopilot$stand;
    @Unique private PathResult<?> colonyautopilot$path;
    @Unique private long colonyautopilot$nextPath;

    protected MineBranchWorkerMixin(final JobMiner job)
    {
        super(job);
    }

    @Inject(method="triggerMinedBlock",slice=@org.spongepowered.asm.mixin.injection.Slice(from=@At(value="CONSTANT",args="stringValue=blocks_mined")),
        at=@At(value="INVOKE",target="Lcom/minecolonies/api/colony/managers/interfaces/IStatisticsManager;increment(Ljava/lang/String;I)V",shift=At.Shift.AFTER))
    private void colonyautopilot$recordMinedBlock(BlockPos pos,net.minecraft.world.level.block.state.BlockState state,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback){
        var stats=building.getModule(com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule.class);
        if(stats!=null){stats.incrementBy(com.minecolonies.api.util.constant.StatisticsConstants.BLOCKS_MINED,1);}
    }

    @Inject(method = {"startWorkingAtOwnBuilding", "checkMineShaft"}, at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$helpInCompletedBranch(final CallbackInfoReturnable<IAIState> callback)
    {
        final var citizen = worker.getCitizenData();
        final boolean assistant = MineTeamStaffing.assistant(citizen);
        if (assistant) { callback.setReturnValue(AIWorkerState.START_WORKING); }
        final var work = NativeMineTeams.work(citizen);
        if (!(worker.getNavigation() instanceof MinecoloniesAdvancedPathNavigate navigation))
        {
            return;
        }
        if (work == null)
        {
            colonyautopilot$stopOwnPath(navigation);
            return;
        }

        callback.setReturnValue(AIWorkerState.START_WORKING);
        // Aim below the block's center so the worker can reach a wall vein below a low tunnel ceiling.
        final Vec3 center = Vec3.atCenterOf(work.ore()).add(0, -0.25, 0);
        if (worker.blockPosition().distSqr(work.stand()) <= 1 && worker.getEyePosition().distanceToSqr(center) <= 9)
        {
            final var hit = world.clip(new ClipContext(worker.getEyePosition(), center, ClipContext.Block.COLLIDER,
              ClipContext.Fluid.NONE, worker));
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(work.ore()))
            {
                colonyautopilot$stopOwnPath(navigation);
                if (NativeMineTeams.clearToExtract(citizen, work) && holdEfficientTool(work.state(), work.ore())
                      && worker.getMainHandItem().isCorrectToolForDrops(work.state()) && mineBlock(work.ore(), null))
                {
                    NativeMineTeams.extracted(citizen, work);
                    if (assistant) { callback.setReturnValue(AIWorkerState.INVENTORY_FULL); }
                }
                return;
            }
        }

        if (world.getGameTime() >= colonyautopilot$nextPath
              && (!work.stand().equals(colonyautopilot$stand) || navigation.isDone())
              && CooperativePathBudget.allow(citizen.getColony()))
        {
            colonyautopilot$stand = work.stand();
            colonyautopilot$nextPath = world.getGameTime() + CooperativePathBudget.retryInterval(citizen.getColony());
            navigation.walkTo(work.stand(), 1);
            colonyautopilot$path = navigation.getPathResult();
        }
    }

    @Inject(method = {"goToLadder", "repairLadder", "doShaftMining", "doShaftBuilding", "executeNodeMining", "doMining", "afterStructureLoading"},
      at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$primaryOwnsTheNativeShaft(final CallbackInfoReturnable<IAIState> result)
    {
        if (MineTeamStaffing.assistant(worker.getCitizenData()))
        {
            result.setReturnValue(AIWorkerState.START_WORKING);
        }
    }

    @Inject(method = "checkIfCanceled", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$preserveThePrimaryOrder(final CallbackInfoReturnable<Boolean> result)
    {
        if (MineTeamStaffing.assistant(worker.getCitizenData()))
        {
            result.setReturnValue(false);
        }
    }

    @Unique
    private void colonyautopilot$stopOwnPath(final MinecoloniesAdvancedPathNavigate navigation)
    {
        if (colonyautopilot$path != null && navigation.getPathResult() == colonyautopilot$path)
        {
            navigation.stop();
        }
        colonyautopilot$path = null;
        colonyautopilot$stand = null;
    }
}
