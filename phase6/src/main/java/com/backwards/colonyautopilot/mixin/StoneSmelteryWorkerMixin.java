// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.KitchenCrew;
import com.backwards.colonyautopilot.NativeStoneSmelteryTeams;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingKitchen;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingStoneSmeltery;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import com.minecolonies.core.entity.ai.workers.crafting.AbstractEntityAICrafting;
import com.minecolonies.core.entity.ai.workers.crafting.AbstractEntityAIRequestSmelter;
import com.minecolonies.core.entity.ai.workers.crafting.EntityAIWorkChef;
import com.minecolonies.core.entity.ai.workers.crafting.EntityAIWorkStoneSmeltery;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = AbstractEntityAIRequestSmelter.class, remap = false)
abstract class StoneSmelteryWorkerMixin<J extends AbstractJobCrafter<?, J>, B extends AbstractBuilding>
  extends AbstractEntityAICrafting<J, B>
{
    @Shadow private BlockPos furnacePos;

    private StoneSmelteryWorkerMixin(final J job)
    {
        super(job);
    }

    @WrapOperation(method = {"checkFurnaceFuel", "accelerateFurnaces", "getExtendedCount", "executeCraftingAction",
      "getEmptyFurnaceWithFuel", "getFurnaceWithoutFuel", "getFurnaceToRetrieveOutputFrom",
      "getFurnaceToRetrieveUnrelatedInputFrom", "areFurnacesLoaded", "countOfBurningFurnaces", "getMaxUsableFurnaces"},
      at = @At(value = "INVOKE", target = "Lcom/minecolonies/core/colony/buildings/modules/FurnaceUserModule;getFurnaces()Ljava/util/List;"), require = 11)
    private List<BlockPos> colonyautopilot$ownNativeFurnaces(final FurnaceUserModule module, final Operation<List<BlockPos>> original)
    {
        if (colonyautopilot$kitchenAssistant()) { return List.of(); }
        final List<BlockPos> furnaces = original.call(module);
        return (Object) this instanceof EntityAIWorkStoneSmeltery && building instanceof BuildingStoneSmeltery hut
          ? NativeStoneSmelteryTeams.furnaces(hut, worker.getCitizenData(), furnaces) : furnaces;
    }

    @Inject(method = {"addFuelToFurnace", "retrieveProductFromFurnace", "retrieveUnrelatedProductFromFurnace", "fillUpFurnace"},
      at = @At("HEAD"), cancellable = true, require = 4)
    private void colonyautopilot$validateRememberedFurnace(final CallbackInfoReturnable<IAIState> callback)
    {
        if (colonyautopilot$kitchenAssistant() || furnacePos != null
              && (Object) this instanceof EntityAIWorkStoneSmeltery && building instanceof BuildingStoneSmeltery hut
              && !NativeStoneSmelteryTeams.mayUse(hut, worker.getCitizenData(), furnacePos))
        {
            furnacePos = null;
            callback.setReturnValue(AIWorkerState.START_WORKING);
        }
    }

    @Inject(method = "checkFurnaceFuel", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$onlyPrimaryRequestsKitchenFuel(final CallbackInfoReturnable<Boolean> callback)
    {
        if (colonyautopilot$kitchenAssistant()) { callback.setReturnValue(false); }
    }

    @Inject(method = "executeCraftingAction", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$keepKitchenAssistantOnHandcrafts(final int toolSlot, final CallbackInfoReturnable<IAIState> callback)
    {
        if (colonyautopilot$kitchenAssistant() && currentRecipeStorage != null && currentRecipeStorage.getIntermediate() != Blocks.AIR)
        {
            callback.setReturnValue(AIWorkerState.START_WORKING);
        }
    }

    @Unique
    private boolean colonyautopilot$kitchenAssistant()
    {
        return (Object) this instanceof EntityAIWorkChef && building instanceof BuildingKitchen hut && KitchenCrew.assistant(hut, worker.getCitizenData());
    }
}
