// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.equipment.registry.EquipmentTypeEntry;
import com.minecolonies.api.loot.ModLootTables;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.blocks.MinecoloniesCropBlock;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFisherman;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingNetherWorker;
import com.minecolonies.core.colony.crafting.CustomRecipeManager;
import com.minecolonies.core.colony.crafting.LootTableAnalyzer;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.colony.jobs.JobFisherman;
import com.minecolonies.core.colony.jobs.JobLumberjack;
import com.minecolonies.core.colony.jobs.JobNetherWorker;
import com.minecolonies.core.items.ItemCrop;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.portal.PortalShape;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.ref.WeakReference;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;

/** Inspects native passive sources. It never starts a trip, harvests, or submits a recipe request. */
final class GatheringSources
{
    enum State { AVAILABLE, BLOCKED, PLAYER_ACTION_REQUIRED, UNKNOWN }

    record Result(State state, String reason, IBuilding supplier)
    {
        boolean passive()
        {
            return state != State.UNKNOWN;
        }
    }

    private static final Result UNKNOWN = new Result(State.UNKNOWN, "no verified native gathering source for this item", null);
    private static final LootDrops LOOT_TABLES = new LootDrops();
    private final IColony colony;
    private List<IBuilding> buildings;

    GatheringSources(final IColony colony)
    {
        this.colony = colony;
    }

    Result inspect(final ItemStack wanted)
    {
        if (wanted.isEmpty() || !(colony.getWorld() instanceof ServerLevel level))
        {
            return UNKNOWN;
        }
        // This instance is confined to a synchronous supply-chain assessment. Recheck each supplier's live state for each item.
        if (buildings == null)
        {
            buildings = colony.getServerBuildingManager().getBuildings().values().stream()
              .filter(building -> building instanceof BuildingNetherWorker || building instanceof BuildingLumberjack
                || building instanceof BuildingFarmer || building instanceof BuildingFisherman)
              .sorted(Comparator.comparing(IBuilding::getID)).toList();
        }
        Result blocked = UNKNOWN;
        for (final IBuilding building : buildings)
        {
            final Result result = switch (building)
            {
                case BuildingNetherWorker nether -> expedition(level, nether, wanted);
                case BuildingLumberjack forester -> timber(level, forester, wanted);
                case BuildingFarmer farm -> crop(level, farm, wanted);
                case BuildingFisherman fisher -> fishing(level, fisher, wanted);
                default -> UNKNOWN;
            };
            if (result.state() == State.AVAILABLE)
            {
                return result;
            }
            if (result.state().ordinal() < blocked.state().ordinal())
            {
                blocked = result;
            }
        }
        if (blocked.state() != State.UNKNOWN)
        {
            return blocked;
        }

        // The live MineColonies recipe catalog gives potential sources even before the hut exists.
        final var recipes = CustomRecipeManager.getInstance();
        final boolean nativeExpedition = recipes.getRecipes("netherworker_custom").stream().anyMatch(recipe ->
          recipe.getPrimaryOutput().isEmpty() && recipe.getLootTable() != null && matchesLoot(recipes.getLootDrops(recipe.getLootTable()), wanted));
        if (!nativeExpedition)
        {
            return UNKNOWN;
        }
        if (!netherEnabled(level))
        {
            return playerAction(null, "the Nether dimension is unavailable on this server");
        }
        if (!ColonyPlanning.unlocked(colony, ModBlocks.blockHutNetherWorker, 1))
        {
            return blocked(null, expeditionResearchHold(colony, 1));
        }
        final var expeditions = buildings.stream().filter(BuildingNetherWorker.class::isInstance).toList();
        if (expeditions.stream().noneMatch(GatheringSources::built))
        {
            return blocked(expeditions.isEmpty() ? null : expeditions.getFirst(), "needs a completed Nether Worker hut");
        }
        return blocked(null, "no enabled Nether Worker expedition at the current hut levels can yield this item");
    }

