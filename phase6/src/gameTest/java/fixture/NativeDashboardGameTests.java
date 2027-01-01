// GPL-3.0. This fixture runs only on the development GameTest server.
package fixture;

import com.backwards.colonyautopilot.ColonyDashboard;
import com.backwards.colonyautopilot.DashboardControls;
import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.commands.CommandSource;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeDashboardGameTests
{
    private static final String PACK = "Caledonia";
    private static final ResourceLocation BRANCH = ResourceLocation.parse("minecolonies:civilian");
    private static final ResourceLocation STAMINA = ResourceLocation.parse("minecolonies:civilian/stamina");

    @GameTest(template = "colony", batch = "native_dashboard", timeoutTicks = 700)
    public static void readsNativeDashboardWithoutDispatchingWork(final GameTestHelper test)
    {
        final var global = IGlobalResearchTree.getInstance().getResearch(BRANCH, STAMINA);
        if (StructurePacks.getStructurePack(PACK) == null || global == null)
        {
            test.runAfterDelay(10, () -> readsNativeDashboardWithoutDispatchingWork(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos at = test.absolutePos(new BlockPos(6, 1, 6));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("c08da67b-ec76-45c6-b28e-cdd32bf6cab1"), "DashboardData"));
        owner.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        final var colony = manager.createColony(level, at, owner, "Disposable native dashboard", PACK);
        test.assertTrue(colony != null, "Could not create native colony");
        try
        {
            set(test, colony, "growth.enabled", "false");
            set(test, colony, "growth.buildPaths", "false");
            set(test, colony, "autoupgrade.enabled", "false");
            set(test, colony, "tweaks.villageGolem", "false");
            set(test, colony, "planning.districts", "true");
            set(test, colony, "strategy.enabled", "true");
            set(test, colony, "strategy.mode", "advisory");
            set(test, colony, "production.enabled", "false");
            hut(test, colony, ModBlocks.blockHutTownHall, at, "fundamentals/townhall");
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (moveIn.getValue())
            {
                moveIn.trigger();
            }
            final var builder = hut(test, colony, ModBlocks.blockHutBuilder, at.east(5), "fundamentals/builder");
            final var home = hut(test, colony, ModBlocks.blockHutHome, at.south(5), "fundamentals/residence");
            final var warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, at.west(5), "craftsmanship/storage/warehouse");
            final var homeModule = home.getModule(LivingBuildingModule.class);
            final var jobModule = builder.getModule(WorkerBuildingModule.class);
            jobModule.setHiringMode(HiringMode.MANUAL);
            final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
            final BlockPos spawn = at.east().south();
            level.setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
            colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(spawn), true);
            test.assertTrue(citizen.getEntity().isPresent() && !citizen.isChild() && homeModule.assignCitizen(citizen) && jobModule.assignCitizen(citizen),
              "Could not attach a native adult to home and Builder");

            final var rackPos = warehouse.getID().north();
            level.setBlockAndUpdate(rackPos, ModBlocks.blockRack.defaultBlockState());
            warehouse.registerBlockPosition(level.getBlockState(rackPos), rackPos, level);
            final var rack = ((TileEntityRack) level.getBlockEntity(rackPos)).getInventory();
            test.assertTrue(rack.insertItem(0, new ItemStack(Items.OAK_PLANKS, 17), false).isEmpty(), "Could not stock native rack");

            final var nativeResearch = colony.getResearchManager().getResearchTree();
            global.startResearch(nativeResearch);
            final var study = nativeResearch.getResearch(BRANCH, STAMINA);
            test.assertTrue(study != null, "Could not stage native study");
            final var order = WorkOrderBuilding.create(WorkOrderType.UPGRADE, warehouse);
            colony.getWorkManager().addWorkOrder(order, false);
            test.assertTrue(colony.getWorkManager().getWorkOrder(order.getID()) == order, "Could not file native upgrade");
            final int nativeOrders = colony.getWorkManager().getWorkOrders().size();
            final int progress = study.getProgress();
            final var view = ColonyDashboard.capture(colony);
            final String population = section(view, "Population");
            test.assertTrue(population.contains("1 citizens") && population.contains("1 employed adults")
              && population.contains((homeModule.getModuleMax() - 1) + " free residence beds"), "Unexpected native population: " + population);
            final String research = section(view, "Research");
            test.assertTrue(research.contains("1 active studies") && research.contains("native research progress"), "Unexpected native research: " + research);
            final String production = section(view, "Production");
            test.assertTrue(production.contains("scanned Warehouse slots") && production.contains("Oak Planks 17"), "Unexpected native stock: " + production);
            final String construction = section(view, "Construction");
            test.assertTrue(construction.contains("Order #" + order.getID()) && construction.contains("target level 2"),
              "Unexpected native construction: " + construction);
            final String strategy = section(view, "Strategy");
            test.assertTrue(strategy.contains("advisory"), "Unexpected native strategy: " + strategy);
            test.assertTrue(view.markers().stream().anyMatch(marker -> marker.kind().equals("district") && !marker.end().equals(marker.position()))
              && view.markers().stream().anyMatch(marker -> marker.kind().equals("building") && marker.position().equals(builder.getID()))
              && view.markers().stream().anyMatch(marker -> marker.kind().equals("construction") && marker.position().equals(warehouse.getID())),
              "Dashboard map omitted a real native building, order or district.");
            test.assertTrue(ColonyDashboard.capture(colony) == view && rack.getStackInSlot(0).getCount() == 17
              && nativeResearch.getResearch(BRANCH, STAMINA) == study && study.getProgress() == progress
              && colony.getWorkManager().getWorkOrders().size() == nativeOrders,
              "Reading the dashboard changed native colony state or missed its cache.");
            final var source = level.getServer().createCommandSourceStack().withLevel(level).withSource(CommandSource.NULL).withEntity(owner).withPermission(2)
              .withPosition(net.minecraft.world.phys.Vec3.atCenterOf(at));
            final var commands = level.getServer().getCommands().getDispatcher();
            final BlockPos site = warehouse.getID();
            final String coords = site.getX() + " " + site.getY() + " " + site.getZ();
            test.assertTrue(commands.execute("colonyautopilot dashboard building protect " + coords, source) == 1,
              "Could not protect the registered Warehouse");
            test.assertTrue(ColonyDashboard.capture(colony).markers().stream().anyMatch(marker -> marker.kind().equals("protected_building")
                  && marker.position().equals(site)) && colony.getWorkManager().getWorkOrder(order.getID()) == order,
              "Protection did not appear on the map or disturbed the admitted native order");
            test.assertTrue(commands.execute("colonyautopilot dashboard building unprotect " + coords, source) == 1,
              "Could not clear the Warehouse protection");
            final String occupiedArea = DashboardControls.changeProposal(colony, "protect_area",
              at.asLong() + "|" + at.east().south().asLong(), "GameTest");
            test.assertTrue(occupiedArea.startsWith("The zone overlaps"), "The Ledger area action bypassed a standing hut");
            final var first = at.offset(24, 0, 24);
            final var second = first.offset(2, 0, 2);
            level.getChunkAt(first);
            level.getChunkAt(second);
            final var protectedArea = DashboardControls.changeProposal(colony, "protect_area",
              first.asLong() + "|" + second.asLong(), "GameTest");
            test.assertTrue(protectedArea.equals("Protected the marked area.")
              && ColonyDashboard.capture(colony).markers().stream().anyMatch(marker -> marker.kind().equals("protected")
                && marker.position().getX() == first.getX() && marker.end().getZ() == second.getZ()),
              "The Ledger's approved native area action missed its loaded corners: " + protectedArea);
            test.succeed();
        }
        catch (final com.mojang.brigadier.exceptions.CommandSyntaxException error)
        {
            throw new IllegalStateException("Could not execute a Dashboard building command", error);
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static String section(final ColonyDashboard.Snapshot view, final String title)
    {
        return String.join("\n", view.sections().stream().filter(section -> section.title().equals(title)).findFirst().orElseThrow().lines());
    }

    private static void set(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        final String refusal = ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false);
        test.assertTrue(refusal == null, "Could not set " + key + ": " + refusal);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos at, final String path)
    {
        final var level = test.getLevel();
        level.getChunkAt(at);
        level.setBlockAndUpdate(at.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(at, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(at);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path + "1.blueprint");
        tile.setSchematicCorners(at.offset(-1, -1, -1), at.offset(1, 2, 1));
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Could not register native hut " + path);
        building.setBuildingLevel(1);
        building.onUpgradeComplete(null, 1);
        return building;
    }
}
