// GPL-3.0. Staged native policy controls, not a fresh-colony elapsed-time acceptance claim.
package fixture;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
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
import java.util.Set;

import static fixture.EarlyHousingGameTest.*;

@GameTestHolder("colonyautopilot_early_housing")
@PrefixGameTestTemplate(false)
public final class EarlyReadinessPolicyGameTest {
    @GameTest(template="colony", batch="readiness_current_needs", timeoutTicks=200)
    public static void gatheringHistoryDoesNotOutrankCurrentNativeShelterAndFood(GameTestHelper test) {
        run(test,scene->{
            ExistingHomelessHousingGameTest.foundersWithoutShelter(test,scene);
            var metadata=test.getLevel().getBlockEntity(scene.hall().getID()).getPersistentData();
            metadata.putBoolean("colonyautopilot:founders_harvested_wood",true);
            metadata.putBoolean("colonyautopilot:founders_mined_stone",true);
            // Recorded prior founding plot/harvest history, matching the closed day20 diagnosis.
            metadata.putLongArray("colonyautopilot:founding_wheat_plots",java.util.stream.LongStream.range(1,9).toArray());
            var observed=goals(test,scene.colony());
            int housing=urgency(observed,"housing"),food=urgency(observed,"food");
            int timber=urgency(observed,"construction_timber"),stone=urgency(observed,"construction_stone");
            test.assertTrue(housing>timber && housing>stone && food>timber && food>stone,
                "Historical hand gathering must not keep current shelter/food behind industry: "+observed);
            scene.colony().getCitizenManager().getCitizens().stream().limit(2).forEach(citizen->citizen.setSaturation(3));
            observed=goals(test,scene.colony());
            test.assertTrue(urgency(observed,"food")>urgency(observed,"housing")
                && urgency(observed,"food")>urgency(observed,"construction_timber"),
                "Actual hunger must remain above the early construction goals: "+observed);
            test.assertTrue(scene.colony().getWorkManager().getWorkOrders().isEmpty(),"Observation must not dispatch an unpaid job");
        });
    }

    @GameTest(template="colony", batch="readiness_native_shelter", timeoutTicks=200)
    public static void fourHomelessFoundersPreferPermittedNativeTavernCapacity(GameTestHelper test) {
        run(test,scene->{
            ExistingHomelessHousingGameTest.foundersWithoutShelter(test,scene);
            var housing=goal(goals(test,scene.colony()),"housing");
            var choices=(List<?>)property(housing,"choices");
            test.assertTrue(!choices.isEmpty() && property(choices.getFirst(),"hut").toString().equals("minecolonies:blockhuttavern")
                && (int)property(choices.getFirst(),"level")==1,"Native Tavern1 should shelter the four existing founders first: "+housing);
            var type=Class.forName("com.backwards.colonyautopilot.GrowthDirector");
            var director=method(type,"active").invoke(null);
            setting(test,scene.colony(),"planning.hutProcurement","false");
            var hold=(String)method(type,"prerequisitePlacementHold",IColony.class,ServerLevel.class,Block.class)
                .invoke(director,scene.colony(),test.getLevel(),ModBlocks.blockHutTavern);
            test.assertTrue(hold!=null && hold.contains("crafted") && hold.contains("hut item"),
                "The shelter choice must not invent its paid Tavern hut item: "+hold);
            setting(test,scene.colony(),"planning.hutProcurement","true");
            cap(scene,ModBlocks.blockHutTavern,0);
            choices=(List<?>)property(goal(goals(test,scene.colony()),"housing"),"choices");
            test.assertTrue(choices.size()==1 && property(choices.getFirst(),"hut").toString().equals("minecolonies:blockhutcitizen"),
                "An excluded Tavern must leave the permitted native Residence fallback");
            cap(scene,ModBlocks.blockHutTavern,-1);
            hut(test,scene.colony(),ModBlocks.blockHutTavern,scene.colony().getCenter().north(5),"fundamentals/tavern",0);
            test.assertTrue(((List<?>)property(goal(goals(test,scene.colony()),"housing"),"choices")).isEmpty(),
                "A registered pending Tavern is already one housing project and must prevent a simultaneous home");
            test.assertTrue(scene.colony().getCitizenManager().getCurrentCitizenCount()==4,"Shelter planning must not create a resident");
        });
    }

