// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeHandcraftTeams;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIInteract;
import com.minecolonies.core.entity.ai.workers.crafting.AbstractEntityAICrafting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = AbstractEntityAICrafting.class, remap = false)
abstract class HandcraftStationMixin<J extends AbstractJobCrafter<?, J>, B extends AbstractBuilding>
  extends AbstractEntityAIInteract<J, B>
{
    private HandcraftStationMixin(final J job)
    {
        super(job);
    }

    @WrapOperation(method = "craft", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/entity/ai/workers/crafting/AbstractEntityAICrafting;walkToTaggedWorkPos()Z"))
    private boolean colonyautopilot$walkToOwnStation(final AbstractEntityAICrafting<?, ?> ai, final Operation<Boolean> original)
    {
        final var positions = NativeHandcraftTeams.workPosition(building, worker.getCitizenData());
        if (positions == null) { return original.call(ai); }
        return !positions.isEmpty() && walkToWorkPos(positions.getFirst());
    }
}
