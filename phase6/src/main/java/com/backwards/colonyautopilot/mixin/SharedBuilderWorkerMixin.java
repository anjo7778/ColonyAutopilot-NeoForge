// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.BuilderCrewPolicy;
import com.backwards.colonyautopilot.NativeBuilderPlacement;
import com.backwards.colonyautopilot.CooperativePathBudget;
import com.backwards.colonyautopilot.SharedSchematicBuilders;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.entity.ai.workers.builder.EntityAIStructureBuilder;
import com.minecolonies.core.entity.pathfinding.navigation.MinecoloniesAdvancedPathNavigate;
import com.minecolonies.core.entity.pathfinding.pathresults.PathResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = EntityAIStructureBuilder.class, remap = false)
public abstract class SharedBuilderWorkerMixin implements SharedSchematicBuilders.Worker
{
    @Unique private BlockPos colonyautopilot$walkTarget;
    @Unique private long colonyautopilot$nextPath;
    @Unique private PathResult<?> colonyautopilot$sharedPath;

    @Inject(method = "canGoIdle", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$sharedWorkKeepsNativeWorkState(final CallbackInfoReturnable<Boolean> callback)
    {
        final var citizen = citizen();
        if (SharedSchematicBuilders.hasHelperAssignment(citizen))
        {
            callback.setReturnValue(false);
        }
        else if (!BuilderCrewPolicy.isForeman(citizen)) { callback.setReturnValue(true); }
    }

    @Inject(method = "checkForWorkOrder", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$foremanOwnsNativeOrder(final CallbackInfoReturnable<Boolean> callback)
    {
        if (!BuilderCrewPolicy.isForeman(citizen())) { callback.setReturnValue(false); }
    }

    @Inject(method = "startWorkingAtOwnBuilding", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$assistAtSharedSite(final CallbackInfoReturnable<IAIState> callback)
    {
        if (SharedSchematicBuilders.tickHelper(this))
        {
            callback.setReturnValue(AIWorkerState.START_WORKING);
            return;
        }
        final var navigation = colonyautopilot$builder().getWorker().getNavigation();
        if (colonyautopilot$sharedPath != null && navigation.getPathResult() == colonyautopilot$sharedPath)
        {
            navigation.stop();
        }
        colonyautopilot$sharedPath = null;
        colonyautopilot$walkTarget = null;
        if (!BuilderCrewPolicy.isForeman(citizen())) { callback.setReturnValue(AIWorkerState.IDLE); }
    }

    @Override
    public ICitizenData citizen()
    {
        return colonyautopilot$builder().getWorker().getCitizenData();
    }

    @Override
    public boolean walk(final BlockPos pos)
    {
        final var citizen = colonyautopilot$builder().getWorker();
        if (!citizen.level().hasChunkAt(pos))
        {
            return false;
        }
        if (NativeBuilderPlacement.canReach(citizen, pos))
        {
            return true;
        }
        if (citizen.getNavigation() instanceof MinecoloniesAdvancedPathNavigate navigation)
        {
            final long now = citizen.level().getGameTime();
            if (now >= colonyautopilot$nextPath && (!pos.equals(colonyautopilot$walkTarget) || navigation.isDone()))
            {
                final var colony = citizen.getCitizenData().getColony();
                if (!CooperativePathBudget.allow(colony))
                {
                    return false;
                }
                colonyautopilot$walkTarget = pos.immutable();
                colonyautopilot$nextPath = now + CooperativePathBudget.retryInterval(colony);
                BlockPos stance = null;
                double distance = Double.MAX_VALUE;
                final var level = citizen.level();
                for (final Direction side : Direction.Plane.HORIZONTAL)
                {
                    for (int dy = 0; dy >= -1; dy--)
                    {
                        final BlockPos candidate = pos.relative(side, 2).offset(0, dy, 0);
                        if (!level.hasChunkAt(candidate) || !level.getBlockState(candidate).isAir()
                              || !level.getBlockState(candidate.above()).isAir()
                              || !level.getBlockState(candidate.below()).isFaceSturdy(level, candidate.below(), Direction.UP))
                        {
                            continue;
                        }
                        final double score = candidate.distToCenterSqr(citizen.getX(), citizen.getY(), citizen.getZ());
                        final Vec3 eyes = Vec3.atBottomCenterOf(candidate).add(0, citizen.getEyeHeight(), 0);
                        if (score < distance && level.clip(new ClipContext(eyes, Vec3.atCenterOf(pos), ClipContext.Block.COLLIDER,
                              ClipContext.Fluid.NONE, citizen)).getType() == HitResult.Type.MISS)
                        {
                            stance = candidate;
                            distance = score;
                        }
                    }
                }
                if (stance != null)
                {
                    navigation.walkTo(stance, 1);
                    colonyautopilot$sharedPath = navigation.getPathResult();
                }
            }
        }
        return false;
    }

    @Override
    public boolean place(final BlockPos pos, final BlockState expected, final Blueprint rotated, final BlockPos anchor)
    {
        return NativeBuilderPlacement.place(colonyautopilot$builder().getWorker(), pos, expected, rotated, anchor);
    }

    public boolean collect(final ItemStack material)
    {
        final ICitizenData citizen = citizen();
        if (InventoryUtils.hasItemInItemHandler(citizen.getInventory(), stack -> ItemStack.isSameItemSameComponents(stack, material)))
        {
            return true;
        }
        if (!(citizen.getWorkBuilding() instanceof BuildingBuilder hut) || (hut.hasWorkOrder() && !SharedSchematicBuilders.hasHelperAssignment(citizen))
              || hut.getTileEntity() == null
              || !walk(hut.getID().above()))
        {
            return false;
        }
        return InventoryUtils.transferXOfFirstSlotInProviderWithIntoNextFreeSlotInItemHandler(hut.getTileEntity(),
          stack -> ItemStack.isSameItemSameComponents(stack, material), 1, citizen.getInventory());
    }

    @Unique
    private EntityAIStructureBuilder colonyautopilot$builder()
    {
        return (EntityAIStructureBuilder) (Object) this;
    }
}
