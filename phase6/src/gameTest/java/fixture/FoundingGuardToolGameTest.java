// GPL-3.0. Controlled paid equipment fixtures, not a fresh-colony completion or earned-research claim.
package fixture;

import com.backwards.colonyautopilot.AutopilotConfig;
import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.FoundingFood;
import com.ldtteam.structurize.storage.StructurePacks;
import com.google.common.reflect.TypeToken;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.equipment.registry.EquipmentTypeEntry;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.research.util.ResearchConstants;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.GuardBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingGuardTower;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.guard.JobHuscarl;
import com.minecolonies.core.colony.jobs.guard.JobKnight;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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

@GameTestHolder("colonyautopilot_guard_tool")
@PrefixGameTestTemplate(false)
public final class FoundingGuardToolGameTest {
    private static final TypeToken<Tool> TOOL=TypeToken.of(Tool.class);
    private static final String BASE="com.backwards.colonyautopilot.";
    private record Scene(GameTestHelper test,Colony colony,IBuilding hall,BuildingGuardTower post,GuardBuildingModule seat,
        ICitizenData guard,AbstractEntityCitizen actor,IJob<?> job,IRequest<?> request,TileEntityRack rack,ServerPlayer owner,
        BlockPos table,List<net.minecraft.world.level.ChunkPos> chunks,long day){}

    @GameTest(template="colony",batch="guard_paid_stone",timeoutTicks=2400)
    public static void knightWalksCraftsAndReceivesOnePaidStoneSwordForItsNativeRequest(GameTestHelper test)throws Exception {
        journey(test,false);
    }

    @GameTest(template="colony",batch="guard_paid_wood",timeoutTicks=2400)
    public static void knightCanPayTheRealWoodenSwordRecipeWithoutMetalProgression(GameTestHelper test)throws Exception {
        journey(test,true);
    }

