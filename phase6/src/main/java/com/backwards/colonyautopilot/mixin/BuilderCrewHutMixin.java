// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.BuilderCrewPolicy;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BuildingBuilder.class, remap = false)
abstract class BuilderCrewHutMixin implements BuilderCrewPolicy.LeadershipAccess
{
    @Unique private static final String CREW = "colonyautopilot:builder_crew";
    @Unique private final BuilderCrewPolicy.Leadership colonyautopilot$leadership = new BuilderCrewPolicy.Leadership();

    @Override
    public BuilderCrewPolicy.Leadership colonyautopilot$crewLeadership()
    {
        return colonyautopilot$leadership;
    }

    @Inject(method = "deserializeNBT(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/CompoundTag;)V", at = @At("HEAD"))
    private void colonyautopilot$readCrew(final HolderLookup.Provider registries, final CompoundTag hut, final CallbackInfo result)
    {
        colonyautopilot$leadership.read(hut.getCompound(CREW));
    }

    @Inject(method = "serializeNBT(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;", at = @At("RETURN"))
    private void colonyautopilot$writeCrew(final HolderLookup.Provider registries, final CallbackInfoReturnable<CompoundTag> result)
    {
        final CompoundTag data = colonyautopilot$leadership.save();
        if (!data.isEmpty()) { result.getReturnValue().put(CREW, data); }
    }
}
