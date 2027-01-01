// Colony Autopilot - GPL-3.0. Native pending-dump authority and inventory custody controls.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.NativeFarmerDump;
import com.backwards.colonyautopilot.ProviderMilitary;
import com.backwards.colonyautopilot.api.MilitaryApi;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.core.blocks.BlockScarecrow;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkFarmer;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Short synchronous admission controls on real registered native objects. These
 * deliberately stage native inventory/state and public crafting transitions;
 * the separate food-chain fixture proves harvesting/transport/cooking over time.
 * No call here dumps, transfers, crafts, creates a Pickup or advances a field.
 */
@GameTestHolder("colonyautopilot_farmer_dump_guards")
@PrefixGameTestTemplate(false)
public final class NativeFarmerDumpGuardGameTest
{
    private static final String BASE = "com.backwards.colonyautopilot.";

    private record Scene(GameTestHelper test, ServerLevel level, Colony colony, FakePlayer owner,
                         BuildingFarmer farm, TileEntityRack rack, ICitizenData farmer,
                         JobFarmer job, EntityAIWorkFarmer ai, FarmField field) {}
    private record Custody(CompoundTag requests, CompoundTag job, List<CompoundTag> bag, List<CompoundTag> rack,
                           Map<ItemStorage, Integer> outputs,
                           Object nativeJob, Object nativeAI, Object nativeBuilding, Object state,
                           Object fieldStage, Object workingOffset, Object previousPosition) {}

    @GameTest(template="colony", batch="farmer_pending_dump_native_keep", timeoutTicks=800)
    public static void pendingDumpRequiresActualConfiguredSeedSurplusAndPreservesNativeWorkerAndFarmKeep(GameTestHelper test)
    { open(test, 0); }

    @GameTest(template="colony", batch="farmer_pending_dump_authority", timeoutTicks=800)
    public static void pausedManualProtectedAndProviderOwnedFarmersKeepTheirNativeWorkAndInventory(GameTestHelper test)
    { open(test, 1); }

    @GameTest(template="colony", batch="farmer_pending_dump_custody", timeoutTicks=800)
    public static void actualNativeCraftingRequestAndOutputCustodyCannotBecomeAnOptionalHarvestDump(GameTestHelper test)
    { open(test, 2); }

