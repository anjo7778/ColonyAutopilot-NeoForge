package fixture.mixin;

import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask.EatingState;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import fixture.NativeCookHungryContinuationGameTest;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = EntityAIEatTask.class, remap = false)
abstract class NativeCookEmptyMealObservationMixin {
   @Shadow
   @Final
   private EntityCitizen citizen;

   @Inject(method = "goToHut", at = @At("RETURN"), require = 1)
   private void observeNativeReturn(CallbackInfoReturnable<EatingState> cir) {
      NativeCookHungryContinuationGameTest.observeMealEnd(this.citizen, (EatingState)cir.getReturnValue());
   }

   @Inject(method = "eat", at = @At("HEAD"), require = 1)
   private void observeBeforeEating(CallbackInfoReturnable<IState> cir) {
      NativeCookHungryContinuationGameTest.observeEatingStart(this.citizen);
   }

   @Inject(method = "eat", at = @At("RETURN"), require = 1)
   private void observeActualEating(CallbackInfoReturnable<IState> cir) {
      NativeCookHungryContinuationGameTest.observeEatingReturn(this.citizen, (IState)cir.getReturnValue());
   }
}
