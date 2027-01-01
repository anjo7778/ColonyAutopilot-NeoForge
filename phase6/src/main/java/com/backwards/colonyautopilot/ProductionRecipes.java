// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.ClassicRecipe;
import com.minecolonies.api.crafting.GenericRecipe;
import com.minecolonies.api.crafting.IRecipeManager;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.crafting.MultiOutputRecipe;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.util.ItemStackUtils;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.crafting.CustomRecipe;
import com.minecolonies.core.colony.crafting.CustomRecipeManager;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

import static com.backwards.colonyautopilot.SpecialistReadiness.Cause;
import static com.backwards.colonyautopilot.SpecialistReadiness.Hold;

final class ProductionRecipes
{
    private static final int MAX_OPTIONS = 32;
    private static final int MAX_WORKPLACES = 512;
    private static final int HISTORY_SIZE = 6;
    private final RegistryRecipes registry = new RegistryRecipes();
    private final Map<ColonyId, LinkedHashMap<ResourceLocation, String>> history = new HashMap<>();
    private final Set<ColonyId> checkedLessons = new LinkedHashSet<>();
    private final Map<ColonyId, Integer> sharedBuildingCursor = new HashMap<>();
    private final Map<ColonyId, Map<net.minecraft.core.BlockPos, Integer>> sharedRequestCursor = new HashMap<>();

    record Option(ResourceLocation id, IBuilding building, AbstractCraftingBuildingModule module, IRecipeStorage storage, boolean alreadyKnown,
      IToken<?> installedToken)
    {
        List<ItemStack> ingredients()
        {
            return storage.getCleanedInput().stream().map(item -> item.getItemStack().copyWithCount(item.getAmount())).toList();
        }

        ItemStack output()
        {
            return storage.getPrimaryOutput().copy();
        }

        boolean requiresFuel()
        {
            return storage.getIntermediate() == Blocks.FURNACE;
        }

        List<ItemStack> fuelOptions()
        {
            if (!requiresFuel())
            {
                return List.of();
            }
            final var fuel = building.getModule(BuildingModules.ITEMLIST_FUEL);
            return fuel == null ? List.of() : fuel.getList().stream().map(item -> item.getItemStack().copyWithCount(1))
              .filter(stack -> !stack.isEmpty() && stack.getBurnTime(net.minecraft.world.item.crafting.RecipeType.SMELTING) > 0)
              .filter(stack -> !ItemStackUtils.compareItemStacksIgnoreStackSize(stack, storage.getPrimaryOutput()))
              .filter(stack -> storage.getCleanedInput().stream().noneMatch(item -> ItemStackUtils.compareItemStacksIgnoreStackSize(stack, item.getItemStack())))
              .toList();
        }

        String worker()
        {
            return building.getBuildingDisplayName() + " at " + building.getID().toShortString();
        }
    }

    record Query(List<Option> options, String reason, SupplyChain.State fallback)
    {
        Query(final List<Option> options, final String reason)
        {
            this(options, reason, SupplyChain.State.UNKNOWN);
        }
    }
    record Result(boolean learned, boolean available, String message) {}

    void clearRegistry()
    {
        registry.clear();
        checkedLessons.clear();
    }

    List<RegistryRecipes.Template> tableRecipes(final ServerLevel level, final ItemStack wanted)
    {
        return registry.forOutput(level, wanted).stream()
          .filter(template -> template.recipe() instanceof net.minecraft.world.item.crafting.CraftingRecipe).toList();
    }

    List<net.minecraft.world.level.block.Block> foundingMaterialWorkshops(ServerLevel level,ItemStack wanted){
        return registry.foundingMaterialWorkshops(level,wanted);
    }

    void clear()
    {
        clearRegistry();
        history.clear();
        sharedBuildingCursor.clear();
        sharedRequestCursor.clear();
    }

    void retainColonies(final Set<ColonyId> colonies)
    {
        history.keySet().retainAll(colonies);
        checkedLessons.retainAll(colonies);
        sharedBuildingCursor.keySet().retainAll(colonies);
        sharedRequestCursor.keySet().retainAll(colonies);
    }

