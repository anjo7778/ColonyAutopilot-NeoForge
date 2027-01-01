// GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CraftingWorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingStoneSmeltery;
import com.minecolonies.core.colony.jobs.JobStoneSmeltery;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Keeps each additional Stone Smeltery employee on a dedicated native furnace and request queue. */
public final class NativeStoneSmelteryTeams
{
    public static final int MAX_FURNACES = 12;
    private static final int MAX_BUILDINGS = 320;

    private NativeStoneSmelteryTeams() {}

    public interface SavedFurnaces
    {
        Map<BlockPos, UUID> colonyautopilot$furnaceOwners();
    }

    private static Map<BlockPos, UUID> owners(final BuildingStoneSmeltery hut)
    {
        return ((SavedFurnaces) hut.getModule(BuildingModules.FURNACE)).colonyautopilot$furnaceOwners();
    }

    static int readySeats(final BuildingStoneSmeltery hut)
    {
        if (!(hut.getColony().getWorld() instanceof ServerLevel level)) { return 1; }
        final var module = hut.getModule(BuildingModules.FURNACE);
        if (module == null) { return 1; }
        final var sites = available(hut, level, module.getFurnaces());
        final var owners = owners(hut);
        final var roster = hut.getModule(BuildingModules.STONESMELTER_WORK).getAssignedCitizen();
        final boolean primaryHasFurnace = sites.stream().anyMatch(pos -> !owners.containsKey(pos)
          || !roster.isEmpty() && roster.getFirst().getUUID().equals(owners.get(pos)));
        if (!primaryHasFurnace) { return 1; }
        final long clean = sites.stream().filter(pos -> !owners.containsKey(pos) && emptyProcess(level, pos)).count();
        final long assigned = sites.stream().filter(pos -> owners.containsKey(pos)
          && roster.stream().skip(1).anyMatch(worker -> worker.getUUID().equals(owners.get(pos)))).count();
        final boolean reserveClean = sites.stream().filter(pos -> !owners.containsKey(pos)).allMatch(pos -> emptyProcess(level, pos))
          && (roster.isEmpty() || !owners.containsValue(roster.getFirst().getUUID()));
        return 1 + (int) assigned + Math.max(0, (int) clean - (reserveClean ? 1 : 0));
    }

