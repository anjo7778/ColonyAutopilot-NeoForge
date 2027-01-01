// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.ldtteam.domumornamentum.block.IMateriallyTexturedBlock;
import com.ldtteam.domumornamentum.client.model.data.MaterialTextureData;
import com.ldtteam.domumornamentum.recipe.architectscutter.ArchitectsCutterRecipe;
import com.ldtteam.domumornamentum.recipe.architectscutter.ArchitectsCutterRecipeInput;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.crafting.RecipeStorage;
import com.minecolonies.api.crafting.registry.CraftingType;
import com.minecolonies.api.crafting.ModCraftingTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** Indexes the live recipe registry and converts recipes that MineColonies can reproduce. */
final class RegistryRecipes
{
    private static final int VARIANTS_PER_RECIPE = 8;
    private RecipeManager manager;
    private final Map<Item, List<Template>> byOutput = new HashMap<>();
    private final Map<Item, List<RecipeHolder<ArchitectsCutterRecipe>>> architects = new HashMap<>();
    private final Map<Item, Collection<String>> unsupported = new HashMap<>();

    record CraftingResult(ItemStack output, List<ItemStack> remainders) {}

    record Template(ResourceLocation id, Recipe<?> recipe, ItemStack output, int grid, List<List<ItemStack>> slots)
    {
        List<List<ItemStack>> workplaceVariants(com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule module,ToIntFunction<ItemStack> stock){
            // Native Domum modules judge the assembled mixed-material recipe. A carpenter can
            // accept its wood component even when the other skin is stone. Assembly still checks every skin.
            if(recipe instanceof ArchitectsCutterRecipe){return variants(this,stack->true,stock);}
            var validator=module.getIngredientValidator();
            return variants(this,stack->validator.test(stack).orElse(true),stock);
        }

        CraftingType craftingType()
        {
            if (recipe instanceof ArchitectsCutterRecipe)
            {
                return ModCraftingTypes.ARCHITECTS_CUTTER.get();
            }
            return switch (grid)
            {
                case 1 -> ModCraftingTypes.SMELTING.get();
                case 2 -> ModCraftingTypes.SMALL_CRAFTING.get();
                default -> ModCraftingTypes.LARGE_CRAFTING.get();
            };
        }

        CraftingResult tableResult(final ServerLevel level, final List<ItemStack> inputs)
        {
            if (!(recipe instanceof CraftingRecipe crafting)) { return null; }
            final CraftingInput input = CraftingInput.of(grid, grid, inputs);
            if (!crafting.matches(input, level)) { return null; }
            final ItemStack result = crafting.assemble(input, level.registryAccess());
            if (result.isEmpty() || !ItemStack.matches(result, output)) { return null; }
            final var remainders = crafting.getRemainingItems(input).stream().filter(stack -> !stack.isEmpty()).map(ItemStack::copy).toList();
            return new CraftingResult(result, remainders);
        }

        /** The survival cutter menu consumes one block per component and has no colony profession gate. */
        CraftingResult nativeCutterResult(final ServerLevel level, final List<ItemStack> inputs)
        {
            if (recipe.getClass() != ArchitectsCutterRecipe.class
                  || recipe.getSerializer() != com.ldtteam.domumornamentum.recipe.ModRecipeSerializers.ARCHITECTS_CUTTER.get()
                  || recipe.getType() != com.ldtteam.domumornamentum.recipe.ModRecipeTypes.ARCHITECTS_CUTTER.get()
                  || level.getRecipeManager().byKey(id).map(holder -> holder.value() != recipe).orElse(true)
                  || !(recipe instanceof ArchitectsCutterRecipe cutter)
                  || !(cutter.getBlock() instanceof IMateriallyTexturedBlock textured)
                  || inputs.size() != textured.getComponents().size() || inputs.isEmpty() || inputs.size() > 9
                  || inputs.stream().anyMatch(stack -> stack.isEmpty() || stack.getCount() != 1))
            {
                return null;
            }
            final var input = new ArchitectsCutterRecipeInput(new SimpleContainer(inputs.toArray(ItemStack[]::new)));
            if (!cutter.matches(input, level) || level.getRecipeManager()
                  .getRecipesFor(com.ldtteam.domumornamentum.recipe.ModRecipeTypes.ARCHITECTS_CUTTER.get(), input, level)
                  .stream().noneMatch(holder -> holder.id().equals(id) && holder.value() == recipe)) { return null; }
            final ItemStack result = cutter.assemble(input, level.registryAccess());
            if (result.isEmpty() || result.getCount() > result.getMaxStackSize()
                  || !ItemStack.isSameItemSameComponents(result, output)) { return null; }
            // ArchitectsCutterContainer.onTake consumes exactly these component slots;
            // it does not return crafting-grid remainders or require a worker recipe.
            return new CraftingResult(result, List.of());
        }

