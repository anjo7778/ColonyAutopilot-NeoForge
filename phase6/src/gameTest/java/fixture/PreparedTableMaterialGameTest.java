package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.ai.JobStatus;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.GameRules.BooleanValue;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_prepared_table")
@PrefixGameTestTemplate(false)
public final class PreparedTableMaterialGameTest {
   private static final String BASE = "com.backwards.colonyautopilot.";
   private static final Set<Item> PRODUCTS = Set.of(Items.COBBLESTONE_STAIRS, Items.SPRUCE_DOOR, Items.BOOKSHELF);

   static void paidPlanksPreserveStairRequest(GameTestHelper test) {
      open(test, Mode.BOARDS, 0);
   }

   static void charcoalForTorchesCannotBlockKitchenFirewood(GameTestHelper test) {
      open(test, Mode.KITCHEN, 0);
   }

   @GameTest(template = "colony", batch = "prepared_table_native_bill", timeoutTicks = 20000)
   public static void firstUniversityUsesRealCourierIngredientsAndFullPaidTableBatches(GameTestHelper test) {
      open(test, PreparedTableMaterialGameTest.Mode.PAID, 0);
   }

   @GameTest(template = "colony", batch = "prepared_table_authority", timeoutTicks = 12000)
   public static void withdrawnUniversityCannotSpendLocalIngredientsAfterTheHelperWalks(GameTestHelper test) {
      open(test, PreparedTableMaterialGameTest.Mode.AUTHORITY, 0);
   }

   @GameTest(template = "colony", batch = "prepared_table_underfunded", timeoutTicks = 20000)
   public static void missingBooksRemainUnpaidAfterOtherNativeBatchesFinish(GameTestHelper test) {
      open(test, PreparedTableMaterialGameTest.Mode.MISSING_BOOKS, 0);
   }

   @GameTest(template = "colony", batch = "prepared_table_anvil", timeoutTicks = 18000)
   public static void anvilForSmithingUsesPaidNativeTableAndDelivery(GameTestHelper test) {
      open(test, Mode.ANVIL, 0);
   }

   @GameTest(template = "colony", batch = "prepared_table_warehouse_anvil", timeoutTicks = 18000)
   public static void anvilForSmithingRequestsWarehouseIronBeforeCrafting(GameTestHelper test) {
      open(test, Mode.WAREHOUSE_ANVIL, 0);
   }

   @GameTest(template = "colony", batch = "prepared_home_campfire", timeoutTicks = 15000)
   public static void residenceUsesUnreservedCoalForItsActualCampfire(GameTestHelper test) {
      open(test, Mode.CAMPFIRE, 0);
   }

   @GameTest(template = "colony", batch = "prepared_tavern_decor", timeoutTicks = 15000)
   public static void tavernUsesRealSticksAndPlanksForItsBarrels(GameTestHelper test) {
      open(test, Mode.BARRELS, 0);
   }

   @GameTest(template = "colony", batch = "prepared_smith_dirt", timeoutTicks = 15000)
   public static void smithPaysTwoGravelAndTwoDirtPerFourCoarseDirt(GameTestHelper test) {
      open(test, Mode.DIRT, 0);
   }

   @GameTest(template = "colony", batch = "warehouse_mine_kit", timeoutTicks = 12000)
   public static void stalledMineUsesWarehouseStoneForTheNextKit(GameTestHelper test) {
      open(test, Mode.STORED_STONE, 0);
   }

   @GameTest(template = "colony", batch = "warehouse_smith_lesson", timeoutTicks = 2000)
   public static void emptySmithLearnsPickaxeWithWarehouseCobblestone(GameTestHelper test) {
      open(test, Mode.SMITH_LESSON, 0);
   }

   private static void open(GameTestHelper test, PreparedTableMaterialGameTest.Mode mode, int tries) {
      ServerLevel level = test.getLevel();
      BlockPos center = test.absolutePos(new BlockPos(120000 + mode.ordinal() * 256, 80, 16));
      ArrayList<ChunkPos> tickets = new ArrayList<>();
      boolean active = true;

      for (int x = center.getX() - 48 >> 4; x <= center.getX() + 48 >> 4; x++) {
         for (int z = center.getZ() - 48 >> 4; z <= center.getZ() + 48 >> 4; z++) {
            level.getChunk(x, z);
            level.setChunkForced(x, z, true);
            tickets.add(new ChunkPos(x, z));
            active &= level.isPositionEntityTicking(new BlockPos(x * 16 + 8, center.getY(), z * 16 + 8));
         }
      }

      if (StructurePacks.getStructurePack("Caledonia") != null && active) {
         try {
            scene(test, center, tickets, mode);
         } catch (Throwable failure) {
            throw fail(failure);
         }
      } else {
         test.assertTrue(tries < 200, "Native table fixture chunks did not become entity ticking");
         test.runAfterDelay(5L, () -> open(test, mode, tries + 1));
      }
   }

