package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.ai.JobStatus;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.permissions.Permissions;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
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
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Tuple;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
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

@GameTestHolder("colonyautopilot_prepared_raw")
@PrefixGameTestTemplate(false)
public final class PreparedRawMaterialGameTest {
   private static final String BASE = "com.backwards.colonyautopilot.";
   private static final String RECEIPT = "colonyautopilot:pre_order_raw";
   private static final ItemStack PLAIN = new ItemStack(Items.DIRT);

   @GameTest(template = "colony", batch = "prepared_raw_finite_bill", timeoutTicks = 16000)
   public static void preOrderUniversityDirtIsGatheredAndReturnedBeforeNativeAdmission(GameTestHelper test) {
      open(test, false, 0);
   }

   @GameTest(template = "colony", batch = "prepared_raw_authority", timeoutTicks = 12000)
   public static void idleBuilderCancelsUnpaidTripButReturnsPaidPlainDirtAfterWithdrawal(GameTestHelper test) {
      open(test, true, 0);
   }

   @GameTest(template = "colony", batch = "prepared_raw_split", timeoutTicks = 16000)
   public static void otherBuildersPrivateDirtDoesNotCancelTheSelectedCrewsTrip(GameTestHelper test) {
      open(test, false, 0, true);
   }

   private static void open(GameTestHelper test, boolean guard, int attempts) {
      open(test, guard, attempts, false);
   }

