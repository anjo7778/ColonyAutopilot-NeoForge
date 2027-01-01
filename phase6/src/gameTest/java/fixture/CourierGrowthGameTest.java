// GPL-3.0. Staged native requests and census exercise planning; no elapsed growth or earned construction is claimed.
package fixture;

import com.backwards.colonyautopilot.NativeMultiWorker;
import com.backwards.colonyautopilot.WorkforceDirector;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.MineColonies;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.List;
import java.util.Map;

import static fixture.EarlyHousingGameTest.*;

@GameTestHolder("colonyautopilot_courier_growth")
@PrefixGameTestTemplate(false)
public final class CourierGrowthGameTest
{
    private record DeliveryScene(EarlyHousingGameTest.Scene founding, RollingHousingGameTest.GrowthScene growth,
                                 IBuilding warehouse, IBuilding hut, ICitizenData courier, IItemHandler source,
                                 IToken<?> activeDelivery, IToken<?> pendingRequest, IToken<?> pendingDelivery)
    {
        IColony colony() { return founding.colony(); }
        WorkerBuildingModule workers() { return hut.getModule(BuildingModules.COURIER_WORK); }
        CourierAssignmentModule links() { return warehouse.getModule(CourierAssignmentModule.class); }
    }

    @GameTest(template = "colony", batch = "courier_growth_backlog", timeoutTicks = 240)
    public static void fundedDistinctNativeWorkRequestsOneSeatAndClearsWithItsBacklog(final GameTestHelper test)
    {
        run(test, founding -> {
            final var scene = setup(test, founding);
            assertHousing(test, scene, true, "The current funded second route needs one future Courier");
            final var demand = labor(test, scene);
            test.assertTrue((int) property(demand, "workers") == 1 && (int) property(demand, "futureWorkers") == 0,
              "Spare capacity alone must not be counted: exactly the one verified Courier seat is labor demand: " + demand);
            assertUnchanged(test, scene);
            scene.colony().getRequestManager().updateRequestState(scene.pendingRequest(), RequestState.CANCELLED);
            test.assertTrue(queue(scene).isEmpty(), "Native cancellation must withdraw the pending second delivery");
            assertHousing(test, scene, false, "A previously successful Courier proof cannot survive a cleared native backlog");
            final var reopened = requestSecond(scene);
            test.assertTrue(reopened != null && queue(scene).size() == 1
                && !queue(scene).getFirst().equals(scene.pendingDelivery()),
              "Reopened demand must be a new actual native request and delivery");
            assertHousing(test, scene, true, "New funded native work must restore the same bounded labor demand");
            test.assertTrue(scene.source().getStackInSlot(0).getCount() == 3 && scene.source().getStackInSlot(1).getCount() == 5
                && scene.colony().getCitizenManager().getCurrentCitizenCount() == 5
                && scene.colony().getWorkManager().getWorkOrders().isEmpty(),
              "Observing repeated demand cannot spend cargo, grant residents or queue unpaid housing");
        });
    }

    @GameTest(template = "colony", batch = "courier_growth_route", timeoutTicks = 240)
    public static void currentSourceReceiverAndRouteMustRemainUsable(final GameTestHelper test)
    {
        run(test, founding -> {
            final var scene = setup(test, founding);
            final var cargo = scene.source().extractItem(1, 5, false);
            assertHousing(test, scene, false, "An unfunded pending delivery cannot justify a future resident");
            test.assertTrue(scene.source().insertItem(1, cargo, false).isEmpty(), "Could not restore the staged native source cargo");

            final var receiver = scene.growth().university().getItemHandlerCap();
            for (int slot = 0; slot < receiver.getSlots(); slot++)
            {
                test.assertTrue(receiver.getStackInSlot(slot).isEmpty(), "The receiver must begin empty for this capacity control");
                receiver.insertItem(slot, new ItemStack(Items.OAK_PLANKS, 64), false);
            }
            assertHousing(test, scene, false, "A full native receiving inventory must block the extra Courier labor proof");
            for (int slot = 0; slot < receiver.getSlots(); slot++) { receiver.extractItem(slot, 64, false); }

            for (final var direction : Direction.Plane.HORIZONTAL)
            {
                test.getLevel().setBlockAndUpdate(scene.growth().university().getID().relative(direction).above(), Blocks.STONE.defaultBlockState());
            }
            assertHousing(test, scene, false, "A blocked native receiving route cannot justify a future resident");
            for (final var direction : Direction.Plane.HORIZONTAL)
            {
                test.getLevel().setBlockAndUpdate(scene.growth().university().getID().relative(direction).above(), Blocks.AIR.defaultBlockState());
            }
            assertHousing(test, scene, true, "Restoring current funded and reachable work should restore demand");
            assertUnchanged(test, scene);
        });
    }

