// GPL-3.0. Actual finite harvest setup, then an untouched native meal/reset/return.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.blocks.BlockScarecrow;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import com.minecolonies.core.entity.ai.workers.CitizenAI;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkFarmer;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * A focused declared mid-field history, not a whole farming scenario. Native
 * harvesting earns the actual crop, didWork and action count during setup.
 * skippedState=3 is the explicit observed prior-scan condition. After the
 * original controller selects its actual EATING task, no fixture writes an AI,
 * position, field, item, saturation, clock, request or receipt again.
 *
 * The positive references native APIs only, so identical compiled fixture bytes
 * can run against the earlier runtime that lacks the completion repair.
 */
@GameTestHolder("colonyautopilot_farmer_resume")
@PrefixGameTestTemplate(false)
public final class NativeFarmerResumeGameTest
{
    private static final Map<EntityAIWorkFarmer, Scene> ACTIVE = new IdentityHashMap<>();

    @GameTest(template = "colony", batch = "farmer_resumed_scan_physical", timeoutTicks = 12000)
    public static void interruptedHarvestResumesItsRealScanAndReturnsEarnedSurplus(GameTestHelper test)
    {
        observeDelivery(test, 0);
    }

    @GameTest(template = "colony", batch = "farmer_delivery_1", timeoutTicks = 12000)
    public static void independentDelivery1(GameTestHelper test) { observeDelivery(test, 10); }

    @GameTest(template = "colony", batch = "farmer_delivery_2", timeoutTicks = 12000)
    public static void independentDelivery2(GameTestHelper test) { observeDelivery(test, 11); }

    @GameTest(template = "colony", batch = "farmer_delivery_3", timeoutTicks = 12000)
    public static void independentDelivery3(GameTestHelper test) { observeDelivery(test, 12); }

    @GameTest(template = "colony", batch = "farmer_delivery_4", timeoutTicks = 12000)
    public static void independentDelivery4(GameTestHelper test) { observeDelivery(test, 13); }

    @GameTest(template = "colony", batch = "farmer_delivery_5", timeoutTicks = 12000)
    public static void independentDelivery5(GameTestHelper test) { observeDelivery(test, 14); }

    @GameTest(template = "colony", batch = "farmer_courier_break", timeoutTicks = 12000)
    public static void courierKeepsItsBreakAndFinishesTheHarvest(GameTestHelper test) { observeDelivery(test, 15); }

    @GameTest(template = "colony", batch = "farmer_harvest_break", timeoutTicks = 12000)
    public static void farmerKeepsItsBreakAndFinishesTheHarvest(GameTestHelper test) { observeDelivery(test, 16); }

    @GameTest(template = "colony", batch = "farmer_hungry_priority", timeoutTicks = 12000)
    public static void hungrySettlementScoresOnlyRealSurplus(GameTestHelper test) { observeDelivery(test, 17); }

    private static void observeDelivery(GameTestHelper test, int index)
    {
        open(test, index, s -> {
            try {
                if (index == 17) {
                    s.checkPriority = true;
                    s.courier.setSaturation(5.9);
                }
                if (index == 15 || index == 16) {
                    s.onBreak = index == 15 ? s.courier : s.person;
                    final var leisure = com.minecolonies.core.colony.CitizenData.class.getDeclaredField("leisureTime");
                    leisure.setAccessible(true);
                    leisure.setInt(s.onBreak, 3600);
                }
                release(s);
            } catch (Throwable error) { throw failure(error); }
        });
    }

    static final class Scene
    {
        final GameTestHelper test; final ServerLevel level; final Colony colony; final FakePlayer owner;
        BuildingFarmer farm; IBuilding warehouse; TileEntityRack rack, source; FarmField field; BlockPos crop;
        ICitizenData person, courier, onBreak; EntityCitizen actor, carrier; JobFarmer job; JobDeliveryman courierJob;
        EntityAIWorkFarmer work; CitizenAI controller;
        int setupTicks, setupLeisureTicks, ticks, earnedPotatoes, earnedPoison, mealDebits, previousBread;
        int prepareCalls, exhaustedScans, nativeDumpWants, trueDumpWants, idleCalls, finalIdleTrue;
        long releasedTick, previousTick, previousDay, mealTick = -1, exhaustedTick = -1, dumpTick = -1, depositTick = -1;
        double previousFood, walked, courierWalked, initialXP;
        Vec3 previousPosition, previousCourierPosition;
        boolean released, workReset, dumping, deposited, pickupCargo, delivered;
        int harvestSelections;
        String observationFailure;
        BlockPos lastHarvestOffset;
        boolean checkPriority, observedPriority, checkedCargo;
        IToken<?> pickup; IRequest<?> pickupRequest;
        Scene(GameTestHelper test, Colony colony, FakePlayer owner)
        { this.test = test; level = test.getLevel(); this.colony = colony; this.owner = owner; }
    }

