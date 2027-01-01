// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.StrategicGovernor;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.core.network.messages.server.colony.WorkOrderChangeMessage;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = WorkOrderChangeMessage.class, remap = false)
abstract class StrategicWorkOrderCancellationMixin
{
    @Shadow @Final private int workOrderId;

    @Inject(method = "onExecute", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/colony/workorders/IWorkManager;removeWorkOrder(I)V", shift = At.Shift.AFTER))
    private void colonyautopilot$recordPlayerCancellation(final IPayloadContext context, final ServerPlayer player,
      final IColony colony, final CallbackInfo callback)
    {
        StrategicGovernor.nativeOrderCancelled(colony, workOrderId);
    }
}
