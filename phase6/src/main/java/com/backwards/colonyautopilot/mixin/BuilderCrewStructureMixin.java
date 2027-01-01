// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.BuilderCrewPolicy;
import com.backwards.colonyautopilot.MineTeamStaffing;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.placement.StructurePlacer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.api.util.Tuple;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIStructure;
import com.minecolonies.core.entity.ai.workers.builder.EntityAIStructureBuilder;
import com.minecolonies.core.entity.ai.workers.production.EntityAIStructureMiner;
import com.minecolonies.core.entity.ai.workers.util.BuildingStructureHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Consumer;

@Mixin(value = AbstractEntityAIStructure.class, remap = false)
abstract class BuilderCrewStructureMixin implements BuilderCrewPolicy.StructureOwnership
{
    @Shadow protected Tuple<StructurePlacer, ? extends BuildingStructureHandler<?, ?>> structurePlacer;
    @Shadow protected boolean loadingBlueprint;
    @Shadow protected BlockPos workFrom;
    @Shadow protected BlockPos blockToMine;
    @Shadow protected BlockPos gotoPos;

    @Unique private int colonyautopilot$tenure = -1;
    @Unique private Object colonyautopilot$pendingLoad;

    @Inject(method = {"pickUpMaterial", "completeBuild", "startBuilding", "structureStep", "afterDump"},
      at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$keepMineAssistantOutsideTheStructureCursor(final CallbackInfoReturnable<IAIState> result)
    {
        if ((Object) this instanceof EntityAIStructureMiner miner && MineTeamStaffing.assistant(miner.getWorker().getCitizenData()))
        {
            result.setReturnValue(AIWorkerState.START_WORKING);
        }
    }

    @Unique private long colonyautopilot$nextApproach;
    @Unique private BlockPos colonyautopilot$approachTarget;
    @WrapOperation(method = "structureStep", at = @At(value = "INVOKE", ordinal = 0,
      target = "Lcom/minecolonies/core/entity/ai/workers/AbstractEntityAIStructure;walkToConstructionSite(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean colonyautopilot$avoidClosingTheShaft(AbstractEntityAIStructure<?, ?> ai, BlockPos target,
      Operation<Boolean> original)
    {
        if (ai instanceof EntityAIStructureBuilder builder && target != null && structurePlacer != null
              && structurePlacer.getB().getStage() == com.minecolonies.core.entity.ai.workers.util.BuildingProgressStage.BUILD_SOLID
              && (!target.equals(colonyautopilot$approachTarget)
                   || builder.getWorker().level().getGameTime() >= colonyautopilot$nextApproach)) {
            colonyautopilot$approachTarget = target.immutable();
            colonyautopilot$nextApproach = builder.getWorker().level().getGameTime() + 20;
            workFrom = com.backwards.colonyautopilot.BuilderBillReceipt.mineLedge(builder, target, workFrom);
        }
        return original.call(ai, target);
    }

    @Override
    public boolean colonyautopilot$discardStructure(final int tenure)
    {
        if (tenure >= 0 && (colonyautopilot$tenure < 0 || colonyautopilot$tenure == tenure)) { return false; }
        final boolean hadStructure = structurePlacer != null || loadingBlueprint;
        colonyautopilot$pendingLoad = null;
        colonyautopilot$tenure = -1;
        structurePlacer = null;
        loadingBlueprint = false;
        workFrom = null;
        blockToMine = null;
        gotoPos = null;
        return hadStructure;
    }

    @WrapOperation(method = "loadStructure(Lcom/minecolonies/api/colony/workorders/IBuilderWorkOrder;Lnet/minecraft/core/BlockPos;Z)V", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/colony/workorders/IBuilderWorkOrder;loadBlueprint(Lnet/minecraft/world/level/Level;Ljava/util/function/Consumer;)V"))
    private void colonyautopilot$guardPendingBlueprint(final IBuilderWorkOrder order, final Level world,
      final Consumer<Blueprint> ready, final Operation<Void> original)
    {
        if (!((Object) this instanceof EntityAIStructureBuilder builder) || !(world instanceof ServerLevel level)
              || !(builder.getWorker().getCitizenData().getWorkBuilding() instanceof BuildingBuilder hut)
              || !BuilderCrewPolicy.ownsIterator(hut))
        {
            original.call(order, world, ready);
            return;
        }
        final var citizen = builder.getWorker().getCitizenData();
        if (!BuilderCrewPolicy.isForeman(citizen))
        {
            loadingBlueprint = false;
            return;
        }
        final int tenure = BuilderCrewPolicy.tenure(hut);
        colonyautopilot$tenure = tenure;
        final var load = new Object();
        colonyautopilot$pendingLoad = load;
        original.call(order, world, (Consumer<Blueprint>) blueprint -> {
            final Runnable accept = () -> {
                if (colonyautopilot$pendingLoad != load) { return; }
                colonyautopilot$pendingLoad = null;
                if (citizen.getWorkBuilding() == hut && hut.getWorkOrder() == order && BuilderCrewPolicy.isForeman(citizen)
                      && BuilderCrewPolicy.tenure(hut) == tenure)
                {
                    ready.accept(blueprint);
                }
                else { loadingBlueprint = false; }
            };
            if (level.getServer().isSameThread()) { accept.run(); }
            else { level.getServer().execute(accept); }
        });
    }
}