    private static void journey(GameTestHelper test,boolean wood)throws Exception {
        if(StructurePacks.getStructurePack("Caledonia")==null){test.runAfterDelay(5,()->unchecked(()->journey(test,wood)));return;}
        var s=scene(test,wood?1:0,false,true);
        var material=wood?Items.OAK_PLANKS:Items.COBBLESTONE;
        var expected=wood?Items.WOODEN_SWORD:Items.STONE_SWORD;
        s.rack().getInventory().setStackInSlot(0,new ItemStack(material,2));
        s.rack().getInventory().setStackInSlot(1,new ItemStack(Items.STICK));
        setting(s,"planning.hutProcurement","false");
        test.runAfterDelay(30,()->{
            try {
                // Finish fixture placement only after the target chunks are entity ticking.
                // No position, motion, saturation or request edits occur after this observation starts.
                s.actor().getNavigation().stop();s.actor().setPos(Vec3.atBottomCenterOf(s.hall().getID().south(8)));
                s.actor().setDeltaMovement(Vec3.ZERO);
                setting(s,"planning.hutProcurement","true");
                var start=s.actor().position();
                test.assertTrue(start.distanceToSqr(Vec3.atCenterOf(s.hall().getID()))>36,"The guard must start outside collection/crafting reach");
                var result=review(s);
                test.assertTrue(result!=null && FoundingFood.ownsMovement(s.actor()),
                    "A native Knight's real blocking weapon request must admit its own paid walking errand: "+result);
                test.assertTrue(count(s.rack().getInventory(),material)==2 && count(s.rack().getInventory(),Items.STICK)==1
                    && count(s.guard().getInventory(),expected)==0,"Remote admission cannot craft, debit or deliver the sword");
                s.actor().setNoAi(false);
                new Object(){
                    int ticks;Vec3 previous=start;double maxStep,travel;boolean sawCraft;
                    final List<String> actions=new ArrayList<>();
                    void check(){
                        boolean done=false;
                        try {
                            test.getLevel().setDayTime(3000); // Controlled daytime route, not settlement time acceleration.
                            s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                            var position=s.actor().position();var step=position.distanceTo(previous);
                            maxStep=Math.max(maxStep,step);travel+=step;previous=position;
                            test.assertTrue(step<1.25,"The paid guard route must not teleport or replace the native actor: "+step);
                            test.assertTrue(s.guard().getJob()==s.job() && s.guard().getWorkBuilding()==s.post()
                                && s.guard().getEntity().orElse(null)==s.actor(),"The original guard job, workplace and entity must survive the trip");
                            if(ticks++%5==0){var action=review(s);if(action!=null && (actions.isEmpty() || !actions.getLast().equals(action)))actions.add(action);}
                            sawCraft |= count(s.rack().getInventory(),expected)>0;
                            if(count(s.guard().getInventory(),expected)==1){
                                test.assertTrue(travel>4 && maxStep<1.25,"The guard must cover a real paid route");
                                test.assertTrue(count(s.rack().getInventory(),material)==0 && count(s.rack().getInventory(),Items.STICK)==0
                                    && count(s.rack().getInventory(),expected)==0,"Exactly the real two-material/one-stick recipe must be consumed once");
                                test.assertTrue(sawCraft || actions.stream().anyMatch(a->a.startsWith("worked on")),"The native registered recipe output must exist before collection");
                                test.assertTrue(((Tool)s.request().getRequest()).matches(new ItemStack(expected))
                                    && !nativeNeedsWeapon(s),"The unchanged native guard check must accept its physically carried weapon");
                                test.assertTrue(!s.job().getAsyncRequests().contains(s.request().getId())
                                    && (received(s.request()) || s.post().getOpenRequestsOfType(s.guard().getId(),TOOL).stream().noneMatch(r->r.getId().equals(s.request().getId()))),
                                    "Physical receipt must settle the original synchronous token, without replacing it with an assisted request");
                                var before=bag(s);
                                review(s);
                                test.assertTrue(before.equals(bag(s))
                                    && count(s.guard().getInventory(),expected)==1 && armor(s)==0,"A repeated review cannot duplicate a weapon, replace manual items or grant armor");
                                org.slf4j.LoggerFactory.getLogger("GuardToolFixture").info("GUARD_PAID_PASS item={} request={} ticks={} travel={} maxStep={} actions={}",expected,s.request().getId(),ticks,travel,maxStep,actions);
                                done=true;cleanup(s);test.succeed();return;
                            }
                            test.assertTrue(ticks<2100,"Paid guard journey stalled: position="+position+" actions="+actions+" request="+s.request().getState()+" saturation="+s.guard().getSaturation());
                            test.runAfterDelay(1,this::check);
                        } catch(Throwable failure){done=true;cleanup(s);throw failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
                    }
                }.check();
            } catch(Throwable failure){cleanup(s);throw failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
        });
    }

    @GameTest(template="colony",batch="guard_huscarl",timeoutTicks=200)
    public static void huscarlRequiresItsNativeResearchAndUsesOnlyItsRequestedBasicAxe(GameTestHelper test)throws Exception {
        var s=scene(test,2,true,false);
        try {
            s.rack().getInventory().setStackInSlot(0,new ItemStack(Items.STONE_AXE));
            var before=inventory(s,s.rack().getInventory());
            review(s);
            test.assertTrue(before.equals(inventory(s,s.rack().getInventory()))
                && count(s.guard().getInventory(),Items.STONE_AXE)==0,"A manually staged Huscarl cannot bypass its native research");
            var study=IGlobalResearchTree.getInstance().getResearch(ResourceLocation.parse("minecolonies:combat"),
                ResourceLocation.parse("minecolonies:combat/slicedanddecided"));
            test.assertTrue(study!=null,"Pinned Huscarl research must exist");
            study.getEffects().stream().filter(effect->effect.getId().equals(ResearchConstants.HUSCARL))
                .forEach(s.colony().getResearchManager().getResearchEffects()::applyEffect);
            // Explicit unlocked-job setup only; this fixture does not claim to earn the study.
            var result=review(s);
            test.assertTrue(count(s.guard().getInventory(),Items.STONE_AXE)==1 && count(s.rack().getInventory(),Items.STONE_AXE)==0
                && s.guard().getJob()==s.job() && s.guard().getJob().getClass()==JobHuscarl.class && armor(s)==0,
                "The unlocked native Huscarl must physically collect one paid compatible axe without changing jobs: "+result);
            test.succeed();
        } finally {cleanup(s);}
    }

    @GameTest(template="colony",batch="guard_authority",timeoutTicks=200)
    public static void guardPaymentPreservesDisabledManualRestCombatAndExistingEquipmentControls(GameTestHelper test)throws Exception {
        var s=scene(test,3,false,false);
        try {
            s.rack().getInventory().setStackInSlot(0,new ItemStack(Items.STONE_SWORD));
            setting(s,"strategy.enabled","true");
            for(var option:List.of("planning.hutProcurement","growth.enabled","strategy.allowSpending","strategy.allowDefense")){
                setting(s,option,"false");denied(s,"Disabled "+option);setting(s,option,"true");
            }
            setting(s,"strategy.mode","paused");denied(s,"Paused strategy");setting(s,"strategy.mode","auto");
            var protect=method("DashboardSiteSettings","setBuilding",IColony.class,BlockPos.class,ResourceLocation.class,boolean.class);
            for(var place:List.of(s.hall(),s.post())){
                var id=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(place.getBuildingType().getBuildingBlock());
                protect.invoke(null,s.colony(),place.getID(),id,true);denied(s,"Protected "+place.getBuildingDisplayName());
                protect.invoke(null,s.colony(),place.getID(),id,false);
            }
            setting(s,"workforce.enabled","true");
            var assignments=method("WorkforceAssignments","get",ServerLevel.class).invoke(null,test.getLevel());
            var employment=method("WorkforceAssignments","protect",int.class,UUID.class,boolean.class);
            employment.invoke(assignments,s.colony().getID(),s.guard().getUUID(),true);denied(s,"Protected employment");
            employment.invoke(assignments,s.colony().getID(),s.guard().getUUID(),false);
            s.guard().setPaused(true);denied(s,"Paused guard");s.guard().setPaused(false);
            s.guard().setSaturation(7.5);denied(s,"Emergency meal need");s.guard().setSaturation(20);
            new com.minecolonies.core.entity.ai.workers.CitizenAI((EntityCitizen)s.actor());
            var ai=((EntityCitizen)s.actor()).getCitizenAI();
            test.assertTrue(ai.checkTransition(new AITarget<>(ai.getState(),com.minecolonies.core.entity.ai.minimal.EntityAISleep.SleepState.FIND_BED,0))
                && (boolean)method("FoundingFood","nativeResting",AbstractEntityCitizen.class).invoke(null,s.actor()),"The native citizen must enter actual bed-search rest");
            denied(s,"Native rest owns movement");
            test.assertTrue(ai.checkTransition(new AITarget<>(ai.getState(),CitizenAIState.WORKING,0)),"The native citizen must leave rest");
            var enemy=EntityType.ZOMBIE.create(test.getLevel());s.actor().setTarget(enemy);denied(s,"Combat target owns movement");s.actor().setTarget(null);
            var manual=new ItemStack(Items.STONE_SWORD);manual.set(DataComponents.CUSTOM_NAME,Component.literal("Retained player weapon"));
            manual.setDamageValue(2);s.guard().getInventory().setStackInSlot(3,manual.copy());
            denied(s,"An already usable manually supplied weapon needs no replacement");
            test.assertTrue(ItemStack.matches(s.guard().getInventory().getStackInSlot(3),manual),"Manual equipment must remain byte-for-byte unchanged");
            test.succeed();
        } finally {cleanup(s);}
    }

    @GameTest(template="colony",batch="guard_native_authority",timeoutTicks=200)
    public static void nativeDeliveryChildrenReservedOutputAndWarehouseKeepTheirSupplyAuthority(GameTestHelper test)throws Exception {
        var s=scene(test,4,false,false);
        try {
            s.rack().getInventory().setStackInSlot(0,new ItemStack(Items.STONE_SWORD));
            var manager=s.colony().getRequestManager();
            var delivery=s.post().createRequest(new Delivery(s.hall().getLocation(),s.post().getLocation(),new ItemStack(Items.STONE_SWORD),1),false);
            var active=manager.getRequestForToken(delivery);
            test.assertTrue(active!=null && !closed(active),"The exact native competing Delivery must be open");
            denied(s,"Another matching native Delivery reserves the Hall weapon");
            s.request().addChild(delivery);active.setParent(s.request().getId());
            denied(s,"An active native child owns fulfillment even if the original fallback assignment remains visible");
            s.request().removeChildren(delivery);active.setParent(null);manager.updateRequestState(delivery,RequestState.CANCELLED);
            s.request().addDelivery(new ItemStack(Items.STONE_SWORD));
            denied(s,"A recorded native delivery cannot be replaced with another weapon");s.request().resetDeliveries();
            NativeStrategicGovernorGameTests.hut(test,s.colony(),ModBlocks.blockHutWareHouse,s.hall().getID().west(10),"craftsmanship/storage/warehouse",1);
            denied(s,"A completed native Warehouse ends this founding self-supply exception");
            test.succeed();
        } finally {cleanup(s);}
    }

    @GameTest(template="colony",batch="guard_request_limits",timeoutTicks=200)
    public static void missingMaterialsHigherTierAndAsyncArmorCannotBecomeFreeEquipment(GameTestHelper test)throws Exception {
        var s=scene(test,5,false,false);
        try {
            s.rack().getInventory().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,2));
            denied(s,"No stick or planks means the basic weapon is unfunded");
            test.getLevel().setBlockAndUpdate(s.table(),Blocks.AIR.defaultBlockState());
            s.rack().getInventory().setStackInSlot(1,new ItemStack(Items.STICK));
            denied(s,"The real worktable is absent and cannot be granted");
            test.getLevel().setBlockAndUpdate(s.table(),Blocks.CRAFTING_TABLE.defaultBlockState());
            s.colony().getRequestManager().updateRequestState(s.request().getId(),RequestState.CANCELLED);
            s.rack().getInventory().setStackInSlot(0,new ItemStack(Items.IRON_SWORD));
            s.rack().getInventory().setStackInSlot(1,new ItemStack(Items.STONE_SWORD));
            var high=s.post().createRequest(s.guard(),new Tool(ModEquipmentTypes.sword.get(),2,2),false);
            denied(s,"An explicit higher-tier Tool request cannot be rewritten to basic equipment or supplied iron by this exception");
            s.colony().getRequestManager().updateRequestState(high,RequestState.CANCELLED);
            var armor=s.post().createRequest(s.guard(),new Tool(ModEquipmentTypes.chestplate.get(),0,4),true);
            s.rack().getInventory().setStackInSlot(2,new ItemStack(Items.IRON_CHESTPLATE));
            test.assertTrue(s.job().getAsyncRequests().contains(armor),"The native armor control must really be asynchronous");
            denied(s,"Asynchronous armor upkeep has no founding weapon authority");
            test.succeed();
        } finally {cleanup(s);}
    }

