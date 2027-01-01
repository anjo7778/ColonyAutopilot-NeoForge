// GPL-3.0. Staged native occupancy and exact material-debt controls; no elapsed construction or growth is claimed.
package fixture;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Set;

import static fixture.EarlyHousingGameTest.*;

/** Prepared follow-up for the separate homelessness branch; not part of the frozen Shire run. */
@GameTestHolder("colonyautopilot_early_housing")
@PrefixGameTestTemplate(false)
public final class ExistingHomelessHousingGameTest {
    @GameTest(template="colony", batch="existing_homeless_route", timeoutTicks=200)
    public static void firstHomeDoesNotSendRemainingFoundersToAnUnsupportedUpgrade(GameTestHelper test) {
        run(test, scene -> {
            firstHomeOnly(test,scene);
            RollingHousingGameTest.materialDebt(test,scene);
            var housing=goals(test,scene.colony()).stream().filter(goal->"housing".equals(property(goal,"id")))
                .findFirst().orElseThrow();
            var choices=(List<?>)property(housing,"choices");
            test.assertTrue(choices.size()==1 && (int)property(choices.getFirst(),"count")==2
                && (int)property(choices.getFirst(),"level")==0,
                "Three existing unhoused founders need the supported paid Home1 route before a Warehouse, not Home2: "+housing);
            unchangedPeople(test,scene);
        });
    }

    @GameTest(template="colony", batch="existing_homeless_material", timeoutTicks=200)
    public static void idleHomelessFoundersStillNeedTheirOwnPaidResidenceMaterials(GameTestHelper test) {
        run(test, scene -> {
            firstHomeOnly(test,scene);
            RollingHousingGameTest.materialDebt(test,scene);
            var alternatives=exactWorkshopAlternatives(test,scene);
            test.assertTrue(scope(test,scene,null,alternatives,false),
                "Existing idle founders need housing even when they already cover the one exact missing workshop's future labor");
            for(var key:List.of("growth.enabled","growth.expansion","growth.needsDriven")){
                setting(test,scene.colony(),key,"false");
                test.assertTrue(!scope(test,scene,null,alternatives,false),"Disabled "+key+" must remain authoritative");
                setting(test,scene.colony(),key,"true");
            }
            var automatic=scene.colony().getSettings().getSetting(BuildingTownHall.AUTO_HOUSING_MODE);
            automatic.trigger();
            test.assertTrue(!scope(test,scene,null,alternatives,false),"Disabled native automatic housing must suppress material admission");
            automatic.trigger();
            var moveIn=scene.colony().getSettings().getSetting(BuildingTownHall.MOVE_IN);
            moveIn.trigger();
            test.assertTrue(!scope(test,scene,null,alternatives,false),"Native move-in authority must remain unchanged");
            moveIn.trigger();
            test.assertTrue(scope(test,scene,null,alternatives,false),"Restored authority must recover the same current housing need");
            unchangedPeople(test,scene);
        });
    }

    @GameTest(template="colony", batch="existing_homeless_preparation", timeoutTicks=200)
    public static void registeredSecondHomeCanPrepareOnlyItsExactNativeProject(GameTestHelper test) {
        run(test, scene -> {
            firstHomeOnly(test,scene);
            RollingHousingGameTest.materialDebt(test,scene);
            var alternatives=exactWorkshopAlternatives(test,scene);
            var next=hut(test,scene.colony(),ModBlocks.blockHutHome,scene.colony().getCenter().south(6).east(4),
                "fundamentals/residence",0);
            test.assertTrue(!scope(test,scene,next.getID(),alternatives,false),"Active output still requires a live exact native order");
            test.assertTrue(scope(test,scene,next.getID(),alternatives,true),
                "The current validated Home0 forecast may prepare paid materials for existing homeless founders");
            test.assertTrue(!scope(test,scene,null,alternatives,false),"An already registered pending home must prevent a third project");
            var living=next.getModule(LivingBuildingModule.class);
            living.setHiringMode(HiringMode.MANUAL);
            test.assertTrue(!scope(test,scene,next.getID(),alternatives,true),"A manually controlled home cannot use automatic preparation");
            living.setHiringMode(HiringMode.DEFAULT);
            var order=WorkOrderBuilding.create(WorkOrderType.BUILD,next);
            scene.colony().getWorkManager().addWorkOrder(order,true);
            test.assertTrue(order.getTargetLevel()==1 && scope(test,scene,next.getID(),alternatives,false),
                "The exact admitted native Home1 order must retain its bounded material scope");
            test.assertTrue(!scope(test,scene,next.getID(),alternatives,true),"Preparation is only the unordered forecast path");
            test.assertTrue(scene.colony().getWorkManager().getWorkOrders().size()==1,
                "Observation must not dispatch any extra native order");
            unchangedPeople(test,scene);
        });
    }

