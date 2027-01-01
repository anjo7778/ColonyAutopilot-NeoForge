// GPL-3.0. Staged native census/workplaces test planning only; no earned construction or elapsed growth is claimed.
package fixture;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.MineColonies;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

import static fixture.EarlyHousingGameTest.*;

@GameTestHolder("colonyautopilot_early_housing")
@PrefixGameTestTemplate(false)
public final class RollingHousingGameTest {
    record GrowthScene(IBuilding home, IBuilding university, ICitizenData fifth) {}

    @GameTest(template="colony", batch="rolling_housing_material", timeoutTicks=200)
    public static void fifthEmployedResidentDoesNotEraseRealWorkshopLaborDemand(GameTestHelper test) {
        run(test, scene -> {
            var growth = fiveEmployed(test,scene);
            materialDebt(test,scene);
            assertHousingChoice(test,scene,"Five fully housed employed citizens still owe a real native specialist material");
            test.assertTrue(scene.colony().getCitizenManager().getCurrentCitizenCount()==5 && growth.fifth().getWorkBuilding()==growth.university(),
                "Observation must preserve the existing Researcher and never grant a sixth citizen");
        });
    }

    @GameTest(template="colony", batch="rolling_housing_supply_route", timeoutTicks=200)
    public static void earlyHousingUsesTheSupportedPaidBuildRouteAndHonorsTheHouseCap(GameTestHelper test) {
        run(test, scene -> {
            fiveEmployed(test,scene);materialDebt(test,scene);
            var housing=goals(test,scene.colony()).stream().filter(goal->"housing".equals(property(goal,"id"))).findFirst().orElseThrow();
            var choices=(List<?>)property(housing,"choices");
            test.assertTrue(choices.size()==1 && (int)property(choices.getFirst(),"count")==2
                && (int)property(choices.getFirst(),"level")==0,
                "Before a Warehouse exists, the next house must use the supported paid first-level route: "+housing);
            profile(scene,"CUSTOMIZE",1);
            housing=goals(test,scene.colony()).stream().filter(goal->"housing".equals(property(goal,"id"))).findFirst().orElseThrow();
            test.assertTrue(((List<?>)property(housing,"choices")).isEmpty()
                && ((String)property(housing,"observation")).contains("Warehouse"),
                "A user cap allowing only an unsupported upgrade must report its supply hold instead of adding another house: "+housing);
            test.assertTrue(scene.colony().getWorkManager().getWorkOrders().isEmpty(),"The supply observation must not dispatch an unfunded upgrade");
        });
    }

    @GameTest(template="colony", batch="rolling_housing_vacancy", timeoutTicks=200)
    public static void oneBuiltNativeServiceVacancyCanDemandTheNextBed(GameTestHelper test) {
        run(test, scene -> {
            fiveEmployed(test,scene);
            var service=service(test,scene,1);
            test.assertTrue(service.canAssignCitizens() && service.getModule(WorkerBuildingModule.class).getModuleMax()==1,
                "The control needs exactly one genuine native service worker position");
            assertHousingChoice(test,scene,"One committed native service vacancy cannot wait for a second empty workplace");
        });
    }

    @GameTest(template="colony", batch="rolling_housing_queued_service", timeoutTicks=200)
    public static void aNativeServiceConstructionOrderCanDemandItsFutureWorker(GameTestHelper test) {
        run(test, scene -> {
            fiveEmployed(test,scene);
            var service=service(test,scene,0);
            var order=WorkOrderBuilding.create(WorkOrderType.BUILD,service);
            scene.colony().getWorkManager().addWorkOrder(order,true);
            test.assertTrue(order.getTargetLevel()==1,"The native service commitment must be its first construction");
            assertHousingChoice(test,scene,"The actual queued native service needs a future worker before it can operate");
            test.assertTrue(scene.colony().getWorkManager().getWorkOrders().size()==1,"Observing future labor must not dispatch additional construction");
        });
    }

    @GameTest(template="colony", batch="rolling_housing_children", timeoutTicks=200)
    public static void existingChildrenCoverTheirFutureServiceJobs(GameTestHelper test) {
        run(test, scene -> {
            profile(scene,"CUSTOMIZE",-1);
            var home=hut(test,scene.colony(),ModBlocks.blockHutHome,scene.colony().getCenter().south(6),"fundamentals/residence",2);
            addResident(test,scene,home,true);addResident(test,scene,home,true);
            university(test,scene);service(test,scene,1);
            test.assertTrue(scene.colony().getCitizenManager().getCitizens().stream().filter(ICitizenData::isChild).count()==2,
                "Two actual native children must already cover the two committed future positions");
            assertNoHousingChoice(test,scene,"Do not keep building houses while already housed children can fill all service vacancies");
        });
    }

