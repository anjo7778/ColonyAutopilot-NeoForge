// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.AnimalHerdingModule;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingHospital;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.jobs.JobLumberjack;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.Map;

/** Bounded forward stock for operating native workplaces. Existing jobs still own consumption. */
final class OperatingReserves
{
    private static final int MAX_BUILDINGS = 320;
    private static final int MAX_FIELDS = 96;
    private static final int MAX_CITIZENS = 512;
    private static final int MAX_PER_FIELD = 16;
    private static final int MAX_PER_ITEM = 128;
    private static final String SERVED_ITEMS = "colonyautopilot:food_items_served";
    private static final String VERIFIED_BREAD = "colonyautopilot:bread_physically_served";

    private OperatingReserves() {}

    record Review(Map<Item, Integer> inputs, int breadServed, Map<Item,Integer> seeds, int servedYesterday, boolean complete)
    {
        static final Review EMPTY = new Review(Map.of(), 0, Map.of(), -1, false);
    }

    static Review review(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return Review.EMPTY;
        }
        final var buildings = colony.getServerBuildingManager().getBuildings();
        if (buildings.size() > MAX_BUILDINGS || colony.getCitizenManager().getCurrentCitizenCount() > MAX_CITIZENS)
        {
            return Review.EMPTY;
        }
        final Map<Item, Integer> reserves = new HashMap<>();
        final Map<Item, Integer> seeds = new HashMap<>();
        var hall=colony.getServerBuildingManager().getTownHall();
        if(hall!=null && level.isLoaded(hall.getID()) && level.getBlockEntity(hall.getID()) instanceof com.minecolonies.core.tileentities.TileEntityRack tile
            && HutRecipeProcurement.foundingSupplyNeeded(colony,level)){
            var memory=tile.getPersistentData();
            int plots=memory.getLongArray("colonyautopilot:founding_wheat_plots").length;
            if(plots>0){reserves.put(Items.WHEAT_SEEDS,Math.min(plots,48));seeds.put(Items.WHEAT_SEEDS,Math.min(plots,48));}
            var species=memory.getCompound("colonyautopilot:founding_tree_stumps_species");
            species.getAllKeys().stream().limit(64).map(species::getString).distinct()
                .map(net.minecraft.resources.ResourceLocation::tryParse).filter(java.util.Objects::nonNull)
                .map(net.minecraft.core.registries.BuiltInRegistries.ITEM::getOptional).flatMap(java.util.Optional::stream)
                .filter(item->new ItemStack(item).is(net.minecraft.tags.ItemTags.SAPLINGS)).forEach(item->reserves.put(item,1));
            if(memory.getBoolean("colonyautopilot:founders_mined_stone")){reserves.put(Items.STONE_PICKAXE,1);}
        }
        var fields = colony.getServerBuildingManager().getBuildingExtensions(FarmField.class::isInstance);
        boolean complete = fields.size() <= MAX_FIELDS;
        for (final var extension : fields.stream().limit(MAX_FIELDS).toList())
        {
            final var field = (FarmField) extension;
            if (field.isTaken() && level.isLoaded(field.getPosition()) && buildings.get(field.getBuildingId()) instanceof BuildingFarmer farm
                  && staffed(level, farm))
            {
                final int width = 1 + field.getRadius(Direction.WEST) + field.getRadius(Direction.EAST);
                final int length = 1 + field.getRadius(Direction.NORTH) + field.getRadius(Direction.SOUTH);
                add(reserves, field.getSeed(), Math.min(MAX_PER_FIELD, width * length));
                add(seeds, field.getSeed(), Math.min(MAX_PER_FIELD, width * length));
            }
        }
        boolean treatsPatients = false;
        int breadServed = 0;
        int yesterday = 0;
        final int day = colony.getDay();
        for (final IBuilding building : buildings.values())
        {
            if (!staffed(level, building)) { continue; }
            treatsPatients |= building.getClass() == BuildingHospital.class;
            if (building.getClass() == BuildingCook.class && building.getModule(BuildingModules.STATS_MODULE) != null)
            {
                final var stats = building.getModule(BuildingModules.STATS_MODULE).getBuildingStatisticsManager();
                if (day > 0) { yesterday += Math.clamp(stats.getStatsInPeriod(SERVED_ITEMS, day - 1, day - 1), 0, 16_384); }
                breadServed += Math.clamp(stats.getStatsInPeriod(VERIFIED_BREAD, Math.max(0, day - 1), day), 0, 16_384);
            }
            for (final var herd : building.getModules(AnimalHerdingModule.class))
            {
                // The native module supplies alternative breeding items. Budget one pair using its first standard choice.
                herd.getBreedingItems().stream().filter(item -> standard(item.getItemStack())).findFirst()
                  .ifPresent(item -> add(reserves, item.getItemStack(), 2));
            }
            if (building.getClass() == BuildingLumberjack.class && ((BuildingLumberjack) building).shouldReplant())
            {
                for (final var worker : building.getAllAssignedCitizen())
                {
                    if (worker.getJob() instanceof JobLumberjack job && job.getTree() != null)
                    {
                        final var tree = job.getTree();
                        add(reserves, tree.getSapling(), tree.getStumpLocations().size());
                    }
                }
            }
        }
        if (treatsPatients)
        {
            colony.getCitizenManager().getCitizens().stream().limit(MAX_CITIZENS)
              .filter(citizen -> citizen.getCitizenDiseaseHandler() != null && citizen.getCitizenDiseaseHandler().getDisease() != null)
              .forEach(citizen -> citizen.getCitizenDiseaseHandler().getDisease().cureItems().stream().limit(16)
                .forEach(cure -> add(reserves, cure.getItemStack(), cure.getAmount())));
        }
        return new Review(Map.copyOf(reserves), breadServed, Map.copyOf(seeds), yesterday, complete);
    }

    static void served(final BuildingCook hut, final ItemStack stack, final int count)
    {
        if (count > 0 && !stack.isEmpty() && AutopilotConfig.get(hut.getColony(), AutopilotConfig.ADAPT_RESERVES))
        {
            final var module = hut.getModule(BuildingModules.STATS_MODULE);
            if (module != null) {
                if (stack.is(Items.BREAD)) { module.incrementBy(VERIFIED_BREAD, count); }
                if (com.minecolonies.api.util.FoodUtils.EDIBLE.test(stack)) { module.incrementBy(SERVED_ITEMS, count); }
            }
        }
    }

    private static boolean staffed(final ServerLevel level, final IBuilding building)
    {
        return building.getBuildingLevel() > 0 && !UpgradeDirector.tornDown(building) && level.isLoaded(building.getID())
          && building.getAllAssignedCitizen().stream().anyMatch(citizen -> citizen.getWorkBuilding() == building
            && citizen.getJob() != null && !citizen.isPaused()
            && (citizen.getCitizenDiseaseHandler() == null || !citizen.getCitizenDiseaseHandler().isSick())
            && citizen.getEntity().filter(entity -> entity.isAlive()).isPresent());
    }

    private static boolean standard(final ItemStack stack)
    {
        return !stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, new ItemStack(stack.getItem()));
    }

    static void add(final Map<Item, Integer> reserves, final ItemStack stack, final int count)
    {
        if (count > 0 && standard(stack))
        {
            reserves.merge(stack.getItem(), Math.min(MAX_PER_ITEM, count), (first, second) -> Math.min(MAX_PER_ITEM, first + second));
        }
    }
}
