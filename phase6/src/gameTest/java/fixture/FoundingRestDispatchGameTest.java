// GPL-3.0. Funded native dispatch controls; these do not replace the strict walking fixture.
package fixture;

import com.backwards.colonyautopilot.FoundingFood;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.entity.ai.minimal.EntityAISleep;
import com.minecolonies.core.entity.ai.workers.CitizenAI;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_founder_recovery")
@PrefixGameTestTemplate(false)
public final class FoundingRestDispatchGameTest {
    private static final String PARCEL="colonyautopilot:first_builder_parcel";

    @GameTest(template="colony",batch="founding_rest_paid_dispatch",timeoutTicks=120)
    public static void nativeBedSearchDefersSavedPaidParcelUntilWorkResumes(GameTestHelper test) throws Exception {
        var scene=FoundingTableGameTest.builderTripScene(test);
        try {
            var level=test.getLevel();var colony=scene.colony();var hall=scene.hall();
            scene.actor().setNoAi(true);scene.person().setPaused(true);
            var helper=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(helper,level,java.util.List.of(hall.getID().south()),true);
            var actor=(EntityCitizen)helper.getEntity().orElseThrow();
            actor.setNoAi(true);actor.setPos(Vec3.atBottomCenterOf(hall.getID().south()));helper.setSaturation(20);
            new CitizenAI(actor);
            var source=(TileEntityRack)level.getBlockEntity(hall.getID());
            var destination=(TileEntityRack)level.getBlockEntity(scene.builder().getID());
            clear(source);clear(destination);clear(helper.getInventory());
            source.getInventory().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,8));
            scene.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.COBBLESTONE),8);
            var order=scene.builder().getWorkOrder();var job=scene.person().getJob();
            pauseOtherLanes(level,source);
            var paid=supply(colony,level);
            test.assertTrue(actor.getPersistentData().contains(PARCEL) && count(source.getInventory(),Items.COBBLESTONE)==0
                && count(helper.getInventory(),Items.COBBLESTONE)==8,
                "The real supply controller must withdraw exactly its funded native bill into a saved parcel: "+paid);
            var receipt=actor.getPersistentData().getCompound(PARCEL).copy();
            test.assertTrue(receipt.getInt("order")==order.getID() && receipt.getLong("destination")==scene.builder().getID().asLong(),
                "The paid parcel must retain the real construction order and destination");

            // This dispatch control holds the actor still. Native entity save/load
            // exercises the actual persistent receipt, then the controller resumes
            // from it; the separate quarry fixture proves physical navigation.
            var encoded=actor.saveWithoutId(new CompoundTag());
            actor.load(encoded);
            actor.getNavigation().stop();
            test.assertTrue(receipt.equals(actor.getPersistentData().getCompound(PARCEL)),"Native entity serialization must preserve the exact receipt");
            var ai=actor.getCitizenAI();
            test.assertTrue(ai.checkTransition(new AITarget<>(ai.getState(),EntityAISleep.SleepState.FIND_BED,0)),"Native bed search must start");
            var before=actor.position();
            var path=actor.getNavigation().getPathResult();var movement=actor.getMoveControl();
            boolean wanted=movement.hasWanted();double wantedX=movement.getWantedX(),wantedY=movement.getWantedY(),wantedZ=movement.getWantedZ();
            for(int attempt=0;attempt<3;attempt++){
                var held=supply(colony,level);
                test.assertTrue(held!=null && held.contains("returning to rest or finding a bed"),
                    "The same eligibility gate must report the actual native rest hold: "+held);
                test.assertTrue(!helper.isAsleep() && !FoundingFood.ownsMovement(actor) && actor.position().equals(before)
                    && actor.getNavigation().getPathResult()==path && movement.hasWanted()==wanted
                    && movement.getWantedX()==wantedX && movement.getWantedY()==wantedY && movement.getWantedZ()==wantedZ,
                    "Bed search must retain native movement ownership before the asleep flag is set");
                test.assertTrue(receipt.equals(actor.getPersistentData().getCompound(PARCEL))
                    && count(helper.getInventory(),Items.COBBLESTONE)==8 && count(source.getInventory(),Items.COBBLESTONE)==0
                    && count(destination.getInventory(),Items.COBBLESTONE)==0 && scene.person().getJob()==job && scene.builder().getWorkOrder()==order,
                    "Deferring an in-flight parcel must preserve its receipt, all paid items and native construction");
            }
            test.assertTrue(ai.checkTransition(new AITarget<>(ai.getState(),CitizenAIState.WORKING,0)),"Native work must resume after rest");
            var resumed=supply(colony,level);
            test.assertTrue(resumed!=null && resumed.contains("carrying supplies") && FoundingFood.ownsMovement(actor)
                && receipt.equals(actor.getPersistentData().getCompound(PARCEL)),"The saved paid route must resume after native rest: "+resumed);
            helper.setPaused(true);
            test.assertTrue(!FoundingFood.ownsMovement(actor) && receipt.equals(actor.getPersistentData().getCompound(PARCEL))
                && count(helper.getInventory(),Items.COBBLESTONE)==8,"A pause acquired during the resumed trip must release movement without cancelling paid cargo");
            helper.setPaused(false);
            test.assertTrue(com.backwards.colonyautopilot.ColonySettings.set(colony,com.backwards.colonyautopilot.ColonySettings.key("workforce.enabled"),"true","GameTest",false)==null,
                "The protected-employment control must use the actual workforce policy");
            var assignments=method("WorkforceAssignments","get",ServerLevel.class).invoke(null,level);
            var protect=method("WorkforceAssignments","protect",int.class,java.util.UUID.class,boolean.class);
            protect.invoke(assignments,colony.getID(),helper.getUUID(),true);
            test.assertTrue(!FoundingFood.ownsMovement(actor) && receipt.equals(actor.getPersistentData().getCompound(PARCEL))
                && count(helper.getInventory(),Items.COBBLESTONE)==8,"Protection acquired in transit must release movement and retain the original receipt/items");
            protect.invoke(assignments,colony.getID(),helper.getUUID(),false);
            test.assertTrue(FoundingFood.ownsMovement(actor),"Releasing temporary employment protection may resume the still-valid paid route");
            actor.setPos(Vec3.atBottomCenterOf(scene.builder().getID().south()));
            var delivered=supply(colony,level);
            test.assertTrue(delivered!=null && delivered.contains("delivered") && !actor.getPersistentData().contains(PARCEL)
                && count(helper.getInventory(),Items.COBBLESTONE)==0 && count(destination.getInventory(),Items.COBBLESTONE)==8,
                "Only an actual in-reach arrival may settle the same paid parcel: "+delivered);
            supply(colony,level);
            test.assertTrue(count(destination.getInventory(),Items.COBBLESTONE)==8 && count(source.getInventory(),Items.COBBLESTONE)==0
                && scene.person().getJob()==job && scene.builder().getWorkOrder()==order,"A resumed parcel cannot pay twice or replace its native job/order");
            test.succeed();
        }finally{IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    @GameTest(template="colony",batch="founding_rest_food_dispatch",timeoutTicks=120)
    public static void nativeBedSearchDefersEmergencyBakingWithoutSpendingGrain(GameTestHelper test) throws Exception {
        var scene=FoundingTableGameTest.builderTripScene(test);
        try {
            var level=test.getLevel();var actor=(EntityCitizen)scene.actor();actor.setNoAi(true);
            new CitizenAI(actor);scene.person().setSaturation(0);
            var hall=scene.hall();var rack=(TileEntityRack)level.getBlockEntity(hall.getID());
            clear(rack);clear(scene.person().getInventory());rack.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT,3));
            var table=hall.getID().south();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
            rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
            actor.setPos(Vec3.atBottomCenterOf(hall.getID().west()));
            var order=scene.builder().getWorkOrder();var job=scene.person().getJob();
            var ai=actor.getCitizenAI();
            test.assertTrue(ai.checkTransition(new AITarget<>(ai.getState(),EntityAISleep.SleepState.FIND_BED,0)),"Native bed search must start");
            for(int attempt=0;attempt<3;attempt++){
                var action=review(scene.colony(),level,hall);
                test.assertTrue(action==null && count(rack.getInventory(),Items.WHEAT)==3 && count(rack.getInventory(),Items.BREAD)==0
                    && scene.person().getSaturation()==0 && !FoundingFood.ownsMovement(actor) && !scene.person().isAsleep(),
                    "Even urgent missing food must defer to the existing native rest owner without spending ingredients: "+action);
            }
            test.assertTrue(ai.checkTransition(new AITarget<>(ai.getState(),CitizenAIState.WORKING,0)),"Native work must resume");
            var baked=review(scene.colony(),level,hall);
            test.assertTrue(baked!=null && count(rack.getInventory(),Items.WHEAT)==0 && count(rack.getInventory(),Items.BREAD)==1
                && scene.person().getSaturation()==0 && scene.person().getJob()==job && scene.builder().getWorkOrder()==order,
                "After rest the real recipe must spend exactly three wheat once, leaving consumption and native construction separate: "+baked);
            test.succeed();
        }finally{IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    private static void pauseOtherLanes(ServerLevel level,TileEntityRack rack){
        for(var key:java.util.List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
            rack.getPersistentData().putLong(key,level.getGameTime()+80);
        }
    }
    private static String supply(IColony colony,ServerLevel level)throws Exception{return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,colony,level);}
    private static String review(IColony colony,ServerLevel level,IBuilding hall)throws Exception{return (String)method("FoundingFood","review",IColony.class,ServerLevel.class,IBuilding.class).invoke(null,colony,level,hall);}
    private static void clear(TileEntityRack rack){clear(rack.getInventory());}
    private static void clear(net.neoforged.neoforge.items.IItemHandlerModifiable bag){for(int i=0;i<bag.getSlots();i++){bag.setStackInSlot(i,ItemStack.EMPTY);}}
    private static int count(net.neoforged.neoforge.items.IItemHandler bag,net.minecraft.world.item.Item item){int n=0;for(int i=0;i<bag.getSlots();i++){var s=bag.getStackInSlot(i);if(s.is(item)){n+=s.getCount();}}return n;}
    private static java.lang.reflect.Method method(String owner,String name,Class<?>...args)throws Exception{var m=Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name,args);m.setAccessible(true);return m;}
}
