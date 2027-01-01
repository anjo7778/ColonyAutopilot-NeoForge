package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeDiningRations;
import com.backwards.colonyautopilot.CourierMealCustody;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask.EatingState;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = EntityAIEatTask.class, remap = false)
abstract class RestaurantScarcityRationMixin {
   @Shadow
   @Final
   private EntityCitizen citizen;
   @Unique
   private NativeDiningRations.Serving colonyautopilot$withdrawal;

   @Unique private CourierMealCustody.Debit colonyautopilot$mealDebit;

   @WrapMethod(method = "getFoodYourself")
   private EatingState colonyautopilot$observePaidWithdrawal(Operation<EatingState> original) {
      NativeDiningRations.Serving previous = this.colonyautopilot$withdrawal;
      this.colonyautopilot$withdrawal = null;
      var previousDebit = this.colonyautopilot$mealDebit;
      this.colonyautopilot$mealDebit = null;
      try {
         EatingState result = CourierMealCustody.restaurant(this.citizen, () -> original.call(new Object[0]));
         if (this.colonyautopilot$mealDebit != null) { this.colonyautopilot$mealDebit.finish(); }
         NativeDiningRations.finished(this.colonyautopilot$withdrawal);
         return result;
      } finally {
         this.colonyautopilot$mealDebit = previousDebit;
         this.colonyautopilot$withdrawal = previous;
      }
   }

   @ModifyExpressionValue(method = "getFoodYourself", at = @At(value = "INVOKE", target = "Ljava/lang/Math;ceil(D)D"), require = 1)
   private double colonyautopilot$shareNativeWithdrawal(double requested, @Local IBuilding cookBuilding, @Local ItemStorage storageToGet) {
      if (Double.isFinite(requested) && !(requested <= 0.0) && cookBuilding instanceof BuildingCook restaurant) {
         // An empty courier can resume carrying food for everyone after
         // one native meal. Never take a travel supply from a low kitchen.
         this.colonyautopilot$mealDebit = CourierMealCustody.beforeMeal(this.citizen, restaurant, storageToGet.getItemStack());
         if (this.colonyautopilot$mealDebit != null || NativeDiningRations.singleCourierMeal(this.citizen, restaurant.getID())
               || NativeDiningRations.criticalFarmer(this.citizen, restaurant.getID())) {
            requested = Math.min(requested, 1.0);
         }
         this.colonyautopilot$withdrawal = NativeDiningRations.begin(
            restaurant, null, this.citizen.getCitizenData(), storageToGet.getItemStack(), (int)requested, false
         );
         return this.colonyautopilot$withdrawal == null ? requested : Math.min(requested, this.colonyautopilot$withdrawal.amount());
      } else {
         return requested;
      }
   }
}
