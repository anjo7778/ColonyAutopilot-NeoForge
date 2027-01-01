// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.ColonyJournal;
import com.backwards.colonyautopilot.MetalSmelterySupplies;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingDeliveryman;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIInteract;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.entity.pathfinding.navigation.EntityNavigationUtils;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Predicate;

@Mixin(value = EntityAIWorkDeliveryman.class, remap = false)
abstract class MetalSmelteryCourierMixin extends AbstractEntityAIInteract<JobDeliveryman, BuildingDeliveryman>
{
    protected MetalSmelteryCourierMixin(final JobDeliveryman job) { super(job); }

    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "pickupFromBuilding")
    private boolean colonyautopilot$observeFarmCargo(IBuilding source, Operation<Boolean> original)
    {
        return com.backwards.colonyautopilot.NativeFarmerDump.observePickup(job, source, () -> original.call(source));
    }

    @WrapOperation(method = "deliver", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/entity/ai/workers/service/EntityAIWorkDeliveryman;walkToBuilding(Lcom/minecolonies/api/colony/buildings/IBuilding;)Z"))
    private boolean colonyautopilot$waitWithMetalSupply(final EntityAIWorkDeliveryman courier, final IBuilding target, final Operation<Boolean> original)
    {
        if (!original.call(courier, target)) { return false; }
        if (!(target instanceof BuildingSmeltery hut) || !MetalSmelterySupplies.waitForHandoff(job)) { return true; }
        final var approach = MetalSmelterySupplies.approach(hut);
        if (approach != null) { EntityNavigationUtils.walkToPosInBuilding(worker, approach, hut, 1); }
        return false;
    }

    @Inject(method = {"prepareDelivery", "deliver"}, at = @At("HEAD"), cancellable = true, require = 2)
    private void colonyautopilot$returnExpiredMetalSupply(final CallbackInfoReturnable<IAIState> result)
    {
        if (MetalSmelterySupplies.returnToWarehouse(job))
        {
            result.setReturnValue(AIWorkerState.DUMPING);
        }
    }

    @WrapOperation(method = "deliver", at = @At(value = "INVOKE", ordinal = 0,
      target = "Lcom/minecolonies/api/util/InventoryUtils;forceItemStackToItemHandler(Lnet/neoforged/neoforge/items/IItemHandler;Lnet/minecraft/world/item/ItemStack;Ljava/util/function/Predicate;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack colonyautopilot$handoffMetalSupply(final IItemHandler target, final ItemStack cargo,
      final Predicate<ItemStack> replaceable, final Operation<ItemStack> original)
    {
        final int before = cargo.getCount();
        final ItemStack accepted = MetalSmelterySupplies.acceptHandoff(job, cargo);
        final ItemStack remainder = accepted == cargo
          ? com.backwards.colonyautopilot.EarlyCitizenCare.depositing(job, () -> original.call(target, cargo, replaceable)) : accepted;
        ColonyJournal.nativeCourierCargoAccepted(building, before - remainder.getCount());
        return remainder;
    }
}
