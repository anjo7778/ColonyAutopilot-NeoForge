// GPL-3.0. Native recipe, finite payment, station, ownership and movement controls.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.domumornamentum.recipe.architectscutter.ArchitectsCutterRecipe;
import com.ldtteam.domumornamentum.recipe.architectscutter.ArchitectsCutterRecipeInput;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

@GameTestHolder("colonyautopilot_founding_cutter")
@PrefixGameTestTemplate(false)
public final class FoundingArchitectCraftGameTest
{
    private static final String KEY = "colonyautopilot:founding_architect_cutter";

    @GameTest(template="colony",batch="cutter_paid_walk_reload",timeoutTicks=2400)
    public static void founderPaysForNativeCutterWalksAndCutsExactBillAcrossRackReload(GameTestHelper test) throws Exception
    {
        if (!ready(test)) { test.runAfterDelay(10, () -> retry(test,0)); return; }
        var s = scene(test);
        fundStationIngredients(s);
        s.rack().getInventory().setStackInSlot(3,new ItemStack(Items.SPRUCE_PLANKS,2));
        s.rack().getInventory().setStackInSlot(4,new ItemStack(Items.COBBLESTONE,2));
        s.actor().setPos(Vec3.atBottomCenterOf(s.hall().getID().north(10)));
        var before = s.actor().position();
        var audit = FoundingMovementAudit.start(test,s.colony(),true);
        boolean[] reloaded = {false};
        int[] rackOutputAtReload = {-1};
        int[] ticks = {0};
        String[] action = {"starting"};
        audit.onObservedTick(observed -> {
            boolean done = false;
            try
            {
                s.level().setDayTime(6000);
                s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                int tick = ticks[0]++;
                if (tick%20==0) { action[0]=review(s,s.wanted()); }
                int output=owned(s,s.wanted());
                test.assertTrue(output%4==0 && output<=8,"The registered mixed-frame batch is exactly four; no extra batches: "+output);
                test.assertTrue(owned(s,new ItemStack(Items.SPRUCE_PLANKS))+output/4==2
                    && owned(s,new ItemStack(Items.COBBLESTONE))+output/4==2,
                    "Every exact four-frame batch must consume one real spruce board and one real cobblestone; tick="+tick
                        +" action="+action[0]+" state="+inventoryEvidence(s));
                if (output==4 && !reloaded[0])
                {
                    var saved=s.rack().saveWithFullMetadata(s.level().registryAccess());
                    var station=s.rack().getPersistentData().getLong(KEY);
                    rackOutputAtReload[0]=count(s.rack().getInventory(),s.wanted());
                    s.rack().getPersistentData().remove(KEY);
                    s.rack().loadWithComponents(saved,s.level().registryAccess());
                    test.assertTrue(s.rack().getPersistentData().getLong(KEY)==station
                        && count(s.rack().getInventory(),s.wanted())==rackOutputAtReload[0] && owned(s,s.wanted())==4,
                        "Native rack NBT reload must preserve the paid station, actual rack contents and any original paid parcel exactly");
                    reloaded[0]=true;
                }
                if (output==8)
                {
                    test.assertTrue(reloaded[0] && s.actor().position().distanceTo(before)>5,"The same actor must physically approach the real station");
                    test.assertTrue(count(s.rack().getInventory(),new ItemStack(Items.IRON_INGOT))==0
                        && count(s.rack().getInventory(),new ItemStack(Items.STONE_SLAB))==0
                        && count(s.rack().getInventory(),new ItemStack(Items.OAK_LOG))==0
                        && count(s.rack().getInventory(),new ItemStack(cutter()))==0,"Actual registered station ingredients must be paid once");
                    var at=BlockPos.of(s.rack().getPersistentData().getLong(KEY));
                    test.assertTrue(s.level().getBlockState(at).is(cutter()) && inReach(s,at) && inReach(s,s.hall().getID()),
                        "Crafting requires actual simultaneous Hall and cutter reach");
                    test.assertTrue(s.builder().getWorkOrder()==s.order() && s.actor().getCitizenData().getJob()==null
                        && !unlockedSawmill(s),"The original work order/job and locked native Carpenter research must remain unchanged");
                    test.assertTrue(review(s,s.wanted())==null && owned(s,s.wanted())==8,
                        "The native five-block debt cannot trigger a third batch after reload");
                    observed.finish();done=true;
                    com.mojang.logging.LogUtils.getLogger().info("[FOUNDING CUTTER] PASS ticks={} nativeStationCost=1iron+3stoneSlabs+3logs exactInputs=2spruce+2cobble nativeOutput=8 bill=5 nativeRackReload=true rackOutputAtReload={} hallOutput={} builderOutput={} actorOutput={}",
                        tick,rackOutputAtReload[0],count(s.rack().getInventory(),s.wanted()),
                        count(((TileEntityRack)s.level().getBlockEntity(s.builder().getID())).getInventory(),s.wanted()),
                        count(s.actor().getCitizenData().getInventory(),s.wanted()));
                    test.succeed();return;
                }
                test.assertTrue(tick<2100,"Paid cutter workflow stalled: "+action[0]+" at "+s.actor().position()+" source="+snapshot(s.rack().getInventory()));
            }
            catch(Throwable failure) { done=true;throw failure instanceof RuntimeException r?r:new IllegalStateException(failure); }
            finally { if(done){remove(s);} }
        });
    }

