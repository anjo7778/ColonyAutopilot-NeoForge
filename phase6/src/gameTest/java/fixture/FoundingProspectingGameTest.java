// GPL-3.0. Finite paid fixture, not a bare-Town-Hall or elapsed colony-growth claim.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_prospecting")
@PrefixGameTestTemplate(false)
public final class FoundingProspectingGameTest {
    private static final String RECEIPT="colonyautopilot:founding_iron_prospect";
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        BuildingBuilder builder,TileEntityRack rack,TileEntityRack destination,AbstractEntityCitizen actor,
        WorkOrderBuilding order,ItemStack wornPick,Map<BlockPos,BlockState> terrain,BlockPos hidden,BlockPos secondEntrance) {}

    @GameTest(template="colony",batch="prospecting_paid_walk",timeoutTicks=6500)
    public static void geometricStairPaysEveryCutReplacesItsToolAndDeliversTheSameNativeRackBill(GameTestHelper test)throws Exception {
        start(test,true);
    }

    @GameTest(template="colony",batch="prospecting_denials",timeoutTicks=500)
    public static void deniedCutsAndWithdrawnNativeDemandReleaseOnlyUnpaidProspectingIntent(GameTestHelper test)throws Exception {
        start(test,false);
    }

    @GameTest(template="colony",batch="prospecting_rest_gap",timeoutTicks=13000)
    public static void nativeRestAndDisabledGrowthRetainThePaidStairAcrossAnExpiredWorkLease(GameTestHelper test)throws Exception {
        start(test,true,true);
    }

    @GameTest(template="colony",batch="prospecting_distinct_episodes",timeoutTicks=10000)
    public static void aPaidLegacyLegReturnsBeforeADistinctSurfaceEpisodeFundsTheSameNativeRackBill(GameTestHelper test)throws Exception {
        start(test,true,false,true);
    }

    private static void start(GameTestHelper test,boolean walking)throws Exception {
        start(test,walking,false);
    }

    private static void start(GameTestHelper test,boolean walking,boolean restGap)throws Exception {
        start(test,walking,restGap,false);
    }

    private static void start(GameTestHelper test,boolean walking,boolean restGap,boolean episodes)throws Exception {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(episodes?43536:restGap?43024:walking?42000:42512,80,48));
        for(int x=(at.getX()-48)>>4;x<=(at.getX()+48)>>4;x++){
            for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){level.getChunk(x,z);level.setChunkForced(x,z,true);}
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(5,()->{try{start(test,walking,restGap,episodes);}catch(Exception failure){throw new IllegalStateException(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"ProspectingFixture"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Paid finite prospecting","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(var pos:BlockPos.betweenClosed(at.offset(-24,0,-24),at.offset(24,4,24))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        // These retained routes import the exact pre-episode entrance/direction
        // convention. The additional two-site case tests a newly surveyed site.
        var portal=at.west(6);
        for(var pos:BlockPos.betweenClosed(portal.offset(-3,-8,-7),portal.offset(3,-2,1))){level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());}
        var ore=portal.offset(0,-3,-3);level.setBlockAndUpdate(ore,Blocks.IRON_ORE.defaultBlockState());
        var hidden=portal.offset(-5,-4,-2);level.setBlockAndUpdate(hidden,Blocks.IRON_ORE.defaultBlockState());
        var terrain=new LinkedHashMap<BlockPos,BlockState>();
        for(var pos:List.of(portal.offset(0,-1,-1),portal.offset(0,-1,-2),portal.offset(0,-2,-2),
            portal.offset(0,-1,-3),portal.offset(0,-2,-3),ore)){terrain.put(pos,level.getBlockState(pos));}
        BlockPos second=null;
        if(episodes){
            // Explicit finite fixture geometry, independent of the ore type:
            // safe bedrock surface admits only the two declared grass portals.
            // Three overhead caps keep the second stair's approach columns out
            // of the surface-height window without blocking its real cuts.
            for(var pos:BlockPos.betweenClosed(at.offset(-40,-1,-40),at.offset(40,-1,40))){level.setBlockAndUpdate(pos,Blocks.BEDROCK.defaultBlockState());}
            level.setBlockAndUpdate(ore,Blocks.STONE.defaultBlockState());
            for(var pos:BlockPos.betweenClosed(portal.offset(-4,-5,-2),portal.offset(0,-2,2))){level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());}
            level.setBlockAndUpdate(portal.below(),Blocks.GRASS_BLOCK.defaultBlockState());
            var first=portal.west().below();level.setBlockAndUpdate(first,Blocks.GRASS_BLOCK.defaultBlockState());
            second=at.east(24);
            for(var pos:BlockPos.betweenClosed(second.offset(-1,-8,-3),second.offset(7,-2,3))){level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());}
            for(int step=0;step<=3;step++){
                level.setBlockAndUpdate(second.east(step).below(),Blocks.GRASS_BLOCK.defaultBlockState());
                if(step>0){level.setBlockAndUpdate(second.east(step).above(10),Blocks.BEDROCK.defaultBlockState());}
            }
            var nextOre=second.east(3).below(3);level.setBlockAndUpdate(nextOre,Blocks.IRON_ORE.defaultBlockState());
            terrain.clear();terrain.put(first,level.getBlockState(first));
            for(var pos:List.of(second.east().below(),second.east(2).below(),second.east(2).below(2),
                second.east(3).below(),second.east(3).below(2),nextOre)){terrain.put(pos,level.getBlockState(pos));}
        }
        for(var entry:Map.of("growth.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
            "strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false","autoupgrade.enabled","false").entrySet()){
            setting(test,colony,entry.getKey(),entry.getValue());
        }
        level.setDayTime(6000);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
        var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
        var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.south(12),"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),builder.getID().south());
        var builderPerson=builder.getAllAssignedCitizen().iterator().next();builderPerson.setPaused(true);
        builderPerson.getEntity().orElseThrow().setNoAi(true);
        var project=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.south(18),"fundamentals/residence",0);
        var order=WorkOrderBuilding.create(WorkOrderType.BUILD,project);colony.getWorkManager().addWorkOrder(order,true);
        order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(ModBlocks.blockRack),1);
        var rack=(TileEntityRack)level.getBlockEntity(at);var destination=(TileEntityRack)level.getBlockEntity(builder.getID());
        clear(rack.getInventory());clear(destination.getInventory());clear(builderPerson.getInventory());
        rack.getInventory().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,16));
        rack.getInventory().setStackInSlot(1,new ItemStack(Items.STICK,4));
        rack.getInventory().setStackInSlot(2,new ItemStack(Items.OAK_PLANKS,16));
        rack.getInventory().setStackInSlot(3,new ItemStack(Items.BREAD,8));
        rack.getInventory().setStackInSlot(4,new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("structurize:sceptergold"))));
        var legacy=new net.minecraft.nbt.CompoundTag();legacy.putLong("entrance",portal.asLong());
        // The multi-site case stages the final legacy heading to exercise a
        // bounded episode transition after one REAL paid leg, not four claimed
        // completed legs. No cuts, return or authorization are pre-recorded.
        legacy.putInt("heading",episodes?3:0);legacy.putInt("segment",0);legacy.putInt("cuts",0);legacy.putInt("maxCutsGlobal",144);
        rack.getPersistentData().put(RECEIPT,legacy);
        var table=at.east();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
        rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(at.north(2)),true);
        person.setSaturation(20);var actor=person.getEntity().orElseThrow();actor.setPersistenceRequired();clear(person.getInventory());
        var pick=new ItemStack(Items.STONE_PICKAXE);pick.setDamageValue(pick.getMaxDamage()-1);
        person.getInventory().setStackInSlot(0,pick);
        for(var citizen:colony.getCitizenManager().getCitizens()){
            ((EntityCitizen)citizen.getEntity().orElseThrow()).getCitizenAI().setTickRate(0);
        }
        var scene=new Scene(test,level,colony,owner,hall,builder,rack,destination,actor,order,pick,Map.copyOf(terrain),hidden,second);
        test.runAfterDelay(20,()->{
            try{
                setting(test,colony,"growth.enabled","true");
                for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
                    rack.getPersistentData().putLong(key,level.getGameTime()+80);
                }
                var action=supply(scene);
                test.assertTrue(rack.getPersistentData().contains("colonyautopilot:founding_iron_demand")
                    && rack.getPersistentData().getCompound(RECEIPT).contains("entrance"),
                    "The actual native Rack bill and installed nugget recipe must authorize the bounded route: "+action);
                test.assertTrue(BlockPos.of(rack.getPersistentData().getCompound(RECEIPT).getLong("entrance")).equals(at.west(6)),
                    "Import must retain the exact legacy entrance rather than rotate or replace its paid geometry: "+rack.getPersistentData().getCompound(RECEIPT));
                if(episodes){observeEpisodes(scene);}
                else if(walking){observe(scene,restGap);}
                else{denials(scene);}
            }catch(Throwable failure){cleanup(scene);throw fail(failure);}
        });
    }

    private static void observeEpisodes(Scene s){
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"distinct-paid-prospecting-episodes");
        var previous=new Vec3[]{s.actor().position()};double[] walked={0};int[] ticks={0};String[] action={"start"};
        boolean[] returnObserved={false},newSiteObserved={false};
        audit.onObservedTick(observed->{
            boolean done=false;
            try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                walked[0]+=previous[0].distanceTo(s.actor().position());previous[0]=s.actor().position();
                if(ticks[0]%20==0){action[0]=supply(s);}
                var data=s.rack().getPersistentData().getCompound(RECEIPT);
                long changed=s.terrain().keySet().stream().filter(s.level()::isEmptyBlock).count();
                s.test().assertTrue(changed==data.getInt("lifetimeCuts") && changed<=7 && s.level().getBlockState(s.hidden()).is(Blocks.IRON_ORE),
                    "Lifetime cuts must equal actual changed fixture terrain across both sites, with unrelated hidden ore untouched: "+data);
                s.test().assertTrue(s.builder().getWorkOrder()==s.order() && s.colony().getWorkManager().getWorkOrder(s.order().getID())==s.order(),
                    "The exact native order must remain registered across the episode boundary");
                if(data.getInt("episode")==0 && data.getString("phase").equals("settled")){
                    s.test().assertTrue(data.getInt("cuts")==1 && data.getInt("heading")==4 && data.contains("returnObservedAt")
                        && data.getInt("returnedBy")==s.actor().getCitizenData().getId()
                        && !s.actor().getPersistentData().contains("colonyautopilot:founding_log")
                        && (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                            .invoke(null,s.level(),s.actor(),s.hall().getID()),
                        "The actual paid legacy leg must deliver its byproduct and physically return before site2 is admitted: "+data);
                    returnObserved[0]=true;
                }
                if(data.getInt("episode")==1){
                    var history=data.getList("completedEpisodes",net.minecraft.nbt.Tag.TAG_COMPOUND);
                    var old=history.getCompound(0);
                    s.test().assertTrue(returnObserved[0] && history.size()==1 && old.getInt("cuts")==1 && old.getInt("heading")==4
                        && old.getLong("returnObservedAt")<data.getLong("startedAt") && old.getInt("returnedBy")==s.actor().getCitizenData().getId()
                        && !old.contains("completedEpisodes") && !old.contains("admittedCells")
                        && BlockPos.of(data.getLong("entrance")).equals(s.secondEntrance())
                        && data.getIntArray("directions").length==4 && data.getIntArray("directions")[0]==net.minecraft.core.Direction.EAST.get3DDataValue()
                        && data.getLongArray("admittedCells").length==2 && !data.contains("maxCutsGlobal"),
                        "Site2 must be the independent surface portal with persisted outward order and immutable prior payment/return history: "+data);
                    newSiteObserved[0]=true;
                }
                int racks=count(s.destination().getInventory(),ModBlocks.blockRack.asItem());
                if(racks==1){
                    s.test().assertTrue(newSiteObserved[0] && changed==7 && data.getInt("cuts")==6 && data.getInt("lifetimeCuts")==7
                        && s.wornPick().isEmpty() && total(s,Items.DIRT)==4 && total(s,Items.COBBLESTONE)==7
                        && total(s,Items.STICK)==2 && total(s,Items.IRON_NUGGET)==7 && total(s,Items.RAW_IRON)==0
                        && total(s,Items.IRON_INGOT)==0 && walked[0]>100,
                        "Two paid episodes must preserve all byproducts, pay replacement/furnace/Rack costs and deliver the same bill: "+data+" walked="+walked[0]+" action="+action[0]);
                    audit.finish();done=true;
                    com.mojang.logging.LogUtils.getLogger().info("PROSPECTING EPISODES PASS ticks={} walked={} episodes=2 currentCuts=6 lifetimeCuts=7 dirt=4 cobble=7 nuggets=7 paidToolReplacement=1 nativeRack=1 legacyFinalHeadingStaged=true",ticks[0],walked[0]);
                    s.test().succeed();return;
                }
                s.test().assertTrue(++ticks[0]<9500,"Two-site paid prospecting did not finish: action="+action[0]+" receipt="+data
                    +" actor="+s.actor().position()+" changed="+changed+" dirt="+total(s,Items.DIRT)+" raw="+total(s,Items.RAW_IRON));
            }catch(Throwable failure){done=true;throw fail(failure);}
            finally{if(done){cleanup(s);}}
        });
    }

    private static void observe(Scene s,boolean restGap){
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,restGap?"paused-paid-prospecting":"paid-prospecting");
        var previous=new Vec3[]{s.actor().position()};double[] walked={0};int[] ticks={0};String[] action={"start"};
        long[] restStarted={-1};boolean[] resumed={false};
        net.minecraft.nbt.CompoundTag[] beforeRest={null};
        audit.onObservedTick(observed->{
            boolean done=false;
            try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                walked[0]+=previous[0].distanceTo(s.actor().position());previous[0]=s.actor().position();
                if(restStarted[0]>=0 && !resumed[0]){
                    var retained=s.rack().getPersistentData().getCompound(RECEIPT);
                    s.test().assertTrue(retained.getInt("cuts")==1 && retained.getInt("heading")==beforeRest[0].getInt("heading")
                        && retained.getInt("segment")==beforeRest[0].getInt("segment")
                        && total(s,Items.DIRT)==1 && s.actor().getPersistentData().contains("colonyautopilot:founding_log")
                        && !current(s) && !hasErrand(s),
                        "Native rest and disabled growth must retain the paid cargo and geometry while releasing unpaid movement");
                    if(s.level().getGameTime()-restStarted[0]<5001){ticks[0]++;return;}
                    s.test().assertTrue(retained.getLong("leaseUntil")<s.level().getGameTime(),
                        "This control must cross the actual saved 4800-tick work lease without prospecting reviews");
                    var brain=((EntityCitizen)s.actor()).getCitizenAI();
                    s.test().assertTrue(brain.getState() instanceof com.minecolonies.core.entity.ai.minimal.EntityAISleep.SleepState,
                        "The native rest state must remain installed across the real elapsed review gap");
                    s.actor().getCitizenData().setPaused(false);
                    s.test().assertTrue(brain.checkTransition(new com.minecolonies.api.entity.ai.statemachine.AITarget<>(brain.getState(),
                        com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState.WORKING,0)),"Restore native work state after the controlled rest");
                    setting(s.test(),s.colony(),"growth.enabled","true");resumed[0]=true;
                }
                if(ticks[0]%20==0){action[0]=supply(s);}
                var data=s.rack().getPersistentData().getCompound(RECEIPT);
                long cut=s.terrain().entrySet().stream().filter(entry->s.level().isEmptyBlock(entry.getKey())).count();
                s.test().assertTrue(cut==data.getInt("cuts") && cut<=6 && s.level().getBlockState(s.hidden()).is(Blocks.IRON_ORE),
                    "Every recorded cut must be a changed fixed-path block; the unrelated concealed ore must remain untouched: "+data);
                s.test().assertTrue(s.builder().getWorkOrder()==s.order() && s.colony().getWorkManager().getWorkOrder(s.order().getID())==s.order(),
                    "Prospecting cannot replace, unclaim or complete the original native order");
                if(restGap && restStarted[0]<0 && cut==1){
                    // The pause begins only after a physical paid cut. Native
                    // rest and the user's growth toggle then suppress work for
                    // 5001 actual server ticks; no receipt clock is fabricated.
                    new com.minecolonies.core.entity.ai.workers.CitizenAI((EntityCitizen)s.actor());
                    var brain=((EntityCitizen)s.actor()).getCitizenAI();brain.setTickRate(0);
                    var rest=com.minecolonies.core.entity.ai.minimal.EntityAISleep.SleepState.values()[0];
                    s.test().assertTrue(brain.checkTransition(new com.minecolonies.api.entity.ai.statemachine.AITarget<>(brain.getState(),rest,0))
                        && brain.getState()==rest && !s.actor().getCitizenData().isAsleep(),"Native rest must own the state before the asleep flag");
                    s.actor().getCitizenData().setPaused(true);setting(s.test(),s.colony(),"growth.enabled","false");
                    restStarted[0]=s.level().getGameTime();beforeRest[0]=data.copy();
                    s.test().assertTrue(!current(s) && !hasErrand(s),"Expected rest must release the unpaid movement immediately");
                }
                if(resumed[0]){
                    s.test().assertTrue(data.getInt("heading")==beforeRest[0].getInt("heading") && !data.getBoolean("replan")
                        && !data.getBoolean("stalled"),
                        "An unobserved native rest/growth-disabled gap must resume the same paid heading instead of declaring a failed route: "+data+" action="+action[0]);
                }
                int racks=count(s.destination().getInventory(),ModBlocks.blockRack.asItem());
                if(racks==1){
                    s.test().assertTrue(!restGap || resumed[0],"The paused case must actually cross its native rest gap before completion");
                    s.test().assertTrue(cut==6 && s.wornPick().isEmpty() && total(s,Items.DIRT)==3 && total(s,Items.COBBLESTONE)==7
                        && total(s,Items.STICK)==2 && total(s,Items.IRON_NUGGET)==7 && total(s,Items.RAW_IRON)==0
                        && total(s,Items.IRON_INGOT)==0 && walked[0]>40,
                        "Six paid natural cuts must replace the worn pick, fund the furnace, deliver all byproducts and craft the exact Rack: cuts="+cut
                            +" walked="+walked[0]+" dirt="+total(s,Items.DIRT)+" cobble="+total(s,Items.COBBLESTONE)
                            +" sticks="+total(s,Items.STICK)+" nuggets="+total(s,Items.IRON_NUGGET)+" action="+action[0]);
                    s.test().assertTrue(!current(s),"Satisfying the exact native Rack bill must withdraw unpaid prospecting ownership");
                    audit.finish();done=true;
                    com.mojang.logging.LogUtils.getLogger().info("PROSPECTING PASS ticks={} walked={} cuts=6 dirt=3 cobble=7 nuggets=7 paidToolReplacement=1 nativeRack=1 restGap={}",ticks[0],walked[0],restGap);
                    s.test().succeed();return;
                }
                s.test().assertTrue(++ticks[0]<(restGap?12000:6000),"Paid prospecting did not finish: action="+action[0]+" receipt="+data
                    +" actor="+s.actor().position()+" cuts="+cut+" rawIron="+total(s,Items.RAW_IRON)+" ingot="+total(s,Items.IRON_INGOT)
                    +" nuggets="+total(s,Items.IRON_NUGGET)+" dirt="+total(s,Items.DIRT));
            }catch(Throwable failure){done=true;throw fail(failure);}
            finally{if(done){cleanup(s);}}
        });
    }

    private static void denials(Scene s)throws Exception {
        var actor=s.actor();var at=s.hall().getID();var first=at.west(6).north().below();
        actor.setNoAi(true);actor.setPos(Vec3.atBottomCenterOf(at.west(6)));actor.setOnGround(true);
        // Only fixture positioning precedes these synchronous denial controls.
        var before=actor.getCitizenData().getInventory().getStackInSlot(0).copy();
        int[] breaks={0};java.util.function.Consumer<BlockEvent.BreakEvent> veto=event->{
            if(event.getLevel()==s.level() && event.getPos().equals(first)){breaks[0]++;event.setCanceled(true);}
        };
        NeoForge.EVENT_BUS.addListener(veto);String action;
        try{action=supply(s);}finally{NeoForge.EVENT_BUS.unregister(veto);}
        s.test().assertTrue(breaks[0]==1 && s.level().getBlockState(first).is(Blocks.GRASS_BLOCK)
            && ItemStack.matches(before,actor.getCitizenData().getInventory().getStackInSlot(0)) && total(s,Items.DIRT)==0,
            "Native break cancellation must spend no tool, block or loot: "+action);
        var permissions=s.colony().getPermissions();permissions.setPermission(permissions.getRankOwner(),Action.BREAK_BLOCKS,false);
        try{s.test().assertTrue(!current(s) && !hasErrand(s),"Revoked native break permission must release unpaid movement");}
        finally{permissions.setPermission(permissions.getRankOwner(),Action.BREAK_BLOCKS,true);}
        s.rack().getInventory().setStackInSlot(8,new ItemStack(Items.RAW_IRON));
        s.test().assertTrue(!current(s) && !hasErrand(s),"A real native smelting input must withdraw further exploration");
        s.rack().getInventory().setStackInSlot(8,ItemStack.EMPTY);
        actor.getCitizenData().setSaturation(7);
        s.test().assertTrue(!current(s) && !hasErrand(s),"Urgent real hunger must release unpaid movement");
        actor.getCitizenData().setSaturation(20);
        s.destination().getInventory().setStackInSlot(8,new ItemStack(ModBlocks.blockRack));
        s.test().assertTrue(!current(s),"An actually stocked native product must withdraw the saved demand");
        s.destination().getInventory().setStackInSlot(8,ItemStack.EMPTY);
        // The existing receipt becomes live again only while that same unpaid bill remains.
        s.test().assertTrue(current(s),"Restored real inputs and original unpaid bill should permit the same saved geometry");
        shield(s,s.builder(),true);
        try{s.test().assertTrue(!current(s) && !hasErrand(s),"Protecting the original Builder must release unpaid prospecting");}
        finally{shield(s,s.builder(),false);}
        s.order().setClaimedBy(BlockPos.ZERO);
        s.test().assertTrue(!current(s) && !hasErrand(s),"Native unclaim must invalidate the exact saved construction demand");
        // Native unclaim clears its Builder's bill. Restore this fixture's
        // original order/bill, without manufacturing prospecting authorization.
        s.order().setClaimedBy(s.builder().getID());s.builder().setWorkOrder(s.order());
        s.builder().getModule(BuildingModules.BUILDING_RESOURCES).resetNeededResources();
        s.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(ModBlocks.blockRack),1);
        s.test().assertTrue(current(s),"The restored original unpaid native order must still match its saved demand");
        var saved=s.rack().getPersistentData().getCompound(RECEIPT).copy();
        for(int bound=0;bound<3;bound++){
            var control=saved.copy();
            // Counter staging checks the new per-episode boundary; it does not
            // claim that this fixture physically made144 cuts or four legs.
            if(bound==0){control.putInt("cuts",144);control.putInt("lifetimeCuts",144);}
            else if(bound==1){control.putInt("heading",4);}else{control.putBoolean("stalled",true);}
            s.rack().getPersistentData().put(RECEIPT,control);
            action=prospect(s);
            var retained=s.rack().getPersistentData().getCompound(RECEIPT);
            boolean lifecycle=bound==2?!current(s) && !hasErrand(s) && !retained.contains("worker") && !retained.contains("leaseUntil")
                && retained.getString("phase").equals("return_hold")
                :current(s) && hasErrand(s) && retained.getString("phase").equals("returning");
            s.test().assertTrue(lifecycle && retained.getLong("entrance")==saved.getLong("entrance") && retained.getInt("cuts")==control.getInt("cuts")
                && retained.getInt("heading")==control.getInt("heading") && s.level().getBlockState(first).is(Blocks.GRASS_BLOCK)
                && retained.getInt("lifetimeCuts")==control.getInt("lifetimeCuts") && retained.getInt("episode")==0
                && retained.getList("completedEpisodes",net.minecraft.nbt.Tag.TAG_COMPOUND).isEmpty()
                && ItemStack.matches(before,actor.getCitizenData().getInventory().getStackInSlot(0)) && total(s,Items.DIRT)==0,
                "A paid-episode bound permits only its no-cut return; a stalled retreat releases movement without erasing payment/history: control="+bound+" "+action);
            s.rack().getPersistentData().put(RECEIPT,saved.copy());
        }
        var expired=saved.copy();expired.putLong("leaseUntil",s.level().getGameTime()-1);
        s.rack().getPersistentData().put(RECEIPT,expired);
        action=prospect(s);
        var retreated=s.rack().getPersistentData().getCompound(RECEIPT).copy();
        s.test().assertTrue(retreated.getInt("heading")==1 && retreated.getInt("cuts")==0 && action.contains("returned to"),
            "An expired nonprogressing heading may retire through the already occupied real entrance without a free cut: "+action);
        retreated.putBoolean("replan",true);retreated.putLong("leaseUntil",s.level().getGameTime()-1);
        s.rack().getPersistentData().put(RECEIPT,retreated);
        action=prospect(s);
        s.test().assertTrue(s.rack().getPersistentData().getCompound(RECEIPT).getBoolean("stalled")
            && !s.rack().getPersistentData().getCompound(RECEIPT).contains("worker") && !current(s)
            && s.level().getBlockState(first).is(Blocks.GRASS_BLOCK) && action.contains("walking retreat"),
            "A second stalled retreat must stop renewing its unpaid worker: "+action);
        s.rack().getPersistentData().put(RECEIPT,saved.copy());
        var pick=actor.getCitizenData().getInventory().getStackInSlot(0);pick.setDamageValue(0);
        actor.getCitizenData().getInventory().setStackInSlot(0,ItemStack.EMPTY);
        action=prospect(s);
        s.test().assertTrue(s.level().getBlockState(first).is(Blocks.GRASS_BLOCK) && total(s,Items.DIRT)==0,
            "The explicit route cannot grant a missing suitable pickaxe or harvest without it: "+action);
        actor.getCitizenData().getInventory().setStackInSlot(0,pick);
        for(int slot=1;slot<actor.getCitizenData().getInventory().getSlots();slot++){
            actor.getCitizenData().getInventory().setStackInSlot(slot,new ItemStack(Items.DIAMOND,64));
        }
        action=prospect(s);
        s.test().assertTrue(s.level().getBlockState(first).is(Blocks.GRASS_BLOCK) && pick.getDamageValue()==0 && action.contains("inventory room"),
            "A full bag must preserve every prospective byproduct by leaving the block intact: "+action);
        for(int slot=1;slot<actor.getCitizenData().getInventory().getSlots();slot++){actor.getCitizenData().getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
        action=prospect(s);
        s.test().assertTrue(s.level().isEmptyBlock(first) && total(s,Items.DIRT)==1 && pick.getDamageValue()==1,
            "After denial controls the allowed cut must still pay its one real drop and wear: "+action);
        s.destination().getInventory().setStackInSlot(8,new ItemStack(ModBlocks.blockRack));
        s.test().assertTrue(!current(s),"Withdrawn demand must stop new cutting even while old cargo remains");
        method("FoundingProspecting","releaseUnpaid",TileEntityRack.class).invoke(null,s.rack());
        var kept=method("FoundingProspecting","leasedWorker",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack());
        s.test().assertTrue(kept==actor && actor.getPersistentData().contains("colonyautopilot:founding_log") && total(s,Items.DIRT)==1,
            "Demand withdrawal must retain the exact paid cargo owner and physical loot");
        com.mojang.logging.LogUtils.getLogger().info("PROSPECTING DENIALS PASS native event/permission/protection/order, stock/demand/hunger, staged per-episode cut/heading no-cut-return bounds, stalled/expiry retreat, tool/full inventory and retained paid cargo");
        cleanup(s);s.test().succeed();
    }

    private static boolean current(Scene s)throws Exception{return (boolean)method("FoundingProspecting","current",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class).invoke(null,s.level(),s.actor(),s.hall().getID());}
    private static String prospect(Scene s)throws Exception{return (String)method("FoundingProspecting","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class).invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());}
    private static void shield(Scene s,IBuilding building,boolean value)throws Exception{method("DashboardSiteSettings","setBuilding",IColony.class,BlockPos.class,ResourceLocation.class,boolean.class)
        .invoke(null,s.colony(),building.getID(),BuiltInRegistries.BLOCK.getKey(building.getBuildingType().getBuildingBlock()),value);}
    private static boolean hasErrand(Scene s)throws Exception{return (boolean)method("FoundingFood","hasProspectingErrand",AbstractEntityCitizen.class,long.class).invoke(null,s.actor(),s.level().getGameTime());}
    private static String supply(Scene s)throws Exception{return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());}
    private static Method method(String type,String name,Class<?>...args)throws Exception{var result=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);result.setAccessible(true);return result;}
    private static int total(Scene s,Item item){return count(s.rack().getInventory(),item)+count(s.destination().getInventory(),item)
        +s.colony().getCitizenManager().getCitizens().stream().mapToInt(person->count(person.getInventory(),item)).sum();}
    private static int count(IItemHandler bag,Item item){int total=0;for(int slot=0;slot<bag.getSlots();slot++){var stack=bag.getStackInSlot(slot);if(stack.is(item)){total+=stack.getCount();}}return total;}
    private static void clear(IItemHandlerModifiable bag){for(int slot=0;slot<bag.getSlots();slot++){bag.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid fixture setting "+key);}
    private static void cleanup(Scene s){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}
    private static RuntimeException fail(Throwable failure){com.mojang.logging.LogUtils.getLogger().error("PROSPECTING fixture failure",failure);return failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
}
