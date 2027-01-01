// GPL-3.0. This class is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.NativeBuilderPlacement;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeBuilderPlacementGameTests
{
    private static final String PACK = "Caledonia";

    @GameTest(template = "colony", batch = "colony_shared_builder_payment", timeoutTicks = 400)
    public static void nativeHelperPaysOnlyForAnEmptyAuthoredCell(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeHelperPaysOnlyForAnEmptyAuthoredCell(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos hutPos = test.absolutePos(new BlockPos(1, 2, 2));
        final BlockPos spawn = hutPos.east();
        final BlockPos anchor = spawn.east();
        final BlockPos first = anchor.east();
        final BlockPos next = first.south();
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("8f0acf2c-2537-42b2-a76d-bdc8dda6a86c"), "SharedBuilderPayment"));
        owner.setPos(hutPos.getX() + 0.5, hutPos.getY(), hutPos.getZ() + 0.5);
        final var colony = manager.createColony(level, hutPos, owner, "Native Builder Payment", PACK);
        test.assertTrue(colony != null, "Could not create the disposable placement colony");
        try
        {
            for (final BlockPos pos : BlockPos.betweenClosed(hutPos, next.above(2)))
            {
                level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                if (pos.getY() == hutPos.getY())
                {
                    level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                }
            }
            level.setBlockAndUpdate(hutPos, ModBlocks.blockHutBuilder.defaultBlockState());
            final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(hutPos);
            tile.setStructurePack(StructurePacks.getStructurePack(PACK));
            tile.setBlueprintPath("fundamentals/builder1.blueprint");
            tile.setSchematicCorners(hutPos, hutPos.above());
            final var hut = colony.getServerBuildingManager().addNewBuilding(tile, level);
            test.assertTrue(hut != null, "Could not register the native Builder's Hut");
            hut.setBuildingLevel(1);
            hut.onUpgradeComplete(null, 1);
            final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(spawn), true);
            test.assertTrue(hut.getModule(WorkerBuildingModule.class).assignCitizen(citizen), "Could not hire a real Builder");
            final var worker = citizen.getEntity().orElseThrow();
            test.assertTrue(citizen.getInventory().insertItem(0, new ItemStack(Items.STONE_BRICKS, 2), false).isEmpty(),
              "Could not stock exact helper materials");

            final var brick = Blocks.STONE_BRICKS.defaultBlockState();
            final var blueprint = new Blueprint((short) 2, (short) 1, (short) 2, level.registryAccess());
            blueprint.addBlockState(new BlockPos(1, 0, 0), brick);
            blueprint.addBlockState(new BlockPos(1, 0, 1), brick);
            blueprint.setCachePrimaryOffset(BlockPos.ZERO);

            level.setBlockAndUpdate(first, Blocks.GLASS.defaultBlockState());
            test.assertTrue(!NativeBuilderPlacement.place(worker, first, brick, blueprint, anchor)
                  && level.getBlockState(first).is(Blocks.GLASS) && count(worker) == 2,
              "The helper overwrote an occupied plot or lost materials");
            level.setBlockAndUpdate(first, Blocks.AIR.defaultBlockState());
            test.assertTrue(NativeBuilderPlacement.place(worker, first, brick, blueprint, anchor)
                  && level.getBlockState(first).is(Blocks.STONE_BRICKS) && count(worker) == 1,
              "Native Structurize placement did not consume exactly one real helper block");
            test.assertTrue(!NativeBuilderPlacement.place(worker, first, brick, blueprint, anchor) && count(worker) == 1,
              "Retry consumed stock for the installed block");
            InventoryUtils.reduceStackInItemHandler(citizen.getInventory(), new ItemStack(Items.STONE_BRICKS));
            test.assertTrue(NativeBuilderPlacement.canReach(worker, next), "The empty-stock test cell is out of reach");
            test.assertTrue(!NativeBuilderPlacement.place(worker, next, brick, blueprint, anchor) && level.getBlockState(next).isAir() && count(worker) == 0,
              "An empty helper inventory could still place a blueprint block");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static int count(final AbstractEntityCitizen worker)
    {
        return InventoryUtils.getItemCountInItemHandler(worker.getInventoryCitizen(), Items.STONE_BRICKS);
    }
}
