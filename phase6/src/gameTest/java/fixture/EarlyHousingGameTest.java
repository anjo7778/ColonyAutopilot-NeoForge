// GPL-3.0. Native observation and admission controls; staged adults are test setup, not settlement growth.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_early_housing")
@PrefixGameTestTemplate(false)
public final class EarlyHousingGameTest {
    record Scene(IColony colony, IBuilding hall, IBuilding tavern, IBuilding farm) {}

    @GameTest(template="colony", batch="early_housing_observation", timeoutTicks=200)
    public static void fourEmployedTavernResidentsRetainFirstResidenceDemand(GameTestHelper test) {
        run(test, scene -> {
            var goals = goals(test, scene.colony());
            var housing = goals.stream().filter(goal -> "housing".equals(property(goal,"id"))).findFirst().orElse(null);
            var hall = goals.stream().filter(goal -> "town_hall".equals(property(goal,"id"))).findFirst().orElseThrow();
            test.assertTrue(housing != null,
                "Four housed and employed founders still need a native Residence for the next worker; observed goals="+goals);
            test.assertTrue((int)property(housing,"urgency") > (int)property(hall,"urgency"),
                "The first growth seat must be considered before starting the unfinished Hall");
            test.assertTrue(property(housing,"choices").toString().contains("blockhutcitizen")
                && property(housing,"choices").toString().contains("count=1"), "The bounded request must be the first Residence only");
            assertOriginalCrew(test, scene);
        });
    }

    @GameTest(template="colony", batch="early_housing_specialist", timeoutTicks=200)
    public static void specialistDebtRetainsResidenceBeforeTheLastFounderIsHired(GameTestHelper test) {
        run(test, scene -> {
            var worker=scene.farm().getModule(WorkerBuildingModule.class);
            var person=worker.getAssignedCitizen().getFirst();
            worker.removeCitizen(person);
            scene.colony().getServerBuildingManager().removeBuilding(scene.farm(),java.util.Set.of());
            test.assertTrue(person.getJob()==null && scene.colony().getCitizenManager().getCitizens().stream()
                .filter(citizen->citizen.getJob()==null).count()==1,"Exactly one native adult must remain available for the real prerequisite");
            var procurement=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
            var debt=method(procurement,"foundingMaterialHold",IColony.class,ServerLevel.class,ItemStack.class,int.class)
                .invoke(null,scene.colony(),test.getLevel(),FramedMaterialProbe.residenceMaterial(),3);
            test.assertTrue(debt!=null,"The exact native spruce/cobble framed material must expose its workshop prerequisite");
            var goals=goals(test,scene.colony());
            test.assertTrue(goals.stream().anyMatch(goal->"housing".equals(property(goal,"id")))
                && goals.stream().anyMatch(goal->"construction_artisan".equals(property(goal,"id"))),
                "The full Tavern must retain both the first Residence and its observed workshop dependency before consuming the last adult: "+goals);
            test.assertTrue(person.getJob()==null && scene.colony().getCitizenManager().getCurrentCitizenCount()==4,
                "Observation may neither move existing workers nor create a new worker");
        });
    }

    @GameTest(template="colony", batch="early_housing_disabled", timeoutTicks=200)
    public static void disabledGrowthAndExpansionDoNotCreateEarlyHousingDemand(GameTestHelper test) {
        run(test, scene -> {
            setting(test,scene.colony(),"growth.enabled","false");
            assertNoHousing(test,scene,"Growth is disabled");
            setting(test,scene.colony(),"growth.enabled","true");
            setting(test,scene.colony(),"growth.expansion","false");
            assertNoHousing(test,scene,"Expansion is disabled");
            setting(test,scene.colony(),"growth.expansion","true");
            setting(test,scene.colony(),"growth.needsDriven","false");
            assertNoHousing(test,scene,"Needs-driven planning is disabled");
            assertOriginalCrew(test, scene);
        });
    }

    @GameTest(template="colony", batch="early_housing_manual", timeoutTicks=200)
    public static void nativeManualHousingAndMoveInControlsRemainAuthoritative(GameTestHelper test) {
        run(test, scene -> {
            var housing=scene.colony().getSettings().getSetting(BuildingTownHall.AUTO_HOUSING_MODE);
            test.assertTrue(housing.getValue(),"Fixture must begin with native automatic housing");
            housing.trigger();
            assertNoHousing(test,scene,"Native automatic housing is disabled");
            housing.trigger();
            var moveIn=scene.colony().getSettings().getSetting(BuildingTownHall.MOVE_IN);
            test.assertTrue(moveIn.getValue(),"Fixture must begin with native move-in enabled");
            moveIn.trigger();
            assertNoHousing(test,scene,"Native new residents are disabled");
            test.assertTrue(!moveIn.getValue(),"Observation must not reenable native move-in");
            assertOriginalCrew(test, scene);
        });
    }

