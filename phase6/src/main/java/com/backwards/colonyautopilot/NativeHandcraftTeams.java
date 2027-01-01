// GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CraftingWorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingKitchen;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;

/** Partitions verified work markers for native requests that can be paid from one worker's inventory. */
public final class NativeHandcraftTeams
{
    private NativeHandcraftTeams() {}

    static List<BlockPos> stations(final AbstractBuilding hut)
    {
        final var colony = hut.getColony();
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(hut.getID())
              || colony.getServerBuildingManager().getBuilding(hut.getID()) != hut)
        {
            return List.of();
        }
        final List<BlockPos> tagged = hut.getLocationsFromTag("work");
        if (tagged.isEmpty()) { return HandcraftFloorSites.stations(hut, level); }
        if (tagged.size() > 32) { return List.of(); }
        final var corners = hut.getCorners();
        final var min = corners.getA();
        final var max = corners.getB();
        final var protection = ProtectedZones.footprintsFor(colony);
        final List<BlockPos> stations = new ArrayList<>();
        for (final var pos : tagged.stream().distinct().sorted().toList())
        {
            if (stations.size() == HandcraftTeamStaffing.maximumCrew(hut)) { break; }
            if (pos.getX() >= min.getX() && pos.getX() <= max.getX() && pos.getY() >= min.getY() && pos.getY() <= max.getY()
                  && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ()
                  && level.isLoaded(pos) && IColonyManager.getInstance().getColonyByPosFromWorld(level, pos) == colony
                  && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                  && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()
                  && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
                  && stations.stream().noneMatch(other -> other.distManhattan(pos) < 3)
                  && protection.stream().noneMatch(box -> box.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ())))
            {
                stations.add(pos);
            }
        }
        return List.copyOf(stations);
    }

    /** Null preserves the native primary's ordinary work position. An empty list holds an unsafe extra worker. */
    public static List<BlockPos> workPosition(final AbstractBuilding hut, final ICitizenData citizen)
    {
        final var workers = HandcraftTeamStaffing.workers(hut);
        if (workers == null || !HandcraftTeamStaffing.guardsWork(hut, workers)) { return null; }
        final var roster = workers.getAssignedCitizen();
        if (roster.size() <= 1) { return null; }
        final int seat = roster.indexOf(citizen);
        if (seat < 0) { return List.of(); }
        final var positions = stations(hut);
        if (seat == 0 && positions.size() < 2) { return null; }
        return seat >= positions.size() ? List.of() : List.of(positions.get(seat));
    }

    public static List<ICitizenData> eligible(final CraftingWorkerBuildingModule workers, final List<ICitizenData> residents,
      final IRequest<? extends PublicCrafting> request)
    {
        if (residents.size() < 2 || !(workers.getBuilding() instanceof AbstractBuilding hut) || !HandcraftTeamStaffing.guardsWork(hut, workers))
        {
            return residents;
        }
        final var prior = residents.stream().filter(worker -> owns(worker, request)).findFirst().orElse(null);
        if (prior != null) { return List.of(prior); }
        final var primary = residents.getFirst();
        final int limit = Math.min(residents.size(), HandcraftTeamStaffing.workingLimit(hut, workers));
        if (limit <= 1 || !(hut.getColony().getWorld() instanceof ServerLevel level) || !CooperationDirector.canSchedule(hut.getColony(), level))
        {
            return List.of(primary);
        }
        final var craft = request.getRequest();
        final var recipe = exactRecipe(hut, craft);
        if (recipe == null) { return List.of(primary); }
        // Native public crafting stores the number of recipe executions, like the crafting job's counter.
        final int operations = craft.getCount();
        final int seats = Math.min(stations(hut).size(), limit);
        final List<ICitizenData> eligible = new ArrayList<>();
        eligible.add(primary);
        for (int seat = 1; seat < seats; seat++)
        {
            final var citizen = residents.get(seat);
            if (citizen.getWorkBuilding() != hut || !(citizen.getJob() instanceof AbstractJobCrafter<?, ?> job) || job.getJobRegistryEntry() != workers.getJobEntry()
                  || job.hasTask() || !job.getAssignedTasksFromDataStore().isEmpty() || citizen.isPaused() || citizen.getSaturation() < 6
                  || citizen.getEntity().filter(entity -> entity.isAlive()).isEmpty()
                  || citizen.getCitizenDiseaseHandler() != null && citizen.getCitizenDiseaseHandler().isSick()
                  || WorkforceDirector.protectedEmployment(hut.getColony(), citizen))
            {
                continue;
            }
            final var inventory = citizen.getInventory();
            final boolean stocked = recipe.getCleanedInput().stream().allMatch(input -> {
                int count = 0;
                for (int slot = 0; slot < inventory.getSlots(); slot++)
                {
                    final var stack = inventory.getStackInSlot(slot);
                    if (ItemStack.isSameItemSameComponents(stack, input.getItemStack())) { count += stack.getCount(); }
                }
                return count >= (long) operations * input.getAmount();
            });
            if (stocked) { eligible.add(citizen); }
        }
        return List.copyOf(eligible);
    }

    private static boolean owns(final ICitizenData worker, final IRequest<?> request)
    {
        return worker.getJob() instanceof AbstractJobCrafter<?, ?> job && (job.getTaskQueue().contains(request.getId())
          || job.getAssignedTasksFromDataStore().contains(request.getId()));
    }

    private static IRecipeStorage exactRecipe(final AbstractBuilding hut, final PublicCrafting request)
    {
        if (request.getCount() <= 0 || request.getCount() > 64 || request.getRecipeID() == null) { return null; }
        final var craft = switch (hut)
        {
            case BuildingSawmill sawmill -> sawmill.getModule(BuildingModules.SAWMILL_CRAFT);
            case BuildingKitchen kitchen -> kitchen.getModule(BuildingModules.CHEF_CRAFT);
            default -> hut.getModule(BuildingModules.BLACKSMITH_CRAFT);
        };
        if (craft == null || !craft.getRecipes().contains(request.getRecipeID()) || craft.isDisabled(request.getRecipeID())) { return null; }
        final var recipe = IColonyManager.getInstance().getRecipeManager().getRecipe(request.getRecipeID());
        if (recipe == null || recipe.getIntermediate() != Blocks.AIR || recipe.getPrimaryOutput().isEmpty()
              || !ItemStack.matches(recipe.getPrimaryOutput(), request.getStack()) || recipe.getCleanedInput().isEmpty()
              || recipe.getCleanedInput().size() > 9 || !recipe.getAlternateOutputs().isEmpty() || recipe.getLootTable() != null
              || !recipe.getCraftingToolsAndSecondaryOutputs().isEmpty() || recipe.getRequiredTool() != ModEquipmentTypes.none.get())
        {
            return null;
        }
        if (hut instanceof BuildingKitchen kitchen && !KitchenCrew.uniqueHandcraft(kitchen, recipe)) { return null; }
        return recipe;
    }
}
