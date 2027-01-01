package fixture.mixin;

import fixture.PreparedConstructionObservation;
import fixture.PreparedKitArrivalGameTest;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.backwards.colonyautopilot.HutRecipeProcurement$Trial", remap = false)
abstract class PreparedConstructionTrialObservationMixin {
   @Inject(method = "commit", at = @At("RETURN"), require = 1, remap = false)
   private void returned(IItemHandlerModifiable inventory, @Coerce Object step, CallbackInfoReturnable<Boolean> returned) {
      PreparedConstructionObservation.committed(this, inventory, step, returned.getReturnValueZ());
      PreparedKitArrivalGameTest.committed(this, inventory, step, returned.getReturnValueZ());
   }
}
