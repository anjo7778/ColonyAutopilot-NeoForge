package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeCookMealHandoff;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.core.entity.ai.workers.CitizenAI;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import java.util.Random;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = CitizenAI.class, remap = false)
abstract class CookMealPriorityMixin {
   @ModifyExpressionValue(method = "calculateNextState", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/api/colony/ICitizenData;getLeisureTime()I"), require = 1)
   private int colonyautopilot$finishFoodHandoff(int leisure) {
      return leisure > 0 && com.backwards.colonyautopilot.NativeFarmerDump.deferBreak(citizen.getCitizenData()) ? 0 : leisure;
   }

   @Shadow
   @Final
   private EntityCitizen citizen;

   @org.spongepowered.asm.mixin.injection.ModifyConstant(method = "shouldEat",
      constant = @org.spongepowered.asm.mixin.injection.Constant(doubleValue = 2.5), require = 1)
   private double colonyautopilot$mealBeforeWorkStalls(double critical) {
      return com.backwards.colonyautopilot.NativeDiningRations.stockedMeal(citizen) ? 8.0 : critical;
   }

   @ModifyExpressionValue(
      method = "shouldEat",
      at = @At(
         value = "FIELD",
         target = "Lcom/minecolonies/core/entity/ai/workers/CitizenAI;lastState:Lcom/minecolonies/api/entity/ai/statemachine/states/IState;"
      ),
      require = 1
   )
   private IState colonyautopilot$finishObservedEmptyMeal(IState previous) {
      return (IState)(previous == CitizenAIState.EATING && NativeCookMealHandoff.releaseStaleEating(this.citizen) ? CitizenAIState.IDLE : previous);
   }

   @WrapOperation(method = "shouldEat", at = @At(value = "INVOKE", target = "Ljava/util/Random;nextInt(I)I"), require = 1)
   private int colonyautopilot$prioritizeActualCriticalMeal(Random random, int bound, Operation<Integer> original) {
      int draw = (Integer)original.call(new Object[]{random, bound});
      return bound == 200 && draw != 0 && NativeCookMealHandoff.criticalPersonalMeal(this.citizen) ? 0 : draw;
   }
}
