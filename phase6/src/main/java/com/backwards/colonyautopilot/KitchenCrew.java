// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.util.ItemStackUtils;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingKitchen;
import com.minecolonies.core.colony.jobs.JobChef;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** Keeps a Kitchen's native furnace work with its primary and protects each active Chef's recipe. */
public final class KitchenCrew
{
    private static final int TASK_SCAN_LIMIT = 16;
    private static final int RECIPE_SCAN_LIMIT = 128;

    private KitchenCrew() {}

    public static boolean assistant(final BuildingKitchen hut, final ICitizenData citizen)
    {
        final var workers = hut.getModule(BuildingModules.CHEF_WORK);
        return HandcraftTeamStaffing.guardsWork(hut, workers) && citizen != null && citizen.getWorkBuilding() == hut
          && workers.getAssignedCitizen().size() > 1 && workers.getFirstCitizen() != citizen;
    }

    public static boolean protectsFood(final BuildingKitchen hut, final ItemStack food)
    {
        final var workers = hut.getModule(BuildingModules.CHEF_WORK);
        if (food.isEmpty() || !HandcraftTeamStaffing.guardsWork(hut, workers)
              || !(hut.getColony().getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread())
        {
            return false;
        }
        final var roster = workers.getAssignedCitizen();
        return roster.stream().limit(HandcraftTeamStaffing.maximumCrew(hut)).skip(1)
          .filter(citizen -> citizen.getWorkBuilding() == hut && citizen.getJob() instanceof JobChef)
          .anyMatch(citizen -> activeRecipeUses(hut, (JobChef) citizen.getJob(), food));
    }

    static boolean uniqueHandcraft(final BuildingKitchen hut, final IRecipeStorage recipe)
    {
        final var craft = hut.getModule(BuildingModules.CHEF_CRAFT);
        final var entries = craft.getRecipes();
        if (entries.size() > RECIPE_SCAN_LIMIT) { return false; }
        final var recipes = IColonyManager.getInstance().getRecipeManager();
        final var output = recipe.getPrimaryOutput();
        // The native AI can resolve a different recipe in the same module by output. Leave ambiguous work with the primary.
        return entries.stream().filter(id -> !id.equals(recipe.getToken()) && !craft.isDisabled(id)).map(recipes::getRecipe)
          .filter(java.util.Objects::nonNull).noneMatch(alternative ->
            ItemStackUtils.compareItemStacksIgnoreStackSize(alternative.getPrimaryOutput(), output)
              || alternative.getAlternateOutputs().stream().anyMatch(item -> ItemStackUtils.compareItemStacksIgnoreStackSize(item, output)));
    }

    private static boolean activeRecipeUses(final BuildingKitchen hut, final JobChef job, final ItemStack food)
    {
        final var requests = hut.getColony().getRequestManager();
        int inspected = 0;
        // The native current-task getter removes missing tokens. Food checks only need a read of the first live task.
        for (final var token : job.getTaskQueue())
        {
            if (++inspected > TASK_SCAN_LIMIT) { return false; }
            final var request = requests.getRequestForToken(token);
            if (request == null || ProvidenceSweep.CLOSED.contains(request.getState())) { continue; }
            if (!(request.getRequest() instanceof PublicCrafting craft) || craft.getRecipeID() == null) { return false; }
            final var recipe = IColonyManager.getInstance().getRecipeManager().getRecipe(craft.getRecipeID());
            return recipe != null && (recipe.getCleanedInput().contains(new ItemStorage(food))
              || ItemStack.isSameItem(recipe.getPrimaryOutput(), food));
        }
        return false;
    }
}
