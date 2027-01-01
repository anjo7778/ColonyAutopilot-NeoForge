package fixture.mixin;

import fixture.PreparedConstructionObservation;
import java.util.Set;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.backwards.colonyautopilot.HutRecipeProcurement$Search", remap = false)
abstract class PreparedConstructionSearchObservationMixin {
   @Inject(method = "ensure", at = @At("RETURN"), require = 1, remap = false)
   private void returned(@Coerce Object base, ItemStack wanted, Set<Item> route, int depth, CallbackInfoReturnable<Object> returned) {
      PreparedConstructionObservation.plan(this, base, wanted, depth, returned.getReturnValue());
   }
}