    private static Result expedition(final ServerLevel level, final BuildingNetherWorker hut, final ItemStack wanted)
    {
        if (!built(hut))
        {
            return UNKNOWN;
        }
        final var module = hut.getFirstModuleOccurance(BuildingNetherWorker.CraftingModule.class);
        if (module == null)
        {
            return UNKNOWN;
        }
        final var recipes = CustomRecipeManager.getInstance();
        final var manager = IColonyManager.getInstance().getRecipeManager();
        final var configured = module.getRecipes().stream().filter(token -> !module.isDisabled(token)).map(manager::getRecipe)
          .filter(recipe -> recipe != null && recipe.getPrimaryOutput().isEmpty() && recipe.getLootTable() != null).toList();
        final IRecipeStorage ready = level.isLoaded(hut.getID()) ? module.getFirstFulfillableRecipe(ItemStack::isEmpty, 1, false) : null;
        final IRecipeStorage recipe = ready != null ? ready : configured.stream()
          .filter(candidate -> matchesLoot(recipes.getLootDrops(candidate.getLootTable()), wanted)).findFirst().orElse(null);
        if (recipe == null || recipe.getLootTable() == null || !matchesLoot(recipes.getLootDrops(recipe.getLootTable()), wanted))
        {
            return UNKNOWN;
        }
        if (!netherEnabled(level))
        {
            return playerAction(hut, "the Nether dimension is unavailable on this server");
        }
        if (!ColonyPlanning.unlocked(hut.getColony(), ModBlocks.blockHutNetherWorker, hut.getBuildingLevel()))
        {
            return blocked(hut, expeditionResearchHold(hut.getColony(), hut.getBuildingLevel()));
        }
        final var assigned = hut.getAllAssignedCitizen().stream().filter(citizen -> citizen.getWorkBuilding() == hut
          && citizen.getJob() instanceof JobNetherWorker).toList();
        if (assigned.isEmpty())
        {
            return blocked(hut, "needs a citizen assigned as Nether Worker");
        }
        if (assigned.stream().anyMatch(citizen -> citizen.getJob() instanceof JobNetherWorker job && job.isInNether()))
        {
            return new Result(State.AVAILABLE, "Nether Worker is on an expedition with a chance of this loot", hut);
        }
        final var workers = assigned.stream().filter(citizen -> SpecialistReadiness.activeWorker(level, citizen)).toList();
        if (workers.isEmpty() || !level.isLoaded(hut.getID()))
        {
            return blocked(hut, "needs a loaded Nether Worker hut and a healthy, available expedition worker");
        }
        // The active trip's native recipe and loot tiers can be altered by installed packs.
        // A result later reports the possible source, never an amount per trip.
        final BlockPos portal = hut.getPortalLocation();
        if (portal == null)
        {
            return playerAction(hut, "Nether Worker hut blueprint is missing its portal tag");
        }
        // PortalShape may look in both axes up to the native maximum width.
        if (!level.hasChunksAt(portal.offset(-PortalShape.MAX_WIDTH, 0, -PortalShape.MAX_WIDTH),
              portal.offset(PortalShape.MAX_WIDTH, 0, PortalShape.MAX_WIDTH)))
        {
            return blocked(hut, "the Nether Worker portal area is not fully loaded");
        }
        if (PortalShape.findPortalShape(level, portal, PortalShape::isValid, Direction.Axis.X).isEmpty())
        {
            return playerAction(hut, "needs a valid Nether portal frame at " + portal.toShortString());
        }
        if (ready == null)
        {
            final String inputs = recipe.getCleanedInput().stream()
              .map(input -> input.getAmount() + " × " + input.getItemStack().getHoverName().getString())
              .collect(Collectors.joining(", "));
            return blocked(hut, "Nether Worker awaits native expedition provisions (" + inputs + ")");
        }
        final List<EquipmentTypeEntry> equipment = List.of(ModEquipmentTypes.axe.get(), ModEquipmentTypes.pickaxe.get(),
          ModEquipmentTypes.shovel.get(), ModEquipmentTypes.sword.get(), ModEquipmentTypes.flint_and_steel.get());
        if (workers.stream().noneMatch(citizen -> equipment.stream().allMatch(tool ->
              hasEquipment(citizen.getInventory(), tool, hut.getMaxEquipmentLevel()))))
        {
            return blocked(hut, "Nether Worker needs an axe, pickaxe, shovel, sword and flint and steel within the hut's tool tiers");
        }
        return new Result(State.AVAILABLE, hut.isReadyForTrip()
          ? "Nether Worker ready for the native expedition (random loot)"
          : "Nether Worker is provisioned and waiting for its next native expedition window (random loot)", hut);
    }

