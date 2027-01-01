// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.EmergencyDirector;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.colonyEvents.IColonyEntitySpawnEvent;
import com.minecolonies.api.colony.colonyEvents.IColonyEvent;
import com.minecolonies.api.colony.colonyEvents.IColonyRaidEvent;
import com.minecolonies.core.colony.managers.EventManager;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EventManager.class)
abstract class EventManagerRaidMixin
{
    @Shadow
    @Final
    private IColony colony;

    @WrapOperation(method = "onColonyTick", at = {
        @At(value = "INVOKE", target = "Lcom/minecolonies/api/colony/colonyEvents/IColonyEvent;onStart()V"),
        @At(value = "INVOKE", target = "Lcom/minecolonies/api/colony/colonyEvents/IColonyEvent;onUpdate()V")
    }, require = 2)
    private void colonyautopilot$observeNativeRaidTick(final IColonyEvent event, final Operation<Void> original)
    {
        colonyautopilot$observeRaidTransition(event, () -> original.call(event));
    }

    @WrapOperation(method = "onNightFall",
      at = @At(value = "INVOKE", target = "Lcom/minecolonies/api/colony/colonyEvents/IColonyEvent;onNightFall()V"))
    private void colonyautopilot$observeNativeRaidNightfall(final IColonyEvent event, final Operation<Void> original)
    {
        colonyautopilot$observeRaidTransition(event, () -> original.call(event));
    }

    @WrapOperation(method = "onEntityDeath", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/colony/colonyEvents/IColonyEntitySpawnEvent;onEntityDeath(Lnet/minecraft/world/entity/LivingEntity;)V"))
    private void colonyautopilot$observeNativeRaidDeath(final IColonyEntitySpawnEvent event, final LivingEntity entity,
      final Operation<Void> original)
    {
        // The last Barbarian raider's death changes the event to DONE before the next colony update.
        colonyautopilot$observeRaidTransition(event, () -> original.call(event, entity));
    }

    @Unique
    private void colonyautopilot$observeRaidTransition(final IColonyEvent event, final Runnable dispatch)
    {
        if (event instanceof IColonyRaidEvent raid)
        {
            final boolean activeBefore = raid.isRaidActive();
            dispatch.run();
            if (activeBefore != raid.isRaidActive())
            {
                EmergencyDirector.raidChanged(colony);
            }
            return;
        }
        dispatch.run();
    }
}
