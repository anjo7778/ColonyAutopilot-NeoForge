// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.equipment.registry.EquipmentTypeEntry;
import com.minecolonies.api.util.constant.StatisticsConstants;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery;
import com.minecolonies.core.colony.jobs.JobMiner;
import com.minecolonies.core.colony.jobs.JobSmelter;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/** Limits new Autopilot tool choices; never changes a citizen's existing equipment or native recipes. */
final class ToolProgression
{
    private static final int MAX_HUTS = 512;
    private static final int MAX_SLOTS = 3072;
    private static final String FURNACE = "colonyautopilot:founding_furnace";
    private static final String FURNACE_OWNER = "colonyautopilot:founding_furnace_hall";

    record Readiness(boolean metal, String reason) {}

    private ToolProgression() {}

    private static List<EquipmentTypeEntry> workingTypes()
    {
        return List.of(ModEquipmentTypes.axe.get(), ModEquipmentTypes.pickaxe.get(), ModEquipmentTypes.shovel.get(), ModEquipmentTypes.hoe.get());
    }

    static boolean workingTool(final ItemStack stack)
    {
        return !stack.isEmpty() && stack.getItem() instanceof TieredItem
          && workingTypes().stream().anyMatch(kind -> kind.checkIsEquipment(stack));
    }

    static boolean basic(final ItemStack stack)
    {
        if (!workingTool(stack)) { return false; }
        final var tier = ((TieredItem) stack.getItem()).getTier();
        final var kinds = workingTypes().stream().filter(kind -> kind.checkIsEquipment(stack)).toList();
        if (kinds.stream().anyMatch(kind -> kind.getMiningLevel(stack) < 0 || kind.getMiningLevel(stack) > 1)) { return false; }
        if (tier == Tiers.WOOD || tier == Tiers.STONE) { return true; }
        // A native low level alone is insufficient: gold also uses level zero.
        // Registered repair materials let a custom tier prove a wood/stone equivalent.
        final ItemStack[] repair = tier.getRepairIngredient().getItems();
        return repair.length > 0 && Arrays.stream(repair).allMatch(item -> item.is(ItemTags.PLANKS)
          || item.is(ItemTags.STONE_TOOL_MATERIALS));
    }

    static boolean allows(final IColony colony, final ItemStack stack)
    {
        return !workingTool(stack) || basic(stack) || readiness(colony).metal();
    }

    static boolean waitingForMetal(final IColony colony, final com.minecolonies.api.colony.requestsystem.requestable.Tool request)
    {
        return workingTypes().contains(request.getEquipmentType()) && !readiness(colony).metal();
    }

    static String hold(final IColony colony, final ItemStack stack)
    {
        if (!workingTool(stack) || basic(stack)) { return null; }
        final var ready = readiness(colony);
        if (ready.metal()) { return null; }
        return "Tool progression · " + BuiltInRegistries.ITEM.getKey(stack.getItem())
          + " has no verified wood/stone equivalent; " + ready.reason();
    }

    static List<Item> reserveTools(final IColony colony)
    {
        return readiness(colony).metal()
          ? List.of(Items.IRON_AXE, Items.IRON_PICKAXE, Items.IRON_SHOVEL, Items.IRON_HOE)
          : List.of(Items.STONE_AXE, Items.STONE_PICKAXE, Items.STONE_SHOVEL, Items.STONE_HOE);
    }

