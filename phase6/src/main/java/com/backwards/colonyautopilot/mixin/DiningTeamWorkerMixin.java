// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.DiningTeamStaffing;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIUsesFurnace;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkCook;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Queue;

@Mixin(value = EntityAIWorkCook.class, remap = false)
abstract class DiningTeamWorkerMixin extends AbstractEntityAIUsesFurnace<JobCook, BuildingCook>
{
    @Shadow @Final private Queue<AbstractEntityCitizen> citizenToServe;
    @Shadow protected abstract IAIState checkForImportantJobs();
    @Shadow private boolean shouldBeFed(final AbstractEntityCitizen target) { throw new AssertionError(); }
    @Shadow private boolean canEat(final ItemStack stack, final AbstractEntityCitizen target) { throw new AssertionError(); }

    private DiningTeamWorkerMixin(final JobCook job) { super(job); }

    @Inject(method = "startWorking", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$serveOnly(final CallbackInfoReturnable<IAIState> result)
    {
        final var cook = worker.getCitizenData();
        if (DiningTeamStaffing.assistant(building, cook))
        {
            setDelay(20);
            result.setReturnValue(DiningTeamStaffing.enabledSeat(building, cook) && walkToBuilding()
              ? checkForImportantJobs() : AIWorkerState.START_WORKING);
        }
    }

    @Inject(method = "shouldBeFed", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$ownDiner(final AbstractEntityCitizen diner, final CallbackInfoReturnable<Boolean> result)
    {
        if (!DiningTeamStaffing.serve(building, worker.getCitizenData(), diner.getCitizenData()))
        {
            result.setReturnValue(false);
        }
    }

    @Inject(method = "serveFoodToCitizen", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$revalidateDiner(final CallbackInfoReturnable<IAIState> result)
    {
        if (DiningTeamStaffing.managed(building))
        {
            citizenToServe.removeIf(diner -> !diner.isAlive() || !shouldBeFed(diner)
              || InventoryUtils.hasItemInItemHandler(diner.getInventoryCitizen(), stack -> canEat(stack, diner)));
            if (citizenToServe.isEmpty()) { result.setReturnValue(AIWorkerState.START_WORKING); }
        }
    }

    @Inject(method = "lambda$checkForImportantJobs$4", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$keepNativePlayerServingWithPrimary(final Player player, final CallbackInfoReturnable<Boolean> result)
    {
        if (DiningTeamStaffing.assistant(building, worker.getCitizenData())) { result.setReturnValue(false); }
    }

    @ModifyConstant(method = "checkForImportantJobs", constant = @Constant(intValue = 64), require = 2)
    private int colonyautopilot$useSmallServiceBatches(final int nativeCount)
    {
        return DiningTeamStaffing.teamCanOperate(building) ? Math.min(nativeCount, 4) : nativeCount;
    }

    @WrapOperation(method = "serveFoodToCitizen", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/util/InventoryUtils;transferXOfItemStackIntoNextFreeSlotInItemHandler(Lnet/neoforged/neoforge/items/IItemHandler;IILnet/neoforged/neoforge/items/IItemHandler;)Z"))
    private boolean colonyautopilot$recordPhysicallyTransferredMeals(final IItemHandler source, final int slot, final int requested,
      final IItemHandler destination, final Operation<Boolean> original)
    {
        final var meal = source.getStackInSlot(slot).copy();
        final boolean transferred = original.call(source, slot, requested, destination);
        if (transferred)
        {
            final var remaining = source.getStackInSlot(slot);
            final int retained = ItemStack.isSameItemSameComponents(remaining, meal) ? remaining.getCount() : 0;
            DiningTeamStaffing.observedServing(building, meal, meal.getCount() - retained);
        }
        return transferred;
    }

    @WrapOperation(method = "serveFoodToCitizen", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/inventory/InventoryCitizen;extractItem(IIZ)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack colonyautopilot$recordDirectMeal(final InventoryCitizen source, final int slot, final int count,
      final boolean simulate, final Operation<ItemStack> original)
    {
        final var portion = original.call(source, slot, count, simulate);
        if (!simulate) { DiningTeamStaffing.observedServing(building, portion, portion.getCount()); }
        return portion;
    }
}
