package fixture.mixin;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import fixture.FoundingHarvestPriorityGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.backwards.colonyautopilot.FoundingTimber", remap = false)
abstract class FarmerDepositObservationMixin {
   private static final String METHOD = "gather(Lcom/minecolonies/api/colony/IColony;Lnet/minecraft/server/level/ServerLevel;Lcom/minecolonies/api/colony/buildings/IBuilding;Lcom/minecolonies/core/tileentities/TileEntityRack;Lcom/minecolonies/api/entity/citizen/AbstractEntityCitizen;Lcom/backwards/colonyautopilot/FoundingTimber$Raw;Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/core/BlockPos;Lcom/backwards/colonyautopilot/FoundingQuarryAccess$Cut;Lcom/backwards/colonyautopilot/FoundingProspecting$Cut;)Ljava/lang/String;";

   @Inject(
      method = "gather(Lcom/minecolonies/api/colony/IColony;Lnet/minecraft/server/level/ServerLevel;Lcom/minecolonies/api/colony/buildings/IBuilding;Lcom/minecolonies/core/tileentities/TileEntityRack;Lcom/minecolonies/api/entity/citizen/AbstractEntityCitizen;Lcom/backwards/colonyautopilot/FoundingTimber$Raw;Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/core/BlockPos;Lcom/backwards/colonyautopilot/FoundingQuarryAccess$Cut;Lcom/backwards/colonyautopilot/FoundingProspecting$Cut;)Ljava/lang/String;",
      at = @At("HEAD"),
      require = 1,
      cancellable = false,
      remap = false
   )
   private static void observeHead(
      IColony colony,
      ServerLevel level,
      IBuilding hall,
      TileEntityRack rack,
      AbstractEntityCitizen actor,
      @Coerce Object raw,
      ItemStack wanted,
      boolean withinReach,
      BlockPos destination,
      @Coerce Object escape,
      @Coerce Object prospect,
      CallbackInfoReturnable<String> result
   ) {
      FoundingHarvestPriorityGameTest.depositHead(colony, level, hall, rack, actor);
   }

   @Inject(
      method = "gather(Lcom/minecolonies/api/colony/IColony;Lnet/minecraft/server/level/ServerLevel;Lcom/minecolonies/api/colony/buildings/IBuilding;Lcom/minecolonies/core/tileentities/TileEntityRack;Lcom/minecolonies/api/entity/citizen/AbstractEntityCitizen;Lcom/backwards/colonyautopilot/FoundingTimber$Raw;Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/core/BlockPos;Lcom/backwards/colonyautopilot/FoundingQuarryAccess$Cut;Lcom/backwards/colonyautopilot/FoundingProspecting$Cut;)Ljava/lang/String;",
      at = @At("RETURN"),
      require = 1,
      cancellable = false,
      remap = false
   )
   private static void observeReturn(
      IColony colony,
      ServerLevel level,
      IBuilding hall,
      TileEntityRack rack,
      AbstractEntityCitizen actor,
      @Coerce Object raw,
      ItemStack wanted,
      boolean withinReach,
      BlockPos destination,
      @Coerce Object escape,
      @Coerce Object prospect,
      CallbackInfoReturnable<String> result
   ) {
      FoundingHarvestPriorityGameTest.depositReturn(colony, level, hall, rack, actor, (String)result.getReturnValue());
   }
}
