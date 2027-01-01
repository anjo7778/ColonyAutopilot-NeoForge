package fixture.mixin;

import com.backwards.colonyautopilot.api.AddonApi.Region;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.storage.StructurePackMeta;
import com.minecolonies.api.colony.IColony;
import fixture.PreparedConstructionObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.backwards.colonyautopilot.GrowthDirector", remap = false)
abstract class PreparedConstructionPlacementObservationMixin {
   @Inject(method = "paidHutPlacement", at = @At("RETURN"), require = 1, remap = false)
   private static void returned(
      IColony colony,
      ServerLevel level,
      BlockPos site,
      BlockState state,
      StructurePackMeta pack,
      String path,
      RotationMirror rotation,
      @Coerce Object action,
      Region region,
      CallbackInfoReturnable<String> returned
   ) {
      PreparedConstructionObservation.placement(colony, level, site, state.getBlock(), (String)returned.getReturnValue());
   }
}
