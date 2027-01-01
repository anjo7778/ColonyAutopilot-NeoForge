package fixture.mixin;

import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import fixture.FoundingProspectingArrivalGuardGameTest;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.backwards.colonyautopilot.FoundingFood$ForageTrip", remap = false)
abstract class ProspectingArrivalGuardObservationMixin {
   @Shadow
   @Final
   private AbstractEntityCitizen actor;

   @Inject(method = "canUse", at = @At("RETURN"))
   private void observeCanUse(CallbackInfoReturnable<Boolean> callback) {
      FoundingProspectingArrivalGuardGameTest.goalCallback(this.actor, "can-use-return", (Boolean)callback.getReturnValue());
   }

   @Inject(method = "stop", at = @At("HEAD"))
   private void observeStop(CallbackInfo callback) {
      FoundingProspectingArrivalGuardGameTest.goalCallback(this.actor, "stop-head", null);
   }
}