    @GameTest(template = "colony", batch = "courier_growth_authority", timeoutTicks = 240)
    public static void manualProtectedProfileAndOptInControlsRetainAuthority(final GameTestHelper test)
    {
        run(test, founding -> {
            final var scene = setup(test, founding);
            scene.links().setHiringMode(HiringMode.LOCKED);
            assertHousing(test, scene, false, "Native Warehouse hiring is locked");
            scene.links().setHiringMode(HiringMode.AUTO);
            scene.workers().setHiringMode(HiringMode.MANUAL);
            assertHousing(test, scene, false, "Native Courier hiring is manual");
            scene.workers().setHiringMode(HiringMode.AUTO);
            scene.courier().setPaused(true);
            assertHousing(test, scene, false, "A paused Courier is unavailable capacity, not proof of sustained overload");
            scene.courier().setPaused(false);
            for (final String key : List.of("workforce.enabled", "cooperation.autoCourierTeams", "cooperation.sameHutCourierTeams"))
            {
                setting(test, scene.colony(), key, "false");
                assertHousing(test, scene, false, key + " is disabled");
                setting(test, scene.colony(), key, "true");
            }
            protect(scene, true);
            assertHousing(test, scene, false, "The existing Courier hut is protected");
            protect(scene, false);
            profile(scene, "CUSTOMIZE", true, -1);
            assertHousing(test, scene, false, "The growth profile excludes Couriers");
            profile(scene, "REPLACE", false, -1);
            assertHousing(test, scene, false, "The replacement profile owns future growth");
            profile(scene, "CUSTOMIZE", false, 0);
            assertHousing(test, scene, false, "The profile excludes new housing");
            profile(scene, "CUSTOMIZE", false, -1);
            assertHousing(test, scene, true, "Restored permissions must recheck and accept current native work");
            assertUnchanged(test, scene);
        });
    }

    @GameTest(template = "colony", batch = "courier_growth_reserve", timeoutTicks = 240)
    public static void existingChildrenBedsAndTheAdultReserveBoundFutureCourierLabor(final GameTestHelper test)
    {
        run(test, founding -> {
            final var scene = setup(test, founding);
            resizeHome(scene, 2);
            assertHousing(test, scene, false, "One usable native bed already covers the verified extra worker");
            final var firstIdle = addIdle(test, scene);
            assertHousing(test, scene, true, "The default one-adult reserve cannot fill optional Courier work");
            setting(test, scene.colony(), "workforce.reserve", "0");
            assertHousing(test, scene, false, "Without the reserve the existing eligible adult can fill the one seat");
            setting(test, scene.colony(), "workforce.reserve", "1");
            firstIdle.setIsChild(true);
            assertHousing(test, scene, false, "An existing child remains future labor rather than an adult reserve member");
            firstIdle.setIsChild(false);
            firstIdle.setPaused(true);
            assertHousing(test, scene, false, "An unavailable jobless adult remains future labor");
            firstIdle.setPaused(false);
            resizeHome(scene, 3);
            final var secondIdle = addIdle(test, scene);
            assertHousing(test, scene, false, "Two existing eligible adults cover one Courier seat and one retained reserve");
            final var workforce = (WorkforceDirector) method(NativeMultiWorkerGameTests.class, "registeredWorkforce").invoke(null);
            method(WorkforceDirector.class, "review", IColony.class, ServerLevel.class, long.class)
              .invoke(workforce, scene.colony(), test.getLevel(), test.getLevel().getGameTime());
            test.assertTrue(scene.workers().getAssignedCitizen().size() == 2 && scene.links().getAssignedCitizen().size() == 2
                && List.of(firstIdle, secondIdle).stream().filter(person -> person.getJob() == null).count() == 1
                && queue(scene).equals(List.of(scene.pendingDelivery())),
              "The real native staffing path must fill exactly one verified seat while retaining one idle adult and native queue custody");
            test.assertTrue(scene.colony().getCitizenManager().getCurrentCitizenCount() == 7
                && scene.colony().getWorkManager().getWorkOrders().isEmpty(),
              "Only explicitly staged residents exist; staffing must not create citizens or housing orders");
        });
    }

