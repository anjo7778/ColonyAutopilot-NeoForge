// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.blocks.AbstractBlockMinecoloniesRack;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.jobs.registry.JobEntry;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.resolver.IRequestResolver;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.tileentities.AbstractTileEntityRack;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBaker;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBlacksmith;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFletcher;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMechanic;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingStonemason;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingStoneSmeltery;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import com.minecolonies.core.colony.jobs.JobBaker;
import com.minecolonies.core.colony.jobs.JobBlacksmith;
import com.minecolonies.core.colony.jobs.JobFletcher;
import com.minecolonies.core.colony.jobs.JobMechanic;
import com.minecolonies.core.colony.jobs.JobSawmill;
import com.minecolonies.core.colony.jobs.JobStonemason;
import com.minecolonies.core.colony.jobs.JobStoneSmeltery;
import com.minecolonies.core.colony.requestsystem.resolvers.PublicWorkerCraftingRequestResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Routes eligible work through native public crafting resolvers with independent stocked workshops. */
public final class NativeProfessionTeams
{
    private static final String TASK_PREFIX = "workshop-request/";
    private static final int MAX_BUILDINGS = 512;
    private static final int MAX_RECIPES = 64;
    private static final int MAX_BACKLOG = 16;
    private static final int MAX_CONTAINERS = 8;
    private static final int MAX_FURNACES = 8;
    private static final int MAX_ROUTINGS_PER_REVIEW = 128;
    private static final int BACKLOG_COST = 24;
    private static final int MATERIAL_WAIT_COST = 32;
    private static final Map<ColonyId, Review> REVIEWS = new HashMap<>();

    private enum Profession
    {
        SAWMILL(BuildingSawmill.class, BuildingSawmill.CraftingModule.class, JobSawmill.class, "Sawmills"),
        STONEMASON(BuildingStonemason.class, BuildingStonemason.CraftingModule.class, JobStonemason.class, "Stonemasons"),
        BLACKSMITH(BuildingBlacksmith.class, BuildingBlacksmith.CraftingModule.class, JobBlacksmith.class, "Blacksmiths"),
        FLETCHER(BuildingFletcher.class, BuildingFletcher.CraftingModule.class, JobFletcher.class, "Fletchers"),
        BAKER(BuildingBaker.class, BuildingBaker.CraftingModule.class, JobBaker.class, "Bakers"),
        MECHANIC(BuildingMechanic.class, BuildingMechanic.CraftingModule.class, JobMechanic.class, "Mechanics"),
        STONE_SMELTERY(BuildingStoneSmeltery.class, BuildingStoneSmeltery.SmeltingModule.class, JobStoneSmeltery.class, "Stone Smelteries");

        final Class<? extends AbstractBuilding> building;
        final Class<? extends AbstractCraftingBuildingModule> module;
        final Class<? extends AbstractJobCrafter<?, ?>> worker;
        final String label;

        Profession(final Class<? extends AbstractBuilding> building, final Class<? extends AbstractCraftingBuildingModule> module,
          final Class<? extends AbstractJobCrafter<?, ?>> worker, final String label)
        {
            this.building = building;
            this.module = module;
            this.worker = worker;
            this.label = label;
        }

        static Profession forBuilding(final Class<?> type)
        {
            for (final var profession : values())
            {
                if (profession.building == type)
                {
                    return profession;
                }
            }
            return null;
        }
    }

    private record Workshop(AbstractBuilding building, AbstractCraftingBuildingModule module,
                            ICitizenData worker, AbstractJobCrafter<?, ?> job, Profession profession, Set<BlockPos> containers, Set<BlockPos> furnaces) {}
    private record Routing(JobEntry job, IToken<?> request) {}
    private record Review(long checkedAt, int buildings, Map<BlockPos, Workshop> workshops,
                          Map<Routing, Map<BlockPos, Integer>> routing, List<String> lines) {}

