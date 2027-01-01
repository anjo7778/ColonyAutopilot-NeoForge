// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.ToolIncidents;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.requestsystem.requestable.IRequestable;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractBuilding.class)
abstract class ToolRequestObservationMixin
{
    @Inject(method = "createRequest(Lcom/minecolonies/api/colony/ICitizenData;Lcom/minecolonies/api/colony/requestsystem/requestable/IRequestable;Z)Lcom/minecolonies/api/colony/requestsystem/token/IToken;",
      at = @At("RETURN"))
    private void colonyautopilot$observeTool(final ICitizenData citizen, final IRequestable request,
      final boolean asynchronous, final CallbackInfoReturnable<IToken<?>> result)
    {
        if (request instanceof Tool && result.getReturnValue() != null) { ToolIncidents.requested(citizen); }
    }
}