    @GameTest(template="colony",batch="guard_trip_identity",timeoutTicks=200)
    public static void inFlightOwnWeaponTripRetainsOriginalJobAndExpiresWithNativeToken(GameTestHelper test)throws Exception {
        var s=scene(test,6,false,true);
        try {
            s.rack().getInventory().setStackInSlot(0,new ItemStack(Items.STONE_SWORD));
            var action=review(s);
            test.assertTrue(action!=null && FoundingFood.ownsMovement(s.actor()),"The real guard request must begin an authorized own-tool trip: "+action);
            var goal=s.actor().goalSelector.getAvailableGoals().stream().filter(entry->entry.getGoal().getClass().getSimpleName().equals("ForageTrip")).findFirst().orElseThrow().getGoal();
            var capture=method("HutRecipeProcurement","guardToolTrip",ServerLevel.class,AbstractEntityCitizen.class,IRequest.class)
                .invoke(null,test.getLevel(),s.actor(),s.request());
            test.assertTrue(capture!=null,"The trip must bind the original job and exact native token");
            var current=method("HutRecipeProcurement","guardToolTripCurrent",ServerLevel.class,AbstractEntityCitizen.class,capture.getClass());
            test.assertTrue((boolean)current.invoke(null,test.getLevel(),s.actor(),capture),"The original job/token authority must be live before cancellation");
            var constructor=capture.getClass().getDeclaredConstructor(ICitizenData.class,IJob.class,IBuilding.class,IRequest.class);constructor.setAccessible(true);
            var differentJob=constructor.newInstance(s.guard(),new JobKnight(s.guard()),s.post(),s.request());
            test.assertTrue(!(boolean)current.invoke(null,test.getLevel(),s.actor(),differentJob)
                && s.guard().getJob()==s.job(),"The same job class cannot stand in for the originally assigned native job object");
            s.colony().getRequestManager().updateRequestState(s.request().getId(),RequestState.CANCELLED);
            test.assertTrue(!goal.canUse() && !FoundingFood.ownsMovement(s.actor()),"Cancelling the original request must retire the in-flight trip");
            var complete=method("HutRecipeProcurement","completeOwnToolTrip",ServerLevel.class,AbstractEntityCitizen.class,capture.getClass());
            complete.invoke(null,test.getLevel(),s.actor(),capture);
            test.assertTrue(count(s.rack().getInventory(),Items.STONE_SWORD)==1 && count(s.guard().getInventory(),Items.STONE_SWORD)==0,
                "A cancelled token cannot acquire paid stock on its late arrival");
            test.assertTrue(!(boolean)current.invoke(null,test.getLevel(),s.actor(),capture),"The cancelled native token must stay retired even though its original job is still assigned");
            complete.invoke(null,test.getLevel(),s.actor(),capture);
            test.assertTrue(count(s.rack().getInventory(),Items.STONE_SWORD)==1 && armor(s)==0,"Late completion must retain stock and cannot grant armor");
            test.succeed();
        } finally {cleanup(s);}
    }

