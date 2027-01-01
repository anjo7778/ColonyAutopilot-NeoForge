package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.BuildingResourcesModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPOutputStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

@GameTestHolder("colonyautopilot_prospecting_arrival_guards")
@PrefixGameTestTemplate(false)
public final class FoundingProspectingArrivalGuardGameTest {
   private static final String NAMESPACE = "colonyautopilot_prospecting_arrival_guards";
   private static final String RECEIPT = "colonyautopilot:founding_iron_prospect";
   private static final Map<IColony, FoundingProspectingArrivalGuardGameTest.Scene> deferred = new IdentityHashMap<>();
   private static final Map<AbstractEntityCitizen, FoundingProspectingArrivalGuardGameTest.Scene> observed = new IdentityHashMap<>();
   private static final Gson GSON = new GsonBuilder().serializeNulls().create();

   @GameTest(template = "colony", templateNamespace = "colonyautopilot_prospecting_arrival_guards", batch = "arrival_lease", timeoutTicks = 5600)
   public static void actualArrivalExpiresAtItsOriginalUnrenewedLease(GameTestHelper test) throws Exception {
      prepare(test, FoundingProspectingArrivalGuardGameTest.Kind.ORIGINAL_LEASE);
   }

   @GameTest(template = "colony", templateNamespace = "colonyautopilot_prospecting_arrival_guards", batch = "arrival_withdrawal", timeoutTicks = 1800)
   public static void withdrawnNativeBillReleasesAnActuallyArrivedProspector(GameTestHelper test) throws Exception {
      prepare(test, FoundingProspectingArrivalGuardGameTest.Kind.DEMAND_WITHDRAWAL);
   }

   @GameTest(template = "colony", templateNamespace = "colonyautopilot_prospecting_arrival_guards", batch = "arrival_withdrawal", timeoutTicks = 1800)
   public static void advisoryAuthorityReleasesAnActuallyArrivedProspector(GameTestHelper test) throws Exception {
      prepare(test, FoundingProspectingArrivalGuardGameTest.Kind.ADVISORY);
   }

   @GameTest(template = "colony", templateNamespace = "colonyautopilot_prospecting_arrival_guards", batch = "arrival_withdrawal", timeoutTicks = 1800)
   public static void nativePauseReleasesAnActuallyArrivedProspector(GameTestHelper test) throws Exception {
      prepare(test, FoundingProspectingArrivalGuardGameTest.Kind.PAUSE);
   }

   private static void prepare(GameTestHelper test, FoundingProspectingArrivalGuardGameTest.Kind kind) throws Exception {
      ServerLevel level = test.getLevel();
      BlockPos at = test.absolutePos(new BlockPos(87000 + kind.ordinal() * 512, 80, 48));
      ArrayList<ChunkPos> forced = new ArrayList<>();

      for (int x = at.getX() - 32 >> 4; x <= at.getX() + 32 >> 4; x++) {
         for (int z = at.getZ() - 32 >> 4; z <= at.getZ() + 32 >> 4; z++) {
            level.getChunk(x, z);
            level.setChunkForced(x, z, true);
            forced.add(new ChunkPos(x, z));
         }
      }

      if (StructurePacks.getStructurePack("Caledonia") != null && level.isPositionEntityTicking(at)) {
         FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "ArrivalGuard" + kind.ordinal()));
         owner.setPos(Vec3.atBottomCenterOf(at));
         owner.setInvulnerable(true);
         level.addNewPlayer(owner);
         Colony colony = (Colony)IColonyManager.getInstance().createColony(level, at, owner, "Finite arrival guard " + kind, "Caledonia");
         AtomicBoolean cleaned = new AtomicBoolean();
         final Runnable cleanup = () -> {
            if (cleaned.compareAndSet(false, true)) {
               FoundingProspectingArrivalGuardGameTest.Scene scenex = deferred.remove(colony);
               if (scenex != null) {
                  scenex.closed = true;
                  observed.remove(scenex.actor);
                  scenex.closeTrace();
               }

               try {
                  IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
               } finally {
                  owner.discard();
                  forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
               }
            }
         };
         test.testInfo.addListener(new GameTestListener() {
            public void testStructureLoaded(GameTestInfo info) {
            }

            public void testPassed(GameTestInfo info, GameTestRunner runner) {
               cleanup.run();
            }

            public void testFailed(GameTestInfo info, GameTestRunner runner) {
               cleanup.run();
            }

            public void testAddedForRerun(GameTestInfo before, GameTestInfo after, GameTestRunner runner) {
               cleanup.run();
            }
         });
         NativeCoordinatedSiteGameTests.prepareGround(test, colony, at);

