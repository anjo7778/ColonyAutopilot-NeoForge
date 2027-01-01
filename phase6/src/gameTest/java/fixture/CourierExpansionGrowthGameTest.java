// GPL-3.0. Finite native planning controls; staged huts, cargo, skills and ages are fixture inputs, not earned growth.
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static fixture.EarlyHousingGameTest.*;

@GameTestHolder("colonyautopilot_courier_expansion_growth")
@PrefixGameTestTemplate(false)
public final class CourierExpansionGrowthGameTest
{
    private static final String BASE = "com.backwards.colonyautopilot.";

    private record DeliveryScene(EarlyHousingGameTest.Scene founding, RollingHousingGameTest.GrowthScene growth,
                                 IBuilding warehouse, IBuilding hut, ICitizenData courier, IItemHandler source,
                                 List<IToken<?>> claimed, IToken<?> pendingRequest, IToken<?> pendingDelivery)
    {
        IColony colony() { return founding.colony(); }
        WorkerBuildingModule workers() { return hut.getModule(BuildingModules.COURIER_WORK); }
        CourierAssignmentModule links() { return warehouse.getModule(CourierAssignmentModule.class); }
        JobDeliveryman job() { return (JobDeliveryman) courier.getJob(); }
    }

    @FunctionalInterface private interface Check { void check(DeliveryScene scene) throws Exception; }

    @GameTest(template = "colony", batch = "courier_expansion_backlog", timeoutTicks = 240)
    public static void fullNativeCrewForecastsOnePrimaryWorkerAndRechecksCancellation(final GameTestHelper test)
    {
        runWithPressure(test, scene -> {
            assertHousing(test, scene, true, "A full native crew and funded overdue additional route need one future primary Courier");
            final var demand = labor(test, scene);
            test.assertTrue((int) property(demand, "workers") == 1 && (int) property(demand, "futureWorkers") == 0,
              "Exactly one primary worker is forecast, even when the native crew has multiple claimed tasks: " + demand);
            final var hold = method(Class.forName(BASE + "WorkplaceFeasibility"), "placementHold", IColony.class, Block.class)
              .invoke(null, scene.colony(), ModBlocks.blockHutDeliveryman);
            test.assertTrue(hold instanceof String reason && reason.contains("available adult"),
              "Forecasting housing must preserve the actual new Courier hut's staffing admission: " + hold);
            assertUnchanged(test, scene);
            scene.colony().getRequestManager().updateRequestState(scene.pendingRequest(), RequestState.CANCELLED);
            test.assertTrue(queue(scene).isEmpty(), "Native cancellation must withdraw the pending distinct delivery");
            assertHousing(test, scene, false, "A previously successful forecast cannot survive current route cancellation");
            final var reopened = requestThird(scene);
            test.assertTrue(reopened != null && queue(scene).size() == 1 && !queue(scene).getFirst().equals(scene.pendingDelivery()),
              "The restored route must be a genuinely new native request and child");
            assertHousing(test, scene, true, "New funded work restores exactly the bounded future primary demand");
            test.assertTrue(scene.job().getTaskQueue().equals(scene.claimed()) && scene.source().getStackInSlot(0).getCount() == 8
                && scene.source().getStackInSlot(1).getCount() == 3 && scene.colony().getCitizenManager().getCurrentCitizenCount() == 5
                && scene.colony().getWorkManager().getWorkOrders().isEmpty(),
              "Repeated observation cannot consume cargo, steal native tasks, recruit residents or queue unpaid construction");
        });
    }

