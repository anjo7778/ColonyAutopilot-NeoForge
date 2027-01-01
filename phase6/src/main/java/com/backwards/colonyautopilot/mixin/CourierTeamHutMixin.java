// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.CourierTeamStaffing;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.IDeliverymanRequestable;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingDeliveryman;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BuildingDeliveryman.class, remap = false)
abstract class CourierTeamHutMixin
{
    @Inject(method = "canEat", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$protectCrewDeliveries(final ItemStack item, final CallbackInfoReturnable<Boolean> result)
    {
        if (CourierTeamStaffing.delivering((BuildingDeliveryman) (Object) this, item))
        {
            result.setReturnValue(false);
        }
    }

    @WrapOperation(method = "canEat", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/colony/jobs/JobDeliveryman;getCurrentTask()Lcom/minecolonies/api/colony/requestsystem/request/IRequest;"))
    private IRequest<IDeliverymanRequestable> colonyautopilot$doNotClaimWorkWhileCheckingFood(
      final JobDeliveryman job, final Operation<IRequest<IDeliverymanRequestable>> original)
    {
        return null;
    }
}