    private static boolean netherEnabled(final ServerLevel level)
    {
        final var server = level.getServer();
        return server.getLevel(Level.NETHER) != null && (!(server instanceof DedicatedServer dedicated) || dedicated.getProperties().allowNether);
    }

    /** Explain the effective installed gate; a locked expedition never becomes its own initial supply. */
    private static String expeditionResearchHold(final IColony colony, final int target)
    {
        final String provider = ProviderProgression.buildingHold(colony, ModBlocks.blockHutNetherWorker, target);
        if (provider != null) { return "Nether Worker expeditions: " + provider; }
        final var effect = colony.getResearchManager().getResearchEffectIdFrom(ModBlocks.blockHutNetherWorker);
        final var sources = com.minecolonies.api.research.IGlobalResearchTree.getInstance().getResearchForEffect(effect);
        if (sources == null) { return "Nether Worker expeditions need the hut's effective research unlock"; }
        final var unlocks = sources.stream().filter(study -> ProviderResearch.available(colony, study.getBranch(), study.getId())
              && study.getEffects().stream().anyMatch(value -> value.getId().equals(effect) && ColonyPlanning.effectAllows(value.getEffect(), target)))
          .sorted(Comparator.comparing(com.minecolonies.api.research.IGlobalResearch::getId)).limit(3)
          .map(study -> {
              final String costs = study.getCostList().stream().limit(4).map(cost -> {
                  final String items = java.util.Arrays.stream(cost.ingredient().getItems()).limit(3)
                    .map(stack -> stack.getHoverName().getString()).collect(Collectors.joining(" or "));
                  return cost.count() + " × " + (items.isEmpty() ? "an unresolved registered ingredient" : items);
              }).collect(Collectors.joining(", "));
              return study.getId() + (costs.isEmpty() ? "" : " (costs " + costs + ")");
          }).collect(Collectors.joining(" or "));
        return unlocks.isEmpty() ? "Nether Worker expeditions need an available effective research unlock"
          : "Nether Worker expeditions need " + unlocks + "; unlock inputs need an independent supported source";
    }

    static boolean hasEquipment(final IItemHandler inventory, final EquipmentTypeEntry tool, final int maxTier)
    {
        return inventory != null && InventoryUtils.hasItemHandlerEquipmentWithLevel(inventory, tool, 0, maxTier);
    }

    private static Result timber(final ServerLevel level, final BuildingLumberjack hut, final ItemStack wanted)
    {
        if (!wanted.is(ItemTags.LOGS) || !built(hut))
        {
            return UNKNOWN;
        }
        Result blocked = UNKNOWN;
        for (final var citizen : hut.getAllAssignedCitizen())
        {
            if (!(citizen.getJob() instanceof JobLumberjack job) || job.getTree() == null || !job.getTree().isTree()
                  || !job.getTree().hasLogs())
            {
                continue;
            }
            final BlockPos pos = job.getTree().peekNextLog();
            if (pos != null && level.isLoaded(pos))
            {
                final var state = level.getBlockState(pos);
                if (state.is(BlockTags.LOGS) && state.getBlock().asItem() == wanted.getItem()
                      && matchesLoot(loot(level, state.getBlock().getLootTable()), wanted))
                {
                    if (citizen.getWorkBuilding() != hut || !level.isLoaded(hut.getID()) || !SpecialistReadiness.activeWorker(level, citizen))
                    {
                        blocked = blocked(hut, "Forester selected matching timber but its worker or hut is unavailable");
                        continue;
                    }
                    if (hasEquipment(citizen.getInventory(), ModEquipmentTypes.axe.get(), hut.getMaxEquipmentLevel()))
                    {
                        return new Result(State.AVAILABLE, "Forester has selected a tree with this timber", hut);
                    }
                    blocked = blocked(hut, "Forester selected the matching timber but lacks an axe");
                }
            }
        }
        return blocked;
    }

