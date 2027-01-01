// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeStableTeams;
import com.backwards.colonyautopilot.NativeStableTeams.Claim;
import com.backwards.colonyautopilot.NativeStableTeams.Work;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingStable;
import com.minecolonies.core.colony.jobs.JobStablemaster;
import com.minecolonies.core.entity.ai.workers.production.herders.AbstractEntityAIHerder;
import com.minecolonies.core.entity.ai.workers.production.herders.EntityAIWorkStablemaster;
import com.minecolonies.core.entity.other.cavalry.CavalryHorseEntity;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(value = EntityAIWorkStablemaster.class, remap = false)
abstract class StableWorkerMixin extends AbstractEntityAIHerder<JobStablemaster, BuildingStable>
{
    @Shadow protected AbstractHorse horseToConvert;
    @Shadow protected CavalryHorseEntity horseToGetReady;
    @Shadow protected AbstractHorse horseToRetrieve;
    @Shadow protected List<AbstractHorse> wanderingHorses;
    @Shadow public abstract void detachHorse(AbstractHorse horse);
    @Shadow protected abstract int countCurrentMounts();

    @Unique private Claim colonyautopilot$retrieval;
    @Unique private Claim colonyautopilot$conversion;
    @Unique private Claim colonyautopilot$readiness;

    private StableWorkerMixin(final JobStablemaster job)
    {
        super(job);
    }

    @WrapMethod(method = "findNearbyUnstabledHorses")
    private List<AbstractHorse> colonyautopilot$selectNearbyMounts(final Operation<List<AbstractHorse>> original)
    {
        final var candidates = original.call();
        final var team = NativeStableTeams.team(this, worker.getCitizenData());
        return team == null ? candidates : new ArrayList<>(candidates.stream().filter(horse -> team.permits(horse, Work.RETRIEVE, null)).toList());
    }

    @WrapMethod(method = "gatherMounts")
    private IAIState colonyautopilot$ownRoundup(final Operation<IAIState> original)
    {
        final var team = NativeStableTeams.team(this, worker.getCitizenData());
        if (team == null)
        {
            if (colonyautopilot$retrieval != null)
            {
                colonyautopilot$abandonRoundup();
            }
            return original.call();
        }
        final AbstractHorse horse = horseToRetrieve;
        final boolean wasLeading = horse != null && horse.getLeashHolder() == worker;
        if (horse == null)
        {
            wanderingHorses = new ArrayList<>(wanderingHorses.stream().filter(candidate -> team.permits(candidate, Work.RETRIEVE, null)).toList());
        }
        else
        {
            final Claim claim = team.claim(horse, Work.RETRIEVE, colonyautopilot$retrieval);
            if (claim == null)
            {
                colonyautopilot$abandonRoundup();
                return AIWorkerState.DECIDE;
            }
            colonyautopilot$retrieval = claim;
        }
        final IAIState state = original.call();
        if (colonyautopilot$retrieval != null && (horseToRetrieve != horse || state != AIWorkerState.HERDER_GATHER_MOUNTS))
        {
            colonyautopilot$retrieval.finish(wasLeading && horseToRetrieve == null && horse.isAlive() && !horse.isLeashed()
              && team.delivered(horse) && (state == AIWorkerState.DECIDE || state == AIWorkerState.HERDER_GATHER_MOUNTS));
            colonyautopilot$retrieval = null;
            if (horseToRetrieve == horse)
            {
                colonyautopilot$abandonRoundup();
            }
        }
        return state;
    }

    @WrapMethod(method = "convertMount")
    private IAIState colonyautopilot$ownTraining(final Operation<IAIState> original)
    {
        final var team = NativeStableTeams.team(this, worker.getCitizenData());
        if (team == null)
        {
            colonyautopilot$releaseTraining();
            return original.call();
        }
        final var horse = horseToConvert;
        if (horse != null)
        {
            final Claim claim = countCurrentMounts() < building.getBuildingLevel() * 2
              ? team.claim(horse, Work.CONVERT, colonyautopilot$conversion) : null;
            if (claim == null)
            {
                colonyautopilot$releaseTraining();
                horseToConvert = null;
                return AIWorkerState.DECIDE;
            }
            colonyautopilot$conversion = claim;
        }
        final IAIState state = original.call();
        if (colonyautopilot$conversion != null && horseToConvert != horse)
        {
            colonyautopilot$conversion.finish(horse.isRemoved());
            colonyautopilot$conversion = null;
        }
        return state;
    }

