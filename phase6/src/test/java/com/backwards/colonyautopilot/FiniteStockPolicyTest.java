// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class FiniteStockPolicyTest
{
    private static final HolderLookup.Provider REGISTRIES = HolderLookup.Provider.create(Stream.empty());

    @Test
    void refillsToTargetAcrossSmallDeliveriesThenWaitsUntilMinimum()
    {
        final var band = new FiniteStockPolicy.Band(32, 160, 192);
        var decision = FiniteStockPolicy.decide(band, 20, 20, 0, false);
        assertTrue(decision.replenishing());
        assertEquals(140, decision.order());
        decision = FiniteStockPolicy.decide(band, 84, 84, 0, decision.replenishing());
        assertEquals(76, decision.order(), "A single stack arriving must not stop a refill above the low-water mark");
        decision = FiniteStockPolicy.decide(band, 160, 160, 0, true);
        assertFalse(decision.replenishing());
        assertEquals(0, FiniteStockPolicy.decide(band, 64, 64, 0, false).order());
        assertEquals(144, FiniteStockPolicy.decide(band, 16, 16, 0, false).order());
    }

    @Test
    void committedOrdersAndPhysicalWorkplaceCargoLimitOnlyAdditionalDemand()
    {
        final var band = new FiniteStockPolicy.Band(16, 64, 80);
        assertEquals(8, FiniteStockPolicy.decide(band, 8, 40, 32, false).order());
        assertEquals(0, FiniteStockPolicy.decide(band, 8, 80, 0, false).order());
        assertTrue(FiniteStockPolicy.decide(band, 8, 80, 0, false).capped());
        assertEquals(0, FiniteStockPolicy.decide(band, 8, 8, 56, false).order(), "Another automatic demand already covers the target");
    }

    @Test
    void overlappingPoliciesShareOneBandAndConflictsAreRejected()
    {
        final var first = new FiniteStockPolicy("construction", "minecraft:oak_log", 32, 96, 128);
        final var second = new FiniteStockPolicy("fuel", "minecraft:oak_log", 64, 192, 256);
        final var merged = FiniteStockPolicy.reconcile(List.of(first, second));
        assertEquals(1, merged.size());
        assertEquals(new FiniteStockPolicy.Band(64, 128, 128), merged.get("minecraft:oak_log"));
        assertThrows(IllegalArgumentException.class, () -> FiniteStockPolicy.reconcile(List.of(first,
          new FiniteStockPolicy("contradiction", "minecraft:oak_log", 256, 256, 256))));
    }

    @Test
    void survivalFloorIsCombinedByMaximumWithoutDuplicatedReservations()
    {
        final var band = new FiniteStockPolicy.Band(8, 16, 32).withOperatingFloor(64);
        assertEquals(new FiniteStockPolicy.Band(64, 64, 64), band);
        assertEquals(0, FiniteStockPolicy.decide(band, 4, 4, 60, false).order());
    }

    @Test
    void malformedOrUnboundedQuantitiesCannotCreateOrders()
    {
        assertThrows(IllegalArgumentException.class, () -> new FiniteStockPolicy("x", "minecraft:stone", -1, 5, 10));
        assertThrows(IllegalArgumentException.class, () -> new FiniteStockPolicy("x", "minecraft:stone", 10, 5, 10));
        assertThrows(IllegalArgumentException.class, () -> new FiniteStockPolicy("x", "minecraft:stone", 1, 5, Integer.MAX_VALUE));
        assertEquals(0, FiniteStockPolicy.decide(new FiniteStockPolicy.Band(8, 16, 32), 0, Integer.MAX_VALUE,
          Integer.MAX_VALUE, true).order());
    }

    @Test
    void savedRefillAndPoliciesRemainIsolatedAcrossColoniesAndReloads()
    {
        final var data = new ColonyGrounds();
        final var policy = new FiniteStockPolicy("spares", "examplemod:tool", 4, 16, 32);
        data.setStockPolicy(3, policy);
        data.setStockPolicy(4, new FiniteStockPolicy("spares", "examplemod:tool", 1, 2, 3));
        data.setReplenishingStock(3, policy.item(), true);
        final var loaded = ColonyGrounds.load(data.save(new CompoundTag(), REGISTRIES), REGISTRIES);
        assertEquals(policy, loaded.stockPolicies(3).get("spares"));
        assertEquals(2, loaded.stockPolicies(4).get("spares").target());
        assertTrue(loaded.replenishingStock(3, policy.item()));
        assertFalse(loaded.replenishingStock(4, policy.item()));
        loaded.removeStockPolicy(3, "spares");
        assertFalse(loaded.replenishingStock(3, policy.item()));
        assertEquals(1, loaded.stockPolicies(4).size());
        loaded.forget(4);
        assertTrue(loaded.stockPolicies(4).isEmpty());
    }

    @Test
    void rejectedUpdatesAreAtomicAndRemovingOneOverlapRetainsRefill()
    {
        final var data = new ColonyGrounds();
        final var first = new FiniteStockPolicy("one", "minecraft:stone", 2, 4, 8);
        data.setStockPolicy(1, first);
        assertThrows(IllegalArgumentException.class, () -> data.setStockPolicy(1,
          new FiniteStockPolicy("two", "minecraft:stone", 10, 16, 32)));
        assertEquals(1, data.stockPolicies(1).size());
        data.setStockPolicy(1, new FiniteStockPolicy("two", "minecraft:stone", 4, 8, 16));
        data.setReplenishingStock(1, "minecraft:stone", true);
        data.removeStockPolicy(1, "one");
        assertTrue(data.replenishingStock(1, "minecraft:stone"));
    }

    @Test
    void invalidSavedPolicyDoesNotDiscardValidPoliciesOrOtherColonyState()
    {
        final var data = new ColonyGrounds();
        data.setStockPolicy(1, new FiniteStockPolicy("valid", "minecraft:stone", 1, 2, 3));
        final var tag = data.save(new CompoundTag(), REGISTRIES);
        final var colony = tag.getList("colonies", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        final var invalid = new CompoundTag();
        invalid.putString("name", "invalid");
        invalid.putString("item", "minecraft:stone");
        invalid.putInt("minimum", 999);
        invalid.putInt("target", -1);
        invalid.putInt("maximum", 0);
        colony.getList("finiteStockPolicies", net.minecraft.nbt.Tag.TAG_COMPOUND).add(invalid);
        final var loaded = ColonyGrounds.load(tag, REGISTRIES);
        assertEquals(1, loaded.stockPolicies(1).size());
        assertTrue(loaded.stockPolicies(1).containsKey("valid"));
    }

    @Test
    void changingPolicyItemReleasesOnlyAbandonedRefillState()
    {
        final var data = new ColonyGrounds();
        data.setStockPolicy(1, new FiniteStockPolicy("spares", "minecraft:stone_axe", 1, 2, 4));
        data.setReplenishingStock(1, "minecraft:stone_axe", true);
        data.setStockPolicy(1, new FiniteStockPolicy("spares", "minecraft:iron_axe", 1, 2, 4));
        assertFalse(data.replenishingStock(1, "minecraft:stone_axe"));
        data.setReplenishingStock(1, "minecraft:stone_axe", true);
        assertFalse(data.replenishingStock(1, "minecraft:stone_axe"), "No abandoned policy should accumulate active reservations");
    }
}