    static void open(GameTestHelper test, int index, Consumer<Scene> ready)
    {
        final var center = test.absolutePos(new BlockPos(930000 + index * 512, 80, 930000));
        NativeFixtureReady.run(test, center, () -> {
            try { setup(test, center, ready); } catch (Throwable error) { throw failure(error); }
        });
    }

    private static void setup(GameTestHelper test, BlockPos center, Consumer<Scene> ready) throws Exception
    {
        final var level = test.getLevel();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "FarmerResume"));
        owner.setPos(Vec3.atBottomCenterOf(center)); owner.setInvulnerable(true); level.addNewPlayer(owner);
        final var colony = (Colony) IColonyManager.getInstance().createColony(level, center, owner, "Native resumed Farmer return", "Caledonia");
        test.assertTrue(colony != null, "The isolated native Farmer colony must register");
        final var s = new Scene(test, colony, owner);
        final boolean daylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        final int random = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
        final var closed = new AtomicBoolean();
        final Runnable close = () -> {
            if (!closed.compareAndSet(false, true)) return;
            if (s.work != null) ACTIVE.remove(s.work);
            try { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level); }
            finally {
                owner.discard();
                level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(daylight, level.getServer());
                level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(random, level.getServer());
            }
        };
        test.testInfo.addListener(new GameTestListener() {
            @Override public void testStructureLoaded(GameTestInfo info) {}
            @Override public void testPassed(GameTestInfo info, GameTestRunner runner) { close.run(); }
            @Override public void testFailed(GameTestInfo info, GameTestRunner runner) { close.run(); }
            @Override public void testAddedForRerun(GameTestInfo a, GameTestInfo b, GameTestRunner runner) { close.run(); }
        });
        try
        {
            NativeCoordinatedSiteGameTests.prepareGround(test, colony, center);
            for (final var at : BlockPos.betweenClosed(center.offset(-30, 0, -30), center.offset(30, 5, 30)))
                level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(true, level.getServer()); level.setDayTime(2400);
            // One declared mature crop supplies the only new raw stock. Prevent
            // unrelated random crop growth, while ordinary time keeps advancing.
            level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(0, level.getServer());
            for (final var key : List.of("growth.expansion", "autoupgrade.enabled", "providence.enabled", "providence.restaurantMenus",
              "research.autoResearch", "workshops.warehouseStock", "workshops.teachRecipes", "cooperation.enabled", "workforce.enabled",
              "planning.earlyUniversity", "planning.hutProcurement", "planning.emergencyManagement", "strategy.enabled", "housing.enabled")) setting(s, key, "false");
            for (final var key : List.of("growth.enabled", "growth.needsDriven", "planning.realisticProgression", "production.enabled", "strategy.allowSpending")) setting(s, key, "true");
            setting(s, "strategy.mode", "auto");
            for (final var key : List.of("strategy.allowPlacement", "strategy.allowUpgrades", "strategy.allowHousing", "strategy.allowEmployment")) setting(s, key, "false");
            hut(test, colony, ModBlocks.blockHutTownHall, center.north(26), "fundamentals/townhall");
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN); if (moveIn.getValue()) moveIn.trigger();
            s.warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.north(12), "craftsmanship/storage/warehouse");
            s.source = rack(test, s.warehouse);
            s.farm = (BuildingFarmer) hut(test, colony, ModBlocks.blockHutFarmer, center.west(12), "agriculture/horticulture/farmer");
            s.rack = rack(test, s.farm);
            final var courierHut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.south(12), "craftsmanship/storage/deliveryman");
            final var fieldPos = center.east(16);
            s.person = staff(test, colony, s.farm, fieldPos.south());
            s.courier = staff(test, colony, courierHut, courierHut.getID().north());
            s.actor = (EntityCitizen) s.person.getEntity().orElseThrow(); s.carrier = (EntityCitizen) s.courier.getEntity().orElseThrow();
            test.assertTrue(s.warehouse.getModule(CourierAssignmentModule.class).assignCitizen(s.courier), "The original Courier must own its actual Warehouse route");
            for (final var soil : BlockPos.betweenClosed(fieldPos.offset(-1, -1, -1), fieldPos.offset(1, -1, 1)))
                level.setBlockAndUpdate(soil, Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
            level.setBlockAndUpdate(fieldPos.below(), Blocks.DIRT.defaultBlockState());
            final var marker = ModBlocks.blockScarecrow.defaultBlockState(); level.setBlockAndUpdate(fieldPos, marker);
            level.setBlockAndUpdate(fieldPos.above(), marker.setValue(BlockScarecrow.HALF, DoubleBlockHalf.UPPER));
            s.field = FarmField.create(fieldPos, level);
            for (final var direction : Direction.Plane.HORIZONTAL) s.field.setRadius(direction, 1);
            s.field.setSeed(new ItemStack(Items.POTATO)); s.field.setFieldStage(FarmField.Stage.PLANTED);
            colony.getServerBuildingManager().addBuildingExtension(s.field);
            test.assertTrue(s.farm.getModule(BuildingModules.FARMER_FIELDS).assignExtension(s.field), "The actual automatic native Farm must own the registered field");
            // Native spiral cell0 is (1,0,1). No other mature crop exists.
            s.crop = fieldPos.offset(1, 0, 1);
            level.setBlockAndUpdate(s.crop, ((CropBlock) Blocks.POTATOES).getStateForAge(7));
            colony.getPackageManager().getCloseSubscribers().add(owner);
            NativeCookHungryContinuationGameTest.afterController(test, s.actor, controller ->
              NativeCookHungryContinuationGameTest.afterController(test, s.carrier, ignored -> {
                  try { s.controller = controller; beginHarvest(s, ready); }
                  catch (Throwable error) { close.run(); throw failure(error); }
              }));
        }
        catch (Throwable error) { close.run(); throw failure(error); }
    }

    private static void beginHarvest(Scene s, Consumer<Scene> ready) throws Exception
    {
        s.job = (JobFarmer) s.person.getJob(); s.work = (EntityAIWorkFarmer) s.job.getWorkerAI();
        s.courierJob = (JobDeliveryman) s.courier.getJob();
        s.test.assertTrue(s.work != null && NativeCookHungryContinuationGameTest.controllerOwns(s.controller, s.actor), "Use the original native Farmer work AI and exact original citizen controller");
        stock(s.test, s.person.getInventory(), new ItemStack(Items.POTATO, 64));
        stock(s.test, s.person.getInventory(), new ItemStack(Items.STONE_HOE));
        stock(s.test, s.rack.getInventory(), new ItemStack(Items.POTATO, 64));
        s.test.assertTrue(total(s, Items.POTATO) == 128 && count(s.source.getInventory(), Items.POTATO) == 0,
          "Declare exactly the two unchanged64 seed reserves and one finite mature crop before native harvesting");
        final var fields = s.farm.getModule(BuildingModules.FARMER_FIELDS);
        s.test.assertTrue(fields.getBuildingExtensionToWorkOn() == s.field, "The native field selector must select the original declared field");
        field("skippedState").setInt(s.work, 3);
        s.test.assertTrue(!pending(s) && !field("didWork").getBoolean(s.work) && s.job.getActionsDone() == 0,
          "Only prior skippedState3 is declared; no pending return, crop action or didWork witness is fabricated");
        s.person.setPaused(false); s.person.setJustAte(true); s.person.setSaturation(35);
        s.courier.setPaused(true); s.courier.setJustAte(true);
        s.actor.setNoAi(false); s.carrier.setNoAi(false);
        ACTIVE.put(s.work, s); s.initialXP = s.person.getCitizenSkillHandler().getTotalXP();
        final var chosen = (IState) method(CitizenAI.class, "decideAiTask").invoke(s.controller);
        if (chosen == CitizenAIState.WORK)
            s.test.assertTrue(s.actor.getCitizenAI().checkTransition(new AITarget<IState>(s.actor.getCitizenAI().getState(), chosen, 0)),
              "Stage only the work task actually chosen by the original native controller during setup");
        else s.test.assertTrue(chosen == null && (s.actor.getCitizenAI().getState() == CitizenAIState.WORK || s.actor.getCitizenAI().getState() == CitizenAIState.WORKING),
          "The existing native controller must already be executing its selected work task");
        s.test.runAfterDelay(1, () -> awaitHarvest(s, ready));
    }

    private static void awaitHarvest(Scene s, Consumer<Scene> ready)
    {
        try
        {
            checkObservation(s);
            s.setupTicks++; s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
            // The short guard fixtures have an outer deadline before the long
            // setup watchdog. Preserve progress even if the server ends one early.
            if (s.setupTicks % 400 == 0) {
                LogUtils.getLogger().info("[FARMER RESUME] BEFORE_HARVEST elapsed={} idleBreak={} remainingLeisure={} state={} worker={} food={} pos={} crop={}",
                    s.setupTicks, s.setupLeisureTicks, s.person.getLeisureTime(), s.actor.getCitizenAI().getState(),
                    s.work.getState(), s.person.getSaturation(), s.actor.blockPosition(), s.level.getBlockState(s.crop));
            }
            if (s.earnedPotatoes > 0 && s.level.getBlockState(s.crop).isAir())
            {
                s.test.assertTrue(s.job.getActionsDone() > 0 && s.job.getActionsDone() < 64 && field("didWork").getBoolean(s.work)
                  && !pending(s) && field("skippedState").getInt(s.work) == 3 && s.field.getFieldStage() == FarmField.Stage.PLANTED
                  && s.farm.getModule(BuildingModules.FARMER_FIELDS).getCurrentExtension() == s.field && s.farm.getWorkingOffset() != null
                  && s.work.getState() == AIWorkerState.FARMER_HARVEST && count(s.person.getInventory(), Items.POTATO) == 64 + s.earnedPotatoes
                  && total(s, Items.POTATO) == 128 + s.earnedPotatoes && count(s.farm.getItemHandlerCap(), Items.POTATO) == 64,
                  "Actual native harvesting must earn the finite surplus/action/didWork while leaving the observed mid-field scan incomplete");
                LogUtils.getLogger().info("[FARMER RESUME] SETUP nativeHarvest={} rawBag={} Farm64 actions={} didWork=true skipped3 pending=false offset={} worker={} XP{}->{}",
                  s.earnedPotatoes, count(s.person.getInventory(), Items.POTATO), s.job.getActionsDone(), s.farm.getWorkingOffset(), s.work.getState(), s.initialXP, s.person.getCitizenSkillHandler().getTotalXP());
                ready.accept(s); return;
            }
            // A random native break can precede the first harvest. Let it run,
            // retaining the active setup budget and the separate delivery deadline.
            if (s.person.getLeisureTime() > 0 && s.actor.getCitizenAI().getState() == CitizenAIState.IDLE) {
                s.setupLeisureTicks++;
            }
            s.test.assertTrue(!pending(s) && s.setupTicks - s.setupLeisureTicks < 1600 && s.setupTicks < 6000,
              "The bounded declared harvest setup must earn one actual crop before a final-pass return; raw=" + count(s.person.getInventory(), Items.POTATO) + " state=" + s.work.getState()
                + " controller=" + s.actor.getCitizenAI().getState() + " leisure=" + s.person.getLeisureTime()
                + " pos=" + s.actor.blockPosition() + " crop=" + s.crop + " weather=" + s.level.isRaining()
                + " sick=" + s.person.getCitizenDiseaseHandler().isSick() + " elapsed=" + s.setupTicks + " idleBreak=" + s.setupLeisureTicks
                + (s.setupTicks - s.setupLeisureTicks >= 1600 || s.setupTicks >= 6000 ? " " + scanDiagnostic(s) : ""));
            s.test.runAfterDelay(1, () -> awaitHarvest(s, ready));
        }
        catch (Throwable error) { throw failure(error); }
    }

    private static String scanDiagnostic(Scene s) {
        return "phase=" + (s.released ? "released" : "harvest setup") + " harvestSelections=" + s.harvestSelections
            + " lastOffset=" + s.lastHarvestOffset + " cropState=" + s.level.getBlockState(s.crop)
            + " soil=" + s.level.getBlockState(s.crop.below()) + " earned=" + s.earnedPotatoes
            + " actions=" + s.job.getActionsDone() + " outer=" + s.actor.getCitizenAI().getState()
            + " worker=" + s.work.getState() + " navTarget=" + s.actor.getNavigation().getTargetPos();
    }

    private static void release(Scene s) throws Exception
    {
        stock(s.test, s.person.getInventory(), new ItemStack(Items.BREAD, 2));
        s.person.setSaturation(2); s.person.setJustAte(false); s.person.setPaused(false);
        s.courier.setPaused(false); s.courier.setJustAte(false);
        final var chosen = (IState) method(CitizenAI.class, "decideAiTask").invoke(s.controller);
        s.test.assertTrue(chosen == CitizenAIState.EATING && s.actor.getCitizenAI().checkTransition(new AITarget<IState>(s.actor.getCitizenAI().getState(), chosen, 0)),
          "Before release, stage only the actual EATING choice returned by the original Farmer controller");
        s.test.assertTrue(s.work.getState() == AIWorkerState.FARMER_HARVEST && !pending(s) && s.exhaustedScans == 0,
          "Release before the native interrupted work reset and before any resumed-scan completion receipt");
        s.released = true; s.releasedTick = s.previousTick = s.level.getGameTime(); s.previousDay = s.level.getDayTime();
        s.previousPosition = s.actor.position(); s.previousCourierPosition = s.carrier.position();
        s.previousFood = s.person.getSaturation(); s.previousBread = count(s.person.getInventory(), Items.BREAD);
        LogUtils.getLogger().info("[FARMER RESUME] RELEASE cropEarned={} seedKeeps64+64 Bread2 actualNativeEATING normalDaylight; observation only follows", s.earnedPotatoes);
        s.test.runAfterDelay(1, () -> watch(s));
    }

    private static void watch(Scene s)
    {
        try
        {
            checkObservation(s);
            s.ticks++; s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
            final long now = s.level.getGameTime();
            s.test.assertTrue(now - s.previousTick == 1 && s.level.getDayTime() - s.previousDay == 1,
              "Observe every native tick with normally advancing daylight and no night-reset rescue");
            s.previousTick = now; s.previousDay = s.level.getDayTime();
            final double step = s.actor.position().distanceTo(s.previousPosition), courierStep = s.carrier.position().distanceTo(s.previousCourierPosition);
            s.walked += step; s.courierWalked += courierStep; s.previousPosition = s.actor.position(); s.previousCourierPosition = s.carrier.position();
            s.test.assertTrue(step <= 2.5 && courierStep <= 2.5 && s.actor.isAlive() && s.carrier.isAlive()
              && s.person.getEntity().orElse(null) == s.actor && s.person.getJob() == s.job && s.job.getWorkerAI() == s.work
              && NativeCookHungryContinuationGameTest.originalController(s.actor) == s.controller && s.person.getWorkBuilding() == s.farm
              && s.courier.getEntity().orElse(null) == s.carrier && s.courier.getJob() == s.courierJob,
              "Keep the original actor/job/AI/Farm/Courier identities and actual physical walking");
            final int bread = count(s.person.getInventory(), Items.BREAD); final double food = s.person.getSaturation();
            if (bread < s.previousBread)
            {
                s.test.assertTrue(food > s.previousFood, "The actual native own-meal debit must increase the Farmer's saturation");
                s.mealDebits += s.previousBread - bread; s.mealTick = now;
            }
            s.previousBread = bread; s.previousFood = food;
            if (s.mealDebits > 0 && (s.work.getState() == AIWorkerState.INIT || s.work.getState() == AIWorkerState.PREPARING)) s.workReset = true;
            if (s.work.getState() == AIWorkerState.INVENTORY_FULL)
            {
                s.test.assertTrue(s.exhaustedScans > 0 && s.workReset && s.mealDebits == 2 && s.trueDumpWants > 0,
                  "The native dump must follow actual meal/reset/resumed-scan exhaustion and an existing true dump decision");
                s.dumping = true; if (s.dumpTick < 0) s.dumpTick = now;
            }
            final int bag = count(s.person.getInventory(), Items.POTATO), farm = count(s.farm.getItemHandlerCap(), Items.POTATO);
            if (!s.deposited && bag == 64 && farm == 64 + s.earnedPotatoes)
            {
                s.test.assertTrue(s.dumping && s.walked > 12, "The native Farmer must physically return and deposit only its earned surplus at its own Farm");
                s.deposited = true; s.depositTick = now;
            }
            final var requests = List.copyOf(((IStandardRequestManager) s.colony.getRequestManager()).getRequestIdentitiesDataStore().getIdentities().values());
            for (final var request : requests)
            {
                if (s.deposited && request.getRequest() instanceof Pickup && request.getRequester().getLocation().getInDimensionLocation().equals(s.farm.getID()))
                {
                    if (s.pickup == null) { s.pickup = request.getId(); s.pickupRequest = request; }
                    if (s.checkPriority && farm > 64 && request.getState() == RequestState.IN_PROGRESS) {
                        int before = ((Pickup) request.getRequest()).getPriority();
                        int base = before - (((Pickup) request.getRequest()).getDay() > s.colony.getDay() ? 100 : 0);
                        int score = com.backwards.colonyautopilot.NativeFarmerDump.harvestPriority(s.courierJob, request, base);
                        s.test.assertTrue(((Pickup) request.getRequest()).getPriority() == before, "Native Pickup priority must not be mutated");
                        if (score > base && score == Pickup.getMaxAgingPriority(true)) { s.observedPriority = true; }
                    }
                    if (request.getId().equals(s.pickup)) s.test.assertTrue(request == s.pickupRequest, "Preserve the actual native Pickup identity while it exists");
                }
            }
            final int cargo = count(s.courier.getInventory(), Items.POTATO), warehouse = count(s.warehouse.getItemHandlerCap(), Items.POTATO);
            if (cargo == s.earnedPotatoes && cargo > 0)
            {
                s.test.assertTrue(s.deposited && s.pickup != null && farm == 64
                  && ((s.courierJob.getTaskQueue().contains(s.pickup) && requests.contains(s.pickupRequest)
                       && s.pickupRequest.getState() == RequestState.IN_PROGRESS)
                      || (s.pickupCargo && s.pickupRequest.getState() == RequestState.RECEIVED)),
                  "Actual native Pickup cargo may export only the earned surplus after both unchanged64 seed keeps");
                s.test.assertTrue(!com.backwards.colonyautopilot.CourierMealCustody.emptyPickup(s.courierJob),
                  "No carried harvest can be treated as an empty pickup");
                s.pickupCargo = true;
                if (!s.checkedCargo && s.courierJob.getTaskQueue().isEmpty()) {
                    var probe = com.backwards.colonyautopilot.NativeFarmerDump.class.getDeclaredMethod("kitchenSurplus",
                        ICitizenData.class, ServerLevel.class, ItemStack.class);
                    probe.setAccessible(true);
                    int spare = (int)probe.invoke(null, s.courier, s.level, new ItemStack(Items.POTATO));
                    LogUtils.getLogger().info("[FARMER RECEIPT] actual={} eligible={} at={}", cargo, spare, s.carrier.position());
                    s.test.assertTrue(spare == cargo, "A cleared queue with its own intact farm pickup must identify the earned crop");
                    s.checkedCargo = true;
                }
            }
            if (warehouse == s.earnedPotatoes && warehouse > 0) { s.test.assertTrue(s.pickupCargo, "Warehouse output must follow the original paid native Pickup cargo"); s.delivered = true; }
            s.test.assertTrue(bag >= 64 && farm >= 64 && total(s, Items.POTATO) == 128 + s.earnedPotatoes
              && total(s, Items.POISONOUS_POTATO) == s.earnedPoison && total(s, Items.BREAD) == 2 - s.mealDebits,
              "Finite native harvest, original64+64 keeps, optional native poisonous output, and actual Bread debits must reconcile exactly");
            if (s.delivered)
            {
                if (s.checkPriority) {
                    s.test.assertTrue(s.observedPriority, "An existing surplus Pickup must receive the ordinary aging ceiling during hunger");
                    s.test.assertTrue(com.backwards.colonyautopilot.NativeFarmerDump.harvestPriority(s.courierJob, s.pickupRequest, 4) == 4,
                      "A completed Pickup must receive no emergency boost");
                }
                if (s.onBreak != null) {
                    s.test.assertTrue(s.ticks < 3600 && s.onBreak.getLeisureTime() > 0,
                      "The physical return must finish before the original break expires, leaving leisure available");
                }
                s.test.assertTrue(s.exhaustedScans > 0 && s.deposited && s.pickupCargo && s.mealDebits == 2 && bag == 64 && farm == 64
                  && s.courierWalked > 12 && s.job.getActionsDone() == 0 && !pending(s),
                  "Native completion must finish cleanup/Pickup after the physical surplus return without changing seed policy");
                LogUtils.getLogger().info("[FARMER RESUME] PASS harvest={} mealTick={} exhaustionTick={} dumpTick={} depositTick={} Pickup={} warehouse={} rawTotal={} Farmer64 Farm64 walked={}/{} ticks={} scans={} wants={}/{}",
                  s.earnedPotatoes, s.mealTick, s.exhaustedTick, s.dumpTick, s.depositTick, s.pickup, warehouse, total(s, Items.POTATO),
                  s.walked, s.courierWalked, s.ticks, s.exhaustedScans, s.trueDumpWants, s.nativeDumpWants);
                s.test.succeed(); return;
            }
            if (s.ticks % 400 == 0) LogUtils.getLogger().info("[FARMER RESUME] tick={} outer={} worker={} food={} bread={} pending={} currentField={} fieldStage={} offset={} actions={} scans={} wants={}/{} bag={} farm={} courier={} warehouse={} pickup={}",
              s.ticks, s.actor.getCitizenAI().getState(), s.work.getState(), food, bread, pending(s),
              s.farm.getModule(BuildingModules.FARMER_FIELDS).getCurrentExtension() == s.field, s.field.getFieldStage(), s.farm.getWorkingOffset(),
              s.job.getActionsDone(), s.exhaustedScans, s.trueDumpWants, s.nativeDumpWants, bag, farm, cargo, warehouse, s.pickup);
            if (s.ticks % 400 == 0 && s.exhaustedScans > 0 && !s.deposited) {
                LogUtils.getLogger().info("[FARMER WAIT] tick={} position={} sick={} working={} completed={} eligible={} rain={} dayTime={}",
                    s.ticks, s.actor.position(), s.person.getCitizenDiseaseHandler().isSick(), s.person.isWorking(),
                    com.backwards.colonyautopilot.NativeFarmerDump.completedScanPending(s.work),
                    com.backwards.colonyautopilot.NativeFarmerDump.shouldFinish(s.work, false, false),
                    s.level.isRaining(), s.level.getDayTime());
            }
            if (s.ticks % 400 == 0 && s.deposited && s.pickupRequest != null && s.courier.getLeisureTime() > 0) {
                LogUtils.getLogger().info("[FARMER BREAK] source={} owned={} stock={} ready={} seedFood={} carrierPaused={}",
                    s.pickupRequest.getRequester().getLocation().getInDimensionLocation(),
                    s.pickupRequest.getRequester().getId().equals(s.farm.getRequester().getId()), farm,
                    s.courier.getJob().canAIBeInterrupted(), com.minecolonies.api.util.ItemStackUtils.ISFOOD.test(new ItemStack(Items.POTATO)),
                    s.courier.isPaused());
            }
            if (s.ticks % 400 == 0 && s.deposited) {
                LogUtils.getLogger().info("[FARMER COURIER] tick={} state={} job={} position={} walked={} sick={} food={} pickup={} queued={} leisure={}",
                    s.ticks, s.carrier.getCitizenAI().getState(), s.courierJob.getWorkerAI().getState(), s.carrier.position(),
                    s.courierWalked, s.courier.getCitizenDiseaseHandler().isSick(), s.courier.getSaturation(),
                    s.pickupRequest == null ? null : s.pickupRequest.getState(), s.pickup != null && s.courierJob.getTaskQueue().contains(s.pickup), s.courier.getLeisureTime());
            }
            s.test.assertTrue(s.ticks < 4000, (s.deposited ? "FARMER_COURIER_MISSED_DELIVERY" : "FARMER_RESUMED_SCAN_MISSED_RETURN") + ": actual meal=" + s.mealDebits + " exhaustion=" + s.exhaustedScans
              + " nativePending=" + pending(s) + " worker=" + s.work.getState() + " rawBag=" + bag + " Farm=" + farm + " originalActions=" + s.job.getActionsDone());
            s.test.runAfterDelay(1, () -> watch(s));
        }
        catch (Throwable error) { throw failure(error); }
    }

    /** Existing native invocation only, for separate synchronous refusal controls. */
    static IAIState exhaust(Scene s) throws Exception
    {
        s.test.assertTrue(s.work.getStateAI().checkTransition(new AITarget<>(s.work.getState(), AIWorkerState.PREPARING, 0)), "Stage the native resumed preparation state for a synchronous control");
        var result = (IAIState) method(EntityAIWorkFarmer.class, "prepareForFarming").invoke(s.work);
        checkObservation(s);
        return result;
    }

    // An exception thrown through the preparation mixin triggers the native
    // AI error handler and pauses the worker. Report at the GameTest boundary
    // instead, retaining the first failing tick and the original deadlines.
    private static void checkObservation(Scene s)
    {
        if (s.observationFailure != null) { s.test.fail(s.observationFailure); }
    }

    private static void recordFailure(Scene s, String detail)
    {
        if (s.observationFailure == null) { s.observationFailure = detail; }
    }

    public record Preparation(Object scene, FarmField field, FarmField.Stage before, BlockPos offset) {}

    public static Preparation beforePrepare(EntityAIWorkFarmer work)
    {
        final var s = ACTIVE.get(work); if (s == null) return null;
        s.prepareCalls++;
        final var current = s.farm.getModule(BuildingModules.FARMER_FIELDS).getCurrentExtension();
        return new Preparation(s, current instanceof FarmField field ? field : null, s.field.getFieldStage(), s.farm.getWorkingOffset());
    }

    public static void afterPrepare(Preparation frame, IAIState result)
    {
        if (frame == null) return;
        final var s = (Scene) frame.scene();
        try
        {
            if (frame.field() == s.field && result == AIWorkerState.FARMER_HARVEST) {
                s.harvestSelections++;
                s.lastHarvestOffset = s.farm.getWorkingOffset();
            }
            if (frame.field() == s.field && frame.before() == FarmField.Stage.PLANTED && frame.offset() != null
              && result == AIWorkerState.IDLE && s.field.getFieldStage() == FarmField.Stage.EMPTY && s.farm.getWorkingOffset() == null)
            {
                if (s.earnedPotatoes <= 0 || pending(s) || !field("didWork").getBoolean(s.work) || s.job.getActionsDone() <= 0) {
                    recordFailure(s, "Native scan ended without a valid earned harvest or with a pending flag. "
                        + scanDiagnostic(s) + " priorOffset=" + frame.offset() + " setupTicks=" + s.setupTicks
                        + " idleBreak=" + s.setupLeisureTicks + " fieldStage=" + s.field.getFieldStage());
                    return;
                }
                s.exhaustedScans++; if (s.exhaustedTick < 0) s.exhaustedTick = s.level.getGameTime();
            }
        }
        catch (Exception error) { recordFailure(s, "Cannot observe native Farmer scan. " + error); }
    }

    public static void observedDrops(EntityAIWorkFarmer work, List<ItemStack> drops)
    {
        final var s = ACTIVE.get(work); if (s == null) return;
        for (final var stack : drops)
        {
            if (stack.is(Items.POTATO)) s.earnedPotatoes += stack.getCount();
            else if (stack.is(Items.POISONOUS_POTATO)) s.earnedPoison += stack.getCount();
            else recordFailure(s, "The single declared native Potato crop produced an unexpected item: " + stack);
        }
    }

    public static void observedWant(EntityAIWorkFarmer work, boolean result)
    { final var s = ACTIVE.get(work); if (s != null) { s.nativeDumpWants++; if (result) s.trueDumpWants++; } }

    public static void observedIdle(EntityAIWorkFarmer work, boolean result)
    { final var s = ACTIVE.get(work); if (s != null) { s.idleCalls++; if (result) s.finalIdleTrue++; } }

    static boolean pending(Scene s) throws Exception { return field("shouldDumpInventory").getBoolean(s.work); }
    static Field field(String name) throws Exception { final var f = EntityAIWorkFarmer.class.getDeclaredField(name); f.setAccessible(true); return f; }
    static Method method(Class<?> owner, String name, Class<?>... parameters) throws Exception
    { final var m = owner.getDeclaredMethod(name, parameters); m.setAccessible(true); return m; }
    static int count(IItemHandler inventory, Item item)
    { int n = 0; for (int slot = 0; slot < inventory.getSlots(); slot++) if (inventory.getStackInSlot(slot).is(item)) n += inventory.getStackInSlot(slot).getCount(); return n; }
    static int total(Scene s, Item item)
    {
        int n = 0; final var seen = new HashSet<BlockPos>();
        for (final var b : s.colony.getServerBuildingManager().getBuildings().values())
        {
            final var positions = new HashSet<>(b.getContainers()); positions.add(b.getID());
            for (final var at : positions) if (seen.add(at) && s.level.getBlockEntity(at) instanceof TileEntityRack rack) n += count(rack.getInventory(), item);
        }
        for (final var person : s.colony.getCitizenManager().getCitizens()) n += count(person.getInventory(), item);
        return n;
    }
    static void setting(Scene s, String key, String value)
    { s.test.assertTrue(ColonySettings.set(s.colony, ColonySettings.key(key), value, "Native Farmer resumed scan fixture", false) == null, "Cannot configure " + key); }
    static void stock(GameTestHelper test, IItemHandler inventory, ItemStack stack)
    { test.assertTrue(ItemHandlerHelper.insertItemStacked(inventory, stack, false).isEmpty(), "Declared finite stock must fit"); }
    private static IBuilding hut(GameTestHelper test, IColony colony, Block block, BlockPos at, String path)
    { return NativeStrategicGovernorGameTests.hut(test, colony, block, at, path, 1); }
    private static TileEntityRack rack(GameTestHelper test, IBuilding hut)
    {
        final var min = hut.getID().offset(-5, -1, -5); final var max = hut.getID().offset(5, 4, 5); hut.setCorners(min, max);
        ((AbstractTileEntityColonyBuilding) test.getLevel().getBlockEntity(hut.getID())).setSchematicCorners(min, max);
        final var at = hut.getID().north(2); test.getLevel().setBlockAndUpdate(at, ModBlocks.blockRack.defaultBlockState());
        hut.registerBlockPosition(test.getLevel().getBlockState(at), at, test.getLevel());
        return (TileEntityRack) test.getLevel().getBlockEntity(at);
    }
    private static ICitizenData staff(GameTestHelper test, IColony colony, IBuilding hut, BlockPos at)
    {
        final var module = hut.getModule(WorkerBuildingModule.class); module.setHiringMode(HiringMode.AUTO);
        NativeStrategicGovernorGameTests.staff(test, colony, hut, module, at); final var person = module.getFirstCitizen();
        person.setIsChild(false); person.setSaturation(35); person.setPaused(true); person.setJustAte(true);
        final var actor = person.getEntity().orElseThrow(); actor.setNoAi(false); actor.setPersistenceRequired(); actor.setPos(Vec3.atBottomCenterOf(at)); actor.setOnGround(true);
        return person;
    }
    static RuntimeException failure(Throwable error)
    {
        if (error instanceof java.lang.reflect.InvocationTargetException wrapped && wrapped.getCause() != null) return failure(wrapped.getCause());
        LogUtils.getLogger().error("Native Farmer resumed-scan regression failed", error);
        return error instanceof RuntimeException runtime ? runtime : new IllegalStateException(error);
    }
}
