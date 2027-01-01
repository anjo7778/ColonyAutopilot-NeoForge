// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class InfrastructureIdentityTest
{
    private static final String OWNER = "test_addon";
    private static final AddonApi.ColonyRef COLONY = new AddonApi.ColonyRef(ResourceLocation.parse("minecraft:overworld"), 4);
    private static final BlockPos ANCHOR = new BlockPos(10, 70, 20);

    @Test
    void legacyFormatsMigrateWithoutDroppingPendingInfrastructureOrAuthority()
    {
        for (final int format : List.of(1, 2))
        {
            final var ledger = new AddonOrders();
            final var original = entry("infra|" + ANCHOR.asLong(), AddonApi.State.STARTED);
            assertTrue(ledger.add(original));
            assertTrue(ledger.permission(COLONY.id(), OWNER, AddonApi.Capability.MILITARY, true));
            assertTrue(ledger.selectMilitary(COLONY.id(), OWNER));
            final var legacy = ledger.save(new CompoundTag(), null);
            legacy.putInt("format", format);
            final var restored = AddonOrders.read(legacy, null);
            assertEquals(original, restored.get(COLONY.id(), original.key()));
            assertEquals(OWNER, restored.militaryOwner(COLONY.id()));
            assertTrue(restored.authorized(COLONY.id(), OWNER, AddonApi.Capability.MILITARY));
            final var rewritten = restored.save(new CompoundTag(), null);
            assertEquals(3, rewritten.getInt("format"), "New order identities require a format old readers preserve opaquely");
            assertEquals(original, AddonOrders.read(rewritten, null).get(COLONY.id(), original.key()));
        }
    }

    @Test
    void pendingInfrastructurePreservesTheExactNativeOrderAndLegacySiteIdentity()
    {
        for (final String identity : List.of("infra|" + ANCHOR.asLong(), "infra|" + ANCHOR.asLong() + "|29"))
        {
            final var ledger = new AddonOrders();
            final var original = entry(identity, AddonApi.State.STARTED);
            assertTrue(ledger.add(original));
            final var restored = AddonOrders.read(ledger.save(new CompoundTag(), null), null);
            assertEquals(original, restored.get(COLONY.id(), original.key()));
            assertFalse(restored.add(original), "A restored pending ID must not create a second native platform");
            final var failed = original.update(AddonApi.State.FAILED, "Original native order ended", identity, 400, 0);
            restored.put(failed);
            final var reopened = AddonOrders.read(restored.save(new CompoundTag(), null), null);
            assertEquals(failed, reopened.get(COLONY.id(), original.key()));
            assertFalse(reopened.add(original), "A removed native platform cannot restart under its original paid ID");
        }
    }

    @Test
    void malformedNewInfrastructureOrderCannotSilentlyBecomeAnUnboundLegacyRequest()
    {
        for (final String suffix : List.of("0", "-1", "not-an-order", "29|extra"))
        {
            final var ledger = new AddonOrders();
            final var original = entry("infra|" + ANCHOR.asLong() + "|29", AddonApi.State.STARTED);
            assertTrue(ledger.add(original));
            final var saved = ledger.save(new CompoundTag(), null);
            saved.getList("colonies", Tag.TAG_COMPOUND).getCompound(0).getList("orders", Tag.TAG_COMPOUND)
              .getCompound(0).putString("native", "infra|" + ANCHOR.asLong() + "|" + suffix);
            final var restored = AddonOrders.read(saved, null);
            assertNull(restored.get(COLONY.id(), original.key()));
            assertFalse(restored.add(original), "Unreadable native order identity must not authorize repeat construction");
        }
    }

    private static AddonOrders.Entry entry(final String identity, final AddonApi.State state)
    {
        final var key = new AddonOrders.Key(OWNER, ResourceLocation.fromNamespaceAndPath(OWNER, "platform"));
        final var request = new AddonApi.Request(COLONY, key.id(), 65,
          new AddonApi.Infrastructure(ResourceLocation.parse("colonyoverhaul:infrastructure/artillery/spruce1.blueprint"), ANCHOR), null, List.of());
        return new AddonOrders.Entry(key, request, new AddonApi.Result(state, "Native Builder order filed"), identity, 10, 200);
    }
}
