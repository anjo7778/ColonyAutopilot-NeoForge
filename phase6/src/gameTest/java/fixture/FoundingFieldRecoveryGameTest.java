package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Regression for the four-employed-adult, low-pantry first-field deadlock. */
@GameTestHolder("colonyautopilot_field_recovery")
@PrefixGameTestTemplate(false)
public final class FoundingFieldRecoveryGameTest {
    private static final int SOURCE_RESERVE = 64;
    private static final int PANTRY_BREAD = 4;
    private static final int REVIEW_INTERVAL = 41;

    @GameTest(template="colony", batch="founding_field_recovery", timeoutTicks=1000)
    public static void assignedFarmerFundsOwnFirstFieldBelowGeneralHelperReserve(GameTestHelper test) throws Exception {
        var scene = scene(test);
        // Each review gets a normal new server-tick budget and observes the real
        // 40-tick procurement throttle. Pausing the unrelated colony scheduler
        // between decisions isolates this regression from opportunistic growth.
        setting(test, scene.colony(), "strategy.mode", "paused");
        test.runAfterDelay(1, () -> step(test, scene, 0));
    }

    private static void step(GameTestHelper test, Scene scene, int phase) {
        boolean finished = false;
        try {
            setting(test, scene.colony(), "strategy.mode", "auto");
            assertEmployment(test, scene);
            String action;
            switch (phase) {
                case 0 -> {
                    test.assertTrue(scene.colony().getCitizenManager().getCurrentCitizenCount()==4
                        && scene.people().stream().allMatch(c -> !c.isChild() && c.getJob()!=null)
                        && scene.farm().getModule(BuildingExtensionsModule.class).getOwnedExtensions().isEmpty(),
                        "The reproduction needs four employed adults and a staffed native Farm without a field");
                    test.assertTrue(count(scene.hallStock(), Items.BREAD)==PANTRY_BREAD
                        && count(scene.hallStock(), Items.WHEAT)==0 && 3*PANTRY_BREAD<6*4,
                        "The Hall must have enough meals for its first field, but less than the general 24-wheat-equivalent reserve");
                    test.assertTrue(genericHelper(scene)==null,
                        "A working Builder and a low-pantry Farmer must not qualify as generic founding supply helpers");
                    // In reach of the only wood source, an unrelated hut still
                    // may not commandeer this Farmer to collect its ingredients.
                    position(scene.worker(), scene.forester().getID().south());
                    var before = stock(scene);
                    action = (String) method("HutRecipeProcurement", "review", IColony.class, ServerLevel.class, Block.class)
                        .invoke(null, scene.colony(), test.getLevel(), ModBlocks.blockHutHome);
                    test.assertTrue(stockEquals(before, stock(scene)),
                        "Unrelated hut procurement consumed stock despite the generic helper gate: "+action);
                }
                case 1 -> {
                    var permissions = scene.colony().getPermissions();
                    for (var denied : List.of(Action.OPEN_CONTAINER, Action.RIGHTCLICK_BLOCK, Action.PLACE_BLOCKS, Action.PLACE_HUTS)) {
                        permissions.setPermission(permissions.getRankOwner(), denied, false);
                        try {
                            test.assertTrue(!permissions.hasPermission(permissions.getRankOwner(), denied),
                                "The permission negative control must actually deny "+denied);
                            unchangedReview(test, scene, "Denied "+denied+" must prevent first-field procurement");
                        } finally { permissions.setPermission(permissions.getRankOwner(), denied, true); }
                    }
                }
                case 2 -> {
                    scene.worker().getCitizenData().setPaused(true);
                    try { unchangedReview(test, scene, "A paused Farmer must keep its original job and leave all stock alone"); }
                    finally { scene.worker().getCitizenData().setPaused(false); }
                }
                case 3 -> {
                    shield(scene, scene.farm(), true);
                    try { unchangedReview(test, scene, "A protected Farm must not commission a new field"); }
                    finally { shield(scene, scene.farm(), false); }
                }
                case 4 -> {
                    shield(scene, scene.forester(), true);
                    try { unchangedReview(test, scene, "A protected source must not surrender its paid logs"); }
                    finally { shield(scene, scene.forester(), false); }
                }
                case 5 -> {
                    setting(test, scene.colony(), "strategy.mode", "paused");
                    unchangedReview(test, scene, "Paused Autopilot must not start the Farmer's procurement");
                }
                case 6 -> {
                    position(scene.worker(), scene.hall().getID().south());
                    var before = stock(scene);
                    action = review(test, scene);
                    boolean collecting = action!=null && action.contains("walking to collect") && stockEquals(before, stock(scene));
                    test.assertTrue(collecting,
                        "The assigned Farmer must start collecting its own field's paid wood without remote extraction; got: "+action
                            +(collecting ? "" : "; "+failureDiagnostics(test, scene)));
                }
                case 7 -> {
                    // Deliberately position the worker at the arrival boundary.
                    // The full settlement replay, not this unit fixture, checks
                    // that native navigation completes the terrain journey.
                    position(scene.worker(), scene.forester().getID().south());
                    action = review(test, scene);
                    test.assertTrue(count(scene.sourceStock(), Items.OAK_LOG)==SOURCE_RESERVE
                        && count(scene.worker().getCitizenData().getInventory(), Items.OAK_LOG)==1
                        && count(scene.hallStock(), Items.OAK_LOG)==0,
                        "At the source, the Farmer must collect exactly one surplus log and preserve the native 64-log reserve: "+action);
                    test.assertTrue((boolean) method("HutRecipeProcurement", "mayFinishFoundingPickup", IColony.class,
                        ServerLevel.class, IBuilding.class, AbstractEntityCitizen.class)
                        .invoke(null, scene.colony(), test.getLevel(), scene.hall(), scene.worker()),
                        "The Farmer's own pending field cargo must remain eligible for its arrival callback below the generic pantry reserve");
                    test.assertTrue(genericHelper(scene)==null,
                        "A pending field errand must not promote the Farmer into a generic hut-supply worker");
                }
                case 8 -> {
                    var before = stock(scene);
                    action = review(test, scene);
                    test.assertTrue(action!=null && stockEquals(before, stock(scene))
                        && count(scene.hallStock(), Items.OAK_LOG)==0,
                        "Collected wood must remain in the distant Farmer's pockets until arrival at the Hall: "+action);
                }
                case 9 -> {
                    position(scene.worker(), scene.hall().getID().south());
                    action = review(test, scene);
                    test.assertTrue(count(scene.worker().getCitizenData().getInventory(), Items.OAK_LOG)==0
                        && count(scene.hallStock(), Items.OAK_LOG)==1 && count(scene.sourceStock(), Items.OAK_LOG)==SOURCE_RESERVE,
                        "Arrival at the Hall must deposit the same paid log exactly once: "+action);
                }
                default -> {
                    // NoAI actors need an explicit arrival at the table as well
                    // as the rack; the Hall blocks sight from its south face.
                    if (phase==10) {
                        position(scene.worker(), scene.hall().getID().east().south());
                        test.assertTrue(inReach(test, scene, scene.hall().getID()) && inReach(test, scene, scene.hall().getID().east()),
                            "The isolated fixture must stage a visible table arrival: "+arrivalDiagnostic(test, scene));
                    }
                    action = review(test, scene);
                    if (count(scene.worker().getCitizenData().getInventory(), ModBlocks.blockScarecrow.asItem())==1) {
                        assertPaidResult(test, scene);
                        finished = true;
                        test.succeed();
                    } else {
                        test.assertTrue(phase<16,
                            "The physically delivered log must fund real boards, sticks and one collected scarecrow within seven reviews: "+action+"; "+arrivalDiagnostic(test, scene));
                    }
                }
            }
            if (!finished) {
                setting(test, scene.colony(), "strategy.mode", "paused");
                test.runAfterDelay(REVIEW_INTERVAL, () -> step(test, scene, phase+1));
            }
        } catch (Throwable error) {
            finished = true;
            var cause = error;
            while (cause.getCause()!=null && cause.getCause()!=cause) { cause = cause.getCause(); }
            throw new IllegalStateException("Low-pantry native Farmer regression failed at phase "+phase+": "+cause.getMessage(), error);
        } finally {
            if (finished) { IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(), false, test.getLevel()); }
        }
    }

    private static Scene scene(GameTestHelper test) throws Exception {
        var level = test.getLevel();
        var at = test.absolutePos(new BlockPos(2,3,2));
        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "FirstFieldTest"));
        var colony = (Colony) IColonyManager.getInstance().createColony(level, at, owner, "Low-pantry first field", "Caledonia");
        boolean ready = false;
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test, colony, at);
            // Every hut anchor, worktable and positioned citizen fits inside the
            // 13 by 13 template; the prepared claimed meadow is only support.
            var hall = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, at, "fundamentals/townhall", 1);
            var forester = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutLumberjack, at.east(8), "fundamentals/lumberjack", 1);
            var builder = (BuildingBuilder) NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutBuilder, at.south(8), "fundamentals/builder", 1);
            var mine = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutMiner, at.offset(4,0,8), "fundamentals/miner", 1);
            var farm = (BuildingFarmer) NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutFarmer, at.offset(8,0,8), "agriculture/horticulture/farmer", 1);
            var home = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutHome, at.offset(4,0,4), "fundamentals/residence", 0);
            var people = new ArrayList<ICitizenData>();
            var jobs = new ArrayList<Object>();
            var workplaces = List.<IBuilding>of(builder, forester, mine, farm);
            for (var workplace : workplaces) {
                NativeStrategicGovernorGameTests.staff(test, colony, workplace, workplace.getModule(WorkerBuildingModule.class), workplace.getID().south());
                var citizen = workplace.getAllAssignedCitizen().iterator().next();
                citizen.setSaturation(20);
                citizen.getEntity().orElseThrow().setNoAi(true);
                people.add(citizen);
                jobs.add(citizen.getJob());
            }
            var order = WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD, home);
            colony.getWorkManager().addWorkOrder(order, true);
            order.setClaimedBy(builder.getID());
            builder.setWorkOrder(order);
            var job = (JobBuilder) people.getFirst().getJob();
            job.createAI();
            var ai = job.getWorkerAI();
            test.assertTrue(ai!=null && ai.getStateAI().checkTransition(new AITarget<>(ai.getState(), AIWorkerState.START_WORKING, 0))
                && ai.getState()==AIWorkerState.START_WORKING,
                "The Builder must have a real active order and a working native AI state, not be an idle helper");
            for (var entry : Map.of("planning.realisticProgression", "true", "planning.hutProcurement", "true",
                "growth.enabled", "true", "strategy.mode", "auto", "strategy.allowSpending", "true").entrySet()) {
                setting(test, colony, entry.getKey(), entry.getValue());
            }
            level.setBlockAndUpdate(hall.getID().east(), Blocks.CRAFTING_TABLE.defaultBlockState());
            var hallRack = (TileEntityRack) level.getBlockEntity(hall.getID());
            var sourceRack = (TileEntityRack) level.getBlockEntity(forester.getID());
            var reserve = forester.getModule(MinimumStockModule.class);
            test.assertTrue(reserve!=null, "The real Forester must expose its native minimum-stock module");
            reserve.addMinimumStock(new ItemStack(Items.OAK_LOG), 1);
            test.assertTrue(forester.getRequiredItemsAndAmount().entrySet().stream()
                .anyMatch(e -> e.getKey().test(new ItemStack(Items.OAK_LOG)) && e.getValue().getA()==SOURCE_RESERVE),
                "One native minimum-stock stack must reserve exactly 64 oak logs");
            // These are the complete supplied inputs. No scarecrow, sticks,
            // boards, craft output, wheat or spare unemployed adult is seeded.
            hallRack.getInventory().setStackInSlot(0, new ItemStack(Items.BREAD, PANTRY_BREAD));
            hallRack.getInventory().setStackInSlot(1, new ItemStack(Items.PUMPKIN));
            hallRack.getInventory().setStackInSlot(2, new ItemStack(Items.LEATHER));
            sourceRack.getInventory().setStackInSlot(0, new ItemStack(Items.OAK_LOG, SOURCE_RESERVE));
            sourceRack.getInventory().setStackInSlot(1, new ItemStack(Items.OAK_LOG));
            verifyRegisteredRecipes(test);
            var worker = people.getLast().getEntity().orElseThrow();
            position(worker, hall.getID().south());
            var result = new Scene(colony, hall, hallRack, forester, sourceRack, builder, order, farm, worker,
                List.copyOf(people), List.copyOf(jobs), workplaces);
            ready = true;
            return result;
        } finally {
            if (!ready) { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level); }
        }
    }

    private static void verifyRegisteredRecipes(GameTestHelper test) {
        var empty = ItemStack.EMPTY;
        assertRecipe(test, CraftingInput.of(1,1,List.of(new ItemStack(Items.OAK_LOG))), new ItemStack(Items.OAK_PLANKS,4), "minecraft");
        assertRecipe(test, CraftingInput.of(1,2,List.of(new ItemStack(Items.OAK_PLANKS),new ItemStack(Items.OAK_PLANKS))), new ItemStack(Items.STICK,4), "minecraft");
        assertRecipe(test, CraftingInput.of(3,3,List.of(empty,new ItemStack(Items.PUMPKIN),empty,
            new ItemStack(Items.STICK),new ItemStack(Items.LEATHER),new ItemStack(Items.STICK),
            empty,new ItemStack(Items.STICK),empty)), new ItemStack(ModBlocks.blockScarecrow), "minecolonies");
    }

    private static void assertRecipe(GameTestHelper test, CraftingInput input, ItemStack expected, String namespace) {
        var level = test.getLevel();
        var found = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
        test.assertTrue(found.isPresent() && found.orElseThrow().id().getNamespace().equals(namespace)
            && ItemStack.matches(found.orElseThrow().value().assemble(input, level.registryAccess()), expected)
            && found.orElseThrow().value().getRemainingItems(input).stream().allMatch(ItemStack::isEmpty),
            "The acceptance ledger requires the actual registered "+namespace+" recipe for "+expected+", without invented outputs or remainders");
    }

    private static void assertPaidResult(GameTestHelper test, Scene scene) {
        assertEmployment(test, scene);
        test.assertTrue(count(scene.sourceStock(), Items.OAK_LOG)==SOURCE_RESERVE
            && countAll(scene, Items.OAK_LOG)==SOURCE_RESERVE
            && countAll(scene, Items.OAK_PLANKS)==2 && countAll(scene, Items.STICK)==1
            && countAll(scene, Items.PUMPKIN)==0 && countAll(scene, Items.LEATHER)==0
            && countAll(scene, Items.BREAD)==PANTRY_BREAD
            && countAll(scene, ModBlocks.blockScarecrow.asItem())==1,
            "Exactly one paid log (4 boards, then 4 sticks), one pumpkin and one leather must fund one scarecrow; retain 64 source logs, 2 boards, 1 stick and all 4 bread");
        test.assertTrue(count(scene.hallStock(), ModBlocks.blockScarecrow.asItem())==0
            && count(scene.worker().getCitizenData().getInventory(), ModBlocks.blockScarecrow.asItem())==1,
            "The actual Farmer must collect the single crafted scarecrow from the Hall");
    }

    private static void assertEmployment(GameTestHelper test, Scene scene) {
        for (int i=0; i<scene.people().size(); i++) {
            test.assertTrue(scene.people().get(i).getJob()==scene.jobs().get(i)
                && scene.people().get(i).getWorkBuilding()==scene.workplaces().get(i),
                "The field errand must not change or reassign any of the four original native jobs");
        }
        test.assertTrue(scene.builder().getWorkOrder()==scene.order(), "The active Builder's original work order must remain intact");
    }

    private static Object genericHelper(Scene scene) throws Exception {
        return method("HutRecipeProcurement", "foundingSupplyWorker", IColony.class, ServerLevel.class, IBuilding.class, List.class)
            .invoke(null, scene.colony(), (ServerLevel) scene.worker().level(), scene.hall(),
                scene.people().stream().map(c -> c.getEntity().orElseThrow()).toList());
    }

    private static String review(GameTestHelper test, Scene scene) throws Exception {
        return (String) method("FoundingFarmField", "review", IColony.class, ServerLevel.class, IBuilding.class,
            TileEntityRack.class, AbstractEntityCitizen.class)
            .invoke(null, scene.colony(), test.getLevel(), scene.hall(), scene.hallRack(), scene.worker());
    }

    private static void unchangedReview(GameTestHelper test, Scene scene, String reason) throws Exception {
        var before = stock(scene);
        var action = review(test, scene);
        test.assertTrue(stockEquals(before, stock(scene)), reason+": "+action);
        assertEmployment(test, scene);
    }

    /** Read the failing scene only after the original acceptance decision. */
    private static String failureDiagnostics(GameTestHelper test, Scene scene) throws Exception {
        var level = test.getLevel();
        var region = com.backwards.colonyautopilot.api.AddonApi.Region.class;
        var zones = method("ProtectedZones", "footprintsFor", IColony.class).invoke(null, scene.colony());
        var station = method("HutRecipeProcurement", "station", IColony.class, ServerLevel.class, IBuilding.class,
            TileEntityRack.class, region, List.class).invoke(null, scene.colony(), level, scene.hall(), scene.hallRack(), null, zones);
        var stand = scene.hall().getID().south();
        var accessible = method("HutRecipeProcurement", "allowed", IColony.class, ServerLevel.class, BlockPos.class, region, List.class)
            .invoke(null, scene.colony(), level, scene.forester().getID(), null, zones);
        var shielded = method("DashboardSiteSettings", "protectedBuilding", IColony.class, BlockPos.class)
            .invoke(null, scene.colony(), scene.forester().getID());
        var kept = new ArrayList<com.minecolonies.api.crafting.ItemStorage>();
        var surplus = new ArrayList<String>();
        for (int slot=0; slot<scene.sourceStock().getSlots(); slot++) {
            var stack = scene.sourceStock().getStackInSlot(slot);
            if (!stack.isEmpty()) {
                surplus.add(slot+":"+stack+" exportable="+
                    com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman.workerRequiresItem(scene.forester(), stack, kept));
            }
        }
        var budget = Class.forName("com.backwards.colonyautopilot.TickBudget").getDeclaredField("left");
        budget.setAccessible(true);
        int before = budget.getInt(null);
        var trialType = Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement$Trial");
        var trialConstructor = trialType.getDeclaredConstructor(net.neoforged.neoforge.items.IItemHandlerModifiable.class, Map.class);
        trialConstructor.setAccessible(true);
        var trial = trialConstructor.newInstance(scene.hallRack().getInventory(), null);
        var searchType = Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement$Search");
        var searchConstructor = searchType.getDeclaredConstructor(ServerLevel.class);
        searchConstructor.setAccessible(true);
        var search = searchConstructor.newInstance(level);
        var ensure = searchType.getDeclaredMethod("ensure", trialType, ItemStack.class, java.util.Set.class, int.class);
        ensure.setAccessible(true);
        var kit = new ItemStack(ModBlocks.blockScarecrow);
        var plan = ensure.invoke(search, trial, kit, new java.util.HashSet<Item>(), 0);
        var bounded = method("HutRecipeProcurement", "foundingKitShortages", ServerLevel.class, trialType, ItemStack.class, searchType)
            .invoke(null, level, trial, kit, search);
        var missing = searchType.getDeclaredField("missing");
        missing.setAccessible(true);
        return "station="+station+", table="+level.getBlockState(scene.hall().getID().east())
            +", Hall stand="+level.getBlockState(stand)+"/"+level.getBlockState(stand.above())+" on "+level.getBlockState(stand.below())
            +", sourceAllowed="+accessible+", sourceShielded="+shielded+", nativeSource="+surplus
            +", recomputed plan="+(plan!=null)+", bounded shortages="+bounded+", raw shortages="+missing.get(search)
            +", remaining diagnostic budget="+before+"->"+budget.getInt(null);
    }

    private static void shield(Scene scene, IBuilding building, boolean enabled) throws Exception {
        method("DashboardSiteSettings", "setBuilding", IColony.class, BlockPos.class, net.minecraft.resources.ResourceLocation.class, boolean.class)
            .invoke(null, scene.colony(), building.getID(), BuiltInRegistries.BLOCK.getKey(
                ((ServerLevel) scene.worker().level()).getBlockState(building.getID()).getBlock()), enabled);
    }

    private static void setting(GameTestHelper test, IColony colony, String key, String value) {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false)==null,
            "Cannot configure first-field fixture: "+key+"="+value);
    }

    private static void position(AbstractEntityCitizen worker, BlockPos at) {
        worker.getNavigation().stop();
        worker.setDeltaMovement(Vec3.ZERO);
        worker.setPos(Vec3.atBottomCenterOf(at));
    }

    private static boolean inReach(GameTestHelper test, Scene scene, BlockPos at) throws Exception {
        return (boolean) method("HutRecipeProcurement", "inReach", ServerLevel.class, AbstractEntityCitizen.class, BlockPos.class)
            .invoke(null, test.getLevel(), scene.worker(), at);
    }

    private static String arrivalDiagnostic(GameTestHelper test, Scene scene) throws Exception {
        return "worker="+scene.worker().position()+", eyes="+scene.worker().getEyePosition()
            +", HallReach="+inReach(test, scene, scene.hall().getID())+", tableReach="+inReach(test, scene, scene.hall().getID().east())
            +", HallStock="+java.util.stream.IntStream.range(0, scene.hallStock().getSlots()).mapToObj(scene.hallStock()::getStackInSlot)
                .filter(s -> !s.isEmpty()).toList();
    }

    private static Method method(String owner, String name, Class<?>... arguments) throws Exception {
        var result = Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name, arguments);
        result.setAccessible(true);
        return result;
    }

    private static int count(IItemHandler inventory, Item item) {
        int result = 0;
        for (int slot=0; slot<inventory.getSlots(); slot++) {
            var stack = inventory.getStackInSlot(slot);
            if (stack.is(item)) { result += stack.getCount(); }
        }
        return result;
    }

    private static int countAll(Scene scene, Item item) {
        return inventories(scene).stream().mapToInt(inventory -> count(inventory, item)).sum();
    }

    private static List<IItemHandler> inventories(Scene scene) {
        var result = new ArrayList<IItemHandler>();
        var level = (ServerLevel) scene.worker().level();
        for (var building : scene.colony().getServerBuildingManager().getBuildings().values()) {
            if (level.getBlockEntity(building.getID()) instanceof TileEntityRack rack) { result.add(rack.getInventory()); }
        }
        scene.people().forEach(c -> result.add(c.getInventory()));
        return result;
    }

    private static List<ItemStack> stock(Scene scene) {
        var result = new ArrayList<ItemStack>();
        for (var inventory : inventories(scene)) {
            for (int slot=0; slot<inventory.getSlots(); slot++) { result.add(inventory.getStackInSlot(slot).copy()); }
        }
        return result;
    }

    private static boolean stockEquals(List<ItemStack> a, List<ItemStack> b) {
        if (a.size()!=b.size()) { return false; }
        for (int slot=0; slot<a.size(); slot++) { if (!ItemStack.matches(a.get(slot), b.get(slot))) { return false; } }
        return true;
    }

    private record Scene(Colony colony, IBuilding hall, TileEntityRack hallRack, IBuilding forester, TileEntityRack sourceRack,
                         BuildingBuilder builder, WorkOrderBuilding order, BuildingFarmer farm, AbstractEntityCitizen worker,
                         List<ICitizenData> people, List<Object> jobs, List<IBuilding> workplaces) {
        IItemHandler hallStock() { return hallRack.getInventory(); }
        IItemHandler sourceStock() { return sourceRack.getInventory(); }
    }
}
