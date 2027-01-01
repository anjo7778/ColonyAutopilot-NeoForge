package fixture.mixin;

import com.minecolonies.api.colony.IColony;
import fixture.FoundingProspectingArrivalGuardGameTest;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.backwards.colonyautopilot.HutRecipeProcurement", remap = false)
abstract class ProspectingArrivalGuardReviewMixin {
   @Inject(method = "supplyFirstBuilder", at = @At("HEAD"), cancellable = true)
   private static void deferGuardColonyReview(IColony colony, ServerLevel level, CallbackInfoReturnable<String> callback) {
      if (FoundingProspectingArrivalGuardGameTest.deferSupply(colony, level)) {
         callback.setReturnValue("declared arrival guard fixture: deferring this colony's next planner review");
      }
   }
}
