// GPL-3.0. This class is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.blocks.BlockScarecrow;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeFarmTeamGameTests
{
    private static final String PACK = "Caledonia";

    @GameTest(template = "colony", batch = "colony_native_farm_teams", timeoutTicks = 400)
    public static void separateNativeFarmersReceiveSeparateFields(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> separateNativeFarmersReceiveSeparateFields(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 3));
        final var colonies = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("d15a32ea-4d20-44c5-ba4f-e43e925b88ae"), "FarmTeamFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final IColony colony = colonies.createColony(level, center, owner, "Headless Native Farm Team", PACK);
        try
        {
            test.assertTrue(colony != null, "Could not create the disposable farm colony");
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.farming", "true");
            setting(test, colony, "cooperation.serverTickLimitMs", "200");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 1);
            final var west = hut(test, colony, ModBlocks.blockHutFarmer, center.west(16), "agriculture/horticulture/farmer", 1);
            final var east = hut(test, colony, ModBlocks.blockHutFarmer, center.east(16), "agriculture/horticulture/farmer", 1);
            final var manual = hut(test, colony, ModBlocks.blockHutFarmer, center.north(15), "agriculture/horticulture/farmer", 1);
            final var westFields = west.getModule(BuildingFarmer.FarmerFieldsModule.class);
            final var eastFields = east.getModule(BuildingFarmer.FarmerFieldsModule.class);
            final var manualFields = manual.getModule(BuildingFarmer.FarmerFieldsModule.class);
            staff(test, colony, west, center.south());
            staff(test, colony, east, center.south(2));
            staff(test, colony, manual, center.south(3));
            manualFields.setAssignManually(true);
            review(colony);
            final FarmField westField = field(test, colony, west.getID().south(10));
            final FarmField eastField = field(test, colony, east.getID().south(10));
            final FarmField overlapping = field(test, colony, east.getID().north(9));
            final FarmField overlapNeighbor = field(test, colony, east.getID().north(10));
            final FarmField manualField = field(test, colony, manual.getID().north(6));
            overlapNeighbor.setSeed(new ItemStack(Items.BEETROOT_SEEDS));
            test.assertTrue(manualFields.assignExtension(manualField), "Could not prepare an existing manual field");
            westFields.onColonyTick(colony);
            eastFields.onColonyTick(colony);
            test.assertTrue(!westField.isTaken() && !eastField.isTaken(), "Native automatic claims raced cooperative selection");
            review(colony);
            test.assertTrue(west.getID().equals(westField.getBuildingId()) && east.getID().equals(eastField.getBuildingId()),
              "Native fields were not divided between equipped farmers at the nearest huts");
            test.assertTrue(westFields.getBuildingExtensionToWorkOn() == westField && eastFields.getBuildingExtensionToWorkOn() == eastField,
              "Native farmer task selectors did not obtain separate owned fields");
            test.assertTrue(!overlapping.isTaken() && !overlapNeighbor.isTaken(), "Overlapping assignment escaped protection");
            test.assertTrue(manual.getID().equals(manualField.getBuildingId()) && manualFields.getOwnedExtensions().size() == 1,
              "Automatic allocation edited an existing manually managed assignment");
            review(colony);
            test.assertTrue(westFields.getOwnedExtensions().size() == 1 && eastFields.getOwnedExtensions().size() == 1,
              "Repeat scheduling exceeded native field capacity");
            final var demand = operatingReserves(colony);
            test.assertTrue(Integer.valueOf(27).equals(demand.get(Items.WHEAT_SEEDS)) && !demand.containsKey(Items.BEETROOT_SEEDS),
              "Seed reserves did not reflect exactly the three loaded native owned fields: " + demand);

            harvest(test, west, east, westField, eastField);

            setting(test, colony, "cooperation.enabled", "false");
            westFields.freeExtension(westField);
            test.assertTrue(Integer.valueOf(18).equals(operatingReserves(colony).get(Items.WHEAT_SEEDS)),
              "A released field retained its operating seed demand");
            westFields.onColonyTick(colony);
            test.assertTrue(westFields.getOwnedExtensions().size() == 1, "Disabling cooperation did not restore native allocation");
            test.succeed();
        }
        finally
        {
            if (colony != null)
            {
                colonies.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private static java.util.Map<?, ?> operatingReserves(final IColony colony)
    {
        try
        {
            final var review = Class.forName("com.backwards.colonyautopilot.OperatingReserves").getDeclaredMethod("review", IColony.class);
            review.setAccessible(true);
            final var result = review.invoke(null, colony);
            final var inputs = result.getClass().getDeclaredMethod("inputs");
            inputs.setAccessible(true);
            return (java.util.Map<?, ?>) inputs.invoke(result);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not inspect native seed reserves", failure);
        }
    }

    private static void review(final IColony colony)
    {
        try
        {
            final Class<?> nativeTeams = Class.forName("com.backwards.colonyautopilot.NativeFarmTeams");
            final var director = nativeTeams.getConstructor().newInstance();
            final var review = nativeTeams.getDeclaredMethod("review", IColony.class);
            review.setAccessible(true);
            review.invoke(director, colony);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not run native farm review", failure);
        }
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos,
      final String path, final int buildingLevel)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path + "1.blueprint");
        tile.setSchematicCorners(pos.offset(-2, -1, -2), pos.offset(2, 3, 2));
        final IBuilding building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Could not create " + path);
        building.setBuildingLevel(buildingLevel);
        building.onUpgradeComplete(null, buildingLevel);
        return building;
    }

    private static void staff(final GameTestHelper test, final IColony colony, final IBuilding farm, final BlockPos spawn)
    {
        final var hut = farm.getModule(WorkerBuildingModule.class);
        hut.setHiringMode(HiringMode.AUTO);
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        test.getLevel().setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
        test.getLevel().setBlockAndUpdate(spawn, Blocks.AIR.defaultBlockState());
        test.getLevel().setBlockAndUpdate(spawn.above(), Blocks.AIR.defaultBlockState());
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, test.getLevel(), List.of(spawn), true);
        citizen.setSaturation(20);
        test.assertTrue(citizen.getEntity().isPresent(), "Native Farmer entity was unavailable");
        test.assertTrue(hut.assignCitizen(citizen), "Could not staff the native Farmer's Hut");
        test.assertTrue(citizen.getInventory().insertItem(0, new ItemStack(Items.WOODEN_HOE), false).isEmpty(), "Could not provide a native hoe");
    }

    private static void harvest(final GameTestHelper test, final IBuilding west, final IBuilding east,
      final FarmField westField, final FarmField eastField)
    {
        final var level = test.getLevel();
        final BlockPos westCrop = matureCrop(test, westField);
        final BlockPos eastCrop = matureCrop(test, eastField);
        try
        {
            // Call the real native crop action in a controlled cell to isolate harvest from wall-clock and navigation.
            final var stat = west.getColony().getStatisticsManager();
            final int before = stat.getStatTotal("crops_harvested");
            harvestCrop(west, westCrop);
            test.assertTrue(level.isEmptyBlock(westCrop) && level.getBlockState(eastCrop).is(Blocks.WHEAT)
              && stat.getStatTotal("crops_harvested") == before + 1, "West Farmer did not harvest exactly the west crop");
            harvestCrop(east, eastCrop);
            test.assertTrue(level.isEmptyBlock(eastCrop) && stat.getStatTotal("crops_harvested") == before + 2,
              "East Farmer did not harvest exactly the east crop");
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise native Farmer harvest behavior", failure);
        }
    }

    private static BlockPos matureCrop(final GameTestHelper test, final FarmField field)
    {
        final var level = test.getLevel();
        final BlockPos crop = field.getPosition().east();
        level.setBlockAndUpdate(crop.below(2), Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(crop.below(), Blocks.FARMLAND.defaultBlockState());
        final var wheat = (CropBlock) Blocks.WHEAT;
        level.setBlockAndUpdate(crop, wheat.getStateForAge(wheat.getMaxAge()));
        return crop;
    }

    private static void harvestCrop(final IBuilding hut, final BlockPos crop) throws ReflectiveOperationException
    {
        final var citizen = hut.getAllAssignedCitizen().iterator().next();
        citizen.getEntity().orElseThrow().setPos(crop.getX() + 0.5, crop.getY(), crop.getZ() - 0.5);
        final var job = (JobFarmer) citizen.getJob();
        job.createAI();
        final var ai = job.getWorkerAI();
        final var harvest = ai.getClass().getDeclaredMethod("harvestIfAble", BlockPos.class);
        harvest.setAccessible(true);
        for (int repeat = 0; repeat < 40 && !hut.getColony().getWorld().isEmptyBlock(crop); repeat++)
        {
            harvest.invoke(ai, crop.below());
        }
    }

    static FarmField field(final GameTestHelper test, final IColony colony, final BlockPos pos)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.DIRT.defaultBlockState());
        final var marker = ModBlocks.blockScarecrow.defaultBlockState();
        level.setBlockAndUpdate(pos, marker);
        level.setBlockAndUpdate(pos.above(), marker.setValue(BlockScarecrow.HALF, DoubleBlockHalf.UPPER));
        final var field = FarmField.create(pos, level);
        for (final Direction direction : Direction.Plane.HORIZONTAL)
        {
            field.setRadius(direction, 1);
        }
        field.setSeed(new ItemStack(Items.WHEAT_SEEDS));
        field.setFieldStage(FarmField.Stage.PLANTED);
        colony.getServerBuildingManager().addBuildingExtension(field);
        return field;
    }
}
