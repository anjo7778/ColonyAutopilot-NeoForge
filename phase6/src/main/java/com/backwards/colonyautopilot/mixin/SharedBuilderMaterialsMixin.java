// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.SharedSchematicBuilders;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIStructureWithWorkOrder;
import com.minecolonies.core.entity.ai.workers.builder.EntityAIStructureBuilder;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AbstractEntityAIStructureWithWorkOrder.class, remap = false)
abstract class SharedBuilderMaterialsMixin
{
    @Shadow protected BlockPos requestProgress;

    @Inject(method = "requestMaterials", at = @At("HEAD"))
    private void colonyautopilot$planBeforeCounting(final CallbackInfoReturnable<Boolean> callback)
    {
        if (requestProgress == null && (Object) this instanceof EntityAIStructureBuilder builder)
        {
            final var placer = ((SharedSchematicBuilders.StructureAccess) (Object) this).colonyautopilot$structure();
            if (placer != null)
            {
                SharedSchematicBuilders.plan(builder.getWorker().getCitizenData(), placer.getB());
            }
        }
    }
}
