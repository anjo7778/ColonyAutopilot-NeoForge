// GPL-3.0. A finite funded route fixture reconstructed from the failed strict colony.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_founder_recovery")
@PrefixGameTestTemplate(false)
public final class FoundingQuarryParcelGameTest {
    private static final String PARCEL="colonyautopilot:first_builder_parcel";

    @GameTest(template="colony",batch="founding_quarry_paid_walk",timeoutTicks=2400)
    public static void paidParcelWalksOutOfSavedQuarryToDistantBuilder(GameTestHelper test)throws Exception {
        if(StructurePacks.getStructurePack("Caledonia")==null || !ready(test)){test.runAfterDelay(10,()->retry(test));return;}
        var scene=scene(test);
        test.assertTrue(scene.actor().blockPosition().distSqr(scene.builder().getID())>48*48,
            "This paid journey must exceed the previous local route's hard 48-block limit");
        var audit=FoundingMovementAudit.start(test,scene.colony(),true);
        var walked=new WalkState(scene.actor().position(),test.getLevel().getGameTime());
        int[] ticks={0};
        audit.onObservedTick(observed->tick(test,scene,observed,walked,ticks[0]++));
    }

    private static void tick(GameTestHelper test,Scene s,FoundingMovementAudit audit,WalkState walked,int ticks){
        boolean complete=false;
        try {
            s.level().setDayTime(6000); // Route/conservation control; the strict founding test retains its normal clock.
            s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
            if(ticks>0){
                double step=walked.previous.distanceTo(s.actor().position());
                // The independent audit samples every world tick. GameTest's first
                // delayed callback may begin more than one tick after scene setup.
                test.assertTrue(step<=1.5,"A sampled paid-cargo displacement must remain physical: "+step);
                walked.distance+=step;walked.maximum=Math.max(walked.maximum,step);
            }
            walked.previous=s.actor().position();walked.tick=s.level().getGameTime();
            if(ticks%40==0){walked.action=supply(s.colony(),s.level());}
            int carried=count(s.actor().getCitizenData().getInventory()),stored=count(s.destination().getInventory()),source=count(s.source().getInventory());
            test.assertTrue(carried+stored+source==8 && source==0,"The route must conserve its exact eight paid cobblestone at every observed tick");
            test.assertTrue(s.builder().getWorkOrder()==s.order() && s.builder().getNeededResources().values().stream()
                .anyMatch(line->line.getItemStack().is(Items.COBBLESTONE) && line.getAmount()==8),
                "Walking cannot complete or rewrite the native construction order/bill");
            if(stored==8){
                test.assertTrue(carried==0 && !s.actor().getPersistentData().contains(PARCEL) && walked.distance>50
                    && (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                        .invoke(null,s.level(),s.actor(),s.builder().getID()),
                    "The same native citizen must exit the quarry and reach the actual rack before the paid receipt settles");
                audit.finish();complete=true;
                com.mojang.logging.LogUtils.getLogger().info("[FOUNDING QUARRY PARCEL] PASS ticks={} walked={} maximumStep={} carried=0 destination=8",ticks,walked.distance,walked.maximum);
                test.succeed();return;
            }
            test.assertTrue(carried==8 && stored==0 && s.receipt().equals(s.actor().getPersistentData().getCompound(PARCEL)),
                "An in-flight physical trip must retain the same destination/order/stack receipt");
            test.assertTrue(ticks<2200,"The funded quarry parcel did not arrive: action="+walked.action+" position="+s.actor().position()
                +" navigation="+s.actor().getNavigation().getTargetPos()+" native="+((com.minecolonies.core.entity.citizen.EntityCitizen)s.actor()).getCitizenAI().getState());
        }catch(Throwable failure){complete=true;throw failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
        finally{if(complete){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}}
    }

    static boolean ready(GameTestHelper test){
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(8000,80,10));
        for(int x=(at.getX()-48)>>4;x<=(at.getX()+48)>>4;x++){
            for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){level.setChunkForced(x,z,true);}
        }
        return level.isPositionEntityTicking(at) && level.isPositionEntityTicking(at.offset(16,-1,-7));
    }