    /** One requested output per review; a new workshop learns through the same native eligibility checks. */
    void reviewSharedKnowledge(final IColony colony)
    {
        if (!AutopilotConfig.live(colony, AutopilotConfig.DISCOVER_RECIPES) || !AutopilotConfig.productionPlanning(colony)
              || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)) { return; }
        final var buildings = colony.getServerBuildingManager().getBuildings().values().stream()
          .limit(MAX_WORKPLACES).sorted(Comparator.comparing(IBuilding::getID)).toList();
        if (buildings.isEmpty()) { return; }
        final var key = ColonyAutopilot.colonyKey(colony);
        final int cursor = Math.floorMod(sharedBuildingCursor.getOrDefault(key, 0), buildings.size());
        sharedBuildingCursor.put(key, (cursor + 1) % buildings.size());
        final var requesting = buildings.get(cursor);
        final var cursors = sharedRequestCursor.computeIfAbsent(key, ignored -> new HashMap<>());
        cursors.keySet().retainAll(buildings.stream().map(IBuilding::getID).collect(Collectors.toSet()));
        final var tokens = requesting.getOpenRequestsByRequestableType().values().stream()
          .flatMap(Collection::stream).distinct().limit(512).toList();
        if (tokens.isEmpty()) { return; }
        final int start = Math.floorMod(cursors.getOrDefault(requesting.getID(), 0), tokens.size());
        for (int i = 0; i < Math.min(16, tokens.size()); i++)
        {
            final int index = (start + i) % tokens.size();
            cursors.put(requesting.getID(), (index + 1) % tokens.size());
            final var request = colony.getRequestManager().getRequestForToken(tokens.get(index));
            if (request == null || !ColonyLogistics.isOpen(request.getState())
                  || !(request.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.IDeliverable demand)) { continue; }
            for (final var output : request.getDisplayStacks().stream().limit(8).toList())
            {
                if (!output.isEmpty() && demand.matches(output))
                {
                    final var result = shareKnownRecipe(colony, output.copyWithCount(1));
                    if (result.learned()) { remember(colony, output, result); }
                    return;
                }
            }
        }
    }

    Result shareKnownRecipe(final IColony colony, final ItemStack wanted)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || wanted.isEmpty()
              || !AutopilotConfig.live(colony, AutopilotConfig.DISCOVER_RECIPES) || !AutopilotConfig.productionPlanning(colony)
              || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING) || !ToolProgression.allows(colony, wanted))
        {
            return new Result(false, false, "shared recipe discovery is not currently authorized");
        }
        final var manager = IColonyManager.getInstance().getRecipeManager();
        final var templates = registry.forOutput(level, wanted);
        final var known = options(colony, wanted, ignored -> 0).options().stream().filter(Option::alreadyKnown)
          .filter(option -> option.storage().getRecipeSource() == null)
          .filter(option -> !DashboardSiteSettings.protectedBuilding(colony, option.building().getID())).toList();
        for (final var source : known)
        {
            // Manually taught grids and Autopilot grids both need an unchanged registered recipe.
            final var template = templates.stream().filter(candidate -> registry.stillRegistered(level, candidate.id(), source.storage()))
              .findFirst().orElse(null);
            if (template == null) { continue; }
            for (final var target : colony.getServerBuildingManager().getBuildings().values().stream()
                  .limit(MAX_WORKPLACES).sorted(Comparator.comparing(IBuilding::getID)).toList())
            {
                if (target == source.building() || DashboardSiteSettings.protectedBuilding(colony, target.getID())) { continue; }
                for (final var module : target.getModules(AbstractCraftingBuildingModule.class))
                {
                    if (!module.getCustomRecipeKey().equals(source.module().getCustomRecipeKey())
                          || module.getCraftingJob() == null || source.module().getCraftingJob() == null
                          || module.getCraftingJob().getJobRegistryEntry() != source.module().getCraftingJob().getJobRegistryEntry()
                          || !module.canLearn(template.craftingType()) || !nativeRecipesFor(module, wanted).isEmpty()) { continue; }
                    // Any existing choice for this output remains the player's/native module's preference, including disabled choices.
                    if (module.getRecipes().stream().map(manager::getRecipe).anyMatch(recipe -> recipe != null && hasOutput(recipe, wanted))) { continue; }
                    final var result = learn(colony, new Option(template.id(), target, module, source.storage(), false, null));
                    if (result.learned()) { return new Result(true, true, result.message() + " · shared by the same profession"); }
                }
            }
        }
        return new Result(false, false, "no new eligible workshop needs this known profession recipe");
    }

    void reconcileLessons(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter())
              || !checkedLessons.add(ColonyAutopilot.colonyKey(colony)))
        {
            return;
        }
        final ColonyGrounds grounds = ColonyGrounds.get(level);
        final var recipes = IColonyManager.getInstance().getRecipeManager();
        for (final var lesson : List.copyOf(grounds.productionLessons(colony.getID())))
        {
            final IBuilding building = colony.getServerBuildingManager().getBuilding(lesson.building());
            final var module = building == null ? null : building.getModules(AbstractCraftingBuildingModule.class).stream()
              .filter(candidate -> candidate.getId().equals(lesson.module())).findFirst().orElse(null);
            final IToken<?> token = module == null ? null : module.getRecipes().stream()
              .filter(candidate -> candidate.getIdentifier().toString().equals(lesson.token())).findFirst().orElse(null);
            final IRecipeStorage recipe = token == null ? null : recipes.getRecipe(token);
            // Recipe tokens belong to the native manager and are scoped to the module originally taught.
            if (recipe == null || !registry.stillRegistered(level, lesson.recipe(), recipe))
            {
                if (module != null && token != null && module.getRecipes().contains(token))
                {
                    module.removeRecipe(token);
                    if (recipe != null)
                    {
                        remember(colony, recipe.getPrimaryOutput(), new Result(false, false, "Removed an Autopilot recipe changed by datapack reload"));
                    }
                }
                grounds.forgetProductionLesson(colony.getID(), lesson);
            }
        }
    }

    List<String> status(final IColony colony)
    {
        final Map<ResourceLocation, String> entries = history.get(ColonyAutopilot.colonyKey(colony));
        return entries == null ? List.of() : List.copyOf(entries.values());
    }

    void remember(final IColony colony, final ItemStack output, final Result result)
    {
        final Map<ResourceLocation, String> entries = history.computeIfAbsent(ColonyAutopilot.colonyKey(colony), ignored -> new LinkedHashMap<>());
        final ResourceLocation key = BuiltInRegistries.ITEM.getKey(output.getItem());
        entries.remove(key);
        entries.put(key, result.message());
        if (entries.size() > HISTORY_SIZE)
        {
            entries.remove(entries.keySet().iterator().next());
        }
    }

    Query options(final IColony colony, final ItemStack wanted, final ToIntFunction<ItemStack> stock)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || wanted.isEmpty())
        {
            return new Query(List.of(), "recipe discovery requires a colony world and an output item");
        }
        reconcileLessons(colony);
        final IRecipeManager manager = IColonyManager.getInstance().getRecipeManager();
        final List<RegistryRecipes.Template> templates = registry.forOutput(level, wanted);
        final List<CustomRecipe> custom = CustomRecipeManager.getInstance().getRecipeByOutput(wanted.getItem()).stream()
          .filter(recipe -> same(recipe.getPrimaryOutput(), wanted) || recipe.getAltOutputs().stream().anyMatch(stack -> same(stack, wanted)))
          .toList();
        final List<Option> options = new ArrayList<>();
        final Set<Hold> blocked = new LinkedHashSet<>();
        final var buildings = colony.getServerBuildingManager().getBuildings();
        for (final IBuilding building : buildings.values().stream().limit(MAX_WORKPLACES)
              .sorted(Comparator.comparing(IBuilding::getID)).toList())
        {
            if (UpgradeDirector.tornDown(building))
            {
                continue;
            }
            for (final AbstractCraftingBuildingModule module : building.getModules(AbstractCraftingBuildingModule.class))
            {
                if (!(module.getCraftingJob() instanceof AbstractJobCrafter))
                {
                    continue;
                }
                final List<CustomRecipe> nativeRecipes = custom.stream().filter(recipe -> recipe.getCrafter().equals(module.getCustomRecipeKey())).toList();
                final List<Option> compatible = new ArrayList<>();
                final boolean matched = inspectKnown(manager, building, module, nativeRecipes, wanted, compatible, blocked);
                // A MineColonies custom definition owns this output for the profession. Its upgrades, tools,
                // precursor, required research and replacements are processed by the native custom recipe manager.
                if (!nativeRecipes.isEmpty())
                {
                    if (!matched)
                    {
                        blocked.add(nativeRecipeHold(building, nativeRecipes));
                    }
                }
                else
                {
                    for (final RegistryRecipes.Template template : templates)
                    {
                        if (!module.canLearn(template.craftingType()))
                        {
                            continue;
                        }
                        for (final List<ItemStack> variant : template.workplaceVariants(module,stock))
                        {
                            final IRecipeStorage storage = template.storage(level, variant);
                            if (storage != null && module.isRecipeCompatible(GenericRecipe.builder(storage).build()))
                            {
                                final IToken<?> token = manager.getRecipeId(storage);
                                if (token == null || !module.getRecipes().contains(token))
                                {
                                    compatible.add(new Option(template.id(), building, module, storage, false, null));
                                }
                            }
                        }
                    }
                }
                if (!compatible.isEmpty())
                {
                    final Hold hold = SpecialistReadiness.workshop(level, building, module);
                    if (hold != null) { blocked.add(hold); }
                    else { compatible.forEach(option -> addOption(option, options, blocked)); }
                }
            }
        }
        if (options.isEmpty())
        {
            if (!blocked.isEmpty())
            {
                return unavailable(blocked);
            }
            if (buildings.size() > MAX_WORKPLACES)
            {
                return unavailable(Set.of(new Hold(Cause.OBSERVATION_LIMIT, "workplace review exceeded " + MAX_WORKPLACES + " buildings")));
            }
            final Collection<String> unsupported = registry.unsupported(level, wanted.getItem());
            if (!unsupported.isEmpty() && templates.isEmpty())
            {
                return unavailable(Set.of(new Hold(Cause.UNSUPPORTED,
                  "no supported MineColonies recipe for " + name(wanted) + " (" + String.join(", ", unsupported) + ")")));
            }
            if (!custom.isEmpty())
            {
                return unavailable(Set.of(new Hold(Cause.RECIPE_PENDING,
                  "no registered compatible specialist is available for the native MineColonies recipe for " + name(wanted))));
            }
            if (templates.isEmpty())
            {
                return unavailable(Set.of(new Hold(Cause.NO_RECIPE, "no supported registry recipe for " + name(wanted))));
            }
            return new Query(List.of(), "no workshop accepts the recipe for " + name(wanted)
              + " at its current level and crafting capability");
        }

        final List<Option> ranked = options.stream().distinct().sorted(Comparator
          .comparingLong((Option option) -> shortage(option.ingredients(), stock))
          .thenComparing(Comparator.comparing(Option::alreadyKnown).reversed())
          .thenComparing(Comparator.comparingInt((Option option) -> option.output().getCount()).reversed())
          .thenComparing(Option::id).thenComparing(option -> option.building().getID())).toList();
        final Set<ResourceLocation> recipes = new LinkedHashSet<>();
        final List<Option> bestPerRecipe = new ArrayList<>();
        final List<Option> additionalOptions = new ArrayList<>();
        for (final Option candidate : ranked)
        {
            (recipes.add(candidate.id()) ? bestPerRecipe : additionalOptions).add(candidate);
        }
        bestPerRecipe.addAll(additionalOptions);
        return new Query(bestPerRecipe.stream().limit(MAX_OPTIONS).toList(), null);
    }

    static Query unavailable(final Set<Hold> holds)
    {
        final var ordered = holds.stream().sorted(Comparator.comparingInt(hold -> hold.cause().state().ordinal())).toList();
        return new Query(List.of(), String.join(" · ", ordered.stream().map(Hold::detail).distinct().limit(3).toList()),
          ordered.getFirst().cause().state());
    }

    private static boolean inspectKnown(final IRecipeManager manager, final IBuilding building, final AbstractCraftingBuildingModule module,
      final List<CustomRecipe> nativeRecipes, final ItemStack wanted, final List<Option> options, final Set<Hold> blocked)
    {
        boolean found = false;
        for (final IToken<?> token : module.getRecipes())
        {
            final IRecipeStorage storage = manager.getRecipe(token);
            if (storage == null || !hasOutput(storage, wanted))
            {
                continue;
            }
            if (module.isDisabled(token))
            {
                blocked.add(new Hold(Cause.DISABLED_RECIPE, "matching recipe disabled at " + building.getBuildingDisplayName()));
                continue;
            }
            if (!validInstalled(building, module, storage, nativeRecipes))
            {
                continue;
            }

            final IRecipeStorage concrete;
            if (storage.getRecipeType() instanceof MultiOutputRecipe)
            {
                concrete = storage.getClassicForMultiOutput(stack -> same(wanted, stack));
            }
            else if (storage.getRecipeType() instanceof ClassicRecipe && same(storage.getPrimaryOutput(), wanted))
            {
                concrete = storage;
            }
            else
            {
                concrete = null;
            }
            if (concrete == null || concrete.getLootTable() != null)
            {
                blocked.add(new Hold(Cause.UNSUPPORTED, "matching recipe at " + building.getBuildingDisplayName()
                  + " needs a native production path this review cannot verify"));
                continue;
            }
            found = true;
            final ResourceLocation source = storage.getRecipeSource();
            final ResourceLocation id = source == null ? BuiltInRegistries.ITEM.getKey(wanted.getItem()) : source;
            options.add(new Option(id, building, module, concrete, true, token));
        }
        return found;
    }

    private static void addOption(final Option candidate, final List<Option> options, final Set<Hold> blocked)
    {
        final Hold prerequisite = furnacePrerequisite(candidate);
        if (prerequisite == null)
        {
            options.add(candidate);
        }
        else
        {
            blocked.add(prerequisite);
        }
    }

    private static Hold furnacePrerequisite(final Option option)
    {
        if (!option.requiresFuel())
        {
            return null;
        }
        final var building = option.building();
        final var furnaces = building.getModule(BuildingModules.FURNACE);
        final var level = building.getColony().getWorld();
        if (furnaces == null || level == null || furnaces.getFurnaces().stream()
              .noneMatch(pos -> level.isLoaded(pos) && level.getBlockEntity(pos) instanceof FurnaceBlockEntity))
        {
            return new Hold(Cause.FURNACE, option.worker() + " needs a loaded registered furnace");
        }
        return option.fuelOptions().isEmpty() ? new Hold(Cause.FUEL, option.worker() + " has no enabled furnace fuel for this recipe") : null;
    }

    static Hold commissioningRecipeHold(final IBuilding hut, final AbstractCraftingBuildingModule module,
      final IRecipeStorage recipe, final IToken<?> token)
    {
        final ItemStack output = recipe.getPrimaryOutput();
        if (!(recipe.getRecipeType() instanceof ClassicRecipe) || recipe.getLootTable() != null
              || recipe.getIntermediate() != Blocks.AIR && recipe.getIntermediate() != Blocks.FURNACE)
        {
            return new Hold(Cause.UNSUPPORTED, "recipe needs a production path this commissioning review cannot verify");
        }
        if (!validInstalled(hut, module, recipe, nativeRecipesFor(module, output)))
        {
            return new Hold(Cause.NATIVE_RULES, "recipe no longer passes the registered workplace's native requirements");
        }
        final ResourceLocation source = recipe.getRecipeSource();
        final ResourceLocation id = source == null ? BuiltInRegistries.ITEM.getKey(output.getItem()) : source;
        return furnacePrerequisite(new Option(id, hut, module, recipe, true, token));
    }

    private static boolean validInstalled(final IBuilding building, final AbstractCraftingBuildingModule module, final IRecipeStorage storage,
      final List<CustomRecipe> nativeRecipes)
    {
        final ResourceLocation source = storage.getRecipeSource();
        if (source != null)
        {
            return nativeRecipes.stream().anyMatch(recipe -> source.equals(recipe.getRecipeId()) && recipe.isValidForBuilding(building));
        }
        return nativeRecipes.isEmpty() && module.isRecipeCompatible(GenericRecipe.builder(storage).build());
    }

    private static boolean hasOutput(final IRecipeStorage storage, final ItemStack wanted)
    {
        return same(storage.getPrimaryOutput(), wanted) || storage.getAlternateOutputs().stream().anyMatch(stack -> same(stack, wanted));
    }

    private static List<CustomRecipe> nativeRecipesFor(final AbstractCraftingBuildingModule module, final ItemStack output)
    {
        return CustomRecipeManager.getInstance().getRecipeByOutput(output.getItem()).stream()
          .filter(recipe -> recipe.getCrafter().equals(module.getCustomRecipeKey()))
          .filter(recipe -> same(recipe.getPrimaryOutput(), output) || recipe.getAltOutputs().stream().anyMatch(stack -> same(stack, output))).toList();
    }

    private static Hold nativeRecipeHold(final IBuilding building, final List<CustomRecipe> recipes)
    {
        if (recipes.stream().anyMatch(recipe -> recipe.isValidForBuilding(building)))
        {
            return new Hold(Cause.RECIPE_PENDING, "waiting for " + building.getBuildingDisplayName() + " to provide its native MineColonies recipe");
        }
        final int level = recipes.stream().mapToInt(CustomRecipe::getMinBuildingLevel).min().orElse(0);
        if (level > building.getBuildingLevel())
        {
            return new Hold(Cause.LEVEL, building.getBuildingDisplayName() + " requires level " + level + " for its native recipe");
        }
        final String required = recipes.stream().flatMap(recipe -> recipe.getRequiredResearchIds().stream()).distinct().sorted()
          .map(ResourceLocation::toString).collect(Collectors.joining(", "));
        return required.isEmpty() ? new Hold(Cause.NATIVE_RULES, "native recipe prerequisites are unmet at " + building.getBuildingDisplayName())
          : new Hold(Cause.RESEARCH, "native recipe requires research or another prerequisite (" + required + ")");
    }

    Result learn(final IColony colony, final Option option)
    {
        final ItemStack output = option.output();
        final IBuilding building = option.building();
        final AbstractCraftingBuildingModule module = option.module();
        if (!(colony.getWorld() instanceof ServerLevel level) || building.getColony() != colony
              || colony.getServerBuildingManager().getBuilding(building.getID()) != building
              || !building.getModules(AbstractCraftingBuildingModule.class).contains(module)
              || building.getBuildingLevel() <= 0 || UpgradeDirector.tornDown(building))
        {
            return new Result(false, false, name(output) + " cannot be taught because " + option.worker() + " is unavailable");
        }
        final Hold workplace = SpecialistReadiness.workshop(level, building, module);
        final Hold hold = workplace == null ? furnacePrerequisite(option) : workplace;
        if (hold != null)
        {
            return new Result(false, false, hold.detail());
        }
        final IRecipeManager manager = IColonyManager.getInstance().getRecipeManager();
        final List<CustomRecipe> nativeRecipes = nativeRecipesFor(module, output);
        if (option.alreadyKnown())
        {
            final IToken<?> token = option.installedToken();
            final IRecipeStorage installed = token == null ? null : manager.getRecipe(token);
            if (installed != null && module.getRecipes().contains(token) && !module.isDisabled(token) && hasOutput(installed, output)
                  && validInstalled(building, module, installed, nativeRecipes))
            {
                return new Result(false, true, option.worker() + " already knows " + name(output));
            }
            return new Result(false, false, name(output) + " is no longer available at " + option.worker());
        }
        if (!nativeRecipes.isEmpty())
        {
            return new Result(false, false, nativeRecipeHold(building, nativeRecipes).detail());
        }
        final IToken<?> existing = manager.getRecipeId(option.storage());
        if (existing != null && module.getRecipes().contains(existing))
        {
            if (module.isDisabled(existing))
            {
                return new Result(false, false, name(output) + " is disabled at " + option.worker());
            }
            return new Result(false, true, option.worker() + " already knows " + name(output));
        }
        if (!module.isRecipeCompatible(GenericRecipe.builder(option.storage()).build()))
        {
            return new Result(false, false, name(output) + " is no longer available at " + option.worker());
        }
        final IToken<?> token = manager.checkOrAddRecipe(option.storage());
        if (!module.addRecipe(token))
        {
            return new Result(false, false, option.worker() + " refused " + option.id() + " (recipe slots or native rules)");
        }
        ColonyGrounds.get(level).recordProductionLesson(colony.getID(), new ColonyGrounds.ProductionLesson(building.getID(),
          module.getId(), token.getIdentifier().toString(), option.id()));
        building.markDirty();
        ColonyAutopilot.LOGGER.info("[{}] {} learned registered recipe {} for {}", colony.getName(), option.worker(), option.id(), name(output));
        return new Result(true, true, option.worker() + " learned " + option.id() + " for " + name(output));
    }

    static long shortage(final List<ItemStack> ingredients, final ToIntFunction<ItemStack> stock)
    {
        return ingredients.stream().mapToLong(stack -> Math.max(0, stack.getCount() - stock.applyAsInt(stack))).sum();
    }

    static String missingInputs(final List<ItemStack> ingredients, final ToIntFunction<ItemStack> stock)
    {
        return ingredients.stream().filter(stack -> stack.getCount() > stock.applyAsInt(stack)).limit(4)
          .map(stack -> (stack.getCount() - Math.max(0, stock.applyAsInt(stack))) + " × " + name(stack))
          .collect(Collectors.joining(", "));
    }

    static boolean staffed(final IBuilding building, final AbstractCraftingBuildingModule module)
    {
        final IJob<?> job = module.getCraftingJob();
        return job instanceof AbstractJobCrafter && building.hasModule(WorkerBuildingModule.class,
          worker -> worker.getJobEntry() == job.getJobRegistryEntry() && worker.hasAssignedCitizen());
    }

    private static boolean same(final ItemStack left, final ItemStack right)
    {
        return ItemStack.isSameItemSameComponents(left, right);
    }

    private static String name(final ItemStack stack)
    {
        return stack.getHoverName().getString();
    }
}
