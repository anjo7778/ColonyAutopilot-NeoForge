// GPL-3.0. Finite-stock native economic tests, not earned settlement or Ballista combat evidence.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.api.AddonApi;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.placement.StructurePlacer;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.util.LoadOnlyStructureHandler;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderDecoration;
import com.mojang.authlib.GameProfile;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_artillery_platform")
@PrefixGameTestTemplate(false)
public final class NativeArtilleryPlatformGameTest
{
    private static final String PACK = "Colony Overhaul - Artillery";
    private static final String PATH = "infrastructure/artillery/spruce1.blueprint";
    private static final String BASE = "com.backwards.colonyautopilot.";
    private static int nextSite;

    @GameTest(template="colony",batch="platform_a_cancel",timeoutTicks=2400)
    public static void cancelledNativePlatformCannotStayStartedOrReplayAfterLedgerReload(final GameTestHelper test)
    {
        start(test,true);
    }

    @GameTest(template="colony",batch="platform_b_build",timeoutTicks=48000)
    public static void oneFundedNativeBuilderPlatformCompletesAndKeepsItsPaidReceipt(final GameTestHelper test)
    {
        start(test,false);
    }

    @GameTest(template="colony",batch="platform_c_replacement",timeoutTicks=2400)
    public static void removedPlatformRequestCannotTakeOverAnIndependentReplacementOrder(final GameTestHelper test)
    {
        start(test,true,true);
    }

    private static void start(final GameTestHelper test,final boolean cancel)
    {
        start(test,cancel,false);
    }

    private static void start(final GameTestHelper test,final boolean cancel,final boolean replacement)
    {
        if(StructurePacks.getStructurePack("Caledonia")==null || StructurePacks.getStructurePack(PACK)==null)
        {
            test.runAfterDelay(10,()->start(test,cancel,replacement));return;
        }
        final var future=StructurePacks.getBlueprintFuture(PACK,PATH,test.getLevel().registryAccess());
        test.startSequence().thenWaitUntil(()->test.assertTrue(future.getNow(null)!=null,"Waiting for the exact supplied platform blueprint"))
          .thenExecute(()->new Scenario(test,future.getNow(null),cancel,replacement).start());
    }

    private static final class Scenario
    {
        final GameTestHelper test;
        final ServerLevel level;
        final Blueprint blueprint;
        final boolean cancel;
        final boolean replacement;
        final BlockPos center;
        final BlockPos anchor;
        final ServerPlayer owner;
        final Colony colony;
        final IBuilding builder;
        ICitizenData worker;
        final IItemHandler rack;
        final AddonApi.Access access;
        final AddonApi.ColonyRef ref;
        final AddonApi.Request request;
        final Map<Item,Integer> bill=new LinkedHashMap<>();
        final Map<BlockPos,net.minecraft.world.level.block.state.BlockState> expected=new LinkedHashMap<>();
        final List<Integer> observedOrders=new ArrayList<>();
        FoundingMovementAudit movement;
        int phase;
        long since;
        int nativeOrder;
        int replacementOrder;
        long startActions;
        boolean closed;