    private static Result fishing(final ServerLevel level, final BuildingFisherman hut, final ItemStack wanted)
    {
        if (!built(hut))
        {
            return UNKNOWN;
        }
        final var bonus = ModLootTables.FISHERMAN_BONUS.get(hut.getBuildingLevel());
        if (!matchesLoot(loot(level, ModLootTables.FISHING), wanted, true)
              && (bonus == null || !matchesLoot(loot(level, bonus), wanted, true)))
        {
            return UNKNOWN;
        }
        Result blocked = blocked(hut, "needs an assigned Fisherman");
        for (final var citizen : hut.getAllAssignedCitizen())
        {
            if (!(citizen.getJob() instanceof JobFisherman fisher) || citizen.getWorkBuilding() != hut)
            {
                continue;
            }
            if (!level.isLoaded(hut.getID()) || !SpecialistReadiness.activeWorker(level, citizen))
            {
                blocked = blocked(hut, "Fisherman needs a loaded hut and an available worker");
                continue;
            }
            final var pond = fisher.getWater();
            if (pond == null || !level.isLoaded(pond.getA()) || !level.getFluidState(pond.getA()).is(FluidTags.WATER)
                  || !level.isLoaded(pond.getB()))
            {
                blocked = blocked(hut, "Fisherman has not selected a loaded water source");
                continue;
            }
            if (!hasEquipment(citizen.getInventory(), ModEquipmentTypes.fishing_rod.get(), hut.getMaxEquipmentLevel()))
            {
                blocked = blocked(hut, "Fisherman needs a compatible fishing rod");
                continue;
            }
            return new Result(State.AVAILABLE, "Fisherman can catch this in the selected waters (random loot)", hut);
        }
        return blocked;
    }

    private static Result crop(final ServerLevel level, final BuildingFarmer hut, final ItemStack wanted)
    {
        if (!built(hut))
        {
            return UNKNOWN;
        }
        final BuildingExtensionsModule fields = hut.getModule(BuildingExtensionsModule.class);
        if (fields == null)
        {
            return UNKNOWN;
        }
        Result blocked = UNKNOWN;
        for (final var extension : fields.getOwnedExtensions())
        {
            if (!(extension instanceof FarmField field) || field.getSeed().isEmpty() || !(field.getSeed().getItem() instanceof BlockItem seed)
                  || !(seed.getBlock() instanceof CropBlock || seed.getBlock() instanceof MinecoloniesCropBlock)
                  || !matchesLoot(loot(level, seed.getBlock().getLootTable()), wanted))
            {
                continue;
            }
            final Block crop = seed.getBlock();
            // Native MineColonies crops do not extend vanilla CropBlock. Admit
            // this exact Farmer path only for its current configured, owned and
            // loaded field, with the seed's live native climate restriction.
            if (crop instanceof MinecoloniesCropBlock)
            {
                if (!NativeFarmTeams.observableCommissioningField(hut, level, field))
                {
                    blocked = blocked(hut, "native crop needs its loaded, claimed and unprotected Farmer field");
                    continue;
                }
                if (seed instanceof ItemCrop nativeSeed && !nativeSeed.canBePlantedIn(level.getBiome(field.getPosition())))
                {
                    blocked = blocked(hut, "configured native crop needs a compatible effective climate");
                    continue;
                }
            }
            final var workers = hut.getAllAssignedCitizen().stream().filter(worker -> worker.getWorkBuilding() == hut
              && worker.getJob() instanceof JobFarmer).toList();
            if (workers.isEmpty())
            {
                blocked = blocked(hut, "needs an assigned Farmer for the configured crop");
                continue;
            }
            final var available = workers.stream().filter(worker -> SpecialistReadiness.activeWorker(level, worker)).toList();
            if (available.isEmpty() || !level.isLoaded(hut.getID()))
            {
                blocked = blocked(hut, "Farmer needs a loaded hut and an available worker for the configured crop");
                continue;
            }
            if (available.stream().noneMatch(worker -> hasEquipment(worker.getInventory(), ModEquipmentTypes.hoe.get(), hut.getMaxEquipmentLevel())))
            {
                blocked = blocked(hut, "Farmer needs a compatible hoe for the configured crop");
                continue;
            }
            if (matureCrop(level, field, crop))
            {
                return new Result(State.AVAILABLE, "Farmer has a mature matching crop in an assigned field", hut);
            }
            blocked = blocked(hut, "Farmer awaits a mature crop in the loaded field near its marker");
        }
        return blocked;
    }