   private static void scene(GameTestHelper test, BlockPos center, List<ChunkPos> tickets, PreparedTableMaterialGameTest.Mode mode) throws Exception {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "PreparedTable"));
      owner.setPos(Vec3.atBottomCenterOf(center));
      owner.setInvulnerable(true);
      level.addNewPlayer(owner);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Paid University table bill", "Caledonia");
      test.assertTrue(colony != null, "Native colony creation failed");
      boolean daylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
      AtomicBoolean closed = new AtomicBoolean();
      final Runnable close = () -> {
         if (closed.compareAndSet(false, true)) {
            try {
               IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            } finally {
               owner.discard();
               tickets.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
               ((BooleanValue)level.getGameRules().getRule(GameRules.RULE_DAYLIGHT)).set(daylight, level.getServer());
            }
         }
      };
      test.testInfo.addListener(new GameTestListener() {
         public void testStructureLoaded(GameTestInfo info) {
         }

         public void testPassed(GameTestInfo info, GameTestRunner runner) {
            close.run();
         }

         public void testFailed(GameTestInfo info, GameTestRunner runner) {
            close.run();
         }

         public void testAddedForRerun(GameTestInfo a, GameTestInfo b, GameTestRunner runner) {
            close.run();
         }
      });

      try {
         NativeCoordinatedSiteGameTests.prepareGround(test, colony, center);

         for (BlockPos at : BlockPos.betweenClosed(center.offset(-48, 0, -48), center.offset(48, 7, 48))) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
         }

         ((BooleanValue)level.getGameRules().getRule(GameRules.RULE_DAYLIGHT)).set(false, level.getServer());
         level.setDayTime(2400L);

         for (String key : List.of(
            "growth.enabled",
            "autoupgrade.enabled",
            "growth.expansion",
            "research.autoResearch",
            "providence.enabled",
            "workshops.warehouseStock",
            "workshops.teachRecipes",
            "cooperation.enabled",
            "workforce.enabled",
            "tweaks.villageGolem"
         )) {
            setting(test, colony, key, "false");
         }

         for (String key : List.of(
            "planning.realisticProgression",
            "planning.hutProcurement",
            "planning.constructionPreflight",
            "growth.needsDriven",
            "production.enabled",
            "production.discoverRecipes",
            "strategy.allowSpending",
            "strategy.allowUpgrades"
         )) {
            setting(test, colony, key, "true");
         }

         setting(test, colony, "strategy.mode", "auto");
         IBuilding hall = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 1);
         BoolSetting moveIn = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (moveIn.getValue()) {
            moveIn.trigger();
         }

         IBuilding warehouse = NativeStrategicGovernorGameTests.hut(
            test, colony, ModBlocks.blockHutWareHouse, center.west(30), "craftsmanship/storage/warehouse", 1
         );
         ArrayList<BuildingBuilder> builders = new ArrayList<>();
         LinkedHashMap<BlockPos, BlockPos> racks = new LinkedHashMap<>();

         for (BlockPos offset : List.of(new BlockPos(-18, 0, -12), new BlockPos(12, 0, -12), new BlockPos(12, 0, 12))) {
            BuildingBuilder builder = (BuildingBuilder)NativeStrategicGovernorGameTests.hut(
               test, colony, ModBlocks.blockHutBuilder, center.offset(offset), "fundamentals/builder", 1
            );
            builder.setCorners(builder.getID().offset(-4, -1, -4), builder.getID().offset(4, 3, 4));
            builder.getTileEntity().setSchematicCorners(builder.getID().offset(-4, -1, -4), builder.getID().offset(4, 3, 4));
            BlockPos rack = builder.getID().south(3);
            level.setBlockAndUpdate(rack, ModBlocks.blockRack.defaultBlockState());
            builder.registerBlockPosition(level.getBlockState(rack), rack, level);
            level.setBlockAndUpdate(rack.east(), Blocks.CRAFTING_TABLE.defaultBlockState());
            NativeStrategicGovernorGameTests.staff(
               test, colony, builder, (WorkerBuildingModule)builder.getModule(WorkerBuildingModule.class), center.offset(30, 0, -35 + builders.size() * 2)
            );
            ICitizenData citizen = (ICitizenData)builder.getAllAssignedCitizen().iterator().next();
            citizen.setJobStatus(JobStatus.STUCK);
            ((AbstractEntityCitizen)citizen.getEntity().orElseThrow()).setNoAi(true);
            builders.add(builder);
            racks.put(builder.getID(), rack);
         }

         ArrayList<ICitizenData> couriers = new ArrayList<>();

         for (int i = 0; i < 2; i++) {
            IBuilding depot = NativeStrategicGovernorGameTests.hut(
               test, colony, ModBlocks.blockHutDeliveryman, center.offset(-25, 0, 8 + i * 10), "craftsmanship/storage/deliveryman", 1
            );
            NativeStrategicGovernorGameTests.staff(test, colony, depot, (WorkerBuildingModule)depot.getModule(WorkerBuildingModule.class), depot.getID().west());
            ICitizenData courier = (ICitizenData)depot.getAllAssignedCitizen().iterator().next();
            ((AbstractEntityCitizen)courier.getEntity().orElseThrow()).setNoAi(true);
            test.assertTrue(
               ((CourierAssignmentModule)warehouse.getModule(CourierAssignmentModule.class)).assignCitizen(courier),
               "Native Warehouse must accept both real Couriers"
            );
            couriers.add(courier);
         }

         boolean housing = mode == Mode.CAMPFIRE || mode == Mode.BARRELS || mode == Mode.DIRT;
         if (mode == Mode.DIRT) {
            // Component test only. The unassisted growth worlds earn this effect.
            NativeWorkshopTeamsGameTests.unlock(colony, "hittingiron", ModBlocks.blockHutBlacksmith);
         }
         if (housing) {
            // Leave real return space in addition to the large native bill.
            // A full Warehouse hut alone can strand a courier's personal bread.
            warehouse.setCorners(warehouse.getID().offset(-4, -1, -4), warehouse.getID().offset(4, 3, 4));
            warehouse.getTileEntity().setSchematicCorners(warehouse.getID().offset(-4, -1, -4), warehouse.getID().offset(4, 3, 4));
            var overflow = warehouse.getID().east(2);
            level.setBlockAndUpdate(overflow, ModBlocks.blockRack.defaultBlockState());
            warehouse.registerBlockPosition(level.getBlockState(overflow), overflow, level);
            test.assertTrue(warehouse.getContainers().contains(overflow), "A paid delivery needs a registered receiving rack");
            setting(test, colony, "strategy.allowHousing", "true");
            NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutUniversity,
               center.offset(29, 0, -19), "education/university", 1);
         }
         IBuilding university = NativeStrategicGovernorGameTests.hut(
            test, colony, !housing ? ModBlocks.blockHutUniversity : mode == Mode.DIRT ? ModBlocks.blockHutBlacksmith : mode == Mode.CAMPFIRE ? ModBlocks.blockHutHome : ModBlocks.blockHutTavern,
            center.offset(24, 1, 25), !housing ? "education/university" : mode == Mode.DIRT ? "craftsmanship/metallurgy/blacksmith" : mode == Mode.CAMPFIRE ? "fundamentals/residence" : "fundamentals/tavern", 0
         );
         ICitizenData helper = colony.getCitizenManager().createAndRegisterCivilianData();
         colony.getCitizenManager().spawnOrCreateCivilian(helper, level, List.of(warehouse.getID().south()), true);
         AbstractEntityCitizen actor = (AbstractEntityCitizen)helper.getEntity().orElseThrow();
         actor.setNoAi(true);
         actor.setPos(Vec3.atBottomCenterOf(warehouse.getID().south()));
         actor.setOnGround(true);

         for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            for (int slot = 0; slot < citizen.getInventory().getSlots(); slot++) {
               citizen.getInventory().setStackInSlot(slot, ItemStack.EMPTY);
            }

            citizen.setSaturation(20.0);
            citizen.getInventory().setStackInSlot(0, new ItemStack(Items.BREAD, 16));
         }

         for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            for (BlockPos at : positions(building)) {
               if (level.getBlockEntity(at) instanceof TileEntityRack rack) {
                  for (int slot = 0; slot < rack.getInventory().getSlots(); slot++) {
                     rack.getInventory().setStackInSlot(slot, ItemStack.EMPTY);
                  }
               }
            }
         }

         ItemStack sentinel = new ItemStack(Items.STICK);
         sentinel.set(DataComponents.CUSTOM_NAME, Component.literal("Unspent survey marker"));

         for (BlockPos at : racks.values()) {
            ((TileEntityRack)level.getBlockEntity(at)).getInventory().setStackInSlot(26, sentinel.copy());
         }

         excludeOtherUpgrades(colony, List.of(ModBlocks.blockHutTownHall, ModBlocks.blockHutWareHouse, ModBlocks.blockHutDeliveryman));
         Field field = Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredField("economy");
         field.setAccessible(true);
         Object economy = field.get(null);
         Field construction = economy.getClass().getDeclaredField("construction");
         construction.setAccessible(true);
         PreparedTableMaterialGameTest.Scene s = new PreparedTableMaterialGameTest.Scene(
            test,
            colony,
            center,
            warehouse,
            university,
            List.copyOf(builders),
            List.copyOf(couriers),
            actor,
            construction.get(economy),
            close,
            mode,
            racks,
            sentinel
         );
         if (mode == Mode.BOARDS) {
            var stock = ((TileEntityRack)level.getBlockEntity(warehouse.getID())).getInventory();
            put(test, stock, new ItemStack(Items.SPRUCE_LOG, 64));
            method("HutRecipeProcurement", "stockChanged", IColony.class).invoke(null, colony);
            var prior = builders.getFirst().createRequest(new StackList(List.of(new ItemStack(Items.SPRUCE_PLANKS)),
                  true, true, false, ItemStack.EMPTY, "Autopilot hut ingredients / minecraft:spruce_stairs", 6, 1, 0), true);
            var feed = method("HutRecipeProcurement", "requestIngredients", IColony.class, IBuilding.class, List.class, ItemStack.class);
            var boards = new ItemStack(Items.SPRUCE_PLANKS);
            var logs = List.of(new ItemStack(Items.SPRUCE_LOG, 4));
            setting(test, colony, "strategy.allowSpending", "false");
            var denied = feed.invoke(null, colony, builders.getLast(), logs, boards);
            setting(test, colony, "strategy.allowSpending", "true");
            var cycle = feed.invoke(null, colony, builders.getLast(), List.of(new ItemStack(Items.SPRUCE_STAIRS)), boards);
            observeNativeInputs(s);
            test.assertTrue(s.roots.size() == 1 && s.roots.contains(prior.toString()) && cycle.toString().contains("cycle")
                  && !denied.toString().startsWith("requested"), "Disabled spending and cycles must leave only stairs. " + denied + " / " + cycle);
            var next = feed.invoke(null, colony, builders.getLast(), logs, boards);
            var again = feed.invoke(null, colony, builders.getFirst(), logs, boards);
            s.roots.clear();
            observeNativeInputs(s);
            test.assertTrue(s.roots.size() == 2 && s.roots.contains(prior.toString()) && next.toString().startsWith("requested 4")
                  && again.toString().startsWith("waiting for the existing") && inventoryCounts(stock).getOrDefault(Items.SPRUCE_LOG, 0) == 64,
                  "One paid log trip must leave the stair root and warehouse stock intact. " + next + " / " + again + " / " + s.roots);
            test.succeed();
         } else if (mode == Mode.KITCHEN) {
            var stock = ((TileEntityRack)level.getBlockEntity(warehouse.getID())).getInventory();
            put(test, stock, new ItemStack(Items.OAK_LOG, 64));
            method("HutRecipeProcurement", "stockChanged", IColony.class).invoke(null, colony);
            var prior = builders.getFirst().createRequest(new StackList(List.of(new ItemStack(Items.CHARCOAL)),
                  true, true, false, ItemStack.EMPTY, "Autopilot hut ingredients / minecraft:torch", 1, 1, 0), true);
            observeNativeInputs(s);
            test.assertTrue(s.roots.size() == 1 && s.roots.contains(prior.toString()), "Need exactly one open torch ingredient request");
            var feed = method("HutRecipeProcurement", "requestKitchenInput", IColony.class, IBuilding.class, ItemStack.class, ItemStack.class);
            var wood = new ItemStack(Items.OAK_LOG, 16);
            var charcoal = new ItemStack(Items.CHARCOAL);
            var next = feed.invoke(null, colony, builders.getLast(), wood, charcoal);
            var duplicate = feed.invoke(null, colony, builders.getLast(), wood, charcoal);
            s.roots.clear();
            observeNativeInputs(s);
            test.assertTrue(s.roots.size() == 2 && s.roots.contains(prior.toString()) && next.toString().startsWith("requested 16")
                  && duplicate.toString().startsWith("waiting for the existing") && inventoryCounts(stock).getOrDefault(Items.OAK_LOG, 0) == 64,
                  "Kitchen must request wood once, preserve torch order and await delivery. " + next + " / " + duplicate + " / " + s.roots);
            test.succeed();
         } else if (mode == Mode.SMITH_LESSON) {
            var mine = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutMiner,
                  center.north(14), "fundamentals/miner", 1);
            NativeStrategicGovernorGameTests.staff(test, colony, mine, mine.getModule(WorkerBuildingModule.class), mine.getID().south());
            var miner = mine.getAllAssignedCitizen().iterator().next();
            var demand = new com.minecolonies.api.colony.requestsystem.requestable.Tool(
                  com.minecolonies.api.equipment.ModEquipmentTypes.pickaxe.get(), 1, 1);
            mine.createRequest(miner, demand, false);
            NativeWorkshopTeamsGameTests.unlock(colony, "hittingiron", ModBlocks.blockHutBlacksmith);
            var smith = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutBlacksmith,
                  center.east(20), "craftsmanship/metallurgy/blacksmith", 1);
            NativeStrategicGovernorGameTests.staff(test, colony, smith, smith.getModule(WorkerBuildingModule.class), smith.getID().south());
            var warehouseRack = ((TileEntityRack)level.getBlockEntity(warehouse.getID())).getInventory();
            put(test, warehouseRack, new ItemStack(Items.COBBLESTONE, 192));
            put(test, warehouseRack, new ItemStack(Items.STICK, 32));
            method("HutRecipeProcurement", "stockChanged", IColony.class).invoke(null, colony);
            var fieldWorkshops = economy.getClass().getDeclaredField("workshops");
            fieldWorkshops.setAccessible(true);
            var workshops = fieldWorkshops.get(economy);
            var review = method(workshops.getClass(), "reviewStrandedWorkshopRequests", IColony.class);
            review.invoke(workshops, colony);
            var module = smith.getModule(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBlacksmith.CraftingModule.class);
            var recipes = IColonyManager.getInstance().getRecipeManager();
            var picks = module.getRecipes().stream().map(recipes::getRecipe)
                  .filter(recipe -> recipe != null && recipe.getPrimaryOutput().is(Items.STONE_PICKAXE)).toList();
            test.assertTrue(picks.size() == 1 && picks.getFirst().getCleanedInput().stream()
                  .filter(input -> input.getItemStack().is(Items.COBBLESTONE)).mapToInt(input -> input.getAmount()).sum() == 3,
                  "The only pickaxe lesson must use three available cobblestone, with no blackstone required");
            test.assertTrue(inventoryCounts(warehouseRack).getOrDefault(Items.COBBLESTONE, 0) == 192,
                  "Only a physical craft may consume the stone");
            test.succeed();
         } else if (mode == Mode.STORED_STONE) {
            setting(test, colony, "strategy.allowPlacement", "false");
            setting(test, colony, "growth.enabled", "true");
            level.setBlockAndUpdate(hall.getID().east(), Blocks.CRAFTING_TABLE.defaultBlockState());
            var local = ((TileEntityRack)level.getBlockEntity(hall.getID())).getInventory();
            put(test, local, new ItemStack(Items.OAK_PLANKS, 7));
            put(test, local, new ItemStack(Items.STICK, 2));
            put(test, local, new ItemStack(Items.WOODEN_PICKAXE));
            put(test, ((TileEntityRack)level.getBlockEntity(warehouse.getID())).getInventory(), new ItemStack(Items.COBBLESTONE, 192));
            method("HutRecipeProcurement", "stockChanged", IColony.class).invoke(null, colony);
            actor.setPos(Vec3.atBottomCenterOf(hall.getID().south()));
            actor.setNoAi(false);
            for (var courier : couriers) { courier.getEntity().orElseThrow().setNoAi(false); }
            test.runAfterDelay(1L, () -> followStone(s, local, false, ""));
         } else if (mode == Mode.ANVIL || mode == Mode.WAREHOUSE_ANVIL) {
            setting(test, colony, "strategy.allowPlacement", "false");
            setting(test, colony, "growth.enabled", "true");
            var rack = (TileEntityRack) level.getBlockEntity(racks.get(builders.getFirst().getID()));
            var source = mode == Mode.ANVIL ? rack : (TileEntityRack) level.getBlockEntity(warehouse.getID());
            put(test, source.getInventory(), new ItemStack(Items.IRON_INGOT, 31));
            method("HutRecipeProcurement", "stockChanged", IColony.class).invoke(null, colony);
            actor.setPos(Vec3.atBottomCenterOf(rack.getBlockPos().south(2)));
            actor.setNoAi(false);
            for (var courier : couriers) { courier.getEntity().orElseThrow().setNoAi(false); }
            test.runAfterDelay(1L, () -> followAnvil(s, false, false, ""));
         } else {
            test.runAfterDelay(5L, () -> forecast(s, 0));
         }
      } catch (Throwable failure) {
         close.run();
         throw failure instanceof Exception e ? e : new IllegalStateException(failure);
      }
   }

   private static void followStone(Scene s, IItemHandler local, boolean carried, String last) {
      try {
         s.elapsed++;
         boolean cargo = carried || s.couriers.stream().anyMatch(c -> inventoryCounts(c.getInventory()).getOrDefault(Items.COBBLESTONE, 0) > 0);
         var mine = new ItemStack(ModBlocks.blockHutMiner);
         if (s.elapsed % 20 == 1) {
            last = String.valueOf(method("HutRecipeProcurement", "procure", IColony.class, ServerLevel.class, ItemStack.class,
               com.backwards.colonyautopilot.api.AddonApi.Region.class).invoke(null, s.colony, s.level, mine, null));
            s.test.assertTrue(!last.contains("surface stone"), "The Town Hall has an authorized Warehouse before any search for stone");
            if (inventoryCounts(local).getOrDefault(mine.getItem(), 0) == 1) {
               var all = totals(s);
               s.test.assertTrue(cargo && all.getOrDefault(Items.COBBLESTONE, 0) == 191
                     && all.getOrDefault(Items.OAK_PLANKS, 0) == 0 && all.getOrDefault(Items.WOODEN_PICKAXE, 0) == 0
                     && all.getOrDefault(Items.STICK, 0) == 3,
                  "A courier must move the actual stone. Spend 7 planks, 2 sticks and a pick, preserving all three survey markers.");
               LogUtils.getLogger().info("[MINE KIT] courier delivered stone and Town Hall paid the complete kit at tick {}", s.elapsed);
               s.test.succeed();
               return;
            }
         }
         s.test.assertTrue(s.elapsed < 9000, "Mine kit stalled " + last + " local=" + inventoryCounts(local));
         String status = last;
         s.test.runAfterDelay(1L, () -> followStone(s, local, cargo, status));
      } catch (Throwable error) {
         s.close.run();
         throw fail(error);
      }
   }

   // Component boundary: exercise an already selected, unpaid anvil cost.
   // This does not start or award research, or count as a growth run.
   private static void followAnvil(Scene s, boolean crafted, boolean carried, String previous) {
      try {
         s.elapsed++;
         var all = totals(s);
         int anvils = all.getOrDefault(Items.ANVIL, 0);
         int blocks = all.getOrDefault(Items.IRON_BLOCK, 0);
         s.test.assertTrue(all.getOrDefault(Items.IRON_INGOT, 0) + blocks * 9 + anvils * 31 == 31,
            "A study anvil must conserve every ingot through crafting and native transport");
         boolean made = crafted || s.racks.values().stream().anyMatch(at ->
            inventoryCounts(((TileEntityRack)s.level.getBlockEntity(at)).getInventory()).getOrDefault(Items.ANVIL, 0) == 1);
         boolean cargo = carried || s.couriers.stream().anyMatch(person -> inventoryCounts(person.getInventory()).getOrDefault(Items.ANVIL, 0) == 1);
         if (s.couriers.stream().anyMatch(person -> inventoryCounts(person.getInventory()).getOrDefault(Items.IRON_INGOT, 0) > 0)) {
            s.sawIron = true;
         }
         if (inventoryCounts(s.warehouse.getItemHandlerCap()).getOrDefault(Items.ANVIL, 0) == 1) {
            s.test.assertTrue(s.mode == Mode.ANVIL || s.sawIron, "The Warehouse iron must travel in a real courier inventory");
            s.test.assertTrue(made && cargo, "A real Courier must collect the exact paid Builder output");
            s.test.succeed();
            return;
         }
         String status = previous;
         if (s.elapsed % 20 == 0) {
            status = String.valueOf(method("HutRecipeProcurement", "prepareResearchAnvil", IColony.class, ServerLevel.class)
               .invoke(null, s.colony, s.level));
         }
         if (s.elapsed % 400 == 0) {
            LogUtils.getLogger().info("[PAID ANVIL] tick={} blocks={} crafted={} carried={} status={} priority={}",
               s.elapsed, blocks, made, cargo, status, s.builders.getFirst().getPickUpPriority());
         }
         s.test.assertTrue(s.elapsed < 12000, "Anvil did not reach warehouse. Last review " + status);
         final String last = status;
         s.test.runAfterDelay(1L, () -> followAnvil(s, made, cargo, last));
      } catch (Throwable failure) { throw fail(failure); }
   }

   private static void forecast(PreparedTableMaterialGameTest.Scene s, int polls) {
      try {
         refresh(s);
         method(s.preflight.getClass(), "tick").invoke(s.preflight);
         List<ItemStack> bill = bill(s, s.university);
         boolean ready = !bill.isEmpty();

         for (BuildingBuilder builder : s.builders) {
            ready &= !bill(s, builder).isEmpty();
         }

         if (!ready) {
            s.test.assertTrue(polls < 500, "Four real native forecasts did not finish");
            s.test.runAfterDelay(5L, () -> forecast(s, polls + 1));
         } else {
            IItemHandlerModifiable warehouse = ((TileEntityRack)s.level.getBlockEntity(s.warehouse.getID())).getInventory();

            if (s.mode == Mode.CAMPFIRE || s.mode == Mode.BARRELS || s.mode == Mode.DIRT) {
               prepareShelter(s, bill, warehouse);
               return;
            }
            for (ItemStack stack : bill) {
               if (PRODUCTS.contains(stack.getItem())) {
                  s.debt.merge(stack.getItem(), stack.getCount(), Integer::sum);
               } else {
                  put(s.test, warehouse, stack);
               }
            }

            s.test
               .assertTrue(
                  s.debt.equals(Map.of(Items.COBBLESTONE_STAIRS, 2, Items.SPRUCE_DOOR, 2, Items.BOOKSHELF, 1)),
                  "The installed native University must expose the observed 2-stair/2-door/1-bookshelf tail: " + s.debt
               );
            put(s.test, warehouse, new ItemStack(Items.OAK_PLANKS, 12));
            put(s.test, warehouse, new ItemStack(Items.SPRUCE_PLANKS, 12));
            if (s.mode != PreparedTableMaterialGameTest.Mode.MISSING_BOOKS) {
               put(s.test, warehouse, new ItemStack(Items.BOOK, 3));
            }

            put(
               s.test,
               s.guard ? ((TileEntityRack)s.level.getBlockEntity(s.racks.get(s.builders.getFirst().getID()))).getInventory() : warehouse,
               new ItemStack(Items.COBBLESTONE, 6)
            );
            method("HutRecipeProcurement", "stockChanged", IColony.class).invoke(null, s.colony);
            refresh(s);
            List<ItemStack> missing = shortages(s);
            s.test
               .assertTrue(
                  missing.size() == 3 && missing.stream().allMatch(stackx -> s.debt.getOrDefault(stackx.getItem(), 0) == stackx.getCount()),
                  "Only the three declared products may remain unpaid after finite seed funding: " + missing
               );
            s.initial.putAll(totals(s));
            s.initialDelivered = s.colony.getStatisticsManager().getStatTotal("items_delivered");

            for (ICitizenData citizen : s.colony.getCitizenManager().getCitizens()) {
               s.last.put(citizen.getId(), ((AbstractEntityCitizen)citizen.getEntity().orElseThrow()).position());
            }

            s.tripStart = s.actor.position();
            setting(s.test, s.colony, "growth.enabled", "true");
            setting(s.test, s.colony, "autoupgrade.enabled", "true");
            if (s.guard) {
               verifyWorkforceRefusals(s);
               shield(s, true);
               supply(s);
               s.test.assertTrue(s.initial.equals(totals(s)), "A protected University cannot spend even locally funded ingredients");
               shield(s, false);
            }

            if (s.mode == PreparedTableMaterialGameTest.Mode.MISSING_BOOKS) {
               s.test.assertTrue(s.initial.getOrDefault(Items.BOOK, 0) == 0, "The underfunded input has no books at any real source");
            }

            s.actor.setNoAi(false);

            for (ICitizenData courier : s.couriers) {
               ((AbstractEntityCitizen)courier.getEntity().orElseThrow()).setNoAi(false);
            }

            s.audit = FoundingMovementAudit.start(s.test, s.colony, true, "preorder-table-" + s.mode.name().toLowerCase(Locale.ROOT).replace('_', '-'));
            s.audit.onObservedTick(ignored -> tick(s));
         }
      } catch (Throwable failure) {
         s.close.run();
         throw fail(failure);
      }
   }

   private static void prepareShelter(Scene s, List<ItemStack> bill, IItemHandlerModifiable warehouse) throws Exception {
      Item product = s.mode == Mode.DIRT ? Items.COARSE_DIRT : s.mode == Mode.CAMPFIRE ? Items.CAMPFIRE :
         BuiltInRegistries.ITEM.get(ResourceLocation.parse("domum_ornamentum:blockbarreldeco_onside"));
      int owed = 0;
      for (var stack : bill) {
         if (stack.is(product)) { owed += stack.getCount(); }
         else if (!stack.is(Items.COBBLESTONE)) { put(s.test, warehouse, stack); }
      }
      s.test.assertTrue(owed > 0, "The actual building blueprint must call for the tested component");
      if (s.mode == Mode.DIRT) {
         s.test.assertTrue(owed == 52, "Caledonia smith requires 52 coarse dirt");
         // Keep the bulk soil reserve intact so a separate surface gathering
         // job cannot change the ingredient total while a parcel is in transit.
         put(s.test, warehouse, new ItemStack(Items.DIRT, 64));
         put(s.test, warehouse, new ItemStack(Items.DIRT, 26));
         put(s.test, warehouse, new ItemStack(Items.GRAVEL, 26));
      } else if (s.mode == Mode.CAMPFIRE) {
         put(s.test, warehouse, new ItemStack(Items.COAL, owed));
         put(s.test, warehouse, new ItemStack(Items.BIRCH_LOG, 3 * owed));
      } else {
         put(s.test, warehouse, new ItemStack(Items.BIRCH_PLANKS, 3 * owed));
      }
      if (s.mode != Mode.DIRT) put(s.test, warehouse, new ItemStack(Items.STICK, (s.mode == Mode.CAMPFIRE ? 3 : 6) * owed));
      s.initial.putAll(totals(s));
      method("HutRecipeProcurement", "stockChanged", IColony.class).invoke(null, s.colony);
      setting(s.test, s.colony, "growth.enabled", "true");
      setting(s.test, s.colony, "autoupgrade.enabled", "true");
      s.actor.setNoAi(false);
      for (var courier : s.couriers) { courier.getEntity().orElseThrow().setNoAi(false); }
      followShelter(s, product, owed, false, "");
   }

   private static void followShelter(Scene s, Item product, int owed, boolean carried, String last) {
      try {
         s.elapsed++;
         boolean cargo = carried || s.couriers.stream().anyMatch(c -> inventoryCounts(c.getInventory()).getOrDefault(s.mode == Mode.DIRT ? Items.GRAVEL : Items.STICK, 0) > 0);
         if (s.elapsed % 20 == 1) {
            refresh(s);
            method(s.preflight.getClass(), "tick").invoke(s.preflight);
            last = supply(s);
            var all = totals(s);
            int made = all.getOrDefault(product, 0);
            int sticks = s.initial.getOrDefault(Items.STICK, 0) - all.getOrDefault(Items.STICK, 0);
            if (s.mode == Mode.DIRT) {
               for (Item material : List.of(Items.DIRT, Items.GRAVEL)) {
                  int spent = s.initial.getOrDefault(material, 0) - all.getOrDefault(material, 0);
                  s.test.assertTrue(made <= owed && made % 4 == 0 && spent * 2 == made, "Unpaid coarse dirt from " + material + " at " + s.elapsed + " spent=" + spent + " made=" + made + " initial=" + s.initial.get(material) + " totals=" + all + " last=" + last);
               }
            } else s.test.assertTrue(sticks == made * (s.mode == Mode.CAMPFIRE ? 3 : 6) && made <= owed,
               "Every output must pay its exact registered stick cost");
            if (s.mode == Mode.CAMPFIRE) {
               s.test.assertTrue(all.getOrDefault(Items.COAL, 0) + made == owed, "Fuel must be conserved");
            }
            if (made == owed) {
               s.test.assertTrue(cargo && s.colony.getWorkManager().getWorkOrders().isEmpty(),
                  "Deliver the building inputs physically and retain the unpaid stone gate");
               LogUtils.getLogger().info("[SHELTER] {} paid {} at tick {}", s.mode, made, s.elapsed);
               s.test.succeed();
               return;
            }
            if (s.elapsed % 500 == 1) {
               var stacks = s.builders.stream().map(b -> inventoryCounts(b.getItemHandlerCap())).toList();
               var requests = s.builders.stream().flatMap(b -> b.getOpenRequestsByRequestableType().values().stream())
                  .flatMap(Collection::stream).map(t -> s.colony.getRequestManager().getRequestForToken(t))
                  .filter(java.util.Objects::nonNull).map(r -> r.getState() + " " + r.getShortDisplayString().getString()).toList();
               var carriers = s.couriers.stream().map(c -> c.getId() + "@" + c.getEntity().orElseThrow().blockPosition()
                  + " " + inventoryCounts(c.getInventory()) + " " + ((com.minecolonies.core.colony.jobs.JobDeliveryman)c.getJob()).getTaskQueue()
                  + " " + c.getJob().getWorkerAI().getState() + " " + ((com.minecolonies.core.entity.citizen.EntityCitizen)c.getEntity().orElseThrow()).getCitizenAI().getState()).toList();
               LogUtils.getLogger().info("[SHELTER] {} tick {} made {} of {} status {} stations {} orders {} carriers {}",
                  s.mode, s.elapsed, made, owed, last, stacks, requests, carriers);
            }
         }
         s.test.assertTrue(s.elapsed < 11000, "Shelter table did not settle " + product + " · " + last);
         String action = last;
         s.test.runAfterDelay(1L, () -> followShelter(s, product, owed, cargo, action));
      } catch (Throwable error) {
         s.close.run();
         throw fail(error);
      }
   }

   private static void tick(PreparedTableMaterialGameTest.Scene s) {
      if (!s.done) {
         try {
            s.elapsed++;

            for (ICitizenData citizen : s.colony.getCitizenManager().getCitizens()) {
               AbstractEntityCitizen entity = (AbstractEntityCitizen)citizen.getEntity().orElseThrow();
               Vec3 before = s.last.put(citizen.getId(), entity.position());
               double step = before == null ? 0.0 : before.distanceTo(entity.position());
               if (entity == s.actor) {
                  s.walked += step;
               }

               if (s.couriers.contains(citizen)) {
                  s.courierWalked += step;
               }

               s.test
                  .assertTrue(
                     citizen.getJob() == s.jobs.get(citizen) && citizen.getWorkBuilding() == s.workplaces.get(citizen),
                     "Paid table preparation must preserve native assignments"
                  );
            }

            if (s.elapsed % 10 == 0) {
               s.action = supply(s);
            }

            if (s.elapsed % 100 == 0) {
               refresh(s);
               method(s.preflight.getClass(), "tick").invoke(s.preflight);
            }

            observeNativeInputs(s);
            Map<Item, Integer> now = totals(s);
            int stairs = now.getOrDefault(Items.COBBLESTONE_STAIRS, 0);
            int doors = now.getOrDefault(Items.SPRUCE_DOOR, 0);
            int shelves = now.getOrDefault(Items.BOOKSHELF, 0);
            s.test
               .assertTrue(
                  stairs % 4 == 0 && stairs <= 4 && doors % 3 == 0 && doors <= 3 && shelves <= 1,
                  "A paid recipe must retain its full native output batch and stop after the finite debt"
               );
            int stoneSpent = s.initial.getOrDefault(Items.COBBLESTONE, 0) - now.getOrDefault(Items.COBBLESTONE, 0);
            int woodSpent = woodUnits(s.initial) - woodUnits(now);
            int booksSpent = s.initial.getOrDefault(Items.BOOK, 0) - now.getOrDefault(Items.BOOK, 0);
            s.test
               .assertTrue(
                  stoneSpent == stairs / 4 * 6 && woodSpent == doors / 3 * 6 + shelves * 6 && booksSpent == shelves * 3,
                  "Every table output must pay its exact real native recipe: stairs="
                     + stairs
                     + " doors="
                     + doors
                     + " shelves="
                     + shelves
                     + " spent="
                     + stoneSpent
                     + "/"
                     + woodSpent
                     + "/"
                     + booksSpent
               );

            for (BlockPos at : s.racks.values()) {
               s.test
                  .assertTrue(
                     ItemStack.matches(((TileEntityRack)s.level.getBlockEntity(at)).getInventory().getStackInSlot(26), s.sentinel),
                     "Unrelated component-bearing station stock must survive every paid batch"
                  );
            }

            boolean full = stairs >= s.debt.get(Items.COBBLESTONE_STAIRS) && doors >= s.debt.get(Items.SPRUCE_DOOR) && shelves >= s.debt.get(Items.BOOKSHELF);
            if (!full) {
               s.test
                  .assertTrue(
                     s.colony.getWorkManager().getWorkOrders().isEmpty(), "A partial paid table batch cannot bypass the complete native construction cost gate"
                  );
            }

            if (!s.guard && stairs > 0 && !full && !s.priorityObserved) {
               assertPriority(s);
            }

            if (s.guard) {
               if (s.phase == 0 && s.actor.position().distanceTo(s.tripStart) > 0.65 && stairs == 0) {
                  shield(s, true);
                  s.phase = 1;
                  s.phaseAt = s.elapsed;
               } else if (s.phase == 1 && s.elapsed - s.phaseAt >= 100) {
                  s.test
                     .assertTrue(
                        stairs == 0 && doors == 0 && shelves == 0 && stoneSpent == 0 && woodSpent == 0 && booksSpent == 0,
                        "Withdrawing the live project after walking must stop every unpaid table transaction"
                     );
                  shield(s, false);
                  refresh(s);
                  s.phase = 2;
               } else if (s.phase == 2 && stairs == 4) {
                  assertPriority(s);
                  shield(s, true);
                  s.phase = 3;
                  s.phaseAt = s.elapsed;
               } else if (s.phase == 3 && s.elapsed - s.phaseAt >= 100) {
                  s.test
                     .assertTrue(
                        stairs == 4 && doors == 0 && shelves == 0 && stoneSpent == 6,
                        "Restoration permits one full paid stair batch; renewed withdrawal stops further spending"
                     );
                  complete(s, stairs, doors, shelves, stoneSpent, woodSpent, booksSpent);
                  return;
               }
            } else if (s.mode == PreparedTableMaterialGameTest.Mode.MISSING_BOOKS && stairs == 4 && doors == 3) {
               if (s.phase == 0) {
                  s.phase = 1;
                  s.phaseAt = s.elapsed;
               }

               s.test
                  .assertTrue(
                     shelves == 0 && booksSpent == 0 && now.getOrDefault(Items.BOOK, 0) == 0,
                     "The finite missing-book input cannot manufacture the remaining Bookshelf or its ingredients"
                  );
               if (s.elapsed - s.phaseAt >= 300) {
                  assertNativeDelivery(s);
                  s.test
                     .assertTrue(
                        hold(s, s.university) != null && s.colony.getWorkManager().getWorkOrders().isEmpty(),
                        "The missing Bookshelf must still block admission after funded stairs and doors complete"
                     );
                  complete(s, stairs, doors, shelves, stoneSpent, woodSpent, booksSpent);
                  return;
               }
            } else if (full) {
               assertNativeDelivery(s);
               s.test
                  .assertTrue(
                     hold(s, s.university) == null || !s.colony.getWorkManager().getWorkOrders().isEmpty(),
                     "The unchanged full-cost gate must recognize the complete physically paid bill"
                  );
               complete(s, stairs, doors, shelves, stoneSpent, woodSpent, booksSpent);
               return;
            }

            if (s.elapsed % 400 == 0) {
               LogUtils.getLogger()
                  .info(
                     "PREORDER_TABLE progress guard={} tick={} phase={} products={}/{}/{} roots={} action={}",
                     new Object[]{s.guard, s.elapsed, s.phase, stairs, doors, shelves, s.roots.size(), s.action}
                  );
            }

            if (s.elapsed % 1000 == 0) {
               diagnostic(s);
            }

            s.test
               .assertTrue(
                  s.elapsed < (s.guard ? 10000 : 17000),
                  "Paid native preflight table supply stalled: " + s.action + " phase=" + s.phase + " products=" + stairs + "/" + doors + "/" + shelves
               );
         } catch (Throwable failure) {
            s.done = true;
            if (s.audit != null) {
               s.audit.finish();
            }

            s.close.run();
            throw fail(failure);
         }
      }
   }

   private static void observeNativeInputs(PreparedTableMaterialGameTest.Scene s) {
      IRequestManager manager = s.colony.getRequestManager();

      for (IBuilding building : s.colony.getServerBuildingManager().getBuildings().values()) {
         for (Collection<IToken<?>> tokens : building.getOpenRequestsByRequestableType().values()) {
            for (IToken<?> token : tokens) {
               IRequest<?> request = manager.getRequestForToken(token);
               if (request != null && request.getRequest() instanceof StackList list && list.getDescription().startsWith("Autopilot hut ingredients / ")) {
                  s.roots.add(token.toString());
               }
            }
         }
      }

      for (ICitizenData courier : s.couriers) {
         if (hasInput(courier.getInventory())) {
            s.courierCargo = true;
         }
      }

      for (BlockPos at : s.racks.values()) {
         if (hasInput(((TileEntityRack)s.level.getBlockEntity(at)).getInventory())) {
            s.localIngredients = true;
         }
      }
   }

   private static void assertNativeDelivery(PreparedTableMaterialGameTest.Scene s) {
      s.test
         .assertTrue(
            s.priorityObserved
               && s.walked > 3.0
               && s.courierWalked > 3.0
               && !s.roots.isEmpty()
               && s.courierCargo
               && s.localIngredients
               && s.colony.getStatisticsManager().getStatTotal("items_delivered") > s.initialDelivered,
            "Warehouse-only funding must use real native requests, Courier cargo, walking and receiving inventory"
         );
   }

   private static void diagnostic(PreparedTableMaterialGameTest.Scene s) throws Exception {
      Field field = Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredField("economy");
      field.setAccessible(true);
      Object economy = field.get(null);
      Object debt = method(economy.getClass(), "firstUniversityTable", IColony.class).invoke(economy, s.colony);
      LinkedHashMap<String, Map<Item, Integer>> stock = new LinkedHashMap<>();

      for (BuildingBuilder builder : s.builders) {
         for (BlockPos at : positions(builder)) {
            if (s.level.getBlockEntity(at) instanceof TileEntityRack rack) {
               HashMap<Item, Integer> counts = new HashMap<>();
               add(counts, rack.getInventory());
               stock.put(builder.getID().toShortString() + " / " + at.toShortString(), counts);
            }
         }
      }

      LogUtils.getLogger()
         .info(
            "PREORDER_TABLE inventory mode={} tick={} debt={} racks={} warehouse={}",
            new Object[]{s.mode, s.elapsed, debt, stock, inventoryCounts(s.warehouse.getItemHandlerCap())}
         );
      IRequestManager manager = s.colony.getRequestManager();

      for (BuildingBuilder builder : s.builders) {
         for (Collection<IToken<?>> tokens : builder.getOpenRequestsByRequestableType().values()) {
            for (IToken<?> token : tokens) {
               IRequest<?> request = manager.getRequestForToken(token);
               if (request != null && request.getRequest() instanceof StackList list && list.getDescription().startsWith("Autopilot hut ingredients / ")) {
                  LogUtils.getLogger()
                     .info(
                        "PREORDER_TABLE request tick={} destination={} state={} token={} description={} count={} options={}",
                        new Object[]{s.elapsed, builder.getID(), request.getState(), token, list.getDescription(), list.getCount(), list.getStacks()}
                     );
               }
            }
         }
      }
   }

   private static Map<Item, Integer> inventoryCounts(IItemHandler inventory) {
      HashMap<Item, Integer> counts = new HashMap<>();
      if (inventory != null) {
         add(counts, inventory);
      }

      return counts;
   }

   private static void verifyWorkforceRefusals(PreparedTableMaterialGameTest.Scene s) throws Exception {
      List<ICitizenData> people = s.colony.getCitizenManager().getCitizens().stream().filter(personx -> !s.couriers.contains(personx)).toList();

      for (ICitizenData person : people) {
         person.setPaused(true);
      }

      for (int attempt = 0; attempt < 3; attempt++) {
         supply(s);
      }

      observeNativeInputs(s);
      s.test.assertTrue(s.initial.equals(totals(s)) && s.roots.isEmpty(), "Paused workers cannot request or spend the locally funded University ingredients");

      for (ICitizenData person : people) {
         person.setPaused(false);
      }

      Object saved = method("WorkforceAssignments", "get", ServerLevel.class).invoke(null, s.level);
      Method protect = method("WorkforceAssignments", "protect", int.class, UUID.class, boolean.class);

      for (ICitizenData person : people) {
         protect.invoke(saved, s.colony.getID(), person.getUUID(), true);
      }

      for (int attempt = 0; attempt < 3; attempt++) {
         supply(s);
      }

      observeNativeInputs(s);
      s.test
         .assertTrue(s.initial.equals(totals(s)) && s.roots.isEmpty(), "Protected workers cannot request or spend the locally funded University ingredients");

      for (ICitizenData person : people) {
         protect.invoke(saved, s.colony.getID(), person.getUUID(), false);
      }
   }

   private static boolean hasInput(IItemHandler inventory) {
      for (int i = 0; i < inventory.getSlots(); i++) {
         ItemStack item = inventory.getStackInSlot(i);
         if (item.is(Items.COBBLESTONE) || item.is(Items.OAK_PLANKS) || item.is(Items.SPRUCE_PLANKS) || item.is(Items.BOOK)) {
            return true;
         }
      }

      return false;
   }

   private static void assertPriority(PreparedTableMaterialGameTest.Scene s) throws Exception {
      refresh(s);
      List<?> projects = (List<?>)method(s.preflight.getClass(), "upcoming", IColony.class, int.class).invoke(s.preflight, s.colony, 1);
      s.test
         .assertTrue(
            projects.size() == 1 && method(projects.getFirst().getClass(), "position").invoke(projects.getFirst()).equals(s.university.getID()),
            "The authorized first University must remain inside a one-project horizon ahead of the three optional Builder upgrades"
         );
      s.priorityObserved = true;
   }

   private static void complete(PreparedTableMaterialGameTest.Scene s, int stairs, int doors, int shelves, int stone, int wood, int books) {
      s.done = true;
      s.audit.finish();
      LogUtils.getLogger()
         .info(
            "PREORDER_TABLE PASS mode={} nativeDebt={} output={}/{}/{} actualSpent={}/{}/{} roots={} helperWalk={} courierWalk={}",
            new Object[]{s.mode, s.debt, stairs, doors, shelves, stone, wood, books, s.roots.size(), s.walked, s.courierWalked}
         );
      s.test.succeed();
   }

   private static int woodUnits(Map<Item, Integer> counts) {
      return counts.entrySet().stream().mapToInt(entry -> {
         ItemStack stack = new ItemStack((ItemLike)entry.getKey());
         return stack.is(ItemTags.PLANKS) ? entry.getValue() : (stack.is(ItemTags.LOGS) ? entry.getValue() * 4 : 0);
      }).sum();
   }

   private static Map<Item, Integer> totals(PreparedTableMaterialGameTest.Scene s) {
      HashMap<Item, Integer> counts = new HashMap<>();
      LinkedHashSet<BlockPos> seen = new LinkedHashSet<>();

      for (IBuilding building : s.colony.getServerBuildingManager().getBuildings().values()) {
         for (BlockPos at : positions(building)) {
            if (seen.add(at) && s.level.getBlockEntity(at) instanceof TileEntityRack rack) {
               add(counts, rack.getInventory());
            }
         }
      }

      for (ICitizenData citizen : s.colony.getCitizenManager().getCitizens()) {
         add(counts, citizen.getInventory());
      }

      return counts;
   }

   private static void add(Map<Item, Integer> counts, IItemHandler inventory) {
      for (int i = 0; i < inventory.getSlots(); i++) {
         ItemStack stack = inventory.getStackInSlot(i);
         if (!stack.isEmpty()) {
            counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
         }
      }
   }

   private static Set<BlockPos> positions(IBuilding building) {
      LinkedHashSet<BlockPos> at = new LinkedHashSet<>();
      at.add(building.getID());
      at.addAll(building.getContainers());
      return at;
   }

   private static void put(GameTestHelper test, IItemHandlerModifiable inventory, ItemStack stack) {
      int remaining = stack.getCount();

      while (remaining > 0) {
         int count = Math.min(remaining, stack.getMaxStackSize());
         test.assertTrue(
            ItemHandlerHelper.insertItemStacked(inventory, stack.copyWithCount(count), false).isEmpty(), "Declared finite inputs do not fit their native rack"
         );
         remaining -= count;
      }
   }

   private static void refresh(PreparedTableMaterialGameTest.Scene s) throws Exception {
      for (BuildingBuilder builder : s.builders) {
         hold(s, builder);
      }

      hold(s, s.university);
   }

   private static String hold(PreparedTableMaterialGameTest.Scene s, IBuilding building) throws Exception {
      return (String)method(s.preflight.getClass(), "hold", IColony.class, IBuilding.class).invoke(s.preflight, s.colony, building);
   }

   private static List<ItemStack> bill(PreparedTableMaterialGameTest.Scene s, IBuilding building) throws Exception {
      return (List<ItemStack>)method(s.preflight.getClass(), "bill", IColony.class, BlockPos.class).invoke(s.preflight, s.colony, building.getID());
   }

   private static List<ItemStack> shortages(PreparedTableMaterialGameTest.Scene s) throws Exception {
      return (List<ItemStack>)method(s.preflight.getClass(), "shortages", IColony.class, BlockPos.class).invoke(s.preflight, s.colony, s.university.getID());
   }

   private static String supply(PreparedTableMaterialGameTest.Scene s) throws Exception {
      Class<?> tick = Class.forName("com.backwards.colonyautopilot.TickBudget");
      Field left = tick.getDeclaredField("left");
      Field total = tick.getDeclaredField("total");
      left.setAccessible(true);
      total.setAccessible(true);
      left.setInt(null, total.getInt(null));
      LinkedHashMap<BlockPos, Map<Item, Integer>> before = new LinkedHashMap<>();

      for (BlockPos at : s.racks.values()) {
         HashMap<Item, Integer> counts = new HashMap<>();
         add(counts, ((TileEntityRack)s.level.getBlockEntity(at)).getInventory());
         before.put(at, counts);
      }

      String result = String.valueOf(method("HutRecipeProcurement", "supplyFirstBuilder", IColony.class, ServerLevel.class).invoke(null, s.colony, s.level));
      ArrayList<BlockPos> changed = new ArrayList<>();

      for (BlockPos at : s.racks.values()) {
         HashMap<Item, Integer> counts = new HashMap<>();
         add(counts, ((TileEntityRack)s.level.getBlockEntity(at)).getInventory());
         if (!counts.equals(before.get(at))) {
            changed.add(at);
         }
      }

      if (!changed.isEmpty()) {
         s.test.assertTrue(changed.size() == 1 && result.contains(" crafted "), "A synchronous table review may mutate only its one paid station: " + result);
         BlockPos at = changed.getFirst();
         boolean reached = false;

         for (ICitizenData person : s.colony.getCitizenManager().getCitizens()) {
            AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElseThrow();
            if ((Boolean)method("HutRecipeProcurement", "serves", AbstractEntityCitizen.class, IBuilding.class)
               .invoke(null, actor, s.builders.stream().filter(builder -> at.equals(s.racks.get(builder.getID()))).findFirst().orElseThrow())) {
               reached = (Boolean)method("HutRecipeProcurement", "inReach", ServerLevel.class, AbstractEntityCitizen.class, BlockPos.class)
                     .invoke(null, s.level, actor, at)
                  && (Boolean)method("HutRecipeProcurement", "inReach", ServerLevel.class, AbstractEntityCitizen.class, BlockPos.class)
                     .invoke(null, s.level, actor, at.east());
               if (reached) {
                  break;
               }
            }
         }

         s.test.assertTrue(reached, "Every observed paid output must occur at a physically reached and visible real crafting table and rack");
         HashMap<Item, Integer> after = new HashMap<>();
         add(after, ((TileEntityRack)s.level.getBlockEntity(at)).getInventory());
         HashMap<Item, Integer> delta = new HashMap<>(after);
         before.get(at).forEach((item, count) -> delta.merge(item, -count, Integer::sum));
         delta.values().removeIf(count -> count == 0);
         s.test
            .assertTrue(
               (Boolean)method(PreparedProcurementGameTest.class, "nativeStep", ServerLevel.class, Map.class, Map.class)
                  .invoke(null, s.level, before.get(at), delta),
               "Every intermediate and final table delta must match an actual registered native recipe: " + delta
            );
         LogUtils.getLogger().info("PREORDER_TABLE transaction mode={} tick={} rack={} delta={} action={}", new Object[]{s.mode, s.elapsed, at, delta, result});
      }

      return result;
   }

   private static void shield(PreparedTableMaterialGameTest.Scene s, boolean protect) throws Exception {
      method("DashboardSiteSettings", "setBuilding", IColony.class, BlockPos.class, ResourceLocation.class, boolean.class)
         .invoke(null, s.colony, s.university.getID(), BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutUniversity), protect);
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Cannot set scoped table fixture option " + key);
   }

   private static void excludeOtherUpgrades(IColony colony, List<Block> blocks) throws Exception {
      Class<?> type = Class.forName("com.backwards.colonyautopilot.GrowthProfileSettings");
      Class<?> mode = Class.forName(type.getName() + "$Mode");
      Class<?> selection = Class.forName(type.getName() + "$Selection");
      Class<?> override = Class.forName(type.getName() + "$Override");
      Constructor<?> option = override.getDeclaredConstructor(int.class, int.class);
      option.setAccessible(true);
      Constructor<?> ctor = selection.getDeclaredConstructor(mode, List.class, Map.class);
      ctor.setAccessible(true);
      LinkedHashMap<ResourceLocation, Object> options = new LinkedHashMap<>();

      for (Block block : blocks) {
         options.put(BuiltInRegistries.BLOCK.getKey(block), option.newInstance(0, -1));
      }

      method(type, "change", IColony.class, selection).invoke(null, colony, ctor.newInstance(Enum.valueOf((Class)mode, "CUSTOMIZE"), List.of(), options));
   }

   private static Method method(String type, String name, Class<?>... args) throws Exception {
      return method(Class.forName("com.backwards.colonyautopilot." + type), name, args);
   }

   private static Method method(Class<?> type, String name, Class<?>... args) throws Exception {
      Method method = type.getDeclaredMethod(name, args);
      method.setAccessible(true);
      return method;
   }

   private static RuntimeException fail(Throwable failure) {
      return failure instanceof RuntimeException runtime ? runtime : new IllegalStateException(failure);
   }

   private enum Mode {
      KITCHEN,
      BOARDS,
      PAID,
      AUTHORITY,
      MISSING_BOOKS,
      ANVIL,
      WAREHOUSE_ANVIL,
      CAMPFIRE,
      BARRELS,
      DIRT,
      STORED_STONE,
      SMITH_LESSON;
   }

   private static final class Scene {
      boolean sawIron;
      final GameTestHelper test;
      final ServerLevel level;
      final Colony colony;
      final BlockPos center;
      final IBuilding warehouse;
      final IBuilding university;
      final List<BuildingBuilder> builders;
      final List<ICitizenData> couriers;
      final AbstractEntityCitizen actor;
      final Object preflight;
      final Runnable close;
      final boolean guard;
      final PreparedTableMaterialGameTest.Mode mode;
      final Map<BlockPos, BlockPos> racks;
      final Map<ICitizenData, Object> jobs = new HashMap<>();
      final Map<ICitizenData, IBuilding> workplaces = new HashMap<>();
      final Map<Integer, Vec3> last = new HashMap<>();
      final Map<Item, Integer> initial = new HashMap<>();
      final Set<String> roots = new LinkedHashSet<>();
      final ItemStack sentinel;
      final Map<Item, Integer> debt = new HashMap<>();
      FoundingMovementAudit audit;
      int elapsed;
      int phase;
      int phaseAt;
      int initialDelivered;
      boolean done;
      boolean courierCargo;
      boolean localIngredients;
      boolean priorityObserved;
      double walked;
      double courierWalked;
      Vec3 tripStart;
      String action = "setup";

      Scene(
         GameTestHelper test,
         Colony colony,
         BlockPos center,
         IBuilding warehouse,
         IBuilding university,
         List<BuildingBuilder> builders,
         List<ICitizenData> couriers,
         AbstractEntityCitizen actor,
         Object preflight,
         Runnable close,
         PreparedTableMaterialGameTest.Mode mode,
         Map<BlockPos, BlockPos> racks,
         ItemStack sentinel
      ) {
         this.test = test;
         this.level = test.getLevel();
         this.colony = colony;
         this.center = center;
         this.warehouse = warehouse;
         this.university = university;
         this.builders = builders;
         this.couriers = couriers;
         this.actor = actor;
         this.preflight = preflight;
         this.close = close;
         this.mode = mode;
         this.guard = mode == PreparedTableMaterialGameTest.Mode.AUTHORITY;
         this.racks = racks;
         this.sentinel = sentinel;

         for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            this.jobs.put(citizen, citizen.getJob());
            this.workplaces.put(citizen, citizen.getWorkBuilding());
         }
      }
   }
}