    @GameTest(template="colony", batch="rolling_housing_idle", timeoutTicks=200)
    public static void anAvailableAdultOrNoRealDemandDoesNotStartAnotherHouse(GameTestHelper test) {
        run(test, scene -> {
            var growth=fiveEmployed(test,scene);
            assertNoHousingChoice(test,scene,"Employment alone after the first Residence is not an unbounded growth target");
            service(test,scene,1);
            var workers=growth.university().getModule(WorkerBuildingModule.class);
            workers.removeCitizen(growth.fifth());workers.setHiringMode(HiringMode.MANUAL);
            test.assertTrue(growth.fifth().getJob()==null,"The service can use the existing idle adult");
            assertNoHousingChoice(test,scene,"Existing idle labor covers the one automatic service vacancy");
        });
    }

    @GameTest(template="colony", batch="rolling_housing_capacity", timeoutTicks=200)
    public static void spareAndQueuedHousingCapacityPreventAnotherProject(GameTestHelper test) {
        run(test, scene -> {
            var growth=fiveEmployed(test,scene);materialDebt(test,scene);
            growth.home().setBuildingLevel(2);growth.home().onUpgradeComplete(null,2);
            scene.colony().getCitizenManager().calculateMaxCitizens();
            test.assertTrue(scene.colony().getCitizenManager().getMaxCitizens()==6,"The completed native upgrade must expose one genuine free seat");
            assertNoHousingChoice(test,scene,"An existing usable bed already covers the next worker");
            growth.home().setBuildingLevel(1);growth.home().onUpgradeComplete(null,1);
            scene.colony().getCitizenManager().calculateMaxCitizens();
            var order=WorkOrderBuilding.create(WorkOrderType.UPGRADE,growth.home());
            scene.colony().getWorkManager().addWorkOrder(order,true);
            test.assertTrue(order.getTargetLevel()==2,"The admitted native housing upgrade must supply one further seat");
            assertNoHousingChoice(test,scene,"Do not start a second housing project while one paid native order is already queued");
        });
    }

    @GameTest(template="colony", batch="rolling_housing_controls", timeoutTicks=200)
    public static void growthAndNativeManualControlsSuppressRollingHousing(GameTestHelper test) {
        run(test, scene -> {
            fiveEmployed(test,scene);materialDebt(test,scene);
            for(var key:List.of("growth.enabled","growth.expansion","growth.needsDriven")){
                setting(test,scene.colony(),key,"false");assertNoHousingChoice(test,scene,key+" is disabled");
                setting(test,scene.colony(),key,"true");
            }
            var housing=scene.colony().getSettings().getSetting(BuildingTownHall.AUTO_HOUSING_MODE);
            housing.trigger();assertNoHousingChoice(test,scene,"Native automatic housing is disabled");housing.trigger();
            var moveIn=scene.colony().getSettings().getSetting(BuildingTownHall.MOVE_IN);
            moveIn.trigger();assertNoHousingChoice(test,scene,"Native move-in is disabled");moveIn.trigger();
            var hiring=scene.colony().getSettings().getSetting(BuildingTownHall.AUTO_HIRING_MODE);
            hiring.trigger();assertNoHousingChoice(test,scene,"The missing workshop has no delegated automatic hiring");hiring.trigger();
            for(var mode:List.of("advisory","paused")){
                setting(test,scene.colony(),"strategy.mode",mode);assertNoHousingChoice(test,scene,"The colony's governor mode is "+mode);
            }
        });
    }

    @GameTest(template="colony", batch="rolling_housing_profile", timeoutTicks=200)
    public static void profileExclusionsAndProtectedHomesRemainAuthoritative(GameTestHelper test) {
        run(test, scene -> {
            var growth=fiveEmployed(test,scene);materialDebt(test,scene);
            profile(scene,"CUSTOMIZE",0);
            assertNoHousingChoice(test,scene,"The user excludes automatic Residences");
            profile(scene,"REPLACE",-1);
            assertNoHousingChoice(test,scene,"A replacement growth profile owns the next construction choice");
            profile(scene,"CUSTOMIZE",1);
            method(Class.forName("com.backwards.colonyautopilot.DashboardSiteSettings"),"setBuilding",IColony.class,BlockPos.class,
                ResourceLocation.class,boolean.class).invoke(null,scene.colony(),growth.home().getID(),ResourceLocation.parse("minecolonies:blockhutcitizen"),true);
            assertNoHousingChoice(test,scene,"The only Residence is protected and the user caps the number of Residences at one");
            test.assertTrue(growth.home().getBuildingLevel()==1,"Protected native housing must remain unchanged");
        });
    }

