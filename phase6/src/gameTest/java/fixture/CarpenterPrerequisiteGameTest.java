// GPL-3.0. Funded native subsystem setup; the one-way conversion is an explicit fixture recipe, not a user-pack replay.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.crafting.RecipeStorage;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.jobs.JobSawmill;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_carpenter_prerequisite")
@PrefixGameTestTemplate(false)
public final class CarpenterPrerequisiteGameTest
{
    private static final String RECEIPT = "colonyautopilot:carpenter_prerequisite";
    private static final String ENABLED = "planning.citizenWoodConversion";
    private enum Scenario { DELIVERY, PARTIAL_STORAGE, DUPLICATE_INTERRUPTION, OUTPUT_OVERFLOW, OUTPUT_RESTART }
    private static boolean partial(final Scenario scenario) { return scenario==Scenario.PARTIAL_STORAGE || outputScenario(scenario); }

    private static boolean outputScenario(final Scenario scenario) { return scenario==Scenario.OUTPUT_OVERFLOW || scenario==Scenario.OUTPUT_RESTART; }

    static void prepareOutputRestart(final GameTestHelper test) { open(test, Scenario.OUTPUT_RESTART); }

    @GameTest(template="colony", batch="carpenter_exact_log", timeoutTicks=10000)
    public static void waitingCarpenterConvertsPaidExactOakLogAndNativeCourierDelivers(final GameTestHelper test)
    {
        open(test, Scenario.DELIVERY);
    }

    @GameTest(template="colony", batch="carpenter_partial_storage", timeoutTicks=10000)
    public static void partialOakFullStorageAndSavedPaidReceiptConserveNativeParent(final GameTestHelper test)
    {
        open(test, Scenario.PARTIAL_STORAGE);
    }

    @GameTest(template="colony", batch="carpenter_duplicate_interruption", timeoutTicks=2400)
    public static void distinctLookingAlikeRequestsKeepTheirTokensWhenPaidWorkIsInterrupted(final GameTestHelper test)
    {
        open(test, Scenario.DUPLICATE_INTERRUPTION);
    }

    @GameTest(template="colony", batch="carpenter_output_pickup", timeoutTicks=10000)
    public static void oldPickupCannotStealCompletedCarpenterOutputFromItsOriginalDelivery(final GameTestHelper test)
    {
        open(test, Scenario.OUTPUT_OVERFLOW);
    }

