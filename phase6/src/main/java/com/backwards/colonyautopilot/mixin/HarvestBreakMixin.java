// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeFarmerDump;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.core.colony.CitizenData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keep the unspent portion of a native break while the short handoff runs. */
@Mixin(value = CitizenData.class, remap = false)
abstract class HarvestBreakMixin
{
    @WrapOperation(method = "update", at = @At(value = "FIELD",
      target = "Lcom/minecolonies/core/colony/CitizenData;leisureTime:I", opcode = 181, ordinal = 0), require = 1)
    private void colonyautopilot$preserveBreak(CitizenData person, int remaining, Operation<Void> original)
    {
        if (!NativeFarmerDump.preserveBreak(person)) { original.call(person, remaining); }
    }
}
