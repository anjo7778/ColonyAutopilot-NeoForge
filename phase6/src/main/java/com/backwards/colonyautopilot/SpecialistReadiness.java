// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import net.minecraft.server.level.ServerLevel;

import java.util.List;
import java.util.Objects;

/** Classifies an observed real route. Recipe discovery remains responsible for proving the role can make the item. */
final class SpecialistReadiness
{
    enum Cause
    {
        RESEARCH, LEVEL, WORKER, WORKER_PAUSED, WORKER_UNAVAILABLE, TOO_MANY_TOOL_REQUESTS, TOOL, FURNACE, FUEL,
        STYLE, NATIVE_RULES, DISABLED_RECIPE, RECIPE_PENDING, NOT_LOADED, UNSUPPORTED, NO_RECIPE, OBSERVATION_LIMIT;

        SupplyChain.State state()
        {
            return switch (this)
            {
                case STYLE, DISABLED_RECIPE -> SupplyChain.State.PLAYER_ACTION_REQUIRED;
                case NOT_LOADED, UNSUPPORTED, NO_RECIPE, OBSERVATION_LIMIT, TOO_MANY_TOOL_REQUESTS -> SupplyChain.State.UNKNOWN;
                default -> SupplyChain.State.BLOCKED_BY_PROGRESSION;
            };
        }
    }

    record Hold(Cause cause, String detail) {}

    private static final TypeToken<Tool> TOOL = TypeToken.of(Tool.class);
    private static final int MAX_TOOL_REQUESTS = 12;

    private SpecialistReadiness() {}

    static Hold workshop(final ServerLevel level, final IBuilding building, final AbstractCraftingBuildingModule crafting)
    {
        final String description = building.getBuildingDisplayName() + " at " + building.getID().toShortString();
        if (!level.isLoaded(building.getID()))
        {
            return new Hold(Cause.NOT_LOADED, description + " is unloaded");
        }
        final String pack = ColonyStylePolicy.recordedPackHold(building);
        if (pack != null)
        {
            return new Hold(Cause.STYLE, description + " " + pack);
        }
        if (building.getBuildingLevel() <= 0)
        {
            return new Hold(Cause.LEVEL, description + " is awaiting its first native construction order");
        }
        if (!ColonyPlanning.unlocked(building.getColony(), building.getBuildingType().getBuildingBlock(), building.getBuildingLevel()))
        {
            return new Hold(Cause.RESEARCH, description + " is research-locked");
        }
        final var job = crafting.getCraftingJob().getJobRegistryEntry();
        final List<ICitizenData> workers = building.getModules(WorkerBuildingModule.class).stream()
          .filter(module -> module.getJobEntry() == job).flatMap(module -> module.getAssignedCitizen().stream())
          .filter(Objects::nonNull).filter(citizen -> citizen.getWorkBuilding() == building && citizen.getJob() != null
            && citizen.getJob().getJobRegistryEntry() == job).toList();
        if (workers.isEmpty())
        {
            return new Hold(Cause.WORKER, "compatible " + description + " has no worker assigned to its crafting profession");
        }
        if (workers.stream().allMatch(ICitizenData::isPaused))
        {
            return new Hold(Cause.WORKER_PAUSED, description + " has only paused workers");
        }
        final List<ICitizenData> active = workers.stream().filter(citizen -> activeWorker(level, citizen)).toList();
        if (active.isEmpty())
        {
            return new Hold(Cause.WORKER_UNAVAILABLE, description + " has no loaded, healthy worker available");
        }
        Hold blocker = null;
        for (final ICitizenData worker : active)
        {
            final Hold hold = equipment(building, worker, description);
            if (hold == null) { return null; }
            if (blocker == null) { blocker = hold; }
        }
        return blocker;
    }

    static boolean activeWorker(final ServerLevel level, final ICitizenData worker)
    {
        return !worker.isChild() && !worker.isPaused()
          && (worker.getCitizenDiseaseHandler() == null || !worker.getCitizenDiseaseHandler().isSick())
          && worker.getEntity().filter(entity -> entity.isAlive() && entity.level() == level).isPresent();
    }

    static boolean canGather(final ServerLevel level, final IBuilding building, final ICitizenData worker)
    {
        return worker.getWorkBuilding() == building && worker.getJob() != null && activeWorker(level, worker)
            && worker.getSaturation() >= 6 && equipment(building, worker, building.getBuildingDisplayName()) == null;
    }

    private static Hold equipment(final IBuilding building, final ICitizenData worker, final String description)
    {
        final var requests = building.getOpenRequestsOfType(worker.getId(), TOOL);
        int reviewed = 0;
        for (final var request : requests)
        {
            if (!ToolIncidents.blocking(worker, request))
            {
                continue;
            }
            if (++reviewed > MAX_TOOL_REQUESTS)
            {
                return new Hold(Cause.TOO_MANY_TOOL_REQUESTS, description + " has more blocking native tool requests than this review can verify");
            }
            final Tool tool = request.getRequest();
            if (!ToolIncidents.hasTool(worker, tool))
            {
                return new Hold(Cause.TOOL, description + " needs a usable " + tool.getEquipmentType().getDisplayName().getString()
                  + " (native tier " + tool.getMinLevel() + "–" + tool.getMaxLevel() + ") for worker #" + worker.getId());
            }
        }
        return null;
    }
}
