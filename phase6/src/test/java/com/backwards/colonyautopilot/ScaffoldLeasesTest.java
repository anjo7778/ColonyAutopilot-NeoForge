// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.workorders.WorkOrderType;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ScaffoldLeasesTest
{
    @BeforeAll
    static void bootstrap()
    {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    @Test
    void savesTheExactAirOriginAndExpectedScaffoldingAcrossReload()
    {
        final var data = new ScaffoldLeases();
        final var lease = lease(1, 3, 10);
        assertTrue(data.reserve(lease));

        final var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        final var saved = data.save(new CompoundTag(), registries);
        final var loaded = ScaffoldLeases.load(saved, registries);
        final var recovered = loaded.at(lease.pos());
        assertEquals(lease, recovered);
        assertSame(Blocks.CAVE_AIR.defaultBlockState(), recovered.original());
        assertSame(recovered, loaded.forOrder(1, 3));
        assertNull(loaded.forOrder(2, 3));
        assertFalse(loaded.release(lease));
        assertTrue(loaded.release(recovered));
        assertFalse(loaded.release(recovered));
        assertNull(ScaffoldLeases.load(loaded.save(new CompoundTag(), registries), registries).at(lease.pos()));
    }

    @Test
    void malformedBlockRecordsConferNoOwnership()
    {
        final var data = new ScaffoldLeases();
        final var missingOriginal = lease(1, 3, 10);
        final var missingProperty = lease(1, 4, 20);
        assertTrue(data.reserve(missingOriginal));
        assertTrue(data.reserve(missingProperty));

        final var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        final var saved = data.save(new CompoundTag(), registries);
        final var rows = saved.getList("scaffolds", Tag.TAG_COMPOUND);
        rows.getCompound(0).getCompound("original").remove("Name");
        rows.getCompound(1).getCompound("placed").getCompound("Properties").remove("distance");
        final var loaded = ScaffoldLeases.load(saved, registries);
        assertNull(loaded.at(missingOriginal.pos()));
        assertNull(loaded.at(missingProperty.pos()));
    }

    @Test
    void eachOrderAndFloorHasOneOwnerAndSweepsRotateAcrossColonies()
    {
        final var data = new ScaffoldLeases();
        final var first = lease(1, 3, 10);
        final var second = lease(2, 3, 30);
        final var third = lease(2, 4, 40);
        assertTrue(data.reserve(first));
        assertFalse(data.reserve(lease(1, 3, 20)));
        assertFalse(data.reserve(lease(2, 3, 10)));
        assertTrue(data.reserve(second));
        assertTrue(data.reserve(third));
        assertEquals(List.of(first, second), data.nextBatch(2));
        assertEquals(List.of(third, first), data.nextBatch(2));
        assertEquals(List.of(second, third), data.nextBatch(2));
        assertEquals(1, data.forColony(1).size());
        assertEquals(2, data.forColony(2).size());
    }

    @Test
    void validatesLocalRouteAndBoundsTheNumberOfLeases()
    {
        final var data = new ScaffoldLeases();
        final var lease = lease(1, 3, 10);
        assertTrue(lease.matchesRoute(List.of(lease.before(), lease.pos().above(), lease.after())));
        assertFalse(lease.matchesRoute(List.of(lease.before(), lease.pos().above(), lease.after().east())));
        assertFalse(lease.matchesRoute(List.of(lease.before().north(), lease.before(), lease.pos().above(), lease.after())));
        for (int index = 0; index < 16; index++)
        {
            assertTrue(data.reserve(lease(1, index + 1, 10 + index)));
        }
        assertFalse(data.reserve(lease(1, 17, 30)));
        assertTrue(data.reserve(lease(2, 17, 30)));
    }

    @Test
    void preservesExternalRemovalAcrossReloadAndCanRetireItAfterTheOrderEnds()
    {
        final var data = new ScaffoldLeases();
        final var lease = lease(1, 3, 10);
        assertTrue(data.reserve(lease));
        data.relinquish(lease.pos());
        assertNull(data.at(lease.pos()));
        assertNull(data.forOrder(1, 3));
        assertTrue(data.manuallyReleased(1, 3, lease.pos()));
        assertFalse(data.manuallyReleased(2, 3, lease.pos()));
        assertFalse(data.reserve(lease(2, 4, 10)));
        for (int index = 0; index < 15; index++)
        {
            assertTrue(data.reserve(lease(1, index + 4, 11 + index)));
        }
        assertFalse(data.reserve(lease(1, 19, 30)));

        final var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        final var loaded = ScaffoldLeases.load(data.save(new CompoundTag(), registries), registries);
        assertTrue(loaded.manuallyReleased(1, 3, lease.pos()));
        assertFalse(loaded.reserve(lease));
        final var retained = loaded.nextManualBatch(1);
        assertEquals(List.of(lease), retained);
        loaded.forgetManualRelease(lease);
        assertTrue(loaded.manuallyReleased(1, 3, lease.pos()));
        loaded.forgetManualRelease(retained.getFirst());
        assertFalse(loaded.manuallyReleased(1, 3, lease.pos()));
        assertTrue(loaded.reserve(lease));
    }

    @Test
    void deeperFoundingExitIsBoundedAndEachPaidStepRetainsIndependentProvenance(){
        var data=new ScaffoldLeases();
        var hall=new BlockPos(8,65,8);
        for(int i=0;i<6;i++){
            var pos=hall.east(i+2);
            var step=new ScaffoldLeases.Lease(1,8,WorkOrderType.BUILD,1,hall,"Caledonia","fundamentals/townhall1.blueprint",
                0,pos.west(),pos.east().above(2),pos,Blocks.AIR.defaultBlockState(),Blocks.COBBLESTONE.defaultBlockState());
            assertTrue(data.reserve(step));
            assertFalse(data.reserve(step));
        }
        assertFalse(data.canExtendFoundingExit(1,8));
        data.relinquish(hall.east(2));
        assertTrue(data.manuallyReleased(1,8,hall.east(2)));
        assertEquals(5,data.forColony(1).size());
        assertFalse(data.canExtendFoundingExit(1,8));
        assertFalse(data.reserve(lease(1,8,30)));
    }

    private static ScaffoldLeases.Lease lease(final int colony, final int order, final int x)
    {
        final var floor = new BlockPos(x, 64, 8);
        final var feet = floor.above();
        final var scaffold = Blocks.SCAFFOLDING.defaultBlockState().setValue(ScaffoldingBlock.DISTANCE, 0);
        return new ScaffoldLeases.Lease(colony, order, WorkOrderType.BUILD, 1, new BlockPos(8, 65, 8),
          "Caledonia", "citizen/residence1.blueprint", 1, feet.west(), feet.east(), floor,
          Blocks.CAVE_AIR.defaultBlockState(), scaffold);
    }
}