        RecipeStorage storage(final ServerLevel level, final List<ItemStack> inputs)
        {
            final ItemStack result;
            final List<ItemStack> remainder;
            if (recipe instanceof ArchitectsCutterRecipe cutter)
            {
                final var input = new ArchitectsCutterRecipeInput(new SimpleContainer(inputs.toArray(ItemStack[]::new)));
                if (!cutter.matches(input, level))
                {
                    return null;
                }
                result = cutter.assemble(input, level.registryAccess());
                remainder = List.of();
            }
            else if (recipe instanceof CraftingRecipe)
            {
                final var craft = tableResult(level, inputs);
                if (craft == null) { return null; }
                result = craft.output();
                remainder = craft.remainders();
            }
            else if (recipe instanceof SmeltingRecipe smelting)
            {
                final SingleRecipeInput input = new SingleRecipeInput(inputs.getFirst());
                if (!smelting.matches(input, level))
                {
                    return null;
                }
                result = smelting.assemble(input, level.registryAccess());
                remainder = List.of();
            }
            else
            {
                return null;
            }
            if (result.isEmpty() || !ItemStack.isSameItemSameComponents(result, output)
                  || !(recipe instanceof ArchitectsCutterRecipe) && result.getCount() != output.getCount())
            {
                return null;
            }
            // The building treats a non-null source ID as a MineColonies custom recipe, and would discard it.
            return RecipeStorage.builder().withGridSize(grid).withPrimaryOutput(result)
              .withInputs(inputs.stream().map(stack -> new ItemStorage(stack.copy(), stack.getCount(), false, true)).toList())
              .withIntermediate(grid == 1 ? Blocks.FURNACE : Blocks.AIR).withSecondaryOutputs(remainder).build();
        }
    }

    private record Variant(List<ItemStack> slots, Map<Item, Integer> used, int missing) {}

    void clear()
    {
        manager = null;
        byOutput.clear();
        architects.clear();
        unsupported.clear();
    }

    List<Template> forOutput(final ServerLevel level, final ItemStack wanted)
    {
        index(level);
        final List<Template> result = new ArrayList<>();
        byOutput.getOrDefault(wanted.getItem(), List.of()).stream()
          .filter(template -> ItemStack.isSameItemSameComponents(wanted, template.output())).forEach(result::add);
        for (final var holder : architects.getOrDefault(wanted.getItem(), List.of()))
        {
            final Template template = architectsTemplate(holder, wanted);
            if (template != null)
            {
                result.add(template);
            }
        }
        return List.copyOf(result);
    }

    /** Read the live native menu recipes, including replacements on datapack reload. */
    static List<Template> nativeCutterTemplates(final ServerLevel level, final ItemStack wanted)
    {
        return level.getRecipeManager().getAllRecipesFor(com.ldtteam.domumornamentum.recipe.ModRecipeTypes.ARCHITECTS_CUTTER.get())
          .stream().filter(holder -> holder.value().getResultItem(level.registryAccess()).is(wanted.getItem()))
          .sorted(Comparator.comparing(RecipeHolder::id)).limit(16)
          .map(holder -> architectsTemplate(holder, wanted)).filter(java.util.Objects::nonNull).toList();
    }

    Collection<String> unsupported(final ServerLevel level, final Item item)
    {
        index(level);
        return unsupported.getOrDefault(item, List.of());
    }

