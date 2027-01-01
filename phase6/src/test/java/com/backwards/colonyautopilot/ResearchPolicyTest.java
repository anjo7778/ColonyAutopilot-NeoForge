// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.crafting.ItemStorage;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ResearchPolicyTest
{
    @Test
    void paidStudyWaitSurvivesTwoWorkdaysWithoutRenewalOrClockRollback() {
        assertFalse(ResearchPolicy.deliveryWindow(-1, 0));
        assertFalse(ResearchPolicy.deliveryWindow(300, 299));
        assertTrue(ResearchPolicy.deliveryWindow(300, 300));
        assertTrue(ResearchPolicy.deliveryWindow(300, 48299));
        assertFalse(ResearchPolicy.deliveryWindow(300, 48300));
        assertFalse(ResearchPolicy.deliveryWindow(300, Long.MAX_VALUE));
    }

    @BeforeAll
    static void bootstrap()
    {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    @Test
    void maskedCapacityLeafIsSkippedButUsefulDescendantsKeepItsPrerequisite()
    {
        assertEquals(Set.of("root", "capacity_bridge", "useful_child", "cross_branch"), ResearchPolicy.usefulClosure(List.of(
          new ResearchPolicy.Value<>("root", List.of(), false, true),
          new ResearchPolicy.Value<>("capacity_leaf", List.of("root"), false, true),
          new ResearchPolicy.Value<>("capacity_bridge", List.of("root"), false, true),
          new ResearchPolicy.Value<>("cross_branch", List.of(), false, true),
          new ResearchPolicy.Value<>("useful_child", List.of("capacity_bridge", "cross_branch"), true, true))));
    }

    @Test
    void unauthorizedForkDoesNotKeepOtherwisePointlessCapacityAncestors()
    {
        assertTrue(ResearchPolicy.usefulClosure(List.of(
          new ResearchPolicy.Value<>("capacity", List.of(), false, true),
          new ResearchPolicy.Value<>("unauthorized_fork", List.of("capacity"), true, false))).isEmpty());
        assertEquals(Set.of("a", "b"), ResearchPolicy.usefulClosure(List.of(
          new ResearchPolicy.Value<>("a", List.of("b"), true, true),
          new ResearchPolicy.Value<>("b", List.of("a"), false, true))));
    }

    @Test
    void liveEssentialBottleneckRanksAheadOfUpcomingMilestone()
    {
        final var decision = DependencyResolver.Decision.<ResearchPlanning.Action>waitFor("actual materials are missing");
        final var urgent = new ResearchPlanning.Focus("Feed the colony", decision, null, 95);
        final var next = new ResearchPlanning.Focus("Later workshop", decision, null, 50);
        assertEquals(ResearchPolicy.Priority.ESSENTIAL, ResearchPolicy.priority(urgent));
        assertEquals(ResearchPolicy.Priority.UPCOMING, ResearchPolicy.priority(next));
        assertTrue(ResearchPolicy.priority(urgent).ordinal() < ResearchPolicy.priority(next).ordinal());
    }

    @Test
    void typedFutureGoalNeverInheritsEssentialOrUpcomingSpendingPriority()
    {
        final var decision = DependencyResolver.Decision.<ResearchPlanning.Action>waitFor("future native work");
        final var improvement = new ResearchPlanning.Focus("Useful future study", decision, null, 95, ResearchPolicy.Priority.IMPROVEMENT);
        final var background = new ResearchPlanning.Focus("Another future study", decision, null, 50, ResearchPolicy.Priority.BACKGROUND);
        assertEquals(ResearchPolicy.Priority.IMPROVEMENT, ResearchPolicy.priority(improvement));
        assertEquals(ResearchPolicy.Priority.BACKGROUND, ResearchPolicy.priority(background));
        assertFalse(ResearchPolicy.priority(improvement).planned());
        assertFalse(ResearchPolicy.priority(background).planned());
    }

    @Test
    void populationValueUsesTheNativeFloorAndConfiguredCeilingWithoutAssumingOneHundred()
    {
        assertFalse(ResearchPolicy.raisesPopulationCapacity(0, 20, 250));
        assertFalse(ResearchPolicy.raisesPopulationCapacity(0, 25.9, 250));
        assertTrue(ResearchPolicy.raisesPopulationCapacity(0, 50, 250));
        assertFalse(ResearchPolicy.raisesPopulationCapacity(25, 50, 25));
        assertFalse(ResearchPolicy.raisesPopulationCapacity(100, 250, 100));
        assertTrue(ResearchPolicy.raisesPopulationCapacity(100, 250, 250));
        assertFalse(ResearchPolicy.raisesPopulationCapacity(250, 500, 250));
    }

    @Test
    void researchDowntimeRequiresReservesAndToolsButDistantBlockedGoalsDoNotIdleIt()
    {
        assertNotNull(ResearchPolicy.downtimeHold(true, false, 0, 0, false, false));
        assertNotNull(ResearchPolicy.downtimeHold(false, true, 0, 0, false, false));
        assertNotNull(ResearchPolicy.downtimeHold(false, false, 1, 0, false, false));
        assertNotNull(ResearchPolicy.downtimeHold(false, false, 0, 1, false, false));
        assertNotNull(ResearchPolicy.downtimeHold(false, false, 0, 0, true, false));
        assertNotNull(ResearchPolicy.downtimeHold(false, false, 0, 0, false, true));
        assertNull(ResearchPolicy.downtimeHold(false, false, 0, 0, false, false));
    }

    @Test
    void lastSlotWaitSurvivesReloadAndExpiresWithoutActualMaterialProgress()
    {
        final var start = ResearchPolicy.SlotWait.load(new CompoundTag()).observe("mod:branch/mod:study", 4, 100);
        final var loaded = ResearchPolicy.SlotWait.load(start.save());
        assertEquals(start, loaded);
        assertTrue(loaded.observe(start.study(), 4, 500).protect(500));
        final var stalled = ResearchPolicy.SlotWait.load(loaded.observe(start.study(), 4, 500).save())
          .observe(start.study(), 4, 100 + ResearchPolicy.SLOT_WAIT_TICKS);
        assertFalse(stalled.protect(100 + ResearchPolicy.SLOT_WAIT_TICKS));
        assertFalse(stalled.observe(start.study(), 3, 6_200).observe(start.study(), 4, 6_300).protect(6_300),
          "Stock oscillation must not reset a stalled reservation");
        assertTrue(stalled.observe(start.study(), 5, 6_300).protect(6_300), "A real new arrival renews the near-ready window");
        assertTrue(stalled.observe("mod:branch/mod:new_study", 0, 6_300).protect(6_300));
    }

    @Test
    void optionalStudyCannotBurnLastSeedsButCanUseARealSurplus()
    {
        final var costs = List.of(new SizedIngredient(Ingredient.of(Items.WHEAT_SEEDS), 2));
        final var local = List.of(new ItemStack(Items.WHEAT_SEEDS, 16));
        final var floors = Map.of(Items.WHEAT_SEEDS, 16);
        assertNotNull(ResearchSupplies.reserveShortage(costs, local, Map.of(), floors));
        assertNull(ResearchSupplies.reserveShortage(costs, local,
          Map.of(new ItemStorage(new ItemStack(Items.WHEAT_SEEDS)), 2), floors));
        assertEquals(16, local.getFirst().getCount(), "Planning must not spend the real University inputs");
    }

    @Test
    void damagedWarehouseToolsCannotCoverTheFreshToolConsumedFromAnExplicitPolicy()
    {
        final var costs = List.of(new SizedIngredient(Ingredient.of(Items.IRON_PICKAXE), 1));
        final var fresh = new ItemStack(Items.IRON_PICKAXE);
        final var damaged = new ItemStack(Items.IRON_PICKAXE); damaged.setDamageValue(20);
        final var floors = Map.of(Items.IRON_PICKAXE, 1);
        final var warehouse = Map.of(ColonyEconomy.key(damaged), 3);
        assertNull(ResearchSupplies.reserveShortage(costs, List.of(fresh), warehouse, floors),
          "Native operating floors intentionally count usable same-item tools");
        assertNotNull(ResearchSupplies.reserveShortage(costs, List.of(fresh), warehouse, floors, floors),
          "An explicit fresh-tool policy must not be covered by differently damaged stock");
        assertNull(ResearchSupplies.reserveShortage(costs, List.of(fresh),
          Map.of(ColonyEconomy.key(damaged), 3, ColonyEconomy.key(fresh), 1), floors, floors));
        assertEquals(0, fresh.getDamageValue());
        assertEquals(20, damaged.getDamageValue());
        assertEquals(1, fresh.getCount());
    }

    @Test
    void researchIngredientsAndCompetingEssentialCostAreAllocatedOnlyOnce()
    {
        final var either = new SizedIngredient(Ingredient.of(Items.OAK_PLANKS, Items.SPRUCE_PLANKS), 4);
        final var exact = new SizedIngredient(Ingredient.of(Items.OAK_PLANKS), 2);
        final var stock = List.of(new ItemStack(Items.OAK_PLANKS, 4), new ItemStack(Items.SPRUCE_PLANKS, 2));
        assertEquals(2, ResearchSupplies.missingUnits(List.of(either, exact), stock));
        assertFalse(ResearchSupplies.canFundBoth(List.of(exact), List.of(either), List.of(new ItemStack(Items.OAK_PLANKS, 4))));
        assertTrue(ResearchSupplies.canFundBoth(List.of(exact), List.of(either), stock));
        assertEquals(4, stock.getFirst().getCount());
        assertEquals(2, stock.getLast().getCount());
    }

    @Test
    void expiredEssentialDeliveryDoesNotVetoUnrelatedFundedResearch()
    {
        final var essential = List.of(new SizedIngredient(Ingredient.of(Items.OAK_PLANKS), 20));
        final var optional = List.of(new SizedIngredient(Ingredient.of(Items.IRON_INGOT), 2));
        final var stock = List.of(new ItemStack(Items.OAK_PLANKS, 3), new ItemStack(Items.IRON_INGOT, 2));
        assertTrue(ResearchSupplies.canSpendAfterProtection(essential, optional, stock));
        assertFalse(ResearchSupplies.canSpendAfterProtection(essential,
          List.of(new SizedIngredient(Ingredient.of(Items.OAK_PLANKS), 1)), stock));
    }
}