        Scenario(final GameTestHelper test,final Blueprint blueprint,final boolean cancel,final boolean replacement)
        {
            this.test=test;this.level=test.getLevel();this.blueprint=blueprint;this.cancel=cancel;this.replacement=replacement;
            center=test.absolutePos(new BlockPos(5000+512*(nextSite++),12,5000));anchor=center.south(18);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());level.setDayTime(2000);
            owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"PlatformOwner"));
            owner.setPos(center.getX()+.5,center.getY(),center.getZ()+.5);
            colony=(Colony)IColonyManager.getInstance().createColony(level,center,owner,"Finite native platform","Caledonia");
            require(colony!=null,"Native colony missing");
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
            for(int x=(center.getX()-40)>>4;x<=(center.getX()+40)>>4;x++)
            {for(int z=(center.getZ()-40)>>4;z<=(center.getZ()+40)>>4;z++){level.setChunkForced(x,z,true);}}
            for(final var pos:BlockPos.betweenClosed(center.offset(-35,0,-35),center.offset(35,8,35)))
            {level.setBlock(pos,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);}
            NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",2);
            final var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if(arrivals.getValue()){arrivals.trigger();}
            builder=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,center.east(10),"fundamentals/builder",5);
            rack=NativeStrategicGovernorGameTests.rack(test,builder);
            for(final String pair:List.of("growth.enabled=false","growth.buildPaths=false","autoupgrade.enabled=false",
              "research.autoResearch=false","production.enabled=false","providence.enabled=false","planning.emergencyManagement=false",
              "strategy.enabled=true","strategy.mode=auto","cooperation.enabled=true","cooperation.publicWorks=true"))
            {final var parts=pair.split("=",2);set(parts[0],parts[1]);}
            access=ColonyGameTests.researchAddon;require(access!=null,"Provider access missing");
            ref=new AddonApi.ColonyRef(colony.getDimension().location(),colony.getID());
            final var region=new AddonApi.Region(id("site_"+colony.getID()),anchor.offset(-4,-1,-4),anchor.offset(4,7,7));
            request=new AddonApi.Request(ref,id("platform_"+colony.getID()),65,
              new AddonApi.Infrastructure(ResourceLocation.fromNamespaceAndPath("colonyoverhaul",PATH),anchor,0),region,List.of());
            blueprint.setRotationMirror(RotationMirror.NONE,level);
            final var reader=new LoadOnlyStructureHandler(level,anchor,blueprint,RotationMirror.NONE);
            final var placer=new StructurePlacer(reader);
            for(final var relative:BlockPos.betweenClosed(BlockPos.ZERO,new BlockPos(blueprint.getSizeX()-1,blueprint.getSizeY()-1,blueprint.getSizeZ()-1)))
            {
                final var state=blueprint.getBlockState(relative);if(state.isAir()){continue;}
                final var actual=reader.getProgressPosInWorld(relative);
                expected.put(actual.immutable(),state);
                for(final var stack:placer.getResourceRequirements(level,actual,relative,state,blueprint.getTileEntityData(actual,relative)).getRequiredItems())
                {bill.merge(stack.getItem(),stack.getCount(),Integer::sum);}
            }
            require(!bill.isEmpty() && expected.size()>50 && blueprint.getEntities().length==0,"Exact native platform bill is unavailable");
        }

        void start()
        {
            require(access.submit(request).state()==AddonApi.State.REJECTED,"Infrastructure request ignored owner consent");
            authorize("infrastructure");authorize("regions");
            require(access.submit(request).state()==AddonApi.State.ACCEPTED,"Authorized stable request was rejected");
            test.runAfterDelay(10,this::staffWhenReady);
        }

        private void staffWhenReady()
        {
            if(!level.isPositionEntityTicking(builder.getID()))
            {test.runAfterDelay(1,this::staffWhenReady);return;}
                final var staff=builder.getModule(WorkerBuildingModule.class);
                NativeStrategicGovernorGameTests.staff(test,colony,builder,staff,builder.getID().south());
                worker=builder.getAllAssignedCitizen().iterator().next();
                worker.getCitizenSkillHandler().incrementLevel(staff.getPrimarySkill(),49);
                worker.getCitizenSkillHandler().incrementLevel(staff.getSecondarySkill(),49);
                startActions=worker.getJob().getActionsDone();
                movement=FoundingMovementAudit.start(test,colony,true,replacement ? "platform-replacement" : cancel ? "platform-cancel" : "platform-build");
                since=test.getTick();
                movement.onObservedTick(ignored->tick());
        }

        void tick()
        {
            if(closed){return;}
            colony.getPackageManager().getCloseSubscribers().add(owner);
            final var status=access.status(ref,request.id());
            final var orders=colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class);
            for(final var order:orders)
            {
                require(order.getLocation().equals(anchor) && order.getStructurePack().equals(PACK) && order.getStructurePath().equals(PATH),"Foreign native infrastructure order");
                if(order.getID()!=replacementOrder && !observedOrders.contains(order.getID())){observedOrders.add(order.getID());}
            }
            require(observedOrders.size()<=1,"A stable platform request dispatched duplicate native orders");
            if(phase==0)
            {
                require(orders.isEmpty() && status.state()!=AddonApi.State.COMPLETED,"An unfunded platform queued or completed");
                if(test.getTick()-since<300){return;}
                for(final var entry:bill.entrySet()){put(new ItemStack(entry.getKey(),entry.getValue()));}
                put(new ItemStack(Items.IRON_AXE));put(new ItemStack(Items.IRON_PICKAXE));put(new ItemStack(Items.IRON_SHOVEL));
                put(new ItemStack(Items.BREAD,32));put(new ItemStack(Items.DIRT,32));
                System.out.println("PLATFORM_NATIVE_BILL colony="+colony.getID()+" bill="+describeBill()+" blocks="+expected.size()+" cancel="+cancel);
                phase=1;since=test.getTick();
            }
            else if(phase==1)
            {
                if(orders.isEmpty())
                {
                    if(test.getTick()%200==0){System.out.println("PLATFORM_WAIT colony="+colony.getID()+" status="+status);}
                    require(test.getTick()-since<1800,"Funded platform did not acquire a native order: "+status);return;
                }
                require(orders.size()==1 && status.state()==AddonApi.State.STARTED,"Native order and addon handoff disagree: "+status);
                nativeOrder=orders.getFirst().getID();
                for(int i=0;i<16;i++){final var replay=access.submit(request);require(replay.state()==AddonApi.State.STARTED,"Stable pending request restarted: "+replay);}
                reloadLedger();
                require(access.status(ref,request.id()).state()==AddonApi.State.STARTED
                  && colony.getWorkManager().getWorkOrder(nativeOrder)==orders.getFirst(),"Ledger reload replaced the native work order");
                if(cancel)
                {
                    require(level.getBlockEntity(anchor)==null,"Cancellation test began after platform controller placement");
                    colony.getWorkManager().removeWorkOrder(nativeOrder);
                    if(replacement)
                    {
                        final var independent=WorkOrderDecoration.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,
                          PACK,PATH,"Independent native replacement",anchor,RotationMirror.NONE,0);
                        independent.setBlueprint(blueprint,level);
                        colony.getWorkManager().addWorkOrder(independent,false);
                        replacementOrder=independent.getID();
                        require(replacementOrder>0 && replacementOrder!=nativeOrder,"Independent replacement did not receive a distinct native identity");
                    }
                }
                phase=2;since=test.getTick();
            }
            else if(phase==2 && cancel)
            {
                if(test.getTick()-since<400){return;}
                require(status.state()==AddonApi.State.FAILED,"Cancelled native platform remained nonterminal: "+status);
                reloadLedger();
                require(access.submit(request).state()==AddonApi.State.FAILED,"Cancelled platform replayed after reload");
                require(replacement ? orders.size()==1 && orders.getFirst().getID()==replacementOrder
                  && orders.getFirst().getTranslationKey().equals("Independent native replacement") : orders.isEmpty(),
                  "The old platform request changed independently owned replacement work");
                finish(replacement ? "original request failed; independent replacement preserved" : "cancelled identity preserved");
            }
            else if(phase==2)
            {
                if(status.state()==AddonApi.State.COMPLETED)
                {
                    require(orders.isEmpty(),"Completed platform retains native construction order");
                    verifyPhysical();
                    require(worker.getJob().getActionsDone()>startActions,"No native Builder work actions recorded");
                    reloadLedger();
                    require(access.submit(request).state()==AddonApi.State.COMPLETED,"Paid completed receipt reopened after reload");
                    final var deck=anchor.above(2);level.destroyBlock(deck,false);
                    require(access.submit(request).state()==AddonApi.State.COMPLETED,"Later damage replayed the completed construction bill");
                    phase=3;since=test.getTick();
                }
                else if(test.getTick()%1000==0)
                {
                    System.out.println("PLATFORM_BUILD colony="+colony.getID()+" tick="+test.getTick()+" status="+status+" orders="+orders.size()
                      +" placed="+expected.entrySet().stream().filter(e->level.getBlockState(e.getKey()).is(e.getValue().getBlock())).count()
                      +" actions="+worker.getJob().getActionsDone()+" position="+worker.getEntity().orElseThrow().position());
                }
            }
            else if(phase==3 && test.getTick()-since>=300)
            {
                require(status.state()==AddonApi.State.COMPLETED && orders.isEmpty(),"Completed work duplicated after later damage");
                finish("funded Builder completed original bill; durable receipt");
            }
        }

        private void verifyPhysical()
        {
            for(final var entry:expected.entrySet())
            {
                final var actual=level.getBlockState(entry.getKey());
                require(actual.is(entry.getValue().getBlock()),"Native platform ended with missing block at "+entry.getKey()+": "+actual);
            }
            for(final var entry:bill.entrySet())
            {
                if(entry.getKey()==Items.AIR){continue;}
                final int remaining=count(builder.getItemHandlerCap(),entry.getKey())+count(worker.getInventory(),entry.getKey());
                // The aggregate native building inventory includes its registered rack.
                if(entry.getKey()==Items.SPRUCE_PLANKS || entry.getKey()==Items.SPRUCE_LOG || entry.getKey()==Items.SPRUCE_STAIRS)
                {require(remaining==0,"Completed platform did not consume the exact supplied "+entry.getKey()+": "+remaining+" left");}
            }
        }

        private void put(final ItemStack stack)
        {
            require(ItemHandlerHelper.insertItemStacked(rack,stack,false).isEmpty(),"Finite fixture rack overflow: "+stack);
        }
        private void authorize(final String capability)
        {
            try
            {
                final var source=level.getServer().createCommandSourceStack().withLevel(level).withEntity(owner).withPermission(0).withSource(CommandSource.NULL);
                require(level.getServer().getCommands().getDispatcher().execute("colonyautopilot addons authorize "+ColonyGameTests.NAMESPACE+" "+capability+" "+colony.getID(),source)==1,"Owner consent failed");
            }
            catch(Exception failure){throw new IllegalStateException(failure);}
        }
        private void set(final String key,final String value)
        {require(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Unknown setting "+key);}
        private void reloadLedger()
        {
            try
            {
                final var type=Class.forName(BASE+"AddonOrders");
                final var current=(SavedData)method(type,"get",ServerLevel.class).invoke(null,level);
                final var serialized=current.save(new CompoundTag(),level.registryAccess());
                final var restored=(SavedData)method(type,"read",CompoundTag.class,HolderLookup.Provider.class).invoke(null,serialized,level.registryAccess());
                require(serialized.equals(restored.save(new CompoundTag(),level.registryAccess())),"Economic ledger round-trip changed identity or payment receipts");
                level.getDataStorage().set("colonyautopilot_addon_orders",restored);
            }
            catch(Exception failure){throw new IllegalStateException("Native ledger reload failed",failure);}
        }
        private String describeBill()
        {final var result=new LinkedHashMap<String,Integer>();bill.forEach((item,count)->result.put(BuiltInRegistries.ITEM.getKey(item).toString(),count));return result.toString();}
        private void require(final boolean condition,final String problem){test.assertTrue(condition,problem);}
        private void finish(final String result)
        {
            closed=true;movement.finish();
            System.out.println("PLATFORM_EVIDENCE colony="+colony.getID()+" result="+result+" nativeOrder="+nativeOrder+" distinctOrders="+observedOrders
              +" bill="+describeBill()+" blocks="+expected.size()+" actions="+worker.getJob().getActionsDone()+" testTicks="+test.getTick());
            test.succeed();IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);
        }
    }

    private static int count(final IItemHandler inventory,final Item item)
    {if(inventory==null){return 0;}int count=0;for(int slot=0;slot<inventory.getSlots();slot++){final var stack=inventory.getStackInSlot(slot);if(stack.is(item)){count+=stack.getCount();}}return count;}
    private static ResourceLocation id(final String path){return ResourceLocation.fromNamespaceAndPath(ColonyGameTests.NAMESPACE,path);}
    private static Method method(final Class<?> type,final String name,final Class<?>...args)throws Exception
    {final var result=type.getDeclaredMethod(name,args);result.setAccessible(true);return result;}
}
