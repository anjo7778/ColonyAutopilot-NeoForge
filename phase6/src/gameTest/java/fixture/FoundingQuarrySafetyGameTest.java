// GPL-3.0. Actual native mining, payment, movement and denial controls for surface quarry access.
package fixture;

import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_founder_recovery")
@PrefixGameTestTemplate(false)
public final class FoundingQuarrySafetyGameTest {
    private static final String PARCEL="colonyautopilot:first_builder_parcel";

    @GameTest(template="colony",batch="founding_quarry_safe_mining",timeoutTicks=300)
    public static void surfaceMiningRetainsItsLastReturnStepAndPaysForASafeCut(GameTestHelper test)throws Exception {
        if(!ready(test)){test.runAfterDelay(10,()->retry(test,3));return;}
        var s=FoundingQuarryParcelGameTest.scene(test);
        try {
            var actor=s.actor();actor.setNoAi(true);actor.getCitizenData().setSaturation(20);
            closedQuarry(test.getLevel(),quarry(s.hall()));
            var step=quarry(s.hall()).offset(15,-1,-1);
            test.getLevel().setBlockAndUpdate(step.above(),Blocks.AIR.defaultBlockState());
            test.getLevel().setBlockAndUpdate(step.above(2),Blocks.AIR.defaultBlockState());
            actor.setPos(Vec3.atBottomCenterOf(step.above()));actor.setOnGround(true);
            var rack=(TileEntityRack)test.getLevel().getBlockEntity(s.hall().getID());
            fundPickaxe(rack,actor);
            var pick=pickaxe(actor);var order=s.builder().getWorkOrder();var job=actor.getCitizenData().getJob();
            describe(s,"last return step");
            int before=count(actor.getCitizenData().getInventory());
            var blocked=gather(s.colony(),test.getLevel(),s.hall(),rack,actor,step);
            test.assertTrue(blocked!=null && blocked.contains("step intact") && test.getLevel().getBlockState(step).is(Blocks.STONE)
                && pick.getDamageValue()==0 && count(actor.getCitizenData().getInventory())==before,
                "Mining its own last return step must be refused without spending the paid tool or creating drops: "+blocked);
            var safe=quarry(s.hall()).offset(15,1,-2);
            var mined=gather(s.colony(),test.getLevel(),s.hall(),rack,actor,safe);
            test.assertTrue(mined!=null && mined.startsWith("founding adult gathered") && test.getLevel().isEmptyBlock(safe)
                && pick.getDamageValue()==1 && count(actor.getCitizenData().getInventory())==before+1
                && s.builder().getWorkOrder()==order && actor.getCitizenData().getJob()==job,
                "A proved connected surface cut must still use the real mining transaction, one tool wear and one natural cobblestone: "+mined);
            test.succeed();
        }finally{remove(s);}
    }

    @GameTest(template="colony",batch="founding_quarry_escape_walk",timeoutTicks=2400)
    public static void trappedPaidCarrierMinesTwoRealStepsAndWalksItsOriginalParcelHome(GameTestHelper test)throws Exception {
        if(!ready(test)){test.runAfterDelay(10,()->retry(test,0));return;}
        var s=FoundingQuarryParcelGameTest.scene(test);
        closedQuarry(s.level(),quarry(s.hall()));fundPickaxe(s.source(),s.actor());
        s.actor().setPos(Vec3.atBottomCenterOf(quarry(s.hall()).offset(16,-1,-1)));
        var state=new EscapeState(stones(s.level(),quarry(s.hall())),s.actor().position());
        var audit=FoundingMovementAudit.start(test,s.colony(),true);
        int[] tick={0};audit.onObservedTick(observed->escapeTick(test,s,observed,state,tick[0]++));
    }