    @GameTest(template="colony", batch="rolling_housing_cap", timeoutTicks=200)
    public static void nativeResearchAndServerPopulationCapIsNotRaised(GameTestHelper test) {
        run(test, scene -> {
            fiveEmployed(test,scene);materialDebt(test,scene);
            var configured=MineColonies.getConfig().getServer().maxCitizenPerColony;
            int before=configured.get();
            try{
                configured.set(5);
                test.assertTrue(scene.colony().getCitizenManager().maxCitizensFromResearch()==5,
                    "The native population ceiling must include the real server cap");
                assertNoHousingChoice(test,scene,"Additional research/server capacity is required before expanding for another worker");
                test.assertTrue(configured.get()==5 && scene.colony().getCitizenManager().getCurrentCitizenCount()==5,
                    "Housing observation must never raise native caps or create citizens");
            }finally{configured.set(before);}
        });
    }

    @GameTest(template="colony", batch="rolling_housing_cost", timeoutTicks=200)
    public static void rollingDemandPreservesPaidHutAdmissionAndExistingAssignments(GameTestHelper test) {
        run(test, scene -> {
            var growth=fiveEmployed(test,scene);materialDebt(test,scene);
            setting(test,scene.colony(),"planning.hutProcurement","false");
            var type=Class.forName("com.backwards.colonyautopilot.GrowthDirector");var active=method(type,"active").invoke(null);
            var hold=(String)method(type,"prerequisitePlacementHold",IColony.class,ServerLevel.class,Block.class)
                .invoke(active,scene.colony(),test.getLevel(),ModBlocks.blockHutHome);
            test.assertTrue(hold!=null && hold.contains("crafted") && hold.contains("hut item"),"The next Residence still needs its real crafted hut: "+hold);
            var rack=(com.minecolonies.core.tileentities.TileEntityRack)test.getLevel().getBlockEntity(scene.hall().getID());
            test.assertTrue(rack.getInventory().insertItem(0,new ItemStack(ModBlocks.blockHutHome),false).isEmpty(),"Could not stage the admission item");
            var funded=(String)method(type,"prerequisitePlacementHold",IColony.class,ServerLevel.class,Block.class)
                .invoke(active,scene.colony(),test.getLevel(),ModBlocks.blockHutHome);
            test.assertTrue(funded==null && rack.getInventory().getStackInSlot(0).getCount()==1,
                "Only a real stored hut releases admission; observing it must not spend or duplicate it: "+funded);
            test.assertTrue(scene.colony().getWorkManager().getWorkOrders().isEmpty() && scene.colony().getCitizenManager().getCurrentCitizenCount()==5
                && growth.fifth().getWorkBuilding()==growth.university(),"Observation alone cannot build, recruit or reassign");
        });
    }

    @GameTest(template="colony", batch="rolling_housing_defense", timeoutTicks=200)
    public static void theNamedFirstGuardUsesOneFutureWorkerAndOneHousingGoal(GameTestHelper test) {
        run(test, scene -> {
            productiveFarm(test,scene);
            var growth=fiveEmployed(test,scene);profile(scene,"EXTEND",-1,false);
            var missing=method(Class.forName("com.backwards.colonyautopilot.ThreatReadiness"),"missingGuardLabor",IColony.class,ServerLevel.class)
                .invoke(null,scene.colony(),test.getLevel());
            test.assertTrue((int)missing==1,"The default core economy must have exactly one named missing guard service");
            assertHousingChoice(test,scene,"The first proactive native guard cannot be blocked by a full employed population");
            test.assertTrue(goals(test,scene.colony()).stream().anyMatch(goal->"defense_preparation".equals(property(goal,"id"))),
                "The observed guard need must remain visible alongside its housing prerequisite");
            growth.home().setBuildingLevel(2);growth.home().onUpgradeComplete(null,2);addResident(test,scene,growth.home(),true);
            assertNoHousingChoice(test,scene,"One existing child covers the one missing future guard; do not double count it");
        });
    }

