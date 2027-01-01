// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class AddonOrdersTest
{
    private static final String OWNER = "test_addon";
    private static final AddonApi.ColonyRef COLONY = new AddonApi.ColonyRef(ResourceLocation.parse("minecraft:overworld"), 4);

    @Test
    void preservesGrantsRequirementsAndNativeIdentityWhileSkippingOneCorruptRequest()
    {
        final var ledger = new AddonOrders();
        final var valid = entry(0).update(AddonApi.State.STARTED, "Under construction", "build|4|17|1", 200, 400);
        final var broken = entry(1);
        assertTrue(ledger.permission(COLONY.id(), OWNER, AddonApi.Capability.REGIONS, true));
        assertTrue(ledger.add(valid));
        assertTrue(ledger.add(broken));
        final var saved = ledger.save(new CompoundTag(), null);
        final var orders = saved.getList("colonies", Tag.TAG_COMPOUND).getCompound(0).getList("orders", Tag.TAG_COMPOUND);
        orders.getCompound(1).putString("native", "build|unparseable");
        final var restored = AddonOrders.read(saved, null);
        assertEquals(valid, restored.get(COLONY.id(), valid.key()));
        assertNull(restored.get(COLONY.id(), broken.key()));
        assertTrue(restored.authorized(COLONY.id(), OWNER, AddonApi.Capability.REGIONS));
        assertFalse(restored.authorized(COLONY.id(), OWNER, AddonApi.Capability.CONSTRUCTION));
        assertFalse(restored.add(broken), "A lost native work identity must not be admitted as new paid work");
        assertFalse(restored.add(entry(2)), "New work waits until the damaged ledger is recovered");
        final var continued = valid.update(AddonApi.State.COMPLETED, "Existing native work finished", "build|4|17|1", 300, 0);
        restored.put(continued);
        assertEquals(continued, restored.get(COLONY.id(), valid.key()));
    }

    @Test
    void unknownFutureFormatIsPreservedWithoutAllowingDowngradeWrites()
    {
        final var ledger = new AddonOrders();
        assertTrue(ledger.add(entry(0).update(AddonApi.State.STARTED, "Paid native order", "build|4|17|1", 200, 400)));
        assertTrue(ledger.permission(COLONY.id(), OWNER, AddonApi.Capability.MILITARY, true));
        assertTrue(ledger.selectMilitary(COLONY.id(), OWNER));
        final var future = ledger.save(new CompoundTag(), null);
        future.putInt("format", 999);
        future.putString("futurePaymentReceipt", "must-survive-downgrade");
        final var expected = future.copy();
        final var restored = AddonOrders.read(future, null);
        future.remove("futurePaymentReceipt");
        assertFalse(restored.add(entry(0)));
        assertFalse(restored.permission(COLONY.id(), OWNER, AddonApi.Capability.MILITARY, true));
        assertFalse(restored.selectMilitary(COLONY.id(), OWNER));
        assertFalse(restored.selectProgression(COLONY.id(), OWNER));
        restored.put(entry(1));
        restored.forget(COLONY.id());
        restored.observeStudies(Map.of(ResourceLocation.parse("test_addon:new_study"), ResourceLocation.parse("test_addon:branch")));
        final var saved = restored.save(new CompoundTag(), null);
        assertEquals(expected, saved);
        saved.putString("futurePaymentReceipt", "caller mutation");
        assertEquals(expected, restored.save(new CompoundTag(), null));
    }

    @Test
    void activeCapArchivesTheExactTerminalReceiptWithoutAllowingItsIdToReplay()
    {
        final var ledger = new AddonOrders();
        for (int index = 0; index < AddonOrders.MAX_PER_OWNER; index++)
        {
            assertTrue(ledger.add(entry(index)));
        }
        final var next = entry(AddonOrders.MAX_PER_OWNER);
        assertFalse(ledger.add(entry(1)));
        assertFalse(ledger.add(next));
        ledger.put(entry(0).update(AddonApi.State.COMPLETED, "Finished", "", 10, 0));
        assertTrue(ledger.add(next));
        assertEquals(AddonApi.State.COMPLETED, ledger.get(COLONY.id(), entry(0).key()).result().state());
        assertEquals(1, ledger.archivedCount(COLONY.id()));
        assertFalse(ledger.add(entry(0)));
        assertEquals(AddonOrders.MAX_PER_OWNER, ledger.entries(COLONY.id()).size());
        final var restored = AddonOrders.read(ledger.save(new CompoundTag(), null), null);
        assertEquals(ledger.get(COLONY.id(), entry(0).key()), restored.get(COLONY.id(), entry(0).key()));
        assertFalse(restored.add(entry(0)));
    }

    @Test
    void archivedPaidDeliveryRetainsExactQuantityAfterReloadAndCannotReopen()
    {
        final var ledger = new AddonOrders();
        final var key = new AddonOrders.Key(OWNER, ResourceLocation.fromNamespaceAndPath(OWNER, "station/bolt_batch/1"));
        final var request = new AddonApi.Request(COLONY, key.id(), 60,
          new AddonApi.Resource(ResourceLocation.parse("aw_vehicles:ballista_bolt"), 16, AddonApi.ResourceUse.DELIVER, new BlockPos(10, 70, 10)), null, List.of());
        final var paid = new AddonOrders.Entry(key, request, new AddonApi.Result(AddonApi.State.ACCEPTED, "pending"), "", 0, 0)
          .delivery(AddonApi.State.COMPLETED, "Sixteen native bolts physically delivered", "", 16, 40, 0);
        assertTrue(ledger.add(paid));
        for (int index = 0; index < AddonOrders.MAX_PER_OWNER; index++) { assertTrue(ledger.add(entry(index))); }
        assertEquals(1, ledger.archivedCount(COLONY.id()));
        final var restored = AddonOrders.read(ledger.save(new CompoundTag(), null), null);
        assertEquals(paid, restored.get(COLONY.id(), key));
        assertEquals(16L, restored.get(COLONY.id(), key).result().measurements().get("delivered"));
        assertFalse(restored.add(paid));
        restored.put(new AddonOrders.Entry(key, request, new AddonApi.Result(AddonApi.State.ACCEPTED, "replay"), "", 100, 0));
        assertEquals(paid, restored.get(COLONY.id(), key));
    }

    @Test
    void saturatedReceiptArchiveHoldsNewWorkInsteadOfDroppingIdempotence()
    {
        final var ledger = new AddonOrders();
        for (int index = 0; index < AddonOrders.MAX_ARCHIVED + AddonOrders.MAX_PER_OWNER; index++)
        {
            assertTrue(ledger.add(entry(index).update(AddonApi.State.COMPLETED, "paid", "", index, 0)));
        }
        assertEquals(AddonOrders.MAX_ARCHIVED, ledger.archivedCount(COLONY.id()));
        assertFalse(ledger.add(entry(100_000)));
        final var restored = AddonOrders.read(ledger.save(new CompoundTag(), null), null);
        assertFalse(restored.add(entry(100_000)));
        assertEquals(AddonApi.State.COMPLETED, restored.get(COLONY.id(), entry(0).key()).result().state());
    }

    @Test
    void corruptReceiptFailsClosedWithoutDiscardingOtherValidReceipts()
    {
        final var ledger = new AddonOrders();
        for (int index = 0; index <= AddonOrders.MAX_PER_OWNER; index++)
        {
            assertTrue(ledger.add(entry(index).update(AddonApi.State.COMPLETED, "paid", "", index, 0)));
        }
        final var saved = ledger.save(new CompoundTag(), null);
        saved.getList("colonies", Tag.TAG_COMPOUND).getCompound(0).getList("receipts", Tag.TAG_COMPOUND).getCompound(0).putString("state", "INVALID");
        final var restored = AddonOrders.read(saved, null);
        assertFalse(restored.add(entry(10_000)));
        assertFalse(AddonOrders.read(restored.save(new CompoundTag(), null), null).add(entry(10_000)));
        assertEquals(AddonApi.State.COMPLETED, restored.get(COLONY.id(), entry(1).key()).result().state());
    }

    @Test
    void militaryAuthorityAndGrantPersistWithoutReinterpretingLegacyBits()
    {
        final var ledger = new AddonOrders();
        assertFalse(ledger.selectMilitary(COLONY.id(), OWNER));
        assertTrue(ledger.permission(COLONY.id(), OWNER, AddonApi.Capability.MILITARY, true));
        assertTrue(ledger.selectMilitary(COLONY.id(), OWNER));
        final var saved = ledger.save(new CompoundTag(), null);
        final var restored = AddonOrders.read(saved, null);
        assertEquals(OWNER, restored.militaryOwner(COLONY.id()));
        assertTrue(restored.authorized(COLONY.id(), OWNER, AddonApi.Capability.MILITARY));
        restored.permission(COLONY.id(), OWNER, AddonApi.Capability.MILITARY, false);
        assertEquals(OWNER, restored.militaryOwner(COLONY.id()));
        assertNull(restored.militaryOwner(COLONY.id() + 1));
        saved.remove("militaryGrants");
        final var legacy = AddonOrders.read(saved, null);
        assertNull(legacy.militaryOwner(COLONY.id()));
        assertFalse(legacy.authorized(COLONY.id(), OWNER, AddonApi.Capability.MILITARY));
    }

    @Test
    void explicitNativeControlSurvivesProviderReclaimsAndReload()
    {
        final var ledger = new AddonOrders();
        assertTrue(ledger.permission(COLONY.id(), OWNER, AddonApi.Capability.MILITARY, true));
        assertTrue(ledger.claimMilitary(COLONY.id(), OWNER));
        assertTrue(ledger.claimMilitary(COLONY.id(), OWNER));
        assertTrue(ledger.selectMilitary(COLONY.id(), null));
        assertFalse(ledger.claimMilitary(COLONY.id(), OWNER));
        assertNull(ledger.militaryOwner(COLONY.id()));
        final var restored = AddonOrders.read(ledger.save(new CompoundTag(), null), null);
        assertFalse(restored.claimMilitary(COLONY.id(), OWNER));
        assertTrue(restored.selectMilitary(COLONY.id(), OWNER));
        assertTrue(restored.claimMilitary(COLONY.id(), OWNER));
        assertTrue(restored.permission(COLONY.id(), "other_addon", AddonApi.Capability.MILITARY, true));
        assertFalse(restored.claimMilitary(COLONY.id(), "other_addon"));
        // Choosing native before a provider is installed must also be durable.
        assertTrue(ledger.selectMilitary(COLONY.id() + 1, null));
        final var initiallyNative = AddonOrders.read(ledger.save(new CompoundTag(), null), null);
        assertTrue(initiallyNative.permission(COLONY.id() + 1, OWNER, AddonApi.Capability.MILITARY, true));
        assertFalse(initiallyNative.claimMilitary(COLONY.id() + 1, OWNER));
    }

    @Test
    void approvedInfrastructurePoseSurvivesReloadAndLegacyConstructorKeepsZeroRotation()
    {
        final var ledger = new AddonOrders();
        final var key = new AddonOrders.Key(OWNER, ResourceLocation.fromNamespaceAndPath(OWNER, "platform/1"));
        final var blueprint = ResourceLocation.fromNamespaceAndPath(OWNER, "artillery/platform.blueprint");
        final var request = new AddonApi.Request(COLONY, key.id(), 50, new AddonApi.Infrastructure(blueprint, BlockPos.ZERO, 3), null, List.of());
        final var entry = new AddonOrders.Entry(key, request, new AddonApi.Result(AddonApi.State.ACCEPTED, "pending"), "", 0, 0);
        assertTrue(ledger.add(entry));
        assertEquals(entry, AddonOrders.read(ledger.save(new CompoundTag(), null), null).get(COLONY.id(), key));
        assertEquals(0, new AddonApi.Infrastructure(blueprint, BlockPos.ZERO).quarterTurns());
    }

    @Test
    void newIncidentGrantsPersistWithoutReinterpretingUnknownLegacyBits()
    {
        final var ledger = new AddonOrders();
        assertTrue(ledger.permission(COLONY.id(), OWNER, AddonApi.Capability.REGIONS, true));
        assertTrue(ledger.permission(COLONY.id(), OWNER, AddonApi.Capability.INCIDENTS, true));
        final var saved = ledger.save(new CompoundTag(), null);
        final var restored = AddonOrders.read(saved, null);
        assertTrue(restored.authorized(COLONY.id(), OWNER, AddonApi.Capability.INCIDENTS));
        assertTrue(restored.authorized(COLONY.id(), OWNER, AddonApi.Capability.REGIONS));
        assertFalse(restored.authorized(COLONY.id(), OWNER, AddonApi.Capability.RESOURCES));

        saved.remove("incidentGrants");
        final var legacy = AddonOrders.read(saved, null);
        assertTrue(legacy.authorized(COLONY.id(), OWNER, AddonApi.Capability.REGIONS));
        assertFalse(legacy.authorized(COLONY.id(), OWNER, AddonApi.Capability.INCIDENTS));
    }

    @Test
    void progressionSelectionNeedsASeparateGrantAndIsIsolatedAcrossColonies()
    {
        final int id = COLONY.id();
        final var ledger = new AddonOrders();
        assertFalse(ledger.selectProgression(id, OWNER));
        assertTrue(ledger.permission(id, OWNER, AddonApi.Capability.PROGRESSION, true));
        assertTrue(ledger.permission(id, "other_provider", AddonApi.Capability.PROGRESSION, true));
        assertNull(ledger.progressionOwner(id));
        assertTrue(ledger.selectProgression(id, OWNER));
        assertTrue(ledger.selectProgression(id, "other_provider"));
        assertEquals("other_provider", ledger.progressionOwner(id));
        assertNull(ledger.progressionOwner(id + 1));
        assertFalse(ledger.authorized(id, "other_provider", AddonApi.Capability.RESEARCH));
        final var saved = ledger.save(new CompoundTag(), null);
        final var restored = AddonOrders.read(saved, null);
        assertEquals("other_provider", restored.progressionOwner(id));
        assertTrue(restored.permission(id, "other_provider", AddonApi.Capability.PROGRESSION, false));
        final var inactive = AddonOrders.read(restored.save(new CompoundTag(), null), null);
        assertEquals("other_provider", inactive.progressionOwner(id));
        assertFalse(inactive.authorized(id, "other_provider", AddonApi.Capability.PROGRESSION));
        assertTrue(inactive.selectProgression(id, null));
        assertNull(inactive.progressionOwner(id));

        saved.remove("progressionGrants");
        final var legacy = AddonOrders.read(saved, null);
        assertNull(legacy.progressionOwner(id));
        assertFalse(legacy.authorized(id, OWNER, AddonApi.Capability.PROGRESSION));
    }

    @Test
    void explicitStaffCapacityReplacesTheNativeAutopilotLimitWithoutStacking()
    {
        assertEquals(3, ProviderProgression.effectiveStaffLimit(3, OptionalInt.empty()));
        assertEquals(2, ProviderProgression.effectiveStaffLimit(3, OptionalInt.of(2)));
        assertEquals(3, ProviderProgression.effectiveStaffLimit(3, OptionalInt.of(0)));
        assertEquals(3, ProviderProgression.effectiveStaffLimit(3, OptionalInt.of(4)));
    }

    @Test
    void removedProvidersLeaveAnExactStudyBindingWithoutAwardingResearchOrGrants()
    {
        final var branch = ResourceLocation.parse("test_addon:supply");
        final var study = ResourceLocation.parse("test_addon:supply/handling");
        final var nativeBranch = ResourceLocation.parse("minecolonies:technology");
        final var ledger = new AddonOrders();
        ledger.observeStudies(Map.of(study, branch));
        final var saved = ledger.save(new CompoundTag(), null);
        final var detachedDatapack = AddonOrders.read(saved, null);
        detachedDatapack.observeStudies(Map.of());
        assertTrue(detachedDatapack.knowsStudy(branch, study));
        assertFalse(detachedDatapack.knowsStudy(nativeBranch, study));
        assertFalse(detachedDatapack.authorized(COLONY.id(), OWNER, AddonApi.Capability.RESEARCH));
        assertNull(detachedDatapack.progressionOwner(COLONY.id()));
        assertTrue(detachedDatapack.entries(COLONY.id()).isEmpty());
        saved.remove("providerStudies");
        assertFalse(AddonOrders.read(saved, null).knowsStudy(branch, study));
    }

    @Test
    void partialReservationMigratesAndRoundTripsWithoutRenewingItsLeaseOrReclaimingReleasedStock()
    {
        final var ledger = new AddonOrders();
        final var partial = reservation(50, AddonApi.ResourceUse.RESERVE_PARTIAL);
        final var held = AddonReservation.EMPTY.allocate(10, 4, true, 24_100).release(2);
        final var running = partial.reserve(AddonApi.State.STARTED, "Partially reserved", held, 100, 300);
        assertTrue(ledger.add(running));

        final var original = reservation(51, AddonApi.ResourceUse.RESERVE)
          .update(AddonApi.State.STARTED, "Legacy full reservation", "reservation", 200, 24_200);
        assertTrue(ledger.add(original));
        final var restored = AddonOrders.read(ledger.save(new CompoundTag(), null), null);
        assertEquals(running, restored.get(COLONY.id(), partial.key()));
        assertEquals(new AddonReservation(10, 0, 24_200), restored.get(COLONY.id(), original.key()).reservation());
        assertEquals(new AddonReservation(8, 2, 24_100), held.allocate(10, 100, true, 48_100));
        assertEquals(4, held.reconcile(0).allocate(10, 4, true, 48_100).amount());
        assertEquals(AddonReservation.EMPTY, AddonReservation.EMPTY.allocate(10, 4, false, 24_100));
    }

    private static AddonOrders.Entry reservation(final int index, final AddonApi.ResourceUse use)
    {
        final var id = ResourceLocation.fromNamespaceAndPath(OWNER, "reservation_" + index);
        final var stock = new AddonApi.Resource(ResourceLocation.parse("minecraft:quartz"), 10, use, null);
        final var request = new AddonApi.Request(COLONY, id, 60, stock, null, List.of());
        return new AddonOrders.Entry(new AddonOrders.Key(OWNER, id), request, new AddonApi.Result(AddonApi.State.ACCEPTED, "Waiting"), "", 0, 0);
    }

    @Test
    void recoveredMultiStackDeliveryKeepsCompletedAmountAndExactInFlightBatch()
    {
        final var id = ResourceLocation.fromNamespaceAndPath(OWNER, "delivery");
        final var supply = new AddonApi.Resource(ResourceLocation.parse("minecraft:quartz"), 80, AddonApi.ResourceUse.DELIVER, new BlockPos(1, 2, 3));
        final var request = new AddonApi.Request(COLONY, id, 60, supply, null, List.of());
        final var key = new AddonOrders.Key(OWNER, id);
        final String identity = "delivery|fa8ce9b8-53bd-4f6b-9a5a-a8b9437dc0a4|16";
        final var pending = new AddonOrders.Entry(key, request, new AddonApi.Result(AddonApi.State.ACCEPTED, "Queued"), "", 0, 0)
          .delivery(AddonApi.State.STARTED, "Second batch", identity, 64, 1_200, 1_400);
        final var orders = new AddonOrders();
        assertTrue(orders.add(pending));
        final var restored = AddonOrders.read(orders.save(new CompoundTag(), null), null).get(COLONY.id(), key);
        assertEquals(pending, restored);
        assertEquals(16, AddonRuntime.deliveryBatch(restored));
        assertEquals(16, AddonRuntime.remainingDelivery(restored, supply));
    }

    private static AddonOrders.Entry entry(final int index)
    {
        final var id = ResourceLocation.fromNamespaceAndPath(OWNER, "work_" + index);
        final var region = new AddonApi.Region(ResourceLocation.fromNamespaceAndPath(OWNER, "homes"), BlockPos.ZERO, new BlockPos(64, 100, 64));
        final var build = new AddonApi.Construction(ResourceLocation.parse("minecolonies:blockhuthome"), 1, 2, new BlockPos(15, 22, 15), List.of("caledonia"));
        final var needs = new AddonApi.Requirement(AddonApi.RequirementType.RESEARCH, ResourceLocation.parse("minecolonies:woodwork"), 1,
          ResourceLocation.parse("minecolonies:civilian"));
        final var request = new AddonApi.Request(COLONY, id, 40, build, region, List.of(needs));
        return new AddonOrders.Entry(new AddonOrders.Key(OWNER, id), request, new AddonApi.Result(AddonApi.State.ACCEPTED, "Waiting"), "", 0, 0);
    }
}
