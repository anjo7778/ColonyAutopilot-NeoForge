// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.FoundingFood;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.entity.other.AbstractFastMinecoloniesEntity;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Preserve native eating/payment while the citizen obtains its missing meal. */
@Mixin(value=EntityAIEatTask.class,remap=false)
abstract class FoundingMealNavigationMixin {
    @WrapOperation(method={"goToHut","getFoodYourself","goToRestaurant"},at=@At(value="INVOKE",
        target="Lcom/minecolonies/core/entity/pathfinding/navigation/EntityNavigationUtils;walkToBuilding(Lcom/minecolonies/api/entity/other/AbstractFastMinecoloniesEntity;Lcom/minecolonies/api/colony/buildings/IBuilding;)Z"))
    private boolean colonyautopilot$finishPaidMealErrand(AbstractFastMinecoloniesEntity entity,IBuilding building,Operation<Boolean> original){
        return !(entity instanceof AbstractEntityCitizen citizen && FoundingFood.ownsMealMovement(citizen))
            && original.call(entity,building);
    }

    @WrapOperation(method="goToEatingPlace",at=@At(value="INVOKE",
        target="Lcom/minecolonies/core/entity/pathfinding/navigation/EntityNavigationUtils;walkToPos(Lcom/minecolonies/api/entity/other/AbstractFastMinecoloniesEntity;Lnet/minecraft/core/BlockPos;IZ)Z"))
    private boolean colonyautopilot$finishMealBeforeSeating(AbstractFastMinecoloniesEntity entity,BlockPos at,int reach,boolean safe,Operation<Boolean> original){
        return !(entity instanceof AbstractEntityCitizen citizen && FoundingFood.ownsMealMovement(citizen))
            && original.call(entity,at,reach,safe);
    }
}