    @GameTest(template="colony",batch="guard_reserved_ownership",timeoutTicks=200)
    public static void nativeLeafAndCompletedReservationsAndResolverOwnershipCannotBeStolen(GameTestHelper test)throws Exception {
        var s=scene(test,7,false,false);
        try {
            var manager=(com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager)s.colony().getRequestManager();
            s.rack().getInventory().setStackInSlot(0,new ItemStack(Items.STONE_SWORD));
            // A citizen-owned root retains COMPLETED until receipt. A building-owned
            // root is immediately received by native completion and cannot model this case.
            var stack=s.post().createRequest(s.guard(),new com.minecolonies.api.colony.requestsystem.requestable.Stack(new ItemStack(Items.STONE_SWORD),1,1),false);
            var demand=manager.getRequestForToken(stack);
            test.assertTrue(demand!=null && !closed(demand) && demand.getChildren().isEmpty(),"The competing native Stack must be an open leaf");
            denied(s,"An open native Stack reserves the sole matching Hall weapon without a Delivery child");
            demand.addDelivery(new ItemStack(Items.STONE_SWORD));
            manager.updateRequestState(stack,RequestState.COMPLETED);
            test.assertTrue(demand.getState()==RequestState.COMPLETED
                && s.post().getOpenRequestsByRequestableType().values().stream().noneMatch(tokens->tokens.contains(stack))
                && s.post().getCompletedRequestsOfType(s.guard(),TypeToken.of(com.minecolonies.api.colony.requestsystem.requestable.Stack.class))
                    .stream().anyMatch(completed->completed==demand)
                && manager.getRequestIdentitiesDataStore().getIdentities().get(stack)==demand,
                "A genuinely completed native request remains registered after leaving the building's open maps");
            denied(s,"Completed native output remains reserved until its original requester receives it");
            // Reconstruct persisted cleanup boundaries with the native leaf setter;
            // this is not a claim that a completed delivery naturally cancels here.
            test.assertTrue(!demand.hasParent(),"The cleanup reconstruction must be an independent native leaf");
            for(var state:List.of(RequestState.CANCELLED,RequestState.FAILED)){
                demand.setState(manager,state);
                test.assertTrue(demand.getState()==state && !demand.getDeliveries().isEmpty()
                    && manager.getRequestIdentitiesDataStore().getIdentities().get(stack)==demand,
                    "The reconstructed "+state+" record must still own its recorded paid output");
                denied(s,state+" is not a release while recorded paid output still awaits cleanup");
            }
            demand.setState(manager,RequestState.COMPLETED);
            s.post().markRequestAsAccepted(s.guard(),stack);

            var otherTool=s.post().createRequest(new Tool(ModEquipmentTypes.sword.get(),0,4),false);
            test.assertTrue(!closed(manager.getRequestForToken(otherTool)),"The competing native Tool must be open");
            denied(s,"An open matching native Tool also reserves the same basic weapon");
            manager.updateRequestState(otherTool,RequestState.CANCELLED);

            var assignments=manager.getRequestResolverRequestAssignmentDataStore().getAssignments();
            var other=s.post().getResolvers().stream().filter(resolver->resolver!=manager.getPlayerResolver()
                && resolver!=manager.getRetryingRequestResolver()).findFirst().orElseThrow();
            var owned=assignments.computeIfAbsent(other.getId(),key->new ArrayList<>());
            test.assertTrue(!owned.contains(s.request().getId()),"The native resolver must not initially own the guard's fallback request");
            owned.add(s.request().getId());
            try {
                test.assertTrue(manager.getPlayerResolver().getAllAssignedRequests().contains(s.request().getId())
                    || manager.getRetryingRequestResolver().getAllAssignedRequests().contains(s.request().getId()),
                    "The negative control must retain a simultaneous visible fallback membership");
                denied(s,"Fallback membership cannot override another native resolver's simultaneous ownership");
            } finally {owned.remove(s.request().getId());if(owned.isEmpty()){assignments.remove(other.getId());}}
            var result=review(s);
            test.assertTrue(count(s.guard().getInventory(),Items.STONE_SWORD)==1 && count(s.rack().getInventory(),Items.STONE_SWORD)==0,
                "After actual native receipt/cancellation and sole fallback ownership, the guard may collect the same paid weapon: "+result);
            test.succeed();
        } finally {cleanup(s);}
    }

