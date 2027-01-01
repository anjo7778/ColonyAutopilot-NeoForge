// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.crafting.ItemStorage;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResearchSupplyRequestsTest
{
    @BeforeAll
    static void bootstrap()
    {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    @Test
    void nativeRequestAcceptsOnlyValidAlternativesAndCanDeliverPartialStock()
    {
        final SizedIngredient cost = new SizedIngredient(Ingredient.of(Items.OAK_PLANKS, Items.SPRUCE_PLANKS), 96);
        final var options = ResearchSupplyRequests.requestOptions(cost);
        final var request = ResearchSupplyRequests.newRequest(options, "Woodwork", cost.count());

        assertEquals(2, options.size());
        assertEquals(64, request.getCount());
        assertEquals(1, request.getMinimumCount());
        assertTrue(request.matches(new ItemStack(Items.OAK_PLANKS)));
        assertTrue(request.matches(new ItemStack(Items.SPRUCE_PLANKS)));
        assertFalse(request.matches(new ItemStack(Items.OAK_LOG)));
    }

    @Test
    void changingResearchOrTagOptionsInvalidatesTheOutstandingRequest()
    {
        final List<ItemStack> options = List.of(new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.SPRUCE_PLANKS));
        final var request = ResearchSupplyRequests.newRequest(options, "Woodwork", 12);

        assertTrue(ResearchSupplyRequests.acceptsCurrentCost(request, "Woodwork", options.reversed()));
        assertFalse(ResearchSupplyRequests.acceptsCurrentCost(request, "A different research", options));
        assertFalse(ResearchSupplyRequests.acceptsCurrentCost(request, "Woodwork",
          List.of(new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.BIRCH_PLANKS))));
    }

    @Test
    void researchPreservesCommittedConstructionAndEmergencyStock()
    {
        final ItemStack oak = new ItemStack(Items.OAK_PLANKS);
        final ItemStack spruce = new ItemStack(Items.SPRUCE_PLANKS);
        final ItemStorage oakKey = new ItemStorage(oak, false, false);
        final ItemStorage spruceKey = new ItemStorage(spruce, false, false);
        final var total = Map.of(oakKey, 64, spruceKey, 24);
        final var alternatives = List.of(oak, spruce);
        final var plan = ColonyEconomy.researchStockRequest(alternatives, 64, List.of(total), Map.of(spruceKey, 18));
        final var request = ResearchSupplyRequests.newRequest(plan.options(), "Woodwork", plan.limit(), plan.leaveBehind());

        assertEquals(18, request.getCount());
        assertEquals(6, request.getLeftOver());
        assertFalse(request.matches(oak));
        assertTrue(ResearchSupplyRequests.acceptsCurrentCost(request, "Woodwork", alternatives));
        assertEquals(0, ColonyEconomy.researchStockRequest(alternatives, 64, List.of(total), Map.of()).limit());
    }

    @Test
    void researchCanDrawFromTwoWarehousesWithoutSpendingTheColonyWideFloor()
    {
        final ItemStack oak = new ItemStack(Items.OAK_LOG);
        final ItemStorage key = new ItemStorage(oak, false, false);
        final var first = ColonyEconomy.researchStockRequest(List.of(oak), 24,
          List.of(Map.of(key, 32), Map.of(key, 32)), Map.of(key, 24));
        assertEquals(12, first.limit());
        assertEquals(20, first.leaveBehind());
        final var second = ColonyEconomy.researchStockRequest(List.of(oak), 12,
          List.of(Map.of(key, 20), Map.of(key, 32)), Map.of(key, 12));
        assertEquals(12, second.limit());
        assertEquals(20, second.leaveBehind());
        assertEquals(new WarehouseReserves.Draw(6, 4), WarehouseReserves.draw(List.of(10, 5), 11));
        assertEquals(new WarehouseReserves.Draw(8, 0), WarehouseReserves.draw(List.of(2, 8, 4), 14));
    }

    @Test
    void forecastAllocatesMixedResearchIngredientsOnceAcrossSeveralStudies()
    {
        final var oak = new ItemStorage(new ItemStack(Items.OAK_PLANKS));
        final var spruce = new ItemStorage(new ItemStack(Items.SPRUCE_PLANKS));
        final var either = Ingredient.of(Items.OAK_PLANKS, Items.SPRUCE_PLANKS);
        final var local = new java.util.LinkedHashMap<>(Map.of(oak, 2));
        final var warehouse = new java.util.LinkedHashMap<>(Map.of(spruce, 5));
        final var studies = List.of(new ResearchDirector.ForecastCost("First", List.of(new SizedIngredient(either, 5))),
          new ResearchDirector.ForecastCost("Second", List.of(new SizedIngredient(Ingredient.of(Items.SPRUCE_PLANKS), 4))));
        assertEquals(Map.of(spruce, 2), ColonyEconomy.researchForecast(studies, local, warehouse));
        assertEquals(0, local.get(oak));
        assertEquals(0, warehouse.get(spruce));
    }

    @Test
    void constructionAndResearchDrawFromOneUncommittedPoolInPortfolioOrder()
    {
        final var plank = new ItemStorage(new ItemStack(Items.OAK_PLANKS));
        final var studies = List.of(new ResearchDirector.ForecastCost("Woodwork",
          List.of(new SizedIngredient(Ingredient.of(Items.OAK_PLANKS), 6))));
        final var bills = List.of(Map.of(plank, 6));
        final var local = Map.of(plank, 2);
        final var spendable = new java.util.LinkedHashMap<>(Map.of(plank, 7));

        final var constructionFirst = ColonyEconomy.projectForecast(bills, studies, local, new java.util.LinkedHashMap<>(spendable), false);
        assertTrue(constructionFirst.construction().isEmpty());
        assertEquals(Map.of(plank, 3), constructionFirst.research());

        final var researchFirst = ColonyEconomy.projectForecast(bills, studies, local, new java.util.LinkedHashMap<>(spendable), true);
        assertEquals(Map.of(plank, 3), researchFirst.construction());
        assertTrue(researchFirst.research().isEmpty());
        assertEquals(Map.of(plank, 2), local, "A forecast must not change University stock");
        assertEquals(Map.of(plank, 7), spendable, "Project ordering must not change the source snapshot");
    }

    @Test
    void eligibleStockedResearchCanProceedPastAnUnsuppliedGoalWithoutReplacingAnActiveDelivery()
    {
        assertTrue(ResearchDirector.supplyRank(false, true) > ResearchDirector.supplyRank(false, false));
        assertTrue(ResearchDirector.supplyRank(true, false) > ResearchDirector.supplyRank(false, true));
    }

    @Test
    void aReceivingUniversityOutranksAFullUniversityAndAnAssignedDeliveryKeepsItsDestination()
    {
        assertTrue(ResearchDirector.universitySupplyRank(false, 32) > ResearchDirector.universitySupplyRank(false, 0));
        assertTrue(ResearchDirector.universitySupplyRank(true, 0) > ResearchDirector.universitySupplyRank(false, 64));
    }

    @Test
    void anUnroutedRequestMustStillFitNewReservations()
    {
        final var options = List.of(new ItemStack(Items.OAK_PLANKS));
        final var request = ResearchSupplyRequests.newRequest(options, "Woodwork", 32, 6);
        assertTrue(ResearchSupplyRequests.stillFits(request, new ResearchSupplyRequests.RequestPlan(options, 64, 6)));
        assertFalse(ResearchSupplyRequests.stillFits(request, new ResearchSupplyRequests.RequestPlan(options, 16, 6)));
        assertFalse(ResearchSupplyRequests.stillFits(request, new ResearchSupplyRequests.RequestPlan(options, 32, 12)));
    }

    @Test
    void componentSpecificCostDoesNotTurnIntoARequestForAnyItemOfItsType()
    {
        final Ingredient ingredient = DataComponentIngredient.of(true, new ItemStack(Items.ENCHANTED_BOOK));
        assertTrue(ResearchSupplyRequests.requestOptions(new SizedIngredient(ingredient, 1)).isEmpty());
    }
}
