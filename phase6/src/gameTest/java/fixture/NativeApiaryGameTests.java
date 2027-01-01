// GPL-3.0. Only included in the headless GameTest environment.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.ProtectedZones;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBeekeeper;
import com.minecolonies.core.colony.jobs.JobBeekeeper;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkBeekeeper;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeApiaryGameTests
{
    private static final String PACK = "Minecolonies Original";

    private record Keeper(BuildingBeekeeper hut, ICitizenData citizen, EntityAIWorkBeekeeper ai) {}

    @GameTest(template = "colony", batch = "colony_native_apiaries", timeoutTicks = 400)
    public static void nativeBeekeepersHarvestOnlyOwnedRegisteredHives(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeBeekeepersHarvestOnlyOwnedRegisteredHives(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 3, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("1678914e-5a67-4f0f-b51f-4a0789b7ab70"), "ApiaryFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Native Apiary Test", PACK);
        test.assertTrue(colony != null, "Could not create a disposable Apiary colony");
        try
        {
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.apiaries", "true");
            setting(test, colony, "zones.enabled", "true");
            setting(test, colony, "workforce.enabled", "true");
            final Keeper west = staff(test, colony, center.west(2), center.north());
            final Keeper east = staff(test, colony, center.east(4), center.north(2));
            final BlockPos westHive = center.west().south(3);
            final BlockPos sharedHive = center.south(3);
            final BlockPos eastHive = center.east(3).south(3);
            fill(colony, level, westHive);
            fill(colony, level, eastHive);
            fill(colony, level, sharedHive);
            west.hut().addHive(westHive);
            west.hut().addHive(sharedHive);
            east.hut().addHive(eastHive);
            east.hut().addHive(sharedHive);

            final var target = EntityAIWorkBeekeeper.class.getDeclaredMethod("getHiveToHarvest");
            target.setAccessible(true);
            final var harvest = EntityAIWorkBeekeeper.class.getDeclaredMethod("harvestHoney");
            harvest.setAccessible(true);
            final Object eastTarget = target.invoke(east.ai());
            test.assertTrue(eastHive.equals(eastTarget), "East Beekeeper should select " + eastHive + " instead of " + eastTarget);
            collect(test, level, east, eastHive, harvest, 1);
            test.assertTrue(target.invoke(east.ai()) == null && honey(level, sharedHive) == 5,
              "The second Beekeeper attempted a full hive owned by its neighbor");

            protect(test, colony, level, westHive);
            test.assertTrue(sharedHive.equals(target.invoke(west.ai())), "A protected hive was offered for native collection");
            collect(test, level, west, sharedHive, harvest, 1);
            test.assertTrue(target.invoke(west.ai()) == null && honey(level, westHive) == 5,
              "The protected hive was drained or still available for managed collection");

            fill(colony, level, sharedHive);
            employmentProtection(colony, level, east.citizen(), true);
            test.assertTrue(target.invoke(west.ai()) == null && sharedHive.equals(target.invoke(east.ai())),
              "Managed selection intruded on the protected Beekeeper's original registration");
            employmentProtection(colony, level, east.citizen(), false);
            west.hut().removeHive(sharedHive);
            test.assertTrue(sharedHive.equals(target.invoke(east.ai())), "Changing the native registration did not release harvest ownership immediately");
            collect(test, level, east, sharedHive, harvest, 2);

            setting(test, colony, "cooperation.apiaries", "false");
            test.assertTrue(westHive.equals(target.invoke(west.ai())), "Disabling cooperation did not restore native selection");
            test.succeed();
        }
        catch (final ReflectiveOperationException ex)
        {
            throw new IllegalStateException("Could not exercise native Beekeeper actions", ex);
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static Keeper staff(final GameTestHelper test, final IColony colony, final BlockPos hut, final BlockPos spawn)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(hut.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(hut, ModBlocks.blockHutBeekeeper.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(hut);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath("agriculture/husbandry/beekeeper2.blueprint");
        tile.setSchematicCorners(hut.offset(-1, -1, -1), hut.offset(1, 2, 1));
        final var building = (BuildingBeekeeper) colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Could not register a real Apiary");
        building.setBuildingLevel(2);
        building.onUpgradeComplete(null, 2);
        building.getSetting(BuildingBeekeeper.MODE).set(BuildingBeekeeper.HONEY);
        level.setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(spawn, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(spawn.above(), Blocks.AIR.defaultBlockState());
        final ICitizenData citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(spawn), true);
        citizen.setSaturation(20);
        test.assertTrue(citizen.getEntity().isPresent() && building.getModule(WorkerBuildingModule.class).assignCitizen(citizen)
              && citizen.getJob() instanceof JobBeekeeper, "Could not staff a native Apiary");
        test.assertTrue(citizen.getInventory().insertItem(0, new ItemStack(Items.GLASS_BOTTLE, 4), false).isEmpty(),
          "Could not stock the Beekeeper's bottles");
        final var job = (JobBeekeeper) citizen.getJob();
        job.createAI();
        return new Keeper(building, citizen, job.getWorkerAI());
    }

    private static void collect(final GameTestHelper test, final ServerLevel level, final Keeper keeper, final BlockPos hive,
      final java.lang.reflect.Method harvest, final int total) throws ReflectiveOperationException
    {
        final var worker = keeper.citizen().getEntity().orElseThrow();
        worker.getNavigation().stop();
        worker.setPos(hive.getX() + 0.5, hive.getY(), hive.getZ() - 0.5);
        harvest.invoke(keeper.ai());
        test.assertTrue(honey(level, hive) == 0
              && InventoryUtils.getItemCountInItemHandler(keeper.citizen().getInventory(), Items.HONEY_BOTTLE) == total
              && InventoryUtils.getItemCountInItemHandler(keeper.citizen().getInventory(), Items.GLASS_BOTTLE) == 4 - total,
          "Native harvest did not drain a full hive and exchange exactly one bottle");
    }

    private static void fill(final IColony colony, final ServerLevel level, final BlockPos pos)
    {
        final var chunkPos = new ChunkPos(pos);
        final var chunk = level.getChunk(chunkPos.x, chunkPos.z);
        final var manager = IColonyManager.getInstance();
        final IColony existing = manager.getColonyByPosFromWorld(level, pos);
        if (existing == null)
        {
            final var old = manager.getClaimData(level.dimension(), chunkPos);
            final var claim = old == null ? ((Colony) colony).claimNewChunk(chunkPos) : old;
            claim.addColony(colony.getID(), chunk);
            claim.setOwningColony(colony.getID(), chunk);
        }
        if (manager.getColonyByPosFromWorld(level, pos) != colony)
        {
            throw new IllegalStateException("Fixture hive is outside its disposable colony: " + pos.toShortString());
        }
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos.north(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.north().above(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.north().below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, Blocks.BEEHIVE.defaultBlockState().setValue(BeehiveBlock.HONEY_LEVEL, 5));
    }

    private static int honey(final ServerLevel level, final BlockPos hive)
    {
        return BeehiveBlockEntity.getHoneyLevel(level.getBlockState(hive));
    }

    private static void protect(final GameTestHelper test, final IColony colony, final ServerLevel level, final BlockPos pos)
      throws ReflectiveOperationException
    {
        final var get = ProtectedZones.class.getDeclaredMethod("get", ServerLevel.class);
        get.setAccessible(true);
        final Class<?> footprint = Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
        final var box = footprint.getDeclaredConstructor(int.class, int.class, int.class, int.class);
        box.setAccessible(true);
        final var add = ProtectedZones.class.getDeclaredMethod("add", int.class, footprint);
        add.setAccessible(true);
        test.assertTrue(Boolean.TRUE.equals(add.invoke(get.invoke(null, level), colony.getID(),
          box.newInstance(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()))), "Could not register native plot protection");
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }

    private static void employmentProtection(final IColony colony, final ServerLevel level, final ICitizenData citizen,
      final boolean protect)
    {
        final var server = level.getServer();
        final String action = protect ? "protect" : "unprotect";
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
          "colonyautopilot workforce " + action + " " + citizen.getId() + " " + colony.getID());
    }
}
