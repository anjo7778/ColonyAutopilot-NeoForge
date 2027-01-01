// GPL-3.0. Funded native Sawmill output feeds the real bounded monitor and growth decision.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.api.AddonApi;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@GameTestHolder("colonyautopilot_workshop_capacity")
@PrefixGameTestTemplate(false)
public final class WorkshopCapacityGameTest
{
    private static final Map<AddonApi.ColonyRef,Integer> PROVIDER_LEVELS=new java.util.HashMap<>();

    static java.util.OptionalInt providerCapacity(final AddonApi.ColonyRef colony,final AddonApi.CapacityQuery query)
    {
        if(!PROVIDER_LEVELS.containsKey(colony)) { return java.util.OptionalInt.empty(); }
        PROVIDER_LEVELS.put(colony,query.level());
        return java.util.OptionalInt.of(query.level()>=3?1:Math.min(2,query.nativeLimit()));
    }

    @GameTest(template="colony",batch="native_workshop_capacity",timeoutTicks=26000)
    public static void sustainedPaidNativeCraftingChoosesCapacityWhileInputsDeliveriesAndVacanciesHold(final GameTestHelper test)
    {
        if(StructurePacks.getStructurePack("Caledonia")==null)
        { test.runAfterDelay(5,()->sustainedPaidNativeCraftingChoosesCapacityWhileInputsDeliveriesAndVacanciesHold(test));return; }
        final var level=test.getLevel();
        final var center=test.absolutePos(new BlockPos(5,12,5));
        final var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"CapacityFixture"));
        owner.setPos(center.getX()+.5,center.getY(),center.getZ()+.5);
        level.addNewPlayer(owner);
        final var colony=(Colony)IColonyManager.getInstance().createColony(level,center,owner,"Funded native capacity","Caledonia");
        try
        {
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
            for(int x=(center.getX()-24)>>4;x<=(center.getX()+24)>>4;x++)
            { for(int z=(center.getZ()-24)>>4;z<=(center.getZ()+24)>>4;z++) { level.setChunkForced(x,z,true); } }
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
            level.setDayTime(2400);
            for(final String key:List.of("growth.enabled","autoupgrade.enabled","providence.enabled","research.autoResearch",
              "workshops.warehouseStock","workshops.teachRecipes","cooperation.sameHutHandcraftTeams")) { setting(test,colony,key,"false"); }
            setting(test,colony,"strategy.mode","auto");
            setting(test,colony,"production.enabled","true");
            setting(test,colony,"production.discoverRecipes","true");
            final var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center.west(10),"fundamentals/townhall",1);
            final var mill=(BuildingSawmill)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutSawmill,center,"craftsmanship/carpentry/sawmill",1);
            final var tile=(AbstractTileEntityColonyBuilding)level.getBlockEntity(center);
            tile.setSchematicCorners(center.offset(-5,-1,-5),center.offset(5,3,5));
            mill.setCorners(center.offset(-5,-1,-5),center.offset(5,3,5));
            tile.setPositionedTags(Map.of(new BlockPos(0,0,2),List.of("work")));
            final var workers=mill.getModule(BuildingModules.SAWMILL_WORK);
            workers.setHiringMode(HiringMode.AUTO);
            NativeStrategicGovernorGameTests.staff(test,colony,mill,workers,center.south(2));
            final var citizen=workers.getFirstCitizen();
            final var actor=citizen.getEntity().orElseThrow();
            actor.setNoAi(true);
            citizen.setSaturation(20);
            final var research=IGlobalResearchTree.getInstance().getResearch(ResourceLocation.parse("minecolonies:technology"),ResourceLocation.parse("minecolonies:technology/woodwork"));
            final var effect=colony.getResearchManager().getResearchEffectIdFrom(ModBlocks.blockHutSawmill);
            research.getEffects().stream().filter(e->e.getId().equals(effect)).forEach(colony.getResearchManager().getResearchEffects()::applyEffect);
            final var registry=construct("RegistryRecipes");
            final var templates=(List<?>)method(registry.getClass(),"forOutput",ServerLevel.class,ItemStack.class)
              .invoke(registry,level,new ItemStack(Items.OAK_PLANKS));
            Object chosen=null;
            for(final var template:templates)
            {
                if(ResourceLocation.parse("minecraft:oak_planks").equals(method(template.getClass(),"id").invoke(template))) { chosen=template;break; }
            }
            test.assertTrue(chosen!=null,"The capacity fixture needs the actual installed oak-planks recipe");
            final int grid=(int)method(chosen.getClass(),"grid").invoke(chosen);
            final var ingredients=new ArrayList<ItemStack>();
            for(int i=0;i<grid*grid;i++) { ingredients.add(i==0?new ItemStack(Items.OAK_LOG):ItemStack.EMPTY); }
            final var recipe=(IRecipeStorage)method(chosen.getClass(),"storage",ServerLevel.class,List.class).invoke(chosen,level,ingredients);
            test.assertTrue(recipe!=null,"The exact installed grid could not be represented natively");
            final var token=IColonyManager.getInstance().getRecipeManager().checkOrAddRecipe(recipe);
            test.assertTrue(mill.getModule(BuildingModules.SAWMILL_CRAFT).addRecipe(token),"Native Sawmill refused the ordinary installed recipe");
            final var rackAt=center.west(3);
            level.setBlockAndUpdate(rackAt,ModBlocks.blockRack.defaultBlockState());
            mill.registerBlockPosition(level.getBlockState(rackAt),rackAt,level);
            final var rack=((TileEntityRack)level.getBlockEntity(rackAt)).getInventory();
            for(int i=0;i<8;i++) { citizen.getInventory().setStackInSlot(i,new ItemStack(Items.OAK_LOG,64)); }
            citizen.getInventory().setStackInSlot(8,new ItemStack(Items.STONE_AXE));
            citizen.getInventory().setStackInSlot(9,new ItemStack(Items.BREAD,32));
            rack.setStackInSlot(0,new ItemStack(Items.OAK_LOG,64));
            for(int i=0;i<12;i++) { hall.createRequest(new Stack(new ItemStack(Items.OAK_PLANKS,256),256,256),false); }
            final var monitor=construct("ProductionMonitoring");
            final var update=method(monitor.getClass(),"update",IColony.class);
            final long began=level.getGameTime();
            class Observe
            {
                int polls;
                void check()
                {
                    try
                    {
                        colony.getPackageManager().getCloseSubscribers().add(owner);
                        final var snapshot=update.invoke(monitor,colony);
                        final var reviews=(List<?>)method(snapshot.getClass(),"capacity").invoke(snapshot);
                        Object reviewed=null;
                        for(final var review:reviews)
                        { if(center.equals(method(review.getClass(),"site").invoke(review))) { reviewed=review;break; } }
                        if(reviewed!=null)
                        {
                            final var pressure=method(reviewed.getClass(),"pressure").invoke(reviewed);
                            final var inspection=method(reviewed.getClass(),"inspection").invoke(reviewed);
                            final int windows=(int)method(pressure.getClass(),"productiveWindows").invoke(pressure);
                            final boolean busy=(boolean)method(inspection.getClass(),"busy").invoke(inspection);
                            if(polls%5==0) { com.mojang.logging.LogUtils.getLogger().info("CAPACITY_NATIVE elapsed={} output={} pressure={} inspection={} ai={}",
                                level.getGameTime()-began,method(reviewed.getClass(),"output").invoke(reviewed),pressure,inspection,citizen.getJob().getWorkerAI().getState()); }
                            if(windows>=2 && busy)
                            {
                                actor.setNoAi(true);
                                final var funded=goals(test,colony,reviewed);
                                test.assertTrue(targets(funded)==1,"Sustained funded native overload did not choose exactly one capacity action: "+funded);
                                test.assertTrue(576-count(citizen.getInventory(),Items.OAK_LOG)-count(rack,Items.OAK_LOG)>0,
                                  "Capacity evidence must consume actual fixture logs through native crafting");
                                final int outputBefore=count(citizen.getInventory(),Items.OAK_PLANKS)+count(rack,Items.OAK_PLANKS)
                                  +count(((TileEntityRack)level.getBlockEntity(hall.getID())).getInventory(),Items.OAK_PLANKS);
                                test.assertTrue(outputBefore>0,"Recorded output needs physical native planks");
                                final var inputRequest=mill.createRequest(citizen,new Stack(new ItemStack(Items.DIAMOND),1,1),false);
                                test.assertTrue(targets(goals(test,colony,reviewed))==0,"Cached pressure bypassed a new native input/delivery request");
                                colony.getRequestManager().updateRequestState(inputRequest,RequestState.CANCELLED);
                                citizen.setPaused(true);
                                test.assertTrue(targets(goals(test,colony,reviewed))==0,"Cached pressure bypassed a newly paused native worker");
                                citizen.setPaused(false);
                                workers.setHiringMode(HiringMode.MANUAL);
                                test.assertTrue(targets(goals(test,colony,reviewed))==0,"Cached pressure bypassed manual staffing");
                                workers.setHiringMode(HiringMode.AUTO);
                                final var crafting=mill.getModule(BuildingModules.SAWMILL_CRAFT);
                                final int recipeIndex=crafting.getRecipes().indexOf(token);
                                crafting.toggle(recipeIndex);
                                test.assertTrue(targets(goals(test,colony,reviewed))==0,"Cached pressure bypassed a newly disabled recipe");
                                crafting.toggle(recipeIndex);
                                final var shield=method(Class.forName("com.backwards.colonyautopilot.DashboardSiteSettings"),"setBuilding",
                                  IColony.class,BlockPos.class,ResourceLocation.class,boolean.class);
                                shield.invoke(null,colony,center,ResourceLocation.parse("minecolonies:blockhutsawmill"),true);
                                test.assertTrue(targets(goals(test,colony,reviewed))==0,"Cached pressure bypassed a newly protected workplace");
                                shield.invoke(null,colony,center,ResourceLocation.parse("minecolonies:blockhutsawmill"),false);
                                test.assertTrue(targets(goals(test,colony,reviewed))==1,"Restored current native conditions lost the still-valid observed capacity need");
                                WorkshopHousingGameTest.verify(test,colony,mill,reviewed);
                                clear(citizen.getInventory(),Items.OAK_LOG);clear(rack,Items.OAK_LOG);
                                test.assertTrue(targets(goals(test,colony,reviewed))==0,"Cached pressure bypassed input starvation");
                                WorkshopHousingGameTest.assertNoHousing(test,colony,"Exhausted local paid inputs must withdraw capacity labor without duplicating homes");
                                // A controlled new supply and an existing empty native workshop test reuse.
                                rack.setStackInSlot(0,new ItemStack(Items.OAK_LOG));
                                final var vacant=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutSawmill,center.east(12),"craftsmanship/carpentry/sawmill",1);
                                vacant.getModule(BuildingModules.SAWMILL_WORK).setHiringMode(HiringMode.AUTO);
                                test.assertTrue(targets(goals(test,colony,reviewed))==0,"An existing compatible native vacancy caused another placement");
                                final var ref=new AddonApi.ColonyRef(level.dimension().location(),colony.getID());
                                PROVIDER_LEVELS.put(ref,0);
                                final var source=level.getServer().createCommandSourceStack().withLevel(level).withEntity(owner)
                                  .withPermission(0).withSource(net.minecraft.commands.CommandSource.NULL);
                                for(final String command:List.of("addons authorize "+ColonyGameTests.NAMESPACE+" progression "+colony.getID(),
                                  "addons progression select "+ColonyGameTests.NAMESPACE+" "+colony.getID()))
                                { test.assertTrue(level.getServer().getCommands().getDispatcher().execute("colonyautopilot "+command,source)==1,"Could not select fixture progression provider"); }
                                final var projection=method(Class.forName("com.backwards.colonyautopilot.ProviderProgression"),"staffLimitAtLevel",
                                  IBuilding.class,com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class,int.class,int.class);
                                test.assertTrue((int)projection.invoke(null,mill,workers,2,2)==2 && PROVIDER_LEVELS.get(ref)==2,
                                  "Capacity provider did not observe proposed level two");
                                test.assertTrue((int)projection.invoke(null,mill,workers,2,3)==1 && PROVIDER_LEVELS.get(ref)==3 && mill.getBuildingLevel()==1,
                                  "Future capacity projection queried the current level or mutated the native building");
                                PROVIDER_LEVELS.remove(ref);
                                com.mojang.logging.LogUtils.getLogger().info("CAPACITY_NATIVE PASS funded decision={} physical planks={} input/delivery/vacancy holds verified",funded,outputBefore);
                                close();test.succeed();return;
                            }
                        }
                        test.assertTrue(++polls<120,"No sustained native crafting evidence within the bounded fixture; current reviews="+reviews
                          +" ai="+citizen.getJob().getWorkerAI().getState()+" actor="+actor.blockPosition());
                        test.runAfterDelay(200,this::check);
                    }
                    catch(final Exception e)
                    {
                        com.mojang.logging.LogUtils.getLogger().error("Native workshop capacity regression", e);
                        close();
                        Throwable cause=e;while(cause.getCause()!=null) { cause=cause.getCause(); }
                        throw new IllegalStateException("Native workshop capacity regression: "+cause.getMessage(),e);
                    }
                }
                void close()
                {
                    IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);
                    level.removePlayerImmediately(owner,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
                }
            }
            actor.setNoAi(false);
            test.runAfterDelay(20,new Observe()::check);
        }
        catch(final Exception e)
        {
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);
            level.removePlayerImmediately(owner,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            throw new IllegalStateException("Could not stage native capacity fixture",e);
        }
    }

    private static List<?> goals(final GameTestHelper test,final IColony colony,final Object review) throws Exception
    {
        setting(test,colony,"growth.enabled","true");
        try { return (List<?>)method(Class.forName("com.backwards.colonyautopilot.WorkshopCapacity"),"goals",IColony.class,ServerLevel.class,List.class,int.class,Set.class)
            .invoke(construct("WorkshopCapacity"),colony,test.getLevel(),List.of(review),1,Set.of()); }
        finally { setting(test,colony,"growth.enabled","false"); }
    }
    private static int targets(final List<?> goals) throws Exception
    {
        int count=0;
        for(final var goal:goals) { count+=((List<?>)method(goal.getClass(),"choices").invoke(goal)).size(); }
        return count;
    }
    private static int count(final net.neoforged.neoforge.items.IItemHandler inventory,final net.minecraft.world.item.Item item)
    {
        int result=0;for(int slot=0;slot<inventory.getSlots();slot++) { if(inventory.getStackInSlot(slot).is(item)) { result+=inventory.getStackInSlot(slot).getCount(); } }return result;
    }
    private static void clear(final net.neoforged.neoforge.items.IItemHandlerModifiable inventory,final net.minecraft.world.item.Item item)
    { for(int slot=0;slot<inventory.getSlots();slot++) { if(inventory.getStackInSlot(slot).is(item)) { inventory.setStackInSlot(slot,ItemStack.EMPTY); } } }
    private static Object construct(final String name) throws Exception
    { final var ctor=Class.forName("com.backwards.colonyautopilot."+name).getDeclaredConstructor();ctor.setAccessible(true);return ctor.newInstance(); }
    private static Method method(final Class<?> owner,final String name,final Class<?>...types) throws Exception
    { final var method=owner.getDeclaredMethod(name,types);method.setAccessible(true);return method; }
    private static void setting(final GameTestHelper test,final IColony colony,final String name,final String value)
    { test.assertTrue(ColonySettings.set(colony,ColonySettings.key(name),value,"GameTest",false)==null,"Could not set "+name); }
}
