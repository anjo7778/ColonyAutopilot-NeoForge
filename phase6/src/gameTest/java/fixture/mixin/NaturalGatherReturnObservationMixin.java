package fixture.mixin;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import fixture.NaturalGatherReturnObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Exact full overload; observations never cancel or replace a return value. */
@Mixin(targets = "com.backwards.colonyautopilot.FoundingTimber", remap = false)
abstract class NaturalGatherReturnObservationMixin {
    private static final String METHOD = "gather(Lcom/minecolonies/api/colony/IColony;Lnet/minecraft/server/level/ServerLevel;Lcom/minecolonies/api/colony/buildings/IBuilding;Lcom/minecolonies/core/tileentities/TileEntityRack;Lcom/minecolonies/api/entity/citizen/AbstractEntityCitizen;Lcom/backwards/colonyautopilot/FoundingTimber$Raw;Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/core/BlockPos;Lcom/backwards/colonyautopilot/FoundingQuarryAccess$Cut;Lcom/backwards/colonyautopilot/FoundingProspecting$Cut;)Ljava/lang/String;";

    @Inject(method = METHOD, at = @At("HEAD"), require = 1, cancellable = false, remap = false)
    private static void colonyautopilot$observePaidGatherHead(IColony colony, ServerLevel level,
            IBuilding hall, TileEntityRack rack, AbstractEntityCitizen worker, @Coerce Object raw,
            ItemStack wanted, boolean withinReach, BlockPos destination, @Coerce Object escape,
            @Coerce Object prospect, CallbackInfoReturnable<String> result) {
        NaturalGatherReturnObservation.gatherEntered(colony, level, hall, worker, raw, withinReach, destination);
    }

    @Inject(method = METHOD, at = @At("RETURN"), require = 1, cancellable = false, remap = false)
    private static void colonyautopilot$observePaidGatherReturn(IColony colony, ServerLevel level,
            IBuilding hall, TileEntityRack rack, AbstractEntityCitizen worker, @Coerce Object raw,
            ItemStack wanted, boolean withinReach, BlockPos destination, @Coerce Object escape,
            @Coerce Object prospect, CallbackInfoReturnable<String> result) {
        NaturalGatherReturnObservation.returned(colony, level, hall, worker, raw, wanted, withinReach,
            destination, result.getReturnValue());
    }
}