    @GameTest(template = "colony", batch = "courier_expansion_funding", timeoutTicks = 240)
    public static void claimedCargoReceiverSpaceAndPhysicalRoutesRemainCurrent(final GameTestHelper test)
    {
        runWithPressure(test, scene -> {
            assertHousing(test, scene, true, "The positive baseline must have one real funded route");
            final var spare = scene.source().extractItem(0, 5, false);
            test.assertTrue(scene.source().getStackInSlot(0).getCount() == 3,
              "Only the three cobblestone already reserved by a claimed delivery remain");
            assertHousing(test, scene, false, "Cargo reserved by the current Courier cannot fund the extra route again");
            test.assertTrue(scene.source().insertItem(0, spare, false).isEmpty(), "Could not return the held actual spare cargo");
            assertHousing(test, scene, true, "Returning the same uncommitted cargo restores the forecast");

            final var receiver = scene.growth().university().getItemHandlerCap();
            for (int slot = 0; slot < receiver.getSlots(); slot++)
            {
                test.assertTrue(receiver.getStackInSlot(slot).isEmpty(), "Receiver capacity control must start empty");
                test.assertTrue(receiver.insertItem(slot, new ItemStack(Items.OAK_PLANKS, 64), false).isEmpty(),
                  "Could not fill a real native receiving slot");
            }
            assertHousing(test, scene, false, "A full actual receiver removes the current labor proof");
            for (int slot = 0; slot < receiver.getSlots(); slot++) { receiver.extractItem(slot, 64, false); }
            assertHousing(test, scene, true, "Restored receiver space restores the live route proof");

            for (final var direction : Direction.Plane.HORIZONTAL)
            {
                test.getLevel().setBlockAndUpdate(scene.growth().university().getID().relative(direction).above(), Blocks.STONE.defaultBlockState());
            }
            assertHousing(test, scene, false, "A physically blocked receiver route cannot justify a future Courier");
            for (final var direction : Direction.Plane.HORIZONTAL)
            {
                test.getLevel().setBlockAndUpdate(scene.growth().university().getID().relative(direction).above(), Blocks.AIR.defaultBlockState());
            }
            assertHousing(test, scene, true, "The same route becomes eligible after its physical approach is restored");
            assertUnchanged(test, scene);
        });
    }

    @GameTest(template = "colony", batch = "courier_expansion_authority", timeoutTicks = 240)
    public static void primaryExpansionHonorsManualProtectionProfileAndNativeAvailability(final GameTestHelper test)
    {
        runWithPressure(test, scene -> {
            // Primary work in a different native hut is independent of optional
            // extra staffing in one hut, including cooperation's master switch.
            for (final String key : List.of("cooperation.enabled", "cooperation.sameHutCourierTeams", "cooperation.autoCourierTeams"))
            {
                setting(test, scene.colony(), key, "false");
            }
            assertHousing(test, scene, true, "Disabling optional teams leaves native first-worker expansion available");
            scene.links().setHiringMode(HiringMode.LOCKED);
            assertHousing(test, scene, false, "The native Warehouse link authority is locked");
            scene.links().setHiringMode(HiringMode.AUTO);
            assertHousing(test, scene, true, "Restoring automatic Warehouse links restores current demand");
            scene.workers().setHiringMode(HiringMode.MANUAL);
            assertHousing(test, scene, false, "The current Courier service is held manually");
            scene.workers().setHiringMode(HiringMode.AUTO);
            assertHousing(test, scene, true, "Restoring native automatic Courier hiring restores current demand");
            scene.courier().setPaused(true);
            assertHousing(test, scene, false, "A paused worker represents unavailable current capacity, not sustained overload");
            scene.courier().setPaused(false);
            assertHousing(test, scene, true, "The same resumed native Courier restores the proof");
            protect(scene, scene.hut(), true);
            assertHousing(test, scene, false, "A protected Courier hut cannot diagnose automatic expansion");
            protect(scene, scene.hut(), false);
            protect(scene, scene.warehouse(), true);
            assertHousing(test, scene, false, "A protected Warehouse cannot diagnose automatic expansion");
            protect(scene, scene.warehouse(), false);
            assertHousing(test, scene, true, "Restored site authority restores the funded proof");
            profile(scene, "CUSTOMIZE", 1, -1);
            assertHousing(test, scene, false, "A one-Courier-hut profile cap forbids forecasting a second hut's worker");
            profile(scene, "CUSTOMIZE", 0, -1);
            assertHousing(test, scene, false, "An excluded Courier type forbids expansion labor");
            profile(scene, "REPLACE", -1, -1);
            assertHousing(test, scene, false, "A replacement profile retains housing authority");
            profile(scene, "CUSTOMIZE", -1, -1);
            setting(test, scene.colony(), "workforce.enabled", "false");
            assertHousing(test, scene, false, "Disabled autonomous workforce cannot propose an unsupported hire");
            setting(test, scene.colony(), "workforce.enabled", "true");
            assertHousing(test, scene, true, "The fully restored baseline must remain positive");
            assertUnchanged(test, scene);
        });
    }

