// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeEmergencyGameTests
{
    private static final String PACK = "Caledonia";
    private static final ResourceLocation TECHNOLOGY = ResourceLocation.parse("minecolonies:technology");
    private static final ResourceLocation WOODWORK = ResourceLocation.parse("minecolonies:technology/woodwork");

    @GameTest(template = "colony", batch = "colony_native_emergency", timeoutTicks = 1250)
    public static void sustainedHungerChangesPrioritiesAndRecoveryKeepsExistingWork(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> sustainedHungerChangesPrioritiesAndRecoveryKeepsExistingWork(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("1b683fb0-d00a-4ba5-9fa4-d7844e0cb400"), "EmergencyFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable native emergency", PACK);
        boolean started = false;
        try
        {
            set(test, colony, "growth.enabled", "false");
            set(test, colony, "autoupgrade.enabled", "false");
            set(test, colony, "planning.districts", "false");
            set(test, colony, "planning.researchAware", "false");
            set(test, colony, "research.autoResearch", "false");
            set(test, colony, "planning.emergencyManagement", "true");
            set(test, colony, "planning.emergencyConfirmTicks", "200");
            set(test, colony, "planning.emergencyRecoveryTicks", "200");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (moveIn.getValue())
            {
                moveIn.trigger();
            }
            final var forester = hut(test, colony, ModBlocks.blockHutLumberjack, center.east(8), "fundamentals/lumberjack");
            final var order = WorkOrderBuilding.create(WorkOrderType.UPGRADE, forester);
            colony.getWorkManager().addWorkOrder(order, false);
            test.assertTrue(colony.getWorkManager().getWorkOrder(order.getID()) == order, "Native fixture did not register its existing order");
            final var studies = colony.getResearchManager().getResearchTree();
            IGlobalResearchTree.getInstance().getResearch(TECHNOLOGY, WOODWORK).startResearch(studies);
            test.assertTrue(studies.getResearch(TECHNOLOGY, WOODWORK) != null, "Native fixture did not stage its active research");
            final BlockPos spawn = center.south(2);
            level.setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(spawn, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(spawn.above(), Blocks.AIR.defaultBlockState());
            final List<ICitizenData> people = new ArrayList<>();
            for (int index = 0; index < 4; index++)
            {
                final var resident = colony.getCitizenManager().createAndRegisterCivilianData();
                colony.getCitizenManager().spawnOrCreateCivilian(resident, level, List.of(spawn), true);
                test.assertTrue(resident.getEntity().isPresent(), "A real disposable citizen did not spawn");
                resident.setSaturation(2);
                people.add(resident);
            }
            test.assertTrue(!foodActive(colony), "A single low-food observation triggered emergency priorities");
            test.runAfterDelay(130, () -> beginSustained(test, colony, people, order));
            started = true;
        }
        finally
        {
            if (!started)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private static void beginSustained(final GameTestHelper test, final IColony colony, final List<ICitizenData> people,
      final WorkOrderBuilding order)
    {
        withCleanup(test, colony, () -> {
            test.assertTrue(!foodActive(colony), "A short native hunger episode triggered an emergency");
            people.forEach(person -> person.setSaturation(20));
            test.runAfterDelay(210, () -> withCleanup(test, colony, () -> {
                test.assertTrue(!foodActive(colony), "The recovered short shortage was retained as active");
                people.forEach(person -> person.setSaturation(2));
                test.runAfterDelay(330, () -> verifyActivation(test, colony, people, order));
            }));
        });
    }

    private static void verifyActivation(final GameTestHelper test, final IColony colony, final List<ICitizenData> people,
      final WorkOrderBuilding order)
    {
        withCleanup(test, colony, () -> {
            test.assertTrue(foodActive(colony), "The timed director did not confirm a sustained native food shortage: " + GrowthDirector.planningStatus(colony));
            test.assertTrue(colony.getWorkManager().getWorkOrder(order.getID()) == order, "Emergency activation changed the native order");
            test.assertTrue(colony.getResearchManager().getResearchTree().getResearch(TECHNOLOGY, WOODWORK) != null, "Emergency activation removed native research");
            people.forEach(person -> person.setSaturation(20));
            test.runAfterDelay(110, () -> withCleanup(test, colony, () -> {
                test.assertTrue(foodActive(colony), "One good observation prematurely released emergency priorities");
                test.runAfterDelay(230, () -> {
                    try
                    {
                        test.assertTrue(!foodActive(colony), "Repeated healthy readings did not restore normal priorities");
                        test.assertTrue(colony.getWorkManager().getWorkOrder(order.getID()) == order, "Recovery changed the native order");
                        test.assertTrue(colony.getResearchManager().getResearchTree().getResearch(TECHNOLOGY, WOODWORK) != null, "Recovery removed native research");
                        test.succeed();
                    }
                    finally
                    {
                        cleanup(test, colony);
                    }
                });
            }));
        });
    }

    private static void withCleanup(final GameTestHelper test, final IColony colony, final Runnable step)
    {
        try
        {
            step.run();
        }
        catch (final RuntimeException | AssertionError error)
        {
            cleanup(test, colony);
            throw error;
        }
    }

    private static void cleanup(final GameTestHelper test, final IColony colony)
    {
        IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, test.getLevel());
    }

    private static boolean foodActive(final IColony colony)
    {
        return GrowthDirector.planningStatus(colony).stream().anyMatch(line -> line.startsWith("Emergency · Food ·"));
    }

    private static void set(final GameTestHelper test, final IColony colony, final String option, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(option), value, "GameTest", false) == null,
          "Could not set " + option);
    }

    private static com.minecolonies.api.colony.buildings.IBuilding hut(final GameTestHelper test, final IColony colony,
      final Block block, final BlockPos position, final String path)
    {
        final var level = test.getLevel();
        level.getChunkAt(position);
        level.setBlockAndUpdate(position, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(position);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path + "1.blueprint");
        tile.setSchematicCorners(position.offset(-1, -1, -1), position.offset(1, 2, 1));
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Could not register " + path);
        building.setBuildingLevel(1);
        building.onUpgradeComplete(null, 1);
        return building;
    }
}