    @GameTest(template="colony", batch="early_housing_capacity", timeoutTicks=200)
    public static void existingOrPendingFirstResidencePreventsDuplicateDemand(GameTestHelper test) {
        run(test, scene -> {
            var home=hut(test,scene.colony(),ModBlocks.blockHutHome,scene.colony().getCenter().south(6),"fundamentals/residence",0);
            assertNoHousing(test,scene,"An existing admitted first Residence must prevent another first-Residence request");
            home.setBuildingLevel(1);home.onUpgradeComplete(null,1);
            scene.colony().getCitizenManager().calculateMaxCitizens();
            test.assertTrue(scene.colony().getCitizenManager().getMaxCitizens()==5,"A native level-one Residence must add exactly one population seat");
            assertNoHousing(test,scene,"The native Residence already supplies the next growth seat");
            assertOriginalCrew(test, scene);
        });
    }

    @GameTest(template="colony", batch="early_housing_idle", timeoutTicks=200)
    public static void idleFounderAndIncompleteBasicServicesDoNotRequestSpareHousing(GameTestHelper test) {
        run(test, scene -> {
            var worker=scene.farm().getModule(WorkerBuildingModule.class);
            var person=worker.getAssignedCitizen().getFirst();
            worker.removeCitizen(person);
            test.assertTrue(person.getJob()==null,"The control requires one genuinely available native adult");
            assertNoHousing(test,scene,"The current adult can staff the next service without growing the colony");
            test.assertTrue(worker.assignCitizen(person),"Could not restore the original paid workplace assignment");
            scene.farm().setBuildingLevel(0);
            assertNoHousing(test,scene,"Unfinished food production does not establish a functioning founding workforce");
        });
    }

    @GameTest(template="colony", batch="early_housing_cost", timeoutTicks=200)
    public static void firstResidenceDemandDoesNotGrantItsHutOrAWorker(GameTestHelper test) {
        run(test, scene -> {
            setting(test,scene.colony(),"planning.hutProcurement","false");
            var type=Class.forName("com.backwards.colonyautopilot.GrowthDirector");
            var active=method(type,"active").invoke(null);
            String hold=(String)method(type,"prerequisitePlacementHold",IColony.class,ServerLevel.class,Block.class)
                .invoke(active,scene.colony(),test.getLevel(),ModBlocks.blockHutHome);
            test.assertTrue(hold!=null && hold.contains("crafted") && hold.contains("hut item"),
                "Unfunded first Residence must retain the existing real hut-item gate: "+hold);
            test.assertTrue(scene.colony().getServerBuildingManager().getBuildings().values().stream()
                .noneMatch(hut->hut.getBuildingType().getBuildingBlock()==ModBlocks.blockHutHome),"Observation cannot conjure a Residence");
            test.assertTrue(scene.colony().getWorkManager().getWorkOrders().isEmpty(),"Unfunded demand cannot dispatch a native construction order");
            var rack=(com.minecolonies.core.tileentities.TileEntityRack)test.getLevel().getBlockEntity(scene.hall().getID());
            test.assertTrue(rack.getInventory().insertItem(0,new ItemStack(ModBlocks.blockHutHome),false).isEmpty(),
                "Could not fund the one native Residence hut item for the admission control");
            var funded=(String)method(type,"prerequisitePlacementHold",IColony.class,ServerLevel.class,Block.class)
                .invoke(active,scene.colony(),test.getLevel(),ModBlocks.blockHutHome);
            test.assertTrue(funded==null,"A real stored hut item should release the existing hut-item gate: "+funded);
            test.assertTrue(rack.getInventory().getStackInSlot(0).getCount()==1,"A query must not spend the item before native placement");
            assertOriginalCrew(test, scene);
        });
    }