    @GameTest(template="colony",batch="cutter_pending_project",timeoutTicks=300)
    public static void currentPreflightCanPayForStationButCannotCutDecoration(GameTestHelper test) throws Exception
    {
        if (!ready(test)) { test.runAfterDelay(10, () -> retry(test,1)); return; }
        var s=scene(test);
        try
        {
            fundStationIngredients(s);
            s.rack().getInventory().setStackInSlot(3,new ItemStack(Items.SPRUCE_PLANKS));
            s.rack().getInventory().setStackInSlot(4,new ItemStack(Items.COBBLESTONE));
            var project=project(s);
            s.colony().getWorkManager().removeWorkOrder(s.order());s.builder().setWorkOrder(null);
            var before=snapshot(s.rack().getInventory());
            prepare(s,project,false);
            test.assertTrue(before.equals(snapshot(s.rack().getInventory())),"An expired/unapproved forecast cannot spend station or ingredient stock");
            for(int i=0;i<4;i++){prepare(s,project,true);}
            test.assertTrue(s.rack().getPersistentData().contains(KEY) && count(s.rack().getInventory(),s.wanted())==0,
                "A current pending project may establish a paid real cutter, but may not cut a decorative batch");
            test.assertTrue((boolean)method("FoundingArchitectCraft","payableAtHall",IColony.class,ServerLevel.class,ItemStack.class)
                .invoke(null,s.colony(),s.level(),s.wanted()),"Read-only preflight must prove the actual station and exact funded batch");
            test.assertTrue(count(s.rack().getInventory(),new ItemStack(Items.SPRUCE_PLANKS))==1
                && count(s.rack().getInventory(),new ItemStack(Items.COBBLESTONE))==1,"Preflight keeps exact decorative inputs unspent");
            test.succeed();
        } finally {remove(s);}
    }