    @GameTest(template = "colony", batch = "courier_expansion_design", timeoutTicks = 240)
    @SuppressWarnings("unchecked")
    public static void missingStyleAndPendingCourierCapacityDoNotForecastDuplicateJobs(final GameTestHelper test)
    {
        runWithPressure(test, scene -> {
            assertHousing(test, scene, true, "The selected native Courier style must initially support expansion");
            final var growthType = Class.forName(BASE + "GrowthDirector");
            final var director = method(growthType, "active").invoke(null);
            final var key = method(Class.forName(BASE + "ColonyAutopilot"), "colonyKey", IColony.class).invoke(null, scene.colony());
            final var field = growthType.getDeclaredField("unavailableHuts");
            field.setAccessible(true);
            final var unavailable = (Map<Object, Set<Block>>) field.get(director);
            final var prior = unavailable.get(key);
            final var blocked = new HashSet<Block>(prior == null ? Set.of() : prior);
            blocked.add(ModBlocks.blockHutDeliveryman);
            unavailable.put(key, blocked);
            try { assertHousing(test, scene, false, "A missing selected-style Courier design cannot forecast its worker"); }
            finally { if (prior == null) { unavailable.remove(key); } else { unavailable.put(key, prior); } }
            assertHousing(test, scene, true, "Restored selected-style availability restores demand");

            scene.hut().setBuildingLevel(3);
            scene.hut().onUpgradeComplete(null, 3);
            setting(test, scene.colony(), "cooperation.autoCourierTeams", "false");
            test.assertTrue(scene.workers().getModuleMax() > 1 && !scene.workers().isFull(),
              "The declared level-three hut must provide a real existing unused native team seat");
            assertHousing(test, scene, false, "An existing spare seat prevents forecasting a different hut even when optional hiring is off");
            setting(test, scene.colony(), "cooperation.autoCourierTeams", "true");
            final var optional = labor(test, scene);
            test.assertTrue((int) property(optional, "workers") == 1 && !String.valueOf(property(optional, "work")).contains("next Courier hut"),
              "Enabling optional hiring exposes only the existing seat, without duplicating it as future-hut labor: " + optional);
            scene.hut().setBuildingLevel(1);
            scene.hut().onUpgradeComplete(null, 1);
            assertHousing(test, scene, true, "Restoring the original full level-one module restores only primary expansion demand");

            final var upgrade = WorkOrderBuilding.create(WorkOrderType.UPGRADE, scene.hut());
            scene.colony().getWorkManager().addWorkOrder(upgrade, true);
            assertHousing(test, scene, false, "A pending native Courier upgrade must settle before another hut is forecast");
            scene.colony().getWorkManager().removeWorkOrder(upgrade.getID());
            assertHousing(test, scene, true, "Removing the pending native upgrade restores the original full-crew state");

            final var pending = hut(test, scene.colony(), ModBlocks.blockHutDeliveryman,
              scene.colony().getCenter().west(6).south(5), "craftsmanship/storage/deliveryman", 0);
            pending.getModule(BuildingModules.COURIER_WORK).setHiringMode(HiringMode.AUTO);
            assertHousing(test, scene, false, "An existing unbuilt Courier hut prevents a second uncommitted forecast");
            final var order = WorkOrderBuilding.create(WorkOrderType.BUILD, pending);
            scene.colony().getWorkManager().addWorkOrder(order, true);
            final var committed = labor(test, scene);
            test.assertTrue((int) property(committed, "workers") == 1 && !(String.valueOf(property(committed, "work"))).contains("next Courier hut"),
              "One genuine native BUILD vacancy replaces the forecast rather than adding a second future job: " + committed);
            test.assertTrue(scene.colony().getWorkManager().getWorkOrders().size() == 1 && pending.getBuildingLevel() == 0,
              "Observation cannot complete or duplicate the declared native work order");
        });
    }