    @GameTest(template = "colony", batch = "courier_growth_cap", timeoutTicks = 240)
    public static void pendingHousingAndNativePopulationCapsUseTheExistingPaidGrowthPath(final GameTestHelper test)
    {
        run(test, founding -> {
            final var scene = setup(test, founding);
            final var configured = MineColonies.getConfig().getServer().maxCitizenPerColony;
            final int before = configured.get();
            try
            {
                configured.set(5);
                test.assertTrue(scene.colony().getCitizenManager().maxCitizensFromResearch() == 5,
                  "The real native population ceiling must be full for this control");
                final var demand = method(Class.forName("com.backwards.colonyautopilot.AdaptiveDevelopment"),
                  "populationResearchDemand", IColony.class, ServerLevel.class).invoke(null, scene.colony(), test.getLevel());
                test.assertTrue(demand instanceof String reason && reason.contains("Courier"),
                  "The same proven seat must reach existing population-cap planning rather than silently disappear: " + demand);
                assertHousing(test, scene, false, "The actual native population ceiling still blocks another growth seat");
                test.assertTrue(configured.get() == 5 && scene.colony().getCitizenManager().getCurrentCitizenCount() == 5,
                  "Observation cannot grant research, raise a native cap or create a resident");
            }
            finally { configured.set(before); }
            final var order = WorkOrderBuilding.create(WorkOrderType.UPGRADE, scene.growth().home());
            scene.colony().getWorkManager().addWorkOrder(order, true);
            test.assertTrue(order.getTargetLevel() == 2, "The pending native housing upgrade must provide exactly one new bed");
            assertHousing(test, scene, false, "The existing native housing project already covers this one future worker");
            test.assertTrue(scene.colony().getWorkManager().getWorkOrders().size() == 1
                && scene.growth().home().getBuildingLevel() == 1,
              "Planning cannot duplicate or complete the staged paid housing commitment");
        });
    }