    static Scene scene(GameTestHelper test)throws Exception { return scene(test,false); }
    private static Scene scene(GameTestHelper test,boolean surface)throws Exception {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(8000,80,10));
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.randomUUID(),"QuarryParcel"));
        owner.setPos(Vec3.atBottomCenterOf(at));level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Paid quarry route","Caledonia");
        test.assertTrue(colony!=null,"The physical parcel fixture needs its native colony");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(int x=(at.getX()-48)>>4;x<=(at.getX()+48)>>4;x++){
            for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){level.setChunkForced(x,z,true);}
        }
        // Exact 7x7 columns from the 1.3.36 failed colony, offsets y=-2..+2.
        // There is a legal one-block exit north through (16,-1,-8/-9), then
        // (16,0,-10) and west. Setup ends before movement observation begins.
        String[][] columns={
            {"DGAAA", "DGAAA", "DGAAA", "DGAAA", "DGAAA", "DGAAA", "DGAAA"},
            {"DGAAA", "DGSAA", "DSSSA", "DAAAA", "DAAAA", "DSSSA", "DSSSA"},
            {"DGAAA", "DGSAA", "DSSSA", "DAAAA", "DSSSA", "DSSSA", "DSSSA"},
            {"DGAAA", "DGSAA", "DSSSA", "DAAAA", "DSAAA", "DSSSA", "DSSSA"},
            {"DGAAA", "DGSAA", "DSSSA", "DAAAA", "DAAAA", "DSSSA", "DSSSA"},
            {"DGAAA", "DGSAA", "DSSSA", "DAAAA", "DSSAA", "DSSSA", "DSSSA"},
            {"DGAAA", "DGSAA", "DSSSA", "DSAAA", "DSSAA", "DSSSA", "DSSSA"}
        };
        for(int z=0;z<7;z++){for(int x=0;x<7;x++){for(int y=0;y<5;y++){
            var block=switch(columns[z][x].charAt(y)){case 'D'->Blocks.DIRT;case 'G'->Blocks.GRASS_BLOCK;case 'S'->Blocks.STONE;default->Blocks.AIR;};
            level.setBlockAndUpdate(at.offset(x+13,y-2,z-10),block.defaultBlockState());
        }}}
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
        var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.offset(-32,0,-31),"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),at.north(2));
        var worker=builder.getAllAssignedCitizen().iterator().next();worker.setPaused(true);worker.getEntity().orElseThrow().setNoAi(true);
        worker.getEntity().orElseThrow().setPos(Vec3.atBottomCenterOf(builder.getID().south()));
        var home=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.offset(-24,0,-31),"fundamentals/residence",0);
        var order=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,home);
        colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.COBBLESTONE),8);
        var source=(TileEntityRack)level.getBlockEntity(at);var destination=(TileEntityRack)level.getBlockEntity(builder.getID());
        clear(source.getInventory());clear(destination.getInventory());source.getInventory().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,8));
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,java.util.List.of(at.south()),true);
        var actor=person.getEntity().orElseThrow();actor.setPos(Vec3.atBottomCenterOf(at.south()));person.setSaturation(20);clear(person.getInventory());
        for(var entry:java.util.Map.of("planning.realisticProgression","true","planning.hutProcurement","true","growth.enabled","true",
            "strategy.mode","auto","strategy.allowSpending","true").entrySet()){
            test.assertTrue(ColonySettings.set(colony,ColonySettings.key(entry.getKey()),entry.getValue(),"GameTest",false)==null,"Setting failed: "+entry.getKey());
        }
        for(var key:java.util.List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
            source.getPersistentData().putLong(key,level.getGameTime()+80);
        }
        if(surface){
            clear(source.getInventory());
            var feet=at.offset(16,0,10);
            for(int i=0;i<3;i++){
                level.setBlockAndUpdate(feet.offset(1,0,i-1),Blocks.STONE.defaultBlockState());
            }
            actor.setPos(Vec3.atBottomCenterOf(feet));actor.setOnGround(true);actor.setNoAi(true);actor.setPersistenceRequired();
            person.getInventory().setStackInSlot(0,new ItemStack(Items.STONE_PICKAXE));
            return new Scene(level,colony,owner,hall,builder,source,destination,actor,order,new CompoundTag());
        }
        var action=supply(colony,level);
        test.assertTrue(actor.getPersistentData().contains(PARCEL) && count(person.getInventory())==8 && count(source.getInventory())==0,
            "Initial fixture cargo must come from the real controller's finite eight-item withdrawal: "+action);
        actor.setPos(Vec3.atBottomCenterOf(at.offset(16,-1,-7)));actor.setPersistenceRequired();
        return new Scene(level,colony,owner,hall,builder,source,destination,actor,order,actor.getPersistentData().getCompound(PARCEL).copy());
    }

    static void onlyFreshPaidSurfaceCutsExtendLoad(GameTestHelper test)throws Exception {
        if(!ready(test)||StructurePacks.getStructurePack("Caledonia")==null){
            test.runAfterDelay(5,()->{try{onlyFreshPaidSurfaceCutsExtendLoad(test);}catch(Exception e){throw new IllegalStateException(e);}});return;
        }
        var s=scene(test,true);
        var actor=s.actor();
        var feet=actor.blockPosition();
        var bag=actor.getCitizenData().getInventory();
        var raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
        var stone=raw.getDeclaredField("STONE");stone.setAccessible(true);
        var harvest=method("FoundingTimber","gather",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,
            AbstractEntityCitizen.class,raw,ItemStack.class,boolean.class,BlockPos.class);
        var step=method("HutRecipeProcurement","continueQuarryLoad",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class);
        var first=harvest.invoke(null,s.colony(),s.level(),s.hall(),s.source(),actor,stone.get(null),ItemStack.EMPTY,false,feet.east());
        test.assertTrue(count(bag)==1 && bag.getStackInSlot(0).getDamageValue()==1,"Need a real surface cut and paid pick use: "+first);
        test.runAfterDelay(2,()->{
            try {
                boolean cut=(boolean)step.invoke(null,s.colony(),s.level(),s.hall(),s.source(),actor);
                test.assertTrue(cut && count(bag)==2 && bag.getStackInSlot(0).getDamageValue()==2
                    && actor.blockPosition().equals(feet) && count(s.source().getInventory())==0
                    && s.level().isEmptyBlock(feet.east().north())!=s.level().isEmptyBlock(feet.east().south()),
                    "Exactly two paid cuts from one stand, stone="+count(bag)+" cut="+cut+" actor="+actor.blockPosition()+" feet="+feet);
                actor.getCitizenData().setSaturation(5);
                test.runAfterDelay(2,()->{
                    try {
                        test.assertTrue(!(boolean)step.invoke(null,s.colony(),s.level(),s.hall(),s.source(),actor)
                            && count(bag)==2 && bag.getStackInSlot(0).getDamageValue()==2,"Hungry carrier must keep paid load and stop cutting");
                        test.succeed();
                    }catch(Exception e){throw new IllegalStateException(e);}
                    finally{IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}
                });
            }catch(Exception e){throw new IllegalStateException(e);}
        });
    }

    private static int count(net.neoforged.neoforge.items.IItemHandler bag){int n=0;for(int i=0;i<bag.getSlots();i++){var s=bag.getStackInSlot(i);if(s.is(Items.COBBLESTONE)){n+=s.getCount();}}return n;}
    private static void clear(net.neoforged.neoforge.items.IItemHandlerModifiable bag){for(int i=0;i<bag.getSlots();i++){bag.setStackInSlot(i,ItemStack.EMPTY);}}
    private static String supply(IColony colony,ServerLevel level)throws Exception{return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,colony,level);}
    private static java.lang.reflect.Method method(String type,String name,Class<?>...args)throws Exception{var m=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);m.setAccessible(true);return m;}
    private static void retry(GameTestHelper test){try{paidParcelWalksOutOfSavedQuarryToDistantBuilder(test);}catch(Exception e){throw new IllegalStateException(e);}}
    private static final class WalkState {Vec3 previous;long tick;double distance,maximum;String action;WalkState(Vec3 at,long now){previous=at;tick=now;}}
    record Scene(ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,BuildingBuilder builder,TileEntityRack source,
        TileEntityRack destination,AbstractEntityCitizen actor,com.minecolonies.core.colony.workorders.WorkOrderBuilding order,CompoundTag receipt){}
}