    static Readiness readiness(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)) { return held("the colony world is unavailable"); }
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        if (buildings.size() > MAX_HUTS) { return held("the mining/smelting observation exceeds its bounded scan"); }
        final boolean miner = buildings.stream().filter(BuildingMiner.class::isInstance)
          .anyMatch(hut -> staffed(level, hut, JobMiner.class));
        if (!miner) { return held("wood/stone tools until a completed Mine has an available Miner"); }
        // This is native colony history, not a claim about one ingot's origin. It also
        // works in existing saves created before Autopilot's per-Mine block counter.
        if (colony.getStatisticsManager().getStatTotal(StatisticsConstants.ORES_MINED) <= 0)
        {
            return held("wood/stone tools until native mining has produced ore");
        }
        for (final var hut : buildings)
        {
            if (!(hut instanceof BuildingSmeltery) || !staffed(level, hut, JobSmelter.class)) { continue; }
            final var module = hut.getModule(BuildingModules.FURNACE);
            if (module == null) { continue; }
            final var supplies = new java.util.ArrayList<IItemHandler>();
            supplies.add(hut.getItemHandlerCap());
            hut.getAllAssignedCitizen().stream().limit(8).filter(worker -> worker.getJob() instanceof JobSmelter)
              .forEach(worker -> supplies.add(worker.getInventory()));
            final var statistics = hut.getModule(BuildingStatisticsModule.class);
            final boolean producedIron = statistics != null && statistics.getBuildingStatisticsManager()
              .getStatTotal(StatisticsConstants.ITEMS_SMELTED_DETAIL + ";minecraft:iron_ingot") > 0;
            for (final var at : module.getFurnaces().stream().limit(16).toList())
            {
                if (level.isLoaded(at) && level.getBlockState(at).is(Blocks.FURNACE)
                  && level.getBlockEntity(at) instanceof FurnaceBlockEntity furnace
                  && (ironRoute(level, furnace, supplies) || producedIron && buildings.stream().filter(building ->
                    building.getBuildingLevel() > 0 && !building.isDeconstructed() && level.isLoaded(building.getID()))
                    .anyMatch(building -> has(building.getItemHandlerCap(), stack -> stack.is(Items.IRON_INGOT)))))
                {
                    return new Readiness(true, "native ore mining and a staffed iron furnace with real supplies");
                }
            }
        }
        final var hall = colony.getServerBuildingManager().getTownHall();
        if (hall != null && level.isLoaded(hall.getID()) && level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack
          && rack.getPersistentData().contains(FURNACE))
        {
            final var at = BlockPos.of(rack.getPersistentData().getLong(FURNACE));
            if (level.isLoaded(at) && level.getBlockState(at).is(Blocks.FURNACE)
              && level.getBlockEntity(at) instanceof FurnaceBlockEntity furnace
              && furnace.getPersistentData().contains(FURNACE_OWNER)
              && furnace.getPersistentData().getLong(FURNACE_OWNER) == hall.getID().asLong()
              && ironRoute(level, furnace, List.of(rack.getInventory())))
            {
                return new Readiness(true, "native ore mining and an owned paid founding iron furnace");
            }
        }
        return held("wood/stone tools until a registered iron furnace has usable input and fuel or real iron stock");
    }

    private static boolean staffed(final ServerLevel level, final IBuilding hut, final Class<?> job)
    {
        if (hut.getBuildingLevel() <= 0 || hut.isDeconstructed() || !level.isLoaded(hut.getID())
          || ColonyStylePolicy.recordedPackHold(hut) != null
          || !ColonyPlanning.unlocked(hut.getColony(), hut.getBuildingType().getBuildingBlock(), hut.getBuildingLevel())) { return false; }
        return hut.getAllAssignedCitizen().stream().limit(8).anyMatch(worker -> worker.getWorkBuilding() == hut
          && job.isInstance(worker.getJob()) && SpecialistReadiness.activeWorker(level, worker) && worker.getSaturation() >= 6);
        // Do not require a missing higher-tier pickaxe before permitting that very upgrade.
    }

    private static boolean ironRoute(final ServerLevel level, final FurnaceBlockEntity furnace, final List<IItemHandler> supplies)
    {
        if (furnace.getItem(2).is(Items.IRON_INGOT) || supplies.stream().anyMatch(stock -> has(stock, stack -> stack.is(Items.IRON_INGOT)))) { return true; }
        final var input = furnace.getItem(0);
        if (!input.isEmpty() && !FoundingSmelting.smeltsInto(level, input, Items.IRON_INGOT)) { return false; }
        final boolean ore = FoundingSmelting.smeltsInto(level, input, Items.IRON_INGOT)
          || supplies.stream().anyMatch(stock -> has(stock, stack -> FoundingSmelting.smeltsInto(level, stack, Items.IRON_INGOT)));
        final boolean fuel = furnace.getBlockState().getValue(AbstractFurnaceBlock.LIT)
          || furnace.getItem(1).getBurnTime(RecipeType.SMELTING) > 0
          || supplies.stream().anyMatch(stock -> has(stock, stack -> stack.getBurnTime(RecipeType.SMELTING) > 0));
        return ore && fuel;
    }

    private static boolean has(final IItemHandler inventory, final Predicate<ItemStack> matches)
    {
        if (inventory == null || inventory.getSlots() > MAX_SLOTS) { return false; }
        for (int slot = 0; slot < inventory.getSlots(); slot++)
        {
            final var stack = inventory.getStackInSlot(slot);
            if (!stack.isEmpty() && matches.test(stack)) { return true; }
        }
        return false;
    }

    private static Readiness held(final String reason) { return new Readiness(false, reason); }
}
