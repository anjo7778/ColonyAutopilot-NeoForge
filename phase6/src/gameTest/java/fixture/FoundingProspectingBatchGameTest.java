// GPL-3.0. Finite paid clearance and native return, not an ore-discovery or colony-growth claim.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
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
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_prospecting_batch")
@PrefixGameTestTemplate(false)
public final class FoundingProspectingBatchGameTest {
    private static final String RECEIPT="colonyautopilot:founding_iron_prospect";
    private static final String CARGO="colonyautopilot:founding_log";
    private static final String CARGO_COUNT="colonyautopilot:founding_cargo_count";
    private static final String BATCH="colonyautopilot:founding_prospecting_batch";
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        BuildingBuilder builder,TileEntityRack rack,AbstractEntityCitizen actor,WorkOrderBuilding order,
        BlockPos portal,List<BlockPos> clearance,List<ChunkPos> forced) {}
    private record Saved(CompoundTag actorData,CompoundTag rackData,ItemStack[] bag,ItemStack[] hall) {}

    @GameTest(template="colony",batch="prospecting_batch_paid_return",timeoutTicks=3000)
    public static void threeSameStandCutsPayThenPhysicallyReturnBeforeAdvancing(GameTestHelper test)throws Exception {
        start(test,0);
    }

    @GameTest(template="colony",batch="prospecting_batch_identity",timeoutTicks=700)
    public static void mixedDropsChangedComponentsAndForeignCargoCannotExtendThePaidLoad(GameTestHelper test)throws Exception {
        start(test,1);
    }

    @GameTest(template="colony",batch="prospecting_batch_interruptions",timeoutTicks=700)
    public static void nativeInterruptionsAndAcceptedReturnsPreventAnotherBatchCut(GameTestHelper test)throws Exception {
        start(test,2);
    }

    private static void start(GameTestHelper test,int kind)throws Exception {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(58000+kind*512,80,48));
        var forced=new ArrayList<ChunkPos>();
        for(int x=(at.getX()-48)>>4;x<=(at.getX()+48)>>4;x++){
            for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){
                level.getChunk(x,z);level.setChunkForced(x,z,true);forced.add(new ChunkPos(x,z));
            }
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(5,()->{try{start(test,kind);}catch(Throwable failure){throw problem(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"ProspectBatch"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Finite same-stand clearance","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(var pos:BlockPos.betweenClosed(at.offset(-32,0,-24),at.offset(32,4,40))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        for(var entry:Map.of("growth.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
            "strategy.enabled","true","strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false","autoupgrade.enabled","false").entrySet()){
            setting(test,colony,entry.getKey(),entry.getValue());
        }
        level.setDayTime(6000);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
        var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
        var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.south(24),"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),builder.getID().south());
        var project=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.south(36),"fundamentals/residence",0);
        var order=WorkOrderBuilding.create(WorkOrderType.BUILD,project);colony.getWorkManager().addWorkOrder(order,true);
        order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(ModBlocks.blockRack),1);
        var rack=(TileEntityRack)level.getBlockEntity(at);clear(rack.getInventory());
        clear(((TileEntityRack)level.getBlockEntity(builder.getID())).getInventory());
        rack.getInventory().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,16));
        rack.getInventory().setStackInSlot(1,new ItemStack(Items.STICK,4));
        rack.getInventory().setStackInSlot(2,new ItemStack(Items.OAK_PLANKS,16));
        rack.getInventory().setStackInSlot(3,new ItemStack(Items.BREAD,8));
        rack.getInventory().setStackInSlot(4,new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("structurize:sceptergold"))));
        var table=at.east();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
        rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(at.north(2)),true);
        var actor=person.getEntity().orElseThrow();clear(person.getInventory());person.setSaturation(20);
        person.getInventory().setStackInSlot(0,new ItemStack(Items.STONE_PICKAXE));
        actor.setNoAi(true);actor.setPersistenceRequired();((EntityCitizen)actor).getCitizenAI().setTickRate(0);
        // Declared legacy geometry only. The real native Rack bill must create
        // the demand and owner, and every asserted cut must actually be paid.
        var portal=at.west(14);var legacy=new CompoundTag();legacy.putLong("entrance",portal.asLong());
        legacy.putInt("heading",0);legacy.putInt("segment",0);legacy.putInt("cuts",0);legacy.putInt("maxCutsGlobal",144);
        rack.getPersistentData().put(RECEIPT,legacy);
        var clearance=List.of(portal.north().above(),portal.north(),portal.north().below());
        for(var pos:clearance){level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());}
        level.setBlockAndUpdate(portal.north().below(2),Blocks.STONE.defaultBlockState());
        // A later heading step is physical terrain, but this fixture grants no
        // permission to move to it or mine it while carrying the first batch.
        level.setBlockAndUpdate(portal.north(2).below(),Blocks.STONE.defaultBlockState());
        var scene=new Scene(test,level,colony,owner,hall,builder,rack,actor,order,portal,clearance,List.copyOf(forced));
        test.runAfterDelay(20,()->{
            boolean asynchronous=false;
            try{
                for(var citizen:colony.getCitizenManager().getCitizens()){
                    citizen.setPaused(citizen!=person);
                    citizen.getEntity().ifPresent(entity->{entity.setNoAi(true);entity.setPersistenceRequired();});
                }
                setting(test,colony,"growth.enabled","true");quiet(scene);var action=supply(scene);
                test.assertTrue(demand(scene) && receipt(scene).getInt("worker")==person.getId(),
                    "A real native Rack bill must bind this original worker before the first actual cut: "+action);
                // Positioning is declared transaction setup. The later return
                // starts a strict per-tick movement audit and uses no setPos.
                actor.setPos(Vec3.atBottomCenterOf(portal));actor.setOnGround(true);
                action=prospect(scene);paid(scene,1,action);
                test.assertTrue(level.isEmptyBlock(clearance.getFirst()) && level.getBlockState(clearance.get(1)).is(Blocks.STONE)
                    && count(rack.getInventory(),Items.COBBLESTONE)==16,
                    "The starting cargo must be one real native drop with no premature Hall arrival: "+action);
                // Separate synchronous production reviews isolate which call
                // pays each cut; no elapsed excavation-speed claim is made.
                // Native per-tick movement begins only for the real return.
                if(kind==0){asynchronous=true;second(scene);}
                else if(kind==1){identities(scene);asynchronous=true;}
                else{interruptions(scene);asynchronous=true;}
            }catch(Throwable failure){throw problem(failure);}
            finally{if(!asynchronous){cleanup(scene);}}
        });
    }

    private static void second(Scene s){
        boolean continuing=false;
        try{
            paid(s,1,"immediately before the second supply review");
            s.test().assertTrue(s.level().getBlockState(s.clearance().get(1)).is(Blocks.STONE),
                "The next block must still be intact immediately before the call credited with its payment");
            quiet(s);var action=supply(s);
            s.test().assertTrue(s.level().isEmptyBlock(s.clearance().get(1)) && receipt(s).getInt("cuts")==2
                && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==2,
                "A second normal supply review must pay the next same-stand clearance cut before returning the first spoil item to Hall: "+action);
            paid(s,2,action);continuing=true;third(s);
        }catch(Throwable failure){throw problem(failure);}
        finally{if(!continuing){cleanup(s);}}
    }

    private static void third(Scene s){
        boolean continuing=false;
        try{
            paid(s,2,"immediately before the third supply review");
            s.test().assertTrue(s.level().getBlockState(s.clearance().get(2)).is(Blocks.STONE),
                "The final clearance block must still be intact before its separate real payment");
            // Exercise the supplies-first cargo entrance as well as the leased
            // continuation used for the preceding cut, without bypassing Hut.
            dueSupplyFirst(s);var action=supply(s);paid(s,3,action);
            s.test().assertTrue(s.clearance().stream().allMatch(s.level()::isEmptyBlock)
                && count(s.rack().getInventory(),Items.COBBLESTONE)==16,
                "Exactly three real drops must remain on the original carrier until its physical return: "+action);
            continuing=true;returnPhysically(s);
        }catch(Throwable failure){throw problem(failure);}
        finally{if(!continuing){cleanup(s);}}
    }

    private static void returnPhysically(Scene s){
        returnPhysically(s,3,"prospecting-three-cut-return");
    }

    private static void returnPhysically(Scene s,int cuts,String trace){
        try{
            quiet(s);var action=supply(s);paid(s,cuts,action);
            s.test().assertTrue(receipt(s).getInt("segment")==0 && s.actor().position().distanceToSqr(Vec3.atBottomCenterOf(s.portal()))<.4,
                "The accepted batch return must not advance to another standing cell: "+action);
            s.actor().setNoAi(false);
            var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,trace);
            var previous=new Vec3[]{s.actor().position()};var walked=new double[]{0};var ticks=new int[]{0};
            audit.onObservedTick(observed->{
                boolean done=false;
                try{
                    s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                    walked[0]+=previous[0].distanceTo(s.actor().position());previous[0]=s.actor().position();
                    if(ticks[0]%20==0){quiet(s);supply(s);}
                    s.test().assertTrue(receipt(s).getInt("cuts")==cuts && receipt(s).getInt("lifetimeCuts")==cuts
                        && receipt(s).getInt("heading")==0 && receipt(s).getInt("segment")==0 && pick(s).getDamageValue()==cuts
                        && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)+count(s.rack().getInventory(),Items.COBBLESTONE)==16+cuts
                        && s.clearance().subList(cuts,3).stream().allMatch(pos->s.level().getBlockState(pos).is(Blocks.STONE)),
                        "The real return must conserve all paid cuts and spoil without reopening the batch, advancing or cutting again");
                    nativeOrder(s);
                    if(!s.actor().getPersistentData().contains(CARGO)){
                        s.test().assertTrue(count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0
                            && count(s.rack().getInventory(),Items.COBBLESTONE)==16+cuts && walked[0]>8
                            && (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                                .invoke(null,s.level(),s.actor(),s.hall().getID()),
                            "Only the original carrier's actual walk and native Hall interaction may deposit this paid batch");
                        audit.finish();done=true;
                        com.mojang.logging.LogUtils.getLogger().info("PROSPECTING BATCH PASS actualCuts={} nativeWear={} actualDeposited={} segment=0 owner={} ticks={} walked={} returnCannotReopen={}",
                            cuts,cuts,cuts,s.actor().getCitizenData().getId(),ticks[0],walked[0],cuts<3);s.test().succeed();return;
                    }
                    s.test().assertTrue(++ticks[0]<2200,"The unchanged original actor must physically finish its paid batch return: "+receipt(s));
                }catch(Throwable failure){done=true;audit.finish();throw problem(failure);}
                finally{if(done){cleanup(s);}}
            });
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    private static void identities(Scene s)throws Exception {
        var saved=save(s);
        s.level().setBlockAndUpdate(s.clearance().get(1),Blocks.DIORITE.defaultBlockState());
        held(s,"different actual next-block loot",inventory(s.actor().getCitizenData().getInventory()),Blocks.DIORITE.defaultBlockState());
        restore(s,saved);
        for(int slot=0;slot<s.actor().getCitizenData().getInventory().getSlots();slot++){
            var stack=s.actor().getCitizenData().getInventory().getStackInSlot(slot);
            if(stack.is(Items.COBBLESTONE)){stack.set(DataComponents.CUSTOM_NAME,Component.literal("Independently changed paid stack"));break;}
        }
        held(s,"same item ID with changed components",inventory(s.actor().getCitizenData().getInventory()),Blocks.STONE.defaultBlockState());
        restore(s,saved);
        // Explicit foreign background inventory. It is never credited as a
        // prospecting cut, and cannot be silently adopted into the paid load.
        s.actor().getCitizenData().getInventory().setStackInSlot(8,new ItemStack(Items.COBBLESTONE));
        held(s,"unrelated matching inventory beyond the paid count",inventory(s.actor().getCitizenData().getInventory()),Blocks.STONE.defaultBlockState());
        restore(s,saved);quiet(s);var action=supply(s);paid(s,2,action);
        s.test().assertTrue(s.level().isEmptyBlock(s.clearance().get(1)),
            "Restoring the unchanged first-cut state must permit the legitimate next cut, so identity controls cannot pass through a universal hold: "+action);
        // End an otherwise still-small batch through its ordinary mixed-loot
        // fallback. Restoring only that next block must never reopen the paid
        // return; unlike the independent controls above, restore NO saved NBT.
        s.level().setBlockAndUpdate(s.clearance().get(2),Blocks.DIORITE.defaultBlockState());
        quiet(s);action=supply(s);paid(s,2,action);
        s.test().assertTrue(s.level().getBlockState(s.clearance().get(2)).is(Blocks.DIORITE),
            "The incompatible third drop must remain uncut while the original two-item cargo starts its ordinary return: "+action);
        s.level().setBlockAndUpdate(s.clearance().get(2),Blocks.STONE.defaultBlockState());
        s.test().assertTrue(demand(s) && s.level().getGameTime()-saved.rackData().getCompound(RECEIPT).getLong("lastCutAt")<=200
            && method("FoundingQuarryAccess","afterRemovalToStand",IColony.class,ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,BlockPos.class,BlockPos.class)
                .invoke(null,s.colony(),s.level(),s.hall(),s.actor(),s.clearance().get(2),s.portal().north().below())!=null,
            "The no-reopen control must restore a current, still-young, physically payable third clearance cut");
        quiet(s);action=supply(s);paid(s,2,action);
        s.test().assertTrue(s.level().getBlockState(s.clearance().get(2)).is(Blocks.STONE),
            "An ordinary return already accepted for this paid cargo cannot reopen when a matching next block becomes available: "+action);
        com.mojang.logging.LogUtils.getLogger().info("PROSPECTING BATCH IDENTITY PASS mixedLoot=true components=true foreignCargo=true restoredPaidCut=true noReopen=true");
        returnPhysically(s,2,"prospecting-two-cut-no-reopen");
    }

    private static void interruptions(Scene s)throws Exception {
        var saved=save(s);
        s.actor().getCitizenData().setPaused(true);held(s,"paused native owner",saved.bag(),Blocks.STONE.defaultBlockState());restore(s,saved);
        s.actor().getCitizenData().setSaturation(7);held(s,"owner needs food before fresh unpaid cutting",saved.bag(),Blocks.STONE.defaultBlockState());restore(s,saved);
        setting(s.test(),s.colony(),"strategy.allowSpending","false");
        s.test().assertTrue(!spending(s),"The enabled native governor must actually refuse SPENDING before this authority control");
        held(s,"withdrawn spending authority",saved.bag(),Blocks.STONE.defaultBlockState());restore(s,saved);
        s.builder().getModule(BuildingModules.BUILDING_RESOURCES).resetNeededResources();
        s.test().assertTrue(!demand(s),"The real native material bill must actually be absent for this control");
        held(s,"withdrawn native construction bill",saved.bag(),Blocks.STONE.defaultBlockState());restore(s,saved);
        for(var phase:List.of("returning","return_hold")){
            var data=receipt(s);method("ProspectingEpisodes","beginReturn",CompoundTag.class,String.class)
                .invoke(null,data,"fixture accepts a no-cut return after one genuinely paid block");
            if(phase.equals("return_hold")){data.putString("phase",phase);data.remove("worker");data.remove("leaseUntil");data.remove("lastReviewedAt");}
            s.rack().getPersistentData().put(RECEIPT,data);
            held(s,"accepted "+phase+" journey",saved.bag(),Blocks.STONE.defaultBlockState());restore(s,saved);
        }
        for(int slot=0;slot<s.rack().getInventory().getSlots();slot++){
            var stack=s.rack().getInventory().getStackInSlot(slot);
            s.rack().getInventory().setStackInSlot(slot,stack.isEmpty()?new ItemStack(Items.DIRT,64):stack.copyWithCount(stack.getMaxStackSize()));
        }
        s.test().assertTrue(demand(s) && ItemHandlerHelper.insertItemStacked(s.rack().getInventory(),new ItemStack(Items.COBBLESTONE),true).getCount()==1,
            "The receiving-space control must preserve its funded native iron bill while rejecting even the actual first paid cobble");
        held(s,"no receiving Hall room",saved.bag(),Blocks.STONE.defaultBlockState());restore(s,saved);
        dueSupplyFirst(s);var action=supply(s);paid(s,2,action);
        s.test().assertTrue(s.level().isEmptyBlock(s.clearance().get(1)),
            "The same paid owner and geometry must become payable after legitimate authority and space are restored: "+action);
        // Let real server ticks age the genuine first-cut witness. Pausing the
        // exact actor prevents intervening automatic work; no clock, budget,
        // cargo count, witness timestamp or receipt history is rewritten.
        s.actor().getCitizenData().setPaused(true);
        long firstPaidAt=saved.rackData().getCompound(RECEIPT).getLong("lastCutAt");
        var witness=s.actor().getPersistentData().getCompound(BATCH).copy();
        s.test().assertTrue(!witness.isEmpty(),"The timed control must start with a witness created by the two actual paid cuts");
        s.test().runAfterDelay(201,()->aged(s,firstPaidAt,witness));
    }

    private static void aged(Scene s,long firstPaidAt,CompoundTag witness){
        try{
            com.mojang.logging.LogUtils.getLogger().info("PROSPECTING BATCH age setup actualAge={} paused={} noAi={} position={} expectedStand={} sameWitness={} movement={}",
                s.level().getGameTime()-firstPaidAt,s.actor().getCitizenData().isPaused(),s.actor().isNoAi(),s.actor().position(),s.portal(),
                s.actor().getPersistentData().getCompound(BATCH).equals(witness),movementState(s.actor()));
            s.test().assertTrue(s.actor().getCitizenData().isPaused() && s.actor().getPersistentData().getCompound(BATCH).equals(witness),
                "Real elapsed time must preserve the exact paused paid carrier and its unchanged genuine batch witness");
            s.actor().getCitizenData().setPaused(false);
            // A native movement intent can outlive a synchronous NBT restore.
            // This is explicit transaction positioning, with no walk claim:
            // keep all real cargo/history/timestamps and put the same actor
            // back at the payable stand so only witness age can deny cut3.
            s.actor().setPos(Vec3.atBottomCenterOf(s.portal()));s.actor().setOnGround(true);s.actor().setDeltaMovement(Vec3.ZERO);
            s.test().assertTrue(s.level().getGameTime()-firstPaidAt>200 && demand(s) && spending(s)
                && witness.getInt("firstCut")==1 && witness.getInt("lastCut")==2 && receipt(s).getString("phase").equals("active")
                && s.level().getBlockState(s.clearance().get(2)).is(Blocks.STONE)
                && ItemHandlerHelper.insertItemStacked(s.rack().getInventory(),new ItemStack(Items.COBBLESTONE,3),true).isEmpty()
                && (boolean)method("FoundingProspecting","current",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                    .invoke(null,s.level(),s.actor(),s.hall().getID())
                && (boolean)method("FoundingQuarryAccess","inMiningReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                    .invoke(null,s.level(),s.actor(),s.clearance().get(2))
                && method("FoundingQuarryAccess","afterRemovalToStand",IColony.class,ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,BlockPos.class,BlockPos.class)
                    .invoke(null,s.colony(),s.level(),s.hall(),s.actor(),s.clearance().get(2),s.portal().north().below())!=null,
                "After more than 200 real native ticks, authority, exact ownership and actual next-cut return geometry must otherwise remain payable");
            paid(s,2,"before the aged witness review");
            quiet(s);var action=supply(s);paid(s,2,action);
            s.test().assertTrue(s.level().getBlockState(s.clearance().get(2)).is(Blocks.STONE),
                "A first-cut witness older than 200 real ticks must return its existing cargo instead of buying another cut: "+action);
            com.mojang.logging.LogUtils.getLogger().info("PROSPECTING BATCH INTERRUPTION PASS paused=true food=true spending=true nativeBill=true returning=true held=true hallFull=true restoredPaidCut=true actualFirstCutAge={}",
                s.level().getGameTime()-firstPaidAt);
            s.test().succeed();
        }catch(Throwable failure){throw problem(failure);}
        finally{cleanup(s);}
    }

    private static void held(Scene s,String reason,ItemStack[] expectedBag,BlockState expectedSecond)throws Exception {
        quiet(s);var action=supply(s);
        s.test().assertTrue(s.level().getBlockState(s.clearance().get(1))==expectedSecond
            && s.level().getBlockState(s.clearance().get(2)).is(Blocks.STONE) && pick(s).getDamageValue()==1
            && same(expectedBag,s.actor().getCitizenData().getInventory()) && receipt(s).getInt("cuts")==1
            && receipt(s).getInt("lifetimeCuts")==1 && receipt(s).getInt("heading")==0 && receipt(s).getInt("segment")==0
            && s.actor().getPersistentData().getString(CARGO).equals("minecraft:cobblestone")
            && s.actor().getPersistentData().getInt(CARGO_COUNT)==1,
            "Batch refusal must preserve every paid item, original marker, tool and finite geometry for "+reason+": "+action);
        nativeOrder(s);
    }

    private static void paid(Scene s,int cuts,String action){
        s.test().assertTrue(receipt(s).getInt("cuts")==cuts && receipt(s).getInt("lifetimeCuts")==cuts
            && receipt(s).getInt("worker")==s.actor().getCitizenData().getId() && receipt(s).getInt("heading")==0
            && receipt(s).getInt("segment")==0 && receipt(s).getInt("episode")==0 && pick(s).getDamageValue()==cuts
            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==cuts
            && s.actor().getPersistentData().getString(CARGO).equals("minecraft:cobblestone")
            && s.actor().getPersistentData().getInt(CARGO_COUNT)==cuts,
            "Each same-stand cut must pay exactly one native drop and tool use on the same owner without changing finite geometry: "+action+" receipt="+receipt(s));
        nativeOrder(s);
    }

    private static Saved save(Scene s){return new Saved(s.actor().getPersistentData().copy(),s.rack().getPersistentData().copy(),
        inventory(s.actor().getCitizenData().getInventory()),inventory(s.rack().getInventory()));}
    /**
     * Synchronous guard scenarios restore only the genuine first-cut NBT and
     * inventory, not a complete runtime/goal snapshot. Their final payable
     * control must still succeed with the resulting native movement intent.
     */
    private static void restore(Scene s,Saved saved){
        replace(s.actor().getPersistentData(),saved.actorData());replace(s.rack().getPersistentData(),saved.rackData());
        restoreInventory(s.actor().getCitizenData().getInventory(),saved.bag());restoreInventory(s.rack().getInventory(),saved.hall());
        s.actor().getCitizenData().setPaused(false);s.actor().getCitizenData().setSaturation(20);
        setting(s.test(),s.colony(),"strategy.allowSpending","true");
        s.builder().getModule(BuildingModules.BUILDING_RESOURCES).resetNeededResources();
        s.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(ModBlocks.blockRack),1);
        s.level().setBlockAndUpdate(s.clearance().get(1),Blocks.STONE.defaultBlockState());s.rack().setChanged();
    }
    private static void replace(CompoundTag target,CompoundTag saved){for(var key:target.getAllKeys().stream().toList()){target.remove(key);}target.merge(saved.copy());}
    private static void quiet(Scene s){for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
        s.rack().getPersistentData().putLong(key,s.level().getGameTime()+80);}}
    private static void dueSupplyFirst(Scene s){quiet(s);s.rack().getPersistentData().remove("colonyautopilot:next_forage");
        s.rack().getPersistentData().remove("colonyautopilot:next_specialist_tools");s.rack().getPersistentData().putBoolean("colonyautopilot:founding_supplies_turn",false);}
    private static CompoundTag receipt(Scene s){return s.rack().getPersistentData().getCompound(RECEIPT);}
    private static ItemStack pick(Scene s){return s.actor().getCitizenData().getInventory().getStackInSlot(0);}
    private static boolean demand(Scene s)throws Exception{return (boolean)method("HutRecipeProcurement","prospectingDemandCurrent",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class)
        .invoke(null,s.colony(),s.level(),s.hall(),s.rack());}
    private static boolean spending(Scene s)throws Exception{
        var category=Class.forName("com.backwards.colonyautopilot.StrategicPolicy$Category");
        var spending=java.util.Arrays.stream(category.getEnumConstants()).filter(value->((Enum<?>)value).name().equals("SPENDING")).findFirst().orElseThrow();
        return (boolean)method("GovernorSettings","permits",IColony.class,category).invoke(null,s.colony(),spending);
    }
    private static String movementState(AbstractEntityCitizen actor)throws Exception{
        var result=new StringBuilder("navigationTarget=").append(actor.getNavigation().getTargetPos()).append(" navigationDone=").append(actor.getNavigation().isDone());
        for(var entry:actor.goalSelector.getAvailableGoals()){
            var goal=entry.getGoal();if(!goal.getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")){continue;}
            result.append(" forageRunning=").append(entry.isRunning());
            for(var name:List.of("bush","hallPos","raw","travelOnly","prospectingHall","expires")){
                var field=goal.getClass().getDeclaredField(name);field.setAccessible(true);result.append(' ').append(name).append('=').append(field.get(goal));
            }
        }
        return result.toString();
    }
    private static String prospect(Scene s)throws Exception{return (String)method("FoundingProspecting","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
        .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());}
    private static String supply(Scene s)throws Exception{return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());}
    private static Method method(String owner,String name,Class<?>...args)throws Exception{var method=Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name,args);method.setAccessible(true);return method;}
    private static void nativeOrder(Scene s){s.test().assertTrue(s.builder().getWorkOrder()==s.order()
        && s.colony().getWorkManager().getWorkOrder(s.order().getID())==s.order() && s.order().getClaimedBy().equals(s.builder().getID())
        && s.actor().getCitizenData().getEntity().orElseThrow()==s.actor() && s.actor().getCitizenData().getJob()==null,
        "The batch must retain its original citizen entity, unemployed job and exact native Builder order");}
    private static ItemStack[] inventory(IItemHandler bag){var saved=new ItemStack[bag.getSlots()];for(int i=0;i<saved.length;i++){saved[i]=bag.getStackInSlot(i).copy();}return saved;}
    private static void restoreInventory(IItemHandlerModifiable bag,ItemStack[] saved){for(int i=0;i<saved.length;i++){bag.setStackInSlot(i,saved[i].copy());}}
    private static boolean same(ItemStack[] saved,IItemHandler bag){for(int i=0;i<saved.length;i++){if(!ItemStack.matches(saved[i],bag.getStackInSlot(i))){return false;}}return true;}
    private static int count(IItemHandler bag,Item item){int count=0;for(int slot=0;slot<bag.getSlots();slot++){if(bag.getStackInSlot(slot).is(item)){count+=bag.getStackInSlot(slot).getCount();}}return count;}
    private static void clear(IItemHandlerModifiable bag){for(int slot=0;slot<bag.getSlots();slot++){bag.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid batch fixture setting "+key);}
    private static void cleanup(Scene s){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();
        for(var chunk:s.forced()){s.level().setChunkForced(chunk.x,chunk.z,false);}}
    private static RuntimeException problem(Throwable failure){
        com.mojang.logging.LogUtils.getLogger().error("PROSPECTING BATCH fixture failure",failure);
        while(failure.getCause()!=null && failure.getCause()!=failure){failure=failure.getCause();}
        return failure instanceof RuntimeException runtime?runtime:new IllegalStateException(failure);
    }
}
