// GPL-3.0. The fixture is loaded only by the disposable GameTest server.
package fixture;

import com.backwards.colonyautopilot.ColonyDashboard;
import com.backwards.colonyautopilot.ColonyJournal;
import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeAdaptivePlanningGameTests
{
    private static final String PACK = "Caledonia";

    @GameTest(template = "colony")
    public static void starterAxeDoesNotRequireABlacksmith(GameTestHelper test) throws Exception
    {
        var smith = Class.forName("com.backwards.colonyautopilot.ToolIncidents").getDeclaredMethod("smithTool", Tool.class);
        smith.setAccessible(true);
        var starter = new Tool(ModEquipmentTypes.axe.get(), 0, 1);
        var advanced = new Tool(ModEquipmentTypes.axe.get(), 2, 3);
        test.assertTrue(starter.matches(new ItemStack(Items.WOODEN_AXE)) && !(boolean)smith.invoke(null, starter),
            "A payable founding axe must not trigger a Blacksmith");
        test.assertTrue(advanced.matches(new ItemStack(Items.IRON_AXE)) && (boolean)smith.invoke(null, advanced),
            "The native higher-tier axe request should require a specialist");
        test.succeed();
    }

    @GameTest(template = "colony", batch = "native_adaptive_planning", timeoutTicks = 650)
    public static void liveFoodNeedReplacesLegacyGrowthGoals(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> liveFoodNeedReplacesLegacyGrowthGoals(test));
            return;
        }
        final var colony = newColony(test, UUID.fromString("666f9b43-261b-4629-9b1e-aea5ba62c6e2"));
        final var center = colony.getCenter();
        final var builder = hut(test, colony, ModBlocks.blockHutBuilder, center.east(3), "fundamentals/builder", 1);
        hut(test, colony, ModBlocks.blockHutHome, center.west(3), "fundamentals/residence", 5);
        staff(test, builder, citizen(test, colony, center.south()));
        final var hungryOne = citizen(test, colony, center.south(2));
        final var hungryTwo = citizen(test, colony, center.south(3));
        citizen(test, colony, center.south(4));
        setting(test, colony, "planning.earlyUniversity", "false");
        setting(test, colony, "growth.needsDriven", "true");
        setting(test, colony, "growth.endlessExpansion", "false");
        setting(test, colony, "growth.enabled", "true");
        await(test, 200, () -> GrowthDirector.planningStatus(colony).stream().anyMatch(line -> line.contains("no verified work is needed")), () -> {
            test.assertTrue(colony.getWorkManager().getWorkOrders().isEmpty(), "A quiet adaptive colony queued legacy growth or upgrades");
            hungryOne.setSaturation(2);
            hungryTwo.setSaturation(2);
            await(test, 200, () -> GrowthDirector.planningStatus(colony).stream().anyMatch(line -> line.contains("Restore local food supply")), () -> {
                test.assertTrue(colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(hut ->
                  hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutUniversity), "A food goal caused an unrelated University placement");
                hungryOne.setSaturation(ICitizenData.MAX_SATURATION);
                hungryTwo.setSaturation(ICitizenData.MAX_SATURATION);
                await(test, 200, () -> GrowthDirector.planningStatus(colony).stream().noneMatch(line -> line.contains("Restore local food supply")),
                  () -> finish(test, colony), colony, "The food goal survived a verified change in need");
            }, colony, "The live colony's two hungry citizens did not create a food goal");
        }, colony, "The ready colony did not reach a quiet needs-driven observation");
    }

    @GameTest(template = "colony", batch = "native_founding_development")
    public static void workingBuilderCreatesResearchAndConstructionSupplyGoals(GameTestHelper test) throws Exception
    {
        var colony = newColony(test, UUID.fromString("9a618bc1-bc16-4883-9ca8-d30fd71bb269"));
        try
        {
            var center = colony.getCenter();
            var builder = (com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)
                hut(test, colony, ModBlocks.blockHutBuilder, center.east(3), "fundamentals/builder", 1);
            staff(test, builder, citizen(test, colony, center.south()));
            citizen(test, colony, center.south(2));
            setting(test, colony, "planning.earlyUniversity", "true");
            setting(test, colony, "research.autoResearch", "true");
            var order = com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.UPGRADE,builder);
            colony.getWorkManager().addWorkOrder(order,true);
            order.setClaimedBy(builder.getID());
            builder.setWorkOrder(order);
            var bill=builder.getModule(com.minecolonies.core.colony.buildings.modules.BuildingModules.BUILDING_RESOURCES);
            bill.addNeededResource(new ItemStack(Items.OAK_LOG),12);
            bill.addNeededResource(new ItemStack(Items.COBBLESTONE),20);
            var observe = Class.forName("com.backwards.colonyautopilot.AdaptiveDevelopment").getDeclaredMethod("observe",
                IColony.class,net.minecraft.server.level.ServerLevel.class,Class.forName("com.backwards.colonyautopilot.ColonyEconomy"));
            observe.setAccessible(true);
            String goals=observe.invoke(null,colony,test.getLevel(),null).toString();
            test.assertTrue(goals.contains("Establish research") && goals.contains("Establish a timber supply") && goals.contains("Establish a stone supply"),
                "Fundamental research and observed material shortages need actionable targets: "+goals);
            setting(test,colony,"planning.earlyUniversity","false");
            test.assertTrue(!observe.invoke(null,colony,test.getLevel(),null).toString().contains("Establish research"),
                "Disabling early University must remove its founding objective");
            test.succeed();
        }
        finally { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,test.getLevel()); }
    }

    @GameTest(template = "colony", batch = "native_tool_incident", timeoutTicks = 400)
    public static void usableToolClearsTheNativeWorkerIncident(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> usableToolClearsTheNativeWorkerIncident(test));
            return;
        }
        final var colony = newColony(test, UUID.fromString("acf62616-8bb0-46bd-aee6-f1c4eeff8b89"));
        final var center = colony.getCenter();
        final var hut = hut(test, colony, ModBlocks.blockHutBuilder, center.east(3), "fundamentals/builder", 1);
        final var worker = citizen(test, colony, center.south());
        staff(test, hut, worker);
        final var request = new Tool(ModEquipmentTypes.axe.get(), 0, hut.getMaxEquipmentLevel());
        final var usable = new ItemStack(Items.WOODEN_AXE);
        final var worn = usable.copy();
        worn.setDamageValue(worn.getMaxDamage() - 2);
        test.assertTrue(request.matches(usable) && !request.matches(new ItemStack(Items.STONE_PICKAXE)), "Fixture did not use the native equipment matcher");
        final var spareRequest = hut.createRequest(worker, request, true);
        test.assertTrue(spareRequest != null && worker.getJob().getAsyncRequests().contains(spareRequest), "The native spare tool request was not registered");
        test.runAfterDelay(4, () -> {
            assertToolStatus(test, colony, "missing usable", false);
            colony.getRequestManager().updateRequestState(spareRequest, RequestState.CANCELLED);
            final var token = hut.createRequest(worker, request, false);
            test.assertTrue(token != null, "The blocking native Builder request was not registered");
            await(test, 6, () -> has(construction(colony), "missing usable"), () -> {
                assertToolStatus(test, colony, "missing usable", true);
                assertToolStatus(test, colony, "replacement risk", false);
                worker.getInventory().setStackInSlot(0, new ItemStack(Items.STONE_PICKAXE));
                test.runAfterDelay(3, () -> {
                    assertToolStatus(test, colony, "missing usable", true);
                    worker.getInventory().setStackInSlot(0, worn);
                    await(test, 6, () -> has(construction(colony), "equipment recovered"), () -> {
                        assertToolStatus(test, colony, "missing usable", false);
                        assertToolStatus(test, colony, "replacement risk", true);
                        test.assertTrue(has(ColonyJournal.history(colony), "equipment recovered"), "The resolved incident did not move to colony history");
                        test.assertTrue(colony.getRequestManager().getRequestForToken(token) != null && worn.getDamageValue() == worn.getMaxDamage() - 2,
                          "Observation altered the native request or consumed the axe");
                        worker.getInventory().setStackInSlot(1, usable);
                        await(test, 6, () -> !has(construction(colony), "replacement risk"), () -> {
                            assertToolStatus(test, colony, "replacement risk", false);
                            assertToolStatus(test, colony, "missing usable", false);
                            assertToolStatus(test, colony, "equipment recovered", true);
                            finish(test, colony);
                        }, colony, "A healthy carried spare did not clear replacement risk within six ticks");
                    }, colony, "A compatible but worn axe did not clear the blocker within six ticks");
                });
            }, colony, "The native tool request did not become visible within six ticks");
        });
    }

    @GameTest(template = "colony", batch = "native_food_commissioning", timeoutTicks = 1000)
    public static void adaptiveFoodGoalExplainsVacancyFieldEquipmentAndOperatingState(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> adaptiveFoodGoalExplainsVacancyFieldEquipmentAndOperatingState(test));
            return;
        }
        final var colony = newColony(test, UUID.fromString("2c3edf9f-09bf-47fd-a9f0-9baec9cac36b"));
        setting(test, colony, "growth.farmFields", "false");
        final var center = colony.getCenter();
        final var builder = hut(test, colony, ModBlocks.blockHutBuilder, center.east(3), "fundamentals/builder", 1);
        staff(test, builder, citizen(test, colony, center.south()));
        final var farm = hut(test, colony, ModBlocks.blockHutFarmer, center.west(4), "agriculture/horticulture/farmer", 1);
        farm.getModule(WorkerBuildingModule.class).setHiringMode(HiringMode.MANUAL);
        final var worker = citizen(test, colony, center.south(2));
        citizen(test, colony, center.south(3)).setSaturation(2);
        citizen(test, colony, center.south(4)).setSaturation(2);
        setting(test, colony, "growth.needsDriven", "true");
        setting(test, colony, "growth.enabled", "true");
        await(test, 180, () -> has(GrowthDirector.planningStatus(colony), "needs an assigned Farmer"), () -> {
            staff(test, farm, worker);
            await(test, 180, () -> has(GrowthDirector.planningStatus(colony), "needs a loaded, configured native field"), () -> {
                final var level = test.getLevel();
                final var claims = IColonyManager.getInstance();
                final BlockPos plot = List.of(center.offset(-6, 0, 4), center.offset(-6, 0, -4),
                    center.offset(5, 0, 4), center.offset(5, 0, -4)).stream()
                  .filter(pos -> BlockPos.betweenClosedStream(pos.offset(-1, 0, -1), pos.offset(1, 0, 1))
                    .allMatch(cell -> level.isLoaded(cell) && claims.getColonyByPosFromWorld(level, cell) == colony)).findFirst()
                  .orElseThrow(() -> new IllegalStateException("No loaded owned plot for the fixture field"));
                final var hut = farm.getID();
                final var low = new BlockPos(Math.min(hut.getX(), plot.getX()) - 1, plot.getY() - 1, Math.min(hut.getZ(), plot.getZ()) - 1);
                final var high = new BlockPos(Math.max(hut.getX(), plot.getX()) + 1, plot.getY() - 1, Math.max(hut.getZ(), plot.getZ()) + 1);
                for (final var pos : BlockPos.betweenClosed(low, high))
                {
                    level.setBlockAndUpdate(pos, Blocks.DIRT.defaultBlockState());
                }
                final var field = NativeFarmTeamGameTests.field(test, colony, plot);
                try{
                    var eligible=Class.forName("com.backwards.colonyautopilot.FoundingFood").getDeclaredMethod("canTendFoundingPlot",net.minecraft.server.level.ServerLevel.class,com.minecolonies.api.colony.ICitizenData.class);
                    eligible.setAccessible(true);
                    test.assertTrue((boolean)eligible.invoke(null,level,worker),"A staffed Farmer lacking a native field can tend founding crops");
                    test.assertTrue(farm.getModule(BuildingExtensionsModule.class).assignExtension(field), "Could not commission a registered native field");
                    test.assertTrue(!(boolean)eligible.invoke(null,level,worker),"Farmer must return to the native field once it is assigned");
                }catch(ReflectiveOperationException e){throw new IllegalStateException("Farmer handoff",e);}
                await(test, 180, () -> has(GrowthDirector.planningStatus(colony), "needs a compatible hoe"), () -> {
                    worker.getInventory().setStackInSlot(0, new ItemStack(Items.WOODEN_HOE));
                    await(test, 180, () -> has(GrowthDirector.planningStatus(colony), "has basic operating requirements"), () -> {
                        test.assertTrue(!has(GrowthDirector.planningStatus(colony), "needs a compatible hoe")
                          && !has(GrowthDirector.planningStatus(colony), "has recorded native output"), "The unproductive Farm was declared to have delivered output");
                        finish(test, colony);
                    }, colony, "Loaded staffed Farm with a field and hoe did not reach operating status");
                }, colony, "The owned native field did not expose the missing operating tool");
            }, colony, "The employed Farmer did not expose the absent field");
        }, colony, "The vacant Farm did not expose its staffing dependency");
    }

    private static void assertToolStatus(final GameTestHelper test, final IColony colony, final String state, final boolean expected)
    {
        final var ledger = construction(colony);
        final var planning = GrowthDirector.planningStatus(colony);
        test.assertTrue(has(ledger, state) == expected && has(planning, state) == expected,
          "Expected tool state " + state + "=" + expected + " in planner and Ledger · planner " + planning + " · Ledger " + ledger);
    }

    private static boolean has(final List<String> lines, final String state)
    {
        return lines.stream().anyMatch(line -> line.contains(state));
    }

    private static List<String> construction(final IColony colony)
    {
        return ColonyDashboard.capture(colony).sections().stream().filter(section -> section.title().equals("Construction"))
          .flatMap(section -> section.lines().stream()).toList();
    }

    private static void await(final GameTestHelper test, final int left, final java.util.function.BooleanSupplier condition,
      final Runnable next, final IColony colony, final String failure)
    {
        if (condition.getAsBoolean()) { next.run(); }
        else if (left > 0) { test.runAfterDelay(1, () -> await(test, left - 1, condition, next, colony, failure)); }
        else
        {
            final String details = String.join(" | ", GrowthDirector.planningStatus(colony));
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, test.getLevel());
            test.fail(failure + " · " + details);
        }
    }

    private static IColony newColony(final GameTestHelper test, final UUID ownerId)
    {
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(7, 2, 6));
        final var owner = FakePlayerFactory.get(level, new GameProfile(ownerId, "A1Fixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = IColonyManager.getInstance().createColony(level, center, owner, "Disposable A1 test", PACK);
        test.assertTrue(colony != null, "Could not create a disposable colony");
        setting(test, colony, "growth.enabled", "false");
        setting(test, colony, "growth.buildPaths", "false");
        setting(test, colony, "strategy.enabled", "false");
        setting(test, colony, "providence.enabled", "false");
        setting(test, colony, "autoupgrade.enabled", "false");
        setting(test, colony, "tweaks.villageGolem", "false");
        hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 1);
        final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
        if (moveIn.getValue()) { moveIn.trigger(); }
        colony.getPackageManager().getCloseSubscribers().add(owner);
        return colony;
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos at,
      final String path, final int builtLevel)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(at.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(at, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(at);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path + builtLevel + ".blueprint");
        tile.setSchematicCorners(at.offset(-1, -1, -1), at.offset(1, 2, 1));
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Could not register fixture hut " + path);
        building.setBuildingLevel(builtLevel);
        building.onUpgradeComplete(null, builtLevel);
        return building;
    }

    private static ICitizenData citizen(final GameTestHelper test, final IColony colony, final BlockPos at)
    {
        test.getLevel().setBlockAndUpdate(at.below(), Blocks.STONE.defaultBlockState());
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, test.getLevel(), List.of(at), true);
        final var entity = citizen.getEntity().orElseThrow();
        entity.setNoAi(true);
        citizen.setSaturation(ICitizenData.MAX_SATURATION);
        citizen.setJustAte(true);
        return citizen;
    }

    private static void staff(final GameTestHelper test, final IBuilding building, final ICitizenData citizen)
    {
        final var module = building.getModule(WorkerBuildingModule.class);
        module.setHiringMode(HiringMode.MANUAL);
        test.assertTrue(module.assignCitizen(citizen), "The real worker could not join the native workplace");
    }

    private static void finish(final GameTestHelper test, final IColony colony)
    {
        IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, test.getLevel());
        test.succeed();
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String path, final String value)
    {
        final String error = ColonySettings.set(colony, ColonySettings.key(path), value, "GameTest", false);
        test.assertTrue(error == null, "Could not set " + path + " · " + error);
    }
}
