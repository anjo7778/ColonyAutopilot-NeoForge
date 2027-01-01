// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.util.ItemStackUtils;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingComposter;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingDeliveryman;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingHospital;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingWareHouse;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.jobs.JobComposter;
import com.minecolonies.core.colony.jobs.JobHealer;
import com.minecolonies.core.colony.jobs.JobLumberjack;
import com.minecolonies.core.colony.jobs.JobMiner;
import com.minecolonies.core.colony.jobs.JobSmelter;
import com.minecolonies.core.tileentities.TileEntityBarrel;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;

import java.util.List;
import java.util.function.Predicate;

/** Read-only observations from the native jobs with distinct work areas or delivery links. */
final class NativeWorkplaceReadiness
{
    record Reading(boolean ready, String detail) {}

    private NativeWorkplaceReadiness() {}

    static Reading inspect(final ServerLevel level, final IBuilding hut, final boolean previouslyProduced)
    {
        final Reading greenhouse = GreenhouseReadiness.inspect(level, hut);
        if (greenhouse != null) { return greenhouse; }
        final Class<?> type = hut.getClass();
        final Class<?> profession;
        if (type == BuildingLumberjack.class) { profession = JobLumberjack.class; }
        else if (type == BuildingMiner.class) { profession = JobMiner.class; }
        else if (type == BuildingSmeltery.class) { profession = JobSmelter.class; }
        else if (type == BuildingDeliveryman.class) { profession = JobDeliveryman.class; }
        else if (type == BuildingHospital.class) { profession = JobHealer.class; }
        else if (hut instanceof BuildingComposter) { profession = JobComposter.class; }
        else { return null; }

        final String style = ColonyStylePolicy.recordedPackHold(hut);
        if (style != null) { return held(style); }
        if (!ColonyPlanning.unlocked(hut.getColony(), hut.getBuildingType().getBuildingBlock(), hut.getBuildingLevel()))
        {
            return held("is research-locked");
        }
        final List<ICitizenData> assigned = hut.getAllAssignedCitizen().stream().limit(8).filter(citizen -> citizen.getWorkBuilding() == hut
          && citizen.getJob() != null && (profession == JobComposter.class ? profession.isInstance(citizen.getJob())
            : citizen.getJob().getClass() == profession)).toList();
        if (assigned.isEmpty()) { return held("needs an assigned native worker"); }
        final var active = assigned.stream().filter(citizen -> SpecialistReadiness.activeWorker(level, citizen) && citizen.getSaturation() >= 6).toList();
        if (active.isEmpty()) { return held("needs an available, healthy and fed native worker"); }

        return switch (hut)
        {
            case BuildingLumberjack forester -> forestry(level, forester, active, previouslyProduced);
            case BuildingMiner mine -> mining(level, mine, active);
            case BuildingSmeltery smeltery -> smelting(level, smeltery);
            case BuildingDeliveryman courier -> delivery(level, courier, active);
            case BuildingHospital hospital -> hospital(level, hospital);
            case BuildingComposter composter -> composting(level, composter, previouslyProduced);
            default -> null;
        };
    }

    private static Reading forestry(final ServerLevel level, final BuildingLumberjack hut, final List<ICitizenData> workers,
      final boolean previouslyProduced)
    {
        final var equipped = workers.stream().filter(worker -> GatheringSources.hasEquipment(worker.getInventory(), ModEquipmentTypes.axe.get(),
          hut.getMaxEquipmentLevel())).toList();
        if (equipped.isEmpty()) { return held("needs a compatible axe"); }
        final BlockPos first = hut.getStartRestriction();
        final BlockPos last = hut.getEndRestriction();
        if (hut.shouldRestrict() && (first == null || last == null || !level.isLoaded(first) || !level.isLoaded(last)))
        {
            return held("needs its configured native forestry area loaded");
        }
        for (final var worker : equipped)
        {
            final var tree = ((JobLumberjack) worker.getJob()).getTree();
            final BlockPos log = tree != null && tree.isTree() && tree.hasLogs() ? tree.peekNextLog() : null;
            if (log != null && level.isLoaded(log) && level.getBlockState(log).is(BlockTags.LOGS))
            {
                final var sapling = tree.getSapling();
                final boolean restock = hut.shouldReplant() && sapling != null && !sapling.isEmpty() && EmergencySupplies.count(hut,
                  stack -> ItemStack.isSameItemSameComponents(sapling, stack)) == 0;
                return ready(restock ? "native timber selected, no matching replanting sapling in observed stock"
                  : "native timber selected in a loaded area");
            }
        }
        return previouslyProduced ? ready("equipped and waiting for the next loaded native tree")
          : held("waiting for the Forester to select loaded native timber");
    }

