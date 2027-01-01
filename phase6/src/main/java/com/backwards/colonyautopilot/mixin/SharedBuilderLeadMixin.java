// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.SharedSchematicBuilders;
import com.ldtteam.structurize.placement.AbstractBlueprintIterator;
import com.ldtteam.structurize.placement.BlockPlacementResult;
import com.ldtteam.structurize.placement.StructurePhasePlacementResult;
import com.ldtteam.structurize.placement.StructurePlacer;
import com.ldtteam.structurize.util.ChangeStorage;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.util.Tuple;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIStructure;
import com.minecolonies.core.entity.ai.workers.builder.EntityAIStructureBuilder;
import com.minecolonies.core.entity.ai.workers.util.BuildingProgressStage;
import com.minecolonies.core.entity.ai.workers.util.BuildingStructureHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Supplier;

@Mixin(value = AbstractEntityAIStructure.class, remap = false)
abstract class SharedBuilderLeadMixin implements SharedSchematicBuilders.StructureAccess
{
    @Shadow protected Tuple<StructurePlacer, ? extends BuildingStructureHandler<?, ?>> structurePlacer;

    @Override
    public Tuple<StructurePlacer, ? extends BuildingStructureHandler<?, ?>> colonyautopilot$structure()
    {
        return structurePlacer;
    }

    @WrapOperation(method = "structureStep", at = @At(value = "INVOKE",
      target = "Lcom/ldtteam/structurize/placement/StructurePlacer;executeStructureStep(Lnet/minecraft/world/level/Level;Lcom/ldtteam/structurize/util/ChangeStorage;Lnet/minecraft/core/BlockPos;Lcom/ldtteam/structurize/placement/StructurePlacer$Operation;Ljava/util/function/Supplier;Z)Lcom/ldtteam/structurize/placement/StructurePhasePlacementResult;"))
    private StructurePhasePlacementResult colonyautopilot$waitAtReservedCell(final StructurePlacer placer, final Level world,
      final ChangeStorage changes, final BlockPos progress, final StructurePlacer.Operation action,
      final Supplier<AbstractBlueprintIterator.Result> next, final boolean entities,
      final Operation<StructurePhasePlacementResult> original)
    {
        if (action == StructurePlacer.Operation.BLOCK_PLACEMENT && (Object) this instanceof EntityAIStructureBuilder builder
              && placer.getHandler() instanceof BuildingStructureHandler<?, ?> handler && handler.getStage() == BuildingProgressStage.BUILD_SOLID
              && builder.getWorker().getCitizenData().getWorkBuilding() instanceof BuildingBuilder lead)
        {
            SharedSchematicBuilders.resume(builder.getWorker().getCitizenData(), handler);
            if (!SharedSchematicBuilders.hasCrew(lead) && !SharedSchematicBuilders.awaitingLoan(lead))
            {
                return original.call(placer, world, changes, progress, action, next, entities);
            }
            final var iterator = placer.getIterator();
            final BlockPos[] paused = new BlockPos[1];
            final Supplier<AbstractBlueprintIterator.Result> respectClaim = () -> {
                final var candidate = next.get();
                if (candidate == AbstractBlueprintIterator.Result.NEW_BLOCK && SharedSchematicBuilders.holdLeadCell(lead, handler,
                      handler.getProgressPosInWorld(iterator.getProgressPos())))
                {
                    paused[0] = iterator.getPrevProgressPos().immutable();
                    return AbstractBlueprintIterator.Result.CONFIG_LIMIT;
                }
                return candidate;
            };
            final var result = original.call(placer, world, changes, progress, action, respectClaim, entities);
            if (paused[0] != null)
            {
                // Keep the previous cursor, so the original Builder can visit this same cell after a helper leaves.
                return new StructurePhasePlacementResult(paused[0], new BlockPlacementResult(
                  result.getBlockResult().getWorldPos(), BlockPlacementResult.Result.LIMIT_REACHED));
            }
            return result;
        }
        return original.call(placer, world, changes, progress, action, next, entities);
    }
}