    @GameTest(template = "colony", batch = "courier_expansion_future", timeoutTicks = 240)
    public static void existingLaborAndHousingCoverThePrimaryJobWithoutSpendingOptionalReserve(final GameTestHelper test)
    {
        runWithPressure(test, scene -> {
            assertHousing(test, scene, true, "The full employed population must initially need the forecast worker");
            resizeHome(scene, 2);
            assertHousing(test, scene, false, "A real usable bed already covers the one future primary Courier");
            final var adult = addIdle(test, scene);
            assertHousing(test, scene, false, "The one idle adult can fill essential primary work despite optional reserve one");
            final var demand = labor(test, scene);
            test.assertTrue((int) property(demand, "workers") == 1 && (int) property(demand, "futureWorkers") == 1,
              "Primary hiring must keep the existing adult in future labor rather than subtracting an optional reserve: " + demand);
            setting(test, scene.colony(), "workforce.reserve", "0");
            assertHousing(test, scene, false, "Disabling the optional reserve must not change primary-job coverage");
            setting(test, scene.colony(), "workforce.reserve", "1");
            adult.setIsChild(true);
            assertHousing(test, scene, false, "An already existing child covers this one future job");
            adult.setIsChild(false);
            adult.setPaused(true);
            assertHousing(test, scene, false, "An unavailable jobless adult remains future labor rather than triggering replacement growth");
            adult.setPaused(false);
            test.assertTrue(adult.getJob() == null && scene.colony().getCitizenManager().getCurrentCitizenCount() == 6
                && scene.workers().getAssignedCitizen().equals(List.of(scene.courier())) && scene.colony().getWorkManager().getWorkOrders().isEmpty(),
              "Forecasting must not fill a nonexistent hut, take the current reserve, create residents or dispatch construction");
        });
    }

    @GameTest(template = "colony", batch = "courier_expansion_population", timeoutTicks = 240)
    public static void fundedPrimaryForecastReachesPopulationResearchAndHonorsPendingHomes(final GameTestHelper test)
    {
        runWithPressure(test, scene -> {
            final var configured = MineColonies.getConfig().getServer().maxCitizenPerColony;
            final int before = configured.get();
            try
            {
                configured.set(5);
                test.assertTrue(scene.colony().getCitizenManager().maxCitizensFromResearch() == 5,
                  "The real native population cap must be full");
                final var reason = populationDemand(test, scene);
                test.assertTrue(reason instanceof String text && text.contains("next Courier hut"),
                  "The same valid primary job must reach existing population-research demand: " + reason);
                assertHousing(test, scene, false, "A full native population cap still prevents another growth bed");
                final var held = scene.source().extractItem(0, 5, false);
                test.assertTrue(populationDemand(test, scene) == null,
                  "Research demand must disappear when the distinct route loses its uncommitted native stock");
                test.assertTrue(scene.source().insertItem(0, held, false).isEmpty(), "Could not restore the same native route funding");
                test.assertTrue(populationDemand(test, scene) instanceof String,
                  "Restored funded work must restore existing population research planning");
                test.assertTrue(configured.get() == 5 && scene.colony().getCitizenManager().getCurrentCitizenCount() == 5
                    && scene.colony().getResearchManager().getResearchTree().getResearchInProgress().isEmpty(),
                  "Observation cannot raise caps, create residents or complete/start unpaid research");
            }
            finally { configured.set(before); }
            assertHousing(test, scene, true, "Below the restored native cap the same job again needs a bed");
            final var order = WorkOrderBuilding.create(WorkOrderType.UPGRADE, scene.growth().home());
            scene.colony().getWorkManager().addWorkOrder(order, true);
            test.assertTrue(order.getTargetLevel() == 2, "The staged native housing upgrade must supply one next bed");
            assertHousing(test, scene, false, "One existing native housing project covers the one primary-worker forecast");
            test.assertTrue(scene.colony().getWorkManager().getWorkOrders().size() == 1 && scene.growth().home().getBuildingLevel() == 1,
              "Observation cannot complete or duplicate the declared paid housing commitment");
        });
    }

