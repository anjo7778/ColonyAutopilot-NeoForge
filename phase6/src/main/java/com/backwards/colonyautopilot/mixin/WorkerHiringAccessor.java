// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(WorkerBuildingModule.class)
public interface WorkerHiringAccessor
{
    @Accessor("researchRequirement")
    ResourceLocation colonyautopilot$getResearchRequirement();
}