    private static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_WORKSHOPS);
    }

    public static int suitability(final int nativeMetric, final IRequestResolver<?> resolver, final IRequestManager manager,
      final IRequest<? extends IDeliverable> request)
    {
        if (!(resolver instanceof PublicWorkerCraftingRequestResolver publicCrafting)
              || !(manager.getColony().getWorld() instanceof ServerLevel level)
              || !enabled(manager.getColony()) || !CooperationDirector.canSchedule(manager.getColony(), level))
        {
            return nativeMetric;
        }
        final IColony colony = manager.getColony();
        final var review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        if (review == null || review.workshops().size() < 2 || review.buildings() != colony.getServerBuildingManager().getBuildings().size()
              || level.getGameTime() < review.checkedAt()
              || level.getGameTime() - review.checkedAt() > AutopilotConfig.get(colony, AutopilotConfig.COOP_REVIEW_TICKS) + 80L)
        {
            return nativeMetric;
        }
        final BlockPos position = resolver.getLocation().getInDimensionLocation();
        final var workshop = review.workshops().get(position);
        if (workshop == null || workshop.job().getJobRegistryEntry() != publicCrafting.getJobEntry())
        {
            return nativeMetric;
        }
        final var key = new Routing(publicCrafting.getJobEntry(), request.getId());
        if (review.routing().size() >= MAX_ROUTINGS_PER_REVIEW && !review.routing().containsKey(key))
        {
            return nativeMetric;
        }
        final var penalty = review.routing().computeIfAbsent(key, ignored -> penalties(colony, level, review, workshop.profession(), request));
        return (int) Math.min(Integer.MAX_VALUE, (long) nativeMetric + penalty.getOrDefault(position, 0));
    }

    private static Map<BlockPos, Integer> penalties(final IColony colony, final ServerLevel level, final Review review, final Profession profession,
      final IRequest<? extends IDeliverable> request)
    {
        if (request.getRequest().getCount() <= 0 || request.getRequest().getCount() > 256)
        {
            return Map.of();
        }
        final var scoring = new HashMap<BlockPos, Integer>();
        for (final var candidate : review.workshops().values())
        {
            if (candidate.profession() != profession)
            {
                continue;
            }
            if (!TickBudget.has() || !stillIndependent(colony, candidate, level) || candidate.module().getRecipes().size() > MAX_RECIPES)
            {
                return Map.of();
            }
            TickBudget.spend(1);
            final var recipe = exactRecipe(candidate, request.getRequest());
            final int backlog = candidate.job().getAssignedTasksFromDataStore().size() + candidate.job().getTaskQueue().size();
            if (recipe == null || backlog > MAX_BACKLOG)
            {
                return Map.of();
            }
            final int operations = Math.ceilDiv(request.getRequest().getCount(), recipe.getPrimaryOutput().getCount());
            final boolean ready = recipe.canFullFillRecipe(operations, candidate.building().reservedStacksExcluding(request),
              List.of(candidate.worker().getInventory()), candidate.building())
              && (profession != Profession.STONE_SMELTERY || backlog == 0 && furnaceReady(level, candidate, recipe, operations));
            scoring.put(candidate.building().getID(), BACKLOG_COST * Math.min(4, backlog) + (ready ? 0 : MATERIAL_WAIT_COST));
        }
        if (scoring.size() < 2)
        {
            return Map.of();
        }
        final int minimum = scoring.values().stream().mapToInt(Integer::intValue).min().orElse(0);
        scoring.replaceAll((position, penalty) -> penalty - minimum);
        return scoring;
    }

    private static IRecipeStorage exactRecipe(final Workshop workshop, final IDeliverable request)
    {
        final var manager = IColonyManager.getInstance().getRecipeManager();
        IRecipeStorage chosen = null;
        for (final var id : workshop.module().getRecipes())
        {
            final var recipe = manager.getRecipe(id);
            if (recipe == null || workshop.module().isDisabled(id))
            {
                continue;
            }
            if (recipe.getAlternateOutputs().stream().anyMatch(request::matches))
            {
                return null;
            }
            if (request.matches(recipe.getPrimaryOutput()))
            {
                final var expectedIntermediate = workshop.profession() == Profession.STONE_SMELTERY ? Blocks.FURNACE : Blocks.AIR;
                if (chosen != null || recipe.getPrimaryOutput().isEmpty() || recipe.getIntermediate() != expectedIntermediate
                      || recipe.getRequiredTool() != ModEquipmentTypes.none.get() || recipe.getLootTable() != null
                      || !recipe.getCraftingToolsAndSecondaryOutputs().isEmpty()
                      || recipe.getCleanedInput().isEmpty() || recipe.getCleanedInput().size() > 9)
                {
                    return null;
                }
                chosen = recipe;
            }
        }
        return chosen;
    }

    private static boolean furnaceReady(final ServerLevel level, final Workshop workshop, final IRecipeStorage recipe, final int operations)
    {
        if (recipe.getCleanedInput().size() != 1 || recipe.getCleanedInput().getFirst().getAmount() != 1 || workshop.furnaces().isEmpty())
        {
            return false;
        }
        final var input = recipe.getCleanedInput().getFirst().getItemStack();
        final var match = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(input), level).orElse(null);
        if (match == null || !ItemStack.matches(match.value().getResultItem(level.registryAccess()), recipe.getPrimaryOutput()))
        {
            return false;
        }
        final var furnaceModule = workshop.building().getModule(BuildingModules.FURNACE);
        final long required = (long) Math.max(1, match.value().getCookingTime()) * operations;
        long ticks = 0;
        boolean freeFurnace = false;
        for (final BlockPos pos : workshop.furnaces())
        {
            if (level.getBlockEntity(pos) instanceof FurnaceBlockEntity furnace && furnace.getItem(0).isEmpty() && furnace.getItem(2).isEmpty())
            {
                freeFurnace = true;
                ticks += burnTime(furnace.getItem(1), input, recipe.getPrimaryOutput(), furnaceModule);
            }
        }
        if (!freeFurnace)
        {
            return false;
        }
        for (final IItemHandler stock : new IItemHandler[] {workshop.worker().getInventory(), workshop.building().getItemHandlerCap()})
        {
            if (stock == null)
            {
                continue;
            }
            for (int slot = 0; slot < stock.getSlots() && ticks < required; slot++)
            {
                ticks += burnTime(stock.getStackInSlot(slot), input, recipe.getPrimaryOutput(), furnaceModule);
            }
        }
        return ticks >= required;
    }

    private static long burnTime(final ItemStack stack, final ItemStack input, final ItemStack output,
      final FurnaceUserModule furnace)
    {
        if (stack.isEmpty() || ItemStack.isSameItemSameComponents(stack, input) || ItemStack.isSameItemSameComponents(stack, output))
        {
            return 0;
        }
        final int ticks = stack.getBurnTime(RecipeType.SMELTING);
        return ticks > 0 && furnace.isAllowedFuel(stack) ? (long) ticks * stack.getCount() : 0;
    }

    private static String unavailability(final IColony colony, final AbstractBuilding hut, final ICitizenData worker,
      final AbstractJobCrafter<?, ?> job, final ServerLevel level)
    {
        if (hut.getBuildingLevel() <= 0 || hut.isDeconstructed() || !level.isLoaded(hut.getID())
              || colony.getServerBuildingManager().getBuilding(hut.getID()) != hut)
        {
            return "the native workshop is unavailable";
        }
        if (hut.getContainers().size() > MAX_CONTAINERS || hut.getContainers().stream().anyMatch(pos -> !localRack(hut, level, pos)))
        {
            return "storage is unloaded, shared, or unsupported";
        }
        if (worker.getJob() != job || worker.getWorkBuilding() != hut || hut.getAllAssignedCitizen().size() != 1
              || !hut.getAllAssignedCitizen().contains(worker) || worker.isPaused() || worker.getSaturation() < 6
              || worker.getEntity().filter(entity -> entity.isAlive()).isEmpty()
              || worker.getCitizenDiseaseHandler() != null && worker.getCitizenDiseaseHandler().isSick()
              || WorkforceDirector.protectedEmployment(colony, worker))
        {
            return "the native worker is unavailable or protected";
        }
        return null;
    }

    private static boolean localRack(final AbstractBuilding hut, final ServerLevel level, final BlockPos pos)
    {
        if (pos.equals(hut.getID()))
        {
            return true;
        }
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof AbstractTileEntityRack rack
          && rack.getBlockState().is(ModBlocks.blockRack) && !rack.getBlockState().getValue(AbstractBlockMinecoloniesRack.VARIANT).isDoubleVariant();
    }

    private static Workshop workplace(final IColony colony, final AbstractBuilding hut, final Profession profession,
      final ServerLevel level, final List<String> lines)
    {
        final var module = hut.getModule(profession.module);
        final var worker = hut.getAllAssignedCitizen().stream().findFirst().orElse(null);
        final String name = hut.getBuildingDisplayName() + " at " + hut.getID().toShortString() + " · ";
        if (module == null || worker == null || !(worker.getJob() instanceof AbstractJobCrafter<?, ?> job) || job.getClass() != profession.worker)
        {
            lines.add(name + "awaiting a compatible native worker and crafting module");
            return null;
        }
        final String unavailable = unavailability(colony, hut, worker, job, level);
        if (unavailable != null || !ColonyPlanning.unlocked(colony, hut.getBuildingType().getBuildingBlock(), hut.getBuildingLevel()))
        {
            lines.add(name + (unavailable == null ? "native research progression is locked" : unavailable));
            return null;
        }
        final var furnaceModule = profession == Profession.STONE_SMELTERY ? hut.getModule(BuildingModules.FURNACE) : null;
        final var furnaces = furnaceModule == null ? List.<BlockPos>of() : furnaceModule.getFurnaces();
        if (profession == Profession.STONE_SMELTERY && (furnaceModule == null || furnaces.size() > MAX_FURNACES
              || furnaces.stream().anyMatch(pos -> !level.isLoaded(pos))))
        {
            lines.add(name + "furnace registration is unavailable");
            return null;
        }
        return new Workshop(hut, module, worker, job, profession, Set.copyOf(hut.getContainers()), Set.copyOf(furnaces));
    }

    private static boolean stillIndependent(final IColony colony, final Workshop workshop, final ServerLevel level)
    {
        final var current = workshop.building().getContainers();
        if (workshop.profession() == Profession.STONE_SMELTERY)
        {
            final var furnaceModule = workshop.building().getModule(BuildingModules.FURNACE);
            if (furnaceModule == null || !workshop.furnaces().equals(Set.copyOf(furnaceModule.getFurnaces()))
                  || workshop.furnaces().stream().anyMatch(pos -> !level.isLoaded(pos)))
            {
                return false;
            }
        }
        return current.size() == workshop.containers().size() && workshop.containers().containsAll(current)
          && unavailability(colony, workshop.building(), workshop.worker(), workshop.job(), level) == null;
    }

    void review(final IColony colony)
    {
        final var key = ColonyAutopilot.colonyKey(colony);
        if (!enabled(colony) || !(colony.getWorld() instanceof ServerLevel level))
        {
            REVIEWS.remove(key);
            return;
        }
        final var buildings = colony.getServerBuildingManager().getBuildings();
        final int budget = AutopilotConfig.get(colony, AutopilotConfig.COOP_TASK_BUDGET);
        final var workshops = new HashMap<BlockPos, Workshop>();
        final var lines = new ArrayList<String>();
        final Set<Profession> blocked = EnumSet.noneOf(Profession.class);
        final Map<Profession, Integer> reviewed = new EnumMap<>(Profession.class);
        if (buildings.size() <= MAX_BUILDINGS)
        {
            for (final var building : buildings.values())
            {
                final var profession = Profession.forBuilding(building.getClass());
                if (profession == null || building.getBuildingLevel() <= 0 || building.isDeconstructed())
                {
                    continue;
                }
                if (building instanceof BuildingStoneSmeltery hut && StoneSmelteryTeamStaffing.guardsWork(hut)
                      && hut.getAllAssignedCitizen().size() > 1)
                {
                    lines.add("Stone Smeltery at " + hut.getID().toShortString() + " · " + hut.getAllAssignedCitizen().size()
                      + " assigned, " + StoneSmelteryTeamStaffing.workingLimit(hut) + " enabled seats, "
                      + NativeStoneSmelteryTeams.readySeats(hut) + " with verified furnace access");
                    // The legacy routing metric assumes one worker controls this entire building.
                    blocked.add(profession);
                    continue;
                }
                final var teammates = HandcraftTeamStaffing.workers(building);
                if (teammates != null && teammates.getAssignedCitizen().size() > 1 && HandcraftTeamStaffing.guardsWork(building, teammates))
                {
                    lines.add(building.getBuildingDisplayName() + " at " + building.getID().toShortString() + " · "
                      + teammates.getAssignedCitizen().size() + " assigned, "
                      + NativeHandcraftTeams.stations((AbstractBuilding) building).size() + " verified work positions");
                    blocked.add(profession);
                    continue;
                }
                if (reviewed.merge(profession, 1, Integer::sum) > budget || !TickBudget.has())
                {
                    blocked.add(profession);
                    continue;
                }
                TickBudget.spend(1);
                final var workshop = workplace(colony, (AbstractBuilding) building, profession, level, lines);
                if (workshop == null)
                {
                    blocked.add(profession);
                    continue;
                }
                workshops.put(building.getID(), workshop);
            }
        }
        final Map<BlockPos, Integer> containerOwners = new HashMap<>();
        final Map<BlockPos, Integer> furnaceOwners = new HashMap<>();
        final boolean checkFurnaces = workshops.values().stream().anyMatch(workshop -> workshop.profession() == Profession.STONE_SMELTERY);
        if (!workshops.isEmpty())
        {
            // Include every registered owner, even a non-participating building, before counting any rack as local stock.
            for (final var building : buildings.values())
            {
                if (building.getContainers().size() > MAX_CONTAINERS * 4 || !TickBudget.has())
                {
                    blocked.addAll(EnumSet.allOf(Profession.class));
                    break;
                }
                TickBudget.spend(1);
                building.getContainers().forEach(pos -> containerOwners.merge(pos, 1, Integer::sum));
                final var furnace = checkFurnaces ? building.getModule(BuildingModules.FURNACE) : null;
                if (furnace != null)
                {
                    final var positions = furnace.getFurnaces();
                    if (positions.size() > MAX_FURNACES * 4)
                    {
                        blocked.add(Profession.STONE_SMELTERY);
                    }
                    else
                    {
                        positions.forEach(pos -> furnaceOwners.merge(pos, 1, Integer::sum));
                    }
                }
            }
        }
        for (final var workshop : workshops.values())
        {
            if (workshop.containers().stream().anyMatch(pos -> containerOwners.getOrDefault(pos, 0) > 1)
                  || workshop.furnaces().stream().anyMatch(pos -> furnaceOwners.getOrDefault(pos, 0) > 1))
            {
                blocked.add(workshop.profession());
            }
        }
        if (!blocked.isEmpty())
        {
            workshops.values().removeIf(workshop -> blocked.contains(workshop.profession()));
            lines.add("Workshop teams · native routing retained for unavailable workplaces or shared storage");
        }
        synchronize(colony, level, workshops, lines);
        boolean team = false;
        for (final var profession : Profession.values())
        {
            final long count = workshops.values().stream().filter(workshop -> workshop.profession() == profession).count();
            if (count >= 2)
            {
                team = true;
                lines.addFirst("Workshop teams · " + count + " staffed " + profession.label + " with independent inventories");
            }
        }
        if (!team)
        {
            lines.add("Workshop teams · waiting for two same-profession workshops with separate native inventories");
        }
        REVIEWS.put(key, new Review(level.getGameTime(), buildings.size(), Map.copyOf(workshops), new HashMap<>(), List.copyOf(lines)));
    }

    private static void synchronize(final IColony colony, final ServerLevel level, final Map<BlockPos, Workshop> workshops,
      final List<String> lines)
    {
        final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
        final var manager = colony.getRequestManager();
        final int cap = AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS);
        final int maxWorkers = AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS);
        final long now = level.getGameTime();
        final long leaseTicks = AutopilotConfig.get(colony, AutopilotConfig.COOP_REVIEW_TICKS) + 120L;
        final var current = new HashMap<String, Workshop>();
        int pending = 0;
        for (final var workshop : workshops.values())
        {
            final var tasks = new java.util.LinkedHashSet<>(workshop.job().getTaskQueue());
            tasks.addAll(workshop.job().getAssignedTasksFromDataStore());
            pending += tasks.size();
            if (tasks.size() <= MAX_BACKLOG)
            {
                for (final var token : tasks)
                {
                    final var request = manager.getRequestForToken(token);
                    if (request != null && request.getRequest() instanceof PublicCrafting && ColonyLogistics.isOpen(request.getState()))
                    {
                        current.putIfAbsent(TASK_PREFIX + token.getIdentifier(), workshop);
                        break;
                    }
                }
            }
        }

        for (final var task : ledger.tasks())
        {
            if (task.id().startsWith(TASK_PREFIX) && !current.containsKey(task.id()))
            {
                ledger.cancel(task.id());
                ledger.forget(task.id());
            }
        }
        for (final var entry : current.entrySet())
        {
            final String id = entry.getKey();
            final var workshop = entry.getValue();
            final var previous = ledger.task(id);
            if (previous != null && previous.worker() != null && !previous.worker().equals(workshop.worker().getUUID()))
            {
                ledger.release(id, previous.worker());
            }
            if (ledger.offer(id, "workshops/" + workshop.profession().name(), 30, Set.of(id), Set.of()))
            {
                ledger.acquire(id, workshop.worker().getUUID(), now, leaseTicks, cap, maxWorkers);
            }
        }
        if (workshops.size() >= 2)
        {
            lines.add("Native public crafting · " + pending + " tasks, " + current.size() + " workshop fronts");
        }
        workshops.values().stream().filter(workshop -> workshop.job().hasTask() || !workshop.job().getAssignedTasksFromDataStore().isEmpty()).limit(3)
          .forEach(workshop -> lines.add(workshop.building().getBuildingDisplayName() + " at " + workshop.building().getID().toShortString() + " · " + workshop.worker().getName()
            + " · " + (workshop.job().getAssignedTasksFromDataStore().size() + workshop.job().getTaskQueue().size()) + " queued or in progress"));
    }

    void clear()
    {
        REVIEWS.clear();
    }

    void retain(final Set<ColonyId> live)
    {
        REVIEWS.keySet().retainAll(live);
    }

    List<String> status(final IColony colony)
    {
        if (!enabled(colony))
        {
            return List.of();
        }
        final var review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        return review == null ? List.of("Workshop teams · awaiting a native workshop review") : review.lines();
    }
}
