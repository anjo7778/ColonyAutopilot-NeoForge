package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeCookMealHandoff;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask.EatingState;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = EntityAIEatTask.class, remap = false)
abstract class CookEmptyMealHandoffMixin {
   @Shadow
   @Final
   private EntityCitizen citizen;

   @Inject(method = {"goToRestaurant", "goToEatingPlace", "waitForFood", "getFoodYourself"}, at = @At("HEAD"), require = 4)
   private void colonyautopilot$offerSurplusAtKitchen(CallbackInfoReturnable<EatingState> callback) {
      com.backwards.colonyautopilot.NativeDiningRations.offerHarvest(this.citizen);
   }

   @Shadow private int waitingTicks;
   @Shadow private int timeOutWalking;
   @Shadow private net.minecraft.core.BlockPos restaurantPos;
   @Shadow private boolean hasFood() { throw new AssertionError(); }

   // A courier with neither cargo nor a meal can otherwise wait at a chair
   // through the entire shift. Use the existing native walk, withdrawal,
   // ration and eating sequence. Never finish a meal in this hook.
   @Inject(method = "goToEatingPlace", at = @At("HEAD"), cancellable = true, require = 1)
   private void colonyautopilot$criticalQueue(CallbackInfoReturnable<EatingState> callback) {
      if ((waitingTicks >= 12 || timeOutWalking >= 120)
            && (com.backwards.colonyautopilot.NativeDiningRations.criticalCourier(citizen, restaurantPos)
               || com.backwards.colonyautopilot.NativeDiningRations.criticalFarmer(citizen, restaurantPos))
            && !hasFood()) {
         waitingTicks = 0;
         timeOutWalking = 0;
         callback.setReturnValue(EatingState.GET_FOOD_YOURSELF);
      }
   }

   @Inject(method = "goToHut", at = @At("RETURN"), require = 1)
   private void colonyautopilot$observeEmptyCookMeal(CallbackInfoReturnable<EatingState> callback) {
      if (callback.getReturnValue() == EatingState.DONE) {
         NativeCookMealHandoff.observedEmptyMeal(this.citizen);
      }
   }
}
