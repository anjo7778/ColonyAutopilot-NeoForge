// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.SharedSchematicBuilders;
import com.minecolonies.core.colony.buildings.AbstractBuildingStructureBuilder;
import com.minecolonies.core.colony.buildings.utils.BuilderBucket;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(value = AbstractBuildingStructureBuilder.class, remap = false)
abstract class SharedBuilderBucketsMixin
{
    @ModifyVariable(method = "checkOrRequestBucket", at = @At("HEAD"), argsOnly = true)
    private BuilderBucket colonyautopilot$excludePhysicallyReservedStock(final BuilderBucket bucket)
    {
        return (Object) this instanceof BuildingBuilder lead ? SharedSchematicBuilders.unreserved(lead, bucket) : bucket;
    }
}
