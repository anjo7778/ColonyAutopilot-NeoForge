// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBarracks;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBarracksTower;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingHospital;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeSettlementGameTests
{
    private static final String PACK = "Caledonia";

    @GameTest(template = "colony", batch = "colony_native_settlement", timeoutTicks = 200)
    public static void nativeSettlementReportsIndependentWorkplacesAndCompoundAnchors(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeSettlementReportsIndependentWorkplacesAndCompoundAnchors(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 12, 3));
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("ecf303da-5a06-4b6e-838a-ee3547301cf4"), "SettlementFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var manager = IColonyManager.getInstance();
        final IColony colony = manager.createColony(level, center, owner, "Disposable Settlement", PACK);
        test.assertTrue(colony != null, "Could not initialize the disposable settlement");
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "planning.researchAware", "false");
            setting(test, colony, "planning.districts", "true");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall1.blueprint");
            hut(test, colony, ModBlocks.blockHutUniversity, center.east(10), "education/university1.blueprint");
            hut(test, colony, ModBlocks.blockHutSchool, center.east(16), "education/school1.blueprint");
            final var barracks = (BuildingBarracks) hut(test, colony, ModBlocks.blockHutBarracks, center.south(10), "military/barracks1.blueprint");
            final var tower = (BuildingBarracksTower) hut(test, colony, ModBlocks.blockHutBarracksTower, center.south(16), "military/barrackstower1.blueprint");
            barracks.registerBlockPosition(level.getBlockState(tower.getID()), tower.getID(), level);
            test.assertTrue(barracks.getTowers().contains(tower.getID()) && barracks.getID().distSqr(tower.getID()) > 0,
              "Native Barracks did not register a separately anchored Tower");

            final var report = GrowthDirector.planningStatus(colony);
            test.assertTrue(report.stream().anyMatch(line -> line.startsWith("Settlement development · Settlement")), "Missing native stage report: " + report);
            test.assertTrue(report.stream().anyMatch(line -> line.startsWith("Complex · Education") && line.endsWith("2 independent hut anchors")),
              "University and School were not recognized as a nearby service complex: " + report);
            test.assertTrue(report.stream().anyMatch(line -> line.startsWith("Native complex · Barracks") && line.endsWith("2 independent linked hut anchors")),
              "Native compound anchors were not recognized: " + report);
            test.assertTrue(report.stream().anyMatch(line -> line.startsWith("Local services") && line.contains("workplace vacancies")),
              "Unstaffed native workplaces did not show as a local need: " + report);
            test.assertTrue(report.stream().anyMatch(line -> line.startsWith("Expansion outlook · automatic growth or expansion is disabled")),
              "Expansion advisory did not preserve real player policy: " + report);
            test.assertTrue(colony.getServerBuildingManager().getBuilding(tower.getID()) == tower
                && colony.getServerBuildingManager().getBuilding(barracks.getID()) == barracks
                && colony.getWorkManager().getWorkOrders().isEmpty(),
              "The read-only development review changed an independent native record or issued work");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    @GameTest(template = "colony", batch = "colony_native_settlement_services", timeoutTicks = 200)
    public static void nativeHospitalCapacityIsVisibleEvenWithDistrictPlanningOff(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeHospitalCapacityIsVisibleEvenWithDistrictPlanningOff(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 12, 3));
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("318512a0-ba67-4582-936a-a880f9b62e87"), "ServicesFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var manager = IColonyManager.getInstance();
        final IColony colony = manager.createColony(level, center, owner, "Disposable Public Services", PACK);
        test.assertTrue(colony != null, "Could not initialize the public services colony");
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "planning.researchAware", "false");
            setting(test, colony, "planning.districts", "false");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall1.blueprint");
            final var hospital = (BuildingHospital) hut(test, colony, ModBlocks.blockHutHospital, center.east(4), "fundamentals/hospital1.blueprint");
            final BlockPos bed = hospital.getID().south();
            level.setBlockAndUpdate(bed.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(bed.east().below(), Blocks.STONE.defaultBlockState());
            final var foot = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.FOOT).setValue(BedBlock.FACING, Direction.EAST);
            final var head = foot.setValue(BedBlock.PART, BedPart.HEAD);
            level.setBlock(bed, foot, Block.UPDATE_CLIENTS);
            level.setBlock(bed.east(), head, Block.UPDATE_CLIENTS);
            hospital.registerBlockPosition(head, bed.east(), level);
            test.assertTrue(hospital.getBedList().size() == 1, "Fixture did not register a real native Hospital bed");

            final var census = colony.getCitizenManager();
            final var healer = census.createAndRegisterCivilianData();
            healer.setIsChild(false);
            census.spawnOrCreateCivilian(healer, level, List.of(center.south()), true);
            final var workers = hospital.getModuleMatching(WorkerBuildingModule.class, module -> module.getJobEntry() == ModJobs.healer.get());
            test.assertTrue(healer.getEntity().isPresent() && workers != null && workers.assignCitizen(healer),
              "Could not staff the native Hospital for the fixture");
            test.assertTrue(GrowthDirector.planningStatus(colony).stream().noneMatch(line -> line.startsWith("Public services")),
              "Public service assessment appeared with its default setting");

            setting(test, colony, "planning.emergencyManagement", "true");
            final var report = GrowthDirector.planningStatus(colony);
            test.assertTrue(report.stream().noneMatch(line -> line.startsWith("District planning")), "The fixture enabled Phase 5A districts");
            test.assertTrue(report.stream().anyMatch(line -> line.startsWith("Public services at cell 0, 0")
                && line.contains("1 staffed places near the district") && line.contains("education") && line.contains("transport")
                && line.contains("security")),
              "Public services did not observe the staffed native Hospital and other district services: " + report);
            test.assertTrue(colony.getWorkManager().getWorkOrders().isEmpty() && workers.getAssignedCitizen().contains(healer),
              "Reading services changed native assignments or work orders");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null,
          "Could not set " + key);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String path)
    {
        final var level = test.getLevel();
        level.getChunkAt(pos);
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var nativeTile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        nativeTile.setStructurePack(StructurePacks.getStructurePack(PACK));
        nativeTile.setBlueprintPath(path);
        nativeTile.setSchematicCorners(pos.offset(-1, -1, -1), pos.offset(1, 2, 1));
        final var building = colony.getServerBuildingManager().addNewBuilding(nativeTile, level);
        test.assertTrue(building != null, "Could not register native hut " + path);
        building.setBuildingLevel(1);
        building.onUpgradeComplete(null, 1);
        return building;
    }
}
