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
import com.minecolonies.api.colony.claim.IChunkClaimData;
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
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.zip.GZIPOutputStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

@GameTestHolder("colonyautopilot_prospecting_arrival")
@PrefixGameTestTemplate(false)
public final class FoundingProspectingArrivalGameTest {
   public static final String NAMESPACE = "colonyautopilot_prospecting_arrival";
   private static final String RECEIPT = "colonyautopilot:founding_iron_prospect";
   private static final String CARGO = "colonyautopilot:founding_log";
   private static final String PARCEL = "colonyautopilot:first_builder_parcel";
   private static final Map<AbstractEntityCitizen, FoundingProspectingArrivalGameTest.Scene> observed = new IdentityHashMap<>();
   private static final Gson GSON = new GsonBuilder().serializeNulls().create();

   @GameTest(template = "colony", templateNamespace = "colonyautopilot_prospecting_arrival", batch = "prospecting_arrival_parcel", timeoutTicks = 9000)
   public static void actualFrontierArrivalWaitsForTheOriginalLeaseWhileAnotherFounderDeliversARealParcel(GameTestHelper test) throws Exception {
      prepare(test);
   }

   private static void prepare(GameTestHelper test) throws Exception {
      ServerLevel level = test.getLevel();
      BlockPos at = test.absolutePos(new BlockPos(86000, 80, 48));
      ArrayList<ChunkPos> forced = new ArrayList<>();

      for (int x = at.getX() - 96 >> 4; x <= at.getX() + 96 >> 4; x++) {
         for (int z = at.getZ() - 96 >> 4; z <= at.getZ() + 96 >> 4; z++) {
            level.getChunk(x, z);
            level.setChunkForced(x, z, true);
            forced.add(new ChunkPos(x, z));
         }
      }

      if (StructurePacks.getStructurePack("Caledonia") != null && level.isPositionEntityTicking(at)) {
         FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "ProspectArrival"));
         owner.setPos(Vec3.atBottomCenterOf(at));
         owner.setInvulnerable(true);
         level.addNewPlayer(owner);
         Colony colony = (Colony)IColonyManager.getInstance().createColony(level, at, owner, "Paid arrival handoff", "Caledonia");
         NativeCoordinatedSiteGameTests.prepareGround(test, colony, at);
         IColonyManager manager = IColonyManager.getInstance();

         for (ChunkPos chunkPos : forced) {
            LevelChunk chunk = level.getChunk(chunkPos.x, chunkPos.z);
            BlockPos sample = new BlockPos(chunkPos.getMinBlockX(), at.getY(), chunkPos.getMinBlockZ());
            if (manager.getColonyByPosFromWorld(level, sample) == null) {
               IChunkClaimData known = manager.getClaimData(level.dimension(), chunkPos);
               IChunkClaimData claim = known == null ? colony.claimNewChunk(chunkPos) : known;
               claim.addColony(colony.getID(), chunk);
               claim.setOwningColony(colony.getID(), chunk);
            }

            test.assertTrue(
               manager.getColonyByPosFromWorld(level, sample) == colony,
               "SETUP: the complete ordinary parcel route must be in the fixture colony's real claimed domain"
            );
         }

         for (BlockPos cell : BlockPos.betweenClosed(at.offset(-24, -2, -24), at.offset(24, -2, 96))) {
            level.setBlockAndUpdate(cell, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(cell.above(), Blocks.GRASS_BLOCK.defaultBlockState());
         }

         for (BlockPos cell : BlockPos.betweenClosed(at.offset(-24, 0, -24), at.offset(24, 4, 96))) {
            level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
         }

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

         level.setDayTime(6000L);
         IBuilding hall = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, at, "fundamentals/townhall", 0);
         BoolSetting arrivals = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (arrivals.getValue()) {
            arrivals.trigger();
         }