    private static boolean matureCrop(final ServerLevel level, final FarmField field, final Block crop)
    {
        final BlockPos center = field.getPosition();
        for (int x = -1; x <= 1; x++)
        {
            for (int z = -1; z <= 1; z++)
            {
                for (int y = -1; y <= 1; y++)
                {
                    final BlockPos pos = center.offset(x, y, z);
                    if (level.isLoaded(pos))
                    {
                        final var state = level.getBlockState(pos);
                        final boolean mature = state.is(crop) && (crop instanceof CropBlock vanilla ? vanilla.isMaxAge(state)
                          : crop instanceof MinecoloniesCropBlock nativeCrop && nativeCrop.isMaxAge(state)
                            && state.canSurvive(level, pos) && (!(field.getSeed().getItem() instanceof ItemCrop seed)
                              || seed.canBePlantedIn(level.getBiome(pos))));
                        if (mature && !field.isNoPartOfField(level, pos.below()))
                        {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static List<LootTableAnalyzer.LootDrop> loot(final ServerLevel level, final ResourceKey<LootTable> table)
    {
        return LOOT_TABLES.read(level.getServer().reloadableRegistries().get(), table, LootTableAnalyzer::toDrops);
    }

    /** Server-thread cache scoped to the frozen native loot registry and its nested references. */
    static final class LootDrops
    {
        static final int MAX_TABLES = 256;
        private final LinkedHashMap<ResourceKey<LootTable>, List<LootTableAnalyzer.LootDrop>> tables = new LinkedHashMap<>(32, 0.75f, true);
        private WeakReference<RegistryAccess.Frozen> registries = new WeakReference<>(null);

        List<LootTableAnalyzer.LootDrop> read(final RegistryAccess.Frozen current, final ResourceKey<LootTable> table,
          final java.util.function.BiFunction<RegistryAccess.Frozen, ResourceKey<LootTable>, List<LootTableAnalyzer.LootDrop>> analyze)
        {
            if (registries.get() != current)
            {
                tables.clear();
                registries = new WeakReference<>(current);
            }
            final var drops = tables.computeIfAbsent(table, key -> List.copyOf(analyze.apply(current, key)));
            if (tables.size() > MAX_TABLES)
            {
                tables.pollFirstEntry();
            }
            return drops;
        }
    }

    private static boolean built(final IBuilding hut)
    {
        return hut.getBuildingLevel() > 0 && !hut.isDeconstructed();
    }

    static boolean matchesLoot(final List<LootTableAnalyzer.LootDrop> drops, final ItemStack wanted)
    {
        return matchesLoot(drops, wanted, false);
    }

    static boolean matchesLoot(final List<LootTableAnalyzer.LootDrop> drops, final ItemStack wanted, final boolean unconditional)
    {
        for (final var drop : drops)
        {
            if (drop.getProbability() > 0 && (!unconditional || !drop.getConditional()))
            {
                for (final ItemStack stack : drop.getItemStacks())
                {
                    if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, wanted))
                    {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static Result blocked(final IBuilding supplier, final String reason)
    {
        return new Result(State.BLOCKED, reason, supplier);
    }

    private static Result playerAction(final IBuilding supplier, final String reason)
    {
        return new Result(State.PLAYER_ACTION_REQUIRED, reason, supplier);
    }
}