    private static void open(GameTestHelper test, int mode)
    {
        if (StructurePacks.getStructurePack("Caledonia") == null)
        { test.runAfterDelay(5, () -> open(test, mode)); return; }
        final var level = test.getLevel();
        final var at = test.absolutePos(new BlockPos(128000 + mode * 512, 80, 80));
        final var tickets = new ArrayList<ChunkPos>();
        for (int x = (at.getX() - 32) >> 4; x <= (at.getX() + 32) >> 4; x++)
            for (int z = (at.getZ() - 32) >> 4; z <= (at.getZ() + 32) >> 4; z++)
            { level.getChunk(x, z); level.setChunkForced(x, z, true); tickets.add(new ChunkPos(x, z)); }
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "FarmerDumpGuard"));
        owner.setPos(Vec3.atBottomCenterOf(at)); owner.setInvulnerable(true); level.addNewPlayer(owner);
        final var colony = (Colony) IColonyManager.getInstance().createColony(level, at, owner,
          "Native Farmer pending-dump guards", "Caledonia");
        test.assertTrue(colony != null, "The independent native Farmer guard colony must register");
        final var closed = new AtomicBoolean();
        final Runnable close = () -> {
            if (!closed.compareAndSet(false, true)) return;
            try { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level); }
            finally { owner.discard(); tickets.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false)); }
        };
        test.testInfo.addListener(new GameTestListener() {
            @Override public void testStructureLoaded(GameTestInfo info) {}
            @Override public void testPassed(GameTestInfo info, GameTestRunner runner) { close.run(); }
            @Override public void testFailed(GameTestInfo info, GameTestRunner runner) { close.run(); }
            @Override public void testAddedForRerun(GameTestInfo before, GameTestInfo after, GameTestRunner runner) { close.run(); }
        });
        try
        {
            NativeCoordinatedSiteGameTests.prepareGround(test, colony, at);
            for (var pos : BlockPos.betweenClosed(at.offset(-24, 0, -24), at.offset(24, 5, 24)))
                level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            level.setDayTime(6000); level.setWeatherParameters(20000, 0, false, false);
            for (var entry : Map.ofEntries(Map.entry("planning.realisticProgression", "true"),
              Map.entry("growth.enabled", "true"), Map.entry("production.enabled", "true"),
              Map.entry("growth.needsDriven", "true"), Map.entry("autoupgrade.enabled", "false"),
              Map.entry("providence.enabled", "false"), Map.entry("research.autoResearch", "false"),
              Map.entry("workshops.warehouseStock", "false"), Map.entry("workshops.teachRecipes", "false"),
              Map.entry("growth.expansion", "false"), Map.entry("housing.enabled", "false"),
              Map.entry("strategy.allowPlacement", "false"), Map.entry("strategy.allowUpgrades", "false"),
              Map.entry("strategy.allowHousing", "false"), Map.entry("strategy.allowEmployment", "false"),
              Map.entry("strategy.enabled", "false"), Map.entry("strategy.mode", "auto"),
              Map.entry("strategy.allowSpending", "true"), Map.entry("workforce.enabled", "true")).entrySet())
                setting(test, colony, entry.getKey(), entry.getValue());
            test.runAfterDelay(30, () -> stage(test, level, colony, owner, at, close, mode, 0));
        }
        catch (Throwable error) { close.run(); throw failure(error); }
    }

    private static void stage(GameTestHelper test, ServerLevel level, Colony colony, FakePlayer owner,
      BlockPos at, Runnable close, int mode, int polls)
    {
        try
        {
            // Both entity NoAI and native pause can still permit native cleanup.
            // Finish readiness before any Farmer or cargo exists, then execute
            // all admission controls in this same synchronous callback.
            colony.getPackageManager().getCloseSubscribers().add(owner);
            if (List.of(at, at.west(12), at.west(12).south(), at.west(12).south(10)).stream()
              .anyMatch(pos -> !level.isPositionEntityTicking(pos)
                || IColonyManager.getInstance().getColonyByPosFromWorld(level, pos) != colony))
            {
                test.assertTrue(polls < 30, "Native guard terrain must become active and owned before citizen/stock staging");
                test.runAfterDelay(5, () -> stage(test, level, colony, owner, at, close, mode, polls + 1)); return;
            }
            NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, at, "fundamentals/townhall", 1);
            final var moveIn = colony.getSettings().getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall.MOVE_IN);
            if (moveIn.getValue()) moveIn.trigger();
            final var farm = (BuildingFarmer) NativeStrategicGovernorGameTests.hut(test, colony,
              ModBlocks.blockHutFarmer, at.west(12), "agriculture/horticulture/farmer", 1);
            final var workers = farm.getModule(BuildingModules.FARMER_CRAFT);
            workers.setHiringMode(HiringMode.AUTO);
            NativeStrategicGovernorGameTests.staff(test, colony, farm, workers, farm.getID().south());
            final var farmer = farm.getAllAssignedCitizen().iterator().next(); farmer.setSaturation(20);
            final var job = (JobFarmer) farmer.getJob();
            if (job.getWorkerAI() == null) job.createAI();
            final var ai = job.getWorkerAI(); state(test, ai, AIWorkerState.IDLE);
            final var fieldAt = farm.getID().south(10);
            level.setBlockAndUpdate(fieldAt.below(), Blocks.DIRT.defaultBlockState());
            final var marker = ModBlocks.blockScarecrow.defaultBlockState();
            level.setBlockAndUpdate(fieldAt, marker);
            level.setBlockAndUpdate(fieldAt.above(), marker.setValue(BlockScarecrow.HALF, DoubleBlockHalf.UPPER));
            final var field = FarmField.create(fieldAt, level);
            for (var direction : Direction.Plane.HORIZONTAL) field.setRadius(direction, 3);
            field.setSeed(new ItemStack(Items.POTATO)); field.setFieldStage(FarmField.Stage.HOED);
            colony.getServerBuildingManager().addBuildingExtension(field);
            test.assertTrue(farm.getModule(BuildingModules.FARMER_FIELDS).assignExtension(field),
              "The real native Farmer must own its registered Potato field");
            final var rack = (TileEntityRack) level.getBlockEntity(farm.getID());
            clear(rack.getInventory()); potatoes(farmer.getInventory(), 156);
            rack.getInventory().setStackInSlot(0, new ItemStack(Items.POTATO, 64));
            final var s = new Scene(test, level, colony, owner, farm, rack, farmer, job, ai, field);
            test.assertTrue(count(farmer.getInventory()) == 156 && count(rack.getInventory()) == 64
              && NativeFarmerDump.shouldFinish(ai, true, false),
              "The unchanged native Farmer must pass the positive admission control before any delayed actor tick");
            if (mode == 0) nativeKeep(s); else if (mode == 1) authority(s); else custodyGuards(s);
            s.test().succeed();
        }
        catch (Throwable error) { close.run(); throw failure(error); }
    }

    private static void nativeKeep(Scene s) throws Exception
    {
        observe(s, false, false, false, "A private harvest without a native pending dump cannot start an optional dump");
        observe(s, false, true, false, "A stale admission outside native INVENTORY_FULL cannot invent pending work");
        observe(s, true, false, true, "The unchanged native pending dump may finish with actual seed surplus");
        s.test().assertTrue(workerExport(s) == 92 && farmExport(s) == 0,
          "Native rules must keep64 of the worker's156 seeds and all64 in the Farm");
        for (int quantity : new int[] {0, 1, 63, 64})
        {
            potatoes(s.farmer().getInventory(), quantity);
            observe(s, true, false, false, "Native seed keep must prevent a surplus admission at quantity" + quantity);
        }
        potatoes(s.farmer().getInventory(), 65);
        s.test().assertTrue(workerExport(s) == 1, "The native boundary must expose exactly one surplus seed above64");
        observe(s, true, false, true, "One native surplus seed is enough; no artificial batch size applies");
        potatoes(s.farmer().getInventory(), 156);
        for (int slot = 0; slot < s.farmer().getInventory().getSlots(); slot++)
        {
            final var stack = s.farmer().getInventory().getStackInSlot(slot);
            if (!stack.isEmpty()) stack.set(DataComponents.CUSTOM_NAME, Component.literal("Owned named Potato"));
        }
        observe(s, true, false, false, "Native configured plain seed must not authorize dumping a different component identity");
        potatoes(s.farmer().getInventory(), 156);
        final var minimum = s.farm().getModule(MinimumStockModule.class);
        // Use a nonfood line: native edible-food keep and player food keep are
        // overlapping HashMap predicates, whose first match is unspecified.
        minimum.addMinimumStock(new ItemStack(Items.STONE), 2);
        s.rack().getInventory().setStackInSlot(1, new ItemStack(Items.STONE, 64));
        s.rack().getInventory().setStackInSlot(2, new ItemStack(Items.STONE, 64));
        final int workerBefore = workerExport(s), farmBefore = farmExport(s);
        observe(s, true, false, true, "Own-hut return may proceed without altering the player's separate 128-Stone keep");
        s.test().assertTrue(workerBefore == 92 && workerExport(s) == workerBefore && farmBefore == 0 && farmExport(s) == farmBefore,
          "A pending harvest return must preserve native worker64, Farm64, and explicit128-Stone retention: worker="
            + workerBefore + "/" + workerExport(s) + ", Farm=" + farmBefore + "/" + farmExport(s));
        state(s.test(), s.ai(), AIWorkerState.INVENTORY_FULL); potatoes(s.farmer().getInventory(), 64);
        observe(s, false, false, false, "An unadmitted full-inventory state without surplus cannot obtain a new admission");
        observe(s, false, true, true, "An admitted native dump must remain alive for its final slot and native cleanup");
        s.farmer().setPaused(true);
        observe(s, false, true, false, "Citizen pause must stop even an already admitted native dump");
        s.farmer().setPaused(false); state(s.test(), s.ai(), AIWorkerState.IDLE);
        observe(s, false, true, false, "Completion of the native dump must end the temporary idle hold");
        LogUtils.getLogger().info("[FARMER DUMP GUARDS] PASS pending-native-work and exact seed identity; native worker64/Farm64/playerStone128 unchanged; final-slot cleanup bounded");
    }

    private static void authority(Scene s) throws Exception
    {
        s.farmer().setPaused(true); held(s, "Paused Farmer"); s.farmer().setPaused(false);
        final var workers = s.farm().getModule(BuildingModules.FARMER_CRAFT);
        for (var mode : List.of(HiringMode.MANUAL, HiringMode.LOCKED))
        { workers.setHiringMode(mode); held(s, "Player employment mode" + mode); }
        workers.setHiringMode(HiringMode.AUTO);
        final var fields = s.farm().getModule(BuildingModules.FARMER_FIELDS);
        fields.setAssignManually(true); held(s, "Manual native field assignment");
        state(s.test(), s.ai(), AIWorkerState.INVENTORY_FULL);
        observe(s, false, true, false, "Manual native field assignment also stops an already admitted dump");
        state(s.test(), s.ai(), AIWorkerState.IDLE); fields.setAssignManually(false);
        setting(s.test(), s.colony(), "strategy.allowSpending", "false"); held(s, "Explicit spending veto with optional strategy disabled");
        setting(s.test(), s.colony(), "strategy.allowSpending", "true");
        setting(s.test(), s.colony(), "strategy.mode", "paused"); held(s, "Paused governor");
        setting(s.test(), s.colony(), "strategy.mode", "auto");
        setting(s.test(), s.colony(), "growth.enabled", "false"); held(s, "Disabled ordinary growth");
        setting(s.test(), s.colony(), "growth.enabled", "true");
        final var shield = method(Class.forName(BASE + "DashboardSiteSettings"), "setBuilding", IColony.class,
          BlockPos.class, ResourceLocation.class, boolean.class);
        final var hutType = BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutFarmer);
        shield.invoke(null, s.colony(), s.farm().getID(), hutType, true); held(s, "Protected Farm site");
        shield.invoke(null, s.colony(), s.farm().getID(), hutType, false);
        final var assignments = method(Class.forName(BASE + "WorkforceAssignments"), "get", ServerLevel.class).invoke(null, s.level());
        final var protect = method(assignments.getClass(), "protect", int.class, UUID.class, boolean.class);
        protect.invoke(assignments, s.colony().getID(), s.farmer().getUUID(), true); held(s, "Protected native employment");
        protect.invoke(assignments, s.colony().getID(), s.farmer().getUUID(), false);
        final var rank = s.colony().getPermissions().getRankOwner();
        s.colony().getPermissions().setPermission(rank, Action.OPEN_CONTAINER, false); held(s, "Withdrawn native container permission");
        s.colony().getPermissions().setPermission(rank, Action.OPEN_CONTAINER, true);
        final var policy = method(MilitaryConsumerGameTest.class, "select", GameTestHelper.class, IColony.class,
          ServerPlayer.class).invoke(null, s.test(), s.colony(), s.owner());
        final var person = method(policy.getClass(), "person", ICitizenData.class, MilitaryApi.Availability.class, boolean.class);
        person.invoke(policy, s.farmer(), MilitaryApi.Availability.EXPEDITION_RESERVED, false);
        method(policy.getClass(), "changed").invoke(policy);
        s.test().assertTrue(ProviderMilitary.changeHold(s.farmer(), MilitaryApi.CitizenOperation.ECONOMIC_WORK,
          s.job().getJobRegistryEntry().getKey(), s.farm().getID()) != null,
          "The selected actual military provider must reserve the original Farmer");
        held(s, "Selected provider custody");
        person.invoke(policy, s.farmer(), MilitaryApi.Availability.LOCAL_DEFENDER, true); method(policy.getClass(), "changed").invoke(policy);
        observe(s, true, false, true, "Restoring all authority must restore eligibility for the same native pending dump");
        LogUtils.getLogger().info("[FARMER DUMP GUARDS] PASS pause/manual/locked/spending/growth/site/employment/permission/provider controls; all native inventory and requests retained");
    }

    private static void custodyGuards(Scene s) throws Exception
    {
        final var constructor = Class.forName(BASE + "RegistryRecipes").getDeclaredConstructor(); constructor.setAccessible(true);
        final var registry = constructor.newInstance();
        final var templates = (List<?>) method(registry.getClass(), "forOutput", ServerLevel.class, ItemStack.class)
          .invoke(registry, s.level(), new ItemStack(Items.BAKED_POTATO));
        Object recipe = null;
        for (var template : templates)
            if (ResourceLocation.parse("minecraft:baked_potato").equals(method(template.getClass(), "id").invoke(template))) recipe = template;
        s.test().assertTrue(recipe != null, "The custody control must use the installed native vanilla Potato smelting recipe");
        final var storage = (IRecipeStorage) method(recipe.getClass(), "storage", ServerLevel.class, List.class)
          .invoke(recipe, s.level(), List.of(new ItemStack(Items.POTATO)));
        s.test().assertTrue(storage != null, "The actual recipe must resolve from its real Potato input");
        final var recipeToken = IColonyManager.getInstance().getRecipeManager().checkOrAddRecipe(storage);
        final var token = s.colony().getRequestManager().createRequest(s.farm().getRequester(),
          new PublicCrafting(new ItemStack(Items.BAKED_POTATO), 4, recipeToken));
        final var request = s.colony().getRequestManager().getRequestForToken(token);
        s.job().onTaskBeingScheduled(token);
        s.test().assertTrue(s.job().getAssignedTasksFromDataStore().contains(token), "The genuine native task must enter the Farmer's scheduled custody");
        held(s, "Scheduled actual native crafting request");
        s.job().onTaskBeingResolved(token);
        s.test().assertTrue(s.job().hasTask() && s.job().getCurrentTask() == request && s.job().getTaskQueue().equals(List.of(token)),
          "The same actual native request must become the Farmer's current crafting task");
        held(s, "Current actual native crafting request");
        s.job().onTaskDeletion(token);
        s.test().assertTrue(s.colony().getRequestManager().getRequestForToken(token) == request,
          "The fixture's native job transition must not replace or remove the registered request identity");
        s.job().getSecondaryOutputs().put(new ItemStorage(new ItemStack(Items.BAKED_POTATO)), 4);
        held(s, "Native completed-output custody awaiting its owner");
        s.job().getSecondaryOutputs().clear();
        observe(s, true, false, true, "An idle native Farmer becomes eligible only after its separate work custody is released");
        s.test().assertTrue(s.colony().getRequestManager().getRequestForToken(token) == request
          && workerExport(s) == 92 && farmExport(s) == 0,
          "The decision cannot consume a recipe input, fabricate a result, replace the real request, or relax seed retention");
        LogUtils.getLogger().info("[FARMER DUMP GUARDS] PASS registered vanilla recipe and scheduled/current/output custody; exact requests and physical stock unchanged");
    }

    private static void held(Scene s, String reason)
    { observe(s, true, false, false, reason); }

    private static void observe(Scene s, boolean pending, boolean admitted, boolean expected, String reason)
    {
        final var before = snapshot(s);
        s.test().assertTrue(NativeFarmerDump.shouldFinish(s.ai(), pending, admitted) == expected, reason);
        s.test().assertTrue(before.equals(snapshot(s)), reason + " must only observe; native inventory, requests, job, field and AI state remain identical");
    }

    private static Custody snapshot(Scene s)
    {
        return new Custody(s.colony().getRequestManager().serializeNBT(s.level().registryAccess()).copy(),
          s.job().serializeNBT(s.level().registryAccess()).copy(), inventory(s, s.farmer().getInventory()), inventory(s, s.rack().getInventory()),
          Map.copyOf(s.job().getSecondaryOutputs()),
          s.farmer().getJob(), s.job().getWorkerAI(), s.farmer().getWorkBuilding(), s.ai().getState(),
          s.field().getFieldStage(), s.farm().getWorkingOffset(), s.farm().getPrevPos());
    }

    private static int workerExport(Scene s)
    {
        final var kept = new ArrayList<ItemStorage>(); int total = 0;
        for (int slot = 0; slot < s.farmer().getInventory().getSlots(); slot++)
        {
            final var stack = s.farmer().getInventory().getStackInSlot(slot);
            if (!stack.isEmpty()) total += s.farm().buildingRequiresCertainAmountOfItem(stack, kept, true, s.job().getJobRegistryEntry());
        }
        return total;
    }

    private static int farmExport(Scene s)
    {
        final var kept = new ArrayList<ItemStorage>(); int total = 0;
        for (int slot = 0; slot < s.rack().getInventory().getSlots(); slot++)
        {
            final var stack = s.rack().getInventory().getStackInSlot(slot);
            if (!stack.isEmpty()) total += EntityAIWorkDeliveryman.workerRequiresItem(s.farm(), stack, kept);
        }
        return total;
    }

    private static List<CompoundTag> inventory(Scene s, IItemHandler bag)
    {
        final var result = new ArrayList<CompoundTag>();
        for (int slot = 0; slot < bag.getSlots(); slot++) result.add((CompoundTag) bag.getStackInSlot(slot).saveOptional(s.level().registryAccess()));
        return result;
    }

    private static void potatoes(IItemHandlerModifiable bag, int quantity)
    {
        clear(bag);
        for (int slot = 0; quantity > 0; slot++)
        { final int count = Math.min(64, quantity); bag.setStackInSlot(slot, new ItemStack(Items.POTATO, count)); quantity -= count; }
    }

    private static void clear(IItemHandlerModifiable bag)
    { for (int slot = 0; slot < bag.getSlots(); slot++) bag.setStackInSlot(slot, ItemStack.EMPTY); }

    private static int count(IItemHandler bag)
    {
        int total = 0;
        for (int slot = 0; slot < bag.getSlots(); slot++)
            if (bag.getStackInSlot(slot).is(Items.POTATO)) total += bag.getStackInSlot(slot).getCount();
        return total;
    }

    private static void state(GameTestHelper test, EntityAIWorkFarmer ai, AIWorkerState state)
    {
        test.assertTrue(ai.getStateAI().checkTransition(new AITarget<>(ai.getState(), state, 0)) && ai.getState() == state,
          "The focused control must stage its declared native AI state: " + state);
    }

    private static Method method(Class<?> type, String name, Class<?>... parameters) throws NoSuchMethodException
    {
        for (var current = type; current != null; current = current.getSuperclass())
            try { final var method = current.getDeclaredMethod(name, parameters); method.setAccessible(true); return method; }
            catch (NoSuchMethodException ignored) { }
        throw new NoSuchMethodException(type.getName() + "." + name);
    }

    private static void setting(GameTestHelper test, IColony colony, String key, String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "Farmer dump fixture", false) == null,
          "The fixture setting must exist: " + key);
    }

    private static RuntimeException failure(Throwable error)
    { return error instanceof RuntimeException runtime ? runtime : new IllegalStateException(error); }
}