         BuildingBuilder builder = (BuildingBuilder)NativeStrategicGovernorGameTests.hut(
            test, colony, ModBlocks.blockHutBuilder, at.south(84), "fundamentals/builder", 1
         );
         NativeStrategicGovernorGameTests.staff(
            test, colony, builder, (WorkerBuildingModule)builder.getModule(WorkerBuildingModule.class), builder.getID().south()
         );
         IBuilding project = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutHome, at.south(90).east(12), "fundamentals/residence", 0);
         WorkOrderBuilding order = WorkOrderBuilding.create(WorkOrderType.BUILD, project);
         colony.getWorkManager().addWorkOrder(order, true);
         order.setClaimedBy(builder.getID());
         builder.setWorkOrder(order);
         ((BuildingResourcesModule)builder.getModule(BuildingModules.BUILDING_RESOURCES)).addNeededResource(new ItemStack(ModBlocks.blockRack), 1);
         TileEntityRack rack = (TileEntityRack)level.getBlockEntity(at);
         TileEntityRack destination = (TileEntityRack)level.getBlockEntity(builder.getID());
         clear(rack.getInventory());
         clear(destination.getInventory());
         rack.getInventory().setStackInSlot(0, new ItemStack(Items.COBBLESTONE, 16));
         rack.getInventory().setStackInSlot(1, new ItemStack(Items.STICK, 4));
         rack.getInventory().setStackInSlot(2, new ItemStack(Items.OAK_PLANKS, 16));
         rack.getInventory().setStackInSlot(3, new ItemStack(Items.BREAD, 64));
         rack.getInventory().setStackInSlot(4, new ItemStack((ItemLike)BuiltInRegistries.ITEM.get(ResourceLocation.parse("structurize:sceptergold"))));
         rack.getInventory().setStackInSlot(5, new ItemStack(Items.DIRT, 4));
         BlockPos table = at.east();
         level.setBlockAndUpdate(table, Blocks.CRAFTING_TABLE.defaultBlockState());
         rack.getPersistentData().putLong("colonyautopilot:founding_table", table.asLong());
         AbstractEntityCitizen actor = adult(colony, level, at.north(2));
         AbstractEntityCitizen helper = adult(colony, level, at.south());
         actor.getCitizenData().getInventory().setStackInSlot(0, new ItemStack(Items.STONE_PICKAXE));
         helper.getCitizenData().getInventory().setStackInSlot(0, new ItemStack(Items.STONE_PICKAXE));
         BlockPos portal = at.west(8);
         CompoundTag legacy = new CompoundTag();
         legacy.putLong("entrance", portal.asLong());
         legacy.putInt("heading", 0);
         legacy.putInt("segment", 0);
         legacy.putInt("cuts", 0);
         legacy.putInt("maxCutsGlobal", 144);
         rack.getPersistentData().put("colonyautopilot:founding_iron_prospect", legacy);
         ArrayList<BlockPos> clearance = new ArrayList<>();

         for (int segment = 1; segment <= 2; segment++) {
            BlockPos next = portal.north(segment).below(segment);

            for (int height = 2; height >= 0; height--) {
               BlockPos cut = next.above(height);
               clearance.add(cut);
               level.setBlockAndUpdate(cut, Blocks.STONE.defaultBlockState());
            }

            level.setBlockAndUpdate(next.below(), Blocks.STONE.defaultBlockState());
         }

         FoundingProspectingArrivalGameTest.Scene scene = new FoundingProspectingArrivalGameTest.Scene(
            test, level, colony, owner, hall, builder, rack, destination, actor, helper, order, portal, List.copyOf(clearance), List.copyOf(forced)
         );
         test.runAfterDelay(
            20L,
            () -> {
               try {
                  for (ICitizenData person : colony.getCitizenManager().getCitizens()) {
                     person.setPaused(person != actor.getCitizenData());
                     person.getEntity().ifPresent(entity -> {
                        entity.setNoAi(true);
                        entity.setPersistenceRequired();
                     });
                  }

                  setting(test, colony, "growth.enabled", "true");
                  String action = supply(scene);
                  test.assertTrue(
                     demand(scene) && receipt(scene).getInt("worker") == actor.getCitizenData().getId(),
                     "SETUP: the real native Rack bill must bind the original prospector: " + action
                  );
                  actor.setPos(Vec3.atBottomCenterOf(portal));
                  actor.setOnGround(true);

                  for (int paid = 1; paid <= 3; paid++) {
                     action = prospect(scene);
                     test.assertTrue(
                        receipt(scene).getInt("cuts") == paid
                           && damage(actor) == paid
                           && count(actor.getCitizenData().getInventory(), Items.COBBLESTONE) == paid,
                        "SETUP: every starting cut must remove real stone and pay its actual drop/tool use: " + action
                     );
                  }

                  test.assertTrue(
                     clearance.subList(0, 3).stream().allMatch(level::isEmptyBlock)
                        && clearance.subList(3, 6).stream().allMatch(pos -> level.getBlockState(pos).is(Blocks.STONE))
                        && count(rack.getInventory(), Items.COBBLESTONE) == 16,
                     "SETUP: exactly the first three clearance cells are paid"
                  );
                  scene.population = colony.getCitizenManager().getCurrentCitizenCount();
                  scene.started = level.getGameTime();
                  scene.previousTick = scene.started;
                  scene.previousActor = actor.position();
                  scene.previousHelper = helper.position();
                  scene.previousActorVy = actor.getDeltaMovement().y;
                  scene.previousHelperVy = helper.getDeltaMovement().y;
                  scene.openTrace();
                  observed.put(actor, scene);
                  observed.put(helper, scene);
                  scene.write("measurement-start", actor, null);
                  actor.setNoAi(false);
                  prospect(scene);
                  test.runAfterDelay(1L, () -> observe(scene));
               } catch (Throwable failure) {
                  fail(scene, failure);
               }
            }
         );
      } else {
         test.runAfterDelay(5L, () -> {
            try {
               prepare(test);
            } catch (Throwable failure) {
               throw problem(failure);
            }
         });
      }
   }

   private static void observe(FoundingProspectingArrivalGameTest.Scene s) {
      if (!s.closed) {
         try {
            long now = s.level.getGameTime();
            identity(s);
            movement(s, now);
            s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
            if ((now - s.started) % 20L == 0L) {
               s.lastSupply = supply(s);
               s.write("supply", s.actor, s.lastSupply);
            }

            s.write("tick", s.actor, null);
            s.write("tick", s.helper, null);
            s.test.assertTrue(now - s.started < 8200L, "SETUP/UNREPRODUCED: finite native sequence did not close: " + s.stage + " " + s.lastSupply);
            if (s.stage == 0) {
               s.test
                  .assertTrue(
                     receipt(s).getInt("cuts") == 3 && damage(s.actor) == 3 && cobbleTotal(s) == 19,
                     "The real first paid return must preserve three cuts, actual wear and all nineteen physical cobble"
                  );
               if (!s.actor.getPersistentData().contains("colonyautopilot:founding_log")) {
                  s.test
                     .assertTrue(
                        count(s.actor.getCitizenData().getInventory(), Items.COBBLESTONE) == 0
                           && count(s.rack.getInventory(), Items.COBBLESTONE) == 19
                           && s.actorWalked > 3.0
                           && inReach(s, s.actor, s.hall.getID()),
                        "SETUP: the original actor must physically walk and deposit its genuine first load at Hall"
                     );
                  s.firstReturnAt = now;
                  s.firstReturnWalked = s.actorWalked;
                  s.stage = 1;
                  ((BuildingResourcesModule)s.builder.getModule(BuildingModules.BUILDING_RESOURCES)).addNeededResource(new ItemStack(Items.DIRT), 4);
                  s.helper.getCitizenData().setPaused(false);
                  s.helper.setNoAi(false);
                  s.lastSupply = supply(s);
                  s.write("parcel-and-outbound-admission", s.actor, s.lastSupply);
               }
            } else if (s.stage == 1) {
               s.test
                  .assertTrue(
                     receipt(s).getInt("cuts") == 3 && damage(s.actor) == 3 && cobbleTotal(s) == 19,
                     "No extra clearance payment may be credited before the real parcel/frontier overlap is admitted"
                  );
               if (s.helper.getPersistentData().contains("colonyautopilot:first_builder_parcel")) {
                  CompoundTag parcel = s.helper.getPersistentData().getCompound("colonyautopilot:first_builder_parcel");
                  ItemStack paid = ItemStack.parseOptional(s.level.registryAccess(), parcel.getCompound("stack"));
                  s.test
                     .assertTrue(
                        parcel.getInt("order") == s.order.getID()
                           && parcel.getLong("destination") == s.builder.getID().asLong()
                           && ItemStack.matches(paid, new ItemStack(Items.DIRT, 4))
                           && count(s.helper.getCitizenData().getInventory(), Items.DIRT) == 4
                           && count(s.rack.getInventory(), Items.DIRT) == 0
                           && count(s.destination.getInventory(), Items.DIRT) == 0,
                        "SETUP: another original founder must carry a real Hall-debited four-dirt parcel for this exact native Builder order"
                     );
                  s.test
                     .assertTrue(
                        demand(s)
                           && current(s)
                           && s.portal.equals(goalField(s.actor, "bush"))
                           && "UNPAID_WORK".equals(String.valueOf(goalField(s.actor, "prospectingPurpose"))),
                        "SETUP: the live original lease must install the actual unpaid frontier trip through the ordinary dispatcher"
                     );
                  s.parcelAt = now;
                  s.originalGoalExpires = ((Number)goalField(s.actor, "expires")).longValue();
                  s.stage = 2;
                  s.write("overlap-admitted", s.actor, parcel.toString());
               }
            } else if (s.stage == 2) {
               s.test
                  .assertTrue(
                     dirtTotal(s) == 4 && cobbleTotal(s) == 19 && receipt(s).getInt("cuts") == 3 && damage(s.actor) == 3,
                     "The independent parcel cannot grant materials or authorize prospecting cuts during this delayed review"
                  );
               if (s.arrivalAt < 0L && atSupportedFrontier(s)) {
                  s.arrivalAt = now;
                  s.arrivalLease = receipt(s).getLong("leaseUntil");
                  s.arrivalReviewed = receipt(s).getLong("lastReviewedAt");
                  s.actorAtArrival = s.actor.position();
                  s.test
                     .assertTrue(
                        current(s)
                           && s.arrivalLease > now
                           && !s.actor.getPersistentData().contains("colonyautopilot:founding_log")
                           && !s.actor.getPersistentData().contains("colonyautopilot:first_builder_parcel"),
                        "SETUP: actual supported arrival must be unladen and retain the original live lease"
                     );
                  s.write("actual-supported-arrival", s.actor, null);
               }

               if (s.arrivalAt >= 0L && s.helper.getPersistentData().contains("colonyautopilot:first_builder_parcel")) {
                  s.test
                     .assertTrue(
                        current(s)
                           && receipt(s).getLong("leaseUntil") == s.arrivalLease
                           && receipt(s).getLong("lastReviewedAt") == s.arrivalReviewed
                           && receipt(s).getInt("segment") == 0,
                        "The real parcel delay must not rewrite/renew the original prospecting lease or consume frontier arrival"
                     );
                  if (!s.portal.equals(goalField(s.actor, "bush"))) {
                     s.arrivalHeld = false;
                     if (s.releasedAt < 0L) {
                        s.releasedAt = now;
                        s.write("arrival-target-released", s.actor, null);
                     }
                  }

                  if (s.actor.position().distanceToSqr(Vec3.atBottomCenterOf(s.portal)) >= 0.4) {
                     s.arrivalHeld = false;
                     if (s.departedAt < 0L) {
                        s.departedAt = now;
                        s.write("departed-frontier", s.actor, null);
                     }
                  }

                  if (now > s.originalGoalExpires) {
                     s.heldBeyondGoalExpiry = s.heldBeyondGoalExpiry | s.arrivalHeld;
                  }
               }

               if (!s.helper.getPersistentData().contains("colonyautopilot:first_builder_parcel")) {
                  s.test
                     .assertTrue(
                        s.arrivalAt >= 0L
                           && count(s.destination.getInventory(), Items.DIRT) == 4
                           && count(s.helper.getCitizenData().getInventory(), Items.DIRT) == 0
                           && s.helperWalked > 60.0,
                        "SETUP/UNREPRODUCED: the real long parcel must physically reach Builder after the frontier arrival"
                     );
                  s.parcelDeliveredAt = now;
                  s.write("parcel-physically-delivered", s.helper, null);
                  s.test
                     .assertTrue(
                        now > s.originalGoalExpires + 20L, "SETUP/UNREPRODUCED: real parcel overlap did not exceed this outbound goal's original short expiry"
                     );
                  if (!s.arrivalHeld) {
                     s.test
                        .assertTrue(
                           s.departedAt >= s.arrivalAt && s.leisureMovementChanges > 0,
                           "SETUP/UNREPRODUCED: target release occurred but native leisure did not produce the claimed physical departure"
                        );
                  }

                  s.test
                     .assertTrue(
                        s.arrivalHeld && s.heldBeyondGoalExpiry,
                        "ARRIVAL_HANDOFF: an actually arrived unpaid prospector must retain its original finite lease ownership while another founder's real Builder parcel delays the next review; released="
                           + s.releasedAt
                           + " departed="
                           + s.departedAt
                           + " leisureChanges="
                           + s.leisureMovementChanges
                     );
                  s.stage = 3;
                  s.resumedWalkStart = s.actorWalked;
               }
            } else {
               int cuts = receipt(s).getInt("cuts");
               s.test
                  .assertTrue(
                     cuts >= 3 && cuts <= 6 && damage(s.actor) == cuts && cobbleTotal(s) == 16 + cuts && dirtTotal(s) == 4,
                     "Normal post-parcel resumption must pay every further clearance drop/tool use without duplicating parcel or spoil"
                  );
               if (cuts > 3 && s.resumedAt < 0L) {
                  s.resumedAt = now;
                  s.write("planner-paid-next-clearance", s.actor, null);
               }

               if (cuts == 6 && !s.actor.getPersistentData().contains("colonyautopilot:founding_log")) {
                  s.test
                     .assertTrue(
                        count(s.rack.getInventory(), Items.COBBLESTONE) == 22
                           && count(s.actor.getCitizenData().getInventory(), Items.COBBLESTONE) == 0
                           && s.clearance.stream().allMatch(s.level::isEmptyBlock)
                           && inReach(s, s.actor, s.hall.getID())
                           && s.actorWalked - s.resumedWalkStart > 4.0
                           && s.resumedAt > s.parcelDeliveredAt,
                        "Only the original actor's real second paid return may close the native six-cut/handoff sequence"
                     );
                  s.write("paid-second-return-complete", s.actor, null);
                  s.finish("PASS_NATIVE_ARRIVAL_PARCEL_AND_PAID_RESUMPTION");
                  s.test.succeed();
                  return;
               }
            }

            s.test.runAfterDelay(1L, () -> observe(s));
         } catch (Throwable failure) {
            fail(s, failure);
         }
      }
   }

   public static void goalCallback(AbstractEntityCitizen actor, String method, Boolean result) {
      FoundingProspectingArrivalGameTest.Scene s = observed.get(actor);
      if (s != null && !s.closed) {
         try {
            s.write("goal-" + method, actor, result);
         } catch (Throwable failure) {
            throw problem(failure);
         }
      }
   }

   public static void leisureCallback(AbstractEntityCitizen actor, String method, boolean returning) {
      FoundingProspectingArrivalGameTest.Scene s = observed.get(actor);
      if (s != null && !s.closed && actor == s.actor) {
         try {
            String key = method + ":" + s.level.getGameTime();
            Map<String, Object> state = control(actor);
            if (!returning) {
               s.leisureBefore.put(key, state);
            } else {
               Map<String, Object> before = s.leisureBefore.remove(key);
               if (s.arrivalAt >= 0L
                  && s.helper.getPersistentData().contains("colonyautopilot:first_builder_parcel")
                  && before != null
                  && !before.equals(state)) {
                  s.leisureMovementChanges++;
                  s.write("native-leisure-controller-change", actor, Map.of("method", method, "before", before, "after", state));
               }
            }

            s.write("leisure-" + (returning ? "return-" : "head-") + method, actor, null);
         } catch (Throwable failure) {
            throw problem(failure);
         }
      }
   }

   private static void movement(FoundingProspectingArrivalGameTest.Scene s, long now) throws Exception {
      s.test.assertTrue(now == s.previousTick + 1L, "Every measured native tick must be observed without a movement gap");
      Vec3 a = s.actor.position().subtract(s.previousActor);
      Vec3 b = s.helper.position().subtract(s.previousHelper);
      s.test
         .assertTrue(
            FoundingMovementAudit.ordinaryStep(a, s.previousActorVy) && FoundingMovementAudit.ordinaryStep(b, s.previousHelperVy),
            "Only continuous native movement may satisfy arrival/parcel/return; no replacement, teleport or fixture pose edit"
         );
      s.actorWalked = s.actorWalked + a.length();
      s.helperWalked = s.helperWalked + b.length();
      s.previousActor = s.actor.position();
      s.previousHelper = s.helper.position();
      s.previousActorVy = s.actor.getDeltaMovement().y;
      s.previousHelperVy = s.helper.getDeltaMovement().y;
      s.previousTick = now;
      s.movementTicks++;
   }

   private static void identity(FoundingProspectingArrivalGameTest.Scene s) {
      s.test
         .assertTrue(
            s.actor.isAlive()
               && s.helper.isAlive()
               && s.actor.getUUID().equals(s.actorUuid)
               && s.helper.getUUID().equals(s.helperUuid)
               && s.actor.getCitizenData().getEntity().orElse(null) == s.actor
               && s.helper.getCitizenData().getEntity().orElse(null) == s.helper
               && s.colony.getCitizenManager().getCurrentCitizenCount() == s.population
               && s.actor.getCitizenData().getJob() == null
               && s.helper.getCitizenData().getJob() == null
               && s.builder.getWorkOrder() == s.order
               && s.order.getClaimedBy().equals(s.builder.getID())
               && damage(s.helper) == 0,
            "Preserve original actors/jobs, real native Builder order/claim and the independent helper's unused tool"
         );
   }

   private static boolean atSupportedFrontier(FoundingProspectingArrivalGameTest.Scene s) throws Exception {
      return s.actor.position().distanceToSqr(Vec3.atBottomCenterOf(s.portal)) < 0.4
         && (Boolean)method("WorkstationWalk", "activeDryFooting", ServerLevel.class, AbstractEntityCitizen.class).invoke(null, s.level, s.actor);
   }

   private static boolean inReach(FoundingProspectingArrivalGameTest.Scene s, AbstractEntityCitizen actor, BlockPos at) throws Exception {
      return (Boolean)method("HutRecipeProcurement", "inReach", ServerLevel.class, AbstractEntityCitizen.class, BlockPos.class)
         .invoke(null, s.level, actor, at);
   }

   private static boolean current(FoundingProspectingArrivalGameTest.Scene s) throws Exception {
      return (Boolean)method("FoundingProspecting", "current", ServerLevel.class, AbstractEntityCitizen.class, BlockPos.class)
         .invoke(null, s.level, s.actor, s.hall.getID());
   }

   private static boolean demand(FoundingProspectingArrivalGameTest.Scene s) throws Exception {
      return (Boolean)method("HutRecipeProcurement", "prospectingDemandCurrent", IColony.class, ServerLevel.class, IBuilding.class, TileEntityRack.class)
         .invoke(null, s.colony, s.level, s.hall, s.rack);
   }

   private static String supply(FoundingProspectingArrivalGameTest.Scene s) throws Exception {
      return (String)method("HutRecipeProcurement", "supplyFirstBuilder", IColony.class, ServerLevel.class).invoke(null, s.colony, s.level);
   }

   private static String prospect(FoundingProspectingArrivalGameTest.Scene s) throws Exception {
      return (String)method(
            "FoundingProspecting", "review", IColony.class, ServerLevel.class, IBuilding.class, TileEntityRack.class, AbstractEntityCitizen.class
         )
         .invoke(null, s.colony, s.level, s.hall, s.rack, s.actor);
   }

   private static CompoundTag receipt(FoundingProspectingArrivalGameTest.Scene s) {
      return s.rack.getPersistentData().getCompound("colonyautopilot:founding_iron_prospect");
   }

   private static Object goalField(AbstractEntityCitizen actor, String name) throws Exception {
      for (WrappedGoal entry : actor.goalSelector.getAvailableGoals()) {
         Goal goal = entry.getGoal();
         if (goal.getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")) {
            try {
               Field field = goal.getClass().getDeclaredField(name);
               field.setAccessible(true);
               return field.get(goal);
            } catch (NoSuchFieldException absent) {
               return null;
            }
         }
      }

      return null;
   }

   private static Map<String, Object> control(AbstractEntityCitizen actor) {
      MoveControl move = actor.getMoveControl();
      LinkedHashMap<String, Object> map = new LinkedHashMap<>();
      map.put("navigationTarget", String.valueOf(actor.getNavigation().getTargetPos()));
      map.put("navigationDone", actor.getNavigation().isDone());
      map.put("wanted", List.of(move.getWantedX(), move.getWantedY(), move.getWantedZ()));
      map.put("wantedSpeed", move.getSpeedModifier());
      map.put("hasWanted", move.hasWanted());
      return map;
   }

   private static int cobbleTotal(FoundingProspectingArrivalGameTest.Scene s) {
      return physicalTotal(s, Items.COBBLESTONE);
   }

   private static int dirtTotal(FoundingProspectingArrivalGameTest.Scene s) {
      return physicalTotal(s, Items.DIRT);
   }

   private static int physicalTotal(FoundingProspectingArrivalGameTest.Scene s, Item item) {
      int total = count(s.rack.getInventory(), item)
         + count(s.destination.getInventory(), item)
         + s.colony.getCitizenManager().getCitizens().stream().mapToInt(person -> count(person.getInventory(), item)).sum();
      return total
         + s.level
            .getEntitiesOfClass(ItemEntity.class, new AABB(s.hall.getID()).inflate(110.0, 12.0, 110.0))
            .stream()
            .filter(entity -> entity.getItem().is(item))
            .mapToInt(entity -> entity.getItem().getCount())
            .sum();
   }

   private static AbstractEntityCitizen adult(Colony colony, ServerLevel level, BlockPos at) {
      ICitizenData person = colony.getCitizenManager().createAndRegisterCivilianData();
      colony.getCitizenManager().spawnOrCreateCivilian(person, level, List.of(at), true);
      person.setSaturation(20.0);
      clear(person.getInventory());
      AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElseThrow();
      actor.setPos(Vec3.atBottomCenterOf(at));
      actor.setOnGround(true);
      actor.setNoAi(true);
      actor.setPersistenceRequired();
      return actor;
   }

   private static int damage(AbstractEntityCitizen actor) {
      return actor.getCitizenData().getInventory().getStackInSlot(0).getDamageValue();
   }

   private static int count(IItemHandler bag, Item item) {
      int result = 0;

      for (int slot = 0; slot < bag.getSlots(); slot++) {
         ItemStack stack = bag.getStackInSlot(slot);
         if (stack.is(item)) {
            result += stack.getCount();
         }
      }

      return result;
   }

   private static void clear(IItemHandlerModifiable bag) {
      for (int slot = 0; slot < bag.getSlots(); slot++) {
         bag.setStackInSlot(slot, ItemStack.EMPTY);
      }
   }

   private static Method method(String owner, String name, Class<?>... types) throws Exception {
      Method result = Class.forName("com.backwards.colonyautopilot." + owner).getDeclaredMethod(name, types);
      result.setAccessible(true);
      return result;
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Invalid setting " + key);
   }

   private static RuntimeException problem(Throwable failure) {
      while (failure instanceof InvocationTargetException && failure.getCause() != null) {
         failure = failure.getCause();
      }

      LogUtils.getLogger().error("Prospecting arrival fixture failed", failure);
      return failure instanceof RuntimeException runtime ? runtime : new IllegalStateException(failure);
   }

   private static void fail(FoundingProspectingArrivalGameTest.Scene s, Throwable failure) {
      try {
         s.finish("FAILED: " + failure);
      } catch (Throwable close) {
         failure.addSuppressed(close);
      }

      throw problem(failure);
   }

   private static final class Scene {
      final GameTestHelper test;
      final ServerLevel level;
      final Colony colony;
      final FakePlayer owner;
      final IBuilding hall;
      final BuildingBuilder builder;
      final TileEntityRack rack;
      final TileEntityRack destination;
      final AbstractEntityCitizen actor;
      final AbstractEntityCitizen helper;
      final WorkOrderBuilding order;
      final BlockPos portal;
      final List<BlockPos> clearance;
      final List<ChunkPos> forced;
      final UUID actorUuid;
      final UUID helperUuid;
      final Map<String, Map<String, Object>> leisureBefore = new LinkedHashMap<>();
      BufferedWriter trace;
      Path reportPath;
      int population;
      int stage;
      long started;
      long previousTick;
      long movementTicks;
      long firstReturnAt = -1L;
      long parcelAt = -1L;
      long arrivalAt = -1L;
      long arrivalLease = -1L;
      long arrivalReviewed = -1L;
      long originalGoalExpires = -1L;
      long releasedAt = -1L;
      long departedAt = -1L;
      long parcelDeliveredAt = -1L;
      long resumedAt = -1L;
      int leisureMovementChanges;
      boolean closed;
      boolean arrivalHeld = true;
      boolean heldBeyondGoalExpiry;
      String lastSupply = "not reviewed";
      Vec3 previousActor;
      Vec3 previousHelper;
      Vec3 actorAtArrival;
      double previousActorVy;
      double previousHelperVy;
      double actorWalked;
      double helperWalked;
      double firstReturnWalked;
      double resumedWalkStart;

      Scene(
         GameTestHelper test,
         ServerLevel level,
         Colony colony,
         FakePlayer owner,
         IBuilding hall,
         BuildingBuilder builder,
         TileEntityRack rack,
         TileEntityRack destination,
         AbstractEntityCitizen actor,
         AbstractEntityCitizen helper,
         WorkOrderBuilding order,
         BlockPos portal,
         List<BlockPos> clearance,
         List<ChunkPos> forced
      ) {
         this.test = test;
         this.level = level;
         this.colony = colony;
         this.owner = owner;
         this.hall = hall;
         this.builder = builder;
         this.rack = rack;
         this.destination = destination;
         this.actor = actor;
         this.helper = helper;
         this.order = order;
         this.portal = portal;
         this.clearance = clearance;
         this.forced = forced;
         this.actorUuid = actor.getUUID();
         this.helperUuid = helper.getUUID();
      }

      void openTrace() throws Exception {
         Path report = Path.of(System.getProperty("colonyautopilot.gameTestReport", "arrival.xml")).toAbsolutePath();
         this.reportPath = report.resolveSibling(report.getFileName().toString().replaceFirst("\\.xml$", "") + "-prospecting-arrival-findings.json");
         Path path = report.resolveSibling(report.getFileName().toString().replaceFirst("\\.xml$", "") + "-prospecting-arrival-native.jsonl.gz");
         this.trace = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(path), true), StandardCharsets.UTF_8));
         Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
               if (this.trace != null) {
                  this.trace.close();
               }
            } catch (Exception var2x) {
            }
         }, "arrival-fixture-trace"));
      }

      void write(String event, AbstractEntityCitizen who, Object detail) throws Exception {
         if (this.trace != null && !this.closed) {
            LinkedHashMap<String, Object> row = new LinkedHashMap<>();
            row.put("tick", this.level.getGameTime());
            row.put("event", event);
            row.put("stage", this.stage);
            row.put("citizen", who.getCitizenData().getId());
            row.put("uuid", who.getUUID().toString());
            row.put("position", List.of(who.getX(), who.getY(), who.getZ()));
            row.put("velocity", List.of(who.getDeltaMovement().x, who.getDeltaMovement().y, who.getDeltaMovement().z));
            row.put("onGround", who.onGround());
            row.put("nativeAi", String.valueOf(((EntityCitizen)who).getCitizenAI().getState()));
            row.put("control", FoundingProspectingArrivalGameTest.control(who));
            LinkedHashMap<String, Object> goal = new LinkedHashMap<>();

            for (String name : List.of("bush", "prospectingHall", "prospectingPurpose", "expires", "travelOnly", "prospectingArrivalUntil")) {
               Object value = FoundingProspectingArrivalGameTest.goalField(who, name);
               goal.put(
                  name,
                  value instanceof BlockPos block
                     ? block.toShortString()
                     : (!(value instanceof Number) && !(value instanceof Boolean) ? String.valueOf(value) : value)
               );
            }

            row.put("goal", goal);
            if (who == this.actor && (event.equals("tick") || !event.startsWith("goal-") && !event.startsWith("leisure-"))) {
               row.put("receipt", FoundingProspectingArrivalGameTest.receipt(this).toString());
               row.put("actorCargo", this.actor.getPersistentData().getString("colonyautopilot:founding_log"));
               row.put("helperParcel", this.helper.getPersistentData().getCompound("colonyautopilot:first_builder_parcel").toString());
               row.put("actorToolDamage", FoundingProspectingArrivalGameTest.damage(this.actor));
               row.put("cobbleTotal", FoundingProspectingArrivalGameTest.cobbleTotal(this));
               row.put("dirtTotal", FoundingProspectingArrivalGameTest.dirtTotal(this));
            }

            row.put("detail", detail);
            this.trace.write(FoundingProspectingArrivalGameTest.GSON.toJson(row));
            this.trace.newLine();
            if (this.level.getGameTime() % 200L == 0L) {
               this.trace.flush();
            }
         }
      }

      void finish(String outcome) throws Exception {
         if (!this.closed) {
            this.write("closed", this.actor, outcome);
            LinkedHashMap<String, Object> result = new LinkedHashMap<>();
            result.put("result", outcome);
            result.put("stage", this.stage);
            result.put("started", this.started);
            result.put("finished", this.level.getGameTime());
            result.put("actorUuid", this.actorUuid.toString());
            result.put("helperUuid", this.helperUuid.toString());
            result.put("firstReturnAt", this.firstReturnAt);
            result.put("firstReturnWalked", this.firstReturnWalked);
            result.put("parcelAt", this.parcelAt);
            result.put("arrivalAt", this.arrivalAt);
            result.put("arrivalLease", this.arrivalLease);
            result.put("arrivalReviewed", this.arrivalReviewed);
            result.put("originalGoalExpires", this.originalGoalExpires);
            result.put("arrivalHeld", this.arrivalHeld);
            result.put("heldBeyondGoalExpiry", this.heldBeyondGoalExpiry);
            result.put("releasedAt", this.releasedAt);
            result.put("departedAt", this.departedAt);
            result.put("leisureMovementChanges", this.leisureMovementChanges);
            result.put("parcelDeliveredAt", this.parcelDeliveredAt);
            result.put("resumedAt", this.resumedAt);
            result.put("movementTicks", this.movementTicks);
            result.put("actorWalked", this.actorWalked);
            result.put("helperWalked", this.helperWalked);
            result.put("receipt", FoundingProspectingArrivalGameTest.receipt(this).toString());
            result.put("lastSupply", this.lastSupply);
            result.put(
               "declaredSetup",
               "Zero-cut legacy entrance only; actual bill binds lease; three synchronous paid starting cuts; original actor physically returns; only independent helper is released and four-dirt native bill line exposed before subsequent audited outbound. No pose/velocity/AI/lease/cache/inventory writes during either actor's measured trip."
            );
            result.put("noWholeOriginalCausalityClaim", true);
            if (this.reportPath != null) {
               Files.writeString(this.reportPath, FoundingProspectingArrivalGameTest.GSON.toJson(result) + "\n");
            }

            this.closed = true;
            FoundingProspectingArrivalGameTest.observed.remove(this.actor);
            FoundingProspectingArrivalGameTest.observed.remove(this.helper);
            if (this.trace != null) {
               this.trace.close();
               this.trace = null;
            }

            IColonyManager.getInstance().deleteColonyByWorld(this.colony.getID(), false, this.level);
            this.level.removePlayerImmediately(this.owner, RemovalReason.DISCARDED);

            for (ChunkPos chunk : this.forced) {
               this.level.setChunkForced(chunk.x, chunk.z, false);
            }
         }
      }
   }
}