    @GameTest(template="colony", batch="rolling_housing_guard_hiring", timeoutTicks=200)
    public static void disabledNativeHiringDoesNotCreateAGuardOrHousingCommitment(GameTestHelper test) {
        run(test, scene -> {
            productiveFarm(test,scene);
            var growth=fiveEmployed(test,scene);profile(scene,"EXTEND",-1,false);
            assertGuardDemand(test,scene,1);
            var hiring=scene.colony().getSettings().getSetting(BuildingTownHall.AUTO_HIRING_MODE);
            test.assertTrue(hiring.getValue(),"The positive control requires native automatic hiring");
            hiring.trigger();
            try{
                assertGuardDemand(test,scene,0);
                assertNoHousingChoice(test,scene,"Disabled native hiring cannot create a future guard or another house for it");
            }finally{hiring.trigger();}
            assertGuardDemand(test,scene,1);
            test.assertTrue(scene.colony().getWorkManager().getWorkOrders().isEmpty()
                && growth.fifth().getWorkBuilding()==growth.university(),"Guard observation must preserve native orders and existing employment");
        });
    }

    @GameTest(template="colony", batch="rolling_housing_guard_design", timeoutTicks=200)
    @SuppressWarnings("unchecked")
    public static void anUnavailableNativeGuardDesignDoesNotCreateHousingDemand(GameTestHelper test) {
        run(test, scene -> {
            productiveFarm(test,scene);
            fiveEmployed(test,scene);profile(scene,"EXTEND",-1,false);
            assertGuardDemand(test,scene,1);
            var growthType=Class.forName("com.backwards.colonyautopilot.GrowthDirector");
            var director=method(growthType,"active").invoke(null);
            var waived=method(growthType,"planningWaived",IColony.class,Block.class);
            test.assertTrue(!(boolean)waived.invoke(director,scene.colony(),ModBlocks.blockHutGuardTower),
                "The positive selected-style GuardTower must be available");
            var key=method(Class.forName("com.backwards.colonyautopilot.ColonyAutopilot"),"colonyKey",IColony.class).invoke(null,scene.colony());
            var field=growthType.getDeclaredField("unavailableHuts");field.setAccessible(true);
            var unavailable=(Map<Object,Set<Block>>)field.get(director);
            var prior=unavailable.get(key);var blocked=new HashSet<Block>(prior==null?Set.of():prior);
            // Stage the existing native-style discovery result; no blueprint, pack,
            // building, profile or paid admission is changed by this boundary control.
            blocked.add(ModBlocks.blockHutGuardTower);unavailable.put(key,blocked);
            try{
                test.assertTrue((boolean)waived.invoke(director,scene.colony(),ModBlocks.blockHutGuardTower),
                    "The selected-style discovery must explicitly waive this exact guard hut");
                assertGuardDemand(test,scene,0);
                assertNoHousingChoice(test,scene,"An unavailable native guard design is not committed future labor");
            }finally{
                if(prior==null){unavailable.remove(key);}else{unavailable.put(key,prior);}
            }
            assertGuardDemand(test,scene,1);
            test.assertTrue(scene.colony().getWorkManager().getWorkOrders().isEmpty(),"Observing an unavailable design must not create native work orders");
        });
    }

    private static void assertGuardDemand(GameTestHelper test,Scene scene,int expected)throws Exception{
        var missing=method(Class.forName("com.backwards.colonyautopilot.ThreatReadiness"),"missingGuardLabor",IColony.class,ServerLevel.class)
            .invoke(null,scene.colony(),test.getLevel());
        var observations=goals(test,scene.colony());
        test.assertTrue((int)missing==expected
            && observations.stream().filter(goal->"defense_preparation".equals(property(goal,"id"))).count()==expected,
            "Expected "+expected+" eligible native guard service/observation, got labor="+missing+" and "+observations);
    }

    static GrowthScene fiveEmployed(GameTestHelper test,Scene scene)throws Exception{
        // Isolate service/material housing from the separately exercised proactive guard objective.
        profile(scene,"CUSTOMIZE",-1);
        var home=hut(test,scene.colony(),ModBlocks.blockHutHome,scene.colony().getCenter().south(6),"fundamentals/residence",1);
        var university=university(test,scene);var fifth=addResident(test,scene,home,false);
        test.assertTrue(university.getModule(WorkerBuildingModule.class).assignCitizen(fifth),"Could not stage the fifth native Researcher");
        test.assertTrue(scene.colony().getCitizenManager().getCurrentCitizenCount()==5 && scene.colony().getCitizenManager().getMaxCitizens()==5
            && scene.colony().getCitizenManager().maxCitizensFromResearch()>5,"The control is full at five beds, below its separate native population cap");
        return new GrowthScene(home,university,fifth);
    }

