// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.MetalSmelteryTeamStaffing;
import com.backwards.colonyautopilot.MetalSmelterySupplies;
import com.backwards.colonyautopilot.NativeMetalSmelteryTeams;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery;
import com.minecolonies.core.colony.jobs.AbstractJob;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAISkill;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIUsesFurnace;
import com.minecolonies.core.entity.ai.workers.crafting.EntityAIWorkSmelter;
import com.minecolonies.core.entity.pathfinding.navigation.EntityNavigationUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = AbstractEntityAIUsesFurnace.class, remap = false)
abstract class MetalSmelteryWorkerMixin<J extends AbstractJob<?, J>, B extends AbstractBuilding> extends AbstractEntityAISkill<J, B>
{
    @Shadow protected abstract boolean isSmeltable(ItemStack stack);
    @Shadow protected abstract void extractFromFurnace(FurnaceBlockEntity furnace);

    protected MetalSmelteryWorkerMixin(final J job)
    {
        super(job);
    }

    @Override
    protected boolean checkIfNeedsItem()
    {
        // An unrelated synchronous supply request must not strand this worker's
        // already-paid, completed batch. Native needs resume after collection.
        if ((Object)this instanceof EntityAIWorkSmelter && building instanceof BuildingSmeltery hut
          && NativeMetalSmelteryTeams.hasPaidOutput(hut, worker.getCitizenData())) { return false; }
        return super.checkIfNeedsItem();
    }

    @Inject(method = "startWorking", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$workOnlyOnPaidMetal(final CallbackInfoReturnable<IAIState> callback)
    {
        if ((Object) this instanceof EntityAIWorkSmelter && building instanceof BuildingSmeltery hut)
        {
            NativeMetalSmelteryTeams.reconcile(hut);
            final var citizen = worker.getCitizenData();
            if (MetalSmelteryTeamStaffing.assistant(hut, citizen))
            {
                final var target = NativeMetalSmelteryTeams.worksite(hut, citizen, this::isSmeltable);
                final boolean fetching = target == null && NativeMetalSmelteryTeams.awaitingSupply(hut, citizen);
                if (fetching)
                {
                    final var approach = MetalSmelterySupplies.approach(hut);
                    if (approach != null) { EntityNavigationUtils.walkToPosInBuilding(worker, approach, hut, 1); }
                }
                final boolean dumpInventory = target != null && walkToWorkPos(target)
                  && NativeMetalSmelteryTeams.advance(hut, citizen, target, this::isSmeltable, this::extractFromFurnace);
                setDelay(target == null && !fetching ? 100 : 20);
                callback.setReturnValue(dumpInventory ? AIWorkerState.INVENTORY_FULL : AIWorkerState.START_WORKING);
            }
        }
    }

    @WrapOperation(method = {"getPositionOfOvenToRetrieveFrom", "getPositionOfOvenToRetrieveFuelFrom", "startWorking",
      "accelerateFurnaces", "checkIfAbleToSmelt", "fillUpFurnace"},
      at = @At(value = "INVOKE", target = "Lcom/minecolonies/core/colony/buildings/modules/FurnaceUserModule;getFurnaces()Ljava/util/List;"), require = 7)
    private List<BlockPos> colonyautopilot$separateMetalFurnace(final FurnaceUserModule module, final Operation<List<BlockPos>> original)
    {
        final var furnaces = original.call(module);
        return (Object) this instanceof EntityAIWorkSmelter && building instanceof BuildingSmeltery hut
          ? NativeMetalSmelteryTeams.nativeFurnaces(hut, worker.getCitizenData(), furnaces) : furnaces;
    }

    @Inject(method = {"fillUpFurnace", "retrieveSmeltableFromFurnace", "retrieveUsedFuel"}, at = @At("HEAD"), cancellable = true, require = 3)
    private void colonyautopilot$checkRememberedFurnace(final CallbackInfoReturnable<IAIState> callback)
    {
        if ((Object) this instanceof EntityAIWorkSmelter && building instanceof BuildingSmeltery hut
              && !NativeMetalSmelteryTeams.nativeMayUse(hut, worker.getCitizenData(), walkTo))
        {
            walkTo = null;
            callback.setReturnValue(AIWorkerState.START_WORKING);
        }
    }
}
