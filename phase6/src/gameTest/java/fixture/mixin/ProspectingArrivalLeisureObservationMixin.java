package fixture.mixin;

import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.core.entity.ai.minimal.EntityAICitizenWander;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import fixture.FoundingProspectingArrivalGameTest;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = EntityAICitizenWander.class, remap = false, priority = 900)
abstract class ProspectingArrivalLeisureObservationMixin {
   @Shadow
   @Final
   protected EntityCitizen citizen;

   @Inject(method = {"decide", "goToLeisureSite", "wanderAtLeisureSite", "readABook"}, at = @At("HEAD"))
   private void observeHead(CallbackInfoReturnable<IState> callback) {
      FoundingProspectingArrivalGameTest.leisureCallback(this.citizen, callback.getId(), false);
   }

   @Inject(method = {"decide", "goToLeisureSite", "wanderAtLeisureSite", "readABook"}, at = @At("RETURN"))
   private void observeReturn(CallbackInfoReturnable<IState> callback) {
      FoundingProspectingArrivalGameTest.leisureCallback(this.citizen, callback.getId(), true);
   }
}
