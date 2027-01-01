// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.TrafficFeedback;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.pathfinding.navigation.MinecoloniesAdvancedPathNavigate;
import net.minecraft.world.entity.ai.control.MoveControl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MinecoloniesAdvancedPathNavigate.class)
public abstract class TrafficNavigationMixin
{
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/world/entity/ai/control/MoveControl;setWantedPosition(DDDD)V", ordinal = 1))
    private void colonyautopilot$staggerPassageEntry(final MoveControl move, final double x, final double y, final double z, final double speed,
      final Operation<Void> step)
    {
        final var nav = (MinecoloniesAdvancedPathNavigate) (Object) this;
        if (nav.getOurEntity() instanceof AbstractEntityCitizen citizen && TrafficFeedback.yield(citizen, nav, nav.getSafeDestination()))
        {
            step.call(move, citizen.getX(), citizen.getY(), citizen.getZ(), 0D);
        }
        else
        {
            step.call(move, x, y, z, speed);
        }
    }
}
