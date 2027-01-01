// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.ColonyJournal;
import com.minecolonies.api.research.ILocalResearch;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = BuildingUniversity.class, remap = false)
abstract class UniversityJournalMixin
{
    @Inject(method = "onSuccess", at = @At("RETURN"))
    private void colonyautopilot$recordNativeCompletion(final ILocalResearch research, final CallbackInfo callback)
    {
        ColonyJournal.nativeResearchCompleted(((BuildingUniversity) (Object) this).getColony(), research);
    }
}