    private static Reading mining(final ServerLevel level, final BuildingMiner hut, final List<ICitizenData> workers)
    {
        if (workers.stream().noneMatch(worker -> GatheringSources.hasEquipment(worker.getInventory(), ModEquipmentTypes.pickaxe.get(),
              hut.getMaxEquipmentLevel()))) { return held("needs a compatible pickaxe"); }
        final BlockPos shaft = hut.getLadderLocation();
        if (shaft == null || !level.isLoaded(shaft)) { return held("needs its native shaft entrance loaded"); }
        return route(level, hut.getID(), shaft) ? ready("equipped Miner with a loaded native shaft approach")
          : held("native shaft entrance walking route unverified");
    }

    private static Reading smelting(final ServerLevel level, final BuildingSmeltery hut)
    {
        final var module = hut.getModule(BuildingModules.FURNACE);
        if (module == null) { return held("needs a registered native furnace"); }
        final var sites = module.getFurnaces().stream().limit(16).filter(level::isLoaded).filter(pos ->
          level.getBlockState(pos).is(Blocks.FURNACE) && level.getBlockEntity(pos) instanceof FurnaceBlockEntity).toList();
        if (sites.isEmpty()) { return held("needs a loaded registered native furnace"); }
        if (sites.stream().limit(2).noneMatch(pos -> route(level, hut.getID(), pos)))
        {
            return held("the registered furnace walking route is unverified");
        }
        final var disabledOres = hut.getModule(BuildingModules.ITEMLIST_ORE);
        final Predicate<ItemStack> input = stack -> !stack.isEmpty() && disabledOres != null && !disabledOres.isItemInList(new ItemStorage(stack))
          && !IColonyManager.getInstance().getCompatibilityManager().isBreakableOre(stack) && ItemStackUtils.IS_SMELTABLE.test(stack)
          && level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(stack), level).isPresent();
        final boolean processing = sites.stream().map(level::getBlockEntity).filter(FurnaceBlockEntity.class::isInstance)
          .map(FurnaceBlockEntity.class::cast).anyMatch(furnace -> input.test(furnace.getItem(0))
            && furnace.getBlockState().getValue(AbstractFurnaceBlock.LIT));
        if (processing) { return ready("a registered furnace is processing native input"); }
        if (EmergencySupplies.count(hut, stack -> module.isAllowedFuel(stack) && stack.getBurnTime(RecipeType.SMELTING) > 0) == 0)
        {
            return held("needs approved furnace fuel in observed stock");
        }
        return EmergencySupplies.count(hut, input) > 0 ? ready("loaded furnace with observed native input and approved fuel")
          : held("waiting for observed native smelting input");
    }

    private static Reading delivery(final ServerLevel level, final BuildingDeliveryman hut, final List<ICitizenData> workers)
    {
        for (final var worker : workers)
        {
            final var job = (JobDeliveryman) worker.getJob();
            if (!(job.findWareHouse() instanceof BuildingWareHouse warehouse) || warehouse.getColony() != hut.getColony()
                  || warehouse.getBuildingLevel() == 0 || warehouse.isDeconstructed() || !level.isLoaded(warehouse.getID())) { continue; }
            final var link = warehouse.getModule(CourierAssignmentModule.class);
            if (link != null && link.hasAssignedCitizen(worker) && warehouse.getContainers().stream().limit(64)
                  .anyMatch(pos -> level.isLoaded(pos) && level.getBlockEntity(pos) instanceof TileEntityRack)
                  && route(level, hut.getID(), warehouse.getID()))
            {
                return ready("loaded walking route to the linked native Warehouse rack");
            }
        }
        return held("needs a linked native Warehouse with a loaded rack and verified walking route");
    }

    private static Reading hospital(final ServerLevel level, final BuildingHospital hut)
    {
        if (patientBeds(level, hut, false) == 0) { return held("needs a reachable registered native patient bed"); }
        final var manager = hut.getColony().getCitizenManager();
        for (final var admitted : hut.getPatients().stream().limit(16).toList())
        {
            final var patient = manager.getCivilian(admitted.getId());
            final var disease = patient == null || patient.getCitizenDiseaseHandler() == null
              ? null : patient.getCitizenDiseaseHandler().getDisease();
            if (disease != null && disease.cureItems().size() > 16) { return held("patient remedy list exceeds the observation limit"); }
            if (disease != null && disease.cureItems().stream().anyMatch(cure -> shortage(hut, cure)))
            {
                return held("awaiting native remedies for an admitted patient");
            }
        }
        return ready("staffed native Hospital with a reachable patient bed");
    }

    private static Reading composting(final ServerLevel level, final BuildingComposter hut, final boolean previouslyProduced)
    {
        final var allowed = hut.getModule(BuildingModules.ITEMLIST_COMPOSTABLE);
        if (allowed == null || hut.getModule(BuildingModules.COMPOSTER_SETTINGS) == null)
        {
            return held("needs the native compostable inputs and composter settings modules");
        }
        final var barrels = hut.getBarrels().stream().limit(8).filter(level::isLoaded).map(level::getBlockEntity)
          .filter(TileEntityBarrel.class::isInstance).map(TileEntityBarrel.class::cast).toList();
        if (barrels.isEmpty()) { return held("needs a loaded registered native compost barrel"); }
        final var reachable = barrels.stream().limit(2).filter(barrel -> route(level, hut.getID(), barrel.getBlockPos())).toList();
        if (reachable.isEmpty()) { return held("native compost barrel walking route unverified"); }
        if (reachable.stream().anyMatch(barrel -> barrel.checkIfWorking() || barrel.isDone()))
        {
            return ready("reachable native barrel is processing a paid batch or holding finished compost");
        }
        if (previouslyProduced) { return ready("reachable native barrel, waiting for the next batch"); }
        final var recipes = IColonyManager.getInstance().getCompatibilityManager().getCopyOfCompostRecipes();
        final boolean feed = EmergencySupplies.count(hut, stack -> recipes.containsKey(stack.getItem())
          && allowed.isItemInList(new ItemStorage(stack))) > 0;
        return feed ? ready("reachable native barrel and observed approved compost feed") : held("awaiting approved native compost feed");
    }

    static boolean shortage(final IBuilding hut, final ItemStorage cure)
    {
        return EmergencySupplies.count(hut, item -> ItemStack.isSameItemSameComponents(item, cure.getItemStack())) < cure.getAmount();
    }

    static int patientBeds(final ServerLevel level, final BuildingHospital hospital, final boolean vacant)
    {
        int reachable = 0;
        for (final BlockPos bed : hospital.getBedList().stream().limit(8).toList())
        {
            if (!level.isLoaded(bed)) { continue; }
            final var block = level.getBlockState(bed);
            if (block.getBlock() instanceof BedBlock && (!vacant || !block.getValue(BedBlock.OCCUPIED)) && route(level, hospital.getID(), bed))
            {
                reachable++;
            }
        }
        return reachable;
    }

    static boolean route(final ServerLevel level, final BlockPos from, final BlockPos to)
    {
        if (!TickBudget.optional()) { return false; }
        TickBudget.spend(16);
        return from.equals(to) ? Direction.Plane.HORIZONTAL.stream().anyMatch(direction -> HousingCommutes.standable(level,
          from.relative(direction))) : HousingCommutes.route(level, from, to).isPresent();
    }

    private static Reading held(final String reason) { return new Reading(false, reason); }

    private static Reading ready(final String reason) { return new Reading(true, reason); }
}
