// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.CarpenterOutputReservations;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(value = EntityAIWorkDeliveryman.class, remap = false)
abstract class CarpenterOutputPickupMixin
{
    @WrapOperation(method = "pickupFromBuilding", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/entity/ai/workers/service/EntityAIWorkDeliveryman;workerRequiresItem(Lcom/minecolonies/api/colony/buildings/IBuilding;Lnet/minecraft/world/item/ItemStack;Ljava/util/List;)I"))
    private int colonyautopilot$preservePromisedCarpenterOutput(final IBuilding source, final ItemStack offered,
      final List<ItemStorage> retained, final Operation<Integer> original)
    {
        final int nativeAllowance = original.call(source, offered, retained);
        return CarpenterOutputReservations.pickupAllowance(source, offered, nativeAllowance);
    }
}
