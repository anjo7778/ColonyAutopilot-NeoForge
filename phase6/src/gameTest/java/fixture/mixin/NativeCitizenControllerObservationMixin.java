package fixture.mixin;

import com.minecolonies.core.entity.ai.workers.CitizenAI;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import fixture.NativeCookHungryContinuationGameTest;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CitizenAI.class, remap = false)
abstract class NativeCitizenControllerObservationMixin {
   @Inject(method = "<init>", at = @At("RETURN"), require = 1)
   private void observeOriginalController(EntityCitizen citizen, CallbackInfo ci) {
      NativeCookHungryContinuationGameTest.observeController(citizen, (CitizenAI)(Object)this);
   }
}
