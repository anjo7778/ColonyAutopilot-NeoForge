package fixture.mixin;

import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.colony.buildings.IBuilding;
import fixture.NaturalGatherReturnObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;


import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Predicate;

/** Passive existing admission, cache-match and search returns. Never invokes another search. */
@Mixin(targets = "com.backwards.colonyautopilot.WorkstationWalk", remap = false)
abstract class NaturalDryReturnObservationMixin {
    private static final String PREPARE = "prepareDry(Lnet/minecraft/server/level/ServerLevel;Lcom/minecolonies/api/entity/citizen/AbstractEntityCitizen;Lnet/minecraft/core/BlockPos;ZZ)Lnet/minecraft/core/BlockPos;";
    private static final String PAID_RETURN = "prepareDryReturn(Lnet/minecraft/server/level/ServerLevel;Lcom/minecolonies/api/entity/citizen/AbstractEntityCitizen;Lcom/minecolonies/api/colony/buildings/IBuilding;)Lnet/minecraft/core/BlockPos;";
    private static final String MATCHES = "matches(Lcom/backwards/colonyautopilot/WorkstationWalk$DryRoute;Lnet/minecraft/core/BlockPos;ZZJ)Z";
    private static final String SEARCH = "interactionRoute(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Ljava/util/List;Ljava/util/function/Predicate;)Ljava/util/ArrayDeque;";

    @Inject(method = PREPARE, at = @At("HEAD"), require = 1, cancellable = false, remap = false)
    private static void colonyautopilot$observePrepareHead(ServerLevel level, AbstractEntityCitizen actor,
            BlockPos target, boolean exact, boolean timber, CallbackInfoReturnable<BlockPos> result) {
        NaturalGatherReturnObservation.prepareEntered(level, actor, target, exact, timber);
    }

    @Inject(method = PREPARE, at = @At("RETURN"), require = 1, cancellable = false, remap = false)
    private static void colonyautopilot$observePrepareReturn(ServerLevel level, AbstractEntityCitizen actor,
            BlockPos target, boolean exact, boolean timber, CallbackInfoReturnable<BlockPos> result) {
        NaturalGatherReturnObservation.prepareReturned(level, actor, target, exact, timber, result.getReturnValue());
    }

    @Inject(method = PAID_RETURN, at = @At("HEAD"), require = 1, cancellable = false, remap = false)
    private static void colonyautopilot$observePaidReturnHead(ServerLevel level, AbstractEntityCitizen actor,
            IBuilding hall, CallbackInfoReturnable<BlockPos> result) {
        NaturalGatherReturnObservation.paidReturnEntered(level, actor, hall);
    }

    @Inject(method = PAID_RETURN, at = @At("RETURN"), require = 1, cancellable = false, remap = false)
    private static void colonyautopilot$observePaidReturnResult(ServerLevel level, AbstractEntityCitizen actor,
            IBuilding hall, CallbackInfoReturnable<BlockPos> result) {
        NaturalGatherReturnObservation.paidReturnReturned(level, actor, hall, result.getReturnValue());
    }

    @Inject(method = MATCHES, at = @At("RETURN"), require = 1, cancellable = false, remap = false)
    private static void colonyautopilot$observeExistingCacheMatch(@Coerce Object route, BlockPos target,
            boolean exact, boolean timber, long now, CallbackInfoReturnable<Boolean> result) {
        NaturalGatherReturnObservation.cacheMatchReturned(route, target, exact, timber, now, result.getReturnValue());
    }

    @Inject(method = SEARCH, at = @At("RETURN"), require = 1, cancellable = false, remap = false)
    private static void colonyautopilot$observeExistingSearchReturn(ServerLevel level, BlockPos start, BlockPos target,
            List<BlockPos> goals, Predicate<BlockPos> permitted, CallbackInfoReturnable<ArrayDeque<BlockPos>> result) {
        NaturalGatherReturnObservation.interactionReturned(level, start, target, goals, result.getReturnValue());
    }

    @Inject(method = "exhaustedInteractionRoute", at = @At("HEAD"), require = 1, cancellable = false, remap = false)
    private static void colonyautopilot$observeExistingTerminalSearch(ServerLevel level, BlockPos start, BlockPos target,
            ArrayDeque<BlockPos> steps, PriorityQueue<?> frontier, HashMap<BlockPos, Integer> distance,
            HashMap<BlockPos, BlockPos> parent, CallbackInfoReturnable<ArrayDeque<BlockPos>> result) {
        NaturalGatherReturnObservation.interactionTerminal(level, start, target, frontier.size(), frontier.isEmpty(), distance.size(), parent.size());
    }
}
