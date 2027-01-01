// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.google.gson.JsonParser;
import com.minecolonies.core.colony.crafting.LootTableAnalyzer.LootDrop;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GatheringSourcesTest
{
    @BeforeAll
    static void bootstrap()
    {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    @Test
    void levelOneNetherExpeditionsUseNativeProvisionsAndLoot() throws IOException
    {
        try (var input = new InputStreamReader(Objects.requireNonNull(getClass().getResourceAsStream(
          "/data/minecolonies/crafterrecipes/netherworker/trip1.json")), StandardCharsets.UTF_8))
        {
            final var trip = JsonParser.parseReader(input).getAsJsonObject();
            assertEquals("netherworker_custom", trip.get("crafter").getAsString());
            assertEquals(1, trip.get("min-building-level").getAsInt());
            assertEquals(1, trip.get("max-building-level").getAsInt());
            assertEquals("minecolonies:recipes/netherworker/trip1", trip.get("loot-table").getAsString());
            assertEquals(3, trip.getAsJsonArray("inputs").size());
            assertFalse(trip.has("result"));
        }
    }

    @Test
    void gatheringMatchesNativePossibleDropsAndKeepsComponents()
    {
        final ItemStack netherrack = new ItemStack(Items.NETHERRACK);
        final ItemStack named = netherrack.copy();
        named.set(DataComponents.CUSTOM_NAME, Component.literal("A named block"));
        final var drops = List.of(new LootDrop(List.of(netherrack.copyWithCount(12)), 0.05f, 0, false),
          new LootDrop(List.of(new ItemStack(Items.GOLD_NUGGET)), 0, 0, false));

        assertTrue(GatheringSources.matchesLoot(drops, netherrack));
        assertFalse(GatheringSources.matchesLoot(drops, named));
        assertFalse(GatheringSources.matchesLoot(drops, new ItemStack(Items.GOLD_NUGGET)));
        assertFalse(GatheringSources.matchesLoot(drops, new ItemStack(Items.ANCIENT_DEBRIS)));
        final var conditional = List.of(new LootDrop(List.of(netherrack), 0.05f, 0, true));
        assertTrue(GatheringSources.matchesLoot(conditional, netherrack));
        assertFalse(GatheringSources.matchesLoot(conditional, netherrack, true));
    }

    @Test
    void lootDescriptorsRefreshWhenMinecraftReplacesTheFrozenRegistryAndTheCacheIsBounded()
    {
        final var cache = new GatheringSources.LootDrops();
        final var initial = new RegistryAccess.ImmutableRegistryAccess(List.of()).freeze();
        final var reloaded = new RegistryAccess.ImmutableRegistryAccess(List.of()).freeze();
        final var analyzes = new AtomicInteger();
        final BiFunction<RegistryAccess.Frozen, ResourceKey<LootTable>, List<LootDrop>> analyze = (registries, table) -> {
            analyzes.incrementAndGet();
            final var item = registries == initial ? Items.NETHERRACK : Items.SOUL_SAND;
            return List.of(new LootDrop(List.of(new ItemStack(item)), 1, 0, false));
        };
        final var reused = ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.withDefaultNamespace("loot_cache/reused"));
        final var drops = cache.read(initial, reused, analyze);
        assertSame(drops, cache.read(initial, reused, analyze));
        assertEquals(1, analyzes.get());
        assertTrue(GatheringSources.matchesLoot(drops, new ItemStack(Items.NETHERRACK)));
        assertTrue(GatheringSources.matchesLoot(cache.read(reloaded, reused, analyze), new ItemStack(Items.SOUL_SAND)));
        assertEquals(2, analyzes.get());
        for (int index = 0; index < GatheringSources.LootDrops.MAX_TABLES; index++)
        {
            final var key = ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.withDefaultNamespace("loot_cache/entry_" + index));
            cache.read(reloaded, key, analyze);
        }
        cache.read(reloaded, reused, analyze);
        assertEquals(3 + GatheringSources.LootDrops.MAX_TABLES, analyzes.get(), "The oldest entry should have been evicted");
    }

    @Test
    void nativeGatheringResultsArePassive()
    {
        assertTrue(new GatheringSources.Result(GatheringSources.State.AVAILABLE, "Possible random loot", null).passive());
        assertTrue(new GatheringSources.Result(GatheringSources.State.BLOCKED, "Needs a portal frame", null).passive());
        assertTrue(new GatheringSources.Result(GatheringSources.State.PLAYER_ACTION_REQUIRED, "No Nether dimension", null).passive());
        assertFalse(new GatheringSources.Result(GatheringSources.State.UNKNOWN, "Source unknown", null).passive());
    }
}
