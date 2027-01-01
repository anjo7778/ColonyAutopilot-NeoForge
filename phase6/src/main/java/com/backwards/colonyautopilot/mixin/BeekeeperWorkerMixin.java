// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeApiaryTeams;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBeekeeper;
import com.minecolonies.core.colony.jobs.JobBeekeeper;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIInteract;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkBeekeeper;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Set;

@Mixin(value = EntityAIWorkBeekeeper.class, remap = false)
abstract class BeekeeperWorkerMixin extends AbstractEntityAIInteract<JobBeekeeper, BuildingBeekeeper>
{
    private BeekeeperWorkerMixin(final JobBeekeeper job)
    {
        super(job);
    }

    @WrapOperation(method = "getHiveToHarvest", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/colony/buildings/workerbuildings/BuildingBeekeeper;getHives()Ljava/util/Set;"))
    private Set<BlockPos> colonyautopilot$selectOwnedHive(final BuildingBeekeeper hut, final Operation<Set<BlockPos>> original)
    {
        final Set<BlockPos> registered = original.call(hut);
        return ((Object) this).getClass() == EntityAIWorkBeekeeper.class
          ? NativeApiaryTeams.harvestHives(hut, worker.getCitizenData(), registered) : registered;
    }
}
