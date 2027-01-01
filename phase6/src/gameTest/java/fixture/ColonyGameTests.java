// GPL-3.0. This mod is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.GrowthDirector;
import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.api.AddonApi;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GlobalTestReporter;
import net.minecraft.gametest.framework.JUnitLikeTestReporter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.io.File;
import javax.xml.parsers.ParserConfigurationException;

@Mod("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class ColonyGameTests
{
    private static final String PACK = "Caledonia";
    static final String NAMESPACE = "colonyautopilot_gametest";
    static AddonApi.Access researchAddon;

    public ColonyGameTests(final IEventBus bus, final ModContainer container)
    {
        if (!NaturalWorldBootstrap.economyIsolated()) {
            NativeAdapterGameTests.registerPorts(bus);
            ToolProgressionGameTest.register(bus);
        }
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(SettlementResumeGameTest::restoreSavedClock);
        if (!NaturalWorldBootstrap.economyIsolated()) { container.registerExtensionPoint(AddonApi.Provider.class, new AddonApi.Provider()
        {
            @Override public Set<AddonApi.Capability> capabilities()
            {
                return Set.of(AddonApi.Capability.RESEARCH, AddonApi.Capability.RESOURCES, AddonApi.Capability.REGIONS, AddonApi.Capability.WORKFORCE,
                  AddonApi.Capability.PROGRESSION, AddonApi.Capability.MILITARY, AddonApi.Capability.INFRASTRUCTURE);
            }
            @Override public int militaryVersion() { return com.backwards.colonyautopilot.api.MilitaryApi.VERSION; }
            @Override public java.util.Optional<com.backwards.colonyautopilot.api.MilitaryApi.Snapshot> military(final AddonApi.ColonyRef colony)
            { return WorkforceTargetVetoGameTest.hasPolicy(colony) ? WorkforceTargetVetoGameTest.military(colony) : MilitaryConsumerGameTest.military(colony); }
            @Override public com.backwards.colonyautopilot.api.MilitaryApi.Decision citizenChange(final AddonApi.ColonyRef colony,
              final com.backwards.colonyautopilot.api.MilitaryApi.CitizenQuery query)
            { return WorkforceTargetVetoGameTest.hasPolicy(colony) ? WorkforceTargetVetoGameTest.citizenChange(colony, query) : MilitaryConsumerGameTest.citizenChange(colony, query); }
            @Override public java.util.Optional<com.backwards.colonyautopilot.api.MilitaryApi.EquipmentStandard> equipmentStandard(final AddonApi.ColonyRef colony,
              final com.backwards.colonyautopilot.api.MilitaryApi.CitizenQuery query)
            { return WorkforceTargetVetoGameTest.hasPolicy(colony) ? java.util.Optional.empty() : MilitaryConsumerGameTest.equipment(colony, query); }
            @Override public java.util.OptionalInt workerCapacity(final AddonApi.ColonyRef colony, final AddonApi.CapacityQuery query)
            { return WorkshopCapacityGameTest.providerCapacity(colony, query); }
            @Override public List<AddonApi.AdapterCapability> adapters() { return NativeAdapterGameTests.adapters(); }
            @Override public void onReady(final AddonApi.Access access) { researchAddon = access; }
            @Override public void onStop() { researchAddon = null; }
        }); }
        bus.addListener((RegisterGameTestsEvent event) -> event.register(ColonyGameTests.class));
        final String report = System.getProperty("colonyautopilot.gameTestReport");
        if (report != null)
        {
            try
            {
                GlobalTestReporter.replaceWith(new JUnitLikeTestReporter(new File(report)));
            }
            catch (final ParserConfigurationException exception)
            {
                throw new IllegalStateException("Could not start the GameTest report", exception);
            }
        }
    }

    @GameTest(templateNamespace = NAMESPACE, template = "colony", batch = "a3_courier_crew", timeoutTicks = 4000)
    public static void sameHutCouriersDeliverSeparateNativeRequests(final GameTestHelper test)
    {
        final ServerLevel level = test.getLevel();
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> sameHutCouriersDeliverSeparateNativeRequests(test));
            return;
        }
        final BlockPos center = test.absolutePos(new BlockPos(6, 2, 6));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("bad85f71-ab17-4913-bb90-acf1427b9a11"), "CourierCrewTest"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable Courier crew", PACK);
        test.assertTrue(colony != null, "Could not create the Courier crew colony");
        boolean scheduled = false;
        final long start = level.getGameTime();
        final long previousDay = level.getDayTime();
        try
        {
            for (final String key : List.of("cooperation.enabled", "cooperation.sameHutCourierTeams", "production.serviceContinuity",
                  "production.workplaceCommissioning"))
            {
                test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), "true", "GameTest", false) == null, "Could not enable " + key);
            }
            for (final String key : List.of("growth.enabled", "autoupgrade.enabled", "providence.enabled", "research.autoResearch"))
            {
                test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), "false", "GameTest", false) == null, "Could not disable " + key);
            }
            level.setDayTime(2500);
            for (final BlockPos floor : BlockPos.betweenClosed(center.offset(-8, -1, -8), center.offset(8, -1, 8)))
            {
                level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
            }
            final var hall = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.east(5), "craftsmanship/storage/warehouse", 1);
            final var university = hut(test, colony, ModBlocks.blockHutUniversity, center.west(5).south(3), "education/university", 1);
            final var hut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.south(5), "craftsmanship/storage/deliveryman", 3);
            final var one = staff(test, colony, hut);
            final var two = staff(test, colony, hut);
            one.setSaturation(ICitizenData.MAX_SATURATION);
            two.setSaturation(ICitizenData.MAX_SATURATION);
            final var assignments = warehouse.getModule(CourierAssignmentModule.class);
            test.assertTrue(assignments.assignCitizen(one) && assignments.assignCitizen(two), "Could not link both native jobs to the Warehouse");
            final var source = rack(level, warehouse);
            final var hallRack = rack(level, hall);
            final var studyRack = rack(level, university);
            final var repair = WorkOrderBuilding.create(WorkOrderType.REPAIR, hut);
            repair.setID(600);
            com.minecolonies.api.IMinecoloniesAPI.getInstance().getEventBus().post(
              new com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent(hut, repair));
            final var before = GrowthDirector.planningStatus(colony);
            test.assertTrue(before.stream().anyMatch(line -> line.contains("0 with verified new output"))
              && before.stream().anyMatch(line -> line.contains("linked native Warehouse rack")),
              "An idle native Courier's Hut counted as commissioned or missed its connected Warehouse: " + before);
            test.assertTrue(source.insertItem(0, new ItemStack(Items.COBBLESTONE, 3), false).isEmpty()
              && source.insertItem(1, new ItemStack(Items.OAK_PLANKS, 5), false).isEmpty(), "Could not stock the native Warehouse");
            hall.createRequest(new StackList(List.of(new ItemStack(Items.COBBLESTONE)), "Courier crew Hall", 3), false);
            university.createRequest(new StackList(List.of(new ItemStack(Items.OAK_PLANKS)), "Courier crew University", 5), false);
            final var first = (JobDeliveryman) one.getJob();
            final var second = (JobDeliveryman) two.getJob();
            final var firstTask = first.getCurrentTask();
            final var secondTask = second.getCurrentTask();
            test.assertTrue(firstTask != null && secondTask != null && !firstTask.getId().equals(secondTask.getId()),
              "Couriers from the same hut did not claim distinct native deliveries");
            test.assertTrue(NativeEmergencyRestaurantGameTests.serviceHold(colony, hut) != null
              && NativeEmergencyRestaurantGameTests.serviceHold(colony, warehouse) != null,
              "An automatic upgrade would interrupt active Courier or Warehouse deliveries");
            test.assertTrue(ColonySettings.set(colony, ColonySettings.key("cooperation.sameHutCourierTeams"), "false", "GameTest", false) == null
              && hut.getModule(WorkerBuildingModule.class).getAssignedCitizen().size() == 2 && second.getCurrentTask() != null,
              "Disabling the crew discarded a worker or their claimed delivery");
            colony.getPackageManager().getCloseSubscribers().add(owner);
            final var complete = new java.util.concurrent.atomic.AtomicBoolean();
            test.runAfterDelay(3_700, () -> {
                if (!complete.get())
                {
                    level.setDayTime(previousDay + level.getGameTime() - start);
                    manager.deleteColonyByWorld(colony.getID(), false, level);
                    test.fail("The native Courier crew did not finish and release both deliveries");
                }
            });
            test.startSequence().thenWaitUntil(() -> {
                final int stone = com.minecolonies.api.util.InventoryUtils.getItemCountInItemHandler(hallRack, Items.COBBLESTONE);
                final int planks = com.minecolonies.api.util.InventoryUtils.getItemCountInItemHandler(studyRack, Items.OAK_PLANKS);
                test.assertTrue(stone == 3 && planks == 5, "Expected exactly three stone and five planks at the native destinations: " + stone + "/" + planks);
                test.assertTrue(NativeEmergencyRestaurantGameTests.serviceHold(colony, hut) == null
                  && NativeEmergencyRestaurantGameTests.serviceHold(colony, warehouse) == null,
                  "The service continuity hold remained after both native deliveries completed");
                test.assertTrue(GrowthDirector.planningStatus(colony).stream().anyMatch(line -> line.contains("1 with verified new output")),
                  "The completed native Courier deliveries did not commission the hut");
            }).thenExecute(() -> {
                try
                {
                    test.assertTrue(source.getStackInSlot(0).isEmpty() && source.getStackInSlot(1).isEmpty(),
                      "Native delivery output did not match the Warehouse debits");
                }
                finally
                {
                    complete.set(true);
                    level.setDayTime(previousDay + level.getGameTime() - start);
                    manager.deleteColonyByWorld(colony.getID(), false, level);
                }
            }).thenSucceed();
            scheduled = true;
        }
        finally
        {
            if (!scheduled)
            {
                level.setDayTime(previousDay + level.getGameTime() - start);
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    @GameTest(templateNamespace = NAMESPACE, template = "colony", batch = "colony_logistics", timeoutTicks = 400)
    public static void nativeWarehousePriorityAndCancellation(final GameTestHelper test)
    {
        final ServerLevel level = test.getLevel();
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeWarehousePriorityAndCancellation(test));
            return;
        }
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var colonies = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("bad85f71-ab17-4913-bb90-acf1427b9a10"), "DeliveryGameTest"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = colonies.createColony(level, center, owner, "Headless Logistics GameTest", PACK);
        try
        {
            test.assertTrue(colony != null, "Could not create a native logistics colony");
            test.assertTrue(ColonySettings.set(colony, ColonySettings.key("production.enabled"), "true", "GameTest", false) == null,
              "Could not enable production for the fixture");
            final var hall = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.east(4), "craftsmanship/storage/warehouse", 1);
            final var university = hut(test, colony, ModBlocks.blockHutUniversity, center.east(4).south(4), "education/university", 1);
            final var courierHut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.south(4), "craftsmanship/storage/deliveryman", 1);
            final var courier = staff(test, colony, courierHut);
            test.assertTrue(warehouse.getModule(CourierAssignmentModule.class).assignCitizen(courier), "Native Warehouse Courier assignment failed");
            final BlockPos rackPos = warehouse.getID().north();
            level.setBlockAndUpdate(rackPos, ModBlocks.blockRack.defaultBlockState());
            warehouse.registerBlockPosition(level.getBlockState(rackPos), rackPos, level);
            final var inventory = ((TileEntityRack) level.getBlockEntity(rackPos)).getInventory();
            test.assertTrue(inventory.insertItem(0, new ItemStack(Items.OAK_PLANKS), false).isEmpty()
              && inventory.insertItem(1, new ItemStack(Items.COBBLESTONE), false).isEmpty(), "Could not stock the native Warehouse");

            final var nativeManager = colony.getRequestManager();
            final var otherToken = hall.createRequest(new StackList(List.of(new ItemStack(Items.COBBLESTONE)), "Fixture ordinary delivery", 1), false);
            final var researchToken = university.createRequest(new StackList(List.of(new ItemStack(Items.OAK_PLANKS)), "Fixture research", 1), false);
            final var ordinary = nativeManager.getRequestForToken(otherToken);
            final var research = nativeManager.getRequestForToken(researchToken);
            test.assertTrue(ordinary != null && ordinary.getChildren().size() == 1 && research != null && research.getChildren().size() == 1,
              "Native Warehouse did not produce one route for each root");
            final var otherChild = nativeManager.getRequestForToken(ordinary.getChildren().iterator().next());
            final var researchChild = nativeManager.getRequestForToken(research.getChildren().iterator().next());
            test.assertTrue(otherChild != null && otherChild.getRequest() instanceof Delivery delivery && delivery.getPriority() == 9,
              "Ordinary delivery did not receive its native priority");
            test.assertTrue(researchChild != null && researchChild.getRequest() instanceof Delivery delivery && delivery.getPriority() == 11,
              "Research delivery did not receive its native priority");
            final var job = (JobDeliveryman) courier.getJob();
            test.assertTrue(job.getCurrentTask() != null && job.getCurrentTask().getId().equals(researchChild.getId()),
              "Native Courier did not select the research delivery");
            nativeManager.updateRequestState(researchToken, RequestState.CANCELLED);
            test.assertTrue(job.getCurrentTask() != null && job.getCurrentTask().getId().equals(otherChild.getId()),
              "Cancelling a started delivery did not free the Courier for queued work");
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

    @GameTest(templateNamespace = NAMESPACE, template = "colony", timeoutTicks = 400)
    public static void nativeColonyPlanningAndRequests(final GameTestHelper test)
    {
        final ServerLevel level = test.getLevel();
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeColonyPlanningAndRequests(test));
            return;
        }

        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("678e1639-392c-43be-9a9f-86304893e926"), "GameTestOwner"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Headless GameTest Colony", PACK);
        try
        {
            test.assertTrue(colony != null && manager.getColonyByWorld(colony.getID(), level) == colony, "Native colony was not registered");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var builder = hut(test, colony, ModBlocks.blockHutBuilder, center.east(4), "fundamentals/builder", 2);
            final var university = hut(test, colony, ModBlocks.blockHutUniversity, center.south(4), "education/university", 1);
            final var warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.east(4).south(4), "craftsmanship/storage/warehouse", 1);
            final var forester = hut(test, colony, ModBlocks.blockHutLumberjack, center.west(2).south(4), "craftsmanship/wood/lumberjack", 1);
            staff(test, colony, builder);
            staff(test, colony, university);

            final var order = WorkOrderBuilding.create(WorkOrderType.UPGRADE, forester);
            test.assertTrue(order.getTargetLevel() == 2 && order.canBuild(builder), "Native builder does not accept the Forester upgrade");
            colony.getWorkManager().addWorkOrder(order, false);
            test.assertTrue(colony.getWorkManager().getWorkOrders().containsValue(order), "Native work manager did not retain the submitted upgrade");

            final ResourceLocation woodwork = ResourceLocation.parse("minecolonies:technology/woodwork");
            final var research = IGlobalResearchTree.getInstance().getResearch(ResourceLocation.parse("minecolonies:technology"), woodwork);
            test.assertTrue(research != null && research.getResearchRequirements().stream().anyMatch(rule -> !rule.isFulfilled(colony)),
              "Woodwork lost its native cumulative Forester requirement");

            final BlockPos rackPos = warehouse.getID().north(2);
            level.setBlockAndUpdate(rackPos, ModBlocks.blockRack.defaultBlockState());
            warehouse.registerBlockPosition(level.getBlockState(rackPos), rackPos, level);
            final var rack = (TileEntityRack) level.getBlockEntity(rackPos);
            test.assertTrue(rack.getInventory().insertItem(0, new ItemStack(Items.OAK_PLANKS, 32), false).isEmpty(),
              "Warehouse rack did not accept fixture stock");
            test.assertTrue(warehouse.getContainers().contains(rackPos), "Native Warehouse did not register its rack");

            final var request = new StackList(List.of(new ItemStack(Items.OAK_PLANKS)), "GameTest supply", 32);
            final var token = university.createRequest(request, true);
            test.assertTrue(colony.getRequestManager().getRequestForToken(token) != null, "Native University request did not register");
            colony.getRequestManager().updateRequestState(token, RequestState.CANCELLED);
            test.assertTrue(university.getOpenRequestsByRequestableType().values().stream().noneMatch(tokens -> tokens.contains(token)),
              "Cancelled request remained open");
            test.succeed();
        }
        finally
        {
            if (colony != null)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    @GameTest(templateNamespace = NAMESPACE, template = "colony", batch = "colony_reservations", timeoutTicks = 400)
    public static void nativePartialResearchUsesTheWarehouseAboveItsFloor(final GameTestHelper test)
    {
        final ServerLevel level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("2a3df615-acbc-4d30-9bed-5735e775583c"), "ReserveGameTest"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Headless Reservation GameTest", PACK);
        try
        {
            test.assertTrue(colony != null, "Could not initialize native reservation colony");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var university = hut(test, colony, ModBlocks.blockHutUniversity, center.south(4), "education/university", 1);
            final var near = hut(test, colony, ModBlocks.blockHutWareHouse, center.east(4).south(4), "craftsmanship/storage/warehouse", 1);
            final var far = hut(test, colony, ModBlocks.blockHutWareHouse, center.east(7), "craftsmanship/storage/warehouse", 1);
            final var courier = hut(test, colony, ModBlocks.blockHutDeliveryman, center.east(7).south(3), "craftsmanship/storage/deliveryman", 1);
            test.assertTrue(far.getModule(CourierAssignmentModule.class).assignCitizen(staff(test, colony, courier)), "No Courier at the supplying Warehouse");
            test.assertTrue(rack(level, university).insertItem(0, new ItemStack(Items.OAK_LOG, 12), false).isEmpty()
              && rack(level, near).insertItem(0, new ItemStack(Items.OAK_LOG, 20), false).isEmpty()
              && rack(level, far).insertItem(0, new ItemStack(Items.OAK_LOG, 32), false).isEmpty(), "Native racks rejected fixture logs");
            final var request = new StackList(List.of(new ItemStack(Items.OAK_LOG)), "Colony Autopilot research supplies / GameTest",
              12, 1, 20);
            final var token = university.createRequest(request, true);
            final var requests = colony.getRequestManager();
            final var root = requests.getRequestForToken(token);
            test.assertTrue(root != null && root.getChildren().size() == 1, "University matched its already-accounted supplies or the Warehouse at its floor");
            final var child = requests.getRequestForToken(root.getChildren().iterator().next());
            test.assertTrue(child != null && child.getRequest() instanceof Delivery delivery
              && delivery.getStack().getCount() == 12 && delivery.getStart().getInDimensionLocation().equals(far.getID().north()),
              "Only the Warehouse above the floor may deliver the remaining logs");
            test.succeed();
        }
        finally
        {
            if (colony != null)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private static IItemHandler rack(final ServerLevel level, final IBuilding building)
    {
        final BlockPos pos = building.getID().north();
        level.setBlockAndUpdate(pos, ModBlocks.blockRack.defaultBlockState());
        building.registerBlockPosition(level.getBlockState(pos), pos, level);
        return ((TileEntityRack) level.getBlockEntity(pos)).getInventory();
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos,
      final String stylePath, final int level)
    {
        final ServerLevel world = test.getLevel();
        world.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) world.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(stylePath + "1.blueprint");
        final IBuilding building = colony.getServerBuildingManager().addNewBuilding(tile, world);
        test.assertTrue(building != null, "Could not register " + stylePath);
        building.setBuildingLevel(level);
        building.onUpgradeComplete(null, level);
        return building;
    }

    private static ICitizenData staff(final GameTestHelper test, final IColony colony, final IBuilding building)
    {
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, test.getLevel(), List.of(building.getID().south()), true);
        test.assertTrue(building.getModule(WorkerBuildingModule.class).assignCitizen(citizen), "Native worker assignment failed");
        test.assertTrue(citizen.getWorkBuilding() == building && citizen.getJob() != null, "Citizen workplace or job is missing");
        return citizen;
    }
}
