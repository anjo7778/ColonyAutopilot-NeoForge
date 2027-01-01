// GPL-3.0. Funded native subsystem regression, not a settlement-autonomy test.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBlacksmith;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery;
import com.minecolonies.core.colony.jobs.JobMiner;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_tool_progression")
@PrefixGameTestTemplate(false)
public final class ToolProgressionGameTest
{
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ColonyGameTests.NAMESPACE);
    private static final DeferredItem<PickaxeItem> REGISTERED_STONE = ITEMS.register("verified_stone_pick",
      () -> new PickaxeItem(tier(Items.COBBLESTONE, 1), new Item.Properties()));
    private static final DeferredItem<PickaxeItem> UNKNOWN_LOW = ITEMS.register("unknown_low_pick",
      () -> new PickaxeItem(tier(Items.FLINT, 0), new Item.Properties()));

    static void register(final IEventBus bus) { ITEMS.register(bus); }

    private static Tier tier(final Item repair, final float damage)
    {
        return new Tier()
        {
            public int getUses() { return 131; }
            public float getSpeed() { return 4; }
            public float getAttackDamageBonus() { return damage; }
            public TagKey<Block> getIncorrectBlocksForDrops() { return BlockTags.INCORRECT_FOR_STONE_TOOL; }
            public int getEnchantmentValue() { return 5; }
            public Ingredient getRepairIngredient() { return Ingredient.of(repair); }
        };
    }

    @GameTest(template = "colony", timeoutTicks = 2500)
    public static void paidNativeOreAndSmeltingUnlockOnlyEligibleNewTools(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack("Caledonia") == null)
        {
            test.runAfterDelay(10, () -> paidNativeOreAndSmeltingUnlockOnlyEligibleNewTools(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(6, 12, 6));
        if (!level.isPositionEntityTicking(center.east(24)) || !level.isPositionEntityTicking(center.south(14)))
        {
            for (int x = (center.getX() - 32) >> 4; x <= (center.getX() + 32) >> 4; x++)
            {
                for (int z = (center.getZ() - 24) >> 4; z <= (center.getZ() + 24) >> 4; z++)
                {
                    level.setChunkForced(x, z, true);
                }
            }
            test.runAfterDelay(20, () -> paidNativeOreAndSmeltingUnlockOnlyEligibleNewTools(test));
            return;
        }
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "ToolProgression"));
        owner.setPos(center.getX() + .5, center.getY(), center.getZ() + .5);
        final var manager = IColonyManager.getInstance();
        final var colony = (Colony) manager.createColony(level, center, owner, "Funded native tool progression", "Caledonia");
        boolean scheduled = false;
        try
        {
            NativeCoordinatedSiteGameTests.prepareGround(test, colony, center);
            for (final var key : List.of("growth.enabled", "autoupgrade.enabled", "providence.enabled", "research.autoResearch",
              "workshops.warehouseStock", "workshops.teachRecipes"))
            {
                test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), "false", "GameTest", false) == null, key);
            }
            test.assertTrue(ColonySettings.set(colony, ColonySettings.key("production.toolReserve"), "1", "GameTest", false) == null,
              "Could not enable the actual generated reserve targets");
            final var hall = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 1);
            unlock(colony, "hittingiron", ModBlocks.blockHutBlacksmith);
            final var smith = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutBlacksmith,
              center.east(6), "craftsmanship/metallurgy/blacksmith", 3);
            final var smithWorker = staff(test, colony, smith, center.east(5));
            final var rack = ((TileEntityRack) level.getBlockEntity(smith.getID())).getInventory();
            rack.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 8));
            rack.setStackInSlot(1, new ItemStack(Items.STICK, 8));
            rack.setStackInSlot(2, new ItemStack(Items.COAL));
            final var module = smith.getModule(BuildingBlacksmith.CraftingModule.class);
            final var forester = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutLumberjack,
              center.west(8), "fundamentals/lumberjack", 3);
            final var recipient = staff(test, colony, forester, center.west(7));
            final var manual = new ItemStack(Items.DIAMOND_SHOVEL);
            manual.setDamageValue(7);
            recipient.getInventory().setStackInSlot(20, manual.copy());
            final var smithCtor = com.backwards.colonyautopilot.WorkshopDirector.class
              .getDeclaredConstructor(com.backwards.colonyautopilot.GrowthDirector.class);
            smithCtor.setAccessible(true);
            final var director = smithCtor.newInstance((Object) null);
            final var learn = director.getClass().getDeclaredMethod("learnRequestedTool", IColony.class, Tool.class, List.class);
            learn.setAccessible(true);

            test.assertTrue(!metal(colony) && reserves(colony).contains(Items.STONE_PICKAXE)
              && !reserves(colony).contains(Items.IRON_PICKAXE), "Affordable iron stock without a Miner must retain basic reserves");
            test.assertTrue(allowed(colony, new ItemStack(REGISTERED_STONE.get()))
              && ModEquipmentTypes.pickaxe.get().getMiningLevel(new ItemStack(REGISTERED_STONE.get())) == 1,
              "A registered custom stone tier with real stone repair metadata was lost");
            test.assertTrue(!allowed(colony, new ItemStack(UNKNOWN_LOW.get()))
              && !allowed(colony, new ItemStack(Items.GOLDEN_PICKAXE)), "Unknown low/gold tiers must not masquerade as wooden tools");
            final var buildTool = net.minecraft.core.registries.BuiltInRegistries.ITEM
              .getOptional(ResourceLocation.parse("structurize:sceptergold")).orElseThrow();
            test.assertTrue(allowed(colony, new ItemStack(buildTool))
              && allowed(colony, new ItemStack(Items.SHEARS)), "Paid non-tier utilities must stay outside the working-tool gate");

            final var basic = new Tool(ModEquipmentTypes.axe.get(), 1, 2);
            forester.createRequest(recipient, basic, false);
            learn.invoke(director, colony, basic, List.of(new ItemStack(Items.IRON_AXE), new ItemStack(Items.STONE_AXE)));
            test.assertTrue(knows(module, Items.STONE_AXE) && !knows(module, Items.IRON_AXE),
              "A funded iron recipe displaced the founding stone choice before any Mine existed");
            legacyLessons(director, colony, smith);
            test.assertTrue(!knows(module, Items.IRON_SHOVEL), "Legacy automatic lessons must share the same founding tool cap");

            final var higher = new Tool(ModEquipmentTypes.hoe.get(), 2, 2);
            final var token = forester.createRequest(recipient, higher, false);
            learn.invoke(director, colony, higher, List.of(new ItemStack(Items.IRON_HOE)));
            test.assertTrue(!knows(module, Items.IRON_HOE)
              && colony.getRequestManager().getRequestForToken(token) != null,
              "A higher native request must wait in place for a genuine metal route");
            final Object provisioner = verifyAssistedDeferral(test, colony, director, token);
            final var hallRack = (TileEntityRack) level.getBlockEntity(hall.getID());
            hallRack.getInventory().setStackInSlot(0, new ItemStack(Items.IRON_HOE));
            hallRack.getInventory().setStackInSlot(1, new ItemStack(Items.STONE_HOE));
            final var ordinary = forester.createRequest(recipient, new Tool(ModEquipmentTypes.hoe.get(), 0, 2), false);
            final var actor = recipient.getEntity().orElseThrow();
            actor.setPos(center.getX() + .5, center.getY(), center.getZ() + 1.5);
            final var supply = Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("foundingSpecialistTool",
              IColony.class, net.minecraft.server.level.ServerLevel.class, IBuilding.class, TileEntityRack.class, List.class);
            supply.setAccessible(true);
            final var pickup = supply.invoke(null, colony, level, hall, hallRack, List.of(actor));
            test.assertTrue(count(recipient.getInventory(), Items.STONE_HOE) == 1
              && count(hallRack.getInventory(), Items.IRON_HOE) == 1 && count(hallRack.getInventory(), Items.STONE_HOE) == 0
              && recipient.getWorkBuilding() == forester && colony.getRequestManager().getRequestForToken(ordinary) != null,
              "Actual founding pickup must choose the paid stone tool while preserving iron stock and native employment: " + pickup);
            final var mine = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutMiner,
              center.east(18), "fundamentals/miner", 0);
            test.assertTrue(!metal(colony), "An unbuilt Mine opened metal progression");
            mine.setBuildingLevel(1);
            mine.onUpgradeComplete(null, 1);
            test.assertTrue(!metal(colony), "An unstaffed Mine opened metal progression");
            final var ore = center.east(23).above();
            level.setBlockAndUpdate(ore.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(ore, Blocks.IRON_ORE.defaultBlockState());
            final var miner = staff(test, colony, mine, ore.west().below());
            miner.getInventory().setStackInSlot(0, new ItemStack(Items.STONE_PICKAXE));
            miner.getEntity().orElseThrow().getInventoryCitizen().setHeldItem(InteractionHand.MAIN_HAND, 0);
            test.assertTrue(!metal(colony) && colony.getStatisticsManager().getStatTotal("ores_mined") == 0,
              "Staffing an unproductive Mine must not invent ore history");
            final var job = (JobMiner) miner.getJob();
            job.createAI();
            final var ai = job.getWorkerAI();
            final var interact = Class.forName("com.minecolonies.core.entity.ai.workers.AbstractEntityAIInteract");
            final var mining = interact.getDeclaredMethod("mineBlock", BlockPos.class, BlockPos.class);
            mining.setAccessible(true);
            final var time = (int) interact.getMethod("getBlockMiningTime", net.minecraft.world.level.block.state.BlockState.class,
              BlockPos.class).invoke(ai, level.getBlockState(ore), ore);
            test.assertTrue(!(boolean) mining.invoke(ai, ore, null), "The real Miner action must begin with its native mining delay");
            final var context = new Scene(colony, smith, module, rack, recipient, manual, director, learn, higher, token, miner, ore, ai, mining, center, provisioner);
            test.runAfterDelay(Math.max(1, time), () -> finishMining(test, context));
            scheduled = true;
        }
        catch (final ReflectiveOperationException error) { throw new IllegalStateException(error); }
        finally { if (!scheduled) { manager.deleteColonyByWorld(colony.getID(), false, level); } }
    }

    private record Scene(Colony colony, IBuilding smith, BuildingBlacksmith.CraftingModule module,
                         net.neoforged.neoforge.items.IItemHandlerModifiable stock, ICitizenData recipient, ItemStack manual,
                         Object director, Method learn, Tool higher, com.minecolonies.api.colony.requestsystem.token.IToken<?> token,
                         ICitizenData miner, BlockPos ore, Object ai, Method mining, BlockPos center, Object provisioner) {}

    private static void finishMining(final GameTestHelper test, final Scene scene)
    {
        boolean pending = false;
        try
        {
            final var colony = scene.colony();
            final var level = test.getLevel();
            test.assertTrue((boolean) scene.mining().invoke(scene.ai(), scene.ore(), null) && level.isEmptyBlock(scene.ore())
              && colony.getStatisticsManager().getStatTotal("ores_mined") == 1
              && scene.miner().getInventory().getStackInSlot(0).getDamageValue() > 0,
              "The native Miner must remove the real ore, record it, and pay tool wear");
            test.assertTrue(!metal(colony), "Mining output without a real furnace must not permit advanced tools");
            unlock(colony, "hot", ModBlocks.blockHutSmeltery);
            final var smelter = (BuildingSmeltery) NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutSmeltery,
              scene.center().south(12), "craftsmanship/metallurgy/smeltery", 3);
            staff(test, colony, smelter, smelter.getID().east());
            final var pos = smelter.getID().north();
            level.setBlockAndUpdate(pos, Blocks.FURNACE.defaultBlockState());
            final var furnace = (FurnaceBlockEntity) level.getBlockEntity(pos);
            test.assertTrue(!metal(colony), "An unregistered or empty furnace must not open metal progression");
            smelter.getModule(BuildingModules.FURNACE).onBlockPlacedInBuilding(Blocks.FURNACE.defaultBlockState(), pos, level);
            test.assertTrue(!metal(colony), "An empty registered furnace must not open metal progression");
            final var inventory = scene.miner().getInventory();
            int oreSlot = -1;
            for (int i = 0; i < inventory.getSlots(); i++)
            {
                if (inventory.getStackInSlot(i).is(Items.IRON_ORE) || inventory.getStackInSlot(i).is(Items.RAW_IRON)) { oreSlot = i; break; }
            }
            test.assertTrue(oreSlot >= 0, "Native ore output is missing from the Miner");
            // Explicit funded subsystem handoff: transfer the actual harvested unit,
            // not a replacement copy or a fabricated ingot, into a native furnace.
            furnace.setItem(0, inventory.extractItem(oreSlot, 1, false));
            test.assertTrue(!metal(colony), "A real iron input without fuel must remain blocked");
            furnace.setItem(1, scene.stock().extractItem(2, 1, false));
            furnace.setChanged();
            test.assertTrue(metal(colony), "Native ore history plus payable registered iron smelting should permit progression");
            test.runAfterDelay(240, () -> finishSmelting(test, scene, smelter, furnace));
            pending = true;
        }
        catch (final ReflectiveOperationException error) { throw new IllegalStateException(error); }
        finally { if (!pending) { IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(), false, test.getLevel()); } }
    }

    private static void finishSmelting(final GameTestHelper test, final Scene scene, final IBuilding smelter, final FurnaceBlockEntity furnace)
    {
        try
        {
            final var colony = scene.colony();
            final int output = (furnace.getItem(2).is(Items.IRON_INGOT) ? furnace.getItem(2).getCount() : 0)
              + count(smelter.getItemHandlerCap(), Items.IRON_INGOT)
              + smelter.getAllAssignedCitizen().stream().mapToInt(worker -> count(worker.getInventory(), Items.IRON_INGOT)).sum();
            test.assertTrue(furnace.getItem(0).isEmpty() && furnace.getItem(1).isEmpty() && output == 1,
              "The native furnace must consume harvested ore and paid fuel for one real ingot; observed=" + output
              + ", input=" + furnace.getItem(0) + ", fuel=" + furnace.getItem(1) + ", result=" + furnace.getItem(2));
            scene.learn().invoke(scene.director(), colony, scene.higher(), List.of(new ItemStack(Items.IRON_HOE)));
            final var original = colony.getRequestManager().getRequestForToken(scene.token());
            test.assertTrue(knows(scene.module(), Items.IRON_HOE) && original != null
              && original.getState() != RequestState.CANCELLED, "The same native higher-tier request must resume after the metal route becomes eligible");
            legacyLessons(scene.director(), colony, scene.smith());
            test.assertTrue(knows(scene.module(), Items.IRON_SHOVEL),
              "Deferred legacy lessons must retry after metal production, not stay cached as complete");
            test.assertTrue(assistedChoice(colony, original).is(Items.IRON_HOE),
              "The formerly deferred assisted choice must also become eligible without replacing its native request");
            final var ceiling = new Tool(ModEquipmentTypes.hoe.get(), 0, 1);
            test.assertTrue(!ceiling.matches(new ItemStack(Items.IRON_HOE)) && ceiling.matches(new ItemStack(Items.STONE_HOE)),
              "A native maximum-stone request must never accept an iron hoe");
            scene.learn().invoke(scene.director(), colony, ceiling, List.of(new ItemStack(Items.IRON_HOE), new ItemStack(Items.STONE_HOE)));
            test.assertTrue(knows(scene.module(), Items.WOODEN_HOE) || knows(scene.module(), Items.STONE_HOE),
              "The native tier ceiling must still teach a compatible basic hoe after metal progression");
            test.assertTrue(ItemStack.matches(scene.manual(), scene.recipient().getInventory().getStackInSlot(20)),
              "Tool progression must preserve the player's existing equipment and damage/components");
            test.assertTrue(reserves(colony).contains(Items.IRON_PICKAXE) && !reserves(colony).contains(Items.STONE_PICKAXE),
              "Generated reserves must resume iron only after the real mining/smelting route");
            test.assertTrue(scene.stock().getStackInSlot(0).getCount() == 8 && scene.stock().getStackInSlot(1).getCount() == 8,
              "Learning a permitted recipe must leave inputs for the native crafter, not craft free tools");
            com.mojang.logging.LogUtils.getLogger().info("TOOL_PROGRESSION_PASS: funded iron/no Mine held; native Miner mined one ore with stone pick; registered furnace consumed that ore/fuel; same higher request learned; native tier ceiling and manual equipment preserved");
            test.succeed();
        }
        catch (final ReflectiveOperationException error) { throw new IllegalStateException(error); }
        finally { IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(), false, test.getLevel()); }
    }

    private static ICitizenData staff(final GameTestHelper test, final IColony colony, final IBuilding hut, final BlockPos at)
    {
        test.getLevel().setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        test.getLevel().setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
        final var workers = hut.getModule(WorkerBuildingModule.class);
        NativeStrategicGovernorGameTests.staff(test, colony, hut, workers, at);
        final var citizen = hut.getAllAssignedCitizen().iterator().next();
        citizen.getEntity().orElseThrow().setNoAi(true);
        return citizen;
    }

    private static void unlock(final IColony colony, final String researchId, final Block marker)
    {
        final var study = IGlobalResearchTree.getInstance().getResearch(ResourceLocation.parse("minecolonies:technology"),
          ResourceLocation.parse("minecolonies:technology/" + researchId));
        final var id = colony.getResearchManager().getResearchEffectIdFrom(marker);
        study.getEffects().stream().filter(effect -> effect.getId().equals(id))
          .forEach(colony.getResearchManager().getResearchEffects()::applyEffect);
    }

    private static boolean knows(final BuildingBlacksmith.CraftingModule module, final Item output)
    {
        final var recipes = IColonyManager.getInstance().getRecipeManager();
        return module.getRecipes().stream().map(recipes::getRecipe).anyMatch(recipe -> recipe != null && recipe.getPrimaryOutput().is(output));
    }

    private static int count(final net.neoforged.neoforge.items.IItemHandler inventory, final Item item)
    {
        int total = 0;
        for (int slot = 0; inventory != null && slot < inventory.getSlots(); slot++)
        {
            final var stack = inventory.getStackInSlot(slot);
            if (stack.is(item)) { total += stack.getCount(); }
        }
        return total;
    }

    private static boolean metal(final IColony colony) throws ReflectiveOperationException { return allowed(colony, new ItemStack(Items.IRON_PICKAXE)); }

    private static void legacyLessons(final Object director, final IColony colony, final IBuilding smith) throws ReflectiveOperationException
    {
        final var method = director.getClass().getDeclaredMethod("teachLessons", IColony.class, IBuilding.class, Block.class, boolean.class);
        method.setAccessible(true);
        method.invoke(director, colony, smith, ModBlocks.blockHutBlacksmith, false);
    }

    private static Object verifyAssistedDeferral(final GameTestHelper test, final IColony colony, final Object director,
      final com.minecolonies.api.colony.requestsystem.token.IToken<?> token) throws ReflectiveOperationException
    {
        final var type = Class.forName("com.backwards.colonyautopilot.ProvidenceSweep");
        final var constructor = type.getDeclaredConstructor(com.backwards.colonyautopilot.WorkshopDirector.class);
        constructor.setAccessible(true);
        final var provider = constructor.newInstance(director);
        final var request = colony.getRequestManager().getRequestForToken(token);
        test.assertTrue(assistedChoice(colony, request).isEmpty(), "An assisted tool choice must respect the same founding cap");
        final var provide = type.getDeclaredMethod("provide", IColony.class,
          com.minecolonies.api.colony.requestsystem.manager.IRequestManager.class,
          com.minecolonies.api.colony.requestsystem.token.IToken.class, java.util.Map.class, long.class, int.class);
        provide.setAccessible(true);
        provide.invoke(provider, colony, colony.getRequestManager(), token, new java.util.HashMap<>(), colony.getWorld().getGameTime(), 2);
        final var waiting = type.getDeclaredField("leftOpen");
        final var hopeless = type.getDeclaredField("unconjurable");
        waiting.setAccessible(true);
        hopeless.setAccessible(true);
        final var held = (java.util.Map<?, ?>) waiting.get(provider);
        final var permanent = (java.util.Map<?, ?>) hopeless.get(provider);
        test.assertTrue(held.values().stream().anyMatch(value -> ((java.util.Set<?>) value).contains(token))
          && permanent.values().stream().noneMatch(value -> ((java.util.Set<?>) value).contains(token)),
          "A temporary tool-progression hold must remain retryable, not enter the permanent unsupported cache");
        return provider;
    }

    private static ItemStack assistedChoice(final IColony colony, final com.minecolonies.api.colony.requestsystem.request.IRequest<?> request)
      throws ReflectiveOperationException
    {
        final var method = Class.forName("com.backwards.colonyautopilot.ProvidenceSweep").getDeclaredMethod("conjureStackFor", IColony.class,
          com.minecolonies.api.colony.requestsystem.request.IRequest.class,
          com.minecolonies.api.colony.requestsystem.requestable.IDeliverable.class, int.class, java.util.function.Predicate.class);
        method.setAccessible(true);
        return (ItemStack) method.invoke(null, colony, request, request.getRequest(), 2, null);
    }

    private static boolean allowed(final IColony colony, final ItemStack stack) throws ReflectiveOperationException
    {
        final var method = Class.forName("com.backwards.colonyautopilot.ToolProgression").getDeclaredMethod("allows", IColony.class, ItemStack.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, colony, stack);
    }

    @SuppressWarnings("unchecked")
    private static List<Item> reserves(final IColony colony) throws ReflectiveOperationException
    {
        final var field = Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredField("economy");
        field.setAccessible(true);
        final var economy = field.get(null);
        final var method = economy.getClass().getDeclaredMethod("essentialFloors", IColony.class);
        method.setAccessible(true);
        final var floors = (java.util.Map<Item, Integer>) method.invoke(economy, colony);
        return floors.entrySet().stream().filter(entry -> entry.getValue() > 0).map(java.util.Map.Entry::getKey).toList();
    }
}
