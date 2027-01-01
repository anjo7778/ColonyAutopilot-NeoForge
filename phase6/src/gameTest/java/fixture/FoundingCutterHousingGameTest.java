// GPL-3.0. Native rolling housing authority coupled to the bounded survival cutter.
package fixture;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder("colonyautopilot_founding_cutter")
@PrefixGameTestTemplate(false)
public final class FoundingCutterHousingGameTest
{
    @GameTest(template="colony",batch="cutter_rolling_housing_authority",timeoutTicks=300)
    public static void secondHomePreparationAndExactNativeContinuationKeepSeparateAuthority(GameTestHelper test)
    {
        EarlyHousingGameTest.run(test, scene -> {
            RollingHousingGameTest.fiveEmployed(test, scene);
            RollingHousingGameTest.materialDebt(test, scene);
            for (var option : List.of("planning.hutProcurement", "strategy.allowSpending", "strategy.allowHousing", "strategy.allowUpgrades"))
            {
                EarlyHousingGameTest.setting(test, scene.colony(), option, "true");
            }
            EarlyHousingGameTest.setting(test, scene.colony(), "strategy.mode", "auto");
            var bill = List.of(FramedMaterialProbe.residenceMaterial().copyWithCount(3));
            var at = scene.colony().getCenter().south(10).east(6);
            test.assertTrue(!scope("basicProject", scene.colony(), at, 1, List.of()),
                "Five employed residents with full beds need a named native service or exact material debt before another home");
            test.assertTrue(scope("basicProject", scene.colony(), at, 1, bill),
                "The exact registered Carpenter/Stonemason alternative group may justify one next level-one home");

            // This is an authority reconstruction: the already registered hut and
            // native bill are staged observations. Paid station/cutting and walking
            // are exercised separately, with finite stock, by the cutter tests.
            var home = EarlyHousingGameTest.hut(test, scene.colony(), ModBlocks.blockHutHome, at, "fundamentals/residence", 0);
            var builder = (BuildingBuilder) scene.colony().getServerBuildingManager().getBuildings().values().stream()
                .filter(BuildingBuilder.class::isInstance).findFirst().orElseThrow();
            test.assertTrue(scope("preparationProject", scene.colony(), at, 1, bill)
                && !scope("basicProject", scene.colony(), at, 1, bill),
                "A registered unordered second home may prepare its current forecast, but has no active decorative-output authority");
            test.assertTrue(!(boolean) method("eligibleBuilderOrder", IColony.class, ServerLevel.class, BuildingBuilder.class)
                .invoke(null, scene.colony(), test.getLevel(), builder), "Preparation alone cannot manufacture a native Builder order");

            var order = WorkOrderBuilding.create(WorkOrderType.BUILD, home);
            scene.colony().getWorkManager().addWorkOrder(order, true);
            order.setClaimedBy(builder.getID()); builder.setWorkOrder(order);
            builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(bill.getFirst().copyWithCount(1), 3);
            test.assertTrue(scope("basicProject", scene.colony(), at, 1, bill)
                && !(boolean) method("preparationProject", IColony.class, Block.class, int.class, BlockPos.class, List.class)
                    .invoke(null, scene.colony(), ModBlocks.blockHutHome, 1, at, bill)
                && (boolean) method("eligibleBuilderOrder", IColony.class, ServerLevel.class, BuildingBuilder.class)
                    .invoke(null, scene.colony(), test.getLevel(), builder),
                "Only the exact claimed native level-one order may transition from preparation to active cutting");
            var available = scene.colony().getCitizenManager().createAndRegisterCivilianData();
            scene.colony().getCitizenManager().spawnOrCreateCivilian(available, test.getLevel(), List.of(at.south()), true);
            available.setSaturation(20);
            test.assertTrue(available.getJob() == null && available.getEntity().filter(entity -> entity.isAlive()).isPresent(),
                "The continuation control requires one real newly available native adult");
            test.assertTrue(scope("basicProject", scene.colony(), at, 1, bill)
                && (boolean) method("eligibleBuilderOrder", IColony.class, ServerLevel.class, BuildingBuilder.class)
                    .invoke(null, scene.colony(), test.getLevel(), builder),
                "A newly available adult must not strand this exact already ordered home while its named workshop is still missing: "
                    +authorityEvidence(scene.colony(),test.getLevel(),builder,at,bill));
            test.assertTrue(!scope("basicProject", scene.colony(), at.east(4), 1, bill)
                && !scope("basicProject", scene.colony(), at, 2, bill),
                "The continuation cannot authorize a third home or a higher housing tier");
            // Native Builder association is invalidated when a claimed order is
            // stolen. Check that denial after the positive continuation so this
            // negative control cannot masquerade as an idle-arrival regression.
            order.setClaimedBy(builder.getID().east());
            test.assertTrue(!(boolean) method("eligibleBuilderOrder", IColony.class, ServerLevel.class, BuildingBuilder.class)
                .invoke(null, scene.colony(), test.getLevel(), builder), "A different native claimant cannot borrow this Builder's bill");
            scene.colony().getWorkManager().removeWorkOrder(order); builder.setWorkOrder(null);
            test.assertTrue(!scope("preparationProject", scene.colony(), at, 1, bill)
                && !scope("basicProject", scene.colony(), at, 1, bill),
                "Once cancelled, a covered future workforce cannot reuse relaxed continuation as fresh preparation authority");
            test.assertTrue(countDecorative(scene.colony(), test.getLevel()) == 0,
                "Read-only scope and preparation observations cannot produce any decorative stock");
        });
    }

