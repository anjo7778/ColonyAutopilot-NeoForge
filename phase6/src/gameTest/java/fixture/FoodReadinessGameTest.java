// Colony Autopilot - GPL-3.0
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Finite native observation controls. These fixtures provide completed huts,
 * assigned citizens and one loaf; they do not prove farming, cooking, feeding,
 * paid construction, or the autonomous commissioning of a Restaurant.
 */
@GameTestHolder("colonyautopilot_food_readiness")
@PrefixGameTestTemplate(false)
public final class FoodReadinessGameTest {
    private static final String BASE = "com.backwards.colonyautopilot.";
    private record Scene(GameTestHelper test, ServerLevel level, IColony colony, BlockPos center,
                         List<ChunkPos> tickets, AtomicBoolean cleaned) {}
    private record Restaurant(BuildingCook hut, ICitizenData cook, TileEntityRack rack, RestaurantMenuModule menu) {}
    @FunctionalInterface private interface Check { void run(Scene scene) throws Exception; }

    @GameTest(template = "colony", batch = "food_readiness_live_restaurant", timeoutTicks = 400)
    public static void nativeRestaurantReadinessUsesCurrentStockMenuAndCook(GameTestHelper test) {
        run(test, scene -> {
            var restaurant = restaurant(scene, scene.center().east(8));
            // This is another declared fixture input, not an autonomously built
            // station. An empty Restaurant must not end real producer fallback.
            var hall = scene.colony().getServerBuildingManager().getTownHall();
            var hallRack = (TileEntityRack) scene.level().getBlockEntity(hall.getID());
            var table = hall.getID().south(2);
            scene.level().setBlockAndUpdate(table, Blocks.CRAFTING_TABLE.defaultBlockState());
            hallRack.getPersistentData().putLong("colonyautopilot:founding_table", table.asLong());
            hallRack.setChanged();
            test.assertTrue(hall.getBuildingLevel() == 1 && scene.level().getBlockState(table).is(Blocks.CRAFTING_TABLE),
                "The fallback control must use a built Hall and an actual declared crafting table");
            expectFoundingProvision(scene, hall, "an initially empty staffed Restaurant");
            var loaf = new ItemStack(Items.BREAD);
            restaurant.menu().addMenuItem(loaf);
            restaurant.rack().getInventory().setStackInSlot(0, loaf.copy());
            restaurant.rack().setChanged();
            test.assertTrue(reading(scene, restaurant.hut()).equals("ACTIVE"),
                "The actual assigned Cook and permitted stocked native menu must be ACTIVE before the growth query");
            expectReady(scene, true, "a native staffed Restaurant with one permitted meal");

            // Hold the sole declared loaf outside storage while testing loss of
            // supply, then return the same stack. No observation manufactures food.
            var held = restaurant.rack().getInventory().extractItem(0, 1, false);
            restaurant.rack().setChanged();
            test.assertTrue(held.is(Items.BREAD) && held.getCount() == 1, "The stock control must remove the sole real loaf");
            test.assertTrue(reading(scene, restaurant.hut()).equals("WAITING"),
                "The native Restaurant must report its current missing meal stock");
            expectReady(scene, false, "stock removed after a successful observation");
            expectFoundingProvision(scene, hall, "a previously stocked Restaurant after its only loaf is removed");
            restaurant.rack().getInventory().setStackInSlot(0, held);
            restaurant.rack().setChanged();
            expectReady(scene, true, "the same loaf returned to the permitted menu");

            restaurant.menu().removeMenuItem(loaf);
            test.assertTrue(reading(scene, restaurant.hut()).equals("BLOCKED"),
                "A physically stocked Restaurant without a permitted menu must be BLOCKED");
            expectReady(scene, false, "the previously successful menu entry removed");
            restaurant.menu().addMenuItem(loaf);
            expectReady(scene, true, "the native menu restored");

            var originalJob = restaurant.cook().getJob();
            restaurant.cook().setPaused(true);
            try {
                test.assertTrue(reading(scene, restaurant.hut()).equals("BLOCKED"),
                    "The native readiness reading must observe the paused Cook");
                expectReady(scene, false, "the previously successful Cook paused");
            } finally { restaurant.cook().setPaused(false); }
            expectReady(scene, true, "the same Cook resumed");
            test.assertTrue(restaurant.cook().getJob() == originalJob
                && restaurant.cook().getWorkBuilding() == restaurant.hut()
                && restaurant.rack().getInventory().getStackInSlot(0).is(Items.BREAD)
                && restaurant.rack().getInventory().getStackInSlot(0).getCount() == 1,
                "Observation and invalidation must preserve the original job, assignment and sole declared loaf");
            LogUtils.getLogger().info("[FOOD READINESS] PASS actualRestaurant=true currentStock=true currentMenu=true currentCookPause=true foundingProvisionPreserved=true providedBread=1 producedBread=0");
        });
    }