    private static Scene scene(GameTestHelper test,int index,boolean huscarl,boolean distant)throws Exception {
        var level=test.getLevel();var center=test.absolutePos(new BlockPos(22000+index*512,80,12));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"GuardPaidFixture"));
        owner.setPos(Vec3.atBottomCenterOf(center));level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,center,owner,"Paid native guard "+index,"Caledonia");
        var chunks=new ArrayList<net.minecraft.world.level.ChunkPos>();
        for(int x=(center.getX()-24)>>4;x<=(center.getX()+24)>>4;x++)for(int z=(center.getZ()-24)>>4;z<=(center.getZ()+24)>>4;z++){
            level.setChunkForced(x,z,true);chunks.add(new net.minecraft.world.level.ChunkPos(x,z));
        }
        long day=level.getDayTime();level.setDayTime(3000);
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
        for(var key:List.of("providence.enabled","providence.recruits","providence.recruitVisitors","workforce.enabled","workforce.reassign",
            "housing.enabled","growth.expansion","growth.needsDriven","autoupgrade.enabled","planning.placePrerequisites","strategy.enabled","production.enabled","planning.emergencyManagement"))
            setting(test,colony,key,"false");
        for(var key:List.of("growth.enabled","planning.hutProcurement","planning.realisticProgression","strategy.allowSpending"))setting(test,colony,key,"true");
        setting(test,colony,"strategy.mode","auto");
        test.assertTrue(AutopilotConfig.survivalMode(),"The guard fixture must run in strict Survival");
        var moveIn=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(moveIn.getValue())moveIn.trigger();
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",0);
        var post=(BuildingGuardTower)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutGuardTower,center.east(12),"military/guardtower",1);
        var entry=huscarl?ModJobs.huscarl.get():ModJobs.knight.get();
        var seat=post.getModuleMatching(GuardBuildingModule.class,module->module.getJobEntry()==entry);
        test.assertTrue(seat!=null,"The native GuardTower must expose its configured module");seat.setHiringMode(HiringMode.MANUAL);
        var guard=colony.getCitizenManager().createAndRegisterCivilianData();
        var spawn=distant?center.south(8):center.south();
        colony.getCitizenManager().spawnOrCreateCivilian(guard,level,List.of(center.south(),center.west(),center.east()),true);
        var actor=guard.getEntity().orElseThrow(()->new IllegalStateException("The native guard must spawn in the already active Hall chunk"));actor.setPos(Vec3.atBottomCenterOf(spawn));actor.setNoAi(true);guard.setSaturation(20);
        test.assertTrue(seat.assignCitizen(guard) && guard.getJob().getClass()==(huscarl?JobHuscarl.class:JobKnight.class),"Native assignment must produce the exact original guard job");
        var table=center.north();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
        var rack=(TileEntityRack)level.getBlockEntity(center);rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
        guard.getJob().createAI();
        var kind=huscarl?ModEquipmentTypes.axe.get():ModEquipmentTypes.sword.get();
        var nativeCheck=Class.forName("com.minecolonies.core.entity.ai.workers.AbstractEntityAIBasic").getDeclaredMethod("checkForToolOrWeapon",EquipmentTypeEntry.class);
        nativeCheck.setAccessible(true);
        test.assertTrue((boolean)nativeCheck.invoke(guard.getJob().getWorkerAI(),kind),"The actual native guard check must need a weapon");
        var request=post.getOpenRequestsOfType(guard.getId(),TOOL).stream().filter(r->r.getRequest().getEquipmentType()==kind).findFirst().orElseThrow();
        test.assertTrue(!guard.getJob().getAsyncRequests().contains(request.getId())
            && (colony.getRequestManager().getPlayerResolver().getAllAssignedRequests().contains(request.getId())
                || colony.getRequestManager().getRetryingRequestResolver().getAllAssignedRequests().contains(request.getId())),
            "The real synchronous native weapon request must be unresolved at Player/retry");
        colony.getPackageManager().getCloseSubscribers().add(owner);
        return new Scene(test,colony,hall,post,seat,guard,actor,guard.getJob(),request,rack,owner,table,chunks,day);
    }

    private static String review(Scene s)throws Exception {
        return (String)method("HutRecipeProcurement","foundingSpecialistTool",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,List.class)
            .invoke(null,s.colony(),s.test().getLevel(),s.hall(),s.rack(),List.of(s.actor()));
    }
    private static boolean nativeNeedsWeapon(Scene s)throws Exception {
        var nativeCheck=Class.forName("com.minecolonies.core.entity.ai.workers.AbstractEntityAIBasic").getDeclaredMethod("checkForToolOrWeapon",EquipmentTypeEntry.class);
        nativeCheck.setAccessible(true);return (boolean)nativeCheck.invoke(s.job().getWorkerAI(),((Tool)s.request().getRequest()).getEquipmentType());
    }
    private static void denied(Scene s,String reason)throws Exception {
        var level=s.test().getLevel();var before=inventory(s,s.rack().getInventory());
        var bag=bag(s);
        var result=review(s);
        s.test().assertTrue(before.equals(inventory(s,s.rack().getInventory()))
            && bag.equals(bag(s)) && s.guard().getJob()==s.job(),reason+": "+result);
    }
    private static int count(IItemHandler items,Item wanted){int result=0;for(int slot=0;slot<items.getSlots();slot++)if(items.getStackInSlot(slot).is(wanted))result+=items.getStackInSlot(slot).getCount();return result;}
    private static int armor(Scene s){int result=0;for(int slot=0;slot<s.guard().getInventory().getSlots();slot++)if(s.guard().getInventory().getStackInSlot(slot).getItem() instanceof net.minecraft.world.item.ArmorItem)result++;return result;}
    private static List<net.minecraft.nbt.Tag> inventory(Scene s,IItemHandler handler){var out=new ArrayList<net.minecraft.nbt.Tag>();for(int slot=0;slot<handler.getSlots();slot++){var stack=handler.getStackInSlot(slot);out.add(stack.isEmpty()?new net.minecraft.nbt.CompoundTag():stack.save(s.test().getLevel().registryAccess()));}return List.copyOf(out);}
    private static net.minecraft.nbt.CompoundTag bag(Scene s){var tag=new net.minecraft.nbt.CompoundTag();s.guard().getInventory().write(s.test().getLevel().registryAccess(),tag);return tag;}
    private static boolean received(IRequest<?> request){return List.of(RequestState.COMPLETED,RequestState.OVERRULED,RequestState.RECEIVED,RequestState.FINALIZING).contains(request.getState());}
    private static boolean closed(IRequest<?> request){return received(request) || List.of(RequestState.CANCELLED,RequestState.FAILED).contains(request.getState());}
    private static Method method(String owner,String name,Class<?>...parameters)throws Exception {var m=Class.forName(BASE+owner).getDeclaredMethod(name,parameters);m.setAccessible(true);return m;}
    private static void setting(Scene s,String key,String value){setting(s.test(),s.colony(),key,value);}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Could not set "+key);}
    private static void cleanup(Scene s){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.test().getLevel());s.chunks().forEach(p->s.test().getLevel().setChunkForced(p.x,p.z,false));s.test().getLevel().removePlayerImmediately(s.owner(),Entity.RemovalReason.DISCARDED);s.test().getLevel().setDayTime(s.day());}
    @FunctionalInterface private interface Checked {void run()throws Exception;}
    private static void unchecked(Checked action){try{action.run();}catch(Exception e){throw new IllegalStateException(e);}}
}
