// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeHusbandryTeams;
import com.backwards.colonyautopilot.NativeStableTeams;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.modules.AnimalHerdingModule;
import com.minecolonies.core.colony.jobs.AbstractJob;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIInteract;
import com.minecolonies.core.entity.ai.workers.production.herders.AbstractEntityAIHerder;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

@Mixin(value = AbstractEntityAIHerder.class, remap = false)
abstract class HusbandryWorkerMixin<J extends AbstractJob<?, J>, B extends AbstractBuilding> extends AbstractEntityAIInteract<J, B>
  implements NativeHusbandryTeams.Worker
{
    @Shadow @Final private List<Animal> animalsToBreed;
    @Shadow protected AnimalHerdingModule current_module;
    @Unique private NativeHusbandryTeams.Action colonyautopilot$feedAction;
    @Unique private Animal colonyautopilot$fedAnimal;

    private HusbandryWorkerMixin(final J job)
    {
        super(job);
    }

    @Override
    public ICitizenData colonyautopilot$husbandryCitizen()
    {
        return worker.getCitizenData();
    }

    @ModifyVariable(method = "searchForAnimals", at = @At("HEAD"), argsOnly = true)
    private Predicate<Animal> colonyautopilot$restrictNativeTargets(final Predicate<Animal> predicate)
    {
        final var herder = colonyautopilot$herder();
        return NativeStableTeams.filterHerd(herder, worker.getCitizenData(), NativeHusbandryTeams.filter(herder, predicate));
    }

    @Inject(method = "walkingToAnimal", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$holdAnimalsOutsideTheirPen(final Animal animal, final CallbackInfoReturnable<Boolean> result)
    {
        final var herder = colonyautopilot$herder();
        final var stable = animal instanceof AbstractHorse ? NativeStableTeams.team(herder, worker.getCitizenData()) : null;
        if (animal != null && (!NativeHusbandryTeams.owns(herder, animal)
              || stable != null && !stable.permits((AbstractHorse) animal, NativeStableTeams.Work.HERD, null)))
        {
            result.setReturnValue(true);
        }
    }

    @WrapMethod(method = "breedTwoAnimals")
    private boolean colonyautopilot$verifyCachedParents(final Operation<Boolean> original)
    {
        final var ai = colonyautopilot$herder();
        final var stable = NativeStableTeams.team(ai, worker.getCitizenData());
        if (stable == null && !NativeHusbandryTeams.managed(ai))
        {
            return original.call();
        }
        if (animalsToBreed.isEmpty())
        {
            return false;
        }
        if (animalsToBreed.stream().anyMatch(animal -> stable == null ? !NativeHusbandryTeams.owns(ai, animal)
          : !(animal instanceof AbstractHorse horse) || !stable.permits(horse, NativeStableTeams.Work.HERD, null)))
        {
            animalsToBreed.clear();
            return false;
        }
        final List<Animal> ready = animalsToBreed.stream().filter(a -> !a.isInLove() && !a.isDeadOrDying()).toList();
        if (ready.isEmpty())
        {
            return original.call();
        }
        final ItemStack held = worker.getMainHandItem();
        if (current_module == null || held.getCount() < ready.size() || ready.stream().anyMatch(a -> !a.canFallInLove())
              || current_module.getBreedingItems().stream().noneMatch(food -> ItemStack.isSameItemSameComponents(food.getItemStack(), held)))
        {
            animalsToBreed.clear();
            return false;
        }
        if (stable != null)
        {
            try (var claim = stable.claimHerd(ready))
            {
                if (claim == null)
                {
                    return true;
                }
                final boolean pending = original.call();
                claim.finish(ready.stream().anyMatch(Animal::isInLove));
                return pending;
            }
        }
        try (var claim = NativeHusbandryTeams.claim(ai, ready))
        {
            if (claim == null)
            {
                return true;
            }
            final boolean pending = original.call();
            claim.verify(ready.stream().anyMatch(Animal::isInLove));
            return pending;
        }
    }

    @WrapMethod(method = "butcherAnimals")
    private IAIState colonyautopilot$checkLiveHerdSize(final Operation<IAIState> original)
    {
        final var ai = colonyautopilot$herder();
        if (NativeHusbandryTeams.managed(ai) && current_module != null
              && ai.chanceToButcher(ai.searchForAnimals(current_module::isCompatible)) <= 0)
        {
            return AIWorkerState.DECIDE;
        }
        return original.call();
    }

    @WrapOperation(method = "butcherAnimals", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/entity/ai/workers/production/herders/AbstractEntityAIHerder;butcherAnimal(Lnet/minecraft/world/entity/animal/Animal;)V"))
    private void colonyautopilot$claimNativeSlaughter(final AbstractEntityAIHerder<?, ?> ai, final Animal animal,
      final Operation<Void> original)
    {
        if (!NativeHusbandryTeams.managed(ai))
        {
            original.call(ai, animal);
            return;
        }
        final float health = animal.getHealth();
        try (var claim = NativeHusbandryTeams.claim(ai, List.of(animal)))
        {
            if (claim != null)
            {
                original.call(ai, animal);
                claim.verify(animal.getHealth() < health);
            }
        }
    }

    @WrapMethod(method = "feedAnimal")
    private IAIState colonyautopilot$completeOnlyPaidFeeding(final Operation<IAIState> original)
    {
        try
        {
            return original.call();
        }
        finally
        {
            if (colonyautopilot$feedAction != null)
            {
                colonyautopilot$feedAction.close();
                colonyautopilot$feedAction = null;
            }
            colonyautopilot$fedAnimal = null;
        }
    }

    @WrapOperation(method = "feedAnimal", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/entity/ai/workers/production/herders/AbstractEntityAIHerder;searchForAnimals(Ljava/util/function/Predicate;)Ljava/util/List;"))
    private List<? extends Animal> colonyautopilot$sharedFeedCooldown(final AbstractEntityAIHerder<?, ?> ai,
      final Predicate<Animal> predicate, final Operation<List<? extends Animal>> original)
    {
        return original.call(ai, NativeHusbandryTeams.managed(ai) ? predicate.and(NativeHusbandryTeams::feedReady) : predicate);
    }

    @WrapOperation(method = "feedAnimal", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/entity/ai/workers/production/herders/AbstractEntityAIHerder;walkingToAnimal(Lnet/minecraft/world/entity/animal/Animal;)Z"))
    private boolean colonyautopilot$claimBeforeFeeding(final AbstractEntityAIHerder<?, ?> ai,
      final Animal animal, final Operation<Boolean> original)
    {
        final boolean walking = original.call(ai, animal);
        if (walking || !NativeHusbandryTeams.managed(ai))
        {
            return walking;
        }
        colonyautopilot$feedAction = NativeHusbandryTeams.feedReady(animal) ? NativeHusbandryTeams.claim(ai, List.of(animal)) : null;
        colonyautopilot$fedAnimal = colonyautopilot$feedAction == null ? null : animal;
        return colonyautopilot$feedAction == null;
    }

    @WrapOperation(method = "feedAnimal", at = @At(value = "INVOKE",
      target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object colonyautopilot$recordNativeFeeding(final Map<UUID, Long> fed, final Object key, final Object tick,
      final Operation<Object> original)
    {
        final Object previous = original.call(fed, key, tick);
        if (colonyautopilot$fedAnimal != null && colonyautopilot$fedAnimal.getUUID().equals(key))
        {
            NativeHusbandryTeams.recordFeed(colonyautopilot$fedAnimal);
            colonyautopilot$feedAction.verify(true);
        }
        return previous;
    }

    @Unique
    private AbstractEntityAIHerder<?, ?> colonyautopilot$herder()
    {
        return (AbstractEntityAIHerder<?, ?>) (Object) this;
    }
}
