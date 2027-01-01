// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegistryRecipesTest
{
    @BeforeAll
    static void bootstrap()
    {
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void moddedNamespaceCanUseVanillaSerializerAndKeepsShapedGridHoles()
    {
        final var result = new ItemStack(Items.OAK_FENCE_GATE, 2);
        final var pattern = ShapedRecipePattern.of(Map.of('W', Ingredient.of(Items.OAK_PLANKS), 'S', Ingredient.of(Items.STICK)),
          "WS", " W", "SW");
        final var recipe = new ShapedRecipe("", CraftingBookCategory.BUILDING, pattern, result);
        final var id = ResourceLocation.fromNamespaceAndPath("examplemod", "wooden_gate");
        final var template = RegistryRecipes.template(id, recipe, result);

        assertNotNull(template);
        assertEquals(id, template.id());
        assertEquals(3, template.grid());
        final List<ItemStack> slots = RegistryRecipes.variants(template, item -> true, item -> 0).getFirst();
        assertEquals(9, slots.size());
        assertEquals(Items.OAK_PLANKS, slots.get(0).getItem());
        assertEquals(Items.STICK, slots.get(1).getItem());
        assertTrue(slots.get(2).isEmpty());
        assertTrue(slots.get(3).isEmpty());
        final var input = CraftingInput.of(3, 3, slots);
        assertTrue(recipe.matches(input, null));
        assertEquals(2, recipe.assemble(input, null).getCount());
    }

    @Test
    void alternativesRespectTheWorkerIngredientFilterAndDoNotCountStockTwice()
    {
        final var result = new ItemStack(Items.STICK, 4);
        final Ingredient planks = Ingredient.of(Items.OAK_PLANKS, Items.SPRUCE_PLANKS);
        final var recipe = new ShapelessRecipe("", CraftingBookCategory.MISC, result, NonNullList.of(Ingredient.EMPTY, planks, planks));
        final var template = RegistryRecipes.template(ResourceLocation.withDefaultNamespace("sticks"), recipe, result);

        assertNotNull(template);
        assertEquals(2, template.grid());
        final var supplied = RegistryRecipes.variants(template, item -> true, item -> 1);
        assertTrue(supplied.getFirst().stream().anyMatch(stack -> stack.is(Items.OAK_PLANKS)));
        assertTrue(supplied.getFirst().stream().anyMatch(stack -> stack.is(Items.SPRUCE_PLANKS)));
        final var oakOnly = RegistryRecipes.variants(template, item -> item.is(Items.OAK_PLANKS), item -> 1);
        assertEquals(1, oakOnly.size());
        assertEquals(2, oakOnly.getFirst().stream().filter(item -> item.is(Items.OAK_PLANKS)).count());
    }

    @Test
    void furnaceRecipesAreSeparateAndSpecialProcessorsAndComponentMatchersAreLeftNative()
    {
        final var stone = new ItemStack(Items.STONE);
        final var id = ResourceLocation.withDefaultNamespace("stone");
        final var smelting = new SmeltingRecipe("", CookingBookCategory.BLOCKS, Ingredient.of(Items.COBBLESTONE), stone, 0, 200);
        assertEquals(1, RegistryRecipes.template(id, smelting, stone).grid());

        final var stonecutter = new StonecutterRecipe("", Ingredient.of(Items.STONE), stone);
        assertNull(RegistryRecipes.template(id, stonecutter, stone));
        final var complex = new ShapelessRecipe("", CraftingBookCategory.MISC, stone,
          NonNullList.of(Ingredient.EMPTY, DataComponentIngredient.of(true, new ItemStack(Items.ENCHANTED_BOOK))));
        assertNull(RegistryRecipes.template(id, complex, stone));
    }

    @Test
    void savedOwnershipNamesOnlyTheExactModuleTokenAndRecipe()
    {
        final var grounds = new ColonyGrounds();
        final var lesson = new ColonyGrounds.ProductionLesson(new BlockPos(10, 60, 12), "crafting", "fixture-token",
          ResourceLocation.fromNamespaceAndPath("examplemod", "wooden_gate"));
        grounds.recordProductionLesson(3, lesson);
        final var loaded = ColonyGrounds.load(grounds.save(new CompoundTag(), net.minecraft.core.HolderLookup.Provider.create(java.util.stream.Stream.empty())),
          net.minecraft.core.HolderLookup.Provider.create(java.util.stream.Stream.empty()));
        assertEquals(Set.of(lesson), loaded.productionLessons(3));
        assertTrue(loaded.productionLessons(4).isEmpty());
        loaded.forgetProductionLesson(3, lesson);
        assertTrue(loaded.productionLessons(3).isEmpty());
    }
}
