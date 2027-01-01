package fixture.mixin;

import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import fixture.NaturalGatherReturnObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Receives the existing proof object only; never recomputes or validates a proof. */
@Mixin(targets = "com.backwards.colonyautopilot.FoundingQuarryAccess", remap = false)
abstract class NaturalQuarryReturnObservationMixin {
    @Inject(method = "fromActiveStand(Lcom/minecolonies/api/colony/IColony;Lnet/minecraft/server/level/ServerLevel;Lcom/minecolonies/api/colony/buildings/IBuilding;Lnet/minecraft/core/BlockPos;)Lcom/backwards/colonyautopilot/FoundingQuarryAccess$Proof;",
            at = @At("RETURN"), require = 1, cancellable = false, remap = false)
    private static void colonyautopilot$observeExistingPaidReturnProof(IColony colony, ServerLevel level,
            IBuilding hall, BlockPos start, CallbackInfoReturnable<Object> result) {
        NaturalGatherReturnObservation.paidReturnProofReturned(level, hall, start, result.getReturnValue());
    }
    @Inject(method = "afterRemovalActive(Lnet/minecraft/server/level/ServerLevel;Lcom/minecolonies/api/colony/buildings/IBuilding;Lcom/minecolonies/api/entity/citizen/AbstractEntityCitizen;Lnet/minecraft/core/BlockPos;)Lcom/backwards/colonyautopilot/FoundingQuarryAccess$Proof;",
            at = @At("RETURN"), require = 1, cancellable = false, remap = false)
    private static void colonyautopilot$observeExistingQuarryProof(ServerLevel level, IBuilding hall,
            AbstractEntityCitizen actor, BlockPos crown, CallbackInfoReturnable<Object> result) {
        NaturalGatherReturnObservation.quarryReturned(level, hall, actor, crown, result.getReturnValue());
    }
}
