package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeDiningRations;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIUsesFurnace;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkCook;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import java.util.List;
import java.util.Set;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = EntityAIWorkCook.class, remap = false)
abstract class CookScarcityRationMixin extends AbstractEntityAIUsesFurnace<JobCook, BuildingCook> {
   @Unique
   private boolean colonyautopilot$directChecked;
   @Unique
   private int colonyautopilot$directRemaining = -1;
   @Unique
   private ICitizenData colonyautopilot$directDiner;
   @Unique
   private NativeDiningRations.Serving colonyautopilot$handout;
   @Unique
   private NativeDiningRations.Serving colonyautopilot$directServing;

   private CookScarcityRationMixin(JobCook job) {
      super(job);
   }

   @ModifyExpressionValue(method = "checkForImportantJobs", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/util/WorldUtil;getEntitiesWithinBuilding(Lnet/minecraft/world/level/Level;Ljava/lang/Class;Lcom/minecolonies/api/colony/buildings/IBuilding;Ljava/util/function/Predicate;)Ljava/util/List;",
      ordinal = 1), require = 1)
   private List<EntityCitizen> colonyautopilot$criticalDinersFirst(List<EntityCitizen> candidates) {
      return NativeDiningRations.prioritizeHungry((BuildingCook)this.building, this.worker, candidates);
   }

   @ModifyExpressionValue(method = "serveFoodToCitizen", at = @At(value = "INVOKE", target = "Ljava/lang/Math;ceil(D)D"), require = 1)
   private double colonyautopilot$shareNativePortion(double requested, @Local ICitizenData citizenData, @Local(ordinal = 0) int foodSlot) {
      if (Double.isFinite(requested) && !(requested <= 0.0) && foodSlot >= 0 && foodSlot < this.worker.getInventoryCitizen().getSlots()) {
         this.colonyautopilot$handout = NativeDiningRations.begin(
            (BuildingCook)this.building, this.worker, citizenData, this.worker.getInventoryCitizen().getStackInSlot(foodSlot), (int)requested, false
         );
         return this.colonyautopilot$handout == null ? requested : Math.min(requested, this.colonyautopilot$handout.amount());
      } else {
         return requested;
      }
   }

   @WrapMethod(method = "serveFoodToCitizen")
   private IAIState colonyautopilot$oneDirectFeedingBudget(Operation<IAIState> original) {
      boolean checked = this.colonyautopilot$directChecked;
      int remaining = this.colonyautopilot$directRemaining;
      ICitizenData diner = this.colonyautopilot$directDiner;
      NativeDiningRations.Serving handout = this.colonyautopilot$handout;
      NativeDiningRations.Serving directServing = this.colonyautopilot$directServing;
      this.colonyautopilot$directChecked = false;
      this.colonyautopilot$directRemaining = -1;
      this.colonyautopilot$directDiner = null;
      this.colonyautopilot$handout = null;
      this.colonyautopilot$directServing = null;

      try {
         IAIState result = (IAIState)original.call(new Object[0]);
         NativeDiningRations.finished(this.colonyautopilot$handout);
         NativeDiningRations.finished(this.colonyautopilot$directServing);
         return result;
      } finally {
         this.colonyautopilot$directChecked = checked;
         this.colonyautopilot$directRemaining = remaining;
         this.colonyautopilot$directDiner = diner;
         this.colonyautopilot$handout = handout;
         this.colonyautopilot$directServing = directServing;
      }
   }

   @WrapOperation(
      method = "serveFoodToCitizen",
      at = @At(
         value = "INVOKE",
         target = "Lcom/minecolonies/api/util/FoodUtils;getBestFoodForCitizen(Lcom/minecolonies/api/inventory/InventoryCitizen;Lcom/minecolonies/api/colony/ICitizenData;Ljava/util/Set;)I"
      ),
      require = 2
   )
   private int colonyautopilot$finishDirectRation(InventoryCitizen source, ICitizenData citizenData, Set<ItemStorage> menu, Operation<Integer> original) {
      if (citizenData.getInventory().hasSpace()) {
         return (Integer)original.call(new Object[]{source, citizenData, menu});
      }

      if (this.colonyautopilot$directChecked && this.colonyautopilot$directDiner == citizenData && this.colonyautopilot$directRemaining == 0) {
         return -1;
      }

      int slot = (Integer)original.call(new Object[]{source, citizenData, menu});
      if (!this.colonyautopilot$directChecked) {
         this.colonyautopilot$directChecked = true;
         this.colonyautopilot$directDiner = citizenData;
         if (slot >= 0 && slot < source.getSlots() && source == this.worker.getInventoryCitizen()) {
            this.colonyautopilot$directServing = NativeDiningRations.begin(
               (BuildingCook)this.building, this.worker, citizenData, source.getStackInSlot(slot), 10, true
            );
            this.colonyautopilot$directRemaining = this.colonyautopilot$directServing == null ? -1 : this.colonyautopilot$directServing.amount();
         }
      }

      return this.colonyautopilot$directRemaining == 0 ? -1 : slot;
   }

   @WrapOperation(
      method = "serveFoodToCitizen",
      at = @At(value = "INVOKE", target = "Lcom/minecolonies/api/inventory/InventoryCitizen;extractItem(IIZ)Lnet/minecraft/world/item/ItemStack;"),
      require = 1
   )
   private ItemStack colonyautopilot$chargeActualDirectDebit(InventoryCitizen source, int slot, int count, boolean simulate, Operation<ItemStack> original) {
      ItemStack result = (ItemStack)original.call(new Object[]{source, slot, count, simulate});
      if (!simulate && !result.isEmpty() && source == this.worker.getInventoryCitizen() && this.colonyautopilot$directRemaining >= 0) {
         this.colonyautopilot$directRemaining = Math.max(0, this.colonyautopilot$directRemaining - result.getCount());
      }

      return result;
   }
}
