// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.FarmTeamStaffing;
import com.backwards.colonyautopilot.NativeFarmTeams;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.minecolonies.api.colony.buildingextensions.IBuildingExtension;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkFarmer;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = EntityAIWorkFarmer.class, remap = false)
abstract class FarmCrewWorkerMixin
{
    @Shadow public abstract AbstractEntityCitizen getCitizen();

    @Unique private IBuildingExtension.ExtensionId colonyautopilot$field;
    @Unique private BlockPos colonyautopilot$offset;
    @Unique private BlockPos colonyautopilot$previous;
    @Unique private int colonyautopilot$cell = -1;

    @WrapMethod(method = "prepareForFarming")
    private IAIState colonyautopilot$prepareFieldTask(final Operation<IAIState> original)
    {
        return colonyautopilot$runWithFields(original, AIWorkerState.IDLE);
    }

    @WrapMethod(method = "workAtField")
    private IAIState colonyautopilot$performFieldTask(final Operation<IAIState> original)
    {
        final var worker = getCitizen().getCitizenData();
        if (worker.getWorkBuilding() instanceof BuildingFarmer farm && FarmTeamStaffing.guardsWork(farm) && !NativeFarmTeams.equipped(farm, worker))
        {
            return AIWorkerState.PREPARING;
        }
        return colonyautopilot$runWithFields(original, AIWorkerState.IDLE);
    }

    @WrapMethod(method = "canGoIdle")
    private boolean colonyautopilot$chooseField(final Operation<Boolean> original)
    {
        return colonyautopilot$runWithFields(original, null);
    }

    @Inject(method = "decide", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$leaveNewCraftingToPrimary(final CallbackInfoReturnable<IAIState> result)
    {
        final var worker = getCitizen().getCitizenData();
        if (worker.getWorkBuilding() instanceof BuildingFarmer farm && FarmTeamStaffing.guardsWork(farm)
              && farm.getModule(BuildingModules.FARMER_CRAFT).getFirstCitizen() != worker && worker.getJob() instanceof JobFarmer job
              && !job.hasTask() && job.getAssignedTasksFromDataStore().isEmpty() && job.getTaskQueue().isEmpty())
        {
            result.setReturnValue(AIWorkerState.PREPARING);
        }
    }

    @Unique
    private <T> T colonyautopilot$runWithFields(final Operation<T> original, final T noField)
    {
        final var worker = getCitizen().getCitizenData();
        if (!(worker.getWorkBuilding() instanceof BuildingFarmer farm) || !FarmTeamStaffing.guardsWork(farm))
        {
            return original.call();
        }
        final var module = farm.getModule(BuildingModules.FARMER_FIELDS);
        final var roster = farm.getModule(BuildingModules.FARMER_CRAFT);
        final List<IBuildingExtension> fields = FarmTeamStaffing.enabled(farm.getColony()) && roster.getAssignedCitizen().size() > 1 && !module.assignManually()
          ? List.copyOf(NativeFarmTeams.fieldsFor(farm, worker)) : roster.getFirstCitizen() == worker ? module.getOwnedExtensions() : List.of();
        if (colonyautopilot$field == null || fields.stream().noneMatch(field -> field.getId().equals(colonyautopilot$field)))
        {
            colonyautopilot$field = null;
            colonyautopilot$offset = null;
            colonyautopilot$previous = null;
            colonyautopilot$cell = -1;
        }
        if (fields.isEmpty() && noField != null) { return noField; }

        final var cursor = (FarmFieldCursorAccessor) module;
        final var oldField = cursor.colonyautopilot$currentField();
        final var oldOffset = farm.getWorkingOffset();
        final var oldPrevious = farm.getPrevPos();
        final int oldCell = farm.getCell();
        cursor.colonyautopilot$setCurrentField(colonyautopilot$field);
        farm.setWorkingOffset(colonyautopilot$offset);
        farm.setPrevPos(colonyautopilot$previous);
        farm.setCell(colonyautopilot$cell);
        try
        {
            return NativeFarmTeams.selectFields(module, fields, original::call);
        }
        finally
        {
            colonyautopilot$field = cursor.colonyautopilot$currentField();
            colonyautopilot$offset = farm.getWorkingOffset();
            colonyautopilot$previous = farm.getPrevPos();
            colonyautopilot$cell = farm.getCell();
            cursor.colonyautopilot$setCurrentField(oldField);
            farm.setWorkingOffset(oldOffset);
            farm.setPrevPos(oldPrevious);
            farm.setCell(oldCell);
        }
    }
}