    @GameTest(template="colony", batch="existing_homeless_population_cap", timeoutTicks=200)
    public static void existingFoundersMayBeHousedAtTheNativePopulationCapWithoutRaisingIt(GameTestHelper test) {
        run(test,scene->{
            firstHomeOnly(test,scene);RollingHousingGameTest.materialDebt(test,scene);
            var alternatives=exactWorkshopAlternatives(test,scene);
            var configured=com.minecolonies.core.MineColonies.getConfig().getServer().maxCitizenPerColony;
            int previous=configured.get();
            try{
                configured.set(4);
                test.assertTrue(scene.colony().getCitizenManager().maxCitizensFromResearch()==4
                    && scope(test,scene,null,alternatives,false),
                    "Beds for the existing four founders must remain possible at their unchanged native population cap");
                method(EarlyReadinessPolicyGameTest.class,"cap",Scene.class,Block.class,int.class)
                    .invoke(null,scene,ModBlocks.blockHutHome,1);
                test.assertTrue(!scope(test,scene,null,alternatives,false),
                    "The user's one-Residence cap must still reject preparing a second Home1");
                test.assertTrue(configured.get()==4,"Material-scope observation must not raise the native population cap");
                unchangedPeople(test,scene);
            }finally{configured.set(previous);}
        });
    }

    private static IBuilding firstHomeOnly(GameTestHelper test,Scene scene) {
        foundersWithoutShelter(test,scene);
        var home=hut(test,scene.colony(),ModBlocks.blockHutHome,scene.colony().getCenter().south(6),"fundamentals/residence",1);
        var builder=scene.colony().getCitizenManager().getCitizens().stream().filter(citizen->citizen.getJob()!=null)
            .findFirst().orElseThrow();
        test.assertTrue(home.getModule(LivingBuildingModule.class).assignCitizen(builder),"The first native Home1 must house exactly one founder");
        scene.colony().getCitizenManager().calculateMaxCitizens();
        test.assertTrue(scene.colony().getCitizenManager().getMaxCitizens()==1
            && scene.colony().getCitizenManager().getCitizens().stream().filter(citizen->citizen.getJob()==null).count()==3,
            "The scene needs one real Home1 seat, one Builder and three existing idle founders");
        unchangedPeople(test,scene);return home;
    }

    static void foundersWithoutShelter(GameTestHelper test,Scene scene) {
        var rooms=scene.tavern().getModule(LivingBuildingModule.class);
        for(var resident:List.copyOf(rooms.getAssignedCitizen())){
            test.assertTrue(rooms.removeCitizen(resident),"Could not stage the native homeless founder");
        }
        scene.colony().getServerBuildingManager().removeBuilding(scene.tavern(),Set.of());
        for(var workplace:scene.colony().getServerBuildingManager().getBuildings().values().stream()
            .filter(building->building.getBuildingType().getBuildingBlock()!=ModBlocks.blockHutBuilder
                && building.getModule(WorkerBuildingModule.class)!=null).toList()){
            for(var worker:workplace.getModules(WorkerBuildingModule.class)){
                for(var citizen:List.copyOf(worker.getAssignedCitizen())){worker.removeCitizen(citizen);}
            }
            scene.colony().getServerBuildingManager().removeBuilding(workplace,Set.of());
        }
        scene.colony().getCitizenManager().calculateMaxCitizens();
        int realHousing=scene.colony().getServerBuildingManager().getBuildings().values().stream()
            .filter(building->building.getBuildingLevel()>0 && building.getModule(LivingBuildingModule.class)!=null)
            .mapToInt(building->building.getModule(LivingBuildingModule.class).getModuleMax()).sum();
        test.assertTrue(realHousing==0
            && scene.colony().getCitizenManager().getCitizens().stream().filter(citizen->citizen.getJob()==null).count()==3,
            "The scene needs no housing capacity, one Builder and three existing idle founders");
    }

    @SuppressWarnings("unchecked")
    private static List<Block> exactWorkshopAlternatives(GameTestHelper test,Scene scene)throws Exception {
        var debt=method(Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement"),"materialWorkshopDemand",IColony.class,long.class)
            .invoke(null,scene.colony(),test.getLevel().getGameTime());
        test.assertTrue(debt!=null,"The live native request must provide exact workshop alternatives");
        return (List<Block>)property(debt,"alternatives");
    }

    private static boolean scope(GameTestHelper test,Scene scene,BlockPos current,List<Block> alternatives,boolean preparation)throws Exception {
        return (boolean)method(Class.forName("com.backwards.colonyautopilot.AdaptiveDevelopment"),
            preparation?"requiresLaborHousingPreparation":"requiresLaborHousing",IColony.class,ServerLevel.class,BlockPos.class,List.class)
            .invoke(null,scene.colony(),test.getLevel(),current,alternatives);
    }

    private static void unchangedPeople(GameTestHelper test,Scene scene) {
        test.assertTrue(scene.colony().getCitizenManager().getCurrentCitizenCount()==4
            && scene.colony().getCitizenManager().getCitizens().stream().noneMatch(ICitizenData::isChild)
            && scene.colony().getCitizenManager().getCitizens().stream().filter(citizen->citizen.getHomeBuilding()==null).count()==3,
            "Planning must preserve all four native founders and their three outstanding housing needs");
    }
}
