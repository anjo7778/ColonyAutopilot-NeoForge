// GPL-3.0. This mod is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.backwards.colonyautopilot.NativeStoneSmelteryTeams;
import com.backwards.colonyautopilot.NativeHandcraftTeams;
import com.backwards.colonyautopilot.StoneSmelteryTeamStaffing;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.crafting.RecipeStorage;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.constant.StatisticsConstants;
import com.minecolonies.core.colony.buildings.modules.CraftingWorkerBuildingModule;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBaker;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBlacksmith;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFletcher;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMechanic;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingStonemason;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingStoneSmeltery;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import com.minecolonies.core.colony.jobs.JobSawmill;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeWorkshopTeamsGameTests
{
    private static final String PACK = "Caledonia";

    private record Workshop(IBuilding hut, BlockPos rackPos, IItemHandler rack, AbstractJobCrafter<?, ?> worker) {}

    @GameTest(template = "colony", batch = "a3_workplace_commissioning", timeoutTicks = 400)
    public static void workplaceCommissioningRequiresOutputAfterNativeRepair(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> workplaceCommissioningRequiresOutputAfterNativeRepair(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(4, 1, 4));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("7f438234-7f1c-43ce-9194-78aca45d4ea9"), "CommissionTest"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable workshop commissioning", PACK);
        test.assertTrue(colony != null, "Could not initialize the commissioning colony");
        boolean pending = false;
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "production.workplaceCommissioning", "true");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            unlockSawmill(colony);
            final var mill = mill(test, colony, center.east(5), center.south());
            final var order = WorkOrderBuilding.create(WorkOrderType.REPAIR, mill.hut());
            test.assertTrue(order != null, "Could not create a native repair order for the Sawmill");
            order.setID(101);
            final var event = new BuildingConstructionModEvent(mill.hut(), order);
            final var stats = mill.hut().getModule(BuildingStatisticsModule.class);
            final String counter = StatisticsConstants.ITEMS_CRAFTED_DETAIL + ";minecraft:oak_slab";
            stats.incrementBy(counter, 6);
            IMinecoloniesAPI.getInstance().getEventBus().post(event);
            final var initial = GrowthDirector.planningStatus(colony);
            test.assertTrue(initial.stream().anyMatch(line -> line.contains("awaiting observed output"))
              && initial.stream().anyMatch(line -> line.contains("0 with verified new output")),
              "Old workshop statistics counted as commissioning output or the real recipe was held: " + initial);
            stats.incrementBy(counter, 6);
            IMinecoloniesAPI.getInstance().getEventBus().post(event);
            test.runAfterDelay(105, () -> {
                try
                {
                    final var updated = GrowthDirector.planningStatus(colony);
                    test.assertTrue(updated.stream().anyMatch(line -> line.contains("1 with verified new output"))
                      && updated.stream().anyMatch(line -> line.contains("Warehouse delivery access unverified")),
                      "New output was lost on event replay or delivery was verified without a warehouse: " + updated);
                    test.succeed();
                }
                finally { manager.deleteColonyByWorld(colony.getID(), false, level); }
            });
            pending = true;
        }
        finally
        {
            if (!pending) { manager.deleteColonyByWorld(colony.getID(), false, level); }
        }
    }

    @GameTest(template = "colony", batch = "a1_specialist_production", timeoutTicks = 450)
    public static void verifiesRealSpecialistReadinessAndRecordedStyle(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null || StructurePacks.getStructurePack("Shire") == null)
        {
            test.runAfterDelay(10, () -> verifiesRealSpecialistReadinessAndRecordedStyle(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(4, 1, 4));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("dd0f9edb-ce24-4d43-a50d-6aa982cf679e"), "SpecialistTest"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable specialist readiness", PACK);
        test.assertTrue(colony != null, "Could not initialize a disposable colony for specialist production");
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final var output = new ItemStack(Items.OAK_SLAB);
            final var checker = new RecipeCheck();
            final var emptyMill = hut(test, colony, ModBlocks.blockHutSawmill, center.west(2), "craftsmanship/carpentry/sawmill");
            verifyHold(test, checker, colony, output, "BLOCKED_BY_PROGRESSION", "research-locked");
            unlockSawmill(colony);
            verifyHold(test, checker, colony, output, "BLOCKED_BY_PROGRESSION", "has no worker assigned");
            final var mill = mill(test, colony, center.east(5), center.south());
            final var worker = mill.hut().getModule(CraftingWorkerBuildingModule.class).getAssignedCitizen().iterator().next();
            final var active = checker.query(colony, output);
            test.assertTrue(active.options().size() > 0, "A loaded compatible Sawmill could not offer its real Oak Slab recipe: " + active);

            colony.setStructurePack("Shire");
            test.assertTrue(checker.query(colony, output).options().size() > 0 && PACK.equals(mill.hut().getStructurePack()),
              "A working off-default Sawmill lost its production capability or original style");
            worker.setPaused(true);
            verifyHold(test, checker, colony, output, "BLOCKED_BY_PROGRESSION", "paused workers");
            worker.setPaused(false);

            final var request = new Tool(ModEquipmentTypes.axe.get(), 0, 99);
            final var asynchronous = mill.hut().createRequest(worker, request, true);
            test.assertTrue(asynchronous != null && worker.getJob().getAsyncRequests().contains(asynchronous)
              && !checker.query(colony, output).options().isEmpty(), "A nonblocking native spare-tool request stopped a workable recipe");
            colony.getRequestManager().updateRequestState(asynchronous, RequestState.CANCELLED);
            final var token = mill.hut().createRequest(worker, request, false);
            test.assertTrue(token != null, "Could not stage a native axe request for the real sawyer");
            verifyHold(test, checker, colony, output, "BLOCKED_BY_PROGRESSION", "needs a usable Axe");
            worker.getInventory().setStackInSlot(0, new ItemStack(Items.STONE_PICKAXE));
            verifyHold(test, checker, colony, output, "BLOCKED_BY_PROGRESSION", "needs a usable Axe");
            worker.getInventory().setStackInSlot(0, new ItemStack(Items.STONE_AXE));
            test.assertTrue(!checker.query(colony, output).options().isEmpty(), "A compatible axe did not restore the specialist route");

            final var pack = Class.forName("com.minecolonies.core.colony.buildings.AbstractSchematicProvider").getDeclaredField("structurePack");
            pack.setAccessible(true);
            pack.set(mill.hut(), "Fixture Missing Original Workshop Pack");
            try
            {
                final var result = checker.query(colony, output);
                test.assertTrue(result.options().isEmpty() && result.reason().contains("Fixture Missing Original Workshop Pack")
                  && result.reason().contains("has no worker assigned"), "The missing original style or an alternative vacancy was hidden: " + result);
            }
            finally { pack.set(mill.hut(), PACK); }
            test.assertTrue(!checker.query(colony, output).options().isEmpty() && emptyMill.getAllAssignedCitizen().isEmpty(),
              "Restoring the recorded pack failed to reuse the existing suitable specialist");
            final var unrelated = checker.query(colony, new ItemStack(Items.BEDROCK));
            test.assertTrue(unrelated.options().isEmpty() && unrelated.state().equals("UNKNOWN") && !unrelated.reason().contains("Sawmill"),
              "An unrelated registered role was treated as a verified producer: " + unrelated);
            test.assertTrue(mill.rack().getStackInSlot(0).isEmpty() && colony.getWorkManager().getWorkOrders().isEmpty(),
              "Specialist assessment created materials or filed a work order");
            test.succeed();
        }
        catch (final ReflectiveOperationException exception)
        {
            throw new IllegalStateException("Could not verify specialist readiness on the pinned native server", exception);
        }
        finally { manager.deleteColonyByWorld(colony.getID(), false, level); }
    }

    private static void verifyHold(final GameTestHelper test, final RecipeCheck checker, final IColony colony, final ItemStack output,
      final String state, final String detail) throws ReflectiveOperationException
    {
        final var candidate = checker.query(colony, output);
        test.assertTrue(candidate.options().isEmpty() && state.equals(candidate.state()) && candidate.reason().contains(detail),
          "Expected the verified specialist hold " + detail + " · got " + candidate);
    }

    private static final class RecipeCheck
    {
        private final Object recipes;
        private final java.lang.reflect.Method query;

        RecipeCheck() throws ReflectiveOperationException
        {
            final var type = Class.forName("com.backwards.colonyautopilot.ProductionRecipes");
            final var constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            recipes = constructor.newInstance();
            query = type.getDeclaredMethod("options", IColony.class, ItemStack.class, java.util.function.ToIntFunction.class);
            query.setAccessible(true);
        }

        Reading query(final IColony colony, final ItemStack output) throws ReflectiveOperationException
        {
            final var result = query.invoke(recipes, colony, output, (java.util.function.ToIntFunction<ItemStack>) ignored -> 0);
            final var type = result.getClass();
            final var options = type.getDeclaredMethod("options");
            final var reason = type.getDeclaredMethod("reason");
            final var state = type.getDeclaredMethod("fallback");
            options.setAccessible(true);
            reason.setAccessible(true);
            state.setAccessible(true);
            return new Reading((List<?>) options.invoke(result), (String) reason.invoke(result), state.invoke(result).toString());
        }
    }

    private record Reading(List<?> options, String reason, String state) {}

    @GameTest(template = "colony", batch = "colony_native_workshop_teams", timeoutTicks = 400)
    public static void balancesDistinctNativeRequestsAndKeepsNativeFallback(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> balancesDistinctNativeRequestsAndKeepsNativeFallback(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("d0f66c60-233a-48f5-ba73-898b8473ed54"), "CraftTeamFixture"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final IColony colony = manager.createColony(level, center, player, "Headless Workshop Teams", PACK);
        try
        {
            test.assertTrue(colony != null, "Could not initialize a real workshop colony");
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.workshops", "true");
            setting(test, colony, "cooperation.serverTickLimitMs", "200");
            final var requester = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            unlockSawmill(colony);
            final var near = mill(test, colony, center.east(6), center.south());
            final var farther = mill(test, colony, center.east(9), center.south(2));
            test.assertTrue(farther.rack().insertItem(0, new ItemStack(Items.OAK_PLANKS, 3), false).isEmpty(),
              "Could not stock the farther standalone Sawmill rack");
            review(colony);
            final var status = com.backwards.colonyautopilot.GrowthDirector.planningStatus(colony);
            test.assertTrue(status.stream().anyMatch(line -> line.contains("2 staffed Sawmills")), "No eligible workshop cohort: " + status);
            final IToken<?> shortage = request(requester);
            final var stockedLeaf = assigned(test, colony, shortage);
            test.assertTrue(stockedLeaf.getRequester().getLocation().getInDimensionLocation().equals(farther.hut().getID()),
              "The stocked Sawmill did not take the request while the nearer empty Sawmill had no work");
            colony.getRequestManager().updateRequestState(shortage, RequestState.CANCELLED);
            test.assertTrue(!owns(farther.worker(), stockedLeaf.getId()), "Cancelled material test still occupied the stocked Sawmill");
            test.assertTrue(near.rack().insertItem(0, new ItemStack(Items.OAK_PLANKS, 3), false).isEmpty(),
              "Could not stock the nearer standalone Sawmill rack");
            final IToken<?> first = request(requester);
            final var nearLeaf = assigned(test, colony, first);
            test.assertTrue(nearLeaf.getRequester().getLocation().getInDimensionLocation().equals(near.hut().getID()),
              "The nearer unoccupied stocked Sawmill did not take the first native request");
            final IToken<?> second = request(requester);
            final var farLeaf = assigned(test, colony, second);
            test.assertTrue(farLeaf.getRequester().getLocation().getInDimensionLocation().equals(farther.hut().getID()),
              "A new crafting request did not use the second workshop's independent stock and queue");
            test.assertTrue(owns(near.worker(), nearLeaf.getId()) && !owns(near.worker(), farLeaf.getId())
              && owns(farther.worker(), farLeaf.getId()) && !owns(farther.worker(), nearLeaf.getId()), "One native crafting child had duplicate owners");
            test.assertTrue(near.rack().getStackInSlot(0).getCount() == 3 && farther.rack().getStackInSlot(0).getCount() == 3,
              "Routing changed physical crafting stock");

            colony.getRequestManager().updateRequestState(second, RequestState.CANCELLED);
            test.assertTrue(!owns(farther.worker(), farLeaf.getId()), "Native cancellation retained the old workshop's crafting task");
            farther.hut().addContainerPosition(near.rackPos());
            review(colony);
            final var shared = assigned(test, colony, request(requester));
            test.assertTrue(shared.getRequester().getLocation().getInDimensionLocation().equals(near.hut().getID()),
              "Shared rack registration should have kept native distance-based routing");
            farther.hut().removeContainerPosition(near.rackPos());
            review(colony);
            setting(test, colony, "cooperation.workshops", "false");
            final var fallback = assigned(test, colony, request(requester));
            test.assertTrue(fallback.getRequester().getLocation().getInDimensionLocation().equals(near.hut().getID()),
              "Disabling workshop cooperation did not restore native distance-based routing");
            test.succeed();
        }
        finally
        {
            if (colony != null)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    @GameTest(template = "colony", batch = "colony_native_stonemason_teams", timeoutTicks = 400)
    public static void stonemasonWorkshopRoutingUsesItsOwnNativeStockAndReservations(final GameTestHelper test)
    {
        verifyWorkshop(test, "Stonemasons", "stonecake", ModBlocks.blockHutStonemason, "craftsmanship/masonry/stonemason",
          BuildingStonemason.CraftingModule.class, Items.STONE_BRICK_SLAB, 6, List.of(new ItemStack(Items.STONE_BRICKS, 3)));
    }

    @GameTest(template = "colony", batch = "colony_native_blacksmith_teams", timeoutTicks = 400)
    public static void blacksmithWorkshopRoutesARequestForRealEquipment(final GameTestHelper test)
    {
        verifyWorkshop(test, "Blacksmiths", "hittingiron", ModBlocks.blockHutBlacksmith, "craftsmanship/metallurgy/blacksmith",
          BuildingBlacksmith.CraftingModule.class, Items.IRON_SWORD, 1, List.of(new ItemStack(Items.IRON_INGOT, 2), new ItemStack(Items.STICK)));
    }

    @GameTest(template = "colony", batch = "colony_native_fletcher_teams", timeoutTicks = 400)
    public static void fletcherWorkshopRoutesARecipeWithThreeIngredients(final GameTestHelper test)
    {
        verifyWorkshop(test, "Fletchers", "stringwork", ModBlocks.blockHutFletcher, "craftsmanship/carpentry/fletcher",
          BuildingFletcher.CraftingModule.class, Items.ARROW, 4,
          List.of(new ItemStack(Items.FLINT), new ItemStack(Items.STICK), new ItemStack(Items.FEATHER)));
    }

    @GameTest(template = "colony", batch = "colony_native_baker_teams", timeoutTicks = 400)
    public static void bakerWorkshopRoutesCompatibleHandcrafts(final GameTestHelper test)
    {
        verifyWorkshop(test, "Bakers", null, ModBlocks.blockHutBaker, "craftsmanship/luxury/baker",
          BuildingBaker.CraftingModule.class, BuiltInRegistries.ITEM.get(ResourceLocation.parse("minecolonies:bread_dough")), 1,
          List.of(new ItemStack(Items.WHEAT, 3)));
    }

    @GameTest(template = "colony", batch = "colony_native_mechanic_teams", timeoutTicks = 400)
    public static void mechanicWorkshopRoutesCompatibleComponents(final GameTestHelper test)
    {
        verifyWorkshop(test, "Mechanics", "whatyaneed", ModBlocks.blockHutMechanic, "craftsmanship/metallurgy/mechanic",
          BuildingMechanic.CraftingModule.class, Items.MINECART, 1, List.of(new ItemStack(Items.IRON_INGOT, 5)));
    }

    @GameTest(template = "colony", batch = "colony_native_stone_smeltery_teams", timeoutTicks = 400)
    public static void stoneSmelteryPrefersDistinctFuelledFurnaces(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> stoneSmelteryPrefersDistinctFuelledFurnaces(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("05668891-619f-490a-9c02-4139d2cdf9d5"), "FurnaceTeamFixture"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final IColony colony = manager.createColony(level, center, player, "Headless Stone Smelteries", PACK);
        test.assertTrue(colony != null, "Could not initialize a real smelting colony");
        try
        {
            enableWorkshopTeams(test, colony);
            final var requester = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final Block marker = ModBlocks.blockHutStoneSmeltery;
            unlock(colony, "theflintstones", marker);
            final String design = "craftsmanship/masonry/stonesmeltery";
            final var recipe = BuildingStoneSmeltery.SmeltingModule.class;
            final var product = new ItemStack(Items.SMOOTH_STONE);
            final var input = List.of(new ItemStack(Items.STONE));
            final var near = workshop(test, colony, center.east(6), center.south(), marker, design, recipe, product, input, Blocks.FURNACE);
            final var far = workshop(test, colony, center.east(9), center.south(2), marker, design, recipe, product, input, Blocks.FURNACE);
            final BlockPos shared = furnace(test, far);
            furnace(test, near);
            test.assertTrue(far.rack().insertItem(1, new ItemStack(Items.COAL), false).isEmpty(), "Could not stock required native fuel");
            review(colony);
            final var first = requester.createRequest(new Stack(product.copy(), 1, 1), false);
            final var leaf = assigned(test, colony, first);
            test.assertTrue(owns(far.worker(), leaf.getId()) && !owns(near.worker(), leaf.getId()),
              "The independent stone smeltery with its own fuel should receive the native request");
            colony.getRequestManager().updateRequestState(first, RequestState.CANCELLED);

            near.hut().getModule(BuildingModules.FURNACE).onBlockPlacedInBuilding(Blocks.FURNACE.defaultBlockState(), shared, level);
            review(colony);
            final var fallback = assigned(test, colony, requester.createRequest(new Stack(product.copy(), 1, 1), false));
            test.assertTrue(owns(near.worker(), fallback.getId()) && !owns(far.worker(), fallback.getId()),
              "A furnace registered to both workshops should restore native routing");
            test.assertTrue(far.rack().getStackInSlot(1).getCount() == 1, "Scoring consumed real furnace fuel");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    @GameTest(template = "colony", batch = "a3_shared_stone_smeltery", timeoutTicks = 400)
    public static void sameHutStoneSmeltersOwnDistinctNativeRequestsAndFurnaces(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> sameHutStoneSmeltersOwnDistinctNativeRequestsAndFurnaces(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("8e581cb7-30ea-436a-82a2-39c5cddc2ae7"), "SameHutStoneFixture"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, player, "Disposable Stone Smeltery crew", PACK);
        test.assertTrue(colony != null, "Could not create a disposable native colony for the Stone Smeltery team");
        try
        {
            enableWorkshopTeams(test, colony);
            final var requester = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final Block marker = ModBlocks.blockHutStoneSmeltery;
            unlock(colony, "theflintstones", marker);
            final var product = new ItemStack(Items.SMOOTH_STONE);
            final BlockPos position = center.east(5);
            final var primary = workshop(test, colony, position, center.south(), marker, "craftsmanship/masonry/stonesmeltery",
              BuildingStoneSmeltery.SmeltingModule.class, product, List.of(new ItemStack(Items.STONE)), Blocks.FURNACE);
            final var hut = (BuildingStoneSmeltery) primary.hut();
            final var workers = hut.getModule(BuildingModules.STONESMELTER_WORK);
            final var furnaceModule = hut.getModule(BuildingModules.FURNACE);
            final BlockPos first = furnace(test, primary);
            final BlockPos second = position.east();
            final BlockPos third = position.west();
            hut.setBuildingLevel(3);
            test.assertTrue(workers.getModuleMax() == 1, "An ordinary Stone Smeltery received additional staffing");
            setting(test, colony, "cooperation.sameHutStoneSmelteryTeams", "true");
            test.assertTrue(workers.getModuleMax() == 1, "One verified furnace admitted an additional native worker");
            registerFurnace(test, furnaceModule, second);
            test.assertTrue(workers.getModuleMax() == 2, "Level three with two owned furnaces should admit two native smelters");
            registerFurnace(test, furnaceModule, third);
            hut.setBuildingLevel(5);
            test.assertTrue(workers.getModuleMax() == 3, "Level five should allow three workers with three independently owned furnaces");
            setting(test, colony, "cooperation.stoneSmelteryTeamLevel5", "2");
            test.assertTrue(workers.getModuleMax() == 2, "A lowered staffing setting did not protect the capacity");
            hut.setBuildingLevel(3);
            furnaceModule.removeFromFurnaces(third);
            test.assertTrue(StoneSmelteryTeamStaffing.optionalHire(workers), "Native blind extra hiring would circumvent the assigned furnace roster");

            final var helper = stageSmelter(test, colony, workers, center.south(2));
            final var primaryCitizen = workers.getFirstCitizen();
            final List<BlockPos> primaryFurnaces = NativeStoneSmelteryTeams.furnaces(hut, primaryCitizen, furnaceModule.getFurnaces());
            final List<BlockPos> helperFurnaces = NativeStoneSmelteryTeams.furnaces(hut, helper, furnaceModule.getFurnaces());
            test.assertTrue(primaryFurnaces.size() == 1 && helperFurnaces.size() == 1
              && !primaryFurnaces.equals(helperFurnaces) && List.of(first, second).containsAll(primaryFurnaces)
              && List.of(first, second).containsAll(helperFurnaces), "The two workers could see a shared native furnace");

            primaryCitizen.getInventory().setStackInSlot(0, new ItemStack(Items.STONE));
            primaryCitizen.getInventory().setStackInSlot(1, new ItemStack(Items.COAL));
            helper.getInventory().setStackInSlot(0, new ItemStack(Items.STONE));
            helper.getInventory().setStackInSlot(1, new ItemStack(Items.COAL));
            final var firstRoot = requester.createRequest(new Stack(product.copy(), 1, 1), false);
            final var firstLeaf = assigned(test, colony, firstRoot);
            final var occupied = (FurnaceBlockEntity) level.getBlockEntity(helperFurnaces.getFirst());
            occupied.setItem(1, new ItemStack(Items.BUCKET));
            final var blockedRoot = requester.createRequest(new Stack(product.copy(), 1, 1), false);
            final var blockedLeaf = assigned(test, colony, blockedRoot);
            test.assertTrue(owns(primary.worker(), blockedLeaf.getId()),
              "A secondary furnace blocked by a container was treated as fueled");
            colony.getRequestManager().updateRequestState(blockedRoot, RequestState.CANCELLED);
            occupied.setItem(1, ItemStack.EMPTY);
            final var secondRoot = requester.createRequest(new Stack(product.copy(), 1, 1), false);
            final var secondLeaf = assigned(test, colony, secondRoot);
            final var helperJob = (AbstractJobCrafter<?, ?>) helper.getJob();
            test.assertTrue(owns(primary.worker(), firstLeaf.getId()) && owns(helperJob, secondLeaf.getId())
              && !owns(primary.worker(), secondLeaf.getId()) && !owns(helperJob, firstLeaf.getId()),
              "The native Stone Smeltery resolver did not keep each funded work leaf on its own worker queue");
            test.assertTrue(helper.getInventory().getStackInSlot(0).is(Items.STONE)
              && helper.getInventory().getStackInSlot(1).is(Items.COAL), "Request admission directly consumed input or fuel");

            final var saved = new CompoundTag();
            furnaceModule.serializeNBT(level.registryAccess(), saved);
            final var restored = new FurnaceUserModule();
            restored.deserializeNBT(level.registryAccess(), saved);
            test.assertTrue(((NativeStoneSmelteryTeams.SavedFurnaces) restored).colonyautopilot$furnaceOwners().get(helperFurnaces.getFirst())
              .equals(helper.getUUID()), "The native furnace module did not restore the independent worker binding");
            setting(test, colony, "cooperation.sameHutStoneSmelteryTeams", "false");
            test.assertTrue(workers.getModuleMax() == 1 && workers.getAssignedCitizen().size() == 2
              && NativeStoneSmelteryTeams.furnaces(hut, helper, furnaceModule.getFurnaces()).equals(helperFurnaces),
              "Disabling the crew unseated an existing smelter or abandoned their active furnace");
            occupied.setItem(0, new ItemStack(Items.STONE));
            colony.getRequestManager().updateRequestState(secondRoot, RequestState.CANCELLED);
            test.assertTrue(!owns(helperJob, secondLeaf.getId())
              && NativeStoneSmelteryTeams.furnaces(hut, helper, furnaceModule.getFurnaces()).isEmpty()
              && !NativeStoneSmelteryTeams.mayUse(hut, primaryCitizen, helperFurnaces.getFirst()),
              "A cancelled request remained active or allowed its separate furnace to change ownership");
            occupied.setItem(0, ItemStack.EMPTY);
            test.assertTrue(NativeStoneSmelteryTeams.mayUse(hut, primaryCitizen, helperFurnaces.getFirst()),
              "An idle empty furnace did not return to the ordinary worker after opt-out");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static void registerFurnace(final GameTestHelper test, final FurnaceUserModule module, final BlockPos position)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(position, Blocks.FURNACE.defaultBlockState());
        module.onBlockPlacedInBuilding(Blocks.FURNACE.defaultBlockState(), position, level);
    }

    private static ICitizenData stageSmelter(final GameTestHelper test, final IColony colony, final CraftingWorkerBuildingModule workers,
      final BlockPos spawn)
    {
        final var level = test.getLevel();
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        citizen.setSaturation(20);
        final var positions = List.of(spawn, colony.getCenter().south(2), colony.getCenter().north(2)).stream().distinct()
          .filter(at -> com.minecolonies.api.util.WorldUtil.isEntityBlockLoaded(level, at)).toList();
        for (final var at : positions)
        {
            level.setBlockAndUpdate(at.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
            colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(at), true);
            if (citizen.getEntity().isPresent()) { break; }
        }
        test.assertTrue(!positions.isEmpty(), "There is no loaded native spawn position for the additional worker");
        test.assertTrue(citizen.getEntity().isPresent(), "The native fixture could not spawn the additional worker at " + positions);
        test.assertTrue(workers.assignCitizen(citizen), "Native assignment refused the loaded additional worker");
        return citizen;
    }

    @GameTest(template = "colony", batch = "a3_shared_handcraft", timeoutTicks = 400)
    public static void nativeSawmillAndBlacksmithCrewsRequireSeparateWorkStations(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeSawmillAndBlacksmithCrewsRequireSeparateWorkStations(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("1f5c10de-d16f-432d-8abe-c7bbc874d1f6"), "HandcraftFixture"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, player, "Disposable native handcraft crews", PACK);
        test.assertTrue(colony != null, "Could not create a disposable native handcraft colony");
        try
        {
            enableWorkshopTeams(test, colony);
            setting(test, colony, "cooperation.sameHutHandcraftTeams", "true");
            final var requester = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            unlockSawmill(colony);
            unlock(colony, "hittingiron", ModBlocks.blockHutBlacksmith);
            final var slabs = new ItemStack(Items.OAK_SLAB, 6);
            final var sword = new ItemStack(Items.IRON_SWORD);
            final var mill = mill(test, colony, center.east(6), center.south());
            final var smith = workshop(test, colony, center.west(6), center.north(), ModBlocks.blockHutBlacksmith,
              "craftsmanship/metallurgy/blacksmith", BuildingBlacksmith.CraftingModule.class, sword,
              List.of(new ItemStack(Items.IRON_INGOT, 2), new ItemStack(Items.STICK)));
            verifyHandcraftCrew(test, colony, requester, mill, slabs, List.of(new ItemStack(Items.OAK_PLANKS, 3)));
            verifyHandcraftCrew(test, colony, requester, smith, sword, List.of(new ItemStack(Items.IRON_INGOT, 2), new ItemStack(Items.STICK)));
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static void verifyHandcraftCrew(final GameTestHelper test, final IColony colony, final IBuilding requester, final Workshop workshop,
      final ItemStack output, final List<ItemStack> inputs)
    {
        final var level = test.getLevel();
        final var hud = (AbstractBuilding) workshop.hut();
        final var workers = hud.getModule(CraftingWorkerBuildingModule.class);
        final BlockPos anchor = hud.getID();
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(anchor);
        final var offsets = List.of(new BlockPos(-2, 0, 0), new BlockPos(2, 0, 0));
        for (final var offset : offsets)
        {
            final var pos = anchor.offset(offset);
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(pos.above(), Blocks.AIR.defaultBlockState());
        }
        hud.setBuildingLevel(3);
        final BlockPos min = anchor.offset(-5, -1, -5);
        final BlockPos max = anchor.offset(5, 3, 5);
        hud.setCorners(min, max);
        tile.setSchematicCorners(min, max);
        for (final BlockPos floor : BlockPos.betweenClosed(min, anchor.offset(5, -1, 5)))
        {
            level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            if (!floor.above().equals(anchor))
            {
                level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
            }
        }
        tile.setPositionedTags(Map.of());
        test.assertTrue(workers.getModuleMax() == 1, "An untagged workshop gained a second seat before the floor fallback was enabled");
        setting(test, colony, "cooperation.handcraftUseVerifiedFloor", "true");
        test.assertTrue(workers.getModuleMax() == 2, "Distinct walkable, untagged native workshop positions did not allow a second seat");
        tile.setPositionedTags(Map.of(offsets.getFirst(), List.of("work")));
        test.assertTrue(workers.getModuleMax() == 1, "One authored work marker allowed an extra workshop seat");
        setting(test, colony, "cooperation.handcraftUseVerifiedFloor", "false");
        tile.setPositionedTags(Map.of(offsets.getFirst(), List.of("work"), offsets.getLast(), List.of("work")));
        test.assertTrue(workers.getModuleMax() == 2, "Two safe authored work markers did not allow two seats");
        final var primary = workers.getFirstCitizen();
        final var helper = stageSmelter(test, colony, workers, anchor.south(2));
        final var first = NativeHandcraftTeams.workPosition(hud, primary);
        final var second = NativeHandcraftTeams.workPosition(hud, helper);
        test.assertTrue(first != null && second != null && first.size() == 1 && second.size() == 1 && !first.equals(second),
          "Native handcraft workers share the same work position");
        for (int slot = 0; slot < inputs.size(); slot++)
        {
            primary.getInventory().setStackInSlot(slot, inputs.get(slot).copy());
            helper.getInventory().setStackInSlot(slot, inputs.get(slot).copy());
        }
        final var firstRoot = requester.createRequest(new Stack(output.copy(), output.getCount(), output.getCount()), false);
        final var secondRoot = requester.createRequest(new Stack(output.copy(), output.getCount(), output.getCount()), false);
        final var firstLeaf = assigned(test, colony, firstRoot);
        final var secondLeaf = assigned(test, colony, secondRoot);
        final var helperJob = (AbstractJobCrafter<?, ?>) helper.getJob();
        test.assertTrue(owns(workshop.worker(), firstLeaf.getId()) && owns(helperJob, secondLeaf.getId())
          && !owns(workshop.worker(), secondLeaf.getId()) && !owns(helperJob, firstLeaf.getId()), "Native handcraft leaves do not have distinct owners");
        level.setBlockAndUpdate(second.getFirst().above(), Blocks.STONE.defaultBlockState());
        test.assertTrue(workers.getModuleMax() == 1 && NativeHandcraftTeams.workPosition(hud, helper).isEmpty()
          && workers.getAssignedCitizen().size() == 2 && owns(helperJob, secondLeaf.getId()),
          "A newly obstructed second station discarded a worker or native request");
        level.setBlockAndUpdate(second.getFirst().above(), Blocks.AIR.defaultBlockState());
        test.assertTrue(NativeHandcraftTeams.workPosition(hud, helper).equals(second), "Clearing the station did not restore the original work");
        setting(test, colony, "cooperation.sameHutHandcraftTeams", "false");
        test.assertTrue(workers.getModuleMax() == 1 && workers.getAssignedCitizen().size() == 2 && owns(helperJob, secondLeaf.getId()),
          "Opt-out unseated an existing handcraft worker or cancelled its current request");
        colony.getRequestManager().updateRequestState(secondRoot, RequestState.CANCELLED);
        test.assertTrue(!owns(helperJob, secondLeaf.getId()), "Native cancellation retained the old handcraft leaf");
        setting(test, colony, "cooperation.sameHutHandcraftTeams", "true");
    }

    private static BlockPos furnace(final GameTestHelper test, final Workshop workshop)
    {
        final var level = test.getLevel();
        final BlockPos pos = workshop.hut().getID().south();
        level.setBlockAndUpdate(pos, Blocks.FURNACE.defaultBlockState());
        workshop.hut().getModule(BuildingModules.FURNACE).onBlockPlacedInBuilding(Blocks.FURNACE.defaultBlockState(), pos, level);
        final var enabledFuel = workshop.hut().getModule(BuildingModules.ITEMLIST_FUEL);
        final var coal = new ItemStorage(new ItemStack(Items.COAL));
        if (!enabledFuel.isItemInList(coal))
        {
            enabledFuel.addItem(coal);
        }
        test.assertTrue(workshop.rack().insertItem(0, new ItemStack(Items.STONE), false).isEmpty(), "Could not stock the native smelting input");
        return pos;
    }

    private static void enableWorkshopTeams(final GameTestHelper test, final IColony colony)
    {
        setting(test, colony, "growth.enabled", "false");
        setting(test, colony, "autoupgrade.enabled", "false");
        setting(test, colony, "cooperation.enabled", "true");
        setting(test, colony, "cooperation.workshops", "true");
        setting(test, colony, "cooperation.serverTickLimitMs", "200");
    }

    private static void verifyWorkshop(final GameTestHelper test, final String profession, final String research, final Block marker,
      final String design, final Class<? extends AbstractCraftingBuildingModule> crafting, final Item product, final int count, final List<ItemStack> ingredients)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> verifyWorkshop(test, profession, research, marker, design, crafting, product, count, ingredients));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("0ba929ee-9800-467f-aa3f-a885d605f61b"), "StoneTeamFixture"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final IColony colony = manager.createColony(level, center, player, "Headless " + profession, PACK);
        test.assertTrue(colony != null, "Could not initialize a real " + profession + " workshop colony");
        try
        {
            enableWorkshopTeams(test, colony);
            final var requester = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            if (research != null)
            {
                unlock(colony, research, marker);
            }
            final var output = new ItemStack(product, count);
            final var near = workshop(test, colony, center.east(6), center.south(), marker, design, crafting, output, ingredients);
            final var far = workshop(test, colony, center.east(9), center.south(2), marker, design, crafting, output, ingredients);
            for (int slot = 0; slot < ingredients.size(); slot++)
            {
                test.assertTrue(far.rack().insertItem(slot, ingredients.get(slot).copy(), false).isEmpty(), "Could not stock the farther workshop");
            }
            review(colony);
            final var status = com.backwards.colonyautopilot.GrowthDirector.planningStatus(colony);
            test.assertTrue(status.stream().anyMatch(line -> line.contains("2 staffed " + profession)), "Native workshop team unavailable: " + status);
            final var first = requester.createRequest(new Stack(output.copy(), count, count), false);
            final var leaf = assigned(test, colony, first);
            test.assertTrue(owns(far.worker(), leaf.getId()) && !owns(near.worker(), leaf.getId()),
              "A distinct stocked workshop did not receive the native crafting request");
            colony.getRequestManager().updateRequestState(first, RequestState.CANCELLED);
            test.assertTrue(!owns(far.worker(), leaf.getId()) && far.rack().getStackInSlot(0).getCount() == ingredients.getFirst().getCount(),
              "Routing or cancellation changed the actual stock or kept stale work");

            requester.addContainerPosition(far.rackPos());
            review(colony);
            final var fallback = assigned(test, colony,
              requester.createRequest(new Stack(output.copy(), count, count), false));
            test.assertTrue(owns(near.worker(), fallback.getId()) && !owns(far.worker(), fallback.getId()),
              "Storage registered to a nonparticipating building was incorrectly counted as independent");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static IToken<?> request(final IBuilding requester)
    {
        return requester.createRequest(new Stack(new ItemStack(Items.OAK_SLAB, 6), 6, 6), false);
    }

    private static com.minecolonies.api.colony.requestsystem.request.IRequest<?> assigned(final GameTestHelper test,
      final IColony colony, final IToken<?> token)
    {
        final var manager = colony.getRequestManager();
        final var root = manager.getRequestForToken(token);
        test.assertTrue(root != null && root.getChildren().size() == 1, "Expected exactly one native leaf per crafting root");
        final var leaf = manager.getRequestForToken(root.getChildren().iterator().next());
        test.assertTrue(leaf != null && leaf.getRequest() instanceof PublicCrafting, "The native crafting resolver did not assign a PublicCrafting leaf");
        return leaf;
    }

    private static boolean owns(final AbstractJobCrafter<?, ?> worker, final IToken<?> token)
    {
        return worker.getAssignedTasks().contains(token) || worker.getTaskQueue().contains(token);
    }

    private static void review(final IColony colony)
    {
        try
        {
            final var type = Class.forName("com.backwards.colonyautopilot.NativeProfessionTeams");
            final var method = type.getDeclaredMethod("review", IColony.class);
            method.setAccessible(true);
            method.invoke(type.getConstructor().newInstance(), colony);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not review the disposable workshop colony", failure);
        }
    }

    @GameTest(template="colony",batch="stranded_tool_lessons")
    public static void smithLearnsForestersWoodenAxeAndMinersStonePick(GameTestHelper test) throws Exception{
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(5,8,5));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"ToolOrders"));
        var manager=IColonyManager.getInstance();
        var colony=(Colony)manager.createColony(level,center,owner,"Stranded equipment","Caledonia");
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
            hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall");
            unlock(colony,"hittingiron",ModBlocks.blockHutBlacksmith);
            var smith=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBlacksmith,center.east(6),"craftsmanship/metallurgy/blacksmith",1);
            NativeStrategicGovernorGameTests.staff(test,colony,smith,smith.getModule(WorkerBuildingModule.class),center.south());
            var rack=((com.minecolonies.core.tileentities.TileEntityRack)level.getBlockEntity(smith.getID())).getInventory();
            rack.setStackInSlot(0,new ItemStack(Items.OAK_PLANKS,3));
            rack.setStackInSlot(1,new ItemStack(Items.STICK,4));
            rack.setStackInSlot(2,new ItemStack(Items.COBBLESTONE,3));
            var module=smith.getModule(BuildingBlacksmith.CraftingModule.class);
            var director=com.backwards.colonyautopilot.WorkshopDirector.class.getDeclaredConstructor(com.backwards.colonyautopilot.GrowthDirector.class);
            director.setAccessible(true);
            var workshops=director.newInstance((Object)null);
            var review=workshops.getClass().getDeclaredMethod("reviewStrandedWorkshopRequests",IColony.class);
            review.setAccessible(true);
            for(int i=0;i<2;i++){
                var hut=NativeStrategicGovernorGameTests.hut(test,colony,i==0?ModBlocks.blockHutLumberjack:ModBlocks.blockHutMiner,
                    center.west(6+i*4),i==0?"fundamentals/lumberjack":"fundamentals/miner",1);
                NativeStrategicGovernorGameTests.staff(test,colony,hut,hut.getModule(WorkerBuildingModule.class),center.south(2+i));
                var citizen=hut.getAllAssignedCitizen().iterator().next();
                var tool=new Tool(i==0?ModEquipmentTypes.axe.get():ModEquipmentTypes.pickaxe.get(),i,i);
                var wanted=i==0?Items.WOODEN_AXE:Items.STONE_PICKAXE;
                var token=hut.createRequest(citizen,tool,false);
                test.assertTrue(colony.getRequestManager().getPlayerResolver().getAllAssignedRequests().contains(token) || colony.getRequestManager().getRetryingRequestResolver().getAllAssignedRequests().contains(token),"The actual equipment request must start unresolved");
                review.invoke(workshops,colony);
                var recipes=IColonyManager.getInstance().getRecipeManager();
                test.assertTrue(module.getRecipes().stream().map(recipes::getRecipe).anyMatch(r->r!=null && r.getPrimaryOutput().is(wanted)),"The staffed Blacksmith did not learn "+wanted+" for "+tool.getMinLevel());
                int size=module.getRecipes().size();
                review.invoke(workshops,colony);
                test.assertTrue(size==module.getRecipes().size(),"A repeated check installed a duplicate lesson");
            }
            test.assertTrue(rack.getStackInSlot(0).getCount()==3 && rack.getStackInSlot(1).getCount()==4 && rack.getStackInSlot(2).getCount()==3,"Learning must leave the paid materials for the native crafter");
            test.succeed();
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
    }

    @GameTest(template="colony",batch="miner_ladder_lesson")
    public static void minerLadderOrderFindsStaffedCarpenter(GameTestHelper test) throws Exception {
        var level = test.getLevel();
        var center = test.absolutePos(new BlockPos(5,8,5));
        var owner = FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"LadderOrders"));
        var manager = IColonyManager.getInstance();
        var colony = (Colony)manager.createColony(level,center,owner,"Miner ladder order","Caledonia");
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
            hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall");
            unlockSawmill(colony);
            var mill = mill(test,colony,center.east(5),center.south());
            var mine = hut(test,colony,ModBlocks.blockHutMiner,center.west(5),"fundamentals/miner");
            test.assertTrue(mill.rack().insertItem(0,new ItemStack(Items.STICK,7),false).isEmpty(),"Could not stock seven sticks");
            var ladder = new ItemStack(Items.LADDER,3);
            var token = mine.createRequest(new Stack(ladder,3,3),false);
            var director = com.backwards.colonyautopilot.WorkshopDirector.class.getDeclaredConstructor(com.backwards.colonyautopilot.GrowthDirector.class);
            director.setAccessible(true);
            var review = director.getDeclaringClass().getDeclaredMethod("reviewStrandedWorkshopRequests",IColony.class);
            review.setAccessible(true);
            var workshops = director.newInstance((Object)null);
            review.invoke(workshops,colony);
            var crafting = mill.hut().getModule(BuildingSawmill.CraftingModule.class);
            test.assertTrue(crafting.getFirstRecipe(ladder)!=null,"Miner ladder demand did not teach a registered ladder recipe to the staffed Sawmill");
            var leaf = assigned(test,colony,token);
            test.assertTrue(owns(mill.worker(), leaf.getId()),"The original Miner order did not reach the Carpenter queue");
            // A separate request with no loose sticks must use the boards the workplace actually has.
            colony.getRequestManager().updateRequestState(token,RequestState.CANCELLED);
            mill.rack().extractItem(0,7,false);
            test.assertTrue(mill.rack().insertItem(1,new ItemStack(Items.SPRUCE_PLANKS,2),false).isEmpty(),"Could not stock spruce");
            mine.createRequest(new Stack(new ItemStack(Items.STICK,4),4,4),false);
            review.invoke(workshops,colony);
            var recipes = IColonyManager.getInstance().getRecipeManager();
            test.assertTrue(crafting.getRecipes().stream().map(recipes::getRecipe).anyMatch(recipe ->
                recipe!=null && recipe.getPrimaryOutput().is(Items.STICK) && recipe.getCleanedInput().stream()
                    .allMatch(input->input.getItemStack().is(Items.SPRUCE_PLANKS))),
                "The Sawmill failed to learn sticks using the spruce actually in its rack");
            test.succeed();
        } finally { manager.deleteColonyByWorld(colony.getID(),false,level); }
    }

    private static void unlockSawmill(final IColony colony)
    {
        unlock(colony, "woodwork", ModBlocks.blockHutSawmill);
    }

    static void unlock(final IColony colony, final String id, final Block block)
    {
        final var research = IGlobalResearchTree.getInstance().getResearch(ResourceLocation.parse("minecolonies:technology"),
          ResourceLocation.fromNamespaceAndPath("minecolonies", "technology/" + id));
        final var effectId = colony.getResearchManager().getResearchEffectIdFrom(block);
        research.getEffects().stream().filter(effect -> effect.getId().equals(effectId))
          .forEach(colony.getResearchManager().getResearchEffects()::applyEffect);
    }

    private static Workshop mill(final GameTestHelper test, final IColony colony, final BlockPos pos, final BlockPos spawn)
    {
        final Workshop mill = workshop(test, colony, pos, spawn, ModBlocks.blockHutSawmill, "craftsmanship/carpentry/sawmill",
          BuildingSawmill.CraftingModule.class, new ItemStack(Items.OAK_SLAB, 6), List.of(new ItemStack(Items.OAK_PLANKS, 3)));
        test.assertTrue(mill.worker() instanceof JobSawmill, "The fixture did not employ a native sawyer");
        return mill;
    }

    private static Workshop workshop(final GameTestHelper test, final IColony colony, final BlockPos pos, final BlockPos spawn,
      final Block block, final String path, final Class<? extends AbstractCraftingBuildingModule> craftingType,
      final ItemStack output, final List<ItemStack> inputs)
    {
        return workshop(test, colony, pos, spawn, block, path, craftingType, output, inputs, Blocks.AIR);
    }

    private static Workshop workshop(final GameTestHelper test, final IColony colony, final BlockPos pos, final BlockPos spawn,
      final Block block, final String path, final Class<? extends AbstractCraftingBuildingModule> craftingType,
      final ItemStack output, final List<ItemStack> inputs, final Block intermediate)
    {
        final var level = test.getLevel();
        final var hut = hut(test, colony, block, pos, path);
        final var worker = colony.getCitizenManager().createAndRegisterCivilianData();
        worker.setSaturation(20);
        level.setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(spawn, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(spawn.above(), Blocks.AIR.defaultBlockState());
        colony.getCitizenManager().spawnOrCreateCivilian(worker, level, List.of(spawn), true);
        final var module = hut.getModule(CraftingWorkerBuildingModule.class);
        module.setHiringMode(HiringMode.MANUAL);
        test.assertTrue(worker.getEntity().isPresent() && module.assignCitizen(worker) && worker.getJob() instanceof AbstractJobCrafter<?, ?>,
          "Could not staff a real native workshop");
        final var crafting = hut.getModule(craftingType);
        if (craftingType == BuildingBaker.CraftingModule.class)
        {
            crafting.checkForWorkerSpecificRecipes();
            test.assertTrue(crafting.getFirstRecipe(output) != null, "The pinned Baker did not load its level-one bread dough recipe");
        }
        else
        {
            final var recipe = RecipeStorage.builder().withGridSize(intermediate == Blocks.FURNACE ? 1 : 3).withPrimaryOutput(output)
              .withInputs(inputs.stream().map(ItemStorage::new).toList())
              .withIntermediate(intermediate).build();
            final var recipeId = IColonyManager.getInstance().getRecipeManager().checkOrAddRecipe(recipe);
            test.assertTrue(crafting.addRecipe(recipeId) && crafting.getFirstRecipe(output) != null,
              "Could not teach the vanilla recipe to MineColonies: " + output);
        }
        final BlockPos rackPos = pos.north();
        level.setBlockAndUpdate(rackPos, ModBlocks.blockRack.defaultBlockState());
        hut.registerBlockPosition(level.getBlockState(rackPos), rackPos, level);
        return new Workshop(hut, rackPos, ((TileEntityRack) level.getBlockEntity(rackPos)).getInventory(), (AbstractJobCrafter<?, ?>) worker.getJob());
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String style)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(style + "1.blueprint");
        tile.setSchematicCorners(pos.offset(-2, -1, -2), pos.offset(2, 3, 2));
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Could not register native building " + style);
        building.setBuildingLevel(1);
        building.onUpgradeComplete(null, 1);
        return building;
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }
}