    @GameTest(template = "colony", batch = "food_readiness_bounded_rotation", timeoutTicks = 400)
    public static void seventhSupportedWorkplaceRemainsVisibleAndSuccessfulSourceIsRevalidated(GameTestHelper test) {
        run(test, scene -> {
            var restaurants = new ArrayList<Restaurant>();
            for (int i = 0; i < 7; i++) {
                var restaurant = restaurant(scene, scene.center().offset(4 + i * 4, 0, 8));
                restaurant.menu().addMenuItem(new ItemStack(Items.BREAD));
                restaurants.add(restaurant);
            }
            restaurants.sort(Comparator.comparing(restaurant -> restaurant.hut().getID()));
            var productive = restaurants.getLast();
            productive.rack().getInventory().setStackInSlot(0, new ItemStack(Items.BREAD));
            productive.rack().setChanged();
            for (int i = 0; i < restaurants.size(); i++) {
                var state = reading(scene, restaurants.get(i).hut());
                test.assertTrue(state.equals(i == 6 ? "ACTIVE" : "WAITING"),
                    "The declared stable prefix must contain six staffed, unstocked native Restaurants followed by one stocked Restaurant: " + state);
            }
            var stock = stocks(scene);
            int successfulPass = 0;
            for (int pass = 1; pass <= 2; pass++) {
                if (ready(scene)) { successfulPass = pass; break; }
            }
            test.assertTrue(successfulPass > 0,
                "Six persistently unstocked workplaces must not permanently hide the seventh supported food source");
            test.assertTrue(stock.equals(stocks(scene)), "Bounded readiness reviews changed finite physical stock");
            for (int pass = 0; pass < 10; pass++) {
                expectReady(scene, true, "the same still-usable source across subsequent planning reviews");
            }

            var held = productive.rack().getInventory().extractItem(0, 1, false);
            productive.rack().setChanged();
            for (int pass = 0; pass < 3; pass++) {
                expectReady(scene, false, "the remembered seventh source is now unstocked");
            }
            test.assertTrue(held.is(Items.BREAD) && held.getCount() == 1,
                "The invalidation control must retain the only loaf outside colony stock");
            LogUtils.getLogger().info("[FOOD READINESS] PASS supportedWorkplaces=7 blockedPrefix=6 discoveredByPass={} retainedSuccessRechecked=10 stockRevocationChecks=3", successfulPass);
        });
    }

    @GameTest(template = "colony", batch = "food_readiness_supported_budget", timeoutTicks = 400)
    public static void unsupportedBakerAndKitchenDoNotHideSupportedRestaurant(GameTestHelper test) {
        run(test, scene -> {
            for (int i = 0; i < 6; i++) {
                boolean kitchen = i % 2 == 0;
                var hut = workplace(scene, kitchen ? ModBlocks.blockHutKitchen : ModBlocks.blockHutBaker,
                    scene.center().offset(4 + i * 4, 0, 8), kitchen ? "craftsmanship/luxury/kitchen" : "craftsmanship/luxury/baker");
                var module = kitchen ? hut.getModule(BuildingModules.CHEF_WORK) : hut.getModule(WorkerBuildingModule.class);
                NativeStrategicGovernorGameTests.staff(test, scene.colony(), hut, module, hut.getID().south(2));
                for (var citizen : hut.getAllAssignedCitizen()) { clear(citizen.getInventory()); }
                test.assertTrue(hut.getAllAssignedCitizen().size() == 1 && tracked(scene, hut) == null,
                    "The prefix must contain real staffed native food professions without a supported commissioning observer");
            }
            var restaurant = restaurant(scene, scene.center().offset(28, 0, 8));
            restaurant.menu().addMenuItem(new ItemStack(Items.BREAD));
            restaurant.rack().getInventory().setStackInSlot(0, new ItemStack(Items.BREAD));
            restaurant.rack().setChanged();
            test.assertTrue(reading(scene, restaurant.hut()).equals("ACTIVE"), "The final native Restaurant must be independently ready");
            expectReady(scene, true, "unsupported commissioning classes excluded before spending the six-workplace budget");
            LogUtils.getLogger().info("[FOOD READINESS] PASS unsupportedBakers=3 unsupportedKitchens=3 supportedRestaurant=1 firstReviewReady=true providedBread=1 producedBread=0");
        });
    }

