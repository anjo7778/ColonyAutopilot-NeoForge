package fixture.mixin;

import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import fixture.FoundingProspectingArrivalGameTest;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.backwards.colonyautopilot.FoundingFood$ForageTrip", remap = false)
abstract class ProspectingArrivalGoalObservationMixin {
   @Shadow
   @Final
   private AbstractEntityCitizen actor;

   @Inject(method = "canUse", at = @At("RETURN"))
   private void observeCanUse(CallbackInfoReturnable<Boolean> callback) {
      FoundingProspectingArrivalGameTest.goalCallback(this.actor, "can-use-return", (Boolean)callback.getReturnValue());
   }

   @Inject(method = "tick", at = @At("HEAD"))
   private void observeTickHead(CallbackInfo callback) {
      FoundingProspectingArrivalGameTest.goalCallback(this.actor, "tick-head", null);
   }

   @Inject(method = "tick", at = @At("RETURN"))
   private void observeTickReturn(CallbackInfo callback) {
      FoundingProspectingArrivalGameTest.goalCallback(this.actor, "tick-return", null);
   }

   @Inject(method = "stop", at = @At("HEAD"))
   private void observeStop(CallbackInfo callback) {
      FoundingProspectingArrivalGameTest.goalCallback(this.actor, "stop-head", null);
   }
}
