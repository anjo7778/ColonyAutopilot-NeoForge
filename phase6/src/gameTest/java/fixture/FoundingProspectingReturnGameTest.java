// GPL-3.0. Declared finite inputs and synchronous native arbitration controls; no elapsed mining, walking or colony-growth claim.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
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

@GameTestHolder("colonyautopilot_prospecting_return")
@PrefixGameTestTemplate(false)
public final class FoundingProspectingReturnGameTest {
    private static final String RECEIPT="colonyautopilot:founding_iron_prospect";
    private static final String CARGO="colonyautopilot:founding_log";
    private static final String PARCEL="colonyautopilot:first_builder_parcel";
    private static final String FURNACE="colonyautopilot:founding_furnace";
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        BuildingBuilder builder,TileEntityRack rack,TileEntityRack destination,AbstractEntityCitizen actor,
        AbstractEntityCitizen helper,WorkOrderBuilding order,BlockPos portal,BlockPos table) {}

    @GameTest(template="colony",batch="prospecting_return_arbitration",timeoutTicks=700)
    public static void returningPaidCarrierCannotBeSelectedTwiceForTheMixedNativeBill(GameTestHelper test)throws Exception {
        start(test,0);
    }

    @GameTest(template="colony",batch="prospecting_return_cached_cut",timeoutTicks=700)
    public static void aCachedValidQuarryEscapeCannotCutDuringTheTypedPaidReturn(GameTestHelper test)throws Exception {
        start(test,1);
    }

    @GameTest(template="colony",batch="prospecting_return_paid_smelting",timeoutTicks=1200)
    public static void independentPaidIronProcessingPreservesTheHeldOwnerAndCannotAcquireAMissingStation(GameTestHelper test)throws Exception {
        start(test,2);
    }

    private static void start(GameTestHelper test,int kind)throws Exception {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(50000+kind*512,80,48));
        for(int x=(at.getX()-48)>>4;x<=(at.getX()+48)>>4;x++){
            for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){level.getChunk(x,z);level.setChunkForced(x,z,true);}
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(5,()->{try{start(test,kind);}catch(Exception failure){throw fail(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"ProspectReturn"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Finite return arbitration","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(var pos:BlockPos.betweenClosed(at.offset(-40,0,-24),at.offset(40,4,24))){
            level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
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
        var project=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.south(18),"fundamentals/residence",0);
        var order=WorkOrderBuilding.create(WorkOrderType.BUILD,project);colony.getWorkManager().addWorkOrder(order,true);
        order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(ModBlocks.blockRack),1);
        var rack=(TileEntityRack)level.getBlockEntity(at);var destination=(TileEntityRack)level.getBlockEntity(builder.getID());
        clear(rack.getInventory());clear(destination.getInventory());
        rack.getInventory().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,16));
        rack.getInventory().setStackInSlot(1,new ItemStack(Items.STICK,4));
        rack.getInventory().setStackInSlot(2,new ItemStack(Items.OAK_PLANKS,16));
        rack.getInventory().setStackInSlot(3,new ItemStack(Items.BREAD,8));
        rack.getInventory().setStackInSlot(4,new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("structurize:sceptergold"))));
        var table=at.east();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
        rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
        var actor=adult(colony,level,at.north(2));
        var helper=adult(colony,level,at.south());
        actor.getCitizenData().getInventory().setStackInSlot(0,new ItemStack(Items.STONE_PICKAXE));
        // This is a legacy geometry import control, not a claim that a fresh
        // surface survey must prefer this entrance. No demand/worker is seeded.
        var portal=at.west(8);var legacy=new CompoundTag();
        legacy.putLong("entrance",portal.asLong());legacy.putInt("heading",0);legacy.putInt("segment",0);
        legacy.putInt("cuts",0);legacy.putInt("maxCutsGlobal",144);rack.getPersistentData().put(RECEIPT,legacy);
        var scene=new Scene(test,level,colony,owner,hall,builder,rack,destination,actor,helper,order,portal,table);
        test.runAfterDelay(20,()->{
            boolean asynchronous=false;
            try{
                for(var citizen:colony.getCitizenManager().getCitizens()){
                    citizen.setPaused(citizen!=actor.getCitizenData());
                    citizen.getEntity().ifPresent(entity->{entity.setNoAi(true);entity.setPersistenceRequired();});
                }
                setting(test,colony,"growth.enabled","true");quiet(scene);
                var action=supply(scene);
                test.assertTrue(rack.getPersistentData().contains("colonyautopilot:founding_iron_demand")
                    && receipt(scene).getInt("worker")==actor.getCitizenData().getId(),
                    "The actual native Rack bill must bind the original actor before any staged return boundary: "+action);
                // Real block loot and tool wear establish the carried material.
                // Positioning and the later heading-bound staging are declared
                // synchronous fixture setup; no physical-walk claim is made.
                var first=portal.north().below();level.setBlockAndUpdate(first,Blocks.STONE.defaultBlockState());
                actor.setPos(Vec3.atBottomCenterOf(portal));actor.setOnGround(true);
                action=prospect(scene);
                test.assertTrue(level.isEmptyBlock(first) && count(actor.getCitizenData().getInventory(),Items.COBBLESTONE)==1
                    && pick(scene).getDamageValue()==1 && receipt(scene).getInt("cuts")==1
                    && receipt(scene).getInt("lifetimeCuts")==1 && actor.getPersistentData().contains(CARGO),
                    "Fixture cargo must be one real paid native prospecting cut, never an injected cargo grant: "+action);
                switch(kind){
                    case 0->arbitration(scene);
                    case 1->cachedCut(scene);
                    default->{paidSmelting(scene);asynchronous=true;}
                }
            }catch(Throwable failure){throw fail(failure);}
            finally{if(!asynchronous){cleanup(scene);}}
        });
    }

    private static void arbitration(Scene s)throws Exception {
        var extra=s.portal().east().below();s.level().setBlockAndUpdate(extra,Blocks.STONE.defaultBlockState());
        s.test().assertTrue((boolean)method("FoundingQuarryAccess","inMiningReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
            .invoke(null,s.level(),s.actor(),extra) && method("FoundingQuarryAccess","afterRemoval",ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,BlockPos.class)
            .invoke(null,s.level(),s.hall(),s.actor(),extra)!=null,"The forbidden second batch cut must be a genuinely reachable safe stone candidate");
        s.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.COBBLESTONE),16);
        returning(s,false);quiet(s);
        var action=supply(s);
        conservedCarrier(s,extra,action);
        s.test().assertTrue(!s.actor().getPersistentData().contains(PARCEL),
            "One resume cannot redirect the returning owner into a Builder parcel: "+action);
        // A held receipt has lastOwner but no live worker lease. Keep that exact
        // paid carrier out of the stale selection snapshot as well.
        returning(s,true);
        s.helper().getCitizenData().setPaused(false);s.helper().setPos(Vec3.atBottomCenterOf(s.hall().getID().south()));s.helper().setOnGround(true);
        // The native Rack/first-iron operating bill retains real Hall stock.
        // This arbitration control may export only the five unreserved blocks;
        // it must not spend that operating batch to meet an obsolete count.
        @SuppressWarnings("unchecked")
        var operating=(Map<ItemStorage,Integer>)method("HutRecipeProcurement","foundingOperatingReserve",IColony.class,
            ServerLevel.class,IBuilding.class,TileEntityRack.class,BuildingBuilder.class,AbstractEntityCitizen.class,List.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.builder(),s.helper(),List.of(new ItemStack(Items.COBBLESTONE,16)));
        int retained=operating.entrySet().stream().filter(entry->ItemStack.isSameItemSameComponents(entry.getKey().getItemStack(),new ItemStack(Items.COBBLESTONE)))
            .mapToInt(Map.Entry::getValue).sum();
        s.test().assertTrue(retained==11 && count(s.rack().getInventory(),Items.COBBLESTONE)==16
            && count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE)==0,
            "The live native operating bill must reserve eleven of the sixteen real Hall blocks before independent collection: "+operating);
        var held=receipt(s).copy();
        quiet(s);action=supply(s);
        conservedCarrier(s,extra,action);
        var parcel=s.helper().getPersistentData().getCompound(PARCEL);
        var paid=ItemStack.parseOptional(s.level().registryAccess(),parcel.getCompound("stack"));
        s.test().assertTrue(s.helper().getPersistentData().contains(PARCEL)
            && parcel.getInt("order")==s.order().getID() && parcel.getLong("destination")==s.builder().getID().asLong()
            && ItemStack.matches(paid,new ItemStack(Items.COBBLESTONE,5))
            && count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE)==5
            && count(s.rack().getInventory(),Items.COBBLESTONE)==retained
            && receipt(s).equals(held) && !s.actor().getPersistentData().contains(PARCEL),
            "The independent helper must collect exactly five real unreserved bill blocks while eleven operating inputs and the exact return owner stay reserved: "+action);
        nativeOrder(s);
        com.mojang.logging.LogUtils.getLogger().info("PROSPECTING RETURN ARBITRATION PASS actualCuts=1 nativeWear=1 heldCargo=1 independentPaidParcel=5 operatingReserve=11 sameNativeOrder={} elapsedWalkClaim=false",s.order().getID());
        s.test().succeed();
    }

    private static void conservedCarrier(Scene s,BlockPos extra,String action){
        s.test().assertTrue(s.level().getBlockState(extra).is(Blocks.STONE) && pick(s).getDamageValue()==1
            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==1 && total(s,Items.COBBLESTONE)==17
            && receipt(s).getInt("cuts")==1 && receipt(s).getInt("lifetimeCuts")==1
            && receipt(s).getList("completedEpisodes",Tag.TAG_COMPOUND).isEmpty(),
            "Returning/held cargo must receive no second harvest, tool wear, parcel conversion or new episode in the same supply pass: "+action);
    }

    private static void cachedCut(Scene s)throws Exception {
        var site=s.hall().getID().east(14);
        closedQuarry(s.level(),site);
        s.actor().setPos(Vec3.atBottomCenterOf(site.offset(16,-1,-1)));s.actor().setOnGround(true);
        method("WorkstationWalk","approach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
            .invoke(null,s.level(),s.actor(),s.hall().getID());
        s.test().assertTrue((boolean)method("WorkstationWalk","exhausted",AbstractEntityCitizen.class,BlockPos.class)
            .invoke(null,s.actor(),s.hall().getID()),"The closed pocket must install a genuinely exhausted ordinary Hall route");
        var review=method("FoundingQuarryAccess","review",IColony.class,ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,BlockPos.class);
        var planned=review.invoke(null,s.colony(),s.level(),s.hall(),s.actor(),s.hall().getID());
        var cut=component(planned,"cut");
        s.test().assertTrue(cut!=null,"Production quarry planning must provide a real cached escape candidate before this control");
        var cutBlock=(BlockPos)component(cut,"block");
        // Open a separate east corridor after the native planner cached its
        // west-facing exit. Keep the cached candidate and proof intact.
        var opened=new java.util.HashSet<BlockPos>();
        for(var pos:BlockPos.betweenClosed(site.offset(18,-1,-1),site.offset(21,1,-1))){opened.add(pos.immutable());}
        s.test().assertTrue(!opened.contains(cutBlock) && !opened.contains(cutBlock.below()),
            "The alternate route must not remove the cached escape candidate");
        for(var pos:opened){s.level().setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        var proof=proof(s,s.actor());
        var cutType=Class.forName("com.backwards.colonyautopilot.FoundingQuarryAccess$Cut");
        s.test().assertTrue(proof!=null && (boolean)method("FoundingQuarryAccess","validCut",IColony.class,ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,cutType)
            .invoke(null,s.colony(),s.level(),s.hall(),s.actor(),cut),
            "Both the new no-cut return and the old cached cut must still be valid; this is not an invalid-cache control");
        s.test().assertTrue(component(review.invoke(null,s.colony(),s.level(),s.hall(),s.actor(),s.hall().getID()),"cut")==cut,
            "The actual production cache must return that candidate before its fresh no-cut route search");
        var geometry=new LinkedHashMap<BlockPos,BlockState>();
        for(var pos:BlockPos.betweenClosed(site.offset(14,-1,-5),site.offset(21,1,3))){geometry.put(pos.immutable(),s.level().getBlockState(pos));}
        returning(s,false);
        s.rack().getPersistentData().remove("colonyautopilot:next_forage");
        s.rack().getPersistentData().remove("colonyautopilot:next_specialist_tools");
        s.rack().getPersistentData().putBoolean("colonyautopilot:founding_supplies_turn",false);
        int[] breaks={0};java.util.function.Consumer<BlockEvent.BreakEvent> observer=event->{if(event.getLevel()==s.level()){breaks[0]++;}};
        NeoForge.EVENT_BUS.addListener(observer);String action;
        try{action=supply(s);}finally{NeoForge.EVENT_BUS.unregister(observer);}
        s.test().assertTrue(breaks[0]==0 && geometry.entrySet().stream().allMatch(entry->s.level().getBlockState(entry.getKey())==entry.getValue())
            && pick(s).getDamageValue()==1 && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==1
            && total(s,Items.COBBLESTONE)==17 && receipt(s).getInt("cuts")==1 && receipt(s).getInt("lifetimeCuts")==1
            && "returning".equals(receipt(s).getString("phase")) && typedHall(s.actor()).equals(s.hall().getID()),
            "Typed return must own the walking goal without invoking the still-valid cached quarry cut: "+action);
        nativeOrder(s);
        com.mojang.logging.LogUtils.getLogger().info("PROSPECTING RETURN CACHE PASS actualCuts=1 cachedCut={} nativeBreaksDuringReturn=0 sameNativeOrder={}",cutBlock,s.order().getID());
        s.test().succeed();
    }

    private static void paidSmelting(Scene s)throws Exception {
        // Settle the one actual byproduct using production delivery. The later
        // far-away pose and held final-heading receipt are boundary setup only.
        s.actor().setPos(Vec3.atBottomCenterOf(s.hall().getID().south()));s.actor().setOnGround(true);
        var delivered=(String)method("FoundingTimber","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());
        s.test().assertTrue(!s.actor().getPersistentData().contains(CARGO) && count(s.rack().getInventory(),Items.COBBLESTONE)==17,
            "The original byproduct must be physically deposited before the independent-processing control: "+delivered);
        s.actor().setPos(Vec3.atBottomCenterOf(s.portal()));s.actor().setOnGround(true);
        returning(s,true);s.actor().getCitizenData().setPaused(true);
        s.helper().getCitizenData().setPaused(false);s.helper().setPos(Vec3.atBottomCenterOf(s.hall().getID().south()));s.helper().setOnGround(true);
        // Explicit finite fixture inputs. Production must install and consume
        // the furnace/fuel/input, and vanilla furnace ticks create the ingot.
        s.rack().getInventory().setStackInSlot(8,new ItemStack(Items.RAW_IRON,2));
        s.rack().getInventory().setStackInSlot(9,new ItemStack(Items.COAL));
        s.rack().getInventory().setStackInSlot(10,new ItemStack(Items.FURNACE));
        String action="none";FurnaceBlockEntity furnace=null;
        for(int pass=0;pass<6;pass++){
            quiet(s);action=supply(s);
            if(s.rack().getPersistentData().contains(FURNACE)
                && s.level().getBlockEntity(BlockPos.of(s.rack().getPersistentData().getLong(FURNACE))) instanceof FurnaceBlockEntity found){
                furnace=found;if(found.getItem(0).is(Items.RAW_IRON)){break;}
            }
        }
        s.test().assertTrue(furnace!=null && furnace.getItem(0).is(Items.RAW_IRON) && furnace.getItem(0).getCount()==1
            && count(s.rack().getInventory(),Items.RAW_IRON)==1 && count(s.rack().getInventory(),Items.FURNACE)==0
            && count(s.rack().getInventory(),Items.COAL)==0 && furnace.getItem(1).is(Items.COAL)
            && receipt(s).getInt("lastOwner")==s.actor().getCitizenData().getId() && s.actor().getCitizenData().isPaused(),
            "The independent helper must use the actual Hut arbitration path to install a paid furnace and load one raw iron plus fuel while its owner is held: "+action);
        var furnaceAt=furnace.getBlockPos();var held=receipt(s).copy();nativeOrder(s);
        // Let the real native block entity cook; disable only the controller's
        // automatic growth reviews during this bounded observation interval.
        setting(s.test(),s.colony(),"growth.enabled","false");
        s.test().runAfterDelay(240,()->{
            try{
                var actual=(FurnaceBlockEntity)s.level().getBlockEntity(furnaceAt);
                s.test().assertTrue(actual!=null && actual.getItem(0).isEmpty() && actual.getItem(2).is(Items.IRON_INGOT)
                    && actual.getItem(2).getCount()==1,"Only ordinary elapsed vanilla furnace ticks may create this paid ingot");
                // This remains a NoAI transaction control. Reestablish its
                // declared shared interaction pose after actual furnace ticks;
                // no elapsed autonomous helper movement is claimed here.
                poseForSharedInteraction(s,s.helper(),furnaceAt);
                setting(s.test(),s.colony(),"growth.enabled","true");quiet(s);
                var result=supply(s);
                s.test().assertTrue(actual.getItem(2).isEmpty() && count(s.rack().getInventory(),Items.IRON_INGOT)==1
                    && count(s.rack().getInventory(),Items.RAW_IRON)==1 && receipt(s).equals(held)
                    && pick(s).getDamageValue()==1 && total(s,Items.COBBLESTONE)==17,
                    "The independent helper must retrieve the actual paid furnace output without changing the held owner's receipt or acquiring terrain: "+result);
                // A missing worktable and unavailable owned furnace are a
                // separate synchronous prerequisite boundary, after the paid
                // native furnace/output positive control above.
                s.level().setBlockAndUpdate(s.table(),Blocks.AIR.defaultBlockState());
                s.rack().getPersistentData().remove("colonyautopilot:founding_table");
                s.rack().getPersistentData().remove(FURNACE);
                var stock=inventory(s.rack().getInventory());var helperBag=inventory(s.helper().getCitizenData().getInventory());
                int[] attempts={0};java.util.function.Consumer<BlockEvent.BreakEvent> observer=event->{if(event.getLevel()==s.level()){attempts[0]++;}};
                NeoForge.EVENT_BUS.addListener(observer);
                try{result=(String)method("FoundingSmelting","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
                    .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.helper());}
                finally{NeoForge.EVENT_BUS.unregister(observer);}
                s.test().assertTrue(attempts[0]==0 && same(stock,s.rack().getInventory()) && same(helperBag,s.helper().getCitizenData().getInventory())
                    && s.level().isEmptyBlock(s.table()) && receipt(s).equals(held)
                    && !s.helper().getPersistentData().contains(CARGO) && !s.helper().getPersistentData().contains(PARCEL)
                    && result!=null && result.contains("funded furnace"),
                    "Paid-only processing cannot bootstrap a missing worktable, buy replacement tools, acquire materials or rewrite the return owner: "+result);
                nativeOrder(s);
                com.mojang.logging.LogUtils.getLogger().info("PROSPECTING RETURN PAID SMELTING PASS actualCuts=1 paidFurnace=1 rawConsumed=1 nativeIngot=1 rawRetained=1 missingStationAcquisition=0 sameNativeOrder={}",s.order().getID());
                s.test().succeed();
            }catch(Throwable failure){throw fail(failure);}
            finally{cleanup(s);}
        });
    }

    private static void returning(Scene s,boolean held)throws Exception {
        var data=receipt(s);
        // Staged final-heading boundary: this is one observed cut, not four
        // observed headings or 144 observed cuts. Paid totals stay exact.
        data.putInt("heading",4);data.putString("phase",held?"return_hold":"returning");
        data.putInt("lastOwner",s.actor().getCitizenData().getId());data.putString("returnReason","declared native fixture final-heading boundary");
        if(held){
            data.remove("worker");data.remove("leaseUntil");data.remove("lastReviewedAt");
            data.putLong("returnHoldCell",s.actor().blockPosition().asLong());
            var proof=proof(s,s.actor());s.test().assertTrue(proof!=null,"The held actor's finite return route must be independently real");
            data.putInt("returnHoldProof",((List<?>)component(proof,"steps")).hashCode());
            data.putLong("returnRetryAt",s.level().getGameTime()+200);
        }else{
            data.putInt("worker",s.actor().getCitizenData().getId());data.putLong("leaseUntil",s.level().getGameTime()+4800);
            data.putLong("lastReviewedAt",s.level().getGameTime());
        }
        s.rack().getPersistentData().put(RECEIPT,data);s.rack().setChanged();
    }

    private static void closedQuarry(ServerLevel level,BlockPos base){
        for(var at:BlockPos.betweenClosed(base.offset(14,-1,-5),base.offset(20,1,3))){level.setBlockAndUpdate(at,Blocks.STONE.defaultBlockState());}
        for(int z=-5;z<=3;z++){
            level.setBlockAndUpdate(base.offset(14,-1,z),Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(base.offset(14,1,z),Blocks.AIR.defaultBlockState());
        }
        for(int[] cell:new int[][]{{16,-3},{16,-2},{16,-1},{17,-2},{17,-1},{17,0}}){
            for(int y=-1;y<=1;y++){level.setBlockAndUpdate(base.offset(cell[0],y,cell[1]),Blocks.AIR.defaultBlockState());}
        }
    }

    private static AbstractEntityCitizen adult(Colony colony,ServerLevel level,BlockPos at){
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(at),true);
        person.setSaturation(20);clear(person.getInventory());var actor=person.getEntity().orElseThrow();
        actor.setPos(Vec3.atBottomCenterOf(at));actor.setOnGround(true);actor.setNoAi(true);actor.setPersistenceRequired();return actor;
    }

    private static void poseForSharedInteraction(Scene s,AbstractEntityCitizen actor,BlockPos furnace)throws Exception {
        var standable=method("WorkstationWalk","standable",ServerLevel.class,BlockPos.class);
        var visible=method("HutRecipeProcurement","visibleFromStand",ServerLevel.class,BlockPos.class,BlockPos.class);
        var reach=method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class);
        var hall=s.hall().getID();var previous=actor.position();
        for(var at:BlockPos.betweenClosed(hall.offset(-3,-4,-3),hall.offset(3,1,3))){
            if(!(boolean)standable.invoke(null,s.level(),at) || !(boolean)visible.invoke(null,s.level(),at,hall)
                || !(boolean)visible.invoke(null,s.level(),at,furnace)){continue;}
            actor.setPos(Vec3.atBottomCenterOf(at));actor.setOnGround(true);
            if((boolean)reach.invoke(null,s.level(),actor,hall) && (boolean)reach.invoke(null,s.level(),actor,furnace)){
                com.mojang.logging.LogUtils.getLogger().info("PROSPECTING RETURN fixture shared-reach pose before={} after={} furnace={} elapsedWalkClaim=false",previous,actor.position(),furnace);
                return;
            }
        }
        s.test().fail("The transaction fixture must provide actual shared Hall/furnace interaction reach before pickup");
    }
    private static void quiet(Scene s){
        for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
            s.rack().getPersistentData().putLong(key,s.level().getGameTime()+80);
        }
    }
    private static CompoundTag receipt(Scene s){return s.rack().getPersistentData().getCompound(RECEIPT);}
    private static ItemStack pick(Scene s){return s.actor().getCitizenData().getInventory().getStackInSlot(0);}
    private static Object proof(Scene s,AbstractEntityCitizen actor)throws Exception{return method("FoundingQuarryAccess","fromStand",IColony.class,ServerLevel.class,IBuilding.class,BlockPos.class)
        .invoke(null,s.colony(),s.level(),s.hall(),actor.blockPosition());}
    private static Object component(Object record,String name)throws Exception{
        if(record==null){return null;}var method=record.getClass().getDeclaredMethod(name);method.setAccessible(true);return method.invoke(record);
    }
    private static BlockPos typedHall(AbstractEntityCitizen actor)throws Exception{
        for(var entry:actor.goalSelector.getAvailableGoals()){
            var goal=entry.getGoal();if(!goal.getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")){continue;}
            var field=goal.getClass().getDeclaredField("prospectingHall");field.setAccessible(true);var hall=(BlockPos)field.get(goal);
            if(hall!=null){return hall;}
        }
        return BlockPos.ZERO;
    }
    private static String prospect(Scene s)throws Exception{return (String)method("FoundingProspecting","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
        .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());}
    private static String supply(Scene s)throws Exception{return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());}
    private static Method method(String type,String name,Class<?>...args)throws Exception{
        var result=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);result.setAccessible(true);return result;
    }
    private static void nativeOrder(Scene s){
        s.test().assertTrue(s.builder().getWorkOrder()==s.order() && s.colony().getWorkManager().getWorkOrder(s.order().getID())==s.order()
            && s.order().getClaimedBy().equals(s.builder().getID()) && s.actor().getCitizenData().getJob()==null
            && s.helper().getCitizenData().getJob()==null
            && s.actor().getCitizenData().getEntity().orElse(null)==s.actor()
            && s.helper().getCitizenData().getEntity().orElse(null)==s.helper(),
            "Every control must preserve the exact native order, Builder claim and original unemployed helper entities/jobs");
    }
    private static int total(Scene s,Item item){return count(s.rack().getInventory(),item)+count(s.destination().getInventory(),item)
        +s.colony().getCitizenManager().getCitizens().stream().mapToInt(person->count(person.getInventory(),item)).sum();}
    private static int count(IItemHandler bag,Item item){int total=0;for(int slot=0;slot<bag.getSlots();slot++){var stack=bag.getStackInSlot(slot);if(stack.is(item)){total+=stack.getCount();}}return total;}
    private static ItemStack[] inventory(IItemHandler bag){var saved=new ItemStack[bag.getSlots()];for(int i=0;i<saved.length;i++){saved[i]=bag.getStackInSlot(i).copy();}return saved;}
    private static boolean same(ItemStack[] saved,IItemHandler bag){if(saved.length!=bag.getSlots()){return false;}for(int i=0;i<saved.length;i++){if(!ItemStack.matches(saved[i],bag.getStackInSlot(i))){return false;}}return true;}
    private static void clear(IItemHandlerModifiable bag){for(int slot=0;slot<bag.getSlots();slot++){bag.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid fixture setting "+key);}
    private static void cleanup(Scene s){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}
    private static RuntimeException fail(Throwable failure){com.mojang.logging.LogUtils.getLogger().error("PROSPECTING RETURN fixture failure",failure);return failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
}
