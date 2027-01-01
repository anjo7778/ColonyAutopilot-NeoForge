// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.MetalSmelterySupplies;
import com.backwards.colonyautopilot.NativeMetalSmelteryTeams;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.jobs.JobSmelter;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeMetalSmelteryGameTests
{
    private static final String PACK = "Caledonia";
    private static final String CREW = "cooperation.sameHutMetalSmelteryTeams";

    private static boolean needsItems(Object ai)
    {
        try {
            var method=Class.forName("com.minecolonies.core.entity.ai.workers.AbstractEntityAIBasic").getDeclaredMethod("checkIfNeedsItem");
            method.setAccessible(true);
            return (boolean)method.invoke(ai);
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
    }

    @GameTest(template = "colony", batch = "a3_metal_smeltery_live_supply", timeoutTicks = 7000)
    public static void nativeCourierFeedsSmelterAndDeliversItsPaidIngots(final GameTestHelper test)
    {
        startLiveSupply(test, false);
    }

    @GameTest(template = "colony", batch = "a3_metal_smeltery_live_supply_recovery", timeoutTicks = 12000)
    public static void pausedAssistantSupplyReturnsToWarehouseAndResumesAfterBackoff(final GameTestHelper test)
    {
        startLiveSupply(test, true);
    }

    private static void startLiveSupply(final GameTestHelper test, final boolean pauseWithCargo)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> startLiveSupply(test, pauseWithCargo));
            return;
        }
        final var level = test.getLevel();
        final var manager = IColonyManager.getInstance();
        final BlockPos center = test.absolutePos(new BlockPos(9, 4, 9));
        final var player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("07bfcf64-41f6-4290-891e-5ff424dfe9a1"), "MetalSupplyTest"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, player, "Disposable Smeltery supply", PACK);
        test.assertTrue(colony != null, "Could not initialize a native Smeltery supply colony");
        final long oldDayTime = level.getDayTime();
        boolean scheduled = false;
        try
        {
            level.setDayTime(2400);
            for (final String key : List.of("growth.enabled", "growth.lightVillage", "autoupgrade.enabled", "providence.enabled", "research.autoResearch",
              "workshops.warehouseStock", "workshops.teachRecipes", "tweaks.villageGolem"))
            {
                setting(test, colony, key, "false");
            }
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.workshops", "true");
            setting(test, colony, "cooperation.metalSmelteryAutoSupply", "true");
            setting(test, colony, "cooperation.serverTickLimitMs", "200");
            final int yardRadius = 9;
            for (final BlockPos floor : BlockPos.betweenClosed(center.offset(-yardRadius, -1, -yardRadius),
              center.offset(yardRadius, -1, yardRadius)))
            {
                level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
                // Keep idling citizens on the common work floor during the long retry window.
                // The racks, workplaces and all native travel between them remain inside the yard.
                final boolean perimeter = pauseWithCargo && (Math.abs(floor.getX() - center.getX()) == yardRadius
                  || Math.abs(floor.getZ() - center.getZ()) == yardRadius);
                final var state = (perimeter ? Blocks.STONE : Blocks.AIR).defaultBlockState();
                for (int height = 1; height <= (perimeter ? 3 : 2); height++)
                {
                    level.setBlockAndUpdate(floor.above(height), state);
                }
            }
            final var requester = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 1);
            rack(test, requester, center.north());
            final var destinationRack = requester.getItemHandlerCap();
            final var warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.west(5), "craftsmanship/storage/warehouse", 2);
            final var sourceRack = rack(test, warehouse, warehouse.getID().north()).getInventory();
            final var courierHut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.south(5), "craftsmanship/storage/deliveryman", 3);
            final var couriers = courierHut.getModule(BuildingModules.COURIER_WORK);
            couriers.setHiringMode(HiringMode.MANUAL);
            final var courier = spawn(test, colony, warehouse.getID().south());
            test.assertTrue(couriers.assignCitizen(courier) && courier.getJob() instanceof JobDeliveryman
              && warehouse.getModule(CourierAssignmentModule.class).assignCitizen(courier), "Could not assign a real Courier to the native Warehouse");
            final BlockPos anchor = center.east(5);
            final var smeltery = (BuildingSmeltery) hut(test, colony, ModBlocks.blockHutSmeltery, anchor, "craftsmanship/metallurgy/smeltery", 3);
            rack(test, smeltery, anchor.north());
            final var workRack = smeltery.getItemHandlerCap();
            final var workers = smeltery.getModule(BuildingModules.SMELTER_WORK);
            workers.setHiringMode(HiringMode.MANUAL);
            final var furnaces = smeltery.getModule(BuildingModules.FURNACE);
            final var primaryFurnace = furnace(test, furnaces, anchor.west());
            final var helperFurnace = furnace(test, furnaces, anchor.east());
            unlock(colony);
            setting(test, colony, CREW, "true");
            final var primary = worker(test, colony, workers, anchor.west().south());
            primary.setPaused(true);
            final var helper = spawn(test, colony, center.south(2));
            test.assertTrue(workers.assignCitizen(helper) && helper.getJob() instanceof JobSmelter, "Could not assign the live native Smeltery assistant");
            final var fuel = smeltery.getModule(BuildingModules.ITEMLIST_FUEL);
            final var coal = new ItemStorage(new ItemStack(Items.COAL));
            if (!fuel.isItemInList(coal)) { fuel.addItem(coal); }
            test.assertTrue(sourceRack.insertItem(0, new ItemStack(Items.RAW_IRON, 2), false).isEmpty()
              && sourceRack.insertItem(1, new ItemStack(Items.COAL), false).isEmpty(), "Could not stock the exact Warehouse ingredient and fuel");
            final var demand = requester.createRequest(new Stack(new ItemStack(Items.IRON_INGOT, 2), 2, 2), false);
            test.assertTrue(demand != null && count(helper.getInventory(), Items.RAW_IRON) == 0,
              "The Smeltery supply scenario requires an exact native order and an empty assistant inventory");
            final var scene = new LiveSupply(colony, player, helper, courier, warehouse.getItemHandlerCap(), destinationRack, workRack, primaryFurnace,
              helperFurnace, furnaces, oldDayTime, level.getGameTime(), new AtomicReference<>(),
              pauseWithCargo ? new AtomicReference<>(new Recovery(null, 0)) : null);
            scheduled = true;
            watchSupply(test, scene, false);
        }
        finally
        {
            if (!scheduled) { finishSupply(test, colony, oldDayTime); }
        }
    }

    private record LiveSupply(IColony colony, ServerPlayer observer, ICitizenData helper, ICitizenData courier, IItemHandler warehouse,
                              IItemHandler destination, IItemHandler workRack, FurnaceBlockEntity primaryFurnace,
                              FurnaceBlockEntity helperFurnace, FurnaceUserModule module, long oldDayTime, long startedAt,
                              AtomicReference<String> last, AtomicReference<Recovery> recovery) {}

    private record Recovery(UUID abandoned, long retryAt) {}

    private static void watchSupply(final GameTestHelper test, final LiveSupply scene, final boolean seenTicket)
    {
        boolean pending = false;
        try
        {
            final var level = test.getLevel();
            scene.colony().getPackageManager().getCloseSubscribers().add(scene.observer());
            final var ticket = ((MetalSmelterySupplies.SavedFeed) scene.module()).colonyautopilot$metalFeed();
            final String state = traceSupply(scene, ticket);
            if (NativeMetalSmelteryTeams.hasPaidOutput((BuildingSmeltery)scene.helper().getWorkBuilding(),scene.helper()))
            {
                try
                {
                    final var wait = com.minecolonies.core.entity.ai.workers.AbstractEntityAIBasic.class.getDeclaredMethod("waitForRequests");
                    wait.setAccessible(true);
                    test.assertTrue(wait.invoke(((JobSmelter)scene.helper().getJob()).getWorkerAI())
                      == com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.START_WORKING,
                      "The native request-wait handler must release an assistant's finished paid furnace batch");
                }
                catch (ReflectiveOperationException exception) { throw new IllegalStateException(exception); }
            }
            if (!state.equals(scene.last().getAndSet(state)))
            {
                LogUtils.getLogger().info("[SMELTERY SUPPLY FIXTURE] tick {} {}", level.getGameTime() - scene.startedAt(), state);
            }
            if (!seenTicket && ticket != null && ticket.request() != null)
            {
                checkReloadedMetalSupply(test, scene.module(), ticket);
            }
            if (scene.recovery() != null) { observeRecovery(test, scene, ticket); }
            if (count(scene.destination(), Items.IRON_INGOT) == 2)
            {
                test.assertTrue(seenTicket && scene.primaryFurnace().isEmpty() && scene.helperFurnace().getItem(2).isEmpty()
                  && count(scene.warehouse(), Items.RAW_IRON) == 0 && count(scene.warehouse(), Items.COAL) == 0
                  && count(scene.workRack(), Items.RAW_IRON) == 0 && count(scene.workRack(), Items.COAL) == 0
                  && count(scene.helper().getInventory(), Items.IRON_INGOT) == 0 && count(scene.warehouse(), Items.IRON_INGOT) == 0,
                  "Native metal delivery did not conserve the exact Warehouse supplies and furnace output");
                test.assertTrue(scene.recovery() == null || scene.recovery().get().retryAt() > 0,
                  "The recovery scene skipped the native Warehouse return and saved retry window");
                test.succeed();
                return;
            }
            // The cancellation case includes a real cargo return plus the saved
            // 2400-tick backoff. Give delivery its own bounded window after that
            // deadline, rather than failing while the required backoff is active.
            final long deadline = scene.recovery()!=null && scene.recovery().get().retryAt()>0
              ? Math.max(6650,Math.min(11000,scene.recovery().get().retryAt()-scene.startedAt()+3000)) : 6650;
            test.assertTrue(level.getGameTime() - scene.startedAt() < deadline, "Automatic metal supply stalled: " + state
              + ", helper=" + scene.helper().getEntity().map(entity -> entity.blockPosition()).orElse(null)
              + ", courier=" + scene.courier().getEntity().map(entity -> entity.blockPosition()).orElse(null));
            test.runAfterDelay(10, () -> watchSupply(test, scene, seenTicket || ticket != null && ticket.request() != null));
            pending = true;
        }
        finally
        {
            if (!pending) { finishSupply(test, scene.colony(), scene.oldDayTime()); }
        }
    }

    private static String traceSupply(final LiveSupply scene, final MetalSmelterySupplies.Feed ticket)
    {
        final var task = ((JobDeliveryman) scene.courier().getJob()).getCurrentTask();
        final var route = task != null && task.getRequest() instanceof Delivery delivery
          ? delivery.getStack() + " to " + delivery.getTarget().getInDimensionLocation().toShortString()
            + " parent " + (task.hasParent() ? task.getParent().getIdentifier() : "none") : "none";
        return "ticket=" + ticket + ", courier route=" + route + ", Warehouse=" + inventoryState(scene.warehouse())
          + ", helper=" + inventoryState(scene.helper().getInventory()) + ", Courier=" + inventoryState(scene.courier().getInventory())
          + ", work rack=" + inventoryState(scene.workRack()) + ", destination=" + inventoryState(scene.destination())
          + ", courier state=" + (((JobDeliveryman)scene.courier().getJob()).getWorkerAI()==null?"none":((JobDeliveryman)scene.courier().getJob()).getWorkerAI().getState())
          + ", courier asleep=" + scene.courier().isAsleep() + ", courier saturation=" + (int)scene.courier().getSaturation()
          + ", courier position=" + scene.courier().getEntity().map(entity -> entity.blockPosition().toShortString()).orElse("absent")
          + ", courier path done=" + scene.courier().getEntity().map(entity -> entity.getNavigation().isDone()).orElse(true)
          + ", helper state=" + (((JobSmelter)scene.helper().getJob()).getWorkerAI()==null?"none":((JobSmelter)scene.helper().getJob()).getWorkerAI().getState())
          + ", asleep=" + scene.helper().isAsleep() + ", saturation=" + (int)scene.helper().getSaturation()
          + ", paid output eligible=" + NativeMetalSmelteryTeams.hasPaidOutput((BuildingSmeltery)scene.helper().getWorkBuilding(),scene.helper())
          + ", native needs items=" + (((JobSmelter)scene.helper().getJob()).getWorkerAI()==null?"no AI":needsItems(((JobSmelter)scene.helper().getJob()).getWorkerAI()))
          + ", station=" + ((NativeMetalSmelteryTeams.SavedStation)scene.module()).colonyautopilot$metalStation()
          + ", furnace=" + scene.helperFurnace().getItem(0) + "/" + scene.helperFurnace().getItem(1) + "/" + scene.helperFurnace().getItem(2);
    }

    private static void observeRecovery(final GameTestHelper test, final LiveSupply scene, final MetalSmelterySupplies.Feed ticket)
    {
        final Recovery recovery = scene.recovery().get();
        if (recovery.abandoned() == null)
        {
            if (ticket != null && ticket.request() != null && ticket.item() == Items.RAW_IRON
                  && count(scene.courier().getInventory(), Items.RAW_IRON) == 2)
            {
                scene.helper().setPaused(true);
                scene.recovery().set(new Recovery(ticket.request(), 0));
            }
            return;
        }
        if (recovery.retryAt() == 0)
        {
            if (ticket != null && ticket.retryDelay() && count(scene.warehouse(), Items.RAW_IRON) == 2)
            {
                test.assertTrue(ticket.request() == null && !hasOpenRequest(scene.colony(), recovery.abandoned())
                  && count(scene.courier().getInventory(), Items.RAW_IRON) == 0 && count(scene.workRack(), Items.RAW_IRON) == 0
                  && count(scene.helper().getInventory(), Items.RAW_IRON) == 0, "The expired request lost or duplicated actual Courier cargo");
                checkReloadedMetalSupply(test, scene.module(), ticket);
                scene.helper().setPaused(false);
                scene.recovery().set(new Recovery(recovery.abandoned(), ticket.until()));
            }
            return;
        }
        if (test.getLevel().getGameTime() < recovery.retryAt())
        {
            test.assertTrue(ticket != null && ticket.retryDelay() && ticket.request() == null && count(scene.warehouse(), Items.RAW_IRON) == 2,
              "A reachable assistant reopened or depleted an expired request before the saved retry window");
        }
    }

    private static boolean hasOpenRequest(final IColony colony, final UUID token)
    {
        try
        {
            final var request = colony.getRequestManager().getRequestForToken(new com.minecolonies.api.colony.requestsystem.token.StandardToken(token));
            return request != null && request.getState().ordinal() < com.minecolonies.api.colony.requestsystem.request.RequestState.RESOLVED.ordinal();
        }
        catch (final IllegalArgumentException missing) { return false; }
    }

    private static void checkReloadedMetalSupply(final GameTestHelper test, final FurnaceUserModule module,
      final MetalSmelterySupplies.Feed ticket)
    {
        final var serialized = new CompoundTag();
        module.serializeNBT(test.getLevel().registryAccess(), serialized);
        final var restored = new FurnaceUserModule();
        restored.deserializeNBT(test.getLevel().registryAccess(), serialized);
        test.assertTrue(ticket.equals(((MetalSmelterySupplies.SavedFeed) restored).colonyautopilot$metalFeed()),
          "The assistant supply ledger lost its exact native ownership or retry delay on reload");
    }

    private static String inventoryState(final IItemHandler inventory)
    {
        return count(inventory, Items.RAW_IRON) + "/" + count(inventory, Items.COAL) + "/" + count(inventory, Items.IRON_INGOT);
    }

    private static void finishSupply(final GameTestHelper test, final IColony colony, final long oldDayTime)
    {
        final var level = test.getLevel();
        IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
        level.setDayTime(oldDayTime);
    }

    private static TileEntityRack rack(final GameTestHelper test, final IBuilding building, final BlockPos pos)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos, ModBlocks.blockRack.defaultBlockState());
        building.registerBlockPosition(level.getBlockState(pos), pos, level);
        return (TileEntityRack) level.getBlockEntity(pos);
    }

    @GameTest(template = "colony", batch = "a3_shared_metal_smeltery", timeoutTicks = 1000)
    public static void metalHelperUsesSeparateNativeFurnaceAndConservesPaidBatch(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> metalHelperUsesSeparateNativeFurnaceAndConservesPaidBatch(test));
            return;
        }
        final var level = test.getLevel();
        final var manager = IColonyManager.getInstance();
        final var center = test.absolutePos(new BlockPos(3, 1, 3));
        final var player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("4586aa8b-cb34-4f13-8ae5-7fffbec4ec5f"), "MetalCrewTest"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, player, "Disposable metal Smeltery crew", PACK);
        test.assertTrue(colony != null, "Could not initialize the native metal Smeltery test colony");
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.workshops", "true");
            setting(test, colony, "cooperation.serverTickLimitMs", "200");
            final var requester = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 1);
            final var anchor = center.east(5);
            final var smeltery = (BuildingSmeltery) hut(test, colony, ModBlocks.blockHutSmeltery, anchor, "craftsmanship/metallurgy/smeltery", 3);
            final var workers = smeltery.getModule(BuildingModules.SMELTER_WORK);
            workers.setHiringMode(HiringMode.MANUAL);
            final var furnaces = smeltery.getModule(BuildingModules.FURNACE);
            final var primaryPos = anchor.west();
            final var helperPos = anchor.east();
            final var primaryFurnace = furnace(test, furnaces, primaryPos);
            test.assertTrue(workers.getModuleMax() == 1, "A regular Smeltery acquired extra capacity without opt-in");
            setting(test, colony, CREW, "true");
            final var helperFurnace = furnace(test, furnaces, helperPos);
            test.assertTrue(workers.getModuleMax() == 1, "Locked native Smeltery progression was bypassed");
            unlock(colony);
            furnaces.removeFromFurnaces(helperPos);
            test.assertTrue(workers.getModuleMax() == 1, "One native furnace permitted a second independent worker");
            furnaces.onBlockPlacedInBuilding(Blocks.FURNACE.defaultBlockState(), helperPos, level);
            test.assertTrue(workers.getModuleMax() == 2, "Two owned native furnaces should support the opted-in unlocked crew");
            final var primary = worker(test, colony, workers, primaryPos.south());
            final var helper = worker(test, colony, workers, helperPos.south());
            final var fuel = smeltery.getModule(BuildingModules.ITEMLIST_FUEL);
            final var coal = new ItemStorage(new ItemStack(Items.COAL));
            if (!fuel.isItemInList(coal)) { fuel.addItem(coal); }
            final var job = (JobSmelter) helper.getJob();
            job.createAI();
            final var ai = job.getWorkerAI();
            helper.getInventory().setStackInSlot(0, new ItemStack(Items.RAW_IRON, 3));
            helper.getInventory().setStackInSlot(1, new ItemStack(Items.COAL));
            ai.startWorking();
            test.assertTrue(helperFurnace.isEmpty() && helper.getInventory().getStackInSlot(0).getCount() == 3,
              "The helper spent input before any real demand");
            final var demand = requester.createRequest(new Stack(new ItemStack(Items.IRON_INGOT, 2), 2, 2), false);
            test.assertTrue(colony.getRequestManager().getRequestForToken(demand) != null, "No ordinary MineColonies request was created");
            ai.startWorking();
            test.assertTrue(helperFurnace.getItem(0).is(Items.RAW_IRON) && helperFurnace.getItem(0).getCount() == 2
              && helperFurnace.getItem(1).is(Items.COAL) && helper.getInventory().getStackInSlot(0).getCount() == 1
              && helper.getInventory().getStackInSlot(1).isEmpty() && primaryFurnace.isEmpty(),
              "The exact request did not move two personally held raw iron and real fuel exclusively to the dedicated furnace");
            test.assertTrue(NativeMetalSmelteryTeams.nativeFurnaces(smeltery, primary, furnaces.getFurnaces()).equals(List.of(primaryPos))
              && !NativeMetalSmelteryTeams.nativeMayUse(smeltery, primary, helperPos), "The primary could mutate or accelerate the helper furnace");
            final var saved = new CompoundTag();
            furnaces.serializeNBT(level.registryAccess(), saved);
            final var restored = new FurnaceUserModule();
            restored.deserializeNBT(level.registryAccess(), saved);
            final var station = ((NativeMetalSmelteryTeams.SavedStation) restored).colonyautopilot$metalStation();
            test.assertTrue(station != null && station.paid() && station.quantity() == 2 && station.worker().equals(helper.getUUID())
              && station.furnace().equals(helperPos), "The native building module did not restore a paid furnace and its owner");
            setting(test, colony, CREW, "false");
            test.assertTrue(workers.getModuleMax() == 1 && workers.getAssignedCitizen().size() == 2
              && !NativeMetalSmelteryTeams.nativeMayUse(smeltery, primary, helperPos), "Opt-out abandoned active paid stock or unseated its owner");
            // This fixture invokes the worker methods directly. Let the furnaces tick without a concurrent pickup.
            primary.setPaused(true);
            helper.setPaused(true);
            primary.getEntity().orElseThrow().setNoAi(true);
            helper.getEntity().orElseThrow().setNoAi(true);
            final var furnaceChunk = new net.minecraft.world.level.ChunkPos(helperPos);
            final boolean ownTicket = !level.getForcedChunks().contains(furnaceChunk.toLong());
            if (ownTicket) { level.setChunkForced(furnaceChunk.x, furnaceChunk.z, true); }
            test.runAfterDelay(600, () -> {
                try
                {
                    test.assertTrue(helperFurnace.getItem(0).isEmpty() && helperFurnace.getItem(2).is(Items.IRON_INGOT)
                      && helperFurnace.getItem(2).getCount() == 2 && primaryFurnace.isEmpty(),
                      "Real world furnace ticks failed to turn two paid inputs into exactly two ingots. Helper input="
                        + helperFurnace.getItem(0) + ", fuel=" + helperFurnace.getItem(1) + ", output=" + helperFurnace.getItem(2));
                    helper.setPaused(false);
                    smeltery.createRequest(helper,new Stack(new ItemStack(Items.EMERALD),1,1),false);
                    test.assertTrue(smeltery.hasOpenSyncRequest(helper),"The fixture needs a real blocking request alongside finished paid output");
                    test.assertTrue(!needsItems(ai),"A blocking supply request must not strand the helper's completed paid furnace batch");
                    try {
                        var basic=Class.forName("com.minecolonies.core.entity.ai.workers.AbstractEntityAIBasic");
                        var cleanup=basic.getDeclaredMethod("cleanAsync");cleanup.setAccessible(true);
                        var pickup=basic.getDeclaredMethod("getNeededItem");pickup.setAccessible(true);
                        test.assertTrue(!(boolean)cleanup.invoke(ai),"Finished paid output must defer the independent completed-request pickup transition");
                        test.assertTrue(pickup.invoke(ai)==AIWorkerState.START_WORKING,"An assistant already waiting for items must resume its paid output collection");
                        test.assertTrue(smeltery.hasOpenSyncRequest(helper),"Deferring pickup must preserve the unrelated native supply request");
                    } catch(ReflectiveOperationException failure){throw new IllegalStateException(failure);}
                    final var citizenEntity = helper.getEntity().orElseThrow();
                    final var returnTo = helperPos.south();
                    citizenEntity.setPos(returnTo.getX() + 0.5, returnTo.getY(), returnTo.getZ() + 0.5);
                    final var target = NativeMetalSmelteryTeams.worksite(smeltery, helper, stack -> true);
                    final var inventory = helper.getInventory();
                    final var before = new ArrayList<ItemStack>();
                    for (int slot = 0; slot < inventory.getSlots(); slot++)
                    {
                        before.add(inventory.getStackInSlot(slot).copy());
                        inventory.setStackInSlot(slot, new ItemStack(Items.COBBLESTONE, 64));
                    }
                    test.assertTrue(ai.startWorking() == AIWorkerState.INVENTORY_FULL && helperFurnace.getItem(2).getCount() == 2,
                      "A full worker inventory failed to return to the native dump state with paid output protected");
                    for (int slot = 0; slot < before.size(); slot++)
                    {
                        inventory.setStackInSlot(slot, before.get(slot));
                    }
                    final var state = ai.startWorking();
                    test.assertTrue(helperFurnace.getItem(2).isEmpty() && countIngots(helper) == 2,
                      "The native Smelter did not collect the paid output during opt-out. target=" + target + ", state=" + state
                        + ", worker=" + citizenEntity.blockPosition() + ", alive=" + citizenEntity.isAlive() + ", saturation="
                        + helper.getSaturation() + ", paused=" + helper.isPaused() + ", furnace=" + helperFurnace.getItem(2)
                        + ", inventory=" + countIngots(helper) + ", station=" + ((NativeMetalSmelteryTeams.SavedStation) furnaces)
                        .colonyautopilot$metalStation());
                    ai.startWorking();
                    test.assertTrue(NativeMetalSmelteryTeams.nativeMayUse(smeltery, primary, helperPos),
                      "The primary did not regain the furnace after the opted-out helper collected the paid output");
                    test.assertTrue(needsItems(ai),"Ordinary native supply waiting must resume after the paid batch is collected");
                    test.succeed();
                }
                finally
                {
                    manager.deleteColonyByWorld(colony.getID(), false, level);
                    if (ownTicket) { level.setChunkForced(furnaceChunk.x, furnaceChunk.z, false); }
                }
            });
        }
        catch (final RuntimeException | Error failure)
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
            throw failure;
        }
    }

    private static int countIngots(final ICitizenData citizen)
    {
        return count(citizen.getInventory(), Items.IRON_INGOT);
    }

    private static int count(final IItemHandler inventory, final Item item)
    {
        int count = 0;
        for (int slot = 0; slot < inventory.getSlots(); slot++)
        {
            final var stack = inventory.getStackInSlot(slot);
            if (stack.is(item)) { count += stack.getCount(); }
        }
        return count;
    }

    private static void unlock(final IColony colony)
    {
        final var hot = IGlobalResearchTree.getInstance().getResearch(ResourceLocation.parse("minecolonies:technology"),
          ResourceLocation.parse("minecolonies:technology/hot"));
        final var gate = colony.getResearchManager().getResearchEffectIdFrom(ModBlocks.blockHutSmeltery);
        hot.getEffects().stream().filter(effect -> effect.getId().equals(gate)).forEach(colony.getResearchManager().getResearchEffects()::applyEffect);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block marker, final BlockPos pos,
      final String scheme, final int tier)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, marker.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(scheme + tier + ".blueprint");
        tile.setSchematicCorners(pos.offset(-2, -1, -2), pos.offset(2, 3, 2));
        final var hut = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(hut != null, "Could not register the native hut " + scheme);
        hut.setBuildingLevel(tier);
        hut.onUpgradeComplete(null, tier);
        return hut;
    }

    private static FurnaceBlockEntity furnace(final GameTestHelper test, final FurnaceUserModule module, final BlockPos pos)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos, Blocks.FURNACE.defaultBlockState());
        module.onBlockPlacedInBuilding(Blocks.FURNACE.defaultBlockState(), pos, level);
        return (FurnaceBlockEntity) level.getBlockEntity(pos);
    }

    private static ICitizenData worker(final GameTestHelper test, final IColony colony, final WorkerBuildingModule workers, final BlockPos pos)
    {
        final var citizen = spawn(test, colony, pos);
        test.assertTrue(workers.assignCitizen(citizen) && citizen.getJob() instanceof JobSmelter,
          "Could not employ a native Smelter");
        citizen.getEntity().orElseThrow().setNoAi(true);
        return citizen;
    }

    private static ICitizenData spawn(final GameTestHelper test, final IColony colony, final BlockPos pos)
    {
        final var level = test.getLevel();
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        citizen.setIsChild(false);
        citizen.setSaturation(20);
        var candidates=List.of(pos,pos.north(),pos.south(),pos.east(),pos.west());
        for(var candidate:candidates){
            if(candidate.equals(pos) || level.isEmptyBlock(candidate) && level.isEmptyBlock(candidate.above())){
                level.setBlockAndUpdate(candidate.below(), Blocks.STONE.defaultBlockState());
            }
        }
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.above(), Blocks.AIR.defaultBlockState());
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, candidates, true);
        test.assertTrue(citizen.getEntity().isPresent(), "Could not spawn a native worker");
        return citizen;
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }
}