    private static boolean scope(String name, IColony colony, BlockPos at, int tier, List<ItemStack> bill) throws Exception
    {
        return (boolean) method(name, IColony.class, Block.class, int.class, BlockPos.class, List.class)
            .invoke(null, colony, ModBlocks.blockHutHome, tier, at, bill);
    }

    private static int countDecorative(IColony colony, ServerLevel level)
    {
        int total = 0;
        for (var building : colony.getServerBuildingManager().getBuildings().values())
        {
            if (level.getBlockEntity(building.getID()) instanceof com.minecolonies.core.tileentities.TileEntityRack rack)
            {
                for (int slot = 0; slot < rack.getInventory().getSlots(); slot++)
                {
                    var stack = rack.getInventory().getStackInSlot(slot);
                    if (stack.getItem() instanceof net.minecraft.world.item.BlockItem item
                        && item.getBlock() instanceof com.ldtteam.domumornamentum.block.IMateriallyTexturedBlock) { total += stack.getCount(); }
                }
            }
        }
        return total;
    }

    private static java.lang.reflect.Method method(String name, Class<?>... args) throws Exception
    {
        var result = Class.forName("com.backwards.colonyautopilot.FoundingArchitectCraft").getDeclaredMethod(name, args);
        result.setAccessible(true); return result;
    }

    private static String authorityEvidence(IColony colony,ServerLevel level,BuildingBuilder builder,BlockPos at,List<ItemStack> bill)throws Exception
    {
        var alternatives=(List<?>)method("materialWorkshopGroup",IColony.class,ServerLevel.class,List.class).invoke(null,colony,level,bill);
        var adaptive=Class.forName("com.backwards.colonyautopilot.AdaptiveDevelopment");
        var observe=adaptive.getDeclaredMethod("laborHousing",IColony.class,ServerLevel.class,BlockPos.class,List.class,boolean.class);
        observe.setAccessible(true);
        return "population="+colony.getCitizenManager().getCurrentCitizenCount()+" cap="+colony.getCitizenManager().maxCitizensFromResearch()
            +" alternatives="+alternatives+" labor="+observe.invoke(null,colony,level,at,alternatives,false)
            +" scope="+scope("basicProject",colony,at,1,bill)+" eligible="+method("eligibleBuilderOrder",IColony.class,ServerLevel.class,BuildingBuilder.class).invoke(null,colony,level,builder)
            +" order="+builder.getWorkOrder()+" claimed="+(builder.getWorkOrder()==null?null:builder.getWorkOrder().getClaimedBy())
            +" needs="+builder.getNeededResources().values().stream().map(line->line.getItemStack()+"*"+line.getAmount()).toList()
            +" people="+colony.getCitizenManager().getCitizens().stream().map(person->person.getId()+":"+person.getJob()+":"+person.getEntity().map(actor->actor.isAlive()+":"+(actor.level()==level)).orElse("absent")).toList();
    }
}