    @GameTest(template="colony", batch="readiness_founding_food_pressure", timeoutTicks=200)
    public static void hungryCrewKeepsItsBedsAndJobsUntilFoodRecovers(GameTestHelper test) {
        run(test,scene->{
            var workers=List.copyOf(scene.colony().getCitizenManager().getCitizens());
            var jobs=workers.stream().map(c->c.getWorkBuilding()).toList();
            var beds=workers.stream().map(c->c.getHomeBuilding()).toList();
            test.assertTrue(workers.size()==4 && jobs.stream().noneMatch(java.util.Objects::isNull)
                && beds.stream().allMatch(home->home!=null),"Expected four employed and housed adults");
            var food=workers.stream().map(c->c.getSaturation()).toList();
            workers.get(0).setSaturation(2);
            workers.get(1).setSaturation(0);
            noHousing(test,scene,"The industry fallback must not request another mouth while founders cannot eat");
            for(int i=0;i<workers.size();i++){
                var person=workers.get(i);
                test.assertTrue(person.getWorkBuilding()==jobs.get(i) && person.getHomeBuilding()==beds.get(i),
                    "A food review must leave the existing crew and its housing intact");
                person.setSaturation(food.get(i));
            }
            test.assertTrue(goal(goals(test,scene.colony()),"housing")!=null,"Growth should resume after the meal hold clears");
        });
    }

    @GameTest(template="colony", batch="readiness_first_growth", timeoutTicks=200)
    public static void productiveFoodAndFullTavernPermitOneGrowthSeatBeforeEveryFounderIsHired(GameTestHelper test) {
        run(test,scene->{
            productiveFarm(test,scene);removeIndustry(scene);
            var housing=goal(goals(test,scene.colony()),"housing");
            var choices=(List<?>)property(housing,"choices");
            test.assertTrue(choices.size()==1 && (int)property(choices.getFirst(),"count")==1
                && property(choices.getFirst(),"hut").toString().equals("minecolonies:blockhutcitizen"),
                "One first growth Residence must not wait for the two healthy idle founders to be hired: "+housing);
            var worker=scene.farm().getAllAssignedCitizen().iterator().next();
            var hoe=worker.getInventory().getStackInSlot(0).copy();
            worker.getInventory().setStackInSlot(0,ItemStack.EMPTY);
            noHousing(test,scene,"Old harvest evidence without a current hoe cannot support the earlier growth seat");
            worker.getInventory().setStackInSlot(0,hoe);
            cap(scene,ModBlocks.blockHutHome,0);noHousing(test,scene,"A user home cap remains authoritative");
            cap(scene,ModBlocks.blockHutHome,-1);
            var nativeHousing=scene.colony().getSettings().getSetting(BuildingTownHall.AUTO_HOUSING_MODE);
            nativeHousing.trigger();noHousing(test,scene,"Native automatic housing is disabled");nativeHousing.trigger();
            setting(test,scene.colony(),"strategy.mode","advisory");noHousing(test,scene,"Advisory mode cannot admit the new growth home");
            setting(test,scene.colony(),"strategy.mode","auto");
            test.assertTrue(goal(goals(test,scene.colony()),"housing")!=null,"Restored authority must recover the same bounded first home");
            hut(test,scene.colony(),ModBlocks.blockHutHome,scene.colony().getCenter().south(6),"fundamentals/residence",0);
            noHousing(test,scene,"One already registered growth home prevents another project");
            test.assertTrue(scene.colony().getCitizenManager().getCurrentCitizenCount()==4
                && scene.colony().getCitizenManager().getCitizens().stream().filter(citizen->citizen.getJob()==null).count()==2,
                "The policy must preserve the two existing idle adults and never grant a fifth citizen");
        });
    }

    @GameTest(template="colony", batch="readiness_early_guard", timeoutTicks=200)
    public static void firstGuardDoesNotWaitForForesterAndMineOnceFoodAndShelterWork(GameTestHelper test) {
        run(test,scene->{
            productiveFarm(test,scene);removeIndustry(scene);
            test.assertTrue(missingGuard(test,scene)==1,"A real Builder, current native food and native shelter can support one first guard service");
            var guard=goal(goals(test,scene.colony()),"defense_preparation");
            test.assertTrue((int)property(guard,"urgency")>90 && !((List<?>)property(guard,"choices")).isEmpty(),
                "The available first guard must precede an unfinished Hall in the generic runtime: "+guard);
        });
    }