   private static void open(GameTestHelper test, boolean guard, int attempts, boolean split) {
      ServerLevel level = test.getLevel();
      BlockPos center = test.absolutePos(new BlockPos(110000 + (guard ? 256 : split ? 512 : 0), 80, 16));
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
            scene(test, center, tickets, guard, split);
         } catch (Exception failure) {
            throw fail(failure);
         }
      } else {
         test.assertTrue(attempts < 200, "Declared raw-material test chunks did not become entity ticking");
         test.runAfterDelay(5L, () -> open(test, guard, attempts + 1, split));
      }
   }

   private static void scene(GameTestHelper test, BlockPos center, List<ChunkPos> tickets, boolean guard, boolean split) throws Exception {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "PreparedRaw"));
      owner.setPos(Vec3.atBottomCenterOf(center));
      owner.setInvulnerable(true);
      level.addNewPlayer(owner);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Finite pre-order soil", "Caledonia");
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
            "strategy.allowSpending",
            "strategy.allowUpgrades"
         )) {
            setting(test, colony, key, "true");
         }

         setting(test, colony, "strategy.mode", "auto");
         IBuilding hall = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, center.above(4), "fundamentals/townhall", 1);
         BoolSetting moveIn = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (moveIn.getValue()) {
            moveIn.trigger();
         }

         IBuilding warehouse = NativeStrategicGovernorGameTests.hut(
            test, colony, ModBlocks.blockHutWareHouse, center.west(18), "craftsmanship/storage/warehouse", 1
         );
         BuildingBuilder builder = (BuildingBuilder)NativeStrategicGovernorGameTests.hut(
            test, colony, ModBlocks.blockHutBuilder, center.east(18), "fundamentals/builder", 1
         );
         IBuilding university = NativeStrategicGovernorGameTests.hut(
            test, colony, ModBlocks.blockHutUniversity, center.offset(20, 1, 24), "education/university", 0
         );
         BlockPos receivingRack = warehouse.getID();
         if (guard) {
            for (BlockPos at : BlockPos.betweenClosed(warehouse.getID().offset(-2, 0, -2), warehouse.getID().offset(2, 3, 2))) {
               if (at.getX() == warehouse.getID().getX() - 2
                  || at.getX() == warehouse.getID().getX() + 2
                  || at.getZ() == warehouse.getID().getZ() - 2
                  || at.getZ() == warehouse.getID().getZ() + 2
                  || at.getY() == warehouse.getID().getY() + 3) {
                  level.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
               }
            }

            receivingRack = builder.getID().south(3);
            builder.setCorners(builder.getID().offset(-4, -1, -4), builder.getID().offset(4, 3, 4));
            builder.getTileEntity().setSchematicCorners(builder.getID().offset(-4, -1, -4), builder.getID().offset(4, 3, 4));
            level.setBlockAndUpdate(receivingRack, ModBlocks.blockRack.defaultBlockState());
            builder.registerBlockPosition(level.getBlockState(receivingRack), receivingRack, level);
            test.assertTrue(
               builder.getContainers().contains(receivingRack) && builder.isInBuilding(receivingRack),
               "The declared outdoor receiver must belong to this native Builder"
            );
         }

         BlockPos spawn = receivingRack.south();
         NativeStrategicGovernorGameTests.staff(test, colony, builder, (WorkerBuildingModule)builder.getModule(WorkerBuildingModule.class), spawn);
         ICitizenData builderPerson = (ICitizenData)builder.getAllAssignedCitizen().iterator().next();
         builderPerson.setJobStatus(JobStatus.STUCK);
         ((AbstractEntityCitizen)builderPerson.getEntity().orElseThrow()).setNoAi(true);
         BlockPos privateStore = null;
         if (split) {
            var other = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutBuilder,
                  center.north(24), "fundamentals/builder", 1);
            NativeStrategicGovernorGameTests.staff(test, colony, other, (WorkerBuildingModule)other.getModule(WorkerBuildingModule.class), other.getID().south());
            var second = other.getAllAssignedCitizen().iterator().next();
            second.setJobStatus(JobStatus.STUCK);
            second.getEntity().orElseThrow().setNoAi(true);
            privateStore = other.getID();
            var storage = ((TileEntityRack)level.getBlockEntity(privateStore)).getInventory();
            test.assertTrue(ItemHandlerHelper.insertItemStacked(storage, PLAIN.copyWithCount(64), false).isEmpty(),
                  "A different crew starts with its own stack of plain dirt");
         }
         ICitizenData person = builderPerson;
         if (!guard) {
            person = colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(person, level, List.of(spawn), true);
            ((AbstractEntityCitizen)person.getEntity().orElseThrow()).setNoAi(true);
         }

         person.setSaturation(20.0);
         ((AbstractEntityCitizen)person.getEntity().orElseThrow()).setPos(Vec3.atBottomCenterOf(spawn));
         ((AbstractEntityCitizen)person.getEntity().orElseThrow()).setOnGround(true);

         for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            InventoryCitizen inventory = citizen.getInventory();

            for (int slot = 0; slot < inventory.getSlots(); slot++) {
               inventory.setStackInSlot(slot, ItemStack.EMPTY);
            }

            citizen.setSaturation(20.0);
         }

         ItemStack named = new ItemStack(Items.DIRT);
         named.set(DataComponents.CUSTOM_NAME, Component.literal("Original survey sample"));
         person.getInventory().setStackInSlot(0, named.copy());
         person.getInventory().setStackInSlot(1, new ItemStack(Items.STONE_SHOVEL));
         person.getInventory().setStackInSlot(2, new ItemStack(Items.BREAD, 16));

         for (IBuilding building : List.of(hall, warehouse, builder, university)) {
            IItemHandlerModifiable inventory = ((TileEntityRack)level.getBlockEntity(building.getID())).getInventory();

            for (int slot = 0; slot < inventory.getSlots(); slot++) {
               inventory.setStackInSlot(slot, ItemStack.EMPTY);
            }
         }

         excludeOtherUpgrades(colony, List.of(ModBlocks.blockHutTownHall, ModBlocks.blockHutBuilder, ModBlocks.blockHutWareHouse));
         Field economyField = Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredField("economy");
         economyField.setAccessible(true);
         Object economy = economyField.get(null);
         Field construction = economy.getClass().getDeclaredField("construction");
         construction.setAccessible(true);
         PreparedRawMaterialGameTest.Scene s = new PreparedRawMaterialGameTest.Scene(
            test,
            colony,
            owner,
            center,
            hall,
            warehouse,
            university,
            builder,
            person,
            builderPerson,
            construction.get(economy),
            close,
            guard,
            named,
            receivingRack
         );

         for (BlockPos at : BlockPos.betweenClosed(center.offset(-46, -2, -46), center.offset(46, -1, 46))) {
            s.ground.put(at.immutable(), level.getBlockState(at).getBlock());
         }

         s.privateStore = privateStore;
         test.runAfterDelay(5L, () -> forecast(s, 0));
      } catch (Throwable failure) {
         close.run();
         throw failure instanceof Exception e ? e : new IllegalStateException(failure);
      }
   }

   private static void forecast(PreparedRawMaterialGameTest.Scene s, int polls) {
      try {
         String hold = hold(s);
         method(s.preflight.getClass(), "tick").invoke(s.preflight);
         List<ItemStack> bill = (List<ItemStack>)method(s.preflight.getClass(), "bill", IColony.class, BlockPos.class)
            .invoke(s.preflight, s.colony, s.university.getID());
         if (bill.isEmpty()) {
            s.test.assertTrue(polls < 300, "Real native University forecast did not finish: " + hold);
            s.test.runAfterDelay(5L, () -> forecast(s, polls + 1));
         } else {
            s.nativeBill = bill.stream().filter(stack -> ItemStack.isSameItemSameComponents(stack, PLAIN)).mapToInt(ItemStack::getCount).sum();
            s.test.assertTrue(s.nativeBill > 1, "Real native University must require a finite plain-Dirt bill");
            IItemHandlerModifiable stock = ((TileEntityRack)s.level.getBlockEntity(s.builder.getID())).getInventory();

            for (ItemStack stack : bill) {
               if (!ItemStack.isSameItemSameComponents(stack, PLAIN)) {
                  int left = stack.getCount();

                  while (left > 0) {
                     int amount = Math.min(left, stack.getMaxStackSize());
                     s.test
                        .assertTrue(
                           ItemHandlerHelper.insertItemStacked(stock, stack.copyWithCount(amount), false).isEmpty(),
                           "Declared finite nonsoil bill must fit real Builder storage"
                        );
                     left -= amount;
                  }
               }
            }

            method("HutRecipeProcurement", "stockChanged", IColony.class).invoke(null, s.colony);
            String funded = hold(s);
            List<ItemStack> missing = shortages(s);
            s.test
               .assertTrue(
                  funded != null
                     && missing.size() == 1
                     && ItemStack.isSameItemSameComponents(missing.getFirst(), PLAIN)
                     && missing.getFirst().getCount() > 1
                     && missing.getFirst().getCount() <= s.nativeBill,
                  "The full native cost gate must be held solely by its observed unpaid Dirt: " + funded + " / " + missing
               );
            s.bill = missing.getFirst().getCount();
            s.previous = s.actor.position();
            s.tripStart = s.previous;
            setting(s.test, s.colony, "growth.enabled", "true");
            setting(s.test, s.colony, "autoupgrade.enabled", "true");
            if (s.guard) {
               receiverGuards(s);
               admissionGuards(s);
            }

            s.actor.setNoAi(false);
            s.audit = FoundingMovementAudit.start(s.test, s.colony, true, s.guard ? "preorder-soil-authority" : s.privateStore != null ? "preorder-soil-split" : "preorder-soil-bill");
            s.audit.onObservedTick(ignored -> tick(s));
         }
      } catch (Throwable failure) {
         s.close.run();
         throw fail(failure);
      }
   }

   private static void admissionGuards(PreparedRawMaterialGameTest.Scene s) throws Exception {
      Map<String, Integer> before = inventory(s);
      s.person.setPaused(true);
      supply(s);
      s.person.setPaused(false);
      setting(s.test, s.colony, "strategy.mode", "advisory");
      supply(s);
      setting(s.test, s.colony, "strategy.mode", "auto");
      Permissions rights = s.colony.getPermissions();
      boolean allowed = rights.hasPermission(rights.getRankOwner(), Action.BREAK_BLOCKS);
      rights.setPermission(rights.getRankOwner(), Action.BREAK_BLOCKS, false);

      try {
         supply(s);
      } finally {
         rights.setPermission(rights.getRankOwner(), Action.BREAK_BLOCKS, allowed);
      }

      s.test
         .assertTrue(
            before.equals(inventory(s)) && cuts(s).isEmpty() && !s.actor.getPersistentData().contains("colonyautopilot:pre_order_raw"),
            "Paused, advisory and denied-break controls cannot allocate, dig, spend or invent material"
         );
   }

   private static void receiverGuards(PreparedRawMaterialGameTest.Scene s) throws Exception {
      Method check = method("HutRecipeProcurement", "preOrderStorage", IColony.class, ServerLevel.class, IBuilding.class, BlockPos.class);
      TileEntityRack rack = (TileEntityRack)s.level.getBlockEntity(s.receivingRack);
      s.test
         .assertTrue(
            (Boolean)check.invoke(null, s.colony, s.level, s.builder, s.receivingRack),
            "The recorded, registered in-bounds outdoor Builder rack must be a valid native receiver"
         );
      rack.setBuildingPos(s.warehouse.getID());

      try {
         s.test
            .assertTrue(
               !(Boolean)check.invoke(null, s.colony, s.level, s.builder, s.receivingRack),
               "A stale native rack owner must be denied even while the old Builder container list still contains it"
            );
      } finally {
         rack.setBuildingPos(s.builder.getID());
      }

      Tuple corners = s.builder.getCorners();
      s.builder.setCorners(s.builder.getID(), s.builder.getID());

      try {
         s.test
            .assertTrue(
               !(Boolean)check.invoke(null, s.colony, s.level, s.builder, s.receivingRack),
               "A registered rack outside its native owner's current bounds cannot receive paid soil"
            );
      } finally {
         s.builder.setCorners((BlockPos)corners.getA(), (BlockPos)corners.getB());
      }

      s.test
         .assertTrue(
            (Boolean)check.invoke(null, s.colony, s.level, s.builder, s.receivingRack),
            "Restoring the exact declared native owner and bounds must restore receiver eligibility before release"
         );
   }

   private static void tick(PreparedRawMaterialGameTest.Scene s) {
      if (s.settled >= 0) {
         try {
            s.elapsed++;
            Vec3 now = s.actor.position();
            double movement = now.distanceTo(s.previous);
            s.walked += movement;
            s.previous = now;
            s.test
               .assertTrue(
                  s.person.getJob() == s.job && s.person.getWorkBuilding() == s.workplace, "Raw preparation must preserve the original job and workplace"
               );
            s.test
               .assertTrue(
                  ItemStack.matches(s.person.getInventory().getStackInSlot(0), s.named),
                  "The earlier-slot named Dirt must never substitute for a new plain drop"
               );
            if (s.elapsed % 10 == 0) {
               s.action = supply(s);
            }

            if (s.elapsed % 100 == 0) {
               hold(s);
               method(s.preflight.getClass(), "tick").invoke(s.preflight);
            }

            Set<BlockPos> cuts = cuts(s);
            int received = count(((TileEntityRack)s.level.getBlockEntity(s.receivingRack)).getInventory(), PLAIN);
            int carried = count(s.person.getInventory(), PLAIN);
            int dirt = plainDirt(s);
            if (s.privateStore != null) {
               int other = count(((TileEntityRack)s.level.getBlockEntity(s.privateStore)).getInventory(), PLAIN);
               s.test.assertTrue(other == 64, "The other crew must retain all 64 original blocks");
               dirt -= other;
            }
            if (s.actor.getPersistentData().contains("colonyautopilot:pre_order_raw")) {
               CompoundTag receipt = s.actor.getPersistentData().getCompound("colonyautopilot:pre_order_raw");
               s.test
                  .assertTrue(
                     receipt.getLong("rack") == s.receivingRack.asLong()
                        && receipt.getLong("destination") == (s.guard ? s.builder : s.warehouse).getID().asLong(),
                     "A real acquisition receipt must bind the reviewed native owner and its exact physical receiving rack"
                  );
            }

            s.test
               .assertTrue(
                  dirt == cuts.size(), "Every actual terrain cut must equal exactly one physically held/deposited plain Dirt: cuts=" + cuts + " stock=" + dirt
               );
            if (dirt < s.bill) {
               s.test
                  .assertTrue(
                     s.colony.getWorkManager().getWorkOrders().isEmpty(),
                     "Gathering a partial raw deficit must not bypass the complete native construction cost gate"
                  );
            }

            s.test
               .assertTrue(
                  s.person.getInventory().getStackInSlot(1).is(Items.STONE_SHOVEL) && s.person.getInventory().getStackInSlot(1).getDamageValue() == cuts.size(),
                  "Real shovel wear must match actual native soil breaks"
               );

            for (BlockPos cut : cuts) {
               s.test
                  .assertTrue(
                     cut.getY() == s.center.getY() - 1
                        && s.ground.get(cut) == Blocks.GRASS_BLOCK
                        && s.level.getBlockState(cut.below()).is(s.ground.get(cut.below())),
                     "Surface collection cannot deepen an already cut column: " + cut
                  );

               for (IBuilding building : List.of(s.hall, s.warehouse, s.builder)) {
                  s.test.assertTrue(!building.isInBuilding(cut), "Paid soil must preserve existing native building floors");
               }
            }

            if (s.guard) {
               if (s.phase == 0 && s.actor.position().distanceTo(s.tripStart) > 0.65 && cuts.isEmpty()) {
                  shield(s, true);
                  s.phase = 1;
                  s.phaseAt = s.elapsed;
               } else if (s.phase == 1 && s.elapsed - s.phaseAt >= 100) {
                  s.test
                     .assertTrue(
                        cuts.isEmpty() && dirt == 0 && !s.actor.getPersistentData().contains("colonyautopilot:pre_order_raw"),
                        "Withdrawal after real walking must cancel before an unpaid cut"
                     );
                  shield(s, false);
                  hold(s);
                  s.phase = 2;
               } else if (s.phase == 2 && carried == 1) {
                  s.test.assertTrue(cuts.size() == 1 && received == 0, "The withdrawal control must begin with exactly one actual paid drop in transit");
                  shield(s, true);
                  s.phase = 3;
                  s.phaseAt = s.elapsed;
               } else if (s.phase == 3 && received == 1 && carried == 0) {
                  s.phase = 4;
                  s.phaseAt = s.elapsed;
               }

               if (s.phase == 4 && s.elapsed - s.phaseAt >= 100) {
                  s.test
                     .assertTrue(
                        cuts.size() == 1
                           && received == 1
                           && !s.actor.getPersistentData().contains("colonyautopilot:pre_order_raw")
                           && s.colony.getWorkManager().getWorkOrders().isEmpty(),
                        "Paid return must settle once after withdrawal, without more cuts or construction"
                     );
                  complete(s, cuts.size(), received);
                  return;
               }
            } else {
               if (received == s.bill && carried == 0) {
                  s.test.assertTrue(cuts.size() == s.bill && s.walked > 5.0, "A finite native bill must be paid by actual walking trips");
                  s.test
                     .assertTrue(
                        hold(s) == null || !s.colony.getWorkManager().getWorkOrders().isEmpty(),
                        "The unchanged full-cost gate must recognize physically received Dirt"
                     );
                  complete(s, cuts.size(), received);
                  return;
               }

               s.test.assertTrue(dirt <= s.bill, "A finite pre-order bill cannot become perpetual soil stockpiling");
            }

            if (s.elapsed % 400 == 0) {
               LogUtils.getLogger()
                  .info(
                     "PREORDER_SOIL progress guard={} tick={} phase={} cuts={} delivered={} carried={} worker={} action={}",
                     new Object[]{s.guard, s.elapsed, s.phase, cuts.size(), received, carried, s.actor.position(), s.action}
                  );
            }

            s.test
               .assertTrue(
                  s.elapsed < (s.guard ? 10000 : 14000),
                  "Paid pre-order soil stalled: " + s.action + " phase=" + s.phase + " cuts=" + cuts + " received=" + received + " actor=" + s.actor.position()
               );
         } catch (Throwable failure) {
            s.settled = -1;
            if (s.audit != null) {
               s.audit.finish();
            }

            s.close.run();
            throw fail(failure);
         }
      }
   }

   private static void complete(PreparedRawMaterialGameTest.Scene s, int cuts, int received) {
      s.settled = -1;
      s.audit.finish();
      LogUtils.getLogger()
         .info(
            "PREORDER_SOIL PASS guard={} nativeBill={} observedDebt={} realCuts={} delivered={} shovelWear={} walked={} originalJob={}",
            new Object[]{s.guard, s.nativeBill, s.bill, cuts, received, s.person.getInventory().getStackInSlot(1).getDamageValue(), s.walked, s.job}
         );
      s.test.succeed();
   }

   private static Set<BlockPos> cuts(PreparedRawMaterialGameTest.Scene s) {
      LinkedHashSet<BlockPos> changed = new LinkedHashSet<>();
      s.ground.forEach((at, old) -> {
         if (s.level.getBlockState(at).getBlock() != old) {
            changed.add(at);
         }
      });
      return changed;
   }

   private static String hold(PreparedRawMaterialGameTest.Scene s) throws Exception {
      return (String)method(s.preflight.getClass(), "hold", IColony.class, IBuilding.class).invoke(s.preflight, s.colony, s.university);
   }

   private static List<ItemStack> shortages(PreparedRawMaterialGameTest.Scene s) throws Exception {
      return (List<ItemStack>)method(s.preflight.getClass(), "shortages", IColony.class, BlockPos.class).invoke(s.preflight, s.colony, s.university.getID());
   }

   private static String supply(PreparedRawMaterialGameTest.Scene s) throws Exception {
      return String.valueOf(method("HutRecipeProcurement", "supplyFirstBuilder", IColony.class, ServerLevel.class).invoke(null, s.colony, s.level));
   }

   private static void shield(PreparedRawMaterialGameTest.Scene s, boolean value) throws Exception {
      method("DashboardSiteSettings", "setBuilding", IColony.class, BlockPos.class, ResourceLocation.class, boolean.class)
         .invoke(null, s.colony, s.university.getID(), BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutUniversity), value);
   }

   private static int count(IItemHandler inventory, ItemStack sample) {
      int result = 0;

      for (int i = 0; i < inventory.getSlots(); i++) {
         ItemStack stack = inventory.getStackInSlot(i);
         if (ItemStack.isSameItemSameComponents(stack, sample)) {
            result += stack.getCount();
         }
      }

      return result;
   }

   private static Map<String, Integer> inventory(PreparedRawMaterialGameTest.Scene s) {
      LinkedHashMap<String, Integer> result = new LinkedHashMap<>();

      for (BlockPos at : storagePositions(s)) {
         if (s.level.getBlockEntity(at) instanceof TileEntityRack rack) {
            add(result, rack.getInventory());
         }
      }

      for (ICitizenData person : s.colony.getCitizenManager().getCitizens()) {
         add(result, person.getInventory());
      }

      return result;
   }

   private static Set<BlockPos> storagePositions(PreparedRawMaterialGameTest.Scene s) {
      LinkedHashSet<BlockPos> positions = new LinkedHashSet<>();

      for (IBuilding building : s.colony.getServerBuildingManager().getBuildings().values()) {
         positions.add(building.getID());
         positions.addAll(building.getContainers());
      }

      return positions;
   }

   private static int plainDirt(PreparedRawMaterialGameTest.Scene s) {
      int amount = 0;

      for (BlockPos at : storagePositions(s)) {
         if (s.level.getBlockEntity(at) instanceof TileEntityRack rack) {
            amount += count(rack.getInventory(), PLAIN);
         }
      }

      for (ICitizenData person : s.colony.getCitizenManager().getCitizens()) {
         amount += count(person.getInventory(), PLAIN);
      }

      return amount;
   }

   private static void add(Map<String, Integer> result, IItemHandler inventory) {
      for (int i = 0; i < inventory.getSlots(); i++) {
         ItemStack stack = inventory.getStackInSlot(i);
         if (!stack.isEmpty()) {
            result.merge(stack.getItem() + " " + stack.getComponents(), stack.getCount(), Integer::sum);
         }
      }
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Cannot set scoped native fixture option " + key);
   }

   private static void excludeOtherUpgrades(IColony colony, List<Block> blocks) throws Exception {
      Class<?> type = Class.forName("com.backwards.colonyautopilot.GrowthProfileSettings");
      Class<?> mode = Class.forName(type.getName() + "$Mode");
      Class<?> selection = Class.forName(type.getName() + "$Selection");
      Class<?> override = Class.forName(type.getName() + "$Override");
      Constructor<?> option = override.getDeclaredConstructor(int.class, int.class);
      option.setAccessible(true);
      Constructor<?> constructor = selection.getDeclaredConstructor(mode, List.class, Map.class);
      constructor.setAccessible(true);
      LinkedHashMap<ResourceLocation, Object> options = new LinkedHashMap<>();

      for (Block block : blocks) {
         options.put(BuiltInRegistries.BLOCK.getKey(block), option.newInstance(0, -1));
      }

      method(type, "change", IColony.class, selection).invoke(null, colony, constructor.newInstance(Enum.valueOf((Class)mode, "CUSTOMIZE"), List.of(), options));
   }

   private static Method method(String name, String member, Class<?>... parameters) throws Exception {
      return method(Class.forName("com.backwards.colonyautopilot." + name), member, parameters);
   }

   private static Method method(Class<?> type, String member, Class<?>... parameters) throws Exception {
      Method method = type.getDeclaredMethod(member, parameters);
      method.setAccessible(true);
      return method;
   }

   private static RuntimeException fail(Throwable failure) {
      return failure instanceof RuntimeException runtime ? runtime : new IllegalStateException(failure);
   }

   private static final class Scene {
      final GameTestHelper test;
      final ServerLevel level;
      final Colony colony;
      final FakePlayer owner;
      final BlockPos center;
      final IBuilding hall;
      final IBuilding warehouse;
      final IBuilding university;
      final BuildingBuilder builder;
      final ICitizenData person;
      final ICitizenData builderPerson;
      final AbstractEntityCitizen actor;
      final Object job;
      final IBuilding workplace;
      final Object preflight;
      final Runnable close;
      final boolean guard;
      final ItemStack named;
      final Map<BlockPos, Block> ground = new LinkedHashMap<>();
      final BlockPos receivingRack;
      FoundingMovementAudit audit;
      BlockPos privateStore;
      int nativeBill;
      int bill;
      int elapsed;
      int phase;
      int phaseAt;
      int settled;
      double walked;
      Vec3 previous;
      Vec3 tripStart;
      String action = "setup";

      Scene(
         GameTestHelper test,
         Colony colony,
         FakePlayer owner,
         BlockPos center,
         IBuilding hall,
         IBuilding warehouse,
         IBuilding university,
         BuildingBuilder builder,
         ICitizenData person,
         ICitizenData builderPerson,
         Object preflight,
         Runnable close,
         boolean guard,
         ItemStack named,
         BlockPos receivingRack
      ) {
         this.test = test;
         this.level = test.getLevel();
         this.colony = colony;
         this.owner = owner;
         this.center = center;
         this.hall = hall;
         this.warehouse = warehouse;
         this.university = university;
         this.builder = builder;
         this.person = person;
         this.builderPerson = builderPerson;
         this.actor = (AbstractEntityCitizen)person.getEntity().orElseThrow();
         this.job = person.getJob();
         this.workplace = person.getWorkBuilding();
         this.preflight = preflight;
         this.close = close;
         this.guard = guard;
         this.named = named;
         this.receivingRack = receivingRack;
      }
   }
}
