package fixture.mixin;

import com.backwards.colonyautopilot.api.AddonApi.Region;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.pathfinding.navigation.AbstractAdvancedPathNavigate;
import com.minecolonies.core.tileentities.TileEntityRack;
import fixture.PreparedConstructionObservation;
import fixture.PreparedKitArrivalGameTest;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.backwards.colonyautopilot.HutRecipeProcurement", remap = false)
abstract class PreparedConstructionProcurementObservationMixin {
   private static final String PROCURE = "procure(Lcom/minecolonies/api/colony/IColony;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lcom/backwards/colonyautopilot/api/AddonApi$Region;Lcom/minecolonies/api/entity/citizen/AbstractEntityCitizen;Lcom/backwards/colonyautopilot/HutRecipeProcurement$PreparedTableRun;)Ljava/lang/String;";

   @Inject(
      method = "procure(Lcom/minecolonies/api/colony/IColony;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lcom/backwards/colonyautopilot/api/AddonApi$Region;Lcom/minecolonies/api/entity/citizen/AbstractEntityCitizen;Lcom/backwards/colonyautopilot/HutRecipeProcurement$PreparedTableRun;)Ljava/lang/String;",
      at = @At("HEAD"),
      require = 1,
      remap = false
   )
   private static void entered(
      IColony colony,
      ServerLevel level,
      ItemStack wanted,
      Region region,
      AbstractEntityCitizen fieldWorker,
      @Coerce Object preparation,
      CallbackInfoReturnable<String> returned
   ) {
      PreparedConstructionObservation.procureEntered(colony, level, wanted, preparation);
      PreparedKitArrivalGameTest.procurement(colony, wanted);
   }

   @Inject(
      method = "procure(Lcom/minecolonies/api/colony/IColony;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lcom/backwards/colonyautopilot/api/AddonApi$Region;Lcom/minecolonies/api/entity/citizen/AbstractEntityCitizen;Lcom/backwards/colonyautopilot/HutRecipeProcurement$PreparedTableRun;)Ljava/lang/String;",
      at = @At("RETURN"),
      require = 1,
      remap = false
   )
   private static void returned(
      IColony colony,
      ServerLevel level,
      ItemStack wanted,
      Region region,
      AbstractEntityCitizen fieldWorker,
      @Coerce Object preparation,
      CallbackInfoReturnable<String> returned
   ) {
      PreparedConstructionObservation.procureReturned(colony, level, wanted, (String)returned.getReturnValue());
   }

   @Inject(method = "station", at = @At("RETURN"), require = 1, remap = false)
   private static void station(
      IColony colony, ServerLevel level, IBuilding owner, TileEntityRack rack, Region region, List<?> protectedPlots, CallbackInfoReturnable<Object> returned
   ) {
      PreparedConstructionObservation.station(owner, rack, returned.getReturnValue());
   }

   @Inject(
      method = "workerUnavailableReason(Lcom/minecolonies/api/colony/IColony;Lnet/minecraft/server/level/ServerLevel;Lcom/backwards/colonyautopilot/api/AddonApi$Region;Lcom/minecolonies/api/entity/citizen/AbstractEntityCitizen;Lcom/minecolonies/api/colony/ICitizenData;Z)Ljava/lang/String;",
      at = @At("RETURN"),
      require = 1,
      remap = false
   )
   private static void availability(
      IColony colony,
      ServerLevel level,
      Region region,
      AbstractEntityCitizen continuing,
      ICitizenData person,
      boolean continuingDryCargo,
      CallbackInfoReturnable<String> returned
   ) {
      PreparedConstructionObservation.availability(person, (String)returned.getReturnValue());
   }

   @Inject(
      method = "workers(Lcom/minecolonies/api/colony/IColony;Lnet/minecraft/server/level/ServerLevel;Lcom/backwards/colonyautopilot/api/AddonApi$Region;Lcom/minecolonies/api/entity/citizen/AbstractEntityCitizen;)Ljava/util/List;",
      at = @At("RETURN"),
      require = 1,
      remap = false
   )
   private static void workers(
      IColony colony, ServerLevel level, Region region, AbstractEntityCitizen continuing, CallbackInfoReturnable<List<AbstractEntityCitizen>> returned
   ) {
      PreparedConstructionObservation.workers((List<AbstractEntityCitizen>)returned.getReturnValue());
   }

   @Inject(method = "serves", at = @At("RETURN"), require = 1, remap = false)
   private static void serves(AbstractEntityCitizen worker, IBuilding owner, CallbackInfoReturnable<Boolean> returned) {
      PreparedConstructionObservation.serves(worker, owner, returned.getReturnValueZ());
   }

   @Inject(method = "availableNativeBuilder", at = @At("RETURN"), require = 1, remap = false)
   private static void builder(ICitizenData worker, IBuilding owner, CallbackInfoReturnable<Boolean> returned) {
      PreparedConstructionObservation.builder(worker, owner, returned.getReturnValueZ());
   }

   @Inject(method = "inReach", at = @At("RETURN"), require = 1, remap = false)
   private static void reach(ServerLevel level, AbstractEntityCitizen worker, BlockPos target, CallbackInfoReturnable<Boolean> returned) {
      PreparedConstructionObservation.reach(worker, target, returned.getReturnValueZ());
   }

   @Inject(method = "validStation", at = @At("RETURN"), require = 1, remap = false)
   private static void valid(IColony colony, ServerLevel level, @Coerce Object station, Region region, CallbackInfoReturnable<Boolean> returned) {
      PreparedConstructionObservation.validStation(station, null, false, returned.getReturnValueZ());
   }

   @Inject(method = "currentPreparedTableStation", at = @At("RETURN"), require = 1, remap = false)
   private static void preparedValid(
      IColony colony,
      ServerLevel level,
      @Coerce Object station,
      @Coerce Object preparation,
      AbstractEntityCitizen worker,
      CallbackInfoReturnable<Boolean> returned
   ) {
      PreparedConstructionObservation.validStation(station, worker, true, returned.getReturnValueZ());
   }

   @WrapOperation(
      method = "*",
      at = @At(value = "INVOKE", target = "Lcom/minecolonies/core/entity/pathfinding/navigation/AbstractAdvancedPathNavigate;isDone()Z"),
      require = 1,
      remap = false
   )
   private static boolean navigationDone(AbstractAdvancedPathNavigate navigation, Operation<Boolean> original) {
      boolean result = (Boolean)original.call(new Object[]{navigation});
      PreparedConstructionObservation.navigationDone(navigation, result);
      return result;
   }
}
