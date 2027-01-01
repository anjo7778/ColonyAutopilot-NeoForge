// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HutRecipeProcurementTest
{
    @BeforeAll
    static void bootstrap()
    {
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void aCommittedWarehouseFloorCannotPayASecondBill()
    {
        final var rack = new ItemStackHandler(3);
        final var planks = new ItemStack(Items.OAK_PLANKS, 9);
        rack.setStackInSlot(0, planks.copy());
        final var trial = new HutRecipeProcurement.Trial(rack, Map.of(ColonyEconomy.key(planks), 1));
        assertFalse(trial.take(planks.copyWithCount(2)));
        assertEquals(9, rack.getStackInSlot(0).getCount());
    }

    @Test
    void copiedPaymentRequiresUnchangedRackAndPreservesAComponentBearingRemainder()
    {
        final var rack = new ItemStackHandler(3);
        final var planks = new ItemStack(Items.OAK_PLANKS, 7);
        final var tool = new ItemStack(Items.STICK);
        tool.set(DataComponents.CUSTOM_NAME, Component.literal("Crafting tool"));
        rack.setStackInSlot(0, planks.copy());
        rack.setStackInSlot(1, tool.copy());
        final var original = new HutRecipeProcurement.Trial(rack, null);
        final var paid = new HutRecipeProcurement.Trial(original);
        assertTrue(paid.take(planks));
        assertTrue(paid.take(tool));
        final var product = new ItemStack(Items.CHEST);
        assertTrue(paid.insert(product));
        assertTrue(paid.insert(tool));
        final var step = new HutRecipeProcurement.Step(product, paid.slots);

        rack.setStackInSlot(2, new ItemStack(Items.STONE));
        assertFalse(original.commit(rack, step));
        assertTrue(ItemStack.matches(planks, rack.getStackInSlot(0)));
        assertTrue(ItemStack.matches(tool, rack.getStackInSlot(1)));

        rack.setStackInSlot(2, ItemStack.EMPTY);
        assertTrue(original.commit(rack, step));
        assertTrue(ItemStack.matches(product, rack.getStackInSlot(0)));
        assertTrue(ItemStack.matches(tool, rack.getStackInSlot(1)));
        assertFalse(original.commit(rack, step));
    }
}