    private static void escapeTick(GameTestHelper test,FoundingQuarryParcelGameTest.Scene s,FoundingMovementAudit audit,EscapeState state,int tick){
        boolean done=false;
        try {
            s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
            state.walked+=s.actor().position().distanceTo(state.previous);state.previous=s.actor().position();
            if(tick%40==0){state.action=supply(s.colony(),s.level());}
            int mined=state.initialStone-stones(s.level(),quarry(s.hall()));
            int carried=count(s.actor().getCitizenData().getInventory()),delivered=count(s.destination().getInventory());
            test.assertTrue(mined>=0 && mined<=2 && carried+delivered+count(s.source().getInventory())==8+mined,
                "Each escape block must produce only its real natural loot while the original eight paid items remain conserved: tick="+tick+" mined="+mined+" carried="+carried+" delivered="+delivered+" source="+count(s.source().getInventory())+" action="+state.action+" position="+s.actor().position());
            test.assertTrue(pickaxe(s.actor()).getDamageValue()==mined && s.builder().getWorkOrder()==s.order(),
                "Every real escape cut must spend one paid tool wear and preserve the original native order");
            if(delivered==8){
                test.assertTrue(mined==2 && carried==2 && !s.actor().getPersistentData().contains(PARCEL) && state.walked>50
                    && s.actor().getPersistentData().getInt("colonyautopilot:founding_cargo_count")==2,
                    "The original parcel must settle once after a physical two-cut escape, retaining the two additional mined blocks");
                audit.finish();done=true;
                com.mojang.logging.LogUtils.getLogger().info("[FOUNDING QUARRY ESCAPE] PASS ticks={} walked={} mined=2 toolWear=2 parcel=8 retainedLoot=2",tick,state.walked);
                test.succeed();return;
            }
            test.assertTrue(delivered==0 && s.receipt().equals(s.actor().getPersistentData().getCompound(PARCEL)),
                "Legal escape work cannot replace or reduce the in-flight parcel receipt");
            test.assertTrue(tick<2200,"Paid quarry escape did not finish: "+state.action+" position="+s.actor().position()+" mined="+mined);
        }catch(Throwable failure){done=true;throw failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
        finally{if(done){remove(s);}}
    }

    @GameTest(template="colony",batch="founding_quarry_escape_denied",timeoutTicks=300)
    public static void protectedOrCancelledQuarryCutRetainsAllPaidCargoAndToolDurability(GameTestHelper test)throws Exception {
        if(!ready(test)){test.runAfterDelay(10,()->retry(test,1));return;}
        var s=FoundingQuarryParcelGameTest.scene(test);
        try {
            closedQuarry(s.level(),quarry(s.hall()));fundPickaxe(s.source(),s.actor());
            s.actor().setNoAi(true);s.actor().setPos(Vec3.atBottomCenterOf(quarry(s.hall()).offset(16,-1,-1)));s.actor().setOnGround(true);
            describe(s,"closed pocket");
            test.assertTrue(!(boolean)method("FoundingQuarryAccess","inMiningReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                .invoke(null,s.level(),s.actor(),quarry(s.hall()).offset(19,1,-1)),"A fully occluded stone face must remain out of mining reach");
            startRoute(s);int original=stones(s.level(),quarry(s.hall()));boolean[] denied={false};
            java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.BreakEvent> veto=event->{
                if(event.getLevel()==s.level() && event.getPos().distSqr(s.actor().blockPosition())<=25){denied[0]=true;event.setCanceled(true);}
            };
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(veto);
            String action;
            try{action=supply(s.colony(),s.level());}finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(veto);}
            test.assertTrue(denied[0] && stones(s.level(),quarry(s.hall()))==original && pickaxe(s.actor()).getDamageValue()==0
                && count(s.actor().getCitizenData().getInventory())==8 && s.receipt().equals(s.actor().getPersistentData().getCompound(PARCEL)),
                "A native cancelled break must not alter quarry geometry, paid parcel, inventory or tool: "+action);
            var at=quarry(s.hall());var footprint=Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
            var constructor=footprint.getDeclaredConstructor(int.class,int.class,int.class,int.class);constructor.setAccessible(true);
            var zone=constructor.newInstance(at.getX()+14,at.getZ()-5,at.getX()+20,at.getZ()+3);
            var zones=method("ProtectedZones","get",ServerLevel.class).invoke(null,s.level());
            test.assertTrue((boolean)method("ProtectedZones","add",int.class,footprint).invoke(zones,s.colony().getID(),zone),"The actual protected zone must be saved");
            action=supply(s.colony(),s.level());
            test.assertTrue(action!=null && action.contains("no permitted") && stones(s.level(),at)==original && pickaxe(s.actor()).getDamageValue()==0
                && count(s.actor().getCitizenData().getInventory())==8 && s.receipt().equals(s.actor().getPersistentData().getCompound(PARCEL)),
                "Protected surface cuts must remain untouched even when the carrier is trapped: "+action);
            test.succeed();
        }finally{remove(s);}
    }

    @GameTest(template="colony",batch="founding_quarry_escape_tool",timeoutTicks=300)
    public static void trappedPaidCarrierWithoutAPaidPickaxeDoesNotBreakStone(GameTestHelper test)throws Exception {
        if(!ready(test)){test.runAfterDelay(10,()->retry(test,2));return;}
        var s=FoundingQuarryParcelGameTest.scene(test);
        try {
            closedQuarry(s.level(),quarry(s.hall()));s.actor().setNoAi(true);
            s.actor().setPos(Vec3.atBottomCenterOf(quarry(s.hall()).offset(16,-1,-1)));s.actor().setOnGround(true);startRoute(s);
            int original=stones(s.level(),quarry(s.hall()));var action=supply(s.colony(),s.level());
            test.assertTrue(action!=null && action.contains("pickaxe") && stones(s.level(),quarry(s.hall()))==original
                && count(s.actor().getCitizenData().getInventory())==8 && s.receipt().equals(s.actor().getPersistentData().getCompound(PARCEL)),
                "No pickaxe may be invented and no stone may be broken without the real tool: "+action);
            test.succeed();
        }finally{remove(s);}
    }

    @GameTest(template="colony",batch="founding_raised_bank",timeoutTicks=300)
    public static void workerOnSafeGroundHarvestsRaisedBankWithoutOccupyingItsCrown(GameTestHelper test)throws Exception {
        if(!ready(test)){test.runAfterDelay(10,()->retry(test,6));return;}
        var s=FoundingQuarryParcelGameTest.scene(test);
        try {
            s.level().setDayTime(6000);s.actor().setNoAi(true);
            // Settle the finite fixture parcel through the real delivery method
            // before starting an independent digging transaction.
            s.actor().setPos(Vec3.atBottomCenterOf(s.builder().getID().south()));s.actor().setOnGround(true);
            var delivery=supply(s.colony(),s.level());
            test.assertTrue(!s.actor().getPersistentData().contains(PARCEL) && count(s.destination().getInventory())==8,
                "The original paid parcel must settle normally before the bank control: "+delivery);
            var site=quarry(s.hall());
            for(var at:BlockPos.betweenClosed(site.offset(14,0,-2),site.offset(16,2,0))){s.level().setBlockAndUpdate(at,Blocks.DIRT.defaultBlockState());}
            var target=site.offset(14,2,-1);var stand=site.offset(13,0,-1);
            s.actor().setPos(Vec3.atBottomCenterOf(stand));s.actor().setOnGround(true);
            var type=Class.forName("com.backwards.colonyautopilot.FoundingQuarryAccess$Budget");var ctor=type.getDeclaredConstructor();ctor.setAccessible(true);
            var query=method("FoundingQuarryAccess","search",IColony.class,ServerLevel.class,BlockPos.class,BlockPos.class,java.util.List.class,type);
            var ground=query.invoke(null,s.colony(),s.level(),stand,s.hall().getID(),java.util.List.of(target),ctor.newInstance());
            var crown=query.invoke(null,s.colony(),s.level(),target,s.hall().getID(),java.util.List.of(target),ctor.newInstance());
            var proof=ground.getClass().getDeclaredMethod("proof");proof.setAccessible(true);
            test.assertTrue(proof.invoke(ground)!=null && proof.invoke(crown)==null,
                "Fixture must prove the actual worker's safe return while its unreachable hypothetical crown has none");
            test.assertTrue((boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                .invoke(null,s.level(),s.actor(),target),"The upper bank block must be within real interaction reach from the unchanged ground");
            var before=s.actor().position();var raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
            var soil=java.util.Arrays.stream(raw.getEnumConstants()).filter(v->v.toString().equals("SOIL")).findFirst().orElseThrow();
            var result=(String)method("FoundingTimber","gather",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class,raw,ItemStack.class,boolean.class,BlockPos.class)
                .invoke(null,s.colony(),s.level(),s.hall(),s.source(),s.actor(),soil,ItemStack.EMPTY,true,target);
            var bag=s.actor().getCitizenData().getInventory();int dirt=0,other=0;
            for(int slot=0;slot<bag.getSlots();slot++){var stack=bag.getStackInSlot(slot);if(stack.is(Items.DIRT)){dirt+=stack.getCount();}else if(!stack.isEmpty()){other+=stack.getCount();}}
            test.assertTrue(result!=null && result.startsWith("founding adult gathered") && s.level().isEmptyBlock(target)
                && s.actor().position().equals(before) && s.level().getBlockState(stand.below()).is(Blocks.GRASS_BLOCK)
                && dirt==1 && other==0 && count(s.destination().getInventory())==8 && s.builder().getWorkOrder()==s.order(),
                "A worker remaining on safe ground must receive one actual dirt drop without spending/inventing a tool or moving to the bank crown: "+result);
            test.succeed();
        }finally{remove(s);}
    }

    @GameTest(template="colony",batch="founding_quarry_partial_cut",timeoutTicks=300)
    public static void changedStandFinishesThePaidExitBeforeMiningAnotherColumn(GameTestHelper test)throws Exception {
        if(!ready(test)){test.runAfterDelay(10,()->retry(test,5));return;}
        var s=FoundingQuarryParcelGameTest.scene(test);
        try {
            var at=quarry(s.hall());closedQuarry(s.level(),at);fundPickaxe(s.source(),s.actor());
            s.actor().setNoAi(true);s.actor().setPos(Vec3.atBottomCenterOf(at.offset(16,-1,-1)));s.actor().setOnGround(true);
            var original=stonePositions(s.level(),at);startRoute(s);var first=supply(s.colony(),s.level());
            var changed=new java.util.HashSet<>(original);changed.removeAll(stonePositions(s.level(),at));
            test.assertTrue(changed.size()==1 && pickaxe(s.actor()).getDamageValue()==1
                && count(s.actor().getCitizenData().getInventory())==9,"The first review must pay for one real surface cut: "+first);
            var crown=changed.iterator().next();
            // Controlled transaction stand change, not movement evidence. The
            // separate continuous audit proves actual walking after the cuts.
            s.actor().setPos(Vec3.atBottomCenterOf(at.offset(16,-1,-3)));s.actor().setOnGround(true);
            var second=supply(s.colony(),s.level());changed=new java.util.HashSet<>(original);changed.removeAll(stonePositions(s.level(),at));
            test.assertTrue(changed.equals(java.util.Set.of(crown,crown.below())) && pickaxe(s.actor()).getDamageValue()==2
                && count(s.actor().getCitizenData().getInventory())==10 && s.receipt().equals(s.actor().getPersistentData().getCompound(PARCEL))
                && s.builder().getWorkOrder()==s.order(),
                "Moving within the pocket must finish the paid two-block exit, conserving every item and the original receipt/order: "+second+" cuts="+changed);
            test.succeed();
        }finally{remove(s);}
    }

    @GameTest(template="colony",batch="founding_quarry_building_protected",timeoutTicks=300)
    public static void nativeBuildingFootprintKeepsQuarryCargoAndGeometryUntouched(GameTestHelper test)throws Exception {
        if(!ready(test)){test.runAfterDelay(10,()->retry(test,4));return;}
        var s=FoundingQuarryParcelGameTest.scene(test);
        try {
            // Retain the old, incorrectly located positive fixture as an explicit
            // negative control: registered building land cannot become a quarry.
            var at=s.hall().getID();closedQuarry(s.level(),at);fundPickaxe(s.source(),s.actor());
            s.actor().setNoAi(true);s.actor().setPos(Vec3.atBottomCenterOf(at.offset(16,-1,-1)));s.actor().setOnGround(true);
            test.assertTrue(s.hall().isInBuilding(at.offset(15,1,-1)),"The control must actually use the native building footprint");
            startRoute(s);int original=stones(s.level(),at);var action=supply(s.colony(),s.level());
            test.assertTrue(action!=null && action.contains("no permitted") && stones(s.level(),at)==original
                && pickaxe(s.actor()).getDamageValue()==0 && count(s.actor().getCitizenData().getInventory())==8
                && s.receipt().equals(s.actor().getPersistentData().getCompound(PARCEL)),
                "Native building protection must preserve every quarry block, paid item, receipt and tool: "+action);
            test.succeed();
        }finally{remove(s);}
    }

    // Keep test excavation outside the real Town Hall footprint. Its native
    // building protection must not be bypassed merely to exercise quarry rescue.
    private static BlockPos quarry(IBuilding hall){return hall.getID().offset(14,0,0);}

    private static void closedQuarry(ServerLevel level,BlockPos hall){
        for(var at:BlockPos.betweenClosed(hall.offset(14,-1,-5),hall.offset(20,1,3))){level.setBlockAndUpdate(at,Blocks.STONE.defaultBlockState());}
        for(int z=-5;z<=3;z++){
            level.setBlockAndUpdate(hall.offset(14,-1,z),Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(hall.offset(14,1,z),Blocks.AIR.defaultBlockState());
        }
        for(int[] cell:new int[][]{{16,-3},{16,-2},{16,-1},{17,-2},{17,-1},{17,0}}){
            for(int y=-1;y<=1;y++){level.setBlockAndUpdate(hall.offset(cell[0],y,cell[1]),Blocks.AIR.defaultBlockState());}
        }
    }
    private static java.util.Set<BlockPos> stonePositions(ServerLevel level,BlockPos hall){
        var positions=new java.util.HashSet<BlockPos>();
        for(var at:BlockPos.betweenClosed(hall.offset(14,-1,-5),hall.offset(20,1,3))){if(level.getBlockState(at).is(Blocks.STONE)){positions.add(at.immutable());}}
        return positions;
    }
    private static int stones(ServerLevel level,BlockPos hall){int n=0;for(var at:BlockPos.betweenClosed(hall.offset(14,-1,-5),hall.offset(20,1,3))){if(level.getBlockState(at).is(Blocks.STONE)){n++;}}return n;}
    private static void describe(FoundingQuarryParcelGameTest.Scene s,String stage)throws Exception{
        var hall=s.hall().getID();var site=quarry(s.hall());
        for(int[] rel:new int[][]{{15,1,-1},{15,0,-1},{15,-1,-1},{15,1,-2}}){
            var at=site.offset(rel[0],rel[1],rel[2]);
            com.mojang.logging.LogUtils.getLogger().info("[QUARRY DIAGNOSTIC] stage={} actor={} hall={} candidate={} state={} top={} centerReach={} faceReach={} mineable={} buildings={}",
                stage,s.actor().position(),hall,at,s.level().getBlockState(at),s.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,at.getX(),at.getZ())-1,
                method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class).invoke(null,s.level(),s.actor(),at),
                method("FoundingQuarryAccess","inMiningReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class).invoke(null,s.level(),s.actor(),at),
                method("FoundingQuarryAccess","mineable",IColony.class,ServerLevel.class,BlockPos.class,ItemStack.class).invoke(null,s.colony(),s.level(),at,pickaxe(s.actor())),
                s.colony().getServerBuildingManager().getBuildings().values().stream().filter(b->b.isInBuilding(at)).map(b->b.getID()+" "+b.getCorners()).toList());
        }
        var type=Class.forName("com.backwards.colonyautopilot.FoundingQuarryAccess$Budget");var ctor=type.getDeclaredConstructor();ctor.setAccessible(true);
        var result=method("FoundingQuarryAccess","search",IColony.class,ServerLevel.class,BlockPos.class,BlockPos.class,java.util.List.class,type)
            .invoke(null,s.colony(),s.level(),s.actor().blockPosition(),hall,java.util.List.of(site.offset(15,1,-1),site.offset(15,0,-1)),ctor.newInstance());
        com.mojang.logging.LogUtils.getLogger().info("[QUARRY DIAGNOSTIC] stage={} two-cut search={}",stage,result);
    }
    private static void fundPickaxe(TileEntityRack source,AbstractEntityCitizen actor){source.getInventory().setStackInSlot(2,new ItemStack(Items.WOODEN_PICKAXE));net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(actor.getCitizenData().getInventory(),source.getInventory().extractItem(2,1,false),false);}
    private static ItemStack pickaxe(AbstractEntityCitizen actor){var bag=actor.getCitizenData().getInventory();for(int i=0;i<bag.getSlots();i++){if(bag.getStackInSlot(i).is(Items.WOODEN_PICKAXE)){return bag.getStackInSlot(i);}}throw new IllegalStateException("The paid pickaxe disappeared");}
    private static int count(net.neoforged.neoforge.items.IItemHandler bag){int n=0;for(int i=0;i<bag.getSlots();i++){var stack=bag.getStackInSlot(i);if(stack.is(Items.COBBLESTONE)){n+=stack.getCount();}}return n;}
    private static boolean ready(GameTestHelper test){return StructurePacks.getStructurePack("Caledonia")!=null && FoundingQuarryParcelGameTest.ready(test);}
    private static void startRoute(FoundingQuarryParcelGameTest.Scene s)throws Exception{method("WorkstationWalk","approach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class).invoke(null,s.level(),s.actor(),s.builder().getID());}
    private static String supply(IColony colony,ServerLevel level)throws Exception{return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,colony,level);}
    private static String gather(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen actor,BlockPos target)throws Exception{var raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");var stone=java.util.Arrays.stream(raw.getEnumConstants()).filter(v->v.toString().equals("STONE")).findFirst().orElseThrow();return (String)method("FoundingTimber","gather",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class,raw,ItemStack.class,boolean.class,BlockPos.class).invoke(null,colony,level,hall,rack,actor,stone,ItemStack.EMPTY,true,target);}
    private static java.lang.reflect.Method method(String type,String name,Class<?>...args)throws Exception{var m=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);m.setAccessible(true);return m;}
    private static void remove(FoundingQuarryParcelGameTest.Scene s){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}
    private static void retry(GameTestHelper test,int kind){try{switch(kind){case 0->trappedPaidCarrierMinesTwoRealStepsAndWalksItsOriginalParcelHome(test);case 1->protectedOrCancelledQuarryCutRetainsAllPaidCargoAndToolDurability(test);case 2->trappedPaidCarrierWithoutAPaidPickaxeDoesNotBreakStone(test);case 4->nativeBuildingFootprintKeepsQuarryCargoAndGeometryUntouched(test);case 5->changedStandFinishesThePaidExitBeforeMiningAnotherColumn(test);case 6->workerOnSafeGroundHarvestsRaisedBankWithoutOccupyingItsCrown(test);default->surfaceMiningRetainsItsLastReturnStepAndPaysForASafeCut(test);}}catch(Exception e){throw new IllegalStateException(e);}}
    private static final class EscapeState{final int initialStone;Vec3 previous;double walked;String action;EscapeState(int n,Vec3 at){initialStone=n;previous=at;}}
}
