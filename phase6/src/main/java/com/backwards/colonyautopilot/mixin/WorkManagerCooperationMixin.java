// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeConstructionTeams;
import com.backwards.colonyautopilot.SpatialCommitments;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.IServerWorkOrder;
import com.minecolonies.api.colony.workorders.IWorkManager;
import com.minecolonies.api.colony.workorders.IWorkOrder;
import com.minecolonies.core.colony.workorders.WorkManager;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Tuple;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

@Mixin(WorkManager.class)
abstract class WorkManagerCooperationMixin
{
    @WrapOperation(method = "addWorkOrder", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/colony/workorders/IServerWorkOrder;onAdded(Lcom/minecolonies/api/colony/IColony;Z)V"))
    private void colonyautopilot$retireReusedUpgradeRoutes(final IServerWorkOrder order, final IColony colony, final boolean loading,
      final Operation<Void> original)
    {
        if (!loading && order instanceof WorkOrderBuilding buildingOrder)
        {
            SpatialCommitments.nativeOrderAdded(colony, buildingOrder);
        }
        original.call(order, colony, loading);
    }

    @Inject(method = "onColonyTick", at = @At("TAIL"))
    private void colonyautopilot$retireRemovedUpgrades(final IColony colony, final CallbackInfo callback)
    {
        SpatialCommitments.reconcileNativeOrders(colony);
    }

    @WrapOperation(method = "isWorkOrderWithinColony", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/util/ColonyUtils;calculateCorners(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/Level;Lcom/ldtteam/structurize/blueprints/v1/Blueprint;Lcom/ldtteam/structurize/api/RotationMirror;)Lnet/minecraft/util/Tuple;"))
    private Tuple<BlockPos, BlockPos> colonyautopilot$captureSubmittedFootprint(final BlockPos position, final Level level,
      final Blueprint blueprint, final RotationMirror rotation, final Operation<Tuple<BlockPos, BlockPos>> original, final IWorkOrder order)
    {
        final Tuple<BlockPos, BlockPos> corners = original.call(position, level, blueprint, rotation);
        if (blueprint != null && order instanceof NativeConstructionTeams.Worksite site)
        {
            site.colonyautopilot$rememberBounds(new AABB(Vec3.atBottomCenterOf(corners.getA()), Vec3.atBottomCenterOf(corners.getB())));
        }
        return corners;
    }

    @Inject(method = "tryAssignWorkOrder", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$separateAutomaticWorksites(final IServerWorkOrder order, final Predicate<IBuilding> canBuild,
      final CallbackInfo callback)
    {
        if (NativeConstructionTeams.shouldWait((IWorkManager) (Object) this, order))
        {
            callback.cancel();
        }
    }

    @WrapOperation(method = "tryAssignWorkOrder", at = @At(value = "INVOKE", target = "Ljava/util/Map;values()Ljava/util/Collection;"))
    private Collection<IBuilding> colonyautopilot$preferQualifiedLead(final Map<?, IBuilding> buildings,
      final Operation<Collection<IBuilding>> original, final IServerWorkOrder order)
    {
        return NativeConstructionTeams.preferQualifiedLead((IWorkManager) (Object) this, order, original.call(buildings));
    }

    @WrapOperation(method = "onColonyTick", at = @At(value = "INVOKE", target = "Ljava/util/List;sort(Ljava/util/Comparator;)V"))
    private void colonyautopilot$preferEssentialRepairs(final List<IServerWorkOrder> orders,
      final Comparator<? super IServerWorkOrder> comparator, final Operation<Void> original, final IColony colony)
    {
        original.call(orders, NativeConstructionTeams.preferEssentialRepairs(colony, orders, comparator));
    }
}
