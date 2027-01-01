// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.LogisticsPriority;
import com.backwards.colonyautopilot.AddonDeliveryRoute;
import com.backwards.colonyautopilot.ReservedWarehouseStock;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.requestsystem.location.ILocation;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.resolver.IRequestResolver;
import com.minecolonies.core.colony.requestsystem.resolvers.core.AbstractWarehouseRequestResolver;
import com.minecolonies.core.tileentities.TileEntityWareHouse;
import com.minecolonies.api.util.Tuple;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.Predicate;

@Mixin(AbstractWarehouseRequestResolver.class)
public abstract class WarehouseDeliveryPriorityMixin
{
    @Inject(method = "canResolveRequest", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$regionalWarehouse(final IRequestManager manager, final IRequest<?> request,
      final CallbackInfoReturnable<Boolean> result)
    {
        if (AddonDeliveryRoute.regional(request) && !AddonDeliveryRoute.warehouseAllowed(manager, request, ((IRequestResolver<?>) (Object) this).getLocation()))
        {
            result.setReturnValue(false);
        }
    }

    @WrapOperation(method = {"attemptResolveRequest", "getFollowupRequestForCompletion"},
      at = @At(value = "INVOKE", target = "Lcom/minecolonies/core/tileentities/TileEntityWareHouse;getMatchingItemStacksInWarehouse(Ljava/util/function/Predicate;)Ljava/util/List;"), require = 2)
    private List<Tuple<ItemStack, BlockPos>> colonyautopilot$regionalRacks(final TileEntityWareHouse warehouse,
      final Predicate<ItemStack> predicate, final Operation<List<Tuple<ItemStack, BlockPos>>> original,
      final IRequestManager manager, final IRequest<?> request)
    {
        return ReservedWarehouseStock.filterOperatingRemedies(manager, request,
          AddonDeliveryRoute.filterStock(request, original.call(warehouse, predicate)));
    }

    @WrapOperation(method = "getFollowupRequestForCompletion",
      at = @At(value = "NEW", target = "(Lcom/minecolonies/api/colony/requestsystem/location/ILocation;Lcom/minecolonies/api/colony/requestsystem/location/ILocation;Lnet/minecraft/world/item/ItemStack;I)Lcom/minecolonies/api/colony/requestsystem/requestable/deliveryman/Delivery;"),
      require = 0)
    private Delivery colonyautopilot$prioritize(final ILocation source, final ILocation destination, final ItemStack cargo,
      final int vanillaPriority, final Operation<Delivery> original, final IRequestManager manager, final IRequest<?> request)
    {
        return original.call(source, destination, cargo, LogisticsPriority.warehouseDelivery(manager, request, vanillaPriority));
    }

    @Inject(method = "canResolveRequest", at = @At("RETURN"), cancellable = true, require = 0)
    private void colonyautopilot$respectResearchFloor(final IRequestManager manager, final IRequest<?> request,
      final CallbackInfoReturnable<Boolean> result)
    {
        if (result.getReturnValueZ() && !AddonDeliveryRoute.regional(request)
              && !ReservedWarehouseStock.canResolve(manager, request, ((IRequestResolver<?>) (Object) this).getLocation()))
        {
            result.setReturnValue(false);
        }
    }
}
