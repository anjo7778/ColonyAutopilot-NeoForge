// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstructionCommitmentTest
{
    @BeforeAll
    static void bootstrap()
    {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    @Test
    void pendingBillSurvivesReloadWithoutInflatingCountsAndClearsAfterOrderEnds()
    {
        final var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        final var site = new BlockPos(-12, 67, 41);
        final var data = new ColonyGrounds();
        data.commitConstruction(1, site, List.of(new ItemStack(Items.OAK_PLANKS, 142)));
        data.retainConstruction(1, Set.of(site));
        data.retainConstruction(1, Set.of(site));

        final var reloaded = ColonyGrounds.load(data.save(new CompoundTag(), registries), registries);
        final var bill = reloaded.constructionCommitments(1).get(site);
        assertEquals(1, bill.size());
        assertEquals(142, bill.getFirst().getCount());
        assertEquals(Items.OAK_PLANKS, bill.getFirst().getItem());
        assertFalse(reloaded.isDirty());

        reloaded.retainConstruction(1, Set.of());
        assertTrue(reloaded.isDirty());
        assertTrue(ColonyGrounds.load(reloaded.save(new CompoundTag(), registries), registries).constructionCommitments(1).isEmpty());
        assertTrue(ColonyGrounds.load(new CompoundTag(), registries).constructionCommitments(1).isEmpty());
    }
}