    @WrapMethod(method = "readyMountForCombat")
    private IAIState colonyautopilot$ownMaintenance(final Operation<IAIState> original)
    {
        final var team = NativeStableTeams.team(this, worker.getCitizenData());
        if (team == null)
        {
            colonyautopilot$releaseReadiness();
            return original.call();
        }
        final var horse = horseToGetReady;
        if (horse == null)
        {
            return original.call();
        }
        final Claim claim = team.claim(horse, Work.READY, colonyautopilot$readiness);
        if (claim == null)
        {
            colonyautopilot$releaseReadiness();
            horseToGetReady = null;
            return AIWorkerState.DECIDE;
        }
        colonyautopilot$readiness = claim;
        final var health = horse.getHealth();
        final var maximum = horse.getMaxHealth();
        final var cooldown = horse.getCombatCooldown();
        final IAIState state = original.call();
        if (state != AIWorkerState.HERDER_READY_FOR_COMBAT)
        {
            colonyautopilot$readiness.finish(horse.getHealth() > health || horse.getMaxHealth() > maximum || horse.getCombatCooldown() < cooldown);
            colonyautopilot$readiness = null;
            horseToGetReady = null;
        }
        return state;
    }

    @WrapMethod(method = "readyMount")
    private boolean colonyautopilot$verifyDirectMaintenance(final EntityAIWorkStablemaster.MountMaintenance maintenance,
      final CavalryHorseEntity horse, final Operation<Boolean> original)
    {
        final var team = NativeStableTeams.team(this, worker.getCitizenData());
        if (team == null || colonyautopilot$readiness != null && team.permits(horse, Work.READY, colonyautopilot$readiness))
        {
            return original.call(maintenance, horse);
        }
        if (colonyautopilot$readiness != null || horse == null || worker.distanceToSqr(horse) > 16
              || maintenance == EntityAIWorkStablemaster.MountMaintenance.FEEDING && horse.getHealth() >= horse.getMaxHealth()
              || maintenance == EntityAIWorkStablemaster.MountMaintenance.READYING && horse.getCombatCooldown() <= 0)
        {
            return false;
        }
        try (final var claim = team.claim(horse, Work.READY, null))
        {
            if (claim == null)
            {
                return false;
            }
            final float health = horse.getHealth();
            final float cooldown = horse.getCombatCooldown();
            final boolean result = original.call(maintenance, horse);
            claim.finish(horse.getHealth() > health || horse.getCombatCooldown() < cooldown);
            return result;
        }
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void colonyautopilot$releaseInterruptedMounts(final CallbackInfo info)
    {
        if (colonyautopilot$retrieval != null && getState() != AIWorkerState.HERDER_GATHER_MOUNTS)
        {
            colonyautopilot$abandonRoundup();
        }
        if (colonyautopilot$conversion != null && getState() != AIWorkerState.HERDER_TRAIN)
        {
            colonyautopilot$releaseTraining();
        }
        if (colonyautopilot$readiness != null && getState() != AIWorkerState.HERDER_READY_FOR_COMBAT)
        {
            colonyautopilot$releaseReadiness();
        }
    }

    @Unique
    private void colonyautopilot$abandonRoundup()
    {
        if (horseToRetrieve != null && horseToRetrieve.getLeashHolder() == worker)
        {
            detachHorse(horseToRetrieve);
        }
        horseToRetrieve = null;
        wanderingHorses = new ArrayList<>();
        if (colonyautopilot$retrieval != null)
        {
            colonyautopilot$retrieval.close();
            colonyautopilot$retrieval = null;
        }
    }

    @Unique
    private void colonyautopilot$releaseTraining()
    {
        if (colonyautopilot$conversion != null)
        {
            colonyautopilot$conversion.close();
            colonyautopilot$conversion = null;
            horseToConvert = null;
        }
    }

    @Unique
    private void colonyautopilot$releaseReadiness()
    {
        if (colonyautopilot$readiness != null)
        {
            colonyautopilot$readiness.close();
            colonyautopilot$readiness = null;
            horseToGetReady = null;
        }
    }
}
