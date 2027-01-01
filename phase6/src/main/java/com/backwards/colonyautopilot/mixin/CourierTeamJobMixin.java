// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.CourierMealCustody;
import com.backwards.colonyautopilot.CourierTeamStaffing;
import com.backwards.colonyautopilot.MetalSmelterySupplies;
import com.minecolonies.api.colony.requestsystem.data.IRequestSystemDeliveryManJobDataStore;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.IDeliverymanRequestable;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = JobDeliveryman.class, remap = false)
abstract class CourierTeamJobMixin implements CourierMealCustody.NativeJob
{
    @Shadow private int ongoingDeliveries;
    @Shadow private IRequestSystemDeliveryManJobDataStore getDataStore() { throw new AssertionError(); }

    // MineColonies can drop a task from the queue while the worker is ill
    // before clearing ongoing deliveries. Retain only the original obligation.
    // A missing receipt (including after reload) grants no spending authority.
    @Unique private final java.util.Map<IToken<?>, ItemStack> colonyautopilot$parcels = new java.util.HashMap<>();

    @Inject(method = "addConcurrentDelivery", at = @At("RETURN"))
    private void colonyautopilot$recordParcel(IToken<?> token, CallbackInfo callback) {
        var job = (JobDeliveryman)(Object)this;
        if (token == null || colonyautopilot$parcels.size() >= 64 || !job.getTaskQueue().contains(token)) { return; }
        var order = job.getCitizen().getColony().getRequestManager().getRequestForToken(token);
        if (order != null && order.getId().equals(token) && order.getState() == RequestState.IN_PROGRESS
              && order.getRequest() instanceof Delivery delivery && !delivery.getStack().isEmpty()) {
            colonyautopilot$parcels.putIfAbsent(token, delivery.getStack().copy());
        }
    }

    @Inject(method = "removeConcurrentDelivery", at = @At("RETURN"))
    private void colonyautopilot$releaseParcel(IToken<?> token, CallbackInfo callback) {
        colonyautopilot$parcels.remove(token);
    }

    @Override
    public ItemStack colonyautopilot$observedParcel(IToken<?> token) {
        return colonyautopilot$parcels.getOrDefault(token, ItemStack.EMPTY).copy();
    }

    @Override
    public CourierMealCustody.NativeState colonyautopilot$mealCustody()
    {
        return new CourierMealCustody.NativeState(List.copyOf(getDataStore().getOngoingDeliveries()), ongoingDeliveries);
    }

    @Inject(method = "getRequestPriority", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$harvestPriority(com.minecolonies.api.colony.requestsystem.token.IToken<?> token,
      IRequest<?> request, List<com.minecolonies.api.colony.requestsystem.token.IToken<?>> candidates, CallbackInfoReturnable<Integer> result)
    {
        if (request == null || !token.equals(request.getId()) || candidates.size() > 512) { return; }
        int score = result.getReturnValueI();
        int priority = com.backwards.colonyautopilot.NativeFarmerDump.harvestPriority((JobDeliveryman) (Object) this, request, score);
        if (score != priority) { result.setReturnValue(priority); }
    }

    @Inject(method = "getCurrentTask", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$holdExtraCourier(final CallbackInfoReturnable<IRequest<IDeliverymanRequestable>> result)
    {
        final var job = (JobDeliveryman) (Object) this;
        if (CourierTeamStaffing.waitForNewDeliveries(job.getCitizen()) && job.getTaskQueue().isEmpty())
        {
            result.setReturnValue(null);
        }
    }

    @Inject(method = "getTaskListWithSameDestination", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$separateSmelteryFeed(final IRequest<? extends Delivery> first,
      final CallbackInfoReturnable<List<IRequest<? extends Delivery>>> result)
    {
        final var routes = result.getReturnValue();
        final var filtered = MetalSmelterySupplies.separateFeed((JobDeliveryman) (Object) this, first, routes);
        if (!routes.equals(filtered)) { result.setReturnValue(filtered); }
    }
}
