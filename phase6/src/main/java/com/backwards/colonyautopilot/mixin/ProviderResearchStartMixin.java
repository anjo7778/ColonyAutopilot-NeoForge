// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.ProviderResearch;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.research.IGlobalResearch;
import com.minecolonies.api.research.ILocalResearch;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.core.research.LocalResearchTree;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = LocalResearchTree.class, remap = false)
abstract class ProviderResearchStartMixin
{
    @Inject(method = "getResearchInProgress", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$releaseParkedSlots(final CallbackInfoReturnable<List<ILocalResearch>> callback)
    {
        final var tree = (LocalResearchTree) (Object) this;
        final var active = callback.getReturnValue();
        if (active.stream().anyMatch(study -> ProviderResearch.parked(tree, study)))
        {
            callback.setReturnValue(active.stream().filter(study -> !ProviderResearch.parked(tree, study)).toList());
        }
    }

    @Inject(method = "attemptBeginResearch", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$checkProviderGrant(final Player player, final IColony colony, final BuildingUniversity university,
      final IGlobalResearch research, final CallbackInfo callback)
    {
        if (!ProviderResearch.permitsNativeStart(colony, player, university, (LocalResearchTree) (Object) this, research))
        {
            callback.cancel();
        }
    }
}