    private static IBuilding university(GameTestHelper test,Scene scene){
        var hut=hut(test,scene.colony(),ModBlocks.blockHutUniversity,scene.colony().getCenter().north(2).east(2),"education/university",1);
        hut.getModule(WorkerBuildingModule.class).setHiringMode(HiringMode.DEFAULT);return hut;
    }

    private static IBuilding service(GameTestHelper test,Scene scene,int built){
        var hut=hut(test,scene.colony(),ModBlocks.blockHutFisherman,scene.colony().getCenter().south(6).east(4),"agriculture/husbandry/fisherman",built);
        hut.getModule(WorkerBuildingModule.class).setHiringMode(HiringMode.DEFAULT);return hut;
    }

    private static ICitizenData addResident(GameTestHelper test,Scene scene,IBuilding home,boolean child){
        var citizen=scene.colony().getCitizenManager().createAndRegisterCivilianData();citizen.setIsChild(child);
        scene.colony().getCitizenManager().spawnOrCreateCivilian(citizen,test.getLevel(),List.of(home.getID().east()),true);
        citizen.setSaturation(ICitizenData.MAX_SATURATION);citizen.setJustAte(true);
        test.assertTrue(home.getModule(LivingBuildingModule.class).assignCitizen(citizen),"Could not stage an existing native resident");
        scene.colony().getCitizenManager().calculateMaxCitizens();return citizen;
    }

    static void materialDebt(GameTestHelper test,Scene scene)throws Exception{
        var builder=scene.colony().getServerBuildingManager().getBuildings().values().stream()
            .filter(hut->hut.getBuildingType().getBuildingBlock()==ModBlocks.blockHutBuilder).findFirst().orElseThrow();
        var item=FramedMaterialProbe.residenceMaterial();
        var token=builder.createRequest(new Stack(item.copyWithCount(3),3,3),false);
        test.assertTrue(token!=null && scene.colony().getRequestManager().getRequestForToken(token)!=null,"A real native request must retain the exact specialist debt");
        var debt=method(Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement"),"materialWorkshopDemand",IColony.class,long.class)
            .invoke(null,scene.colony(),test.getLevel().getGameTime());
        test.assertTrue(debt!=null,"The actual native request must expose its registered specialist workshop prerequisite");
    }

    private static void assertHousingChoice(GameTestHelper test,Scene scene,String reason)throws Exception{
        var goals=goals(test,scene.colony());
        var housing=goals.stream().filter(goal->"housing".equals(property(goal,"id"))).findFirst().orElse(null);
        test.assertTrue(housing!=null && !((List<?>)property(housing,"choices")).isEmpty(),reason+": "+goals);
        for(var choice:(List<?>)property(housing,"choices")){
            test.assertTrue((int)property(choice,"count")<=2 && (int)property(choice,"level")<=2,
                "Only one next housing project may be proposed: "+housing);
        }
    }

    private static void assertNoHousingChoice(GameTestHelper test,Scene scene,String reason)throws Exception{
        var goals=goals(test,scene.colony());
        test.assertTrue(goals.stream().noneMatch(goal->"housing".equals(property(goal,"id")) && !((List<?>)property(goal,"choices")).isEmpty()),reason+": "+goals);
    }

    private static void profile(Scene scene,String mode,int cap)throws Exception{
        profile(scene,mode,cap,true);
    }

    @SuppressWarnings({"rawtypes","unchecked"})
    private static void profile(Scene scene,String mode,int cap,boolean excludeGuard)throws Exception{
        var type=Class.forName("com.backwards.colonyautopilot.GrowthProfileSettings");
        var modeType=Class.forName(type.getName()+"$Mode");var selectionType=Class.forName(type.getName()+"$Selection");
        var overrideType=Class.forName(type.getName()+"$Override");
        var override=overrideType.getDeclaredConstructor(int.class,int.class);override.setAccessible(true);
        var options=new java.util.LinkedHashMap<ResourceLocation,Object>();
        if(cap>=0)options.put(ResourceLocation.parse("minecolonies:blockhutcitizen"),override.newInstance(cap,-1));
        if(excludeGuard)options.put(ResourceLocation.parse("minecolonies:blockhutguardtower"),override.newInstance(0,-1));
        var constructor=selectionType.getDeclaredConstructor(modeType,List.class,Map.class);constructor.setAccessible(true);
        var selection=constructor.newInstance(Enum.valueOf((Class)modeType,mode),List.of(),options);
        method(type,"change",IColony.class,selectionType).invoke(null,scene.colony(),selection);
    }
}
