package fixture.mixin;

import com.ldtteam.structurize.api.RotationMirror;
import com.minecolonies.api.colony.IColony;
import fixture.PreparedConstructionObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.backwards.colonyautopilot.ConstructionPreflight", remap = false)
abstract class PreparedConstructionPreflightObservationMixin {
   @Inject(method = "holdPlacement", at = @At("RETURN"), require = 1, remap = false)
   private void returned(
      IColony colony,
      ServerLevel level,
      BlockPos site,
      String pack,
      String blueprint,
      RotationMirror rotation,
      Block hut,
      CallbackInfoReturnable<String> returned
   ) {
      PreparedConstructionObservation.preflight(colony, level, site, pack, blueprint, hut, (String)returned.getReturnValue());
   }
}
