package com.backwards.colonyautopilot;

import static org.junit.jupiter.api.Assertions.*;
import com.backwards.colonyautopilot.api.SupplyAcquisition.*;
import com.minecolonies.api.colony.IColony;
import java.lang.reflect.Proxy;
import java.util.Set;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class SupplyAcquisitionsTest {
    private static final UUID REQUEST = UUID.fromString("00000000-0000-0000-0000-000000000019");
    private static final ResourceLocation ITEM = ResourceLocation.parse("minecraft:quartz");
    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        net.neoforged.fml.loading.LoadingModList.of(java.util.List.of(), java.util.List.of(), java.util.List.of(), java.util.List.of(), java.util.Map.of());
        Bootstrap.bootStrap();
    }

    private static IColony colony() {
        return (IColony) Proxy.newProxyInstance(IColony.class.getClassLoader(), new Class<?>[] {IColony.class}, (proxy, method, args) -> {
            if (method.getName().equals("getID")) { return 19; }
            throw new AssertionError("Unexpected colony mutation or observation: " + method);
        });
    }
    private static SupplyAcquisitions restored(int delivered, int inTransit, boolean terminal) {
        var root = new CompoundTag(); var records = new CompoundTag(); var row = new CompoundTag();
        row.putInt("colony", 19); row.putUUID("request", REQUEST); row.putString("item", ITEM.toString());
        row.putString("provider", "example"); row.putInt("count", 6); row.putLong("warehouse", 1L);
        row.putString("state", terminal ? "PARTIAL" : "OWNED"); row.putInt("delivered", delivered);
        row.putInt("inTransit", inTransit); row.putBoolean("terminal", terminal);
        records.put("19/minecraft:quartz", row); root.put("claims", records); root.putInt("version", 1); root.putLong("generation", 1);
        return SupplyAcquisitions.read(root, null);
    }
    @Test void availabilityCannotResetPriorOwnershipAfterReload() {
        var row = restored(0, 0, false).save(new CompoundTag(), null)
            .getCompound("claims").getCompound("19/minecraft:quartz");
        assertTrue(SupplyAcquisitions.committed(row));
        row.putString("state", "RESERVED");
        assertFalse(SupplyAcquisitions.committed(row));
        row.putString("state", "BLOCKED");
        assertFalse(SupplyAcquisitions.committed(row));
        for (String field : new String[]{"delivered", "inTransit", "routed", "committed"}) {
            row.putInt(field, 1);
            assertTrue(SupplyAcquisitions.committed(row), field);
            row.remove(field);
        }
    }

    @Test void resumedSpendingReleasesOnlyConfirmedEmptyCancellations() {
        var colony = colony();
        var sample = new ItemStack(Items.QUARTZ);
        for (int delivered : new int[]{0, 2}) {
            var save = restored(delivered, 0, true).save(new CompoundTag(), null);
            save.getCompound("claims").getCompound("19/minecraft:quartz").putString("state", "CANCELLED");
            var data = SupplyAcquisitions.read(save, null);
            data.refresh(colony, null, Set.of(ITEM), false);
            assertNotNull(data.availableAtDepot(colony, sample));
            data = SupplyAcquisitions.read(data.save(new CompoundTag(), null), null);
            data.refresh(colony, null, Set.of(ITEM), true);
            if (delivered == 0) {
                assertNull(data.availableAtDepot(colony, sample));
                assertFalse(data.review(colony, null, null, sample, false));
            } else {
                assertEquals(delivered, data.availableAtDepot(colony, sample).count());
            }
        }
    }

    @Test void existingClaimPreventsAnotherLaunchAfterReload() {
        var data = restored(0, 6, false); var sample = new ItemStack(Items.QUARTZ, 6);
        assertTrue(data.review(colony(), null, null, sample, true));
        assertEquals(0, data.availableAtDepot(colony(), sample).count());
    }
    @Test void onlyPhysicallyReceivedUnitsCanBeRoutedOnceAcrossReload() {
        var data = restored(2, 4, false); var sample = new ItemStack(Items.QUARTZ, 6); var colony = colony();
        var stock = data.availableAtDepot(colony, sample); assertEquals(2, stock.count());
        data.routed(colony, sample, stock, 2); data.routed(colony, sample, stock, 2);
        var replay = SupplyAcquisitions.read(data.save(new CompoundTag(), null), null);
        assertEquals(0, replay.availableAtDepot(colony, sample).count());
        assertEquals(2, replay.save(new CompoundTag(), null).getCompound("claims").getCompound("19/minecraft:quartz").getInt("routed"));
    }
    @Test void partialDeliveryRetainsOwnershipUntilTheShortageCloses() {
        var data = restored(2, 0, true); var colony = colony(); var sample = new ItemStack(Items.QUARTZ, 6);
        data.refresh(colony, null, Set.of(ITEM), true); assertTrue(data.review(colony, null, null, sample, true));
        data.refresh(colony, null, Set.of(), true); assertNull(data.availableAtDepot(colony, sample));
    }
    @Test void carriedQuartzAtThePhysicalCeilingKeepsItsOriginalWarehouseTarget() {
        var data = restored(0, 1, false); var colony = colony(); var quartz = new ItemStack(Items.QUARTZ);
        var band = new FiniteStockPolicy.Band(1, 1, 1);
        assertEquals(0, FiniteStockPolicy.decide(band, 0, 1, 0, true).order());
        assertTrue(data.keepWarehouseTarget(colony, quartz, true, 0, band.target()));
        assertEquals(0, data.availableAtDepot(colony, quartz).count());
        assertTrue(data.keepWarehouseTarget(colony, quartz, false, 1, band.target()));
        assertFalse(data.keepWarehouseTarget(colony, quartz, true, 1, band.target()));
        var received = restored(1, 0, true).availableAtDepot(colony, quartz);
        assertEquals(1, received.count());
        assertEquals(net.minecraft.core.BlockPos.of(1L), received.warehouse());
    }

    @Test void paidDepotAndPartialCollectionSurviveReload() {
        var colony = colony(); var quartz = new ItemStack(Items.QUARTZ);
        var saved = restored(4, 0, true).save(new CompoundTag(), null);
        var location = new net.minecraft.core.BlockPos(5, 68, 9);
        saved.getCompound("claims").getCompound("19/minecraft:quartz").putLong("depot", location.asLong());
        var data = SupplyAcquisitions.read(saved, null);
        var stock = data.availableAtDepot(colony, quartz);
        assertEquals(location, stock.depot());
        data.routed(colony, quartz, stock, 2);
        data.routed(colony, quartz, stock, 2);
        var pending = SupplyAcquisitions.read(data.save(new CompoundTag(), null), null).availableAtDepot(colony, quartz);
        assertEquals(2, pending.count());
        assertEquals(location, pending.depot());
        assertEquals(REQUEST, pending.request());
    }

    @Test void unsupportedSaveVersionPreservesClaimsAndPreventsReplacement() {
        var unknown = new CompoundTag(); unknown.putInt("version", 99); unknown.putString("pending", "original operation");
        var data = SupplyAcquisitions.read(unknown, null);
        assertTrue(data.review(colony(), null, null, new ItemStack(Items.QUARTZ), true));
        assertEquals(unknown, data.save(new CompoundTag(), null));
    }
    @Test void providerCannotReportNegativeCargoOrMoreThanOneBatch() {
        assertThrows(IllegalArgumentException.class, () -> new Reply(State.OWNED, -1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new Reply(State.OWNED, 64, 1, 1));
    }
}
