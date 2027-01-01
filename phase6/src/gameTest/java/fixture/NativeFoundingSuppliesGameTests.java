// GPL-3.0. This class is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeFoundingSuppliesGameTests
{
    private static final String PACK = "Caledonia";
    private static final String BUILDER = "fundamentals/builder1.blueprint";
    private static final String PACKAGE = "com.backwards.colonyautopilot.";

    @GameTest(template = "colony", batch = "colony_finite_founding", timeoutTicks = 400)
    public static void finiteFoundingHonorsNativeOrderStockProtectionAndSavedCommit(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> finiteFoundingHonorsNativeOrderStockProtectionAndSavedCommit(test));
            return;
        }
        final var loaded = StructurePacks.getBlueprintFuture(PACK, BUILDER, true, test.getLevel().registryAccess());
        waitForBlueprint(test, loaded);
    }

    private static void waitForBlueprint(final GameTestHelper test, final CompletableFuture<Blueprint> loaded)
    {
        if (!loaded.isDone())
        {
            test.runAfterDelay(5, () -> waitForBlueprint(test, loaded));
            return;
        }
        final var blueprint = loaded.join();
        test.assertTrue(blueprint != null, "Caledonia Builder blueprint was unavailable");
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 4));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("2423d97c-bdd7-4a76-a911-09664075225a"), "FoundingFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable Founding Fixture", PACK);
        test.assertTrue(colony != null, "Native founding colony could not be created");
        try
        {
            setting(test, colony, "growth.enabled", false);
            setting(test, colony, "autoupgrade.enabled", false);
            setting(test, colony, "planning.realisticProgression", true);
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall1.blueprint");
            final var builder = (BuildingBuilder) hut(test, colony, ModBlocks.blockHutBuilder, center.east(8), BUILDER);
            final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
            citizen.setSaturation(20);
            colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(builder.getID().south()), true);
            test.assertTrue(builder.getModule(WorkerBuildingModule.class).assignCitizen(citizen), "Native Builder assignment failed");
            test.assertTrue(!eligible(colony, builder), "A new colony received founding supplies by default");

            setting(test, colony, "assistance.finiteFoundingSupplies", true);
            if(com.backwards.colonyautopilot.AutopilotConfig.survivalMode()){
                test.assertTrue(!eligible(colony,builder),"Strict survival authorized a founding material grant");
                invoke("FoundingSupplies","review",new Class<?>[]{IColony.class},colony);
                test.assertTrue(count(citizen.getInventory(),Items.OAK_PLANKS)==0,"Strict survival generated founding stock");
                test.succeed();
                return;
            }
            test.assertTrue(eligible(colony, builder), "A fresh staffed Builder was ineligible after explicit opt-in");
            final var order = WorkOrderBuilding.create(WorkOrderType.BUILD, builder);
            order.setBlueprint(blueprint, level);
            colony.getWorkManager().addWorkOrder(order, true);
            test.assertTrue(!eligible(colony, builder) && !legacyHeld(builder), "An existing native order was enrolled automatically");
            invoke("FoundingSupplies", "review", new Class<?>[] {IColony.class}, colony);
            test.assertTrue(count(citizen.getInventory(), Items.OAK_PLANKS) == 0, "The pre-existing order received supplies");
            colony.getWorkManager().removeWorkOrder(order);
            test.assertTrue(eligible(colony, builder), "The fresh colony could not consider its first Autopilot order");

            // Stage the receipt from an already admitted placement, then let the needs-driven planner file the ordinary native order.
            setting(test, colony, "growth.needsDriven", true);
            setting(test, colony, "growth.enabled", true);
            setting(test, colony, "growth.expansion", true);
            setting(test, colony, "autoupgrade.enabled", true);
            setting(test, colony, "planning.constructionPreflight", true);
            final var builderId = BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutBuilder);
            recordManagedPlacement(colony, builder.getID(), builderId);
            runUpgradeReview(colony);
            final var founding = colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class).stream()
              .filter(candidate -> candidate.getLocation().equals(builder.getID())).findFirst().orElse(null);
            test.assertTrue(founding != null, "Needs-driven founding did not dispatch a native order without starting stock. "
              + com.backwards.colonyautopilot.GrowthDirector.planningStatus(colony));
            founding.setBlueprint(blueprint, level);
            founding.setClaimedBy(builder.getID());
            builder.setWorkOrder(founding);
            final var resources = builder.getModule(BuildingModules.BUILDING_RESOURCES);
            resources.addNeededResource(new ItemStack(Items.OAK_PLANKS), 9);
            resources.addNeededResource(new ItemStack(Items.BRICKS), 4);
            resources.addNeededResource(new ItemStack(Items.SPAWNER), 5);
            final var inventory = citizen.getInventory();
            test.assertTrue(inventory.insertItem(0, new ItemStack(Items.OAK_PLANKS, 2), false).isEmpty(), "Could not add fixture stock");
            test.assertTrue(legacyHeld(builder), "Ongoing MaterialTrickle did not honor the reserved order");
            founding.setRequested(false);
            invoke("FoundingSupplies", "review", new Class<?>[] {IColony.class}, colony);
            test.assertTrue(count(inventory, Items.OAK_PLANKS) == 2, "Founding aid spent its entitlement on an unfinished native material scan");
            founding.setRequested(true);

            final var shield = new Class<?>[] {IColony.class, BlockPos.class, ResourceLocation.class, boolean.class};
            invoke("DashboardSiteSettings", "setBuilding", shield, colony, builder.getID(), builderId, true);
            invoke("FoundingSupplies", "review", new Class<?>[] {IColony.class}, colony);
            test.assertTrue(count(inventory, Items.OAK_PLANKS) == 2, "Protecting a hut did not stop recorded founding aid");
            invoke("DashboardSiteSettings", "setBuilding", shield, colony, builder.getID(), builderId, false);

            invoke("FoundingSupplies", "review", new Class<?>[] {IColony.class}, colony);
            test.assertTrue(count(inventory, Items.OAK_PLANKS) == 9 && count(inventory, Items.BRICKS) == 4,
              "The native Builder did not receive the exact shortages of new and processed materials. " + status(colony));
            test.assertTrue(count(inventory, Items.SPAWNER) == 0, "A protected item was created");
            test.assertTrue(colony.getWorkManager().getWorkOrder(founding.getID()) == founding && builder.getBuildingLevel() == 0,
              "Founding aid changed the native work order or building level");
            test.assertTrue(status(colony).contains("one-time entitlement"), "Founding diagnostic did not explain the committed issue");

            for (int slot = 0; slot < inventory.getSlots(); slot++)
            {
                if (inventory.getStackInSlot(slot).is(Items.OAK_PLANKS))
                {
                    inventory.extractItem(slot, 64, false);
                }
            }
            colony.setName("Renamed Founding Colony");
            forgetCachedFile(level);
            invoke("FoundingSupplies", "review", new Class<?>[] {IColony.class}, colony);
            test.assertTrue(count(inventory, Items.OAK_PLANKS) == 0 && status(colony).contains("one-time entitlement"),
              "Reloading the world-local ledger after a rename reissued committed founding supplies");
            colony.getWorkManager().removeWorkOrder(founding);
            test.assertTrue(!eligible(colony, builder), "Cancelling the founding order restored the entitlement");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String path)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path);
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null && building.getBuildingLevel() == 0, "Could not register unbuilt native hut " + path);
        return building;
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final boolean value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), Boolean.toString(value), "GameTest", false) == null,
          "Could not set founding fixture setting " + key);
    }

    private static boolean eligible(final IColony colony, final IBuilding builder)
    {
        return Boolean.TRUE.equals(invoke("FoundingSupplies", "canEnroll", new Class<?>[] {IColony.class, IBuilding.class}, colony, builder));
    }

    private static boolean legacyHeld(final BuildingBuilder builder)
    {
        return Boolean.TRUE.equals(invoke("FoundingSupplies", "holdsLegacy", new Class<?>[] {BuildingBuilder.class}, builder));
    }

    private static String status(final IColony colony)
    {
        return invoke("FoundingSupplies", "status", new Class<?>[] {IColony.class}, colony).toString();
    }

    static void recordManagedPlacement(final IColony colony, final BlockPos pos, final ResourceLocation hut)
    {
        final var action = invoke("StrategicAction", "placement", new Class<?>[] {ResourceLocation.class, int.class}, hut, 1);
        invoke("StrategicGovernor", "dispatched", new Class<?>[] {IColony.class, action.getClass(), String.class, long.class, String.class},
          colony, action, "Fixture placement", colony.getWorld().getGameTime(), pos.asLong() + "|" + hut + "|1|-1");
    }

    private static void runUpgradeReview(final IColony colony)
    {
        final var growth = invoke("GrowthDirector", "active", new Class<?>[0]);
        try
        {
            final var upgrades = growth.getClass().getDeclaredField("upgrades");
            upgrades.setAccessible(true);
            final var director = upgrades.get(growth);
            final var evaluate = director.getClass().getDeclaredMethod("evaluate", IColony.class);
            evaluate.setAccessible(true);
            evaluate.invoke(director, colony);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Native founding fixture could not run the automatic review", failure);
        }
    }

    private static Object invoke(final String type, final String method, final Class<?>[] parameterTypes, final Object... args)
    {
        try
        {
            final var target = Class.forName(PACKAGE + type).getDeclaredMethod(method, parameterTypes);
            target.setAccessible(true);
            return target.invoke(null, args);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Native founding fixture could not call " + method, failure);
        }
    }

    private static void forgetCachedFile(final Object level)
    {
        try
        {
            final var cache = Class.forName(PACKAGE + "FoundingSupplies").getDeclaredField("BY_LEVEL");
            cache.setAccessible(true);
            ((Map<?, ?>) cache.get(null)).remove(level);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Native founding fixture could not force a fresh entitlement read", failure);
        }
    }

    private static int count(final IItemHandler inventory, final Item item)
    {
        int total = 0;
        for (int slot = 0; slot < inventory.getSlots(); slot++)
        {
            final var stack = inventory.getStackInSlot(slot);
            if (stack.is(item))
            {
                total += stack.getCount();
            }
        }
        return total;
    }
}