    /** All assertions execute synchronously; fixture-only time and saved ages are restored before native ticking resumes. */
    private static void runWithPressure(final GameTestHelper test, final Check check)
    {
        run(test, founding -> {
            final var scene = setup(test, founding);
            final var world = test.getLevel().getServer().getWorldData().overworldData();
            final long beforeTime = world.getGameTime();
            final var groundsType = Class.forName(BASE + "ColonyGrounds");
            final var grounds = method(groundsType, "get", ServerLevel.class).invoke(null, test.getLevel());
            final var read = method(groundsType, "logisticsFirstSeen", int.class);
            final var write = method(groundsType, "setLogisticsFirstSeen", int.class, Map.class);
            final var previous = read.invoke(grounds, scene.colony().getID());
            final var ages = new LinkedHashMap<String, Long>();
            for (final var token : scene.claimed()) { ages.put(token.getIdentifier().toString(), beforeTime); }
            ages.put(scene.pendingDelivery().getIdentifier().toString(), beforeTime);
            try
            {
                write.invoke(grounds, scene.colony().getID(), ages);
                world.setGameTime(beforeTime + 24001);
                final var observed = logistics(test, scene);
                test.assertTrue((int) property(observed, "couriers") == 1 && (int) property(observed, "availableCouriers") == 1
                    && (int) property(observed, "busyCouriers") == 1 && (int) property(observed, "queuedDeliveries") == 2
                    && (int) property(observed, "overdue") == 3 && !(boolean) property(observed, "requestsLimited"),
                  "Finite staged pressure must be read from actual grouped native requests, assigned crew and saved ages: " + observed);
                check.check(scene);
            }
            finally
            {
                world.setGameTime(beforeTime);
                write.invoke(grounds, scene.colony().getID(), previous);
            }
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
        final var courierHut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.east(6).south(5), "craftsmanship/storage/deliveryman", 1);
        final var universityWorkers = growth.university().getModule(WorkerBuildingModule.class);
        universityWorkers.setHiringMode(HiringMode.MANUAL);
        universityWorkers.removeCitizen(growth.fifth());
        final var workers = courierHut.getModule(BuildingModules.COURIER_WORK);
        final var links = warehouse.getModule(CourierAssignmentModule.class);
        workers.setHiringMode(HiringMode.AUTO);
        links.setHiringMode(HiringMode.AUTO);
        test.assertTrue(workers.assignCitizen(growth.fifth()) && links.assignCitizen(growth.fifth()),
          "The fifth real native adult must become the sole Courier in this level-one hut");
        growth.fifth().getCitizenSkillHandler().incrementLevel(workers.getSecondarySkill(), 5);
        final var job = (JobDeliveryman) growth.fifth().getJob();
        test.assertTrue(workers.getModuleMax() == 1 && workers.isFull() && job.getMaxParallelDeliveries() >= 2
            && !NativeMultiWorker.canFillAdditional(courierHut, workers, 1),
          "A genuinely full level-one native module must be able to group two routes but have no optional same-hut seat");
        final var source = rack(test, warehouse).getInventory();
        rack(test, founding.hall());
        rack(test, growth.university());
        test.assertTrue(source.insertItem(0, new ItemStack(Items.COBBLESTONE, 8), false).isEmpty()
            && source.insertItem(1, new ItemStack(Items.OAK_PLANKS, 3), false).isEmpty(),
          "The three native routes need exactly eleven declared real source items");
        founding.hall().createRequest(new StackList(List.of(new ItemStack(Items.COBBLESTONE)), "Courier expansion first grouped route", 3), false);
        founding.hall().createRequest(new StackList(List.of(new ItemStack(Items.OAK_PLANKS)), "Courier expansion second grouped route", 3), false);
        final var queue = warehouse.getModule(BuildingModules.WAREHOUSE_REQUEST_QUEUE).getMutableRequestList();
        test.assertTrue(queue.size() == 2, "Both native deliveries must be staged at the Warehouse before the Courier claims a group");
        test.assertTrue(job.getCurrentTask() != null && job.getTaskQueue().size() == 2 && queue.isEmpty(),
          "The native job must itself group both same-destination deliveries and remove their Warehouse ownership");
        final var claimed = List.copyOf(job.getTaskQueue());
        final var pending = growth.university().createRequest(
          new StackList(List.of(new ItemStack(Items.COBBLESTONE)), "Courier expansion distinct third route", 5), false);
        test.assertTrue(queue.size() == 1 && !claimed.contains(queue.getFirst()),
          "Only the distinct additional funded route remains unclaimed in the actual Warehouse queue");
        return new DeliveryScene(founding, growth, warehouse, courierHut, growth.fifth(), source, claimed, pending, queue.getFirst());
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

    private static IToken<?> requestThird(final DeliveryScene scene)
    {
        return scene.growth().university().createRequest(
          new StackList(List.of(new ItemStack(Items.COBBLESTONE)), "Courier expansion reopened third route", 5), false);
    }

    /** Each synchronous matrix observation has the ordinary fresh per-tick budget, not an enlarged budget. */
    private static void reviewBudget(final GameTestHelper test) throws Exception
    {
        final var type = Class.forName(BASE + "TickBudget");
        final var instance = type.getDeclaredConstructor();
        instance.setAccessible(true);
        method(type, "onServerTick", ServerTickEvent.Pre.class).invoke(instance.newInstance(),
          new ServerTickEvent.Pre(() -> true, test.getLevel().getServer()));
    }

    private static Object logistics(final GameTestHelper test, final DeliveryScene scene) throws Exception
    {
        reviewBudget(test);
        final var type = Class.forName(BASE + "ColonyLogistics");
        final var constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        return method(type, "dashboardSnapshot", IColony.class).invoke(constructor.newInstance(), scene.colony());
    }

    private static Object labor(final GameTestHelper test, final DeliveryScene scene) throws Exception
    {
        reviewBudget(test);
        return method(Class.forName(BASE + "AdaptiveDevelopment"), "laborHousing",
          IColony.class, ServerLevel.class, BlockPos.class, List.class, boolean.class)
          .invoke(null, scene.colony(), test.getLevel(), null, List.of(), false);
    }

    private static Object populationDemand(final GameTestHelper test, final DeliveryScene scene) throws Exception
    {
        reviewBudget(test);
        return method(Class.forName(BASE + "AdaptiveDevelopment"), "populationResearchDemand", IColony.class, ServerLevel.class)
          .invoke(null, scene.colony(), test.getLevel());
    }

    private static void assertHousing(final GameTestHelper test, final DeliveryScene scene, final boolean expected, final String reason) throws Exception
    {
        reviewBudget(test);
        final var observed = goals(test, scene.colony());
        final var housing = observed.stream().filter(goal -> "housing".equals(property(goal, "id"))
          && !((List<?>) property(goal, "choices")).isEmpty()).findFirst().orElse(null);
        test.assertTrue((housing != null) == expected, reason + ": " + observed);
        if (housing != null)
        {
            test.assertTrue(((String) property(housing, "observation")).contains("next Courier hut"),
              "Only the proposed native primary Courier may justify this isolated labor reason: " + housing);
        }
    }

    private static void assertUnchanged(final GameTestHelper test, final DeliveryScene scene)
    {
        test.assertTrue(scene.workers().getAssignedCitizen().equals(List.of(scene.courier()))
            && scene.links().getAssignedCitizen().equals(List.of(scene.courier()))
            && scene.job().getTaskQueue().equals(scene.claimed()) && queue(scene).equals(List.of(scene.pendingDelivery()))
            && scene.source().getStackInSlot(0).getCount() == 8 && scene.source().getStackInSlot(1).getCount() == 3
            && scene.colony().getCitizenManager().getCurrentCitizenCount() == 5 && scene.colony().getWorkManager().getWorkOrders().isEmpty(),
          "Observation must preserve native queue ownership, the full crew, eleven declared source items, population and paid construction admission");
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
        test.assertTrue(person.getEntity().isPresent() && scene.growth().home().getModule(LivingBuildingModule.class).assignCitizen(person)
            && (boolean) method(WorkforceDirector.class, "availableAdult", IColony.class, ICitizenData.class).invoke(null, scene.colony(), person),
          "This control must stage one actual housed eligible idle adult");
        return person;
    }

    private static void protect(final DeliveryScene scene, final IBuilding hut, final boolean protectedSite) throws Exception
    {
        method(Class.forName(BASE + "DashboardSiteSettings"), "setBuilding", IColony.class, BlockPos.class, ResourceLocation.class, boolean.class)
          .invoke(null, scene.colony(), hut.getID(), net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(hut.getBuildingType().getBuildingBlock()), protectedSite);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void profile(final DeliveryScene scene, final String mode, final int courierCap, final int homeCap) throws Exception
    {
        final var type = Class.forName(BASE + "GrowthProfileSettings");
        final var modeType = Class.forName(type.getName() + "$Mode");
        final var selectionType = Class.forName(type.getName() + "$Selection");
        final var overrideType = Class.forName(type.getName() + "$Override");
        final var override = overrideType.getDeclaredConstructor(int.class, int.class);
        override.setAccessible(true);
        final var options = new LinkedHashMap<ResourceLocation, Object>();
        options.put(ResourceLocation.parse("minecolonies:blockhutguardtower"), override.newInstance(0, -1));
        if (courierCap >= 0) { options.put(ResourceLocation.parse("minecolonies:blockhutdeliveryman"), override.newInstance(courierCap, -1)); }
        if (homeCap >= 0) { options.put(ResourceLocation.parse("minecolonies:blockhutcitizen"), override.newInstance(homeCap, -1)); }
        final var constructor = selectionType.getDeclaredConstructor(modeType, List.class, Map.class);
        constructor.setAccessible(true);
        final var selection = constructor.newInstance(Enum.valueOf((Class) modeType, mode), List.of(), options);
        method(type, "change", IColony.class, selectionType).invoke(null, scene.colony(), selection);
    }
}