    @GameTest(template="colony", batch="readiness_guard_current_food", timeoutTicks=200)
    public static void earlierGuardStillRequiresCurrentNativeFoodPrerequisites(GameTestHelper test) {
        run(test,scene->{
            productiveFarm(test,scene);
            test.assertTrue(missingGuard(test,scene)==1,"The positive control needs a ready native food service");
            var worker=scene.farm().getAllAssignedCitizen().iterator().next();
            var hoe=worker.getInventory().getStackInSlot(0).copy();worker.getInventory().setStackInSlot(0,ItemStack.EMPTY);
            test.assertTrue(missingGuard(test,scene)==0,"A historical harvest with the current native hoe missing must not declare the food service ready");
            worker.getInventory().setStackInSlot(0,hoe);
            test.assertTrue(missingGuard(test,scene)==1,"Restoring the real tool must restore the unchanged native food/guard observation");
        });
    }

    @GameTest(template="colony", batch="readiness_guard_native_shelter", timeoutTicks=200)
    public static void earlierGuardRequiresActualNativeHomeMembership(GameTestHelper test) {
        run(test,scene->{
            productiveFarm(test,scene);
            var rooms=scene.tavern().getModule(LivingBuildingModule.class);var person=rooms.getAssignedCitizen().getFirst();
            test.assertTrue(missingGuard(test,scene)==1 && rooms.removeCitizen(person),"Could not stage the one genuinely homeless founder");
            test.assertTrue(missingGuard(test,scene)==0,"Spare housing capacity without actual native home membership cannot complete shelter readiness");
            test.assertTrue(rooms.assignCitizen(person) && missingGuard(test,scene)==1,"Restored native membership must recover readiness");
        });
    }

    private static void removeIndustry(Scene scene) {
        for(var hut:scene.colony().getServerBuildingManager().getBuildings().values().stream()
            .filter(hut->hut.getBuildingType().getBuildingBlock()==ModBlocks.blockHutLumberjack
                || hut.getBuildingType().getBuildingBlock()==ModBlocks.blockHutMiner).toList()){
            var workers=hut.getModule(WorkerBuildingModule.class);
            for(var citizen:List.copyOf(workers.getAssignedCitizen()))workers.removeCitizen(citizen);
            scene.colony().getServerBuildingManager().removeBuilding(hut,Set.of());
        }
    }

    private static int missingGuard(GameTestHelper test,Scene scene)throws Exception {
        return (int)method(Class.forName("com.backwards.colonyautopilot.ThreatReadiness"),"missingGuardLabor",IColony.class,ServerLevel.class)
            .invoke(null,scene.colony(),test.getLevel());
    }

    private static Object goal(List<?> goals,String id) {
        return goals.stream().filter(goal->id.equals(property(goal,"id"))).findFirst()
            .orElseThrow(()->new IllegalStateException("Missing "+id+" observation: "+goals));
    }

    private static int urgency(List<?> goals,String id) {return (int)property(goal(goals,id),"urgency");}

    private static void noHousing(GameTestHelper test,Scene scene,String reason)throws Exception {
        var observed=goals(test,scene.colony());
        test.assertTrue(observed.stream().noneMatch(goal->"housing".equals(property(goal,"id"))
            && !((List<?>)property(goal,"choices")).isEmpty()),reason+": "+observed);
    }

    @SuppressWarnings({"rawtypes","unchecked"})
    private static void cap(Scene scene,Block block,int cap)throws Exception {
        var type=Class.forName("com.backwards.colonyautopilot.GrowthProfileSettings");
        var mode=Class.forName(type.getName()+"$Mode");var selection=Class.forName(type.getName()+"$Selection");
        var override=Class.forName(type.getName()+"$Override");var option=override.getDeclaredConstructor(int.class,int.class);option.setAccessible(true);
        var options=new java.util.LinkedHashMap<ResourceLocation,Object>();
        if(cap>=0)options.put(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block),option.newInstance(cap,-1));
        var constructor=selection.getDeclaredConstructor(mode,List.class,Map.class);constructor.setAccessible(true);
        var state=constructor.newInstance(Enum.valueOf((Class)mode,"CUSTOMIZE"),List.of(),options);
        method(type,"change",IColony.class,selection).invoke(null,scene.colony(),state);
    }
}