    private static void run(GameTestHelper test, Check check) {
        if (StructurePacks.getStructurePack("Caledonia") == null) {
            test.runAfterDelay(5, () -> run(test, check));
            return;
        }
        var level = test.getLevel();
        var at = test.absolutePos(new BlockPos(5, 5, 5));
        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "FoodReadiness"));
        var manager = IColonyManager.getInstance();
        var colony = manager.createColony(level, at, owner, "Finite food readiness", "Caledonia");
        test.assertTrue(colony != null, "The finite native readiness colony must register");
        var scene = new Scene(test, level, colony, at, new ArrayList<>(), new AtomicBoolean());
        test.testInfo.addListener(new GameTestListener() {
            @Override public void testStructureLoaded(GameTestInfo info) {}
            @Override public void testPassed(GameTestInfo info, GameTestRunner runner) { cleanup(scene); }
            @Override public void testFailed(GameTestInfo info, GameTestRunner runner) { cleanup(scene); }
            @Override public void testAddedForRerun(GameTestInfo oldTest, GameTestInfo newTest, GameTestRunner runner) { cleanup(scene); }
        });
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test, (Colony) colony, at);
            // Native citizen spawning requires entity-ticking chunks, not just
            // loaded blocks. The seven-workplace rows cross chunk boundaries.
            for (int x = (at.getX() - 32) >> 4; x <= (at.getX() + 32) >> 4; x++) {
                for (int z = (at.getZ() - 32) >> 4; z <= (at.getZ() + 32) >> 4; z++) {
                    if (level.setChunkForced(x, z, true)) { scene.tickets().add(new ChunkPos(x, z)); }
                }
            }
            for (var setting : Map.of("growth.enabled", "false", "autoupgrade.enabled", "false",
                "production.enabled", "false", "providence.enabled", "false", "planning.realisticProgression", "true",
                "strategy.mode", "auto", "strategy.allowSpending", "true").entrySet()) {
                test.assertTrue(ColonySettings.set(colony, ColonySettings.key(setting.getKey()), setting.getValue(), "GameTest", false) == null,
                    "Cannot configure isolated food observation: " + setting.getKey());
            }
            var arrivals = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (arrivals.getValue()) { arrivals.trigger(); }
            test.runAfterDelay(30, () -> {
                try {
                    var hall = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall,
                        at, "fundamentals/townhall", 1);
                    clear(((TileEntityRack) level.getBlockEntity(hall.getID())).getInventory());
                    check.run(scene);
                    test.succeed();
                } catch (Exception failure) {
                    throw problem(scene, failure);
                } finally { cleanup(scene); }
            });
        } catch (Exception failure) {
            cleanup(scene);
            throw problem(scene, failure);
        }
    }

    private static void cleanup(Scene scene) {
        if (!scene.cleaned().compareAndSet(false, true)) { return; }
        try { IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(), false, scene.level()); }
        finally { scene.tickets().forEach(chunk -> scene.level().setChunkForced(chunk.x, chunk.z, false)); }
    }

    private static RuntimeException problem(Scene scene, Exception failure) {
        Throwable cause = failure;
        while (cause.getCause() != null && cause.getCause() != cause) { cause = cause.getCause(); }
        LogUtils.getLogger().error("[FOOD READINESS] FAIL colony={} center={} cause={}",
            scene.colony().getID(), scene.center(), cause.toString(), failure);
        return new IllegalStateException("Native food readiness control failed: " + cause, failure);
    }

    private static IBuilding workplace(Scene scene, Block block, BlockPos at, String path) {
        var hut = NativeStrategicGovernorGameTests.hut(scene.test(), scene.colony(), block, at, path, 1);
        clear(((TileEntityRack) scene.level().getBlockEntity(hut.getID())).getInventory());
        return hut;
    }

    private static Restaurant restaurant(Scene scene, BlockPos at) {
        var hut = (BuildingCook) workplace(scene, ModBlocks.blockHutCook, at, "fundamentals/cook");
        NativeStrategicGovernorGameTests.staff(scene.test(), scene.colony(), hut, hut.getModule(BuildingModules.COOK_WORK), at.south(2));
        var cook = hut.getAllAssignedCitizen().iterator().next();
        clear(cook.getInventory());
        var menu = hut.getModule(BuildingModules.RESTAURANT_MENU);
        for (var entry : new ArrayList<>(menu.getMenu())) { menu.removeMenuItem(entry.getItemStack()); }
        scene.test().assertTrue(cook.getJob() != null && cook.getJob().getClass() == JobCook.class
            && cook.getWorkBuilding() == hut && !cook.isPaused() && cook.getEntity().filter(entity -> entity.isAlive()).isPresent()
            && menu.getMenu().isEmpty(), "The declared Restaurant must have a real healthy assigned Cook and initially empty native menu");
        return new Restaurant(hut, cook, (TileEntityRack) scene.level().getBlockEntity(at), menu);
    }

    private static boolean ready(Scene scene) throws Exception {
        return (boolean) method("AdaptiveDevelopment", "earlyFoodReady", IColony.class, ServerLevel.class)
            .invoke(null, scene.colony(), scene.level());
    }

    private static void expectFoundingProvision(Scene scene, IBuilding hall, String reason) throws Exception {
        var before = stocks(scene);
        boolean provision = (boolean) method("FoundingFood", "earlyField", IColony.class, ServerLevel.class, IBuilding.class)
            .invoke(null, scene.colony(), scene.level(), hall);
        scene.test().assertTrue(provision, "A meal-serving workplace without a real producer must preserve founding food work: " + reason);
        scene.test().assertTrue(before.equals(stocks(scene)), "Checking founding provision changed finite stock: " + reason);
    }

    private static void expectReady(Scene scene, boolean expected, String reason) throws Exception {
        var before = stocks(scene);
        boolean actual = ready(scene);
        scene.test().assertTrue(actual == expected, "Food readiness=" + actual + ", expected=" + expected + ": " + reason);
        scene.test().assertTrue(before.equals(stocks(scene)), "Readiness observation changed physical stock: " + reason);
    }

    private static Object tracked(Scene scene, IBuilding hut) throws Exception {
        return method("FoodCommissioning", "trackedWorkplace", ServerLevel.class, IBuilding.class)
            .invoke(null, scene.level(), hut);
    }

    private static String reading(Scene scene, IBuilding hut) throws Exception {
        var reading = tracked(scene, hut);
        scene.test().assertTrue(reading != null, "The native Restaurant needs an existing supported commissioning reading");
        var state = reading.getClass().getDeclaredMethod("state");
        state.setAccessible(true);
        return state.invoke(reading).toString();
    }

    private static List<String> stocks(Scene scene) {
        var result = new ArrayList<String>();
        for (var hut : scene.colony().getServerBuildingManager().getBuildings().values().stream().sorted(Comparator.comparing(IBuilding::getID)).toList()) {
            var inventory = ((TileEntityRack) scene.level().getBlockEntity(hut.getID())).getInventory();
            for (int slot = 0; slot < inventory.getSlots(); slot++) {
                result.add(hut.getID().toShortString() + "/" + slot + ":" + inventory.getStackInSlot(slot).saveOptional(scene.level().registryAccess()));
            }
        }
        for (var citizen : scene.colony().getCitizenManager().getCitizens().stream().sorted(Comparator.comparingInt(ICitizenData::getId)).toList()) {
            var inventory = citizen.getInventory();
            for (int slot = 0; slot < inventory.getSlots(); slot++) {
                result.add("citizen/" + citizen.getId() + "/" + slot + ":" + inventory.getStackInSlot(slot).saveOptional(scene.level().registryAccess()));
            }
        }
        return result;
    }

    private static void clear(IItemHandlerModifiable inventory) {
        for (int slot = 0; slot < inventory.getSlots(); slot++) { inventory.setStackInSlot(slot, ItemStack.EMPTY); }
    }

    private static Method method(String owner, String name, Class<?>... parameters) throws Exception {
        var method = Class.forName(BASE + owner).getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }
}