    private static DeliveryScene setup(final GameTestHelper test, final EarlyHousingGameTest.Scene founding) throws Exception
    {
        final var growth = RollingHousingGameTest.fiveEmployed(test, founding);
        final var colony = founding.colony();
        for (final String key : List.of("workforce.enabled", "cooperation.enabled", "cooperation.sameHutCourierTeams", "cooperation.autoCourierTeams"))
        {
            setting(test, colony, key, "true");
        }
        setting(test, colony, "workforce.additionalWorkers", "1");
        setting(test, colony, "workforce.reserve", "1");
        setting(test, colony, "research.autoResearch", "false");
        final var center = colony.getCenter();
        for (final var floor : BlockPos.betweenClosed(center.offset(-8, -1, -8), center.offset(8, -1, 8)))
        {
            test.getLevel().setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            if (!colony.getServerBuildingManager().getBuildings().containsKey(floor.above()))
            {
                test.getLevel().setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
            }
            test.getLevel().setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
        }
        founding.hall().setBuildingLevel(2);
        founding.hall().onUpgradeComplete(null, 2);
        final var warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.east(6), "craftsmanship/storage/warehouse", 1);
        final var courierHut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.east(6).south(5), "craftsmanship/storage/deliveryman", 3);
        final var universityWorkers = growth.university().getModule(WorkerBuildingModule.class);
        universityWorkers.setHiringMode(HiringMode.MANUAL);
        universityWorkers.removeCitizen(growth.fifth());
        final var workers = courierHut.getModule(BuildingModules.COURIER_WORK);
        final var links = warehouse.getModule(CourierAssignmentModule.class);
        workers.setHiringMode(HiringMode.AUTO);
        links.setHiringMode(HiringMode.AUTO);
        test.assertTrue(workers.assignCitizen(growth.fifth()) && links.assignCitizen(growth.fifth()),
          "The fifth existing native adult must become the Warehouse's single linked Courier");
        final var source = rack(test, warehouse).getInventory();
        rack(test, founding.hall());
        rack(test, growth.university());
        test.assertTrue(source.insertItem(0, new ItemStack(Items.COBBLESTONE, 3), false).isEmpty()
            && source.insertItem(1, new ItemStack(Items.OAK_PLANKS, 5), false).isEmpty(),
          "The actual native request routes need real staged Warehouse cargo");
        founding.hall().createRequest(new StackList(List.of(new ItemStack(Items.COBBLESTONE)), "Courier growth first route", 3), false);
        final var active = ((JobDeliveryman) growth.fifth().getJob()).getCurrentTask();
        test.assertTrue(active != null, "The existing Courier must claim the native first delivery before another worker is justified");
        final var pending = growth.university().createRequest(
          new StackList(List.of(new ItemStack(Items.OAK_PLANKS)), "Courier growth second route", 5), false);
        final var queue = warehouse.getModule(BuildingModules.WAREHOUSE_REQUEST_QUEUE).getMutableRequestList();
        test.assertTrue(queue.size() == 1 && NativeMultiWorker.canFillAdditional(courierHut, workers, 1),
          "The native staffing proof must see one distinct stocked reachable route and one supported extra seat");
        return new DeliveryScene(founding, growth, warehouse, courierHut, growth.fifth(), source, active.getId(), pending, queue.getFirst());
    }

    private static TileEntityRack rack(final GameTestHelper test, final IBuilding building)
    {
        final var position = building.getID().north();
        test.getLevel().setBlockAndUpdate(position, ModBlocks.blockRack.defaultBlockState());
        building.registerBlockPosition(test.getLevel().getBlockState(position), position, test.getLevel());
        return (TileEntityRack) test.getLevel().getBlockEntity(position);
    }

    private static List<IToken<?>> queue(final DeliveryScene scene)
    {
        return scene.warehouse().getModule(BuildingModules.WAREHOUSE_REQUEST_QUEUE).getMutableRequestList();
    }

    private static IToken<?> requestSecond(final DeliveryScene scene)
    {
        return scene.growth().university().createRequest(
          new StackList(List.of(new ItemStack(Items.OAK_PLANKS)), "Courier growth reopened route", 5), false);
    }

    private static Object labor(final GameTestHelper test, final DeliveryScene scene) throws Exception
    {
        return method(Class.forName("com.backwards.colonyautopilot.AdaptiveDevelopment"), "laborHousing",
          IColony.class, ServerLevel.class, BlockPos.class, List.class, boolean.class)
          .invoke(null, scene.colony(), test.getLevel(), null, List.of(), false);
    }

    private static void assertHousing(final GameTestHelper test, final DeliveryScene scene, final boolean expected, final String reason) throws Exception
    {
        final var observed = goals(test, scene.colony());
        final var housing = observed.stream().filter(goal -> "housing".equals(property(goal, "id"))
          && !((List<?>) property(goal, "choices")).isEmpty()).findFirst().orElse(null);
        test.assertTrue((housing != null) == expected, reason + ": " + observed);
        if (housing != null)
        {
            test.assertTrue(((String) property(housing, "observation")).contains("Courier"),
              "Only the proven Courier backlog may supply the new labor reason: " + housing);
            for (final var choice : (List<?>) property(housing, "choices"))
            {
                test.assertTrue((int) property(choice, "count") <= 2 && (int) property(choice, "level") <= scene.growth().home().getBuildingLevel() + 1,
                  "Only one next native housing project may be proposed: " + housing);
            }
        }
    }

    private static void assertUnchanged(final GameTestHelper test, final DeliveryScene scene)
    {
        test.assertTrue(scene.workers().getAssignedCitizen().equals(List.of(scene.courier()))
            && scene.links().getAssignedCitizen().equals(List.of(scene.courier()))
            && ((JobDeliveryman) scene.courier().getJob()).getTaskQueue().equals(List.of(scene.activeDelivery()))
            && queue(scene).equals(List.of(scene.pendingDelivery())) && scene.source().getStackInSlot(0).getCount() == 3
            && scene.source().getStackInSlot(1).getCount() == 5 && scene.colony().getCitizenManager().getCurrentCitizenCount() == 5
            && scene.colony().getWorkManager().getWorkOrders().isEmpty(),
          "Observation must preserve original workers, source cargo, independent native request ownership and paid construction admission");
    }

    private static void resizeHome(final DeliveryScene scene, final int level)
    {
        scene.growth().home().setBuildingLevel(level);
        scene.growth().home().onUpgradeComplete(null, level);
        scene.colony().getCitizenManager().calculateMaxCitizens();
    }

    private static ICitizenData addIdle(final GameTestHelper test, final DeliveryScene scene) throws Exception
    {
        final var person = scene.colony().getCitizenManager().createAndRegisterCivilianData();
        person.setIsChild(false);
        scene.colony().getCitizenManager().spawnOrCreateCivilian(person, test.getLevel(), List.of(scene.growth().home().getID().west()), true);
        person.setSaturation(ICitizenData.MAX_SATURATION);
        person.setJustAte(true);
        person.getCitizenSkillHandler().incrementLevel(scene.workers().getPrimarySkill(), 98);
        test.assertTrue(person.getEntity().isPresent() && scene.growth().home().getModule(LivingBuildingModule.class).assignCitizen(person)
            && (boolean) method(WorkforceDirector.class, "availableAdult", IColony.class, ICitizenData.class).invoke(null, scene.colony(), person),
          "The control must stage one actual housed eligible idle adult, not a fabricated future-labor count");
        return person;
    }

    private static void protect(final DeliveryScene scene, final boolean protectedSite) throws Exception
    {
        method(Class.forName("com.backwards.colonyautopilot.DashboardSiteSettings"), "setBuilding", IColony.class, BlockPos.class,
          ResourceLocation.class, boolean.class).invoke(null, scene.colony(), scene.hut().getID(),
            ResourceLocation.parse("minecolonies:blockhutdeliveryman"), protectedSite);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void profile(final DeliveryScene scene, final String mode, final boolean excludeCourier, final int homeCap) throws Exception
    {
        final var type = Class.forName("com.backwards.colonyautopilot.GrowthProfileSettings");
        final var modeType = Class.forName(type.getName() + "$Mode");
        final var selectionType = Class.forName(type.getName() + "$Selection");
        final var overrideType = Class.forName(type.getName() + "$Override");
        final var override = overrideType.getDeclaredConstructor(int.class, int.class);
        override.setAccessible(true);
        final var options = new java.util.LinkedHashMap<ResourceLocation, Object>();
        options.put(ResourceLocation.parse("minecolonies:blockhutguardtower"), override.newInstance(0, -1));
        if (excludeCourier) { options.put(ResourceLocation.parse("minecolonies:blockhutdeliveryman"), override.newInstance(0, -1)); }
        if (homeCap >= 0) { options.put(ResourceLocation.parse("minecolonies:blockhutcitizen"), override.newInstance(homeCap, -1)); }
        final var constructor = selectionType.getDeclaredConstructor(modeType, List.class, Map.class);
        constructor.setAccessible(true);
        final var selection = constructor.newInstance(Enum.valueOf((Class) modeType, mode), List.of(), options);
        method(type, "change", IColony.class, selectionType).invoke(null, scene.colony(), selection);
    }
}