    @GameTest(template="colony",batch="cutter_manual_protected",timeoutTicks=300)
    public static void advisoryPausedAndProtectedProjectsRetainInputs(GameTestHelper test) throws Exception
    {
        if (!ready(test)) { test.runAfterDelay(10, () -> retry(test,2)); return; }
        var s=scene(test);
        try
        {
            installPaidItem(test,s);
            fundCut(s);
            var original=snapshot(s.rack().getInventory());
            setting(test,s.colony(),"strategy.mode","advisory");review(s,s.wanted());
            test.assertTrue(original.equals(snapshot(s.rack().getInventory())),"Advisory mode must not cut");
            setting(test,s.colony(),"strategy.mode","auto");
            s.actor().getCitizenData().setPaused(true);review(s,s.wanted());s.actor().getCitizenData().setPaused(false);
            test.assertTrue(original.equals(snapshot(s.rack().getInventory())),"Paused worker must retain its assignment and stock");
            method("DashboardSiteSettings","setBuilding",IColony.class,BlockPos.class,ResourceLocation.class,boolean.class)
                .invoke(null,s.colony(),s.order().getLocation(),BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutHome),true);
            review(s,s.wanted());
            test.assertTrue(original.equals(snapshot(s.rack().getInventory())),"Protected target project must retain all inputs");
            test.succeed();
        } finally {remove(s);}
    }

    @GameTest(template="colony",batch="cutter_missing_resources",timeoutTicks=300)
    public static void MissingStationOrExactInputsCannotProduceOutput(GameTestHelper test) throws Exception
    {
        if (!ready(test)) { test.runAfterDelay(10, () -> retry(test,3)); return; }
        var s=scene(test);
        try
        {
            fundCut(s);
            var before=snapshot(s.rack().getInventory());
            review(s,s.wanted());
            test.assertTrue(count(s.rack().getInventory(),s.wanted())==0 && !s.rack().getPersistentData().contains(KEY),
                "Registered recipe and decorative inputs alone cannot produce output without a real cutter");
            test.assertTrue(before.equals(snapshot(s.rack().getInventory())),"Missing station prerequisites must not consume the decorative inputs");
            installPaidItem(test,s);clear(s.rack().getInventory());
            s.rack().getInventory().setStackInSlot(0,new ItemStack(Items.OAK_PLANKS,2));
            s.rack().getInventory().setStackInSlot(1,new ItemStack(Items.COBBLESTONE));
            before=snapshot(s.rack().getInventory());review(s,s.wanted());
            test.assertTrue(before.equals(snapshot(s.rack().getInventory())) && count(s.rack().getInventory(),s.wanted())==0,
                "Oak boards cannot substitute for the exact spruce material skin");
            test.assertTrue(!(boolean)method("FoundingArchitectCraft","payableAtHall",IColony.class,ServerLevel.class,ItemStack.class)
                .invoke(null,s.colony(),s.level(),s.wanted()),"Read-only preflight cannot claim unfunded exact inputs");
            test.succeed();
        } finally {remove(s);}
    }

    @GameTest(template="colony",batch="cutter_invalid_components",timeoutTicks=300)
    public static void unregisteredOrDifferentComponentsCannotBeInvented(GameTestHelper test) throws Exception
    {
        if (!ready(test)) { test.runAfterDelay(10, () -> retry(test,4)); return; }
        var s=scene(test);
        try
        {
            installPaidItem(test,s);fundCut(s);
            var unsupported=s.wanted().copy();
            unsupported.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("Unregistered special frame"));
            s.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(unsupported,3);
            var before=snapshot(s.rack().getInventory());review(s,unsupported);
            test.assertTrue(before.equals(snapshot(s.rack().getInventory())),"Native assembly must reproduce all requested components, including unregistered extra data");
            var plain=new ItemStack(s.wanted().getItem());
            s.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(plain,3);review(s,plain);
            test.assertTrue(before.equals(snapshot(s.rack().getInventory())),"An output without its exact native material components cannot be invented");
            test.succeed();
        } finally {remove(s);}
    }

    @GameTest(template="colony",batch="cutter_cancelled_place",timeoutTicks=300)
    public static void cancelledNativeStationPlacementReturnsPaidItem(GameTestHelper test) throws Exception
    {
        if (!ready(test)) { test.runAfterDelay(10, () -> retry(test,5)); return; }
        var s=scene(test);
        try
        {
            s.rack().getInventory().setStackInSlot(0,new ItemStack(cutter()));fundCut(s);
            var before=snapshot(s.rack().getInventory());boolean[] vetoed={false};
            java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent> veto=event->{
                if(event.getLevel()==s.level() && event.getPos().distSqr(s.hall().getID())<=4){vetoed[0]=true;event.setCanceled(true);}
            };
            NeoForge.EVENT_BUS.addListener(veto);
            try {review(s,s.wanted());}finally{NeoForge.EVENT_BUS.unregister(veto);}
            test.assertTrue(vetoed[0] && before.equals(snapshot(s.rack().getInventory())) && !s.rack().getPersistentData().contains(KEY),
                "Native cancelled placement must return the exact paid cutter item, with no output or retained station marker");
            test.succeed();
        } finally {remove(s);}
    }

    @GameTest(template="colony",batch="cutter_order_ownership",timeoutTicks=300)
    public static void cancelledOrUnrelatedNativeDebtCannotUseFoundingCutter(GameTestHelper test) throws Exception
    {
        if (!ready(test)) { test.runAfterDelay(10, () -> retry(test,6)); return; }
        var s=scene(test);
        try
        {
            installPaidItem(test,s);fundCut(s);var before=snapshot(s.rack().getInventory());
            s.colony().getWorkManager().removeWorkOrder(s.order());
            review(s,s.wanted());
            test.assertTrue(before.equals(snapshot(s.rack().getInventory())),"A cancelled order cannot retain spending authority");
            var university=NativeStrategicGovernorGameTests.hut(test,s.colony(),ModBlocks.blockHutUniversity,s.hall().getID().offset(24,0,24),"education/university",0);
            var order=WorkOrderBuilding.create(WorkOrderType.BUILD,university);
            s.colony().getWorkManager().addWorkOrder(order,true);order.setClaimedBy(s.builder().getID());s.builder().setWorkOrder(order);
            review(s,s.wanted());
            test.assertTrue(before.equals(snapshot(s.rack().getInventory())),"An unrelated specialist/advanced project cannot use the founding exception");
            test.succeed();
        } finally {remove(s);}
    }

    @GameTest(template="colony",batch="cutter_real_preflight",timeoutTicks=4200)
    public static void heldNativeResidenceForecastPreparesStationAndRejectsChangedAuthority(GameTestHelper test) throws Exception
    {
        if (!ready(test)) { test.runAfterDelay(10, () -> retry(test,7)); return; }
        var s=scene(test);
        s.colony().getWorkManager().removeWorkOrder(s.order());s.builder().setWorkOrder(null);
        s.builder().getAllAssignedCitizen().iterator().next().setPaused(false);
        setting(test,s.colony(),"autoupgrade.enabled","true");
        setting(test,s.colony(),"planning.constructionPreflight","true");
        fundStationIngredients(s);
        var constructor=Class.forName("com.backwards.colonyautopilot.ConstructionPreflight").getDeclaredConstructor();
        constructor.setAccessible(true);var planner=constructor.newInstance();
        pollForecast(test,s,planner,0);
    }

    private static void pollForecast(GameTestHelper test,Scene s,Object planner,int attempts)
    {
        boolean done=false;
        try
        {
            var home=s.colony().getServerBuildingManager().getBuilding(s.order().getLocation());
            var hold=(String)method("ConstructionPreflight","hold",IColony.class,IBuilding.class).invoke(planner,s.colony(),home);
            method("ConstructionPreflight","tick").invoke(planner);
            var project=method("ConstructionPreflight","foundingMaterialProject",IColony.class).invoke(planner,s.colony());
            if(project==null)
            {
                test.assertTrue(attempts<160,"Real Residence forecast did not expose its material hold: "+hold);
                test.runAfterDelay(5,()->pollForecast(test,s,planner,attempts+1));return;
            }
            test.assertTrue(hold!=null && hold.contains("compatible workshop"),"Fixture must use a real native blueprint material hold: "+hold);
            var forecasts=planner.getClass().getDeclaredField("forecasts");forecasts.setAccessible(true);
            for(var value:((Map<?,?>)forecasts.get(planner)).values())
            {
                var checked=value.getClass().getDeclaredField("stockCheckedAt");checked.setAccessible(true);
                test.assertTrue(checked.getLong(value)==-1,"Material prerequisite accessor must not pretend the forecast inventory gate passed");
            }
            Predicate<Object> valid=candidate->{try{return current(planner,s,candidate);}catch(Exception e){throw new IllegalStateException(e);}};
            for(int i=0;i<3;i++){prepare(s,project,valid);}
            test.assertTrue(s.rack().getPersistentData().contains(KEY) && countDecorative(s.rack().getInventory())==0,
                "The actual held native forecast may pay for a station but cannot create any decorative output");
            var before=snapshot(s.rack().getInventory());
            setting(test,s.colony(),"planning.hutProcurement","false");
            test.assertTrue(!current(planner,s,project),"Disabled procurement must invalidate the live project");prepare(s,project,valid);
            test.assertTrue(before.equals(snapshot(s.rack().getInventory())),"Disabled live project must preserve stock");
            setting(test,s.colony(),"planning.hutProcurement","true");
            home.setStructurePack("Shire");
            test.assertTrue(!current(planner,s,project),"Changed native structure pack must invalidate the forecast");prepare(s,project,valid);
            test.assertTrue(before.equals(snapshot(s.rack().getInventory())),"Changed style cannot spend the previous material plan");
            home.setStructurePack("Caledonia");
            test.assertTrue(current(planner,s,project),"Restored exact native style remains current before its deadline");
            setting(test,s.colony(),"growth.enabled","false");
            setting(test,s.colony(),"autoupgrade.enabled","false");
            test.runAfterDelay(2401,()->{
                try
                {
                    setting(test,s.colony(),"growth.enabled","true");setting(test,s.colony(),"autoupgrade.enabled","true");
                    test.assertTrue(!current(planner,s,project),"An actually elapsed native forecast deadline must invalidate its old identity");
                    var stock=snapshot(s.rack().getInventory());prepare(s,project,valid);
                    test.assertTrue(stock.equals(snapshot(s.rack().getInventory())) && countDecorative(s.rack().getInventory())==0,
                        "A stale forecast cannot resume payment or produce decoration");
                    com.mojang.logging.LogUtils.getLogger().info("[FOUNDING CUTTER PREFLIGHT] PASS nativeResidenceBill=true paidStation=true decoration=0 stockCheckedAt=-1 disabled/style/elapsedExpiry=denied");
                    test.succeed();
                }
                catch(Exception failure){throw new IllegalStateException(failure);}
                finally{remove(s);}
            });
        }
        catch(Throwable failure){done=true;throw failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
        finally{if(done){remove(s);}}
    }

    private static boolean current(Object planner,Scene s,Object project)throws Exception
    {
        return (boolean)method("ConstructionPreflight","currentFoundingMaterialProject",IColony.class,project.getClass()).invoke(planner,s.colony(),project);
    }

    @GameTest(template="colony",batch="cutter_native_service",timeoutTicks=300)
    public static void onlyAnInstalledReadyNativeOutputServiceOwnsTheExactDebt(GameTestHelper test)throws Exception
    {
        if(!ready(test)){test.runAfterDelay(10,()->retry(test,8));return;}
        var s=scene(test);
        try
        {
            installPaidItem(test,s);fundCut(s);
            // This negative-control setup supplies native research to its separate
            // Carpenter. The positive founder proof above retains research locked.
            var research=com.minecolonies.api.research.IGlobalResearchTree.getInstance()
                .getResearch(ResourceLocation.parse("minecolonies:technology/woodwork"));
            var local=new com.minecolonies.core.research.LocalResearch(research.getId(),research.getBranch(),research.getDepth());
            local.setState(com.minecolonies.api.research.util.ResearchState.FINISHED);
            s.colony().getResearchManager().getResearchTree().addResearch(research.getBranch(),local);
            research.getEffects().forEach(s.colony().getResearchManager().getResearchEffects()::applyEffect);
            var sawmill=(com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill)NativeStrategicGovernorGameTests.hut(test,s.colony(),
                ModBlocks.blockHutSawmill,s.hall().getID().offset(24,0,20),"craftsmanship/carpentry/sawmill",1);
            NativeStrategicGovernorGameTests.staff(test,s.colony(),sawmill,sawmill.getModule(WorkerBuildingModule.class),sawmill.getID().south());
            var module=sawmill.getModule(com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill.DOCraftingModule.class);
            var recipe=method("FoundingArchitectCraft","recipe",ServerLevel.class,ItemStack.class).invoke(null,s.level(),s.wanted());
            var supplier=method("FoundingArchitectCraft","nativeSupplier",IColony.class,ServerLevel.class,recipe.getClass());
            test.assertTrue(module.getFirstRecipe(item->ItemStack.isSameItemSameComponents(item,s.wanted()))==null
                && !(boolean)supplier.invoke(null,s.colony(),s.level(),recipe),"A merely staffed Carpenter without this output recipe is not a working exact-output service");
            review(s,s.wanted());
            test.assertTrue(count(s.rack().getInventory(),s.wanted())==4,"Founder may pay one native batch while exact native service is unavailable");
            var inputs=List.of(new ItemStack(Items.SPRUCE_PLANKS),new ItemStack(Items.COBBLESTONE));
            var storageMethod=recipe.getClass().getDeclaredMethod("storage",ServerLevel.class,List.class);storageMethod.setAccessible(true);
            var storage=(com.minecolonies.api.crafting.IRecipeStorage)storageMethod.invoke(recipe,s.level(),inputs);
            var token=IColonyManager.getInstance().getRecipeManager().checkOrAddRecipe(storage);
            test.assertTrue(module.addRecipe(token),"Native module must genuinely accept the exact registered cutter recipe");
            test.assertTrue((boolean)supplier.invoke(null,s.colony(),s.level(),recipe),"Loaded, unlocked, staffed and enabled exact native recipe must own production");
            fundCut(s);var before=snapshot(s.rack().getInventory());review(s,s.wanted());
            test.assertTrue(before.equals(snapshot(s.rack().getInventory())),"Founder must yield to the ready native exact-output service");
            module.toggle(module.getRecipes().indexOf(token));review(s,s.wanted());
            test.assertTrue(module.isDisabled(token) && before.equals(snapshot(s.rack().getInventory())),
                "Player-disabled exact native recipe must not be silently replaced by a founding craft");
            test.succeed();
        }finally{remove(s);}
    }

    @GameTest(template="colony",batch="cutter_existing_errand",timeoutTicks=300)
    public static void existingMealAndSupplyPickupRetainMovementOwnership(GameTestHelper test)throws Exception
    {
        if(!ready(test)){test.runAfterDelay(10,()->retry(test,9));return;}
        var s=scene(test);
        try
        {
            installPaidItem(test,s);fundCut(s);var before=snapshot(s.rack().getInventory());
            var target=s.hall().getID().north(8);
            method("FoundingFood","walkForMeal",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,BlockPos.class,boolean.class,boolean.class)
                .invoke(null,s.level(),s.actor(),target,s.hall().getID(),true,false);
            test.assertTrue((boolean)method("FoundingFood","ownsMealMovement",AbstractEntityCitizen.class).invoke(null,s.actor()),
                "Fixture must start an actual authorized meal movement owner");
            var movement=goals(s);review(s,s.wanted());
            test.assertTrue(before.equals(snapshot(s.rack().getInventory())) && movement.equals(goals(s)),
                "Cutter cannot preempt an existing authorized meal journey");
            method("FoundingFood","approachSupplyRack",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                .invoke(null,s.level(),s.actor(),s.builder().getID());
            test.assertTrue((boolean)method("FoundingFood","hasSupplyErrand",AbstractEntityCitizen.class,long.class)
                .invoke(null,s.actor(),s.level().getGameTime()),"Fixture must own a real native supply rack approach");
            movement=goals(s);review(s,s.wanted());
            test.assertTrue(before.equals(snapshot(s.rack().getInventory())) && movement.equals(goals(s)),
                "Cutter cannot replace an in-flight paid supply pickup or its movement owner");
            test.succeed();
        }finally{remove(s);}
    }

    private static List<String> goals(Scene s)
    {
        return s.actor().goalSelector.getAvailableGoals().stream().map(goal->goal.getGoal().toString())
            .filter(text->text.startsWith("ForageTrip[")).toList();
    }

    /** Native delivery may move a paid output before the next audit tick; count each real container and original citizen once. */
    private static int owned(Scene s,ItemStack wanted)
    {
        int total=0;
        var counted=new java.util.HashSet<BlockPos>();
        for(var building:s.colony().getServerBuildingManager().getBuildings().values())
        {
            var positions=java.util.stream.Stream.concat(java.util.stream.Stream.of(building.getID()),building.getContainers().stream());
            for(var at:positions.toList())
            {
                if(counted.add(at) && s.level().getBlockEntity(at) instanceof TileEntityRack rack) total+=count(rack.getInventory(),wanted);
            }
        }
        for(var citizen:s.colony().getCitizenManager().getCitizens())total+=count(citizen.getInventory(),wanted);
        return total;
    }

    private static String inventoryEvidence(Scene s) throws Exception
    {
        var result=new java.util.LinkedHashMap<String,Object>();
        result.put("hall",snapshot(s.rack().getInventory()));
        for(var building:s.colony().getServerBuildingManager().getBuildings().values())
        {
            if(s.level().getBlockEntity(building.getID()) instanceof TileEntityRack rack)
                result.put("rack "+building.getID(),snapshot(rack.getInventory()));
        }
        for(var citizen:s.colony().getCitizenManager().getCitizens())result.put("citizen "+citizen.getId(),snapshot(citizen.getInventory()));
        var economyField=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredField("economy");
        economyField.setAccessible(true);var economy=economyField.get(null);
        var activityField=economy.getClass().getDeclaredField("foundingActivity");activityField.setAccessible(true);
        result.put("autonomous outcomes",activityField.get(economy));
        result.put("drops",s.level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
            new net.minecraft.world.phys.AABB(s.hall().getID()).inflate(80)).stream().map(drop->drop.getItem().toString()).toList());
        return result.toString();
    }

    private static int countDecorative(IItemHandler inventory)
    {
        int result=0;
        for(int slot=0;slot<inventory.getSlots();slot++)
        {
            var stack=inventory.getStackInSlot(slot);
            if(stack.getItem() instanceof net.minecraft.world.item.BlockItem block
                && block.getBlock() instanceof com.ldtteam.domumornamentum.block.IMateriallyTexturedBlock){result+=stack.getCount();}
        }
        return result;
    }

    private static Scene scene(GameTestHelper test) throws Exception
    {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(8000,80,10));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"FoundingCutter"));
        owner.setGameMode(GameType.SURVIVAL);owner.setPos(Vec3.atBottomCenterOf(at));level.addNewPlayer(owner);
        var colony=(com.minecolonies.core.colony.Colony)IColonyManager.getInstance().createColony(level,at,owner,"Paid founding cutter","Caledonia");
        test.assertTrue(colony!=null,"Native fixture colony required");
        try {
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
        var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.offset(-32,0,-31),"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),builder.getID().south());
        builder.getAllAssignedCitizen().iterator().next().setPaused(true);
        var home=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.offset(-24,0,-31),"fundamentals/residence",0);
        var order=WorkOrderBuilding.create(WorkOrderType.BUILD,home);
        colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        var recipe=(ArchitectsCutterRecipe)level.getRecipeManager().byKey(ResourceLocation.parse("domum_ornamentum:framed")).orElseThrow().value();
        var input=new ArchitectsCutterRecipeInput(new SimpleContainer(new ItemStack(Items.SPRUCE_PLANKS),new ItemStack(Items.COBBLESTONE)));
        test.assertTrue(recipe.matches(input,level),"Native registered mixed-material cutter recipe must accept fixture inputs");
        var wanted=recipe.assemble(input,level.registryAccess());
        test.assertTrue(wanted.getCount()==4,"The native mixed-frame recipe batch is four");
        builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(wanted.copyWithCount(1),5);
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(at.north()),true);
        var actor=person.getEntity().orElseThrow();actor.setPos(Vec3.atBottomCenterOf(at.north()));actor.setOnGround(true);person.setSaturation(20);clear(person.getInventory());
        clear(((TileEntityRack)level.getBlockEntity(at)).getInventory());
        clear(((TileEntityRack)level.getBlockEntity(builder.getID())).getInventory());
        level.setBlockAndUpdate(at.east(),Blocks.CRAFTING_TABLE.defaultBlockState());
        for(var entry:Map.of("planning.realisticProgression","true","planning.hutProcurement","true","growth.enabled","true",
            "strategy.mode","auto","strategy.allowSpending","true","strategy.allowHousing","true","strategy.allowUpgrades","true").entrySet()){
            setting(test,colony,entry.getKey(),entry.getValue());
        }
        var s=new Scene(level,colony,owner,hall,builder,actor,order,wanted.copyWithCount(1));
        test.assertTrue(!unlockedSawmill(s),"Fixture must retain the locked native Carpenter research");
        return s;
        } catch(Throwable failure) {
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);owner.discard();
            throw failure instanceof Exception e?e:new IllegalStateException(failure);
        }
    }

    private static void fundStationIngredients(Scene s)
    {
        s.rack().getInventory().setStackInSlot(0,new ItemStack(Items.IRON_INGOT));
        s.rack().getInventory().setStackInSlot(1,new ItemStack(Items.STONE_SLAB,3));
        s.rack().getInventory().setStackInSlot(2,new ItemStack(Items.OAK_LOG,3));
    }
    private static void fundCut(Scene s)
    {
        s.rack().getInventory().setStackInSlot(4,new ItemStack(Items.SPRUCE_PLANKS));
        s.rack().getInventory().setStackInSlot(5,new ItemStack(Items.COBBLESTONE));
    }
    private static void installPaidItem(GameTestHelper test,Scene s)throws Exception
    {
        s.rack().getInventory().setStackInSlot(0,new ItemStack(cutter()));
        var action=review(s,s.wanted());
        test.assertTrue(s.rack().getPersistentData().contains(KEY),"Fixture cutter must be installed through actual paid native placement: "+action);
    }
    private static net.minecraft.world.level.block.Block cutter(){return BuiltInRegistries.BLOCK.get(ResourceLocation.parse("domum_ornamentum:architectscutter"));}
    private static boolean unlockedSawmill(Scene s)throws Exception{return (boolean)method("ColonyPlanning","nativeUnlocked",IColony.class,net.minecraft.world.level.block.Block.class,int.class).invoke(null,s.colony(),ModBlocks.blockHutSawmill,1);}
    private static String review(Scene s,ItemStack wanted)throws Exception{return (String)method("FoundingArchitectCraft","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class,BuildingBuilder.class,ItemStack.class,int.class).invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor(),s.builder(),wanted,5);}
    private static Object project(Scene s)throws Exception
    {
        var type=Class.forName("com.backwards.colonyautopilot.ConstructionPreflight$Project");
        var constructor=type.getDeclaredConstructors()[0];constructor.setAccessible(true);
        return constructor.newInstance(s.order().getLocation(),1,ModBlocks.blockHutHome,List.of(s.wanted().copyWithCount(5)),s.builder().getID(),Map.of());
    }
    private static String prepare(Scene s,Object project,boolean current)throws Exception
    {
        return prepare(s,project,(Predicate<Object>)ignored->current);
    }
    private static String prepare(Scene s,Object project,Predicate<Object> current)throws Exception
    {
        return (String)method("FoundingArchitectCraft","prepareProject",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class,project.getClass(),Predicate.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor(),project,current);
    }
    private static boolean inReach(Scene s,BlockPos at)throws Exception{return (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class).invoke(null,s.level(),s.actor(),at);}
    private static int count(IItemHandler inventory,ItemStack wanted){int n=0;for(int i=0;i<inventory.getSlots();i++){var item=inventory.getStackInSlot(i);if(ItemStack.isSameItemSameComponents(item,wanted)){n+=item.getCount();}}return n;}
    private static List<String> snapshot(IItemHandler inventory){return java.util.stream.IntStream.range(0,inventory.getSlots()).mapToObj(i->{var stack=inventory.getStackInSlot(i);return stack.isEmpty()?"":BuiltInRegistries.ITEM.getKey(stack.getItem())+"*"+stack.getCount()+":"+stack.getComponentsPatch();}).toList();}
    private static void clear(IItemHandlerModifiable inventory){for(int i=0;i<inventory.getSlots();i++){inventory.setStackInSlot(i,ItemStack.EMPTY);}}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid fixture setting "+key);}
    private static java.lang.reflect.Method method(String type,String name,Class<?>...args)throws Exception{var m=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);m.setAccessible(true);return m;}
    private static void remove(Scene s){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}
    private static boolean ready(GameTestHelper test){return StructurePacks.getStructurePack("Caledonia")!=null && FoundingQuarryParcelGameTest.ready(test);}
    private static void retry(GameTestHelper test,int which){try{switch(which){case 0->founderPaysForNativeCutterWalksAndCutsExactBillAcrossRackReload(test);case 1->currentPreflightCanPayForStationButCannotCutDecoration(test);case 2->advisoryPausedAndProtectedProjectsRetainInputs(test);case 3->MissingStationOrExactInputsCannotProduceOutput(test);case 4->unregisteredOrDifferentComponentsCannotBeInvented(test);case 5->cancelledNativeStationPlacementReturnsPaidItem(test);case 6->cancelledOrUnrelatedNativeDebtCannotUseFoundingCutter(test);case 7->heldNativeResidenceForecastPreparesStationAndRejectsChangedAuthority(test);case 8->onlyAnInstalledReadyNativeOutputServiceOwnsTheExactDebt(test);case 9->existingMealAndSupplyPickupRetainMovementOwnership(test);default->throw new IllegalArgumentException();}}catch(Exception e){throw new IllegalStateException(e);}}
    private record Scene(ServerLevel level,IColony colony,FakePlayer owner,IBuilding hall,BuildingBuilder builder,
        AbstractEntityCitizen actor,WorkOrderBuilding order,ItemStack wanted){TileEntityRack rack(){return (TileEntityRack)level.getBlockEntity(hall.getID());}}
}
