// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.PublicWorks;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.colony.workorders.IWorkOrder;
import com.minecolonies.core.entity.ai.workers.util.ConstructionTapeHelper;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ConstructionTapeHelper.class)
abstract class WaterBridgeTapeMixin
{
    @WrapOperation(method = "placeConstructionTape(Lcom/minecolonies/api/colony/workorders/IWorkOrder;Lnet/minecraft/world/level/Level;Lcom/minecolonies/api/colony/IColony;)V",
      at = @At(value = "INVOKE", target = "Lcom/minecolonies/core/entity/ai/workers/util/ConstructionTapeHelper;placeConstructionTape(Lnet/minecraft/util/Tuple;Lcom/minecolonies/api/colony/IColony;)V"))
    private static void colonyautopilot$keepWaterUnderBridge(final net.minecraft.util.Tuple<net.minecraft.core.BlockPos, net.minecraft.core.BlockPos> corners,
      final IColony colony, final Operation<Void> place, final IWorkOrder order)
    {
        if (!(order instanceof IBuilderWorkOrder builderOrder) || !PublicWorks.waterBridgeOrder(builderOrder)
              && !PublicWorks.preparedCorridorOrder(builderOrder) && !PublicWorks.automaticConnectorOrder(builderOrder))
        {
            place.call(corners, colony);
        }
    }

    @WrapOperation(method = "removeConstructionTape(Lcom/minecolonies/api/colony/workorders/IWorkOrder;Lnet/minecraft/world/level/Level;)V",
      at = @At(value = "INVOKE", target = "Lcom/minecolonies/core/entity/ai/workers/util/ConstructionTapeHelper;removeConstructionTape(Lnet/minecraft/util/Tuple;Lnet/minecraft/world/level/Level;)V"))
    private static void colonyautopilot$preserveAdjacentTape(final net.minecraft.util.Tuple<net.minecraft.core.BlockPos, net.minecraft.core.BlockPos> corners,
      final Level level, final Operation<Void> remove, final IWorkOrder order)
    {
        if (!(order instanceof IBuilderWorkOrder builderOrder) || !PublicWorks.waterBridgeOrder(builderOrder)
              && !PublicWorks.preparedCorridorOrder(builderOrder) && !PublicWorks.automaticConnectorOrder(builderOrder))
        {
            remove.call(corners, level);
        }
    }
}
