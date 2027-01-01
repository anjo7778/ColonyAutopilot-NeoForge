// GPL-3.0. The fixture is loaded only by the disposable GameTest server.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.KitchenCrew;
import com.backwards.colonyautopilot.NativeHandcraftTeams;
import com.google.common.reflect.TypeToken;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.crafting.RecipeStorage;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingKitchen;
import com.minecolonies.core.colony.jobs.JobChef;
import com.minecolonies.core.entity.ai.workers.crafting.AbstractEntityAICrafting;
import com.minecolonies.core.entity.ai.workers.crafting.AbstractEntityAIRequestSmelter;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeKitchenCrewGameTests
{
    private static final String PACK = "Caledonia";

    @GameTest(template = "colony", batch = "a3_native_kitchen_crew", timeoutTicks = 500)
    public static void kitchenHandcraftsUsePrivateInputsAndOnlyThePrimaryOwnsFurnaceWork(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> kitchenHandcraftsUsePrivateInputsAndOnlyThePrimaryOwnsFurnaceWork(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(7, 3, 6));
        final var player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("f6db68b8-5cc1-4e09-9683-56a7b6f7bad2"), "KitchenCrewFixture"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var manager = IColonyManager.getInstance();
        final IColony colony = manager.createColony(level, center, player, "Disposable native Kitchen crew", PACK);
        test.assertTrue(colony != null, "Could not create native Kitchen fixture colony");
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.workshops", "true");
            setting(test, colony, "cooperation.sameHutHandcraftTeams", "true");
            setting(test, colony, "cooperation.serverTickLimitMs", "200");
            setting(test, colony, "cooperation.handcraftUseVerifiedFloor", "false");
            final var kitchen = (BuildingKitchen) hut(test, colony, ModBlocks.blockHutKitchen, center, "craftsmanship/luxury/kitchen", 3);
            final var requester = hut(test, colony, ModBlocks.blockHutTownHall, center.south(6), "fundamentals/townhall", 1);
            final var workers = kitchen.getModule(BuildingModules.CHEF_WORK);
            workers.setHiringMode(HiringMode.MANUAL);
            test.assertTrue(workers.getModuleMax() == 1, "A Kitchen without known stations allowed extra seats");
            final var offsets = List.of(new BlockPos(-3, 0, 0), new BlockPos(3, 0, 0), new BlockPos(0, 0, -3), new BlockPos(0, 0, 3))
              .stream().filter(offset -> level.isLoaded(center.offset(offset))
                && manager.getColonyByPosFromWorld(level, center.offset(offset)) == colony).limit(2).toList();
            test.assertTrue(offsets.size() == 2, "Could not place two authored Kitchen stations in loaded colony claims");
            for (final var offset : offsets)
            {
                final var at = center.offset(offset);
                level.setBlockAndUpdate(at.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
            }
            final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(center);
            tile.setPositionedTags(Map.of(offsets.getFirst(), List.of("work"), offsets.getLast(), List.of("work")));
            test.assertTrue(workers.getModuleMax() == 2, "Two authored work positions did not allow the Kitchen's second seat");
            final var primary = citizen(test, colony, center.offset(offsets.getFirst()));
            final var helper = citizen(test, colony, center.offset(offsets.getLast()));
            test.assertTrue(workers.assignCitizen(primary) && workers.assignCitizen(helper)
              && primary.getJob() instanceof JobChef && helper.getJob() instanceof JobChef, "Could not seat two actual native Chefs");
            final var firstPosition = NativeHandcraftTeams.workPosition(kitchen, primary);
            final var secondPosition = NativeHandcraftTeams.workPosition(kitchen, helper);
            test.assertTrue(firstPosition.size() == 1 && secondPosition.size() == 1 && !firstPosition.equals(secondPosition),
              "The native Kitchen crew shared a work position");

            final var mushroomIngredients = List.of(Items.BROWN_MUSHROOM, Items.RED_MUSHROOM, Items.BOWL);
            final var rabbitIngredients = List.of(Items.COOKED_RABBIT, Items.BAKED_POTATO, Items.CARROT, Items.BROWN_MUSHROOM, Items.BOWL);
            final var craft = kitchen.getModule(BuildingModules.CHEF_CRAFT);
            teach(test, craft, Items.MUSHROOM_STEW, mushroomIngredients, Blocks.AIR);
            teach(test, craft, Items.RABBIT_STEW, rabbitIngredients, Blocks.AIR);
            teach(test, kitchen.getModule(BuildingModules.CHEF_SMELT), Items.COOKED_BEEF, List.of(Items.BEEF), Blocks.FURNACE);
            stock(primary, mushroomIngredients);
            stock(helper, rabbitIngredients);
            final var first = leaf(test, colony, requester, Items.MUSHROOM_STEW);
            final var second = leaf(test, colony, requester, Items.RABBIT_STEW);
            test.assertTrue(owns((JobChef) primary.getJob(), first) && owns((JobChef) helper.getJob(), second)
              && !owns((JobChef) helper.getJob(), first) && !owns((JobChef) primary.getJob(), second), "The native requests were not assigned to distinct Chefs");
            test.assertTrue(!kitchen.canEat(new ItemStack(Items.MUSHROOM_STEW)) && !kitchen.canEat(new ItemStack(Items.COOKED_RABBIT))
              && !kitchen.canEat(new ItemStack(Items.RABBIT_STEW)) && !KitchenCrew.protectsFood(kitchen, new ItemStack(Items.APPLE)),
              "Kitchen did not preserve the active helper's real edible recipe ingredients and output");
            final var furnacePos = center.north();
            level.setBlockAndUpdate(furnacePos, Blocks.FURNACE.defaultBlockState());
            kitchen.getModule(BuildingModules.FURNACE).onBlockPlacedInBuilding(Blocks.FURNACE.defaultBlockState(), furnacePos, level);
            final var furnace = (FurnaceBlockEntity) level.getBlockEntity(furnacePos);
            furnace.setItem(2, new ItemStack(Items.COOKED_BEEF));
            primary.getInventory().setStackInSlot(mushroomIngredients.size(), new ItemStack(Items.BEEF));
            final var furnaceWork = leaf(test, colony, requester, Items.COOKED_BEEF);
            test.assertTrue(owns((JobChef) primary.getJob(), furnaceWork) && !owns((JobChef) helper.getJob(), furnaceWork),
              "The Kitchen assigned a native furnace request to its handcraft helper");
            checkFurnaceGuard(test, kitchen, helper, furnacePos, furnace);
            craftNative(test, primary, first, firstPosition.getFirst(), Items.MUSHROOM_STEW);
            craftNative(test, helper, second, secondPosition.getFirst(), Items.RABBIT_STEW);
            test.assertTrue(mushroomIngredients.stream().allMatch(item -> count(primary, item) == 0)
              && rabbitIngredients.stream().allMatch(item -> count(helper, item) == 0) && count(primary, Items.BEEF) == 1,
              "The native actions did not consume exactly the two supplied handcraft bills");
            test.assertTrue(furnace.getItem(2).is(Items.COOKED_BEEF) && furnace.getItem(2).getCount() == 1,
              "The handcraft helpers withdrew another recipe's furnace output");
            setting(test, colony, "cooperation.sameHutHandcraftTeams", "false");
            test.assertTrue(workers.getModuleMax() == 1 && workers.getAssignedCitizen().contains(helper) && KitchenCrew.assistant(kitchen, helper),
              "Opt-out gave a retained helper access to the primary's furnace");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static void checkFurnaceGuard(final GameTestHelper test, final BuildingKitchen kitchen, final ICitizenData helper,
      final BlockPos furnacePos, final FurnaceBlockEntity furnace)
    {
        try
        {
            final var job = (JobChef) helper.getJob();
            job.createAI();
            final var worker = job.getWorkerAI();
            final var nativeClass = AbstractEntityAIRequestSmelter.class;
            final var fuelCheck = nativeClass.getDeclaredMethod("checkFurnaceFuel");
            fuelCheck.setAccessible(true);
            final var foodRequests = TypeToken.of(StackList.class);
            final int previous = kitchen.getOpenRequestsOfType(helper.getId(), foodRequests).size();
            fuelCheck.invoke(worker);
            test.assertTrue(kitchen.getOpenRequestsOfType(helper.getId(), foodRequests).size() == previous, "The helper opened an unsolicited fuel request");
            final var candidate = nativeClass.getDeclaredMethod("getFurnaceWithoutFuel");
            candidate.setAccessible(true);
            test.assertTrue(candidate.invoke(worker) == null, "The Kitchen handcraft helper selected the primary's furnace");
            final var stored = nativeClass.getDeclaredField("furnacePos");
            stored.setAccessible(true);
            stored.set(worker, furnacePos);
            final var collect = nativeClass.getDeclaredMethod("retrieveUnrelatedProductFromFurnace");
            collect.setAccessible(true);
            test.assertTrue(collect.invoke(worker) == AIWorkerState.START_WORKING && stored.get(worker) == null
              && furnace.getItem(2).is(Items.COOKED_BEEF), "A remembered furnace target remained usable by the Kitchen helper");
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise native Kitchen furnace actions", failure);
        }
    }

    private static void craftNative(final GameTestHelper test, final ICitizenData citizen, final IRequest<?> leaf, final BlockPos at, final Item expected)
    {
        try
        {
            final var entity = citizen.getEntity().orElseThrow();
            entity.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            final var job = (JobChef) citizen.getJob();
            job.createAI();
            final var worker = job.getWorkerAI();
            final var getRecipe = AbstractEntityAICrafting.class.getDeclaredMethod("getRecipe");
            getRecipe.setAccessible(true);
            getRecipe.invoke(worker);
            test.assertTrue(worker.currentRequest != null && worker.currentRequest.getId().equals(leaf.getId()),
              "The native Chef did not prepare its assigned request");
            worker.executeCraftingAction(-1);
            test.assertTrue(leaf.getDeliveries().stream().filter(stack -> stack.is(expected)).mapToInt(ItemStack::getCount).sum() == 1,
              "The native Chef did not attach exactly one physical output to its own request");
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise the native Kitchen craft", failure);
        }
    }

    private static boolean owns(final JobChef job, final IRequest<?> leaf)
    {
        return job.getTaskQueue().contains(leaf.getId()) || job.getAssignedTasksFromDataStore().contains(leaf.getId());
    }

    private static IRequest<?> leaf(final GameTestHelper test, final IColony colony, final IBuilding from, final Item wanted)
    {
        final IToken<?> root = from.createRequest(new Stack(new ItemStack(wanted), 1, 1), false);
        final var manager = colony.getRequestManager();
        final var request = manager.getRequestForToken(root);
        test.assertTrue(request != null && request.getChildren().size() == 1, "Expected one native request child for " + wanted);
        final var child = manager.getRequestForToken(request.getChildren().iterator().next());
        test.assertTrue(child != null && child.getRequest() instanceof PublicCrafting && child.getState() != RequestState.FAILED,
          "No native PublicCrafting job prepared for " + wanted);
        return child;
    }

    private static void teach(final GameTestHelper test, final AbstractCraftingBuildingModule module, final Item output,
      final List<Item> inputs, final Block intermediate)
    {
        final var recipe = RecipeStorage.builder().withGridSize(intermediate == Blocks.FURNACE ? 1 : 3)
          .withPrimaryOutput(new ItemStack(output)).withInputs(inputs.stream().map(item -> new ItemStorage(new ItemStack(item))).toList())
          .withIntermediate(intermediate).build();
        final var token = IColonyManager.getInstance().getRecipeManager().checkOrAddRecipe(recipe);
        test.assertTrue(module.addRecipe(token), "The Kitchen could not register the fixture's vanilla recipe for " + output);
    }

    private static void stock(final ICitizenData citizen, final List<Item> ingredients)
    {
        for (int slot = 0; slot < ingredients.size(); slot++)
        {
            citizen.getInventory().setStackInSlot(slot, new ItemStack(ingredients.get(slot)));
        }
    }

    private static int count(final ICitizenData citizen, final Item item)
    {
        final var inventory = citizen.getInventory();
        int count = 0;
        for (int slot = 0; slot < inventory.getSlots(); slot++)
        {
            final var stack = inventory.getStackInSlot(slot);
            if (stack.is(item)) { count += stack.getCount(); }
        }
        return count;
    }

    private static ICitizenData citizen(final GameTestHelper test, final IColony colony, final BlockPos at)
    {
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        citizen.setSaturation(ICitizenData.MAX_SATURATION);
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, test.getLevel(), List.of(at), true);
        citizen.getEntity().orElseThrow().setNoAi(true);
        return citizen;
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
        tile.setSchematicCorners(at.offset(-4, -1, -4), at.offset(4, 3, 4));
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Could not register fixture hut " + path);
        building.setBuildingLevel(builtLevel);
        building.onUpgradeComplete(null, builtLevel);
        return building;
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String path, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(path), value, "GameTest", false) == null, "Could not set " + path);
    }
}