    private static void open(final GameTestHelper test, final Scenario scenario)
    {
        if (StructurePacks.getStructurePack("Caledonia") == null)
        { test.runAfterDelay(5, () -> open(test, scenario)); return; }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(192+scenario.ordinal()*384,80,192));
        final var owner = FakePlayerFactory.get(level, scenario==Scenario.OUTPUT_RESTART ? new GameProfile(CarpenterRestartGameTest.OWNER, "CarpenterRestart") : new GameProfile(UUID.randomUUID(), "ExactLogFixture"));
        owner.setGameMode(GameType.SURVIVAL);
        owner.setInvulnerable(true);
        owner.setPos(Vec3.atBottomCenterOf(center.south(3)));
        final var tickets = new ArrayList<ChunkPos>();
        level.addNewPlayer(owner);
        for (int x=(center.getX()-24)>>4; x<=(center.getX()+24)>>4; x++)
        {
            for (int z=(center.getZ()-24)>>4; z<=(center.getZ()+24)>>4; z++)
            {
                final var chunk = new ChunkPos(x,z);
                if (!level.getForcedChunks().contains(chunk.toLong())) { level.setChunkForced(x,z,true); tickets.add(chunk); }
            }
        }
        class Await
        {
            int polls;
            void check()
            {
                try
                {
                    if (!com.minecolonies.api.util.WorldUtil.isEntityBlockLoaded(level, center.south(4)))
                    {
                        // The accelerated GameTest clock can consume 200 ticks
                        // before the asynchronous forced chunks become ready.
                        test.assertTrue(polls++ < 1000, "Seeded Carpenter yard did not become entity ticking");
                        test.runAfterDelay(1, this::check); return;
                    }
                    begin(test, level, center, owner, tickets, scenario);
                }
                catch (Throwable failure) { close(level, owner, tickets); throw failure(failure); }
            }
        }
        test.runAfterDelay(1, new Await()::check);
    }

    static final class Scene
    {
        final GameTestHelper test;
        final ServerLevel level;
        final IColony colony;
        final FakePlayer owner;
        final List<ChunkPos> tickets;
        final BlockPos center, rack;
        final BuildingSawmill mill;
        final IBuilding hall, warehouse;
        final ICitizenData carpenter, courier;
        final JobSawmill originalJob;
        final IToken<?> root;
        final Scenario scenario;
        final int planks;
        final long began, oldDay;
        IToken<?> parent, ingredient, otherRoot, otherParent, otherIngredient;
        boolean paid, cut, returned, nativeCraft, courierHeld, courierRoute, exchanged, tracedRequests;
        boolean outputPickupOverlap, outputGuardObserved;
        final java.util.Set<IToken<?>> outputDeliveryIds = new java.util.HashSet<>();
        long deliveredAt;
        String last = "not reviewed", lastTrace = "";

        Scene(GameTestHelper test, IColony colony, FakePlayer owner, List<ChunkPos> tickets, BlockPos center,
          BuildingSawmill mill, IBuilding hall, IBuilding warehouse, ICitizenData carpenter, ICitizenData courier,
          IToken<?> root, long oldDay, Scenario scenario)
        {
            this.test=test; this.level=test.getLevel(); this.colony=colony; this.owner=owner; this.tickets=tickets; this.center=center;
            this.mill=mill; this.hall=hall; this.warehouse=warehouse; this.carpenter=carpenter; this.courier=courier; this.root=root;
            this.rack=center.west(5).north(2);
            this.originalJob=(JobSawmill)carpenter.getJob(); this.began=level.getGameTime(); this.oldDay=oldDay;
            this.scenario=scenario; this.planks=partial(scenario)?8:4;
        }
    }

    private static void begin(GameTestHelper test, ServerLevel level, BlockPos center, FakePlayer owner, List<ChunkPos> tickets, Scenario scenario) throws Exception
    {
        final var colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Funded exact Oak log recovery", "Caledonia");
        final long oldDay=level.getDayTime();
        try
        {
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
            for (final var at : BlockPos.betweenClosed(center.offset(-24,0,-24), center.offset(24,4,24))) { level.setBlock(at,Blocks.AIR.defaultBlockState(),2); }
            level.setDayTime(2400);
            for (final String key : List.of("growth.enabled","autoupgrade.enabled","providence.enabled","research.autoResearch",
              "workshops.warehouseStock","workshops.teachRecipes","tweaks.villageGolem",ENABLED)) { setting(test,colony,key,"false"); }
            setting(test,colony,"strategy.mode","auto");
            setting(test,colony,"strategy.allowSpending","true");
            setting(test,colony,"cooperation.enabled","true");
            setting(test,colony,"cooperation.workshops","true");
            setting(test,colony,"cooperation.serverTickLimitMs","200");
            final var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center.west(14),"fundamentals/townhall",1);
            final var warehouse=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutWareHouse,center.south(10),"craftsmanship/storage/warehouse",2);
            NativeStrategicGovernorGameTests.rack(test,warehouse);
            final var depot=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutDeliveryman,center.west(10).south(8),"craftsmanship/storage/deliveryman",3);
            final var couriers=depot.getModule(BuildingModules.COURIER_WORK); couriers.setHiringMode(HiringMode.MANUAL);
            NativeStrategicGovernorGameTests.staff(test,colony,depot,couriers,depot.getID().east());
            final var courier=depot.getAllAssignedCitizen().iterator().next();
            test.assertTrue(courier.getJob() instanceof JobDeliveryman && warehouse.getModule(CourierAssignmentModule.class).assignCitizen(courier),
              "The seeded Warehouse needs a native assigned Courier");
            courier.getEntity().orElseThrow().setNoAi(true);
            courier.getInventory().setStackInSlot(0,new ItemStack(Items.BREAD,16));
            final var mill=(BuildingSawmill)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutSawmill,center,"craftsmanship/carpentry/sawmill",1);
            ((AbstractTileEntityColonyBuilding)level.getBlockEntity(center)).setSchematicCorners(center.offset(-7,-1,-7),center.offset(7,3,7));
            mill.setCorners(center.offset(-7,-1,-7),center.offset(7,3,7));
            final var workers=mill.getModule(BuildingModules.SAWMILL_WORK); workers.setHiringMode(HiringMode.MANUAL);
            NativeStrategicGovernorGameTests.staff(test,colony,mill,workers,center.south(5));
            final var carpenter=mill.getAllAssignedCitizen().iterator().next();
            test.assertTrue(carpenter.getJob() instanceof JobSawmill,"The fixture must use the original native Carpenter job");
            carpenter.getEntity().orElseThrow().setNoAi(true);
            carpenter.getInventory().setStackInSlot(0,new ItemStack(Items.BREAD,16));
            final var woodwork=IGlobalResearchTree.getInstance().getResearch(ResourceLocation.parse("minecolonies:technology"),ResourceLocation.parse("minecolonies:technology/woodwork"));
            final var effect=colony.getResearchManager().getResearchEffectIdFrom(ModBlocks.blockHutSawmill);
            woodwork.getEffects().stream().filter(e -> e.getId().equals(effect)).forEach(colony.getResearchManager().getResearchEffects()::applyEffect);
            final var crafting=mill.getModule(BuildingModules.SAWMILL_CRAFT);
            final var recipe=RecipeStorage.builder().withGridSize(3).withPrimaryOutput(new ItemStack(Items.OAK_PLANKS,4))
              .withInputs(List.of(new ItemStorage(new ItemStack(Items.OAK_LOG)))).withIntermediate(Blocks.AIR).build();
            final var recipeId=IColonyManager.getInstance().getRecipeManager().checkOrAddRecipe(recipe);
            test.assertTrue(crafting.addRecipe(recipeId) && crafting.getFirstRecipe(new ItemStack(Items.OAK_PLANKS)).getToken().equals(recipeId),
              "The native enabled recipe must require exactly one Oak LOG and produce four Oak planks");
            final var rack=center.west(5).north(2);
            level.setBlockAndUpdate(rack,ModBlocks.blockRack.defaultBlockState()); mill.registerBlockPosition(level.getBlockState(rack),rack,level);
            final var stock=((TileEntityRack)level.getBlockEntity(rack)).getInventory();
            stock.setStackInSlot(0,new ItemStack(Items.ACACIA_LOG));
            if(partial(scenario))
            {
                // Finite fixture setup: one existing Oak log funds half the real
                // two-operation native recipe. All storage blockers are seeded
                // now, then physically moved between these same inventories.
                ((TileEntityRack)level.getBlockEntity(mill.getID())).getInventory().setStackInSlot(0,new ItemStack(Items.OAK_LOG));
                for(int slot=1;slot<stock.getSlots();slot++){stock.setStackInSlot(slot,new ItemStack(Items.COBBLESTONE,64));}
                for(int slot=1;slot<carpenter.getInventory().getSlots();slot++){carpenter.getInventory().setStackInSlot(slot,new ItemStack(Items.COBBLESTONE,64));}
                ((TileEntityRack)level.getBlockEntity(hall.getID())).getInventory().setStackInSlot(0,new ItemStack(Items.DIRT,64));
            }
            test.assertTrue(BlockPos.betweenClosedStream(center.offset(-24,0,-24),center.offset(24,4,24))
              .noneMatch(at -> level.getBlockState(at).is(Blocks.STONECUTTER)),"The paid Carpenter scenario must have no placed stonecutter");
            test.assertTrue(level.getRecipeManager().getAllRecipesFor(RecipeType.STONECUTTING).stream().anyMatch(holder ->
              holder.id().equals(ResourceLocation.parse("colonyautopilot_gametest:fixture_paid_acacia_to_oak_log"))
              && holder.value().matches(new SingleRecipeInput(new ItemStack(Items.ACACIA_LOG)),level)
              && ItemStack.matches(holder.value().assemble(new SingleRecipeInput(new ItemStack(Items.ACACIA_LOG)),level.registryAccess()),new ItemStack(Items.OAK_LOG))),
              "The test requires its explicit registered paid one-way Acacia LOG to Oak LOG fixture recipe");
            final int planks=partial(scenario)?8:4;
            final var root=hall.createRequest(new Stack(new ItemStack(Items.OAK_PLANKS,planks),planks,planks),false);
            final var scene=new Scene(test,colony,owner,tickets,center,mill,hall,warehouse,carpenter,courier,root,oldDay,scenario);
            if(scenario==Scenario.DUPLICATE_INTERRUPTION)
            {
                scene.otherRoot=warehouse.createRequest(new Stack(new ItemStack(Items.OAK_PLANKS,4),4,4),false);
                test.assertTrue(!scene.otherRoot.equals(root),"The two similar-looking requests must have actual distinct native roots");
            }
            test.assertTrue(countAll(scene,Items.OAK_LOG)==(partial(scenario)?1:0)
              && countAll(scene,Items.OAK_PLANKS)==0 && countAll(scene,Items.ACACIA_LOG)==1,
              "Only the declared finite Oak/Acacia logs may fund this existing native request");
            waitForIngredient(scene,0);
        }
        catch (Throwable failure) { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level); level.setDayTime(oldDay); throw failure(failure); }
    }

    private static void waitForIngredient(Scene s,int polls)
    {
        guarded(s,() -> {
            s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
            final var root=s.colony.getRequestManager().getRequestForToken(s.root);
            final var parent=root==null?null:root.getChildren().stream().map(s.colony.getRequestManager()::getRequestForToken)
              .filter(r -> r!=null && r.getRequest() instanceof PublicCrafting).findFirst().orElse(null);
            final var leaf=parent==null?null:leaf(s,parent,0);
            if (leaf==null)
            {
                s.test.assertTrue(polls<100,"Native exact Oak LOG ingredient did not reach Player/retry: root="+root+", parent="+parent);
                s.test.runAfterDelay(2,() -> waitForIngredient(s,polls+1)); return;
            }
            s.parent=parent.getId(); s.ingredient=leaf.getId();
            s.test.assertTrue(!s.originalJob.hasTask() && s.originalJob.getTaskQueue().isEmpty()
              && s.originalJob.getAssignedTasksFromDataStore().contains(s.parent),"The same real Carpenter must own the waiting native PublicCrafting parent");
            final var input=(Stack)leaf.getRequest();
            s.test.assertTrue(input.getStack().is(Items.OAK_LOG) && input.matchNBT() && input.matchDamage()
              && input.getCount()>=1 && input.getCount()<=s.planks/4 && input.getMinimumCount()>=1,
              "The original native ingredient must retain its exact Oak LOG type and real native quantity");
            s.test.assertTrue(s.colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder.class::isInstance),
              "No Builder material bill may trigger this regression's recovery");
            if(partial(s.scenario)){partialStorage(s);return;}
            if(s.scenario==Scenario.DUPLICATE_INTERRUPTION)
            {
                final var otherRoot=s.colony.getRequestManager().getRequestForToken(s.otherRoot);
                final var otherParent=otherRoot==null?null:otherRoot.getChildren().stream().map(s.colony.getRequestManager()::getRequestForToken)
                  .filter(r->r!=null && r.getRequest() instanceof PublicCrafting).findFirst().orElse(null);
                final var otherLeaf=otherParent==null?null:leaf(s,otherParent,0);
                if(otherLeaf==null)
                {
                    s.test.assertTrue(polls<100,"Second native request did not retain its independent exact Oak ingredient: "+otherRoot);
                    s.test.runAfterDelay(2,()->waitForIngredient(s,polls+1));return;
                }
                s.otherParent=otherParent.getId();s.otherIngredient=otherLeaf.getId();
                duplicateInterruption(s);return;
            }
            review(s);
            unchanged(s,"Feature opt-out must preserve the waiting ingredient and all input");
            setting(s.test,s.colony,ENABLED,"true");
            s.carpenter.setPaused(true); review(s); unchanged(s,"A paused Carpenter must not begin conversion"); s.carpenter.setPaused(false);
            final var source=((TileEntityRack)s.level.getBlockEntity(s.rack)).getInventory();
            final var surplus=source.extractItem(0,1,false);
            review(s);
            s.test.assertTrue(!s.carpenter.getEntity().orElseThrow().getPersistentData().contains(RECEIPT) && countAll(s,Items.ACACIA_LOG)==0,
              "The missing exact-Oak request cannot create a conversion input when the source is empty");
            source.insertItem(0,surplus,false);
            final var professions=Class.forName("com.backwards.colonyautopilot.NativeProfessionTeams");
            final var constructor=professions.getDeclaredConstructor(); constructor.setAccessible(true);
            method(professions,"review",IColony.class).invoke(constructor.newInstance(),s.colony);
            assertLease(s,"workshop-request/"+s.parent.getIdentifier(),"ACTIVE",true);
            s.last=review(s);
            final var actor=s.carpenter.getEntity().orElseThrow();
            s.test.assertTrue(actor.getPersistentData().contains(RECEIPT) && countAll(s,Items.ACACIA_LOG)==1 && count(actor.getInventoryCitizen(),Items.ACACIA_LOG)==0,
              "Waiting native Carpenter did not start paid prerequisite recovery from a distant registered rack: "+trace(s));
            s.test.assertTrue(actor.position().distanceToSqr(Vec3.atCenterOf(s.rack))>16,"The collection boundary control must begin outside interaction reach");
            assertLease(s,"workshop-request/"+s.parent.getIdentifier(),"QUEUED",false);
            assertLease(s,"carpenter-prerequisite/"+s.ingredient.getIdentifier(),"ACTIVE",true);
            s.exchanged=true;
            actor.setNoAi(false);
            watch(s);
        });
    }

    private static IRequest<?> leaf(Scene s,IRequest<?> request,int depth)
    {
        if (depth>4) { return null; }
        if (!request.hasChildren() && request.getRequest() instanceof Stack input && input.getStack().is(Items.OAK_LOG)
              && (s.colony.getRequestManager().getPlayerResolver().getAllAssignedRequests().contains(request.getId())
                || s.colony.getRequestManager().getRetryingRequestResolver().getAllAssignedRequests().contains(request.getId()))) { return request; }
        for (var token:request.getChildren())
        {
            final var child=s.colony.getRequestManager().getRequestForToken(token); if(child==null){continue;}
            final var found=leaf(s,child,depth+1); if(found!=null){return found;}
        }
        return null;
    }

    /** Controlled funded boundaries; only the original DELIVERY case proves the whole walking route. */
    private static void partialStorage(Scene s) throws Exception
    {
        final var actor=s.carpenter.getEntity().orElseThrow();
        final var bag=s.carpenter.getInventory();
        final var source=((TileEntityRack)s.level.getBlockEntity(s.rack)).getInventory();
        final var hall=((TileEntityRack)s.level.getBlockEntity(s.hall.getID())).getInventory();
        final var initialTokens=tokens(s,s.root);
        final int stone=countAll(s,Items.COBBLESTONE), dirt=countAll(s,Items.DIRT);
        setting(s.test,s.colony,ENABLED,"true");
        review(s);
        s.test.assertTrue(!actor.getPersistentData().contains(RECEIPT) && count(source,Items.ACACIA_LOG)==1
          && countAll(s,Items.OAK_LOG)==1 && countAll(s,Items.OAK_PLANKS)==0,
          "A full Carpenter inventory must preserve both partial Oak supply and unpaid conversion input");
        s.test.assertTrue(tokens(s,s.root).equals(initialTokens),"Full pockets cannot replace the native root, recipe parent or ingredient tokens");
        move(s,bag,1,hall);
        offerWorkshopLease(s);
        s.last=review(s);
        s.test.assertTrue(actor.getPersistentData().getCompound(RECEIPT).getBoolean("collect") && count(source,Items.ACACIA_LOG)==1,
          "Opening one actual pocket may authorize collection but cannot withdraw a distant rack: "+trace(s));
        // NoAI positioning is a boundary fixture control, not a pathing claim.
        actor.getNavigation().stop();actor.setPos(Vec3.atBottomCenterOf(s.rack.south()));
        s.last=review(s);
        s.test.assertTrue(count(bag,Items.ACACIA_LOG)==1 && count(source,Items.ACACIA_LOG)==0 && countAll(s,Items.ACACIA_LOG)==1,
          "Collection must pay exactly one real input into the reserved pocket");
        move(s,hall,0,source); // Another legitimate stock movement occupies the emptied source slot.
        s.test.assertTrue(net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(source,new ItemStack(Items.OAK_LOG),true).getCount()==1,
          "The original return rack must really have no space for the exact Oak output");
        actor.getNavigation().stop();actor.setPos(Vec3.atBottomCenterOf(s.mill.getID().south()));
        s.last=review(s);
        s.test.assertTrue(count(bag,Items.OAK_LOG)==1 && countAll(s,Items.OAK_LOG)==2 && countAll(s,Items.ACACIA_LOG)==0,
          "The existing Oak supply plus one paid conversion must fund exactly two native recipe operations: "+trace(s));
        actor.getNavigation().stop();actor.setPos(Vec3.atBottomCenterOf(s.rack.south()));
        for(int attempt=0;attempt<4;attempt++){s.last=review(s);}
        s.test.assertTrue(actor.getPersistentData().contains(RECEIPT) && count(bag,Items.OAK_LOG)==1
          && count(source,Items.OAK_LOG)==0 && countAll(s,Items.OAK_LOG)==2 && tokens(s,s.root).equals(initialTokens),
          "A full return rack must retain the exact paid cargo and original native request tree without repaying or dropping it");
        reloadPaidState(s);
        s.carpenter.setPaused(true);
        for(int attempt=0;attempt<3;attempt++){review(s);}
        s.test.assertTrue(actor.getPersistentData().contains(RECEIPT) && count(bag,Items.OAK_LOG)==1
          && countAll(s,Items.OAK_LOG)==2 && tokens(s,s.root).equals(initialTokens),
          "Paused reloaded work must preserve paid cargo and native identity without advancing");
        s.carpenter.setPaused(false);
        review(s);
        assertLease(s,"carpenter-prerequisite/"+s.ingredient.getIdentifier(),"ACTIVE",true);
        move(s,source,0,hall);
        s.last=review(s);
        s.test.assertTrue(!actor.getPersistentData().contains(RECEIPT) && count(bag,Items.OAK_LOG)==0
          && count(source,Items.OAK_LOG)==1 && countAll(s,Items.OAK_LOG)==2 && countAll(s,Items.ACACIA_LOG)==0,
          "After real storage space opens, saved paid cargo must return exactly once: "+trace(s));
        s.test.assertTrue(countAll(s,Items.COBBLESTONE)==stone && countAll(s,Items.DIRT)==dirt,
          "Every storage blocker must also be conserved across fixture transfers and reload");
        s.test.assertTrue(s.colony.getRequestManager().getRequestForToken(s.root)!=null
          && s.colony.getRequestManager().getRequestForToken(s.parent)!=null && s.carpenter.getJob()==s.originalJob,
          "Storage recovery must retain the same native production objective and Carpenter job");
        assertLease(s,"workshop-request/"+s.parent.getIdentifier(),"ACTIVE",true);
        // The older partial-input control isolates its full-pocket boundary
        // before production. The output-overflow case retains the blockers so
        // native dumping, pickup and the original delivery must work together.
        // Neither branch moves any of the recipe's real input or output.
        if(outputScenario(s.scenario))
        {
            // Reproduce the retained two-free-pocket failure. The remaining
            // 24 seeded blocker stacks stay in the Carpenter's real pockets;
            // native dumping and the old generic pickup must recover them.
            move(s,bag,2,hall);
        }
        else
        {
            for(int slot=0;slot<bag.getSlots();slot++)
            {if(bag.getStackInSlot(slot).is(Items.COBBLESTONE)){move(s,bag,slot,s.warehouse.getItemHandlerCap());}}
        }
        s.test.assertTrue(countAll(s,Items.COBBLESTONE)==stone && countAll(s,Items.DIRT)==dirt,
          "Preparing native output space must conserve every fixture blocker");
        s.paid=true;s.cut=true;s.returned=true;s.exchanged=true;
        actor.setNoAi(false);s.courier.getEntity().orElseThrow().setNoAi(false);
        watch(s);
    }

    private static void duplicateInterruption(Scene s) throws Exception
    {
        final var manager=s.colony.getRequestManager();
        final var actor=s.carpenter.getEntity().orElseThrow();
        final var bag=s.carpenter.getInventory();
        final var source=((TileEntityRack)s.level.getBlockEntity(s.rack)).getInventory();
        s.test.assertTrue(!s.parent.equals(s.otherParent) && !s.ingredient.equals(s.otherIngredient),
          "Look-alike native requests must have distinct real production and ingredient tokens");
        final var first=tokens(s,s.root);final var second=tokens(s,s.otherRoot);
        final var firstInput=(Stack)manager.getRequestForToken(s.ingredient).getRequest();
        final var secondInput=(Stack)manager.getRequestForToken(s.otherIngredient).getRequest();
        s.test.assertTrue(ItemStack.matches(firstInput.getStack(),secondInput.getStack())
          && firstInput.getCount()==secondInput.getCount() && firstInput.getMinimumCount()==secondInput.getMinimumCount(),
          "The independent rows must genuinely look alike by exact item and requested range");
        setting(s.test,s.colony,ENABLED,"true");offerWorkshopLease(s);review(s);
        final var data=actor.getPersistentData().getCompound(RECEIPT);
        final IToken<?> selectedParent=com.minecolonies.api.colony.requestsystem.StandardFactoryController.getInstance()
          .deserializeTag(s.level.registryAccess(),data.getCompound("parent"));
        final IToken<?> selectedLeaf=com.minecolonies.api.colony.requestsystem.StandardFactoryController.getInstance()
          .deserializeTag(s.level.registryAccess(),data.getCompound("leaf"));
        final boolean choseFirst=selectedParent.equals(s.parent);
        s.test.assertTrue((choseFirst && selectedLeaf.equals(s.ingredient))
          || selectedParent.equals(s.otherParent) && selectedLeaf.equals(s.otherIngredient),
          "A paid prerequisite must bind one exact native parent/ingredient pair, never aggregate duplicate-looking rows");
        actor.getNavigation().stop();actor.setPos(Vec3.atBottomCenterOf(s.rack.south()));review(s);
        s.test.assertTrue(count(bag,Items.ACACIA_LOG)==1 && countAll(s,Items.ACACIA_LOG)==1 && countAll(s,Items.OAK_LOG)==0
          && tokens(s,s.root).equals(first) && tokens(s,s.otherRoot).equals(second),
          "One real input may be held by one receipt without creating or replacing either native request tree");
        reloadPaidState(s);
        s.carpenter.setPaused(true);review(s);s.carpenter.setPaused(false);
        final var interrupted=choseFirst?s.root:s.otherRoot;
        final var unrelated=choseFirst?s.otherRoot:s.root;
        final var unrelatedParent=choseFirst?s.otherParent:s.parent;
        final var unrelatedTokens=choseFirst?second:first;
        // Explicit fixture user cancellation: this is an interruption control,
        // never fulfillment or proof that the cancelled objective completed.
        manager.updateRequestState(interrupted,com.minecolonies.api.colony.requestsystem.request.RequestState.CANCELLED);
        s.test.assertTrue(manager.getRequestForToken(unrelated)!=null && tokens(s,unrelated).equals(unrelatedTokens)
          && s.originalJob.getAssignedTasksFromDataStore().contains(unrelatedParent),
          "Cancelling one real root must leave its duplicate-looking sibling objective assigned and unchanged");
        s.carpenter.setPaused(true);review(s);s.carpenter.setPaused(false);
        s.test.assertTrue(actor.getPersistentData().contains(RECEIPT) && count(bag,Items.ACACIA_LOG)==1,
          "Even cancelled paid cargo must remain untouched while its worker is paused");
        protectMill(s,true);review(s);protectMill(s,false);
        s.test.assertTrue(actor.getPersistentData().contains(RECEIPT) && count(bag,Items.ACACIA_LOG)==1,
          "A protected workplace must retain its paid cargo without authorizing a return trip");
        // Native queue guard control uses the existing real token. NoAI prevents
        // execution; no ingredient, request state or production progress changes.
        s.originalJob.addRequest(unrelatedParent);review(s);
        s.test.assertTrue(s.originalJob.hasTask() && actor.getPersistentData().contains(RECEIPT) && count(bag,Items.ACACIA_LOG)==1,
          "An active native task queue must defer even a cancelled receipt's return");
        s.originalJob.onTaskDeletion(unrelatedParent);
        s.test.assertTrue(s.originalJob.getAssignedTasksFromDataStore().contains(unrelatedParent),
          "Removing the fixture queue control must preserve the surviving native assignment");
        s.last=review(s);
        s.test.assertTrue(!actor.getPersistentData().contains(RECEIPT) && count(bag,Items.ACACIA_LOG)==0
          && count(source,Items.ACACIA_LOG)==1 && countAll(s,Items.ACACIA_LOG)==1 && countAll(s,Items.OAK_LOG)==0,
          "A cancelled paid prerequisite must return its unconverted cargo before the separate waiting native request can reuse it: "+trace(s));
        s.test.assertTrue(tokens(s,unrelated).equals(unrelatedTokens) && s.carpenter.getJob()==s.originalJob,
          "Returning cancelled cargo cannot delete, merge, replace or complete the surviving objective");
        s.test.assertTrue(task(s,"carpenter-prerequisite/"+selectedLeaf.getIdentifier())==null,
          "The cancelled receipt must release its own cooperative task rather than transfer it to the other request");
        review(s);
        final var next=actor.getPersistentData().getCompound(RECEIPT);
        final IToken<?> nextParent=com.minecolonies.api.colony.requestsystem.StandardFactoryController.getInstance()
          .deserializeTag(s.level.registryAccess(),next.getCompound("parent"));
        s.test.assertTrue(nextParent.equals(unrelatedParent) && !nextParent.equals(selectedParent)
          && countAll(s,Items.ACACIA_LOG)==1 && countAll(s,Items.OAK_LOG)==0 && tokens(s,unrelated).equals(unrelatedTokens),
          "Only a newly bound receipt for the surviving native parent may reuse the returned real input");
        s.test.succeed();finish(s);
    }

    private static void offerWorkshopLease(Scene s) throws Exception
    {
        final var type=Class.forName("com.backwards.colonyautopilot.NativeProfessionTeams");
        final var constructor=type.getDeclaredConstructor();constructor.setAccessible(true);
        method(type,"review",IColony.class).invoke(constructor.newInstance(),s.colony);
    }

    private static void protectMill(Scene s,boolean protect) throws Exception
    {
        method(Class.forName("com.backwards.colonyautopilot.DashboardSiteSettings"),"setBuilding",IColony.class,BlockPos.class,ResourceLocation.class,boolean.class)
          .invoke(null,s.colony,s.mill.getID(),net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutSawmill),protect);
    }

    private static java.util.Set<IToken<?>> tokens(Scene s,IToken<?> root)
    {
        final var result=new HashSet<IToken<?>>();
        final var pending=new java.util.ArrayDeque<IToken<?>>();pending.add(root);
        while(!pending.isEmpty() && result.size()<64)
        {
            final var token=pending.removeFirst();if(!result.add(token)){continue;}
            final var request=s.colony.getRequestManager().getRequestForToken(token);
            s.test.assertTrue(request!=null,"A recorded native request token disappeared unexpectedly: "+token);
            pending.addAll(request.getChildren());
        }
        return java.util.Set.copyOf(result);
    }

    private static void move(Scene s,IItemHandler source,int slot,IItemHandler destination)
    {
        final var sample=source.getStackInSlot(slot).copy();
        s.test.assertTrue(!sample.isEmpty() && net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(destination,sample,true).isEmpty(),
          "A fixture storage movement must have a real source and verified receiving space");
        final var paid=source.extractItem(slot,sample.getCount(),false);
        s.test.assertTrue(ItemStack.matches(sample,paid)
          && net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(destination,paid,false).isEmpty(),
          "Fixture storage controls must move, not copy or discard, the seeded blockers");
    }

    private static net.minecraft.nbt.CompoundTag roundTrip(net.minecraft.nbt.CompoundTag value) throws java.io.IOException
    {
        final var bytes=new java.io.ByteArrayOutputStream();net.minecraft.nbt.NbtIo.writeCompressed(value,bytes);
        return net.minecraft.nbt.NbtIo.readCompressed(new java.io.ByteArrayInputStream(bytes.toByteArray()),net.minecraft.nbt.NbtAccounter.unlimitedHeap());
    }

    private static void reloadPaidState(Scene s) throws Exception
    {
        final var actor=s.carpenter.getEntity().orElseThrow();
        final var inventory=new net.minecraft.nbt.CompoundTag();s.carpenter.getInventory().write(s.level.registryAccess(),inventory);
        final var savedInventory=roundTrip(inventory);
        final var receipt=roundTrip(actor.getPersistentData().getCompound(RECEIPT));
        final var type=Class.forName("com.backwards.colonyautopilot.CooperativeTasks");
        final var current=method(type,"get",ServerLevel.class).invoke(null,s.level);
        final var saved=(net.minecraft.nbt.CompoundTag)method(type,"save",net.minecraft.nbt.CompoundTag.class,net.minecraft.core.HolderLookup.Provider.class)
          .invoke(current,new net.minecraft.nbt.CompoundTag(),s.level.registryAccess());
        final var restored=(net.minecraft.world.level.saveddata.SavedData)method(type,"load",net.minecraft.nbt.CompoundTag.class,net.minecraft.core.HolderLookup.Provider.class)
          .invoke(null,roundTrip(saved),s.level.registryAccess());
        s.level.getDataStorage().set("colonyautopilot_cooperation",restored);
        for(int slot=0;slot<s.carpenter.getInventory().getSlots();slot++){s.carpenter.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
        s.carpenter.getInventory().read(s.level.registryAccess(),savedInventory);
        actor.getPersistentData().put(RECEIPT,receipt);
        for(final var goal:List.copyOf(actor.goalSelector.getAvailableGoals()))
        {
            if(goal.getGoal().getClass().getName().equals("com.backwards.colonyautopilot.CarpenterPrerequisite$CarryGoal"))
            {actor.goalSelector.removeGoal(goal.getGoal());}
        }
        // This reloads the native inventory, saved receipt and cooperative state.
        // The native request manager stays live; this is not a process-restart test.
    }

    private static void watch(Scene s)
    {
        guarded(s,() -> {
            s.level.setDayTime(2400); s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
            if (s.level.getGameTime()%5==0) { final var action=review(s); if(action!=null){s.last=action;} }
            final var actor=s.carpenter.getEntity().orElseThrow();
            final int input=count(actor.getInventoryCitizen(),Items.ACACIA_LOG), converted=count(actor.getInventoryCitizen(),Items.OAK_LOG);
            if(!s.returned && input>0)
            {
                s.paid=true;
                s.test.assertTrue(input==1 && countAll(s,Items.ACACIA_LOG)==1 && countAll(s,Items.OAK_LOG)==0,
                  "The paid collection must move exactly one real surplus log without a remote conversion");
            }
            if(!s.returned && converted>0)
            {
                s.cut=true;
                s.test.assertTrue(s.paid && converted==1 && countAll(s,Items.ACACIA_LOG)==0 && countAll(s,Items.OAK_LOG)==1,
                  "Only registered conversion work at the native Sawmill may turn the paid input into one exact Oak LOG");
            }
            if(!s.returned && s.cut && !actor.getPersistentData().contains(RECEIPT))
            {
                assertLease(s,"workshop-request/"+s.parent.getIdentifier(),"ACTIVE",true);
                s.test.assertTrue(task(s,"carpenter-prerequisite/"+s.ingredient.getIdentifier())==null,
                  "The paid errand must release its cooperative child claim before native crafting resumes");
                s.returned=true; s.courier.getEntity().orElseThrow().setNoAi(false);
            }
            if(!s.returned)
            {
                final var parent=s.colony.getRequestManager().getRequestForToken(s.parent);
                final var ingredient=s.colony.getRequestManager().getRequestForToken(s.ingredient);
                s.test.assertTrue(parent!=null && ingredient!=null && s.originalJob.getAssignedTasksFromDataStore().contains(s.parent),
                  "Recovery must retain the original waiting native parent and exact ingredient tokens");
            }
            if(s.originalJob.getTaskQueue().contains(s.parent) || countAll(s,Items.OAK_PLANKS)>0) { s.nativeCraft=true; }
            final var task=((JobDeliveryman)s.courier.getJob()).getCurrentTask();
            if(task!=null && task.getRequest() instanceof Delivery delivery && delivery.getStack().is(Items.OAK_PLANKS)
                  && delivery.getTarget().getInDimensionLocation().equals(s.hall.getID())) { s.courierRoute=true; }
            if(count(s.courier.getInventory(),Items.OAK_PLANKS)>0) { s.courierHeld=true; }
            s.test.assertTrue(s.carpenter.getJob()==s.originalJob && s.carpenter.getWorkBuilding()==s.mill,
              "The errand must preserve the original Carpenter and native workplace");
            if(outputScenario(s.scenario))
            {
                final var original=s.colony.getRequestManager().getRequestForToken(s.parent);
                if(original!=null && original.getState()==com.minecolonies.api.colony.requestsystem.request.RequestState.FOLLOWUP_IN_PROGRESS)
                {
                    final var pending=original.getChildren().stream().map(s.colony.getRequestManager()::getRequestForToken)
                        .filter(r->r!=null && r.getRequest() instanceof Delivery).toList();
                    if(!pending.isEmpty())
                    {
                        s.outputGuardObserved=true;
                        for(var child:pending){s.outputDeliveryIds.add(child.getId());}
                        if(task!=null && task.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup)
                        {s.outputPickupOverlap=true;}
                        final var output=new ItemStack(Items.OAK_PLANKS,8);
                        s.test.assertTrue(com.backwards.colonyautopilot.CarpenterOutputReservations.pickupAllowance(s.mill,output,8)==0,
                          "A live original native output Delivery must reserve its component-identical Carpenter output");
                        s.test.assertTrue(com.backwards.colonyautopilot.CarpenterOutputReservations.pickupAllowance(s.mill,new ItemStack(Items.COBBLESTONE,8),8)==8
                            && com.backwards.colonyautopilot.CarpenterOutputReservations.pickupAllowance(s.hall,output,8)==8,
                          "The output guard may not hold unrelated storage blockers or another workplace's stock");
                        output.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("Different owned planks"));
                        s.test.assertTrue(com.backwards.colonyautopilot.CarpenterOutputReservations.pickupAllowance(s.mill,output,8)==8,
                          "Look-alike component-distinct wood must not inherit another parcel's reservation");
                    }
                }
                s.test.assertTrue(count(s.warehouse.getItemHandlerCap(),Items.OAK_PLANKS)==0,
                  "An old generic pickup may clear blockers but cannot sweep this paid Hall output into Warehouse stock");
                if(s.scenario==Scenario.OUTPUT_RESTART && s.outputGuardObserved && s.outputPickupOverlap)
                {
                    CarpenterRestartGameTest.checkpoint(s);
                    return;
                }
            }
            final String state=trace(s);
            if(!state.equals(s.lastTrace)) { s.lastTrace=state; LogUtils.getLogger().info("[EXACT OAK LOG FIXTURE] tick {} {}",s.level.getGameTime()-s.began,state); }
            if(!s.tracedRequests && s.level.getGameTime()-s.began>4000 && countAll(s,Items.OAK_PLANKS)==s.planks)
            {
                s.tracedRequests=true;
                for(final var token:tokens(s,s.root))
                {
                    final var request=s.colony.getRequestManager().getRequestForToken(token);
                    final var demand=request.getRequest();
                    final String detail=demand instanceof Stack stack?stack.getStack()+" count="+stack.getCount()+" min="+stack.getMinimumCount():
                      demand instanceof PublicCrafting craft?craft.getStack()+" operations="+craft.getCount()+" min="+craft.getMinCount():demand.toString();
                    LogUtils.getLogger().info("[CARPENTER NATIVE REQUEST] token={} parent={} state={} detail={} deliveries={} children={}",
                      token,request.hasParent()?request.getParent():"none",request.getState(),detail,request.getDeliveries(),request.getChildren());
                }
            }
            if(count(s.hall.getItemHandlerCap(),Items.OAK_PLANKS)==s.planks)
            {
                if(s.deliveredAt==0){s.deliveredAt=s.level.getGameTime();}
                if(s.level.getGameTime()-s.deliveredAt>=100)
                {
                    s.test.assertTrue(s.paid && s.cut && s.returned && s.nativeCraft && s.courierRoute && s.courierHeld && s.exchanged,
                      "The native funded scenario must observe paid travel, exact-log conversion, parent resumption and physical Courier delivery");
                    s.test.assertTrue(countAll(s,Items.ACACIA_LOG)==0
                      && countAll(s,Items.OAK_LOG)==0 && countAll(s,Items.OAK_PLANKS)==s.planks && !actor.getPersistentData().contains(RECEIPT),
                      "The declared finite paid logs must fund exactly the native plank bill with no duplication after repeated reviews");
                    if(outputScenario(s.scenario))
                    {
                        s.test.assertTrue(s.outputGuardObserved && s.outputPickupOverlap && !s.outputDeliveryIds.isEmpty(),
                          "The regression must observe the older real Pickup overlap the original crafting Delivery");
                        s.test.assertTrue(com.backwards.colonyautopilot.CarpenterOutputReservations.pickupAllowance(s.mill,new ItemStack(Items.OAK_PLANKS,8),8)==8,
                          "Closing the real native delivery must immediately release its output reservation");
                        LogUtils.getLogger().info("[CARPENTER OUTPUT] PASS real old Pickup overlap, original parent={} native delivery children={} paid8 -> Hall8, Warehouse0",s.parent,s.outputDeliveryIds);
                    }
                    s.test.succeed(); finish(s); return;
                }
            }
            s.test.assertTrue(s.level.getGameTime()-s.began<8000,"Paid exact-Oak native recovery stalled: "+state);
            s.test.runAfterDelay(1,() -> watch(s));
        });
    }

    private static String review(Scene s) throws Exception
    {
        final var stock=new HashMap<ItemStorage,Integer>();
        for(var pos:java.util.stream.Stream.concat(java.util.stream.Stream.of(s.warehouse.getID()),s.warehouse.getContainers().stream()).distinct().toList())
        {
            s.test.assertTrue(s.level.isLoaded(pos) && s.level.getBlockEntity(pos) instanceof TileEntityRack,"Warehouse observation must be complete");
            final var inventory=((TileEntityRack)s.level.getBlockEntity(pos)).getInventory();
            for(int i=0;i<inventory.getSlots();i++) { final var stack=inventory.getStackInSlot(i); if(!stack.isEmpty()){stock.merge(new ItemStorage(stack.copyWithCount(1),false,false),stack.getCount(),Integer::sum);} }
        }
        return (String)method(Class.forName("com.backwards.colonyautopilot.CitizenWoodConversion"),"review",IColony.class,ServerLevel.class,Map.class).invoke(null,s.colony,s.level,stock);
    }

    private static Object task(Scene s,String id) throws Exception
    {
        final var type=Class.forName("com.backwards.colonyautopilot.CooperativeTasks");
        final var saved=method(type,"get",ServerLevel.class).invoke(null,s.level);
        final var ledger=method(type,"ledger",int.class).invoke(saved,s.colony.getID());
        return method(ledger.getClass(),"task",String.class).invoke(ledger,id);
    }

    private static void assertLease(Scene s,String id,String state,boolean owned) throws Exception
    {
        final var task=task(s,id);
        s.test.assertTrue(task!=null,"The real native cooperative front must exist: "+id);
        final var actual=method(task.getClass(),"state").invoke(task).toString();
        final var worker=method(task.getClass(),"worker").invoke(task);
        s.test.assertTrue(actual.equals(state) && (owned?s.carpenter.getUUID().equals(worker):worker==null),
          "Cooperative ownership must transfer atomically between this native parent and its paid prerequisite: "+id+" "+actual+" "+worker);
    }

    private static void unchanged(Scene s,String reason)
    {
        s.test.assertTrue(countAll(s,Items.ACACIA_LOG)==1 && countAll(s,Items.OAK_LOG)==0 && countAll(s,Items.OAK_PLANKS)==0
          && !s.carpenter.getEntity().orElseThrow().getPersistentData().contains(RECEIPT)
          && s.colony.getRequestManager().getRequestForToken(s.ingredient)!=null && s.originalJob.getAssignedTasksFromDataStore().contains(s.parent),reason);
    }

    private static int count(IItemHandler inventory,Item item)
    {
        int count=0; for(int i=0;i<inventory.getSlots();i++){var stack=inventory.getStackInSlot(i);if(stack.is(item)){count+=stack.getCount();}} return count;
    }

    private static int countAll(Scene s,Item item)
    {
        int total=s.colony.getCitizenManager().getCitizens().stream().mapToInt(c -> count(c.getInventory(),item)).sum();
        final var seen=new HashSet<BlockPos>();
        for(var building:s.colony.getServerBuildingManager().getBuildings().values())
        {
            for(var pos:java.util.stream.Stream.concat(java.util.stream.Stream.of(building.getID()),building.getContainers().stream()).toList())
            { if(seen.add(pos) && s.level.getBlockEntity(pos) instanceof TileEntityRack rack){total+=count(rack.getInventory(),item);} }
        }
        total+=s.level.getEntitiesOfClass(ItemEntity.class,new AABB(s.center).inflate(32),e -> e.isAlive() && e.getItem().is(item)).stream().mapToInt(e -> e.getItem().getCount()).sum();
        return total;
    }

    private static String trace(Scene s)
    {
        final var actor=s.carpenter.getEntity().orElseThrow();
        final var request=s.parent==null?null:s.colony.getRequestManager().getRequestForToken(s.parent);
        return "last="+s.last+", position="+actor.blockPosition()+", trip="+actor.getPersistentData().getCompound(RECEIPT)
          +", assigned="+s.originalJob.getAssignedTasksFromDataStore()+", queue="+s.originalJob.getTaskQueue()
          +", parent="+(request==null?"gone":request.getState())+", logs="+countAll(s,Items.ACACIA_LOG)+"/"+countAll(s,Items.OAK_LOG)
          +", planks="+countAll(s,Items.OAK_PLANKS)+", delivered="+count(s.hall.getItemHandlerCap(),Items.OAK_PLANKS)
          +", flags="+s.paid+"/"+s.cut+"/"+s.returned+"/"+s.nativeCraft+"/"+s.courierHeld
          +", courier="+s.courier.getEntity().map(e->e.blockPosition()+" "+((JobDeliveryman)s.courier.getJob()).getWorkerAI().getState()).orElse("absent")
          +", courierTask="+((JobDeliveryman)s.courier.getJob()).getCurrentTask()
          +", crafting="+s.originalJob.getWorkerAI().getState()+" "+s.originalJob.getCraftCounter()+"/"+s.originalJob.getMaxCraftingCount()
          +", plankLocations="+plankLocations(s);
    }

    private static String plankLocations(Scene s)
    {
        final var locations=new ArrayList<String>();
        for(final var citizen:s.colony.getCitizenManager().getCitizens())
        {final int amount=count(citizen.getInventory(),Items.OAK_PLANKS);if(amount>0){locations.add("citizen"+citizen.getId()+"="+amount);}}
        final var seen=new HashSet<BlockPos>();
        for(final var building:s.colony.getServerBuildingManager().getBuildings().values())
        {
            for(final var pos:java.util.stream.Stream.concat(java.util.stream.Stream.of(building.getID()),building.getContainers().stream()).toList())
            {
                if(seen.add(pos) && s.level.getBlockEntity(pos) instanceof TileEntityRack rack)
                {final int amount=count(rack.getInventory(),Items.OAK_PLANKS);if(amount>0){locations.add(pos.toShortString()+"="+amount);}}
            }
        }
        return String.join(";",locations);
    }

    private interface Checked { void run() throws Exception; }
    private static void guarded(Scene scene,Checked work)
    {
        try { work.run(); } catch(Throwable failure){LogUtils.getLogger().error("[EXACT OAK LOG FIXTURE] {}",trace(scene),failure);finish(scene);throw failure(failure);}
    }
    private static RuntimeException failure(Throwable failure)
    {
        while(failure.getCause()!=null){failure=failure.getCause();}
        return failure instanceof RuntimeException runtime?runtime:new IllegalStateException(failure);
    }
    private static Method method(Class<?> type,String name,Class<?>... types) throws Exception
    { final var method=type.getDeclaredMethod(name,types);method.setAccessible(true);return method; }
    private static void setting(GameTestHelper test,IColony colony,String key,String value)
    { final var error=ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false);test.assertTrue(error==null,"Could not set "+key+": "+error); }
    private static void finish(Scene s)
    { IColonyManager.getInstance().deleteColonyByWorld(s.colony.getID(),false,s.level);s.level.setDayTime(s.oldDay);close(s.level,s.owner,s.tickets); }
    private static void close(ServerLevel level,FakePlayer owner,List<ChunkPos> tickets)
    { level.removePlayerImmediately(owner,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);for(var chunk:tickets){level.setChunkForced(chunk.x,chunk.z,false);} }
}
