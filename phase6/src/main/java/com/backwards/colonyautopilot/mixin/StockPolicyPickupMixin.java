// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.StockPolicyPickup;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingDeliveryman;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIInteract;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = EntityAIWorkDeliveryman.class, remap = false)
abstract class StockPolicyPickupMixin extends AbstractEntityAIInteract<JobDeliveryman, BuildingDeliveryman>
{
    protected StockPolicyPickupMixin(final JobDeliveryman job) { super(job); }

    @WrapOperation(method = "pickupFromBuilding", at = @At(value = "INVOKE",
      target = "Lnet/neoforged/neoforge/items/IItemHandler;extractItem(IIZ)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack colonyautopilot$chargeActualPolicyPickup(final IItemHandler inventory, final int slot,
      final int amount, final boolean simulate, final Operation<ItemStack> original, @Local(argsOnly = true) final IBuilding source)
    {
        // Native workerRequiresItem (including its keep/reservation hooks) has
        // already bounded amount. Recheck policy authority once at extraction.
        final int allowed = StockPolicyPickup.allowance(job, source, inventory.getStackInSlot(slot), amount);
        if (allowed <= 0) { return ItemStack.EMPTY; }
        final var result = original.call(inventory, slot, allowed, simulate);
        StockPolicyPickup.extracted(job, source, result, simulate);
        return result;
    }
}
