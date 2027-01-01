package fixture.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.core.entity.pathfinding.navigation.AbstractAdvancedPathNavigate;
import fixture.PreparedConstructionObservation;
import fixture.PreparedKitArrivalGameTest;
import fixture.PreparedUniversityApproachGameTest;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "com.backwards.colonyautopilot.HutRecipeProcurement", remap = false)
abstract class UniversityApproachObservationMixin {
   @WrapOperation(
      method = "procure(Lcom/minecolonies/api/colony/IColony;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lcom/backwards/colonyautopilot/api/AddonApi$Region;Lcom/minecolonies/api/entity/citizen/AbstractEntityCitizen;Lcom/backwards/colonyautopilot/HutRecipeProcurement$PreparedTableRun;)Ljava/lang/String;",
      at = @At(value = "INVOKE", target = "Lcom/minecolonies/core/entity/pathfinding/navigation/AbstractAdvancedPathNavigate;moveTo(DDDD)Z"),
      require = 1,
      remap = false
   )
   private static boolean observeNativeTableApproach(
      AbstractAdvancedPathNavigate navigation, double x, double y, double z, double speed, Operation<Boolean> original
   ) {
      PreparedUniversityApproachGameTest.movementCall(navigation, x, y, z, null);
      PreparedConstructionObservation.movementCall(navigation, x, y, z, null);
      boolean result = (Boolean)original.call(new Object[]{navigation, x, y, z, speed});
      PreparedUniversityApproachGameTest.movementCall(navigation, x, y, z, result);
      PreparedConstructionObservation.movementCall(navigation, x, y, z, result);
      PreparedKitArrivalGameTest.movement(navigation, x, y, z, result);
      return result;
   }
}