    List<Block> foundingMaterialWorkshops(ServerLevel level,ItemStack wanted){
        var huts=new LinkedHashSet<Block>();
        for(var template:forOutput(level,wanted)){
            if(!(template.recipe() instanceof ArchitectsCutterRecipe)){continue;}
            for(var inputs:variants(template,s->true,s->0)){
                if(template.storage(level,inputs)==null){continue;}
                var carpenter=com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill.DOCraftingModule.getStaticIngredientValidator();
                var mason=com.minecolonies.core.colony.buildings.workerbuildings.BuildingStonemason.DOCraftingModule.getStaticIngredientValidator();
                if(inputs.stream().anyMatch(s->carpenter.test(s).orElse(false))){huts.add(com.minecolonies.api.blocks.ModBlocks.blockHutSawmill);}
                if(inputs.stream().anyMatch(s->mason.test(s).orElse(false))){huts.add(com.minecolonies.api.blocks.ModBlocks.blockHutStonemason);}
            }
        }
        return List.copyOf(huts);
    }

    boolean stillRegistered(final ServerLevel level, final ResourceLocation id, final IRecipeStorage installed)
    {
        final List<ItemStack> inputs = installed.getInput().stream().map(ItemStorage::getItemStack).toList();
        for (final Template template : forOutput(level, installed.getPrimaryOutput()))
        {
            if (id.equals(template.id()) && template.grid() == installed.getGridSize() && inputs.size() == template.slots().size())
            {
                final IRecipeStorage current = template.storage(level, inputs);
                if (current != null && sameLesson(current, installed))
                {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean sameLesson(final IRecipeStorage current, final IRecipeStorage installed)
    {
        if (!ItemStack.matches(current.getPrimaryOutput(), installed.getPrimaryOutput())
              || current.getIntermediate() != installed.getIntermediate() || current.getGridSize() != installed.getGridSize()
              || current.getInput().size() != installed.getInput().size() || current.getSecondaryOutputs().size() != installed.getSecondaryOutputs().size()
              || current.getCraftingTools().size() != installed.getCraftingTools().size())
        {
            return false;
        }
        for (int slot = 0; slot < current.getInput().size(); slot++)
        {
            final var first = current.getInput().get(slot);
            final var other = installed.getInput().get(slot);
            if (first.getAmount() != other.getAmount() || !ItemStack.isSameItemSameComponents(first.getItemStack(), other.getItemStack()))
            {
                return false;
            }
        }
        for (int slot = 0; slot < current.getSecondaryOutputs().size(); slot++)
        {
            if (!ItemStack.matches(current.getSecondaryOutputs().get(slot), installed.getSecondaryOutputs().get(slot)))
            {
                return false;
            }
        }
        for (int slot = 0; slot < current.getCraftingTools().size(); slot++)
        {
            if (!ItemStack.matches(current.getCraftingTools().get(slot), installed.getCraftingTools().get(slot)))
            {
                return false;
            }
        }
        return true;
    }

    private void index(final ServerLevel level)
    {
        if (manager == level.getRecipeManager())
        {
            return;
        }
        clear();
        manager = level.getRecipeManager();
        for (final RecipeHolder<?> holder : manager.getRecipes().stream().sorted(Comparator.comparing(RecipeHolder::id)).toList())
        {
            final Recipe<?> recipe = holder.value();
            final ItemStack output = recipe.getResultItem(level.registryAccess());
            if (output.isEmpty())
            {
                continue;
            }
            if (recipe instanceof ArchitectsCutterRecipe cutter)
            {
                architects.computeIfAbsent(output.getItem(), ignored -> new ArrayList<>()).add(new RecipeHolder<>(holder.id(), cutter));
                unsupported.computeIfAbsent(output.getItem(), ignored -> new LinkedHashSet<>())
                  .add("Architect's Cutter needs exact supported construction materials");
                continue;
            }
            final Template template = template(holder.id(), recipe, output);
            if (template == null)
            {
                unsupported.computeIfAbsent(output.getItem(), item -> new LinkedHashSet<>())
                  .add(String.valueOf(BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer())));
            }
            else
            {
                byOutput.computeIfAbsent(output.getItem(), item -> new ArrayList<>()).add(template);
            }
        }
    }

    private static Template architectsTemplate(final RecipeHolder<ArchitectsCutterRecipe> holder, final ItemStack wanted)
    {
        if (!(holder.value().getBlock() instanceof IMateriallyTexturedBlock textured))
        {
            return null;
        }
        final Map<ResourceLocation, Block> skins = MaterialTextureData.readFromItemStack(wanted).getTexturedComponents();
        final List<List<ItemStack>> slots = new ArrayList<>();
        for (final var component : textured.getComponents())
        {
            final Block material = skins.get(component.getId());
            if (material == null || !material.defaultBlockState().is(component.getValidSkins()))
            {
                // Colored substitutions and optional empty slots are not reproducible via this exact-input adapter.
                return null;
            }
            final ItemStack item = new ItemStack(material);
            if (item.isEmpty())
            {
                return null;
            }
            slots.add(List.of(item));
        }
        return slots.isEmpty() || slots.size() > 9 ? null
          : new Template(holder.id(), holder.value(), wanted.copy(), 3, List.copyOf(slots));
    }

    static Template template(final ResourceLocation id, final Recipe<?> recipe, final ItemStack output)
    {
        final List<Ingredient> ingredients = recipe.getIngredients();
        if (recipe.isSpecial() || ingredients.isEmpty() || ingredients.stream().noneMatch(ingredient -> !ingredient.isEmpty())
              || ingredients.stream().anyMatch(ingredient -> !ingredient.isSimple()))
        {
            return null;
        }
        final int grid;
        final int width;
        if (recipe.getClass() == ShapedRecipe.class && recipe.getSerializer() == RecipeSerializer.SHAPED_RECIPE)
        {
            final ShapedRecipe shaped = (ShapedRecipe) recipe;
            width = shaped.getWidth();
            final int height = shaped.getHeight();
            if (width < 1 || height < 1 || width > 3 || height > 3 || width * height != ingredients.size())
            {
                return null;
            }
            grid = Math.max(2, Math.max(width, height));
        }
        else if (recipe.getClass() == ShapelessRecipe.class && recipe.getSerializer() == RecipeSerializer.SHAPELESS_RECIPE
              && ingredients.size() <= 9)
        {
            grid = ingredients.size() <= 4 ? 2 : 3;
            width = grid;
        }
        else if (recipe.getClass() == SmeltingRecipe.class && recipe.getSerializer() == RecipeSerializer.SMELTING_RECIPE
              && ingredients.size() == 1)
        {
            grid = 1;
            width = 1;
        }
        else
        {
            return null;
        }

        final List<List<ItemStack>> slots = new ArrayList<>(grid * grid);
        for (int slot = 0; slot < grid * grid; slot++)
        {
            final int index = slot / grid * width + slot % grid;
            if (slot % grid >= width || index >= ingredients.size() || ingredients.get(index).isEmpty())
            {
                slots.add(List.of(ItemStack.EMPTY));
                continue;
            }
            final Ingredient ingredient = ingredients.get(index);
            final Map<Item, ItemStack> options = new java.util.LinkedHashMap<>();
            for (final ItemStack sample : ingredient.getItems())
            {
                if (!sample.isEmpty() && ingredient.test(sample))
                {
                    options.putIfAbsent(sample.getItem(), sample.copyWithCount(1));
                }
            }
            if (options.isEmpty())
            {
                return null;
            }
            slots.add(options.values().stream().sorted(Comparator.comparing(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()))).toList());
        }
        return new Template(id, recipe, output.copy(), grid, List.copyOf(slots));
    }

    static List<List<ItemStack>> variants(final Template template, final Predicate<ItemStack> allowed, final ToIntFunction<ItemStack> stock)
    {
        List<Variant> partial = List.of(new Variant(List.of(), Map.of(), 0));
        for (final List<ItemStack> choices : template.slots())
        {
            final List<Variant> next = new ArrayList<>();
            for (final Variant candidate : partial)
            {
                for (final ItemStack choice : choices)
                {
                    if (!choice.isEmpty() && !allowed.test(choice))
                    {
                        continue;
                    }
                    final List<ItemStack> slots = new ArrayList<>(candidate.slots());
                    slots.add(choice);
                    final Map<Item, Integer> used = new HashMap<>(candidate.used());
                    int missing = candidate.missing();
                    if (!choice.isEmpty() && used.merge(choice.getItem(), 1, Integer::sum) > stock.applyAsInt(choice))
                    {
                        missing++;
                    }
                    next.add(new Variant(slots, used, missing));
                }
            }
            next.sort(Comparator.comparingInt(Variant::missing));
            // Different slot selections with the same items produce identical native material demands.
            final var observed = new LinkedHashSet<Map<Item, Integer>>();
            partial = next.stream().filter(candidate -> observed.add(candidate.used())).limit(VARIANTS_PER_RECIPE).toList();
        }
        return partial.stream().map(Variant::slots).toList();
    }
}
