// GPL-3.0. Funded native policy/recipe subsystem fixtures; not an autonomous settlement test.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.WorkshopDirector;

import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBlacksmith;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@GameTestHolder("colonyautopilot_stock_knowledge")
@PrefixGameTestTemplate(false)
public final class StockKnowledgeGameTests
{
    @GameTest(template = "colony", timeoutTicks = 600)
    public static void newBlacksmithSharesLegalKnowledgeAndPreservesDisabledPreference(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack("Caledonia") == null)
        {
            test.runAfterDelay(10, () -> newBlacksmithSharesLegalKnowledgeAndPreservesDisabledPreference(test));
            return;
        }
        final var center = test.absolutePos(new BlockPos(6, 1, 6));
        final var colony = colony(test, center, "Shared profession knowledge");
        try
        {
            final var hall = hut(test, colony, center, ModBlocks.blockHutTownHall, "fundamentals/townhall");
            unlock(colony, "hittingiron", ModBlocks.blockHutBlacksmith);
            unlock(colony, "woodwork", ModBlocks.blockHutSawmill);
            final var source = hut(test, colony, center.west(4), ModBlocks.blockHutBlacksmith, "craftsmanship/metallurgy/blacksmith");
            final var target = hut(test, colony, center.east(4), ModBlocks.blockHutBlacksmith, "craftsmanship/metallurgy/blacksmith");
            final var mill = hut(test, colony, center.north(4), ModBlocks.blockHutSawmill, "craftsmanship/carpentry/sawmill");
            staff(test, colony, source, source.getID().south());
            staff(test, colony, target, target.getID().south());
            staff(test, colony, mill, mill.getID().south());
            final var recipes = construct("ProductionRecipes");
            final var wanted = new ItemStack(Items.STONE_AXE);
            final var option = recipeOptions(recipes, colony, wanted).stream()
              .filter(candidate -> read(candidate, "building") == source && !(boolean) read(candidate, "alreadyKnown")).findFirst().orElse(null);
            test.assertTrue(option != null, "Actual registered stone axe recipe must be eligible at the first Blacksmith");
            final var manager = IColonyManager.getInstance().getRecipeManager();
            final var token = manager.checkOrAddRecipe((IRecipeStorage) read(option, "storage"));
            final var original = source.getModule(BuildingBlacksmith.CraftingModule.class);
            final var second = target.getModule(BuildingBlacksmith.CraftingModule.class);
            test.assertTrue(original.addRecipe(token), "Could not install the real source recipe as manually learned knowledge");
            final int sourceCount = original.getRecipes().size();
            shield(colony, target.getID(), BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutBlacksmith), true);
            test.assertTrue(!share(recipes, colony, wanted) && !second.getRecipes().contains(token),
              "Shared knowledge must respect a protected workshop");
            shield(colony, target.getID(), BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutBlacksmith), false);
            target.setBuildingLevel(0);
            test.assertTrue(!share(recipes, colony, wanted), "An unfinished workshop must not be taught");
            target.setBuildingLevel(1);
            final var requestRoot = hall.createRequest(new com.minecolonies.api.colony.requestsystem.requestable.Stack(wanted.copy(), 1, 1), false);
            for (int review = 0; review < 20 && !second.getRecipes().contains(token); review++)
            {
                invoke(recipes, "reviewSharedKnowledge", new Class<?>[]{IColony.class}, colony);
            }
            test.assertTrue(second.getRecipes().contains(token)
              && colony.getRequestManager().getRequestForToken(requestRoot) != null
              && colony.getRequestManager().getRequestForToken(requestRoot).getState() != com.minecolonies.api.colony.requestsystem.request.RequestState.CANCELLED,
              "A second staffed eligible Blacksmith must learn from the real outstanding demand without replacing its native root");
            test.assertTrue(original.getRecipes().size() == sourceCount && !mill.getModule(BuildingSawmill.CraftingModule.class).getRecipes().contains(token),
              "Sharing modified the original recipe or crossed professions");
            test.assertTrue(!share(recipes, colony, wanted), "Repeated reviews must not duplicate a lesson");
            final var millInventory = ((TileEntityRack) test.getLevel().getBlockEntity(mill.getID())).getInventory();
            millInventory.setStackInSlot(0, new ItemStack(Items.OAK_PLANKS, 3));
            millInventory.setStackInSlot(1, new ItemStack(Items.STICK, 2));
            try
            {
                final var director = construct("WorkshopDirector", new Class<?>[]{com.backwards.colonyautopilot.GrowthDirector.class}, new Object[]{null});
                final var method = WorkshopDirector.class.getDeclaredMethod("learnRequestedTool", IColony.class,
                  com.minecolonies.api.colony.requestsystem.requestable.Tool.class, List.class);
                method.setAccessible(true);
                final var request = new com.minecolonies.api.colony.requestsystem.requestable.Tool(
                  com.minecolonies.api.equipment.ModEquipmentTypes.axe.get(), 0, 0);
                method.invoke(director, colony, request, List.of(new ItemStack(Items.WOODEN_AXE)));
                test.assertTrue(mill.getModule(BuildingSawmill.CraftingModule.class).getRecipes().stream().map(manager::getRecipe)
                  .anyMatch(recipe -> recipe != null && recipe.getPrimaryOutput().is(Items.WOODEN_AXE)),
                  "The native Sawmill should learn a legal requested wooden tool without waiting for a Blacksmith");
                test.assertTrue(millInventory.getStackInSlot(0).getCount() == 3 && millInventory.getStackInSlot(1).getCount() == 2,
                  "Teaching the Carpenter must leave the real recipe inputs for native production");
            }
            catch (final ReflectiveOperationException exception) { throw new AssertionError(exception); }
            second.toggle(second.getRecipes().indexOf(token));
            test.assertTrue(second.isDisabled(token) && !share(recipes, colony, wanted) && second.isDisabled(token),
              "Explicitly disabled recipient choices must remain disabled");
            final var saved = grounds(test);
            final var serialized = (CompoundTag) invoke(saved, "save", new Class<?>[]{CompoundTag.class, net.minecraft.core.HolderLookup.Provider.class}, new CompoundTag(), test.getLevel().registryAccess());
            final var loaded = call("ColonyGrounds", "load", new Class<?>[]{CompoundTag.class, net.minecraft.core.HolderLookup.Provider.class}, serialized, test.getLevel().registryAccess());
            test.assertTrue(lessons(loaded, colony).stream().anyMatch(lesson -> read(lesson, "building").equals(target.getID()))
              && lessons(loaded, colony).stream().noneMatch(lesson -> read(lesson, "building").equals(source.getID())),
              "Only the newly shared automatic lesson must be owned across reload; manual source ownership stays unchanged");
            test.assertTrue(inventory(colony, "minecraft:stone_axe").physical().getOrDefault("minecraft:stone_axe", 0) == 0,
              "Learning knowledge must not create a free tool");
            test.succeed();
        }
        finally { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, test.getLevel()); }
    }

    @GameTest(template = "colony", timeoutTicks = 600)
    public static void policyCountsPhysicalContainersAndCarriedCargoOnceWithoutTakingItems(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack("Caledonia") == null)
        {
            test.runAfterDelay(10, () -> policyCountsPhysicalContainersAndCarriedCargoOnceWithoutTakingItems(test));
            return;
        }
        final var center = test.absolutePos(new BlockPos(6, 1, 6));
        final var colony = colony(test, center, "Finite stock observation");
        try
        {
            final var hall = hut(test, colony, center, ModBlocks.blockHutTownHall, "fundamentals/townhall");
            final var forester = hut(test, colony, center.east(4), ModBlocks.blockHutLumberjack, "fundamentals/lumberjack");
            final var citizen = staff(test, colony, forester, forester.getID().south());
            final var hallInventory = ((TileEntityRack) test.getLevel().getBlockEntity(hall.getID())).getInventory();
            final var workerInventory = ((TileEntityRack) test.getLevel().getBlockEntity(forester.getID())).getInventory();
            hallInventory.setStackInSlot(0, new ItemStack(Items.OAK_LOG, 20));
            workerInventory.setStackInSlot(0, new ItemStack(Items.OAK_LOG, 13));
            citizen.getInventory().setStackInSlot(0, new ItemStack(Items.OAK_LOG, 7));
            final var view = inventory(colony, "minecraft:oak_log");
            test.assertTrue(view.complete() && view.physical().get("minecraft:oak_log") == 40,
              "Registered hut storage and carried native cargo must be counted once: " + view);
            final var plainAxe = new ItemStack(Items.STONE_AXE);
            final var namedAxe = plainAxe.copy();
            namedAxe.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Working axe"));
            final var damagedAxe = plainAxe.copy();
            damagedAxe.setDamageValue(10);
            hallInventory.setStackInSlot(1, plainAxe.copy());
            hallInventory.setStackInSlot(2, namedAxe.copy());
            citizen.getInventory().setStackInSlot(1, damagedAxe.copy());
            test.assertTrue(inventory(colony, "minecraft:stone_axe").physical().get("minecraft:stone_axe") == 2,
              "The physical ceiling must use native fresh-tool matching: names are accepted and damage is distinct");
            final var dispatcher = new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
            @SuppressWarnings("unchecked")
            final var stockCommand = (com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack>)
              call("StockPolicyCommands", "register", new Class<?>[0]);
            dispatcher.register(net.minecraft.commands.Commands.literal("colonyautopilot").then(stockCommand));
            final var commandSource = test.getLevel().getServer().createCommandSourceStack().withLevel(test.getLevel())
              .withPosition(net.minecraft.world.phys.Vec3.atCenterOf(center)).withPermission(4);
            try
            {
                test.assertTrue(dispatcher.execute("colonyautopilot stock set building minecraft:oak_log 16 64 80", commandSource) == 1,
                  "Registered item identifiers must be accepted by the actual stock command");
                test.assertTrue(dispatcher.execute("colonyautopilot stock set fuel minecraft:oak_log 24 48 96", commandSource) == 1,
                  "A second compatible policy must be independently configurable");
                test.assertTrue(dispatcher.execute("colonyautopilot stock list", commandSource) == 2,
                  "Both named policies must remain reviewable");
                test.assertTrue(dispatcher.execute("colonyautopilot stock set conflict minecraft:oak_log 128 128 256", commandSource) == 0,
                  "A conflicting cap must be rejected without altering existing policies");
            }
            catch (final com.mojang.brigadier.exceptions.CommandSyntaxException exception) { throw new AssertionError(exception); }
            final var warehouse = hut(test, colony, center.west(4), ModBlocks.blockHutWareHouse, "craftsmanship/storage/warehouse");
            final var minimum = warehouse.getModule(com.minecolonies.core.colony.buildings.modules.MinimumStockModule.class);
            final var sample = new ItemStack(Items.OAK_LOG);
            minimum.addMinimumStock(sample, 1);
            call("ProvidenceSweep", "recordStockLine", new Class<?>[]{IBuilding.class,
              com.minecolonies.core.colony.buildings.modules.MinimumStockModule.class, ItemStack.class, int.class}, warehouse, minimum, sample, 1);
            minimum.addMinimumStock(sample, 2); // Explicit manual change must not be mistaken for the original automatic line.
            test.assertTrue(!(boolean) call("ColonyEconomy", "releaseAutomaticStandingStock", new Class<?>[]{IColony.class, ItemStack.class}, colony, sample)
              && minimum.isStocked(sample), "A manual minimum-stock preference must survive a new finite policy");
            minimum.addMinimumStock(sample, 1);
            final var root = warehouse.createRequest(new com.minecolonies.api.colony.requestsystem.requestable.Stack(sample.copyWithCount(64), 64, 64), false);
            final var before = colony.getRequestManager().getRequestForToken(root).getState();
            test.assertTrue(!(boolean) call("ColonyEconomy", "releaseAutomaticStandingStock", new Class<?>[]{IColony.class, ItemStack.class}, colony, sample)
              && colony.getRequestManager().getRequestForToken(root).getState() == before && minimum.isStocked(sample),
              "Automatic-line migration must preserve an existing native request and its state");
            // Fixture control ends the request; production never cancels it to change stock policy.
            colony.getRequestManager().updateRequestState(root, com.minecolonies.api.colony.requestsystem.request.RequestState.CANCELLED);
            test.assertTrue((boolean) call("ColonyEconomy", "releaseAutomaticStandingStock", new Class<?>[]{IColony.class, ItemStack.class}, colony, sample)
              && !minimum.isStocked(sample), "An unchanged automatic minimum can yield to the finite policy between requests");
            shield(colony, forester.getID(), BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutLumberjack), true);
            test.assertTrue(inventory(colony, "minecraft:oak_log").physical().get("minecraft:oak_log") == 20,
              "A protected workplace and its worker must be excluded from automatic policy accounting");
            test.assertTrue(hallInventory.getStackInSlot(0).getCount() == 20 && workerInventory.getStackInSlot(0).getCount() == 13
              && citizen.getInventory().getStackInSlot(0).getCount() == 7, "Observation must not spend or move real items");
            test.assertTrue(ItemStack.matches(plainAxe, hallInventory.getStackInSlot(1)) && ItemStack.matches(namedAxe, hallInventory.getStackInSlot(2))
              && ItemStack.matches(damagedAxe, citizen.getInventory().getStackInSlot(1)), "Policy matching must not rename, repair or move existing equipment");
            test.succeed();
        }
        finally { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, test.getLevel()); }
    }

    private record InventoryView(java.util.Map<String, Integer> physical, boolean complete) {}

    @SuppressWarnings("unchecked")
    private static InventoryView inventory(final IColony colony, final String item)
    {
        final var result = call("StockPolicyInventory", "inspect", new Class<?>[]{IColony.class, Set.class}, colony, Set.of(item));
        return new InventoryView((java.util.Map<String, Integer>) read(result, "physical"), (boolean) read(result, "complete"));
    }

    @SuppressWarnings("unchecked")
    private static List<Object> recipeOptions(final Object recipes, final IColony colony, final ItemStack wanted)
    {
        final var query = invoke(recipes, "options", new Class<?>[]{IColony.class, ItemStack.class, java.util.function.ToIntFunction.class},
          colony, wanted, (java.util.function.ToIntFunction<ItemStack>) ignored -> 0);
        return (List<Object>) read(query, "options");
    }

    private static boolean share(final Object recipes, final IColony colony, final ItemStack wanted)
    {
        return (boolean) read(invoke(recipes, "shareKnownRecipe", new Class<?>[]{IColony.class, ItemStack.class}, colony, wanted), "learned");
    }

    private static void shield(final IColony colony, final BlockPos position, final ResourceLocation block, final boolean enabled)
    {
        call("DashboardSiteSettings", "setBuilding", new Class<?>[]{IColony.class, BlockPos.class, ResourceLocation.class, boolean.class},
          colony, position, block, enabled);
    }

    private static Object grounds(final GameTestHelper test)
    {
        return call("ColonyGrounds", "get", new Class<?>[]{net.minecraft.server.level.ServerLevel.class}, test.getLevel());
    }

    @SuppressWarnings("unchecked")
    private static Set<Object> lessons(final Object grounds, final IColony colony)
    {
        return (Set<Object>) invoke(grounds, "productionLessons", new Class<?>[]{int.class}, colony.getID());
    }

    private static Object read(final Object instance, final String name) { return invoke(instance, name, new Class<?>[0]); }

    private static Object construct(final String type) { return construct(type, new Class<?>[0], new Object[0]); }

    private static Object construct(final String type, final Class<?>[] arguments, final Object[] values)
    {
        try
        {
            final var constructor = Class.forName("com.backwards.colonyautopilot." + type).getDeclaredConstructor(arguments);
            constructor.setAccessible(true);
            return constructor.newInstance(values);
        }
        catch (final ReflectiveOperationException exception) { throw new AssertionError(exception); }
    }

    private static Object invoke(final Object instance, final String method, final Class<?>[] arguments, final Object... values)
    {
        try
        {
            final var target = instance.getClass().getDeclaredMethod(method, arguments);
            target.setAccessible(true);
            return target.invoke(instance, values);
        }
        catch (final ReflectiveOperationException exception) { throw new AssertionError(exception); }
    }

    private static Object call(final String type, final String method, final Class<?>[] arguments, final Object... values)
    {
        try
        {
            final var target = Class.forName("com.backwards.colonyautopilot." + type).getDeclaredMethod(method, arguments);
            target.setAccessible(true);
            return target.invoke(null, values);
        }
        catch (final ReflectiveOperationException exception) { throw new AssertionError(exception); }
    }

    private static IColony colony(final GameTestHelper test, final BlockPos center, final String name)
    {
        final var level = test.getLevel();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "StockKnowledge"));
        owner.setPos(center.getX() + .5, center.getY(), center.getZ() + .5);
        final var colony = IColonyManager.getInstance().createColony(level, center, owner, name, "Caledonia");
        test.assertTrue(colony != null, "Native colony unavailable");
        for (final String key : List.of("growth.enabled", "autoupgrade.enabled", "providence.enabled", "research.autoResearch",
          "workshops.warehouseStock", "workshops.teachRecipes"))
        {
            test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), "false", "GameTest", false) == null, key);
        }
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key("production.discoverRecipes"), "true", "GameTest", false) == null,
          "Could not authorize registry learning");
        return colony;
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final BlockPos pos, final Block block, final String path)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack("Caledonia"));
        tile.setBlueprintPath(path + "1.blueprint");
        tile.setSchematicCorners(pos.offset(-1, -1, -1), pos.offset(1, 2, 1));
        final var hut = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(hut != null, "Native building unavailable: " + path);
        hut.setBuildingLevel(1);
        hut.onUpgradeComplete(null, 1);
        return hut;
    }

    private static ICitizenData staff(final GameTestHelper test, final IColony colony, final IBuilding hut, final BlockPos position)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(position.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(position, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(position.above(), Blocks.AIR.defaultBlockState());
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        citizen.setSaturation(20);
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(position), true);
        final var module = hut.getModule(WorkerBuildingModule.class);
        module.setHiringMode(HiringMode.MANUAL);
        test.assertTrue(citizen.getEntity().isPresent() && module.assignCitizen(citizen), "Native worker unavailable");
        citizen.getEntity().orElseThrow().setNoAi(true);
        return citizen;
    }

    private static void unlock(final IColony colony, final String study, final Block hut)
    {
        final var research = IGlobalResearchTree.getInstance().getResearch(ResourceLocation.parse("minecolonies:technology"),
          ResourceLocation.parse("minecolonies:technology/" + study));
        final var effect = colony.getResearchManager().getResearchEffectIdFrom(hut);
        research.getEffects().stream().filter(candidate -> candidate.getId().equals(effect))
          .forEach(colony.getResearchManager().getResearchEffects()::applyEffect);
    }
}