    @GameTest(template="colony", batch="early_housing_native_birth", timeoutTicks=200)
    public static void nativeBirthRequiresAnOpenPopulationSeatAndMoveIn(GameTestHelper test) {
        run(test,scene->{
            var colony=(Colony)scene.colony();
            var reproduction=(com.minecolonies.core.colony.managers.ReproductionManager)colony.getReproductionManager();
            setting(test,colony,"providence.recruits","true");
            test.assertTrue(com.backwards.colonyautopilot.AutopilotConfig.survivalMode()
                && Boolean.TRUE.equals(ColonySettings.effective(colony,ColonySettings.key("providence.recruits")))
                && !com.backwards.colonyautopilot.AutopilotConfig.get(colony,com.backwards.colonyautopilot.AutopilotConfig.PROVIDENCE_RECRUITS),
                "Strict Survival must reject configured free recruitment while leaving the native birth API available");
            var people=colony.getCitizenManager().getCitizens();
            people.get(0).setGenderAndGenerateName(false);people.get(1).setGenderAndGenerateName(true);
            reproduction.trySpawnChild();
            test.assertTrue(colony.getCitizenManager().getCurrentCitizenCount()==4,"The native birth API cannot exceed the four full Tavern seats");
            hut(test,colony,ModBlocks.blockHutHome,colony.getCenter().south(6),"fundamentals/residence",1);
            colony.getCitizenManager().calculateMaxCitizens();
            var moveIn=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);moveIn.trigger();
            reproduction.trySpawnChild();
            test.assertTrue(colony.getCitizenManager().getCurrentCitizenCount()==4,"Native move-in disabled must prevent birth despite spare housing");
            moveIn.trigger();reproduction.trySpawnChild();
            test.assertTrue(colony.getCitizenManager().getCurrentCitizenCount()==5
                && colony.getCitizenManager().getCitizens().stream().filter(ICitizenData::isChild).count()==1,
                "The unmodified native birth API should use the staged native spare seat at Hall level zero, with providence disabled");
            test.assertTrue(scene.hall().getBuildingLevel()==0,"A completed Town Hall is not the native birth prerequisite");
        });
    }

    private static void assertNoHousing(GameTestHelper test,Scene scene,String reason) throws Exception {
        var goals=goals(test,scene.colony());
        test.assertTrue(goals.stream().noneMatch(goal->"housing".equals(property(goal,"id"))),reason+": "+goals);
    }

    private static void assertOriginalCrew(GameTestHelper test,Scene scene) {
        test.assertTrue(scene.colony().getCitizenManager().getCurrentCitizenCount()==4
            && scene.colony().getCitizenManager().getCitizens().stream().allMatch(c->!c.isChild() && c.getJob()!=null
                && c.getHomeBuilding()==scene.tavern()),"Housing observation must preserve all four founders, their native jobs, and their Tavern homes");
    }

    static List<?> goals(GameTestHelper test,IColony colony) throws Exception {
        return (List<?>)method(Class.forName("com.backwards.colonyautopilot.AdaptiveDevelopment"),"observe",IColony.class,
            ServerLevel.class,Class.forName("com.backwards.colonyautopilot.ColonyEconomy")).invoke(null,colony,test.getLevel(),null);
    }

    static Object property(Object record,String name) {
        try{return method(record.getClass(),name).invoke(record);}
        catch(ReflectiveOperationException error){throw new IllegalStateException(error);}
    }

    static Method method(Class<?> type,String name,Class<?>...parameters)throws ReflectiveOperationException {
        var method=type.getDeclaredMethod(name,parameters);method.setAccessible(true);return method;
    }

    @FunctionalInterface interface Check {void check(Scene scene)throws Exception;}

    static void run(GameTestHelper test,Check check) {
        if(StructurePacks.getStructurePack("Caledonia")==null){test.runAfterDelay(5,()->run(test,check));return;}
        var level=test.getLevel();var center=test.absolutePos(new BlockPos(7,2,6));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"EarlyHousing"));
        owner.setPos(center.getX()+.5,center.getY(),center.getZ()+.5);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,center,owner,"Early housing observation","Caledonia");
        test.assertTrue(colony!=null,"Could not create the disposable native colony");
        try {
            for(var option:List.of("providence.enabled","providence.recruits","providence.recruitVisitors","workforce.enabled","workforce.reassign",
                "housing.enabled","planning.earlyUniversity","strategy.enabled","growth.buildPaths"))setting(test,colony,option,"false");
            for(var option:List.of("growth.enabled","growth.expansion","growth.needsDriven","autoupgrade.enabled","planning.placePrerequisites"))
                setting(test,colony,option,"true");
            var hall=hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",0);
            var tavern=hut(test,colony,ModBlocks.blockHutTavern,center.north(5),"fundamentals/tavern",1);
            var rooms=tavern.getModule(LivingBuildingModule.class);
            var blocks=List.of(ModBlocks.blockHutBuilder,ModBlocks.blockHutLumberjack,ModBlocks.blockHutMiner,ModBlocks.blockHutFarmer);
            var paths=List.of("fundamentals/builder","fundamentals/lumberjack","fundamentals/miner","agriculture/horticulture/farmer");
            var places=List.of(center.east(4),center.west(4),center.south(3).east(4),center.south(3).west(4));
            IBuilding farm=null;
            for(int index=0;index<4;index++){
                var workplace=hut(test,colony,blocks.get(index),places.get(index),paths.get(index),1);
                var worker=workplace.getModule(WorkerBuildingModule.class);worker.setHiringMode(HiringMode.DEFAULT);
                var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
                colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,List.of(places.get(index).south()),true);
                citizen.setSaturation(ICitizenData.MAX_SATURATION);citizen.setJustAte(true);
                test.assertTrue(worker.assignCitizen(citizen) && rooms.assignCitizen(citizen),"Could not stage the native employed Tavern resident");
                if(index==3)farm=workplace;
            }
            colony.getCitizenManager().calculateMaxCitizens();
            var scene=new Scene(colony,hall,tavern,farm);
            assertOriginalCrew(test,scene);
            test.assertTrue(rooms.isFull() && colony.getCitizenManager().getMaxCitizens()==4,"Only the four native Tavern beds should exist");
            check.check(scene);test.succeed();
        } catch(Exception failure){throw new IllegalStateException("Native first-Residence control: "+failure.getMessage(),failure);}
        finally{IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);}
    }

    static IBuilding hut(GameTestHelper test,IColony colony,Block block,BlockPos at,String path,int built) {
        return NativeStrategicGovernorGameTests.hut(test,colony,block,at,path,built);
    }

    /** Stage current native field/tool/route inputs, then execute the real native crop action for output evidence. */
    static void productiveFarm(GameTestHelper test,Scene scene)throws Exception {
        var level=test.getLevel();var farm=scene.farm();var at=farm.getID();
        for(var floor:BlockPos.betweenClosed(at.offset(-2,-1,-1),at.offset(2,-1,6))){
            level.setBlockAndUpdate(floor,net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState());
            for(int height=1;height<=2;height++){
                var clear=floor.above(height);
                if(!clear.equals(at))level.setBlockAndUpdate(clear,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
        }
        var field=NativeFarmTeamGameTests.field(test,scene.colony(),at.south(4));
        var fields=farm.getModule(com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule.class);
        test.assertTrue(fields.assignExtension(field),"Could not stage the Farmer's native field ownership");
        var worker=farm.getAllAssignedCitizen().iterator().next();
        test.assertTrue(worker.getInventory().insertItem(0,new ItemStack(net.minecraft.world.item.Items.WOODEN_HOE),false).isEmpty(),
            "The staged native Farmer must receive its actual hoe input");
        var crop=field.getPosition().east();
        level.setBlockAndUpdate(crop.below(),net.minecraft.world.level.block.Blocks.FARMLAND.defaultBlockState());
        var wheat=(net.minecraft.world.level.block.CropBlock)net.minecraft.world.level.block.Blocks.WHEAT;
        level.setBlockAndUpdate(crop,wheat.getStateForAge(wheat.getMaxAge()));
        int before=scene.colony().getStatisticsManager().getStatTotal("crops_harvested");
        method(NativeFarmTeamGameTests.class,"harvestCrop",IBuilding.class,BlockPos.class).invoke(null,farm,crop);
        test.assertTrue(level.isEmptyBlock(crop) && scene.colony().getStatisticsManager().getStatTotal("crops_harvested")==before+1,
            "Output evidence must come from the native harvest action, not a fabricated statistic");
        var reading=method(Class.forName("com.backwards.colonyautopilot.FoodCommissioning"),"trackedWorkplace",ServerLevel.class,IBuilding.class)
            .invoke(null,level,farm);
        var state=property(reading,"state").toString();
        test.assertTrue(state.equals("ACTIVE") || state.equals("WAITING"),
            "The current native worker/field/hoe/seed/route prerequisites must remain usable: "+reading);
    }

    static void setting(GameTestHelper test,IColony colony,String key,String value) {
        String error=ColonySettings.set(colony,ColonySettings.key(key),value,"Native early housing regression",false);
        test.assertTrue(error==null,"Could not apply the disposable colony setting "+key+": "+error);
    }
}
