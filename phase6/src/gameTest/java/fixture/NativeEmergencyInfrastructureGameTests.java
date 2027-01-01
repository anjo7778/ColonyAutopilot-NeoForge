// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.CitizenData;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_emergency")
@PrefixGameTestTemplate(false)
public final class NativeEmergencyInfrastructureGameTests
{
    private static final String PACK = "Caledonia";

    @GameTest(template = "colony", batch = "emergency_infrastructure", timeoutTicks = 1900)
    public static void interruptedCourierAndEssentialRepairKeepNativeOrders(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> interruptedCourierAndEssentialRepairKeepNativeOrders(test));
            return;
        }
        final var level = test.getLevel();
        final var manager = IColonyManager.getInstance();
        final var center = test.absolutePos(new BlockPos(3, 1, 3));
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("8e712acb-58de-43aa-b6a1-5988ef53a356"), "EmergencyWorks"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable emergency infrastructure", PACK);
        try
        {
            set(test, colony, "growth.enabled", "false");
            set(test, colony, "autoupgrade.enabled", "false");
            set(test, colony, "production.enabled", "false");
            set(test, colony, "providence.enabled", "false");
            set(test, colony, "planning.emergencyManagement", "true");
            set(test, colony, "planning.emergencyConfirmTicks", "100");
            set(test, colony, "planning.emergencyRecoveryTicks", "100");
            final var hall = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (moveIn.getValue())
            {
                moveIn.trigger();
            }
            final var warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.east(4), "craftsmanship/storage/warehouse");
            final var depot = hut(test, colony, ModBlocks.blockHutDeliveryman, center.south(4), "craftsmanship/storage/deliveryman");
            final var rackPos = warehouse.getID().south();
            level.setBlockAndUpdate(rackPos, ModBlocks.blockRack.defaultBlockState());
            warehouse.registerBlockPosition(level.getBlockState(rackPos), rackPos, level);
            final var rack = (TileEntityRack) level.getBlockEntity(rackPos);
            test.assertTrue(rack.getInventory().insertItem(0, new ItemStack(Items.COBBLESTONE, 4), false).isEmpty(),
              "Could not stage real Warehouse supplies");
            final var spawn = depot.getID().east();
            level.setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
            final var courier = (CitizenData) colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(courier, level, List.of(spawn), true);
            test.assertTrue(courier.getEntity().isPresent() && depot.getModule(WorkerBuildingModule.class).assignCitizen(courier)
              && warehouse.getModule(CourierAssignmentModule.class).assignCitizen(courier), "Could not assign a real Warehouse Courier");
            courier.setPaused(true);

            final var requests = colony.getRequestManager();
            final var token = hall.createRequest(new StackList(List.of(new ItemStack(Items.COBBLESTONE)), "Infrastructure fixture freight", 1), true);
            final var original = requests.getRequestForToken(token);
            test.assertTrue(original != null && original.getChildren().stream().map(requests::getRequestForToken)
              .anyMatch(request -> request != null && request.getRequest() instanceof Delivery), "No native delivery to interrupt");
            final var repair = WorkOrderBuilding.create(WorkOrderType.REPAIR, hall);
            colony.getWorkManager().addWorkOrder(repair, true);
            test.assertTrue(colony.getWorkManager().getWorkOrder(repair.getID()) == repair, "No native essential repair order");
            test.assertTrue(!incident(colony, "Logistics") && !incident(colony, "Infrastructure"), "Emergency activated without observations");

            test.runAfterDelay(650, () -> withCleanup(test, colony, () -> {
                test.assertTrue(incident(colony, "Infrastructure"), "A sustained essential native repair was not prioritized");
                test.assertTrue(incident(colony, "Logistics"), "A paused but loaded Courier hid its interrupted delivery: "
                  + GrowthDirector.planningStatus(colony));
                test.assertTrue(requests.getRequestForToken(token) == original && colony.getWorkManager().getWorkOrder(repair.getID()) == repair,
                  "Prioritization replaced existing native work");
                test.assertTrue(rack.getInventory().getStackInSlot(0).getCount() == 4, "Planning consumed stock without a Courier");
                // Resume an existing player-paused worker. The native repair is retired separately; physical Builder repair has its own fixture.
                courier.setPaused(false);
                colony.getWorkManager().removeWorkOrder(repair.getID());
            }));
            test.runAfterDelay(1260, () -> withCleanup(test, colony, () -> {
                test.assertTrue(!incident(colony, "Logistics") && !incident(colony, "Infrastructure"),
                  "Emergency priorities did not clear after restoration: " + GrowthDirector.planningStatus(colony));
                test.assertTrue(courier.getWorkBuilding() == depot, "Emergency review moved the existing Courier");
                cleanup(test, colony);
                test.succeed();
            }));
        }
        catch (final RuntimeException | AssertionError ex)
        {
            cleanup(test, colony);
            throw ex;
        }
    }

    private static void withCleanup(final GameTestHelper test, final IColony colony, final Runnable step)
    {
        final var manager = IColonyManager.getInstance();
        if (manager.getColonyByWorld(colony.getID(), test.getLevel()) != colony)
        {
            return;
        }
        try
        {
            step.run();
        }
        catch (final RuntimeException | AssertionError ex)
        {
            cleanup(test, colony);
            throw ex;
        }
    }

    private static void cleanup(final GameTestHelper test, final IColony colony)
    {
        IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, test.getLevel());
    }

    private static boolean incident(final IColony colony, final String kind)
    {
        return GrowthDirector.planningStatus(colony).stream().anyMatch(line -> line.startsWith("Emergency · " + kind + " ·"));
    }

    private static void set(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String path)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path + "1.blueprint");
        tile.setSchematicCorners(pos.offset(-1, -1, -1), pos.offset(1, 2, 1));
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Could not register " + path);
        building.setBuildingLevel(1);
        building.onUpgradeComplete(null, 1);
        return building;
    }
}