         for (BlockPos cell : BlockPos.betweenClosed(at.offset(-24, 0, -24), at.offset(24, 4, 30))) {
            level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
         }

         level.setDayTime(1000L);

         for (Entry<String, String> setting : Map.of(
               "growth.enabled",
               "false",
               "planning.realisticProgression",
               "true",
               "planning.hutProcurement",
               "true",
               "strategy.enabled",
               "true",
               "strategy.mode",
               "auto",
               "strategy.allowSpending",
               "true",
               "providence.enabled",
               "false",
               "autoupgrade.enabled",
               "false"
            )
            .entrySet()) {
            setting(test, colony, setting.getKey(), setting.getValue());
         }

         IBuilding hall = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, at, "fundamentals/townhall", 0);
         BoolSetting arrivals = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (arrivals.getValue()) {
            arrivals.trigger();
         }

         BuildingBuilder builder = (BuildingBuilder)NativeStrategicGovernorGameTests.hut(
            test, colony, ModBlocks.blockHutBuilder, at.south(24), "fundamentals/builder", 1
         );
         NativeStrategicGovernorGameTests.staff(
            test, colony, builder, (WorkerBuildingModule)builder.getModule(WorkerBuildingModule.class), builder.getID().south()
         );
         IBuilding project = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutHome, at.east(24), "fundamentals/residence", 0);
         WorkOrderBuilding order = WorkOrderBuilding.create(WorkOrderType.BUILD, project);
         colony.getWorkManager().addWorkOrder(order, true);
         order.setClaimedBy(builder.getID());
         builder.setWorkOrder(order);
         ((BuildingResourcesModule)builder.getModule(BuildingModules.BUILDING_RESOURCES)).addNeededResource(new ItemStack(ModBlocks.blockRack), 1);
         TileEntityRack rack = (TileEntityRack)level.getBlockEntity(at);
         clear(rack.getInventory());
         rack.getInventory().setStackInSlot(0, new ItemStack(Items.COBBLESTONE, 16));
         rack.getInventory().setStackInSlot(1, new ItemStack(Items.STICK, 4));
         rack.getInventory().setStackInSlot(2, new ItemStack(Items.OAK_PLANKS, 16));
         rack.getInventory().setStackInSlot(3, new ItemStack(Items.BREAD, 64));
         rack.getInventory().setStackInSlot(4, new ItemStack((ItemLike)BuiltInRegistries.ITEM.get(ResourceLocation.parse("structurize:sceptergold"))));
         BlockPos table = at.east();
         level.setBlockAndUpdate(table, Blocks.CRAFTING_TABLE.defaultBlockState());
         rack.getPersistentData().putLong("colonyautopilot:founding_table", table.asLong());
         ICitizenData person = colony.getCitizenManager().createAndRegisterCivilianData();
         colony.getCitizenManager().spawnOrCreateCivilian(person, level, List.of(at.north(2)), true);
         AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElseThrow();
         person.setSaturation(20.0);
         clear(person.getInventory());
         person.getInventory().setStackInSlot(0, new ItemStack(Items.STONE_PICKAXE));
         actor.setPos(Vec3.atBottomCenterOf(at.north(2)));
         actor.setOnGround(true);
         actor.setNoAi(true);
         actor.setPersistenceRequired();
         BlockPos portal = at.west(8);
         CompoundTag legacy = new CompoundTag();
         legacy.putLong("entrance", portal.asLong());
         legacy.putInt("heading", 0);
         legacy.putInt("segment", 0);
         legacy.putInt("cuts", 0);
         legacy.putInt("maxCutsGlobal", 144);
         rack.getPersistentData().put("colonyautopilot:founding_iron_prospect", legacy);

         for (int height = -2; height <= 1; height++) {
            level.setBlockAndUpdate(portal.north().above(height), Blocks.STONE.defaultBlockState());
         }

         FoundingProspectingArrivalGuardGameTest.Scene scene = new FoundingProspectingArrivalGuardGameTest.Scene(
            test, level, colony, owner, hall, builder, rack, actor, order, portal, kind, cleanup
         );
         test.runAfterDelay(
            20L,
            () -> {
               try {
                  for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
                     citizen.setPaused(citizen != person);
                     citizen.getEntity().ifPresent(entity -> {
                        entity.setNoAi(true);
                        entity.setPersistenceRequired();
                     });
                  }

                  setting(test, colony, "growth.enabled", "true");
                  String action = (String)method("HutRecipeProcurement", "supplyFirstBuilder", IColony.class, ServerLevel.class).invoke(null, colony, level);
                  test.assertTrue(
                     current(scene)
                        && receipt(scene).getInt("worker") == person.getId()
                        && portal.equals(field(actor, "bush"))
                        && "UNPAID_WORK".equals(String.valueOf(field(actor, "prospectingPurpose"))),
                     "SETUP: a real native bill must admit this original outbound trip: " + action
                  );
                  scene.started = level.getGameTime();
                  scene.previousTick = scene.started;
                  scene.previous = actor.position();
                  scene.previousVy = actor.getDeltaMovement().y;
                  scene.lease = receipt(scene).getLong("leaseUntil");
                  scene.goalExpires = ((Number)field(actor, "expires")).longValue();
                  scene.originalReceipt = receipt(scene).copy();
                  scene.population = colony.getCitizenManager().getCurrentCitizenCount();
                  scene.openTrace();
                  deferred.put(colony, scene);
                  observed.put(actor, scene);
                  scene.write("real-trip-admitted", action);
                  actor.setNoAi(false);
                  test.runAfterDelay(1L, () -> observe(scene));
               } catch (Throwable failure) {
                  fail(scene, failure);
               }
            }
         );
      } else {
         test.runAfterDelay(5L, () -> {
            try {
               prepare(test, kind);
            } catch (Throwable failure) {
               throw problem(failure);
            }
         });
      }
   }

   public static boolean deferSupply(IColony colony, ServerLevel level) {
      FoundingProspectingArrivalGuardGameTest.Scene scene = deferred.get(colony);
      if (scene != null && !scene.closed && scene.level == level) {
         scene.deferredReviews++;
         return true;
      } else {
         return false;
      }
   }

   public static void goalCallback(AbstractEntityCitizen actor, String event, Boolean usable) {
      FoundingProspectingArrivalGuardGameTest.Scene scene = observed.get(actor);
      if (scene != null && !scene.closed) {
         try {
            if (usable != null) {
               scene.lastCanUse = usable;
               scene.lastCanUseAt = scene.level.getGameTime();
               if (usable) {
                  scene.usableCallbacks++;
               } else {
                  scene.falseCallbacks++;
               }
            }

            if (event.equals("stop-head")) {
               scene.stopAt = scene.level.getGameTime();
            }

            scene.write(event, usable);
         } catch (Throwable failure) {
            throw problem(failure);
         }
      }
   }

   private static void observe(FoundingProspectingArrivalGuardGameTest.Scene s) {
      if (!s.closed) {
         try {
            long now = s.level.getGameTime();
            Vec3 delta = s.actor.position().subtract(s.previous);
            s.test
               .assertTrue(
                  now == s.previousTick + 1L && FoundingMovementAudit.ordinaryStep(delta, s.previousVy),
                  "Only continuous original-entity native movement may establish arrival and release"
               );
            s.walked = s.walked + delta.length();
            s.previous = s.actor.position();
            s.previousVy = s.actor.getDeltaMovement().y;
            s.previousTick = now;
            s.samples++;
            s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
            s.test
               .assertTrue(
                  s.actor.isAlive()
                     && s.actor.getUUID().equals(s.uuid)
                     && s.actor.getCitizenData().getEntity().orElse(null) == s.actor
                     && s.actor.getCitizenData().getJob() == null
                     && s.colony.getCitizenManager().getCurrentCitizenCount() == s.population
                     && receipt(s).equals(s.originalReceipt)
                     && s.actor.getCitizenData().getInventory().getStackInSlot(0).is(Items.STONE_PICKAXE)
                     && s.actor.getCitizenData().getInventory().getStackInSlot(0).getDamageValue() == 0
                     && !s.actor.getPersistentData().contains("colonyautopilot:founding_log")
                     && !s.actor.getPersistentData().contains("colonyautopilot:first_builder_parcel"),
                  "The guard may not rewrite the original receipt/lease, pay a new cut, replace the actor/job or synthesize cargo"
               );
            s.write("tick", null);
            boolean at = atStand(s);
            if (s.arrival < 0L && at) {
               s.arrival = now;
               s.test
                  .assertTrue(
                     s.walked > 3.0 && now < s.goalExpires && current(s),
                     "SETUP: supported arrival must occur by real native walking within the original outbound deadline"
                  );
               s.write("supported-arrival", null);
            }

            if (s.arrival >= 0L && s.trigger < 0L && now > s.arrival + 2L && now <= s.lease) {
               s.test
                  .assertTrue(
                     at
                        && s.portal.equals(field(s.actor, "bush"))
                        && ((Number)field(s.actor, "prospectingArrivalUntil")).longValue() == s.lease
                        && current(s)
                        && s.lastCanUse
                        && s.usableCallbacks > 0L,
                     "An actually arrived unpaid goal must retain only its original live lease while planner dispatch is explicitly deferred"
                  );
               if (now > s.goalExpires + 20L) {
                  s.pastShortExpiry = true;
                  if (s.kind != FoundingProspectingArrivalGuardGameTest.Kind.ORIGINAL_LEASE) {
                     s.trigger = now;
                     if (s.kind == FoundingProspectingArrivalGuardGameTest.Kind.DEMAND_WITHDRAWAL) {
                        s.colony.getWorkManager().removeWorkOrder(s.order);
                        s.builder.setWorkOrder(null);
                     } else if (s.kind == FoundingProspectingArrivalGuardGameTest.Kind.ADVISORY) {
                        setting(s.test, s.colony, "strategy.mode", "advisory");
                     } else {
                        s.actor.getCitizenData().setPaused(true);
                     }

                     s.test.assertTrue(!current(s), "The declared native bill/authority/pause withdrawal must actually invalidate the existing work lease");
                     s.write("live-withdrawal", s.kind.name());
                  }
               }
            }

            long releaseDue = s.kind == FoundingProspectingArrivalGuardGameTest.Kind.ORIGINAL_LEASE ? s.lease + 1L : s.trigger;
            if (s.arrival >= 0L && releaseDue > 0L && now >= releaseDue + 6L) {
               s.test
                  .assertTrue(
                     s.pastShortExpiry
                        && !current(s)
                        && field(s.actor, "bush") == null
                        && ((Number)field(s.actor, "prospectingArrivalUntil")).longValue() == 0L
                        && !running(s.actor)
                        && !s.lastCanUse
                        && s.falseCallbacks > 0L
                        && s.lastCanUseAt >= releaseDue
                        && s.stopAt >= releaseDue,
                     "The original finite lease or actual live withdrawal must release native goal ownership without renewed work or clock/lease edits"
                  );
               s.finish("PASS_" + s.kind.name());
               s.test.succeed();
               return;
            }

            s.test.assertTrue(now - s.started < 5250L, "SETUP/UNREPRODUCED: finite guard did not reach its actual admission/arrival/release boundary");
            s.test.runAfterDelay(1L, () -> observe(s));
         } catch (Throwable failure) {
            fail(s, failure);
         }
      }
   }

   private static boolean atStand(FoundingProspectingArrivalGuardGameTest.Scene s) throws Exception {
      return s.actor.position().distanceToSqr(Vec3.atBottomCenterOf(s.portal)) < 0.4
         && (Boolean)method("WorkstationWalk", "activeDryFooting", ServerLevel.class, AbstractEntityCitizen.class).invoke(null, s.level, s.actor);
   }

   private static boolean current(FoundingProspectingArrivalGuardGameTest.Scene s) throws Exception {
      return (Boolean)method("FoundingProspecting", "current", ServerLevel.class, AbstractEntityCitizen.class, BlockPos.class)
         .invoke(null, s.level, s.actor, s.hall.getID());
   }

   private static CompoundTag receipt(FoundingProspectingArrivalGuardGameTest.Scene s) {
      return s.rack.getPersistentData().getCompound("colonyautopilot:founding_iron_prospect");
   }

   private static Object field(AbstractEntityCitizen actor, String name) throws Exception {
      for (WrappedGoal entry : actor.goalSelector.getAvailableGoals()) {
         Goal goal = entry.getGoal();
         if (goal.getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")) {
            Field field = goal.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(goal);
         }
      }

      return null;
   }

   private static boolean running(AbstractEntityCitizen actor) {
      return actor.goalSelector
         .getAvailableGoals()
         .stream()
         .anyMatch(entry -> entry.getGoal().getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip") && entry.isRunning());
   }

   private static Method method(String owner, String name, Class<?>... types) throws Exception {
      Method method = Class.forName("com.backwards.colonyautopilot." + owner).getDeclaredMethod(name, types);
      method.setAccessible(true);
      return method;
   }

   private static void clear(IItemHandlerModifiable bag) {
      for (int slot = 0; slot < bag.getSlots(); slot++) {
         bag.setStackInSlot(slot, ItemStack.EMPTY);
      }
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Invalid setting " + key);
   }

   private static RuntimeException problem(Throwable failure) {
      while (failure instanceof InvocationTargetException && failure.getCause() != null) {
         failure = failure.getCause();
      }

      LogUtils.getLogger().error("Prospecting arrival guard failed", failure);
      return failure instanceof RuntimeException runtime ? runtime : new IllegalStateException(failure);
   }

   private static void fail(FoundingProspectingArrivalGuardGameTest.Scene s, Throwable failure) {
      try {
         s.finish("FAILED: " + failure);
      } catch (Throwable close) {
         failure.addSuppressed(close);
         s.cleanup.run();
      }

      throw problem(failure);
   }

   private enum Kind {
      ORIGINAL_LEASE,
      DEMAND_WITHDRAWAL,
      ADVISORY,
      PAUSE;
   }

   private static final class Scene {
      final GameTestHelper test;
      final ServerLevel level;
      final Colony colony;
      final FakePlayer owner;
      final IBuilding hall;
      final BuildingBuilder builder;
      final TileEntityRack rack;
      final AbstractEntityCitizen actor;
      final WorkOrderBuilding order;
      final BlockPos portal;
      final FoundingProspectingArrivalGuardGameTest.Kind kind;
      final Runnable cleanup;
      final UUID uuid;
      CompoundTag originalReceipt;
      int population;
      long started;
      long previousTick;
      long lease;
      long goalExpires;
      long samples;
      long deferredReviews;
      long usableCallbacks;
      long falseCallbacks;
      long lastCanUseAt = -1L;
      long stopAt = -1L;
      long arrival = -1L;
      long trigger = -1L;
      boolean lastCanUse;
      boolean pastShortExpiry;
      boolean closed;
      Vec3 previous;
      double previousVy;
      double walked;
      BufferedWriter trace;
      Path reportPath;

      Scene(
         GameTestHelper test,
         ServerLevel level,
         Colony colony,
         FakePlayer owner,
         IBuilding hall,
         BuildingBuilder builder,
         TileEntityRack rack,
         AbstractEntityCitizen actor,
         WorkOrderBuilding order,
         BlockPos portal,
         FoundingProspectingArrivalGuardGameTest.Kind kind,
         Runnable cleanup
      ) {
         this.test = test;
         this.level = level;
         this.colony = colony;
         this.owner = owner;
         this.hall = hall;
         this.builder = builder;
         this.rack = rack;
         this.actor = actor;
         this.order = order;
         this.portal = portal;
         this.kind = kind;
         this.cleanup = cleanup;
         this.uuid = actor.getUUID();
      }

      void openTrace() throws Exception {
         Path xml = Path.of(System.getProperty("colonyautopilot.gameTestReport", "arrival-guards.xml")).toAbsolutePath();
         String prefix = xml.getFileName().toString().replaceFirst("\\.xml$", "") + "-arrival-guard-" + this.kind.name().toLowerCase(Locale.ROOT);
         this.reportPath = xml.resolveSibling(prefix + ".json");
         this.trace = new BufferedWriter(
            new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(xml.resolveSibling(prefix + ".jsonl.gz")), true), StandardCharsets.UTF_8)
         );
      }

      void write(String event, Object detail) throws Exception {
         if (this.trace != null && !this.closed) {
            LinkedHashMap<String, Object> row = new LinkedHashMap<>();
            row.put("tick", this.level.getGameTime());
            row.put("event", event);
            row.put("kind", this.kind.name());
            row.put("uuid", this.uuid.toString());
            row.put("position", List.of(this.actor.getX(), this.actor.getY(), this.actor.getZ()));
            row.put("velocity", List.of(this.actor.getDeltaMovement().x, this.actor.getDeltaMovement().y, this.actor.getDeltaMovement().z));
            row.put("onGround", this.actor.onGround());
            row.put("nativeAi", String.valueOf(((EntityCitizen)this.actor).getCitizenAI().getState()));
            row.put("bush", String.valueOf(FoundingProspectingArrivalGuardGameTest.field(this.actor, "bush")));
            row.put("arrivalUntil", FoundingProspectingArrivalGuardGameTest.field(this.actor, "prospectingArrivalUntil"));
            row.put("goalRunning", FoundingProspectingArrivalGuardGameTest.running(this.actor));
            row.put("originalLease", this.lease);
            row.put("originalGoalExpires", this.goalExpires);
            row.put("detail", detail);
            this.trace.write(FoundingProspectingArrivalGuardGameTest.GSON.toJson(row));
            this.trace.newLine();
            if (this.level.getGameTime() % 200L == 0L) {
               this.trace.flush();
            }
         }
      }

      void closeTrace() {
         try {
            if (this.trace != null) {
               this.trace.close();
               this.trace = null;
            }
         } catch (Exception failure) {
            LogUtils.getLogger().error("Could not close arrival guard trace", failure);
         }
      }

      void finish(String result) throws Exception {
         if (!this.closed) {
            try {
               this.write("closed", result);
               LinkedHashMap<String, Object> row = new LinkedHashMap<>();
               row.put("result", result);
               row.put("kind", this.kind.name());
               row.put("actorUuid", this.uuid.toString());
               row.put("started", this.started);
               row.put("finished", this.level.getGameTime());
               row.put("supportedArrival", this.arrival);
               row.put("originalGoalExpires", this.goalExpires);
               row.put("originalLease", this.lease);
               row.put("pastShortGoalExpiry", this.pastShortExpiry);
               row.put("withdrawalAt", this.trigger);
               row.put("nativeStopAt", this.stopAt);
               row.put("lastNativeCanUseAt", this.lastCanUseAt);
               row.put("lastNativeCanUse", this.lastCanUse);
               row.put("usableCallbacks", this.usableCallbacks);
               row.put("falseCallbacks", this.falseCallbacks);
               row.put("deferredPlannerReviews", this.deferredReviews);
               row.put("movementSamples", this.samples);
               row.put("walked", this.walked);
               row.put("originalReceipt", String.valueOf(this.originalReceipt));
               row.put("finalReceipt", FoundingProspectingArrivalGuardGameTest.receipt(this).toString());
               row.put(
                  "declaredControl",
                  "Only this colony's future supplyFirstBuilder dispatches are deferred after a real native bill admits the trip. Entity AI, Goal callbacks, world clock and lease advance naturally; no pose/cache/receipt/lease/clock writes. Explicit single bill/advisory/pause input applies only in the named withdrawal case."
               );
               row.put("notUnpausedSchedulerOrRealParcelProof", true);
               if (this.reportPath != null) {
                  Files.writeString(this.reportPath, FoundingProspectingArrivalGuardGameTest.GSON.toJson(row) + "\n");
               }
            } finally {
               this.closed = true;
               FoundingProspectingArrivalGuardGameTest.observed.remove(this.actor);
               this.closeTrace();
               this.cleanup.run();
            }
         }
      }
   }
}
