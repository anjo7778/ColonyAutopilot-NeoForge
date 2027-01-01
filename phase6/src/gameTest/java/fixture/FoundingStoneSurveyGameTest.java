// GPL-3.0. Native bounded survey fairness with declared terrain and one finite paid tool.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_hillside")
@PrefixGameTestTemplate(false)
public final class FoundingStoneSurveyGameTest {
    private static final String CURSOR="colonyautopilot:survey_stone";
    private static final String DETOURS="colonyautopilot:founding_detours";
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
                         TileEntityRack rack,AbstractEntityCitizen actor,ItemStack pick,BlockPos first,
                         BlockPos second,BlockPos payable) {}

    @GameTest(template="colony",batch="founding_stone_survey_fairness",timeoutTicks=3200)
    public static void twoDeniedSourcesCannotHideTheNextWindowsPaidStone(GameTestHelper test)throws Exception {
        start(test);
    }

    private static void start(GameTestHelper test)throws Exception {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(59520,80,32));
        // All admitted geometry is entity-ticking, independently of the natural
        // replay's separately audited loaded-versus-ticking boundary.
        for(int x=(at.getX()-96)>>4;x<=(at.getX()+96)>>4;x++){
            for(int z=(at.getZ()-96)>>4;z<=(at.getZ()+96)>>4;z++){
                level.getChunk(x,z);level.setChunkForced(x,z,true);
            }
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(5,()->{try{start(test);}catch(Exception failure){throw fail(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"StoneSurveyFixture"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Finite stone survey control","Caledonia");
        test.assertTrue(colony!=null,"The survey control requires a real native colony");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(var pos:BlockPos.betweenClosed(at.offset(-48,0,-48),at.offset(48,4,48))){
            level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        }
        // Two visibly exposed islands in window1 (east). Each is separated by
        // several water cells from all dry approach cells; no buried targets.
        for(var pos:BlockPos.betweenClosed(at.offset(28,-2,-16),at.offset(48,-1,16))){
            level.setBlockAndUpdate(pos,Blocks.WATER.defaultBlockState());
        }
        var first=at.offset(36,-1,-8);var second=at.offset(44,-1,8);var payable=at.offset(-32,-1,32);
        for(var source:List.of(first,second)){
            for(var pos:BlockPos.betweenClosed(source.offset(-2,-1,-2),source.offset(2,0,2))){
                level.setBlockAndUpdate(pos,(pos.getY()==source.getY()?Blocks.GRASS_BLOCK:Blocks.DIRT).defaultBlockState());
            }
        }
        for(var source:List.of(first,second,payable)){level.setBlockAndUpdate(source,Blocks.STONE.defaultBlockState());}
        for(var entry:Map.of("growth.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
            "strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false","autoupgrade.enabled","false").entrySet()){
            setting(test,colony,entry.getKey(),entry.getValue());
        }
        level.setDayTime(6000);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
        var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
        var rack=(TileEntityRack)level.getBlockEntity(at);
        for(int slot=0;slot<rack.getInventory().getSlots();slot++){rack.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(at.north(2)),true);
        var actor=person.getEntity().orElseThrow();actor.setPersistenceRequired();actor.setNoAi(true);person.setSaturation(20);
        for(int slot=0;slot<person.getInventory().getSlots();slot++){person.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
        // One declared input, withdrawn through the actual inventories once.
        rack.getInventory().setStackInSlot(0,new ItemStack(Items.WOODEN_PICKAXE));
        test.assertTrue(ItemHandlerHelper.insertItemStacked(person.getInventory(),rack.getInventory().extractItem(0,1,false),false).isEmpty(),
            "The finite wooden pick must physically fit in the worker inventory");
        var pick=(ItemStack)method("FoundingTimber","pickaxe",AbstractEntityCitizen.class).invoke(null,actor);
        ((EntityCitizen)actor).getCitizenAI().setTickRate(0);
        var scene=new Scene(test,level,colony,owner,hall,rack,actor,pick,first,second,payable);
        test.runAfterDelay(20,()->{
            try{
                setting(test,colony,"growth.enabled","true");
                colony.getPackageManager().getCloseSubscribers().add(owner);
                preconditions(scene);actor.setNoAi(false);new Trial(scene).start();
            }catch(Throwable failure){cleanup(scene);throw fail(failure);}
        });
    }

    private static void preconditions(Scene s)throws Exception {
        s.test().assertTrue(s.rack().getPersistentData().getInt(CURSOR)==0
            && s.actor().getPersistentData().getCompound(DETOURS).isEmpty(),
            "Begin with the actual untouched local survey and no planted deferral receipt");
        s.test().assertTrue(surfaceStones(s,0).isEmpty() && surfaceStones(s,1).equals(List.of(s.first(),s.second()))
            && surfaceStones(s,2).equals(List.of(s.payable())),
            "The native windows must contain zero, exactly two denied sources, then one payable source");
        for(var source:List.of(s.first(),s.second(),s.payable())){
            s.test().assertTrue(s.level().isPositionEntityTicking(source) && s.level().isEmptyBlock(source.above())
                && s.level().getBlockState(source.below()).isFaceSturdy(s.level(),source.below(),net.minecraft.core.Direction.UP)
                && s.pick().isCorrectToolForDrops(s.level().getBlockState(source))
                && s.colony().getServerBuildingManager().getBuildings().values().stream().noneMatch(b->b.isInBuilding(source))
                && (boolean)method("DistrictPlanning","claimedAnchor",IColony.class,ServerLevel.class,BlockPos.class)
                    .invoke(null,s.colony(),s.level(),source),
                "Every declared source must be a native eligible exposed, owned, supported stone outside buildings: "+source);
        }
        for(var source:List.of(s.first(),s.second())){
            var stand=prepare(s,source);
            var proof=stand==null?null:method("FoundingQuarryAccess","fromStand",IColony.class,ServerLevel.class,IBuilding.class,BlockPos.class)
                .invoke(null,s.colony(),s.level(),s.hall(),stand);
            s.test().assertTrue(stand==null || proof==null,"Each of the first window's two sources must actually deny dry admission");
            forget(s);
        }
        var stand=prepare(s,s.payable());
        s.test().assertTrue(stand!=null && method("FoundingQuarryAccess","fromStand",IColony.class,ServerLevel.class,IBuilding.class,BlockPos.class)
                .invoke(null,s.colony(),s.level(),s.hall(),stand)!=null,
            "The next window's real source needs both a dry outbound route and Hall return before the selection test");
        forget(s);
        s.test().assertTrue(count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0
            && count(s.rack().getInventory(),Items.COBBLESTONE)==0 && s.pick().getDamageValue()==0,
            "Read-only preconditions cannot create final cargo or wear the funded pick");
    }

    private static List<BlockPos> surfaceStones(Scene s,int window){
        int cell=(window+4)%9;var center=s.hall().getID().offset((cell%3-1)*49,0,(cell/3-1)*49);
        var found=new ArrayList<BlockPos>();
        for(int x=center.getX()-24;x<=center.getX()+24;x++)for(int z=center.getZ()-24;z<=center.getZ()+24;z++){
            if(!s.level().hasChunk(x>>4,z>>4)){continue;}
            var top=new BlockPos(x,s.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)-1,z);
            if(s.level().getBlockState(top).is(Blocks.STONE)){found.add(top);}
        }
        return found;
    }

    private static final class Trial {
        final Scene s;final long started;final List<String> reviews=new ArrayList<>();
        final java.util.function.Consumer<BlockEvent.BreakEvent> cuts;
        int nativeCuts,reviewCount;double walked;Vec3 previous;String action="initial";boolean done;
        Trial(Scene scene){s=scene;started=s.level().getGameTime();previous=s.actor().position();
            cuts=event->{if(event.getLevel()==s.level() && event.getPos().distSqr(s.hall().getID())<10000){nativeCuts++;}};}
        void start()throws Exception {
            NeoForge.EVENT_BUS.addListener(cuts);review();
            var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"stone-survey-fairness");
            audit.onObservedTick(observed->{
                try{
                    s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                    // Isolate the explicit native supply reviews from unrelated
                    // routine-food turns; no source/cargo/cursor edits occur.
                    s.rack().getPersistentData().putLong("colonyautopilot:next_forage",s.level().getGameTime()+80);
                    long elapsed=s.level().getGameTime()-started;
                    walked+=previous.distanceTo(s.actor().position());previous=s.actor().position();
                    s.test().assertTrue(s.actor().isAlive() && !s.actor().isInWater(),"The payable trip must stay alive and dry");
                    s.test().assertTrue(s.level().getBlockState(s.first()).is(Blocks.STONE) && s.level().getBlockState(s.second()).is(Blocks.STONE),
                        "Both denied visible sources must remain untouched");
                    int bag=count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE),hall=count(s.rack().getInventory(),Items.COBBLESTONE);
                    s.test().assertTrue(bag+hall<=1 && s.pick().getDamageValue()<=1 && nativeCuts<=1,
                        "Selection cannot grant or duplicate a drop, tool payment or cut");
                    if(elapsed%200==0){review();}
                    hall=count(s.rack().getInventory(),Items.COBBLESTONE);
                    if(hall==1){
                        s.test().assertTrue(nativeCuts==1 && s.pick().getDamageValue()==1 && s.level().isEmptyBlock(s.payable())
                            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0
                            && !s.actor().getPersistentData().contains("colonyautopilot:founding_log")
                            && !s.actor().getPersistentData().contains("colonyautopilot:founding_dry_cargo_hall")
                            && (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                                .invoke(null,s.level(),s.actor(),s.hall().getID()) && walked>40,
                            "The independently selected next-window source must pay one physical cut and one real Hall deposit");
                        audit.finish();done=true;
                        com.mojang.logging.LogUtils.getLogger().info("STONE SURVEY FAIRNESS PASS ticks={} reviews={} walked={} cuts=1 wear=1 deposit=1 timeline={}",
                            elapsed,reviewCount,walked,reviews);s.test().succeed();return;
                    }
                    s.test().assertTrue(elapsed<2400,"Denied sources hid the proved payable window after "+reviewCount+" reviews; last="+reviews.getLast()
                        +" bag="+bag+" hall="+hall+" cuts="+nativeCuts+" wear="+s.pick().getDamageValue()+"; full timeline in server log");
                }catch(Throwable failure){done=true;throw fail(failure);}
                finally{if(done){NeoForge.EVENT_BUS.unregister(cuts);cleanup(s);}}
            });
        }
        void review()throws Exception {
            long now=s.level().getGameTime();int before=s.rack().getPersistentData().getInt(CURSOR);
            boolean active=(boolean)method("FoundingFood","hasHarvestErrand",AbstractEntityCitizen.class,long.class).invoke(null,s.actor(),now);
            if(count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)>0){
                action=(String)method("FoundingTimber","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
                    .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());
            }else if(!active){
                // Ordinary native selection: no destination and no cursor write.
                action=(String)method("FoundingTimber","gather",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,
                    AbstractEntityCitizen.class,raw(),ItemStack.class,boolean.class)
                    .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor(),stone(),ItemStack.EMPTY,false);
            }else{action="retaining the active independently selected supply trip";}
            String row="tick="+now+" cursor="+before+"->"+s.rack().getPersistentData().getInt(CURSOR)
                +" detours="+s.actor().getPersistentData().getCompound(DETOURS)+" action="+action;
            reviews.add(row);reviewCount++;com.mojang.logging.LogUtils.getLogger().info("STONE SURVEY REVIEW {}",row);
        }
    }

    private static BlockPos prepare(Scene s,BlockPos target)throws Exception{return (BlockPos)method("WorkstationWalk","prepareDry",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,boolean.class,boolean.class).invoke(null,s.level(),s.actor(),target,false,false);}
    private static void forget(Scene s)throws Exception{method("WorkstationWalk","forgetDry",AbstractEntityCitizen.class).invoke(null,s.actor());}
    private static Class<?> raw()throws Exception{return Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");}
    private static Object stone()throws Exception{return java.util.Arrays.stream(raw().getEnumConstants()).filter(v->v.toString().equals("STONE")).findFirst().orElseThrow();}
    private static int count(IItemHandler inventory,Item item){int total=0;for(int slot=0;slot<inventory.getSlots();slot++){var stack=inventory.getStackInSlot(slot);if(stack.is(item)){total+=stack.getCount();}}return total;}
    private static void setting(GameTestHelper test,Colony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Could not set fixture option "+key);}
    private static Method method(String type,String name,Class<?>...args)throws Exception{var method=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);method.setAccessible(true);return method;}
    private static RuntimeException fail(Throwable failure){return failure instanceof RuntimeException runtime?runtime:new IllegalStateException(failure);}
    private static void cleanup(Scene s){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}
}