    private static List<BlockPos> available(final BuildingStoneSmeltery hut, final ServerLevel level, final List<BlockPos> registered)
    {
        final var colony = hut.getColony();
        final var buildings = colony.getServerBuildingManager().getBuildings();
        if (registered.size() > MAX_FURNACES || buildings.size() > MAX_BUILDINGS || buildings.get(hut.getID()) != hut
              || hut.isDeconstructed() || !level.isLoaded(hut.getID()))
        {
            return List.of();
        }
        final var corners = hut.getCorners();
        final BlockPos min = corners.getA();
        final BlockPos max = corners.getB();
        final var foreignFurnaces = new HashSet<BlockPos>();
        for (final var other : buildings.values())
        {
            final var foreign = other == hut ? null : other.getModule(BuildingModules.FURNACE);
            if (foreign == null) { continue; }
            final var positions = foreign.getFurnaces();
            if (positions.size() > MAX_FURNACES * 4) { return List.of(); }
            foreignFurnaces.addAll(positions);
        }
        final var protections = ProtectedZones.footprintsFor(colony);
        return registered.stream().distinct().filter(pos -> pos.getX() >= min.getX() && pos.getX() <= max.getX()
          && pos.getY() >= min.getY() && pos.getY() <= max.getY() && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ()
          && level.isLoaded(pos) && level.getBlockState(pos).is(Blocks.FURNACE) && level.getBlockEntity(pos) instanceof FurnaceBlockEntity
          && IColonyManager.getInstance().getColonyByPosFromWorld(level, pos) == colony
          && protections.stream().noneMatch(box -> box.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()))
          && !foreignFurnaces.contains(pos)).sorted().toList();
    }

    private static boolean emptyProcess(final ServerLevel level, final BlockPos pos)
    {
        return level.getBlockEntity(pos) instanceof FurnaceBlockEntity furnace
          && furnace.getItem(0).isEmpty() && furnace.getItem(2).isEmpty();
    }

    private static void claimIdleFurnaces(final BuildingStoneSmeltery hut, final List<ICitizenData> roster, final ServerLevel level,
      final List<BlockPos> sites, final Map<BlockPos, UUID> owners)
    {
        final int limit = Math.min(roster.size(), StoneSmelteryTeamStaffing.workingLimit(hut));
        if (sites.isEmpty()) { return; }
        boolean changed = owners.entrySet().removeIf(entry -> sites.contains(entry.getKey()) && emptyProcess(level, entry.getKey())
          && unusedOwner(entry.getValue(), roster, limit));
        final UUID primary = roster.getFirst().getUUID();
        final var unclaimed = sites.stream().filter(pos -> !owners.containsKey(pos)).toList();
        final BlockPos reserve = owners.containsValue(primary) || unclaimed.isEmpty() ? null
          : unclaimed.stream().filter(pos -> !emptyProcess(level, pos)).findFirst().orElseGet(unclaimed::getFirst);
        for (int seat = 1; seat < limit; seat++)
        {
            final UUID resident = roster.get(seat).getUUID();
            if (owners.containsValue(resident)) { continue; }
            final var vacant = unclaimed.stream().filter(pos -> !pos.equals(reserve)
              && !owners.containsKey(pos) && emptyProcess(level, pos)).findFirst().orElse(null);
            if (vacant != null && owners.size() < MAX_FURNACES)
            {
                owners.put(vacant, resident);
                changed = true;
            }
        }
        if (changed) { hut.markDirty(); }
    }

    private static boolean unusedOwner(final UUID owner, final List<ICitizenData> roster, final int limit)
    {
        for (int seat = 0; seat < roster.size(); seat++)
        {
            final var worker = roster.get(seat);
            if (worker.getUUID().equals(owner))
            {
                return seat >= limit && (!(worker.getJob() instanceof JobStoneSmeltery job) || idle(job));
            }
        }
        return true;
    }

    private static boolean idle(final JobStoneSmeltery job)
    {
        return job.getAssignedTasksFromDataStore().isEmpty() && job.getTaskQueue().isEmpty();
    }

    public static List<BlockPos> furnaces(final BuildingStoneSmeltery hut, final ICitizenData citizen, final List<BlockPos> nativeFurnaces)
    {
        if (!StoneSmelteryTeamStaffing.guardsWork(hut)) { return nativeFurnaces; }
        final var roster = hut.getModule(BuildingModules.STONESMELTER_WORK).getAssignedCitizen();
        final var owners = owners(hut);
        if (roster.size() <= 1 && owners.isEmpty()) { return nativeFurnaces; }
        if (citizen == null || citizen.getWorkBuilding() != hut || !(citizen.getJob() instanceof JobStoneSmeltery job)
              || !(hut.getColony().getWorld() instanceof ServerLevel level) || !roster.contains(citizen))
        {
            return List.of();
        }
        final var sites = available(hut, level, nativeFurnaces);
        claimIdleFurnaces(hut, roster, level, sites, owners);
        if (roster.getFirst() == citizen)
        {
            if (owners.isEmpty() && !StoneSmelteryTeamStaffing.enabled(hut.getColony())) { return nativeFurnaces; }
            return sites.stream().filter(pos -> !owners.containsKey(pos) || citizen.getUUID().equals(owners.get(pos))).toList();
        }
        if ((!StoneSmelteryTeamStaffing.enabled(hut.getColony()) || roster.indexOf(citizen) >= StoneSmelteryTeamStaffing.workingLimit(hut))
              && idle(job))
        {
            return List.of();
        }
        return sites.stream().filter(pos -> citizen.getUUID().equals(owners.get(pos))).toList();
    }

    public static boolean mayUse(final BuildingStoneSmeltery hut, final ICitizenData citizen, final BlockPos furnace)
    {
        if (!StoneSmelteryTeamStaffing.guardsWork(hut)) { return true; }
        final var module = hut.getModule(BuildingModules.FURNACE);
        return module != null && furnaces(hut, citizen, module.getFurnaces()).contains(furnace);
    }

    public static List<ICitizenData> eligible(final CraftingWorkerBuildingModule module, final List<ICitizenData> residents,
      final IRequest<? extends PublicCrafting> request)
    {
        if (!(module.getBuilding() instanceof BuildingStoneSmeltery hut) || !StoneSmelteryTeamStaffing.supported(hut, module)
              || residents.size() < 2 || !StoneSmelteryTeamStaffing.guardsWork(hut))
        {
            return residents;
        }
        // Re-evaluating an already scheduled leaf must keep its native owner.
        final var prior = residents.stream().filter(worker -> owns(worker, request)).findFirst().orElse(null);
        if (prior != null) { return List.of(prior); }
        final var primary = residents.getFirst();
        final int limit = Math.min(residents.size(), StoneSmelteryTeamStaffing.workingLimit(hut));
        if (limit <= 1 || !(hut.getColony().getWorld() instanceof ServerLevel level) || !CooperationDirector.canSchedule(hut.getColony(), level))
        {
            return List.of(primary);
        }
        final var furnaceModule = hut.getModule(BuildingModules.FURNACE);
        final var work = request.getRequest();
        final var recipe = exactRecipe(hut, level, work);
        if (recipe == null || furnaceModule == null) { return List.of(primary); }
        final var input = recipe.getCleanedInput().getFirst().getItemStack();
        final var vanilla = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(input), level).orElseThrow();
        final long ticks = (long) vanilla.value().getCookingTime() * work.getCount();
        final List<ICitizenData> ready = new ArrayList<>();
        ready.add(primary);
        for (int seat = 1; seat < limit; seat++)
        {
            final var citizen = residents.get(seat);
            if (!(citizen.getJob() instanceof JobStoneSmeltery job) || !idle(job) || citizen.isPaused() || citizen.getSaturation() < 6
                  || citizen.getCitizenDiseaseHandler() != null && citizen.getCitizenDiseaseHandler().isSick()
                  || citizen.getEntity().filter(entity -> entity.isAlive()).isEmpty()
                  || WorkforceDirector.protectedEmployment(hut.getColony(), citizen))
            {
                continue;
            }
            final var sites = furnaces(hut, citizen, furnaceModule.getFurnaces());
            if (sites.size() != 1 || !emptyProcess(level, sites.getFirst())) { continue; }
            final var furnace = (FurnaceBlockEntity) level.getBlockEntity(sites.getFirst());
            final var currentFuel = furnace.getItem(1);
            long availableFuel = burnTime(currentFuel, input, work.getStack(), hut);
            if (!currentFuel.isEmpty() && availableFuel == 0) { continue; }
            int inputs = 0;
            final var inventory = citizen.getInventory();
            for (int slot = 0; slot < inventory.getSlots(); slot++)
            {
                final var stack = inventory.getStackInSlot(slot);
                if (ItemStack.isSameItemSameComponents(input, stack)) { inputs += stack.getCount(); }
                availableFuel += burnTime(stack, input, work.getStack(), hut);
            }
            if (inputs >= work.getCount() && availableFuel >= ticks) { ready.add(citizen); }
        }
        return List.copyOf(ready);
    }

    private static boolean owns(final ICitizenData citizen, final IRequest<? extends PublicCrafting> request)
    {
        return citizen.getJob() instanceof JobStoneSmeltery job && (job.getAssignedTasksFromDataStore().contains(request.getId())
          || job.getTaskQueue().contains(request.getId()));
    }

    private static IRecipeStorage exactRecipe(final BuildingStoneSmeltery hut, final ServerLevel level, final PublicCrafting request)
    {
        if (request.getCount() <= 0 || request.getCount() > 64 || request.getRecipeID() == null) { return null; }
        final var crafting = hut.getModule(BuildingModules.STONESMELTER_SMELTING);
        if (crafting == null || !crafting.getRecipes().contains(request.getRecipeID()) || crafting.isDisabled(request.getRecipeID())) { return null; }
        final var recipe = IColonyManager.getInstance().getRecipeManager().getRecipe(request.getRecipeID());
        if (recipe == null || recipe.getIntermediate() != Blocks.FURNACE || recipe.getCleanedInput().size() != 1
              || recipe.getCleanedInput().getFirst().getAmount() != 1 || recipe.getPrimaryOutput().getCount() != 1
              || !ItemStack.isSameItemSameComponents(recipe.getPrimaryOutput(), request.getStack())
              || !recipe.getAlternateOutputs().isEmpty() || recipe.getLootTable() != null
              || !recipe.getCraftingToolsAndSecondaryOutputs().isEmpty() || recipe.getRequiredTool() != ModEquipmentTypes.none.get())
        {
            return null;
        }
        final var input = recipe.getCleanedInput().getFirst().getItemStack();
        final var registered = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(input), level).orElse(null);
        return registered != null && ItemStack.matches(registered.value().getResultItem(level.registryAccess()), recipe.getPrimaryOutput())
          ? recipe : null;
    }

    private static long burnTime(final ItemStack fuel, final ItemStack input, final ItemStack output, final BuildingStoneSmeltery hut)
    {
        if (fuel.isEmpty() || ItemStack.isSameItemSameComponents(fuel, input) || ItemStack.isSameItemSameComponents(fuel, output)) { return 0; }
        return hut.getModule(BuildingModules.FURNACE).isAllowedFuel(fuel)
          ? (long) fuel.getCount() * Math.max(0, fuel.getBurnTime(RecipeType.SMELTING)) : 0;
    }
}
