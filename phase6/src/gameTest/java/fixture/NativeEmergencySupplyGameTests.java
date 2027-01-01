// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.datalistener.DiseasesListener;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.ldtteam.structurize.storage.StructurePacks;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeEmergencySupplyGameTests
{
    private static final String PACK = "Caledonia";
    private static final String BASE = "com.backwards.colonyautopilot.";
    private static final String RESPONSE_PREFIX = "Colony Autopilot emergency / ";

    @GameTest(template = "colony", batch = "native_emergency_supplies", timeoutTicks = 400)
    public static void nativeHospitalReceivesDeduplicatedEmergencyStockThroughCourier(final GameTestHelper test)
    {
        final var influenza = DiseasesListener.getDisease(ResourceLocation.parse("minecolonies:influenza"));
        if (StructurePacks.getStructurePack(PACK) == null || influenza == null)
        {
            test.runAfterDelay(10, () -> nativeHospitalReceivesDeduplicatedEmergencyStockThroughCourier(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 4, 3));
        final var manager = IColonyManager.getInstance();
        final var player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("89f84035-5972-42d5-bc53-be2652118338"), "EmergencyStock"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final IColony colony = manager.createColony(level, center, player, "Disposable emergency stocks", PACK);
        test.assertTrue(colony != null, "Could not create disposable native supply colony");
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "production.enabled", "false");
            setting(test, colony, "planning.emergencyManagement", "true");
            setting(test, colony, "planning.emergencyConfirmTicks", "100");
            final var hall = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final var warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.east(5), "craftsmanship/storage/warehouse");
            final var hospital = hut(test, colony, ModBlocks.blockHutHospital, center.west(5), "fundamentals/hospital");
            final var courierHut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.south(6), "craftsmanship/storage/deliveryman");
            final var warehouseRack = rack(test, warehouse, warehouse.getID().north());
            rack(test, hospital, hospital.getID().north());
            final var courier = staff(test, colony, courierHut);
            test.assertTrue(warehouse.getModule(CourierAssignmentModule.class).assignCitizen(courier), "Could not route the real Courier through its Warehouse");
            staff(test, colony, hospital);
            final var first = staff(test, colony, null);
            final var second = staff(test, colony, null);
            // The native infection gate requires a mature, active colony. Load the same patient state a saved colony would have.
            final var patientData = new CompoundTag();
            final var diseaseData = new CompoundTag();
            diseaseData.putString("disease_id", influenza.id().toString());
            patientData.put("disease", diseaseData);
            first.getCitizenDiseaseHandler().read(patientData);
            second.getCitizenDiseaseHandler().read(patientData);
            test.assertTrue(first.getCitizenDiseaseHandler().getDisease() == influenza && second.getCitizenDiseaseHandler().getDisease() == influenza,
              "The pinned disease handler could not load the registry's influenza into both patients");
            test.assertTrue(warehouseRack.getInventory().insertItem(0, new ItemStack(Items.CARROT, 4), false).isEmpty()
                && warehouseRack.getInventory().insertItem(1, new ItemStack(Items.POTATO, 4), false).isEmpty()
                && warehouseRack.getInventory().insertItem(2, new ItemStack(Items.COBBLESTONE), false).isEmpty(),
              "Could not stock the native Warehouse racks");

            final Class<?> emergencyType = Class.forName(BASE + "EmergencyDirector");
            final Class<?> economyType = Class.forName(BASE + "ColonyEconomy");
            final Class<?> worksType = Class.forName(BASE + "PublicWorks");
            final var create = emergencyType.getDeclaredConstructor(economyType, worksType);
            create.setAccessible(true);
            final var director = create.newInstance(null, null);
            final var review = method(emergencyType, "review", IColony.class, long.class);
            final long now = level.getGameTime();
            review.invoke(director, colony, now - 100);
            review.invoke(director, colony, now);

            final var growth = Class.forName(BASE + "GrowthDirector");
            final var singleton = growth.getDeclaredField("instance");
            singleton.setAccessible(true);
            final var planning = growth.getDeclaredField("planning");
            planning.setAccessible(true);
            final var planner = planning.get(singleton.get(null));
            final var economy = planner.getClass().getDeclaredField("economy");
            economy.setAccessible(true);
            final Object services = economy.get(planner);
            final var respond = method(economyType, "respondToEmergency", IColony.class);
            final var ordinary = hall.createRequest(new StackList(List.of(new ItemStack(Items.COBBLESTONE)), "Routine material", 1), true);
            // A lingering medical request for another disease must not block this outbreak's remedies.
            final var otherRemedy = hospital.createRequest(new StackList(List.of(new ItemStack(Items.KELP)),
              RESPONSE_PREFIX + "medical care / item.minecraft.kelp", 1), true);
            final var returned = respond.invoke(services, colony);
            final var requestManager = colony.getRequestManager();
            final var urgent = hospital.getOpenRequestsByRequestableType().values().stream().flatMap(java.util.Collection::stream)
              .distinct().filter(token -> !token.equals(otherRemedy)).map(requestManager::getRequestForToken)
              .filter(request -> request != null && request.getRequest() instanceof StackList stack
                && stack.getDescription().startsWith(RESPONSE_PREFIX)).toList();
            test.assertTrue(urgent.size() == 1 && requestManager.getRequestForToken(otherRemedy) != null,
              "An unrelated open medical request blocked the native Hospital's emergency order " + returned);
            final var order = urgent.getFirst();
            test.assertTrue(order.getRequest() instanceof StackList supplies && supplies.matches(new ItemStack(Items.CARROT))
                && supplies.getCount() == 2 && order.getChildren().size() == 1,
              "The emergency request did not account for the two native influenza patients");
            final var child = requestManager.getRequestForToken(order.getChildren().iterator().next());
            final var regular = requestManager.getRequestForToken(ordinary);
            test.assertTrue(regular != null && regular.getChildren().size() == 1, "Routine Warehouse stock did not create a native Delivery child");
            final var regularChild = requestManager.getRequestForToken(regular.getChildren().iterator().next());
            test.assertTrue(child.getRequest() instanceof Delivery emergencyDelivery && regularChild.getRequest() instanceof Delivery ordinaryDelivery
                && emergencyDelivery.getPriority() > ordinaryDelivery.getPriority()
                && emergencyDelivery.getTarget().getInDimensionLocation().equals(hospital.getID()),
              "Medical order did not queue a higher-priority native delivery to the Hospital (urgent "
                + child.getRequest() + ", routine " + regularChild.getRequest() + ")");
            respond.invoke(services, colony);
            final var restocks = hospital.getOpenRequestsByRequestableType().values().stream().flatMap(java.util.Collection::stream)
              .distinct().map(requestManager::getRequestForToken).filter(request -> request != null && request.getRequest() instanceof StackList stack
                && stack.getDescription().startsWith(RESPONSE_PREFIX)).map(request -> (StackList) request.getRequest()).toList();
            test.assertTrue(restocks.size() == 3 && restocks.stream().filter(stack -> stack.matches(new ItemStack(Items.CARROT))).count() == 1
                && restocks.stream().filter(stack -> stack.matches(new ItemStack(Items.POTATO))).count() == 1
                && requestManager.getRequestForToken(ordinary) == regular,
              "An emergency review duplicated a remedy, blocked another ingredient, or disturbed existing native work");
            final Map<net.minecraft.world.item.Item, Integer> floors = new HashMap<>();
            method(Class.forName(BASE + "EmergencySupplies"), "addReserveFloors", IColony.class, Map.class).invoke(null, colony, floors);
            test.assertTrue(floors.getOrDefault(Items.CARROT, 0) == 1 && floors.getOrDefault(Items.KELP, 0) == 1,
              "The strategic reserve did not read actual native cure ingredients");
            test.assertTrue(warehouseRack.getInventory().getStackInSlot(0).getCount() == 4,
              "Request scheduling changed physical stock before Courier pickup");
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise the live emergency supply planner", failure);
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
        tile.setBlueprintPath(path + "1.blueprint");
        final IBuilding hut = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(hut != null, "Could not register " + path);
        hut.setBuildingLevel(1);
        hut.onUpgradeComplete(null, 1);
        return hut;
    }

    private static TileEntityRack rack(final GameTestHelper test, final IBuilding owner, final BlockPos at)
    {
        final var world = test.getLevel();
        world.setBlockAndUpdate(at, ModBlocks.blockRack.defaultBlockState());
        owner.registerBlockPosition(world.getBlockState(at), at, world);
        return (TileEntityRack) world.getBlockEntity(at);
    }

    private static com.minecolonies.api.colony.ICitizenData staff(final GameTestHelper test, final IColony colony, final IBuilding hut)
    {
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        final var spawn = colony.getCenter().east().south();
        test.getLevel().setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, test.getLevel(), List.of(spawn), true);
        test.assertTrue(citizen.getEntity().isPresent(), "Could not spawn a native citizen");
        if (hut != null)
        {
            test.assertTrue(hut.getModule(WorkerBuildingModule.class).assignCitizen(citizen), "Could not staff the native service hut");
        }
        return citizen;
    }

    private static Method method(final Class<?> owner, final String name, final Class<?>... types) throws ReflectiveOperationException
    {
        final Method method = owner.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method;
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String path, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(path), value, "GameTest", false) == null, "Could not set " + path);
    }
}
