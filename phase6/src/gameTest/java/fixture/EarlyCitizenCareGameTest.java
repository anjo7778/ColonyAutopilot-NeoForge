package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.EarlyCitizenCare;
import com.backwards.colonyautopilot.ProviderMilitary;
import com.backwards.colonyautopilot.ReservedWarehouseStock;
import com.backwards.colonyautopilot.CourierMealCustody.NativeJob;
import com.backwards.colonyautopilot.CourierMealCustody.NativeState;
import com.backwards.colonyautopilot.api.MilitaryApi.Availability;
import com.backwards.colonyautopilot.api.MilitaryApi.CitizenOperation;
import com.google.common.reflect.TypeToken;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.permissions.Rank;
import com.minecolonies.api.colony.requestsystem.data.IDataStoreManager;
import com.minecolonies.api.colony.requestsystem.data.IRequestSystemDeliveryManJobDataStore;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.ITickRateStateMachine;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.entity.citizen.citizenhandlers.ICitizenDiseaseHandler;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.tileentities.AbstractTileEntityRack;
import com.minecolonies.api.util.Tuple;
import com.minecolonies.core.blocks.BlockScarecrow;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildingextensions.FarmField.Stage;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingHospital;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer.FarmerFieldsModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingKitchen.SmeltingModule;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.requestsystem.data.StandardDataStoreManager;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import com.minecolonies.core.datalistener.DiseasesListener;
import com.minecolonies.core.datalistener.model.Disease;
import com.minecolonies.core.entity.ai.minimal.EntityAISickTask;
import com.minecolonies.core.entity.ai.minimal.EntityAISickTask.DiseaseState;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameRules.BooleanValue;
import net.minecraft.world.level.GameRules.IntegerValue;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_early_care")
@PrefixGameTestTemplate(false)
public final class EarlyCitizenCareGameTest {
   private static final String BASE = "com.backwards.colonyautopilot.";
   private static final String REQUEST_PREFIX = "Colony Autopilot early care / ";
   private static final Map<IColony, EarlyCitizenCareGameTest.Scene> ALLOCATION_SCENES = new IdentityHashMap<>();

   @GameTest(template = "colony", batch = "early_care_native", timeoutTicks = 18000)
   public static void warehouseCourierAndSickWorkerPhysicallyPayForNativeTreatment(GameTestHelper test) {
      open(test, 0, 0);
   }

   @GameTest(template = "colony", batch = "early_care_authority", timeoutTicks = 1200)
   public static void pausedProtectedUndelegatedAndMilitaryPatientsCannotSpendRemedies(GameTestHelper test) {
      open(test, 1, 0);
   }

   @GameTest(template = "colony", batch = "early_care_stock", timeoutTicks = 1200)
   public static void pickupRequiresExactReachRegisteredOwnershipCapacityAndUnpromisedStock(GameTestHelper test) {
      open(test, 2, 0);
   }

   @GameTest(template = "colony", batch = "early_care_native_boundary", timeoutTicks = 1200)
   public static void hospitalAndUnknownDiseaseRetainNativeCareAuthority(GameTestHelper test) {
      open(test, 3, 0);
   }

   @GameTest(template = "colony", batch = "early_care_reserved_input", timeoutTicks = 18000)
   public static void sickChefReceivesAnAdditionalPotatoWithoutSpendingQueuedRecipeIngredients(GameTestHelper test) {
      open(test, 4, 0);
   }

   @GameTest(template = "colony", batch = "early_care_default_off", timeoutTicks = 18000)
   public static void sickMinerPaysForMeaslesCareWithOptionalEmergencyAndStrategyPlannersOff(GameTestHelper test) {
      open(test, 5, 0);
   }

   @GameTest(template = "colony", batch = "early_care_resident", timeoutTicks = 18000)
   public static void unemployedAdultPaysForNativeMeaslesCareAtTheirOwnAssignedResidence(GameTestHelper test) {
      open(test, 6, 0);
   }

   @GameTest(template = "colony", batch = "early_care_resident_guard", timeoutTicks = 1200)
   public static void homeReassignmentAndProtectedResidenceCannotSpendOldHomeRemedies(GameTestHelper test) {
      open(test, 7, 0);
   }

   @GameTest(template = "colony", batch = "early_care_courier_parcel", timeoutTicks = 18000)
   public static void sickCourierReceivesOwnRemediesWithoutConsumingItsActualPaidCustomerParcel(GameTestHelper test) {
      open(test, 8, 0);
   }

   @GameTest(template = "colony", batch = "early_care_courier_custody", timeoutTicks = 1200)
   public static void nativeCureAndPickupPreserveActualLegacyAndUnresolvedCourierCustody(GameTestHelper test) {
      open(test, 9, 0);
   }

   static void openAllocation(GameTestHelper test) {
      open(test, 10, 0);
   }

   static void openAllocationGuards(GameTestHelper test) {
      open(test, 11, 0);
   }

   @GameTest(template = "colony", batch = "early_care_waiting_meal", timeoutTicks = 4000)
   public static void hungryCourierEatsPersonalBreadWhileWaitingForMissingTreatment(GameTestHelper test) {
      open(test, 12, 0);
   }

   @GameTest(template = "colony", batch = "early_care_all_couriers_sick", timeoutTicks = 6000)
   public static void sickCourierWalksForSpareWarehouseMedicineWhenEveryCarrierIsIll(GameTestHelper test) {
      open(test, 13, 0);
   }

   @GameTest(template = "colony", batch = "early_care_sick_with_cargo", timeoutTicks = 6500)
   public static void sickRosterCanTreatCarrierWithoutSpendingThePaidCarrot(GameTestHelper test) {
      open(test, 14, 0);
   }

   @GameTest(template = "colony", batch = "early_care_deleted_delivery", timeoutTicks = 6500)
   public static void sickCarrierWithDeletedOrderCanPayForIndependentRemedies(GameTestHelper test) {
      open(test, 19, 0);
   }

   @GameTest(template = "colony", batch = "early_care_withdrawn_tasks", timeoutTicks = 6500)
   public static void illCourierTreatsWithNewStockAfterBothNativeTasksLeaveTheQueue(GameTestHelper test) {
      open(test, 18, 0);
   }

   @GameTest(template = "colony", batch = "early_care_two_parcels", timeoutTicks = 6500)
   public static void sickCourierPreservesBothCustomerRemedies(GameTestHelper test) {
      open(test, 17, 0);
   }

   @GameTest(template = "colony", batch = "early_care_critical_parcel", timeoutTicks = 6500)
   public static void criticalSickCourierKeepsTheParcelWhileColleagueIsHealthy(GameTestHelper test) {
      open(test, 16, 0);
   }

   @GameTest(template = "colony", batch = "early_care_tavern", timeoutTicks = 18000)
   public static void assignedTavernResidentPaysForNativeMeaslesCare(GameTestHelper test) {
      open(test, 15, 0);
   }

   private static void open(GameTestHelper test, int mode, int polls) {
      ServerLevel level = test.getLevel();
      BlockPos center = test.absolutePos(new BlockPos(116000 + mode * 256, 80, 16));
      ArrayList<ChunkPos> tickets = new ArrayList<>();
      boolean active = true;

      for (int x = center.getX() - 32 >> 4; x <= center.getX() + 32 >> 4; x++) {
         for (int z = center.getZ() - 32 >> 4; z <= center.getZ() + 32 >> 4; z++) {
            level.getChunk(x, z);
            level.setChunkForced(x, z, true);
            tickets.add(new ChunkPos(x, z));
            active &= level.isPositionEntityTicking(new BlockPos(x * 16 + 8, center.getY(), z * 16 + 8));
         }
      }

      if (active && StructurePacks.getStructurePack("Caledonia") != null) {
         try {
            scene(test, center, tickets, mode == 15 ? 6 : mode, mode == 15);
         } catch (Throwable error) {
            throw failure(error);
         }
      } else {
         test.assertTrue(polls < 160, "Declared early-care chunks and native Caledonia pack must load");
         test.runAfterDelay(5L, () -> open(test, mode, polls + 1));
      }
   }

   private static void scene(GameTestHelper test, BlockPos center, List<ChunkPos> tickets, int mode, boolean tavern) throws Exception {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "EarlyCare" + mode));
      owner.setPos(Vec3.atBottomCenterOf(center));
      owner.setInvulnerable(true);
      level.addNewPlayer(owner);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Finite native care", "Caledonia");
      test.assertTrue(colony != null, "Disposable care colony must register");
      boolean daylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
      int randomTicks = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
      AtomicBoolean closed = new AtomicBoolean();
      final Runnable close = () -> {
         if (closed.compareAndSet(false, true)) {
            ALLOCATION_SCENES.remove(colony);

            try {
               IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            } finally {
               owner.discard();
               tickets.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
               ((BooleanValue)level.getGameRules().getRule(GameRules.RULE_DAYLIGHT)).set(daylight, level.getServer());
               ((IntegerValue)level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING)).set(randomTicks, level.getServer());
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

         for (BlockPos at : BlockPos.betweenClosed(center.offset(-30, 0, -30), center.offset(30, 5, 30))) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
         }

         ((BooleanValue)level.getGameRules().getRule(GameRules.RULE_DAYLIGHT)).set(false, level.getServer());
         level.setDayTime(2400L);

         for (String key : List.of(
            "growth.expansion",
            "autoupgrade.enabled",
            "providence.enabled",
            "research.autoResearch",
            "workshops.warehouseStock",
            "workshops.teachRecipes",
            "cooperation.enabled",
            "tweaks.villageGolem",
            "workforce.enabled",
            "planning.earlyUniversity",
            "planning.hutProcurement",
            "housing.enabled"
         )) {
            setting(test, colony, key, "false");
         }

         for (String key : List.of(
            "growth.enabled",
            "growth.needsDriven",
            "planning.realisticProgression",
            "production.enabled",
            "planning.emergencyManagement",
            "strategy.enabled",
            "strategy.allowSpending"
         )) {
            setting(test, colony, key, "true");
         }

         setting(test, colony, "strategy.mode", "auto");

         for (String key : List.of("strategy.allowPlacement", "strategy.allowUpgrades", "strategy.allowHousing", "strategy.allowEmployment")) {
            setting(test, colony, key, "false");
         }

         if (mode >= 5) {
            setting(test, colony, "planning.emergencyManagement", "false");
            setting(test, colony, "strategy.enabled", "false");
         }

         hut(test, colony, ModBlocks.blockHutTownHall, center.north(12), "fundamentals/townhall");
         BoolSetting moveIn = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (moveIn.getValue()) {
            moveIn.trigger();
         }

         IBuilding warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.west(12), "craftsmanship/storage/warehouse");
         TileEntityRack source = rack(test, warehouse);
         IBuilding workplace = hut(
            test,
            colony,
            mode >= 8
               ? ModBlocks.blockHutDeliveryman
               : (
                  mode >= 6
                     ? (tavern ? ModBlocks.blockHutTavern : ModBlocks.blockHutHome)
                     : (mode == 5 ? ModBlocks.blockHutMiner : (mode == 4 ? ModBlocks.blockHutKitchen : ModBlocks.blockHutBuilder))
               ),
            center.east(12),
            mode >= 8
               ? "craftsmanship/storage/deliveryman"
               : (
                  mode >= 6
                     ? (tavern ? "fundamentals/tavern" : "fundamentals/residence")
                     : (mode == 5 ? "fundamentals/miner" : (mode == 4 ? "craftsmanship/luxury/kitchen" : "fundamentals/builder"))
               )
         );
         TileEntityRack rack = mode != 6 && mode < 8 ? rack(test, workplace) : (TileEntityRack)level.getBlockEntity(workplace.getID());
         IBuilding courierHut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.south(12), "craftsmanship/storage/deliveryman");
         BlockPos start = mode != 0 && mode != 4 && mode != 5 && mode != 6 ? rack.getBlockPos().south() : center.south(6);
         ICitizenData patient = mode != 6 && mode != 7 ? staff(test, colony, workplace, start) : resident(test, colony, workplace, start);
         ICitizenData courier = staff(test, colony, courierHut, courierHut.getID().north());
         if (mode >= 8) {
            test.assertTrue(
               ((CourierAssignmentModule)warehouse.getModule(CourierAssignmentModule.class)).assignCitizen(patient),
               "The sick native Courier must keep its actual Warehouse assignment"
            );
         }

         test.assertTrue(
            mode == 17 || mode == 18 || ((CourierAssignmentModule)warehouse.getModule(CourierAssignmentModule.class)).assignCitizen(courier),
            "Native Warehouse must own the original Courier"
         );
         boolean measles = mode == 5 || mode == 6 || mode == 13;
         Disease disease = DiseasesListener.getDisease(ResourceLocation.parse(measles ? "minecolonies:measles" : "minecolonies:influenza"));
         test.assertTrue(disease != null && disease.cureItems().size() == (measles ? 3 : 2), "Pinned native disease bill must exist");
         CompoundTag tag = new CompoundTag();
         CompoundTag state = new CompoundTag();
         state.putString("disease_id", disease.id().toString());
         tag.put("disease", state);
         patient.getCitizenDiseaseHandler().read(tag);
         if (mode == 13) { courier.getCitizenDiseaseHandler().read(tag.copy()); }
         test.assertTrue(patient.getCitizenDiseaseHandler().getDisease() == disease, "Declare the real native saved disease as the sole illness input");
         EarlyCitizenCareGameTest.Scene s = new EarlyCitizenCareGameTest.Scene(
            test, colony, owner, warehouse, workplace, source, rack, patient, courier, disease
         );
         colony.getPackageManager().getCloseSubscribers().add(owner);
         if (mode == 10 || mode == 11) {
            declareAllocation(s, center, mode == 10);
            if (mode == 10) {
               ALLOCATION_SCENES.put(colony, s);
            }

            if (mode == 11) {
               ItemStack named = new ItemStack(Items.POTATO);
               named.set(DataComponents.CUSTOM_NAME, Component.literal("Named stock stays exact"));
               stock(test, source.getInventory(), named);
            }

            test.runAfterDelay(5L, () -> release(s, mode, 0));
         } else if (mode == 12) {
            patient.setSaturation(0.0);
            patient.setJustAte(false);
            test.assertTrue(count(patient.getInventory(), Items.BREAD) == 16, "The original courier must start with sixteen personal bread");
            test.runAfterDelay(5L, () -> release(s, mode, 0));
         } else if (mode != 0 && mode != 4 && mode != 8 && mode != 14 && mode != 16 && mode != 17 && mode != 18 && mode != 19 && !measles) {
            stock(test, rack.getInventory(), new ItemStack(Items.CARROT, 4));
            stock(test, rack.getInventory(), new ItemStack(Items.POTATO, 4));
            test.runAfterDelay(5L, () -> release(s, mode, 0));
         } else {
            stock(test, source.getInventory(), new ItemStack(Items.CARROT, 32));
            stock(test, source.getInventory(), new ItemStack(Items.POTATO, 32));
            test.assertTrue(
               count(patient.getInventory(), Items.CARROT) == 0
                  && count(patient.getInventory(), Items.POTATO) == 0
                  && count(workplace.getItemHandlerCap(), Items.CARROT) == 0
                  && count(workplace.getItemHandlerCap(), Items.POTATO) == 0,
               "The patient and work hut start without remedies"
            );
            if (measles) {
               for (Item item : List.of(Items.POPPY, Items.DANDELION, Items.KELP)) {
                  stock(test, source.getInventory(), new ItemStack(item, 8));
                  test.assertTrue(
                     count(patient.getInventory(), item) == 0 && count(workplace.getItemHandlerCap(), item) == 0,
                     "Every Measles input starts only at the supplying Warehouse"
                  );
               }
            }

            test.runAfterDelay(5L, () -> release(s, mode, 0));
         }
      } catch (Throwable error) {
         close.run();
         throw failure(error);
      }
   }

   private static void release(EarlyCitizenCareGameTest.Scene s, int mode, int polls) {
      try {
         s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
         forceHutState(s);
         Object context = method(EarlyCitizenCare.class, "context", EntityCitizen.class).invoke(null, s.actor);
         if (mode != 10 && context == null) {
            s.test.assertTrue(polls < 40, "Native care fixture never became eligible after registration: " + contextNote(s));
            s.test.runAfterDelay(5L, () -> release(s, mode, polls + 1));
         } else {
            if (mode == 10) {
               s.test
                  .assertTrue(
                     s.allocationPatients.stream().allMatch(patient -> patient.person.isPaused()),
                     "Native citizen pause must stage both patients until actual planting"
                  );
               ((AbstractEntityCitizen)s.farmer.getEntity().orElseThrow()).setNoAi(false);
               ((AbstractEntityCitizen)s.courier.getEntity().orElseThrow()).setNoAi(false);
               s.test.runAfterDelay(1L, () -> watchAllocation(s));
            } else if (mode == 14 || mode == 16 || mode == 17 || mode == 18 || mode == 19) {
               s.twoParcels = mode == 17 || mode == 18;
               if (s.twoParcels) {
                  var workers = s.hut.getModule(com.minecolonies.core.colony.buildings.modules.BuildingModules.COURIER_WORK);
                  s.patient.getCitizenSkillHandler().getSkills().get(workers.getSecondarySkill()).setLevel(10);
                  s.test.assertTrue(((JobDeliveryman)s.job).getMaxParallelDeliveries() >= 2,
                        "Declare an experienced carrier able to collect two orders before the trip");
               }
               declarePaidCourierParcel(s);
               if (mode == 18 || mode == 19) {
                  var carrier = (JobDeliveryman)s.job;
                  s.parcels().forEach(carrier::onTaskDeletion);
                  if (mode == 19) {
                     var manager = s.colony.getRequestManager();
                     manager.updateRequestState(s.paidRoot, RequestState.CANCELLED);
                     s.test.assertTrue(manager.getRequestForToken(s.paidCarrot) == null,
                           "Cancelled delivery must be absent from the native request manager");
                  }
                  s.withdrawn = true;
                  s.patient.setSaturation(1.0);
                  s.test.assertTrue(carrier.getTaskQueue().isEmpty() && s.hasPaidParcels(carrier)
                        && EarlyCitizenCare.protectNativeCure(s.actor) == DiseaseState.GO_TO_HUT,
                        "An empty queue must not make either held parcel spendable");
               }
               if (mode != 16 && mode != 19) {
                  // Pause checks above isolate the first patient's demand. Only
                  // now declare the second sick worker before either AI runs.
                  var illness = new CompoundTag();
                  var state = new CompoundTag();
                  state.putString("disease_id", "minecolonies:influenza");
                  illness.put("disease", state);
                  s.courier.getCitizenDiseaseHandler().read(illness);
               }
               if (s.twoParcels) {
                  // A warehouse tick may have registered the second worker during setup.
                  // Native assignCitizen returns false on duplicate membership.
                  var roster = s.warehouse.getModule(CourierAssignmentModule.class);
                  if (!roster.getAssignedCitizen().contains(s.courier)) { roster.assignCitizen(s.courier); }
                  s.test.assertTrue(roster.getAssignedCitizen().containsAll(List.of(s.patient, s.courier))
                        && s.hasPaidParcels((JobDeliveryman)s.job),
                        "Both couriers must belong to the Warehouse and both paid parcels must still belong to the patient");
               }
               if (mode == 16 || mode == 19) {
                  s.patient.setSaturation(1.0);
                  s.healthyColleague = true;
               }
               int carrots = count(s.source.getInventory(), Items.CARROT);
               int potatoes = count(s.source.getInventory(), Items.POTATO);
               s.test.assertTrue(s.courier.getCitizenDiseaseHandler().isSick() == (mode != 16 && mode != 19), "Unexpected colleague illness");
               s.actor.setNoAi(false);
               watchSickParcel(s, carrots, potatoes);
            } else if (mode == 13) {
               var site = method(EarlyCitizenCare.class, "emergencyWarehouse", context.getClass()).invoke(null, context);
               s.test.assertTrue(site != null, "Sick courier must identify the sole assigned warehouse");
               var paid = method(EarlyCitizenCare.class, "spareRemedy", context.getClass(), ItemStack.class)
                     .invoke(null, context, new ItemStack(Items.KELP));
               s.test.assertTrue(Boolean.TRUE.equals(paid), "Declared spare kelp must be uncommitted");
               var other = s.courier.getEntity().orElseThrow();
               s.test.assertTrue(s.courier.getCitizenDiseaseHandler().isSick(), "Both carriers must start sick");
               other.setNoAi(false);
               s.actor.setNoAi(false);
               boolean[] collected = {false};
               s.test.succeedWhen(() -> {
                  if (s.patient.getCitizenDiseaseHandler().isSick() && s.courier.getCitizenDiseaseHandler().isSick()) {
                     for (var person : List.of(s.patient, s.courier)) {
                        if (person.getEntity().orElseThrow().blockPosition().distSqr(s.source.getBlockPos()) <= 25.0
                              && count(person.getInventory(), Items.POPPY) == 1 && count(s.source.getInventory(), Items.POPPY) < 8) {
                           collected[0] = true;
                        }
                     }
                  }
                  s.test.assertTrue(collected[0] && !s.patient.getCitizenDiseaseHandler().isSick()
                        && !s.courier.getCitizenDiseaseHandler().isSick(), "Both couriers must pay for recovery after a physical pickup at " + s.actor.position()
                              + " state=" + s.actor.getCitizenAI().getState() + " other=" + s.courier.getCitizenDiseaseHandler().isSick()
                              + " warehouse=" + count(s.source.getInventory(), Items.POPPY) + "/" + count(s.source.getInventory(), Items.DANDELION)
                              + "/" + count(s.source.getInventory(), Items.KELP));
                  for (Item ingredient : List.of(Items.POPPY, Items.DANDELION, Items.KELP)) {
                     s.test.assertTrue(count(s.source.getInventory(), ingredient) == 6
                           && count(s.patient.getInventory(), ingredient) == 0 && count(s.courier.getInventory(), ingredient) == 0
                           && count(s.courier.getWorkBuilding().getItemHandlerCap(), ingredient) == 0
                           && count(s.patient.getWorkBuilding().getItemHandlerCap(), ingredient) == 0,
                           "Exactly two of each warehouse ingredient must have been consumed by native care");
                  }
               });
            } else if (mode == 12) {
               s.actor.setNoAi(false);
               s.test.succeedWhen(() -> {
                  s.test.assertTrue(s.patient.getSaturation() > 0.0 && count(s.patient.getInventory(), Items.BREAD) < 16,
                        "The original sick courier must actually consume bread and recover saturation");
                  s.test.assertTrue(s.patient.getCitizenDiseaseHandler().isSick() && s.patient.getEntity().orElse(null) == s.actor,
                        "A meal cannot cure influenza or replace the original courier");
               });
            } else if (mode == 11) {
               allocationGuards(s);
               s.test.succeed();
            } else if (mode != 0 && mode != 4 && mode != 5 && mode != 6 && mode != 8) {
               if (mode == 1) {
                  authority(s);
               } else if (mode == 2) {
                  stockGuards(s);
               } else if (mode == 7) {
                  homeGuards(s);
               } else if (mode == 9) {
                  courierGuards(s);
               } else {
                  boundary(s);
               }

               s.test.succeed();
            } else {
               if (mode == 4) {
                  reserveNativePotatoes(s);
               }

               if (mode == 8) {
                  declarePaidCourierParcel(s);
               }

               if (mode == 5 || mode == 6) {
                  defaultOffAuthority(s);
               }

               ((AbstractEntityCitizen)s.patient.getEntity().orElseThrow()).setNoAi(false);
               ((AbstractEntityCitizen)s.courier.getEntity().orElseThrow()).setNoAi(false);
               s.previous = s.actor.position();
               s.test.runAfterDelay(1L, () -> {
                  if (mode == 5 || mode == 6) {
                     watchMeasles(s);
                  } else if (mode == 8) {
                     watchCourier(s);
                  } else {
                     watch(s);
                  }
               });
            }
         }
      } catch (Throwable error) {
         throw failure(error);
      }
   }

   private static String contextNote(EarlyCitizenCareGameTest.Scene s) throws Exception {
      return "state="
         + s.actor.getCitizenAI().getState()
         + ", actor="
         + (s.patient.getEntity().orElse(null) == s.actor)
         + ", nativePerson="
         + (s.colony.getCitizenManager().getCivilian(s.patient.getId()) == s.patient)
         + ", UUID="
         + s.patient.getUUID()
         + "/"
         + s.actor.getUUID()
         + ", asleep="
         + s.patient.isAsleep()
         + "/"
         + s.actor.getCitizenSleepHandler().isAsleep()
         + ", paused="
         + s.patient.isPaused()
         + ", child="
         + s.patient.isChild()
         + ", job="
         + (s.patient.getJob() == null ? "none" : s.patient.getJob().getClass().getName())
         + ", assigned="
         + s.hut.getAllAssignedCitizen().contains(s.patient)
         + ", hutLevel="
         + s.hut.getBuildingLevel()
         + ", allowedHut="
         + method(EarlyCitizenCare.class, "allowed", IColony.class, ServerLevel.class, BlockPos.class).invoke(null, s.colony, s.level, s.hut.getID())
         + ", allowedActor="
         + method(EarlyCitizenCare.class, "allowed", IColony.class, ServerLevel.class, BlockPos.class).invoke(null, s.colony, s.level, s.actor.blockPosition())
         + ", disease="
         + s.patient.getCitizenDiseaseHandler().getDisease()
         + ", alive="
         + s.actor.isAlive();
   }

   private static void defaultOffAuthority(EarlyCitizenCareGameTest.Scene s) throws Exception {
      s.test
         .assertTrue(
            Boolean.FALSE.equals(ColonySettings.effective(s.colony, ColonySettings.key("planning.emergencyManagement")))
               && Boolean.FALSE.equals(ColonySettings.effective(s.colony, ColonySettings.key("strategy.enabled"))),
            "The optional colony emergency and strategy planners must remain explicitly off"
         );
      setting(s.test, s.colony, "growth.enabled", "false");
      held(s, "disabled ordinary growth");
      setting(s.test, s.colony, "growth.enabled", "true");
      setting(s.test, s.colony, "growth.needsDriven", "false");
      held(s, "disabled needs-driven supply");
      setting(s.test, s.colony, "growth.needsDriven", "true");
      setting(s.test, s.colony, "strategy.mode", "paused");
      held(s, "paused governor while optional planners are off");
      setting(s.test, s.colony, "strategy.mode", "auto");
      s.patient.setPaused(true);
      held(s, "paused native patient while optional planners are off");
      s.patient.setPaused(false);
      forceHutState(s);
      s.test
         .assertTrue(
            method(EarlyCitizenCare.class, "context", EntityCitizen.class).invoke(null, s.actor) != null,
            "Restored ordinary care authority must admit the native patient independently of optional emergency planning"
         );
   }

   private static void watchMeasles(EarlyCitizenCareGameTest.Scene s) {
      try {
         Set<Item> remedies = Set.of(Items.POPPY, Items.DANDELION, Items.KELP);
         s.ticks++;
         s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
         Vec3 now = s.actor.position();
         double distance = now.distanceTo(s.previous);
         s.walked += distance;
         s.previous = now;
         s.test.assertTrue(distance <= 2.5, "Native Measles care must walk without discontinuous movement: " + distance);
         boolean assignment = s.job == null
            ? s.patient.getWorkBuilding() == null
               && s.patient.getHomeBuilding() == s.hut
               && ((LivingBuildingModule)s.hut.getModule(LivingBuildingModule.class)).getAssignedCitizen().stream().anyMatch(person -> person == s.patient)
            : s.patient.getWorkBuilding() == s.hut;
         s.test
            .assertTrue(
               s.actor.isAlive() && s.patient.getEntity().orElse(null) == s.actor && s.patient.getJob() == s.job && assignment,
               "The original adult and exact native home or workplace assignment must survive treatment"
            );
         s.test
            .assertTrue(
               Boolean.FALSE.equals(ColonySettings.effective(s.colony, ColonySettings.key("planning.emergencyManagement")))
                  && Boolean.FALSE.equals(ColonySettings.effective(s.colony, ColonySettings.key("strategy.enabled"))),
               "Paid care cannot enable either optional colony planner"
            );

         for (IRequest<?> request : ((IStandardRequestManager)s.colony.getRequestManager()).getRequestIdentitiesDataStore().getIdentities().values()) {
            if (request.getRequest() instanceof StackList list && list.getDescription().startsWith("Colony Autopilot early care / ")) {
               s.roots.add(request.getId());
               s.test
                  .assertTrue(
                     list.getCount() == 1
                        && list.getMinimumCount() == 1
                        && list.getStacks().size() == 1
                        && remedies.contains(((ItemStack)list.getStacks().getFirst()).getItem()),
                     "Each native Measles request must buy exactly one true missing ingredient"
                  );
               if (s.patient.getCitizenDiseaseHandler().isSick() && s.hut.getOpenRequests(-1).stream().anyMatch(open -> open == request)) {
                  s.test
                     .assertTrue(
                        EarlyCitizenCare.isCareSupply(s.colony.getRequestManager(), request),
                        "The async native request must retain exact patient and current destination ownership"
                     );
               }
            }

            if (request.getRequest() instanceof Delivery delivery
               && delivery.getTarget().getInDimensionLocation().equals(s.hut.getID())
               && remedies.contains(delivery.getStack().getItem())) {
               s.routes.add(delivery.getStack().getItem());
            }
         }

         for (Item item : remedies) {
            if (count(s.courier.getInventory(), item) > 0) {
               s.cargos.add(item);
            }

            if (count(s.hut.getItemHandlerCap(), item) > 0) {
               s.arrivals.add(item);
            }

            if (count(s.patient.getInventory(), item) > 0) {
               s.pickups.add(item);
               s.test
                  .assertTrue(
                     s.routes.contains(item) && s.cargos.contains(item) && s.arrivals.contains(item),
                     "Every individual patient remedy must follow its real native delivery, Courier cargo and own-storage arrival"
                  );
            }
         }

         Map<Item, Integer> physical = totals(s);
         boolean sick = s.patient.getCitizenDiseaseHandler().isSick();

         for (Item item : remedies) {
            s.test
               .assertTrue(
                  physical.getOrDefault(item, 0) == (sick ? 8 : 7),
                  "Each finite Measles input is conserved until unchanged native treatment consumes exactly one: " + physical
               );
         }

         s.test
            .assertTrue(
               physical.getOrDefault(Items.CARROT, 0) == 32 && physical.getOrDefault(Items.POTATO, 0) == 32,
               "Native Measles care cannot spend the unrelated Influenza bill"
            );
         if (sick) {
            if (s.ticks % 400 == 0) {
               LogUtils.getLogger()
                  .info(
                     "[EARLY CARE MEASLES] ticks={} state={} roots={} routes={} cargos={} arrivals={} pickups={} patient={} source={} hut={}",
                     new Object[]{
                        s.ticks,
                        s.actor.getCitizenAI().getState(),
                        s.roots.size(),
                        s.routes,
                        s.cargos,
                        s.arrivals,
                        s.pickups,
                        s.actor.position(),
                        inventory(s, s.source.getInventory()),
                        inventory(s, s.hut.getItemHandlerCap())
                     }
                  );
            }

            s.test
               .assertTrue(s.ticks < 16000, "Native paid Measles care did not finish; state=" + s.actor.getCitizenAI().getState() + ", roots=" + s.roots.size());
            s.test.runAfterDelay(1L, () -> watchMeasles(s));
         } else {
            s.test
               .assertTrue(
                  s.roots.size() == 3
                     && s.routes.equals(remedies)
                     && s.cargos.equals(remedies)
                     && s.arrivals.equals(remedies)
                     && s.pickups.equals(remedies)
                     && s.walked > 6.0,
                  "All three exact native ingredients must complete their full paid physical route"
               );
            LogUtils.getLogger()
               .info(
                  "[EARLY CARE] PASS native Measles Warehouse8+8+8 -> Courier -> own {} -> reached adult -> native cure1+1+1; optional planners stayed off; ticks={}, walked={}, roots={}",
                  new Object[]{s.job == null ? "Residence hut inventory" : "Mine rack", s.ticks, s.walked, s.roots.size()}
               );
            s.test.succeed();
         }
      } catch (Throwable error) {
         throw failure(error);
      }
   }

   private static void homeGuards(EarlyCitizenCareGameTest.Scene s) throws Exception {
      defaultOffAuthority(s);
      Method protect = method(
         "com.backwards.colonyautopilot.DashboardSiteSettings", "setBuilding", IColony.class, BlockPos.class, ResourceLocation.class, boolean.class
      );
      ResourceLocation homeId = BuiltInRegistries.BLOCK.getKey(s.hut.getBuildingType().getBuildingBlock());
      s.test
         .assertTrue((Boolean)protect.invoke(null, s.colony, s.hut.getID(), homeId, true), "The real Residence must accept its player's building protection");
      held(s, "player-protected assigned Residence");
      protect.invoke(null, s.colony, s.hut.getID(), homeId, false);
      LivingBuildingModule living = (LivingBuildingModule)s.hut.getModule(LivingBuildingModule.class);
      s.test.assertTrue(living.removeCitizen(s.patient) && s.patient.getHomeBuilding() == null, "Native removal must sever the exact home membership");
      held(s, "unhoused native adult");
      s.patient.setHomeBuilding(s.hut);
      held(s, "unreciprocated native home pointer");
      s.patient.setHomeBuilding(null);
      IBuilding next = hut(s.test, s.colony, ModBlocks.blockHutHome, s.hut.getID().east(8), "fundamentals/residence");
      LivingBuildingModule nextLiving = (LivingBuildingModule)next.getModule(LivingBuildingModule.class);
      s.test.assertTrue(nextLiving.assignCitizen(s.patient) && s.patient.getHomeBuilding() == next, "A real native reassignment must establish the new Home");
      s.test
         .assertTrue(
            method(EarlyCitizenCare.class, "destination", ICitizenData.class).invoke(null, s.patient) == next,
            "Care must follow the exact new native assignment and abandon the previous Home"
         );
      held(s, "reassigned resident still standing beside the previous Home's remedies");
      s.test
         .assertTrue(
            nextLiving.removeCitizen(s.patient) && living.assignCitizen(s.patient) && s.patient.getHomeBuilding() == s.hut,
            "Restore the original declared native Home after the negative controls"
         );
      onePaidPickup(s);
      LogUtils.getLogger()
         .info(
            "[EARLY CARE] PASS default-off authority, protected Residence, missing and unreciprocated membership, reassignment and restored conserved home pickup"
         );
   }

   private static void watch(EarlyCitizenCareGameTest.Scene s) {
      try {
         s.ticks++;
         s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
         Vec3 now = s.actor.position();
         double distance = now.distanceTo(s.previous);
         s.walked += distance;
         s.previous = now;
         s.test.assertTrue(distance <= 2.5, "Native early care must walk, without discontinuous fixture or production movement: " + distance);
         s.test
            .assertTrue(
               s.actor.isAlive() && s.patient.getEntity().orElse(null) == s.actor && s.patient.getJob() == s.job && s.patient.getWorkBuilding() == s.hut,
               "Original living patient, job and workplace must remain unchanged"
            );

         for (IRequest<?> request : ((IStandardRequestManager)s.colony.getRequestManager()).getRequestIdentitiesDataStore().getIdentities().values()) {
            if (request.getRequest() instanceof StackList list && list.getDescription().startsWith("Colony Autopilot early care / ")) {
               s.roots.add(request.getId());
               s.test.assertTrue(list.getCount() == 1, "Every care request is one finite missing native ingredient");
            }

            if (request.getRequest() instanceof Delivery delivery
               && delivery.getTarget().getInDimensionLocation().equals(s.hut.getID())
               && (delivery.getStack().is(Items.CARROT) || delivery.getStack().is(Items.POTATO))) {
               s.route = true;
            }
         }

         if (count(s.courier.getInventory(), Items.CARROT) + count(s.courier.getInventory(), Items.POTATO) > 0) {
            s.cargo = true;
         }

         if (count(s.hut.getItemHandlerCap(), Items.CARROT) + count(s.hut.getItemHandlerCap(), Items.POTATO) > 0) {
            s.arrived = true;
         }

         if (count(s.patient.getInventory(), Items.CARROT) + count(s.patient.getInventory(), Items.POTATO) > 0) {
            s.paidPickup = true;
            s.test.assertTrue(s.arrived && s.cargo && s.route, "Patient custody must follow real native request, Courier cargo and work-hut arrival");
         }

         Map<Item, Integer> physical = totals(s);
         if (s.reservedCraft != null) {
            AbstractJobCrafter crafter = (AbstractJobCrafter)s.patient.getJob();
            s.test
               .assertTrue(
                  crafter.getTaskQueue().contains(s.reservedCraft) || crafter.getAssignedTasks().contains(s.reservedCraft),
                  "The original paid native recipe task must retain its queue owner while the Chef is treated"
               );
            s.test
               .assertTrue(
                  reservedPotatoes(s) == s.reservedPotatoes && count(s.hut.getItemHandlerCap(), Items.POTATO) >= s.reservedPotatoes,
                  "All four actual queued recipe inputs must stay reserved and physically in the Kitchen throughout native treatment"
               );
         }

         if (s.patient.getCitizenDiseaseHandler().isSick()) {
            s.test
               .assertTrue(
                  physical.getOrDefault(Items.CARROT, 0) == 32 && physical.getOrDefault(Items.POTATO, 0) == 32 + s.reservedPotatoes,
                  "Every native remedy must remain physically conserved until actual native cure consumption: " + physical
               );
            if (s.ticks % 400 == 0) {
               LogUtils.getLogger()
                  .info(
                     "[EARLY CARE] ticks={} state={} roots={} route={} cargo={} arrived={} pickup={} patient={} source={} hut={}",
                     new Object[]{
                        s.ticks,
                        s.actor.getCitizenAI().getState(),
                        s.roots.size(),
                        s.route,
                        s.cargo,
                        s.arrived,
                        s.paidPickup,
                        s.actor.position(),
                        inventory(s, s.source.getInventory()),
                        inventory(s, s.hut.getItemHandlerCap())
                     }
                  );
            }

            s.test
               .assertTrue(
                  s.ticks < 16000,
                  "Native paid early-care transaction did not finish; state=" + s.actor.getCitizenAI().getState() + ", roots=" + s.roots.size()
               );
            s.test.runAfterDelay(1L, () -> watch(s));
         } else {
            s.test
               .assertTrue(
                  s.paidPickup && s.arrived && s.cargo && s.route && s.roots.size() == 2 && s.walked > 6.0,
                  "Treatment must follow two distinct native delivery requests and observed physical patient movement"
               );
            s.test
               .assertTrue(
                  physical.getOrDefault(Items.CARROT, 0) == 31 && physical.getOrDefault(Items.POTATO, 0) == 31 + s.reservedPotatoes,
                  "Unchanged native cure must consume exactly one Carrot and one Potato from the finite original inventory: " + physical
               );
            LogUtils.getLogger()
               .info(
                  "[EARLY CARE] PASS native Warehouse32+32 -> Courier -> own hut -> reached patient -> native cure1+1; ticks={}, walked={}, roots={}, untouched native recipe potatoes={}",
                  new Object[]{s.ticks, s.walked, s.roots.size(), s.reservedPotatoes}
               );
            s.test.succeed();
         }
      } catch (Throwable error) {
         throw failure(error);
      }
   }

   private static void declareAllocation(EarlyCitizenCareGameTest.Scene s, BlockPos center, boolean multiplePatients) {
      ((IntegerValue)s.level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING)).set(0, s.level.getServer());
      s.farm = hut(s.test, s.colony, ModBlocks.blockHutFarmer, center.offset(-12, 0, 12), "agriculture/horticulture/farmer");
      rack(s.test, s.farm);
      s.farmer = staff(s.test, s.colony, s.farm, s.farm.getID().south());
      stock(s.test, s.farmer.getInventory(), new ItemStack(Items.STONE_HOE));
      BlockPos at = center.offset(-12, 0, 23);

      for (BlockPos soil : BlockPos.betweenClosed(at.offset(-3, -1, -3), at.offset(3, -1, 3))) {
         s.level.setBlockAndUpdate(soil, (BlockState)Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
      }

      s.level.setBlockAndUpdate(at.below(), Blocks.DIRT.defaultBlockState());
      s.level.setBlockAndUpdate(at.offset(-3, -1, 0), Blocks.WATER.defaultBlockState());
      BlockState marker = ModBlocks.blockScarecrow.defaultBlockState();
      s.level.setBlockAndUpdate(at, marker);
      s.level.setBlockAndUpdate(at.above(), (BlockState)marker.setValue(BlockScarecrow.HALF, DoubleBlockHalf.UPPER));
      s.field = FarmField.create(at, s.level);

      for (Direction direction : Plane.HORIZONTAL) {
         s.field.setRadius(direction, 3);
      }

      s.field.setSeed(new ItemStack(Items.POTATO));
      s.field.setFieldStage(Stage.HOED);
      s.colony.getServerBuildingManager().addBuildingExtension(s.field);
      s.test
         .assertTrue(
            ((FarmerFieldsModule)s.farm.getModule(FarmerFieldsModule.class)).assignExtension(s.field),
            "The native Farmer must own the actual empty irrigated Potato field"
         );
      if (multiplePatients) {
         IBuilding otherHut = hut(s.test, s.colony, ModBlocks.blockHutBuilder, s.hut.getID().north(8), "fundamentals/builder");
         ICitizenData other = staff(s.test, s.colony, otherHut, otherHut.getID().south());
         CompoundTag tag = new CompoundTag();
         CompoundTag disease = new CompoundTag();
         disease.putString("disease_id", s.disease.id().toString());
         tag.put("disease", disease);
         other.getCitizenDiseaseHandler().read(tag);
         s.test.assertTrue(other.getCitizenDiseaseHandler().getDisease() == s.disease, "Declare the second actual native patient before any AI release");
         s.allocationPatients.add(new EarlyCitizenCareGameTest.AllocationPatient(s.patient, s.hut));
         s.allocationPatients.add(new EarlyCitizenCareGameTest.AllocationPatient(other, otherHut));
         s.allocationPatients.forEach(patient -> patient.person.setPaused(true));
      }

      stock(s.test, s.source.getInventory(), new ItemStack(Items.POTATO, 64));
      stock(s.test, s.source.getInventory(), new ItemStack(Items.CARROT, multiplePatients ? 2 : 1));
      s.medicalReserve = EarlyCitizenCare.nativeRemedyReserve(s.colony, new ItemStack(Items.POTATO));
      s.seedCount = 64 - s.medicalReserve;
      s.test
         .assertTrue(
            s.medicalReserve == (multiplePatients ? 2 : 3) && EarlyCitizenCare.nativeRemedyReserve(s.colony, new ItemStack(Items.BOOK)) == 0,
            "The supported native reserve must count exactly the loaded covered adults; staged paused patients are not yet covered"
         );
      ItemStack named = new ItemStack(Items.POTATO);
      named.set(DataComponents.CUSTOM_NAME, Component.literal("Named stock stays exact"));
      s.test
         .assertTrue(
            EarlyCitizenCare.nativeRemedyReserve(s.colony, named) == 0,
            "A component-distinct item cannot impersonate the supported plain native medicine floor"
         );
      s.test
         .assertTrue(
            totals(s).getOrDefault(Items.POTATO, 0) == 64
               && totals(s).getOrDefault(Items.CARROT, 0) == (multiplePatients ? 2 : 1)
               && planted(s) == 0
               && count(s.farmer.getInventory(), Items.POTATO) == 0,
            "All finite medicine/seed inputs are initially in the Warehouse; no seeds or crop blocks exist elsewhere"
         );
   }

   private static int planted(EarlyCitizenCareGameTest.Scene s) {
      int count = 0;

      for (BlockPos at : BlockPos.betweenClosed(s.field.getPosition().offset(-3, 0, -3), s.field.getPosition().offset(3, 0, 3))) {
         if (s.level.getBlockState(at).is(Blocks.POTATOES)) {
            count++;
         }
      }

      return count;
   }

   public static Object beginAllocationDelivery(AbstractEntityCitizen actor, Object ai) {
      if (actor != null && actor.getCitizenData() != null) {
         EarlyCitizenCareGameTest.Scene s = ALLOCATION_SCENES.get(actor.getCitizenData().getColony());
         if (s != null && s.careReleased) {
            try {
               ICitizenData person = actor.getCitizenData();
               if (person.getJob() instanceof JobDeliveryman job) {
                  Field storeField = JobDeliveryman.class.getDeclaredField("rsDataStoreToken");
                  storeField.setAccessible(true);
                  IToken<?> storeToken = (IToken<?>)storeField.get(job);
                  IDataStoreManager stores = s.colony.getRequestManager().getDataStoreManager();
                  if (storeToken != null && stores.getClass() == StandardDataStoreManager.class) {
                     if (stores.get(storeToken, () -> {
                        throw new IllegalStateException("Missing existing Courier store");
                     }) instanceof IRequestSystemDeliveryManJobDataStore data && storeToken.equals(data.getId())) {
                        List<IToken<?>> queued = List.copyOf(data.getQueue());
                        if (queued.isEmpty()) {
                           return null;
                        }

                        IRequestManager manager = s.colony.getRequestManager();
                        IRequest<?> head = manager.getRequestForToken(queued.getFirst());
                        if (head != null && head.getRequest() instanceof Delivery current) {
                           EarlyCitizenCareGameTest.AllocationPatient patient = s.allocationPatients
                              .stream()
                              .filter(value -> value.hut.getID().equals(current.getTarget().getInDimensionLocation()))
                              .findFirst()
                              .orElse(null);
                           if (patient == null) {
                              return null;
                           }

                           if (actor.isAlive()
                              && person.getEntity().orElse(null) == actor
                              && job.getWorkerAI() == ai
                              && s.colony.getCitizenManager().getCivilian(person.getId()) == person
                              && s.colony.getServerBuildingManager().getBuilding(patient.hut.getID()) == patient.hut
                              && patient.person.getWorkBuilding() == patient.hut
                              && patient.person.getJob() == patient.job) {
                              List<EarlyCitizenCareGameTest.AllocationCargo> cargo = new ArrayList<>();
                              NativeState custody = ((NativeJob)job).colonyautopilot$mealCustody();

                              for (IToken<?> token : custody.ongoing()) {
                                 IRequest<?> request = manager.getRequestForToken(token);
                                 if (request != null
                                    && request.getRequest() instanceof Delivery delivery
                                    && delivery.getTarget().equals(current.getTarget())
                                    && delivery.getStart().equals(current.getStart())
                                    && (delivery.getStack().is(Items.CARROT) || delivery.getStack().is(Items.POTATO))) {
                                    Item item = delivery.getStack().getItem();
                                    IToken<?> root = allocationCareRoot(s, patient, request, item);
                                    if (root != null
                                       && delivery.getStack().getCount() == 1
                                       && ItemStack.isSameItemSameComponents(delivery.getStack(), new ItemStack(item))
                                       && queued.contains(token)
                                       && count(person.getInventory(), item) >= 1) {
                                       cargo.add(
                                          new EarlyCitizenCareGameTest.AllocationCargo(
                                             patient,
                                             item,
                                             token,
                                             root,
                                             count(person.getInventory(), item),
                                             count(patient.hut.getItemHandlerCap(), item),
                                             count(patient.person.getInventory(), item),
                                             count(s.source.getInventory(), item)
                                          )
                                       );
                                    } else {
                                       s.allocationDepositErrors
                                          .add(
                                             "Unproven native paid care cargo at deposit: patient="
                                                + patient.person.getId()
                                                + " item="
                                                + BuiltInRegistries.ITEM.getKey(item)
                                                + " token="
                                                + token
                                                + " root="
                                                + root
                                          );
                                    }
                                 }
                              }

                              return cargo.isEmpty()
                                 ? null
                                 : new EarlyCitizenCareGameTest.AllocationDelivery(
                                    s, actor, job, ai, s.level.getGameTime(), actor.position(), List.copyOf(cargo)
                                 );
                           } else {
                              s.allocationDepositErrors.add("Native delivery boundary lost its original actor, controller or owned patient hut");
                              return null;
                           }
                        } else {
                           return null;
                        }
                     } else {
                        throw new IllegalStateException("Wrong existing Courier store");
                     }
                  } else {
                     throw new IllegalStateException("Unsupported native Courier store");
                  }
               } else {
                  return null;
               }
            } catch (RuntimeException | ReflectiveOperationException error) {
               s.allocationDepositErrors.add("Native deposit observation failed: " + error);
               return null;
            }
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   public static void finishedAllocationDelivery(Object observation) {
      if (observation instanceof EarlyCitizenCareGameTest.AllocationDelivery before) {
         EarlyCitizenCareGameTest.Scene s = before.scene();
         if (ALLOCATION_SCENES.get(s.colony) == s) {
            try {
               for (EarlyCitizenCareGameTest.AllocationCargo cargo : before.cargo()) {
                  EarlyCitizenCareGameTest.AllocationPatient patient = cargo.patient();
                  Item item = cargo.item();
                  int hut = count(patient.hut.getItemHandlerCap(), item);
                  if (hut != cargo.hut()) {
                     int carrier = count(before.actor().getInventoryCitizen(), item);
                     int personal = count(patient.person.getInventory(), item);
                     int warehouse = count(s.source.getInventory(), item);
                     String detail = "tick="
                        + before.tick()
                        + " courier="
                        + before.actor().getCivilianID()
                        + " patient="
                        + patient.person.getId()
                        + " hut="
                        + patient.hut.getID()
                        + " item="
                        + BuiltInRegistries.ITEM.getKey(item)
                        + " token="
                        + cargo.token()
                        + " root="
                        + cargo.root()
                        + " actorBefore="
                        + before.position()
                        + " actorAfter="
                        + before.actor().position()
                        + " cargo="
                        + cargo.carrier()
                        + "->"
                        + carrier
                        + " hutStock="
                        + cargo.hut()
                        + "->"
                        + hut
                        + " patientStock="
                        + cargo.personal()
                        + "->"
                        + personal
                        + " warehouse="
                        + cargo.warehouse()
                        + "->"
                        + warehouse;
                     if (s.level.getGameTime() == before.tick()
                        && before.actor().getCitizenData().getJob() == before.job()
                        && before.job().getWorkerAI() == before.ai()
                        && patient.person.getEntity().orElse(null) == patient.actor
                        && patient.person.getWorkBuilding() == patient.hut
                        && patient.person.getJob() == patient.job
                        && s.colony.getServerBuildingManager().getBuilding(patient.hut.getID()) == patient.hut
                        && hut - cargo.hut() == 1
                        && cargo.carrier() - carrier == 1
                        && personal == cargo.personal()
                        && warehouse == cargo.warehouse()) {
                        if (patient.deposits.putIfAbsent(item, new EarlyCitizenCareGameTest.AllocationDeposit(cargo.token(), before.tick(), detail)) != null) {
                           s.allocationDepositErrors.add("Duplicate native medical deposit: " + detail);
                        } else {
                           patient.arrivals.add(item);
                           LogUtils.getLogger().info("[EARLY CARE ALLOCATION DEPOSIT] {}", detail);
                        }
                     } else {
                        s.allocationDepositErrors.add("Native care deposit was not an exact conserved original-actor handoff: " + detail);
                     }
                  }
               }
            } catch (RuntimeException error) {
               s.allocationDepositErrors.add("Native deposit completion observation failed: " + error);
            }
         }
      }
   }

   private static IToken<?> allocationCareRoot(
      EarlyCitizenCareGameTest.Scene s, EarlyCitizenCareGameTest.AllocationPatient patient, IRequest<?> request, Item item
   ) {
      IRequestManager manager = s.colony.getRequestManager();
      Set<IToken<?>> seen = new HashSet<>();
      int depth = 0;

      while (request != null && depth < 16) {
         if (seen.add(request.getId()) && manager.getRequestForToken(request.getId()) == request) {
            if (!request.hasParent()) {
               if (request.getRequest() instanceof StackList list
                  && list.getCount() == 1
                  && list.getMinimumCount() == 1
                  && list.getStacks().size() == 1
                  && ItemStack.isSameItemSameComponents((ItemStack)list.getStacks().getFirst(), new ItemStack(item))
                  && list.getDescription()
                     .equals("Colony Autopilot early care / " + patient.person.getUUID() + " / " + s.disease.id() + " / " + BuiltInRegistries.ITEM.getKey(item))
                  && request.getRequester().getId().equals(patient.hut.getRequester().getId())
                  && request.getRequester().getLocation().getInDimensionLocation().equals(patient.hut.getID())) {
                  for (Tag value : patient.actor.getPersistentData().getList("colonyautopilot:early_care_requests", 10)) {
                     CompoundTag receipt = (CompoundTag)value;
                     if (receipt.hasUUID("token")
                        && receipt.getUUID("token").equals(request.getId().getIdentifier())
                        && receipt.hasUUID("patient")
                        && receipt.getUUID("patient").equals(patient.person.getUUID())
                        && receipt.getLong("hut") == patient.hut.getID().asLong()
                        && receipt.getString("disease").equals(s.disease.id().toString())
                        && receipt.getString("item").equals(BuiltInRegistries.ITEM.getKey(item).toString())) {
                        return request.getId();
                     }
                  }

                  return null;
               }

               return null;
            }

            IRequest<?> parent = manager.getRequestForToken(request.getParent());
            if (parent != null && parent.getChildren().contains(request.getId())) {
               request = parent;
               depth++;
               continue;
            }

            return null;
         }

         return null;
      }

      return null;
   }

   private static void watchAllocation(EarlyCitizenCareGameTest.Scene s) {
      try {
         s.ticks++;
         s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
         s.test.assertTrue(s.allocationDepositErrors.isEmpty(), "Native allocation deposit observation: " + s.allocationDepositErrors);
         s.test
            .assertTrue(
               s.actor.isAlive()
                  && ((AbstractEntityCitizen)s.farmer.getEntity().orElseThrow()).isAlive()
                  && s.patient.getJob() == s.job
                  && s.patient.getWorkBuilding() == s.hut
                  && s.farmer.getWorkBuilding() == s.farm,
               "The original patient, native Farmer and assignments must survive the allocation transaction"
            );

         for (EarlyCitizenCareGameTest.AllocationPatient patient : s.allocationPatients) {
            s.test
               .assertTrue(
                  patient.actor.isAlive()
                     && patient.person.getEntity().orElse(null) == patient.actor
                     && patient.person.getJob() == patient.job
                     && patient.person.getWorkBuilding() == patient.hut,
                  "Both original patients must retain their actual native identities, jobs and owned work huts"
               );
         }

         List<IRequest<?>> requests = List.copyOf(
            ((IStandardRequestManager)s.colony.getRequestManager()).getRequestIdentitiesDataStore().getIdentities().values()
         );

         for (IRequest<?> request : requests) {
            if (request.getRequest() instanceof Stack stack
               && stack.matches(new ItemStack(Items.POTATO))
               && request.getRequester().getLocation().getInDimensionLocation().equals(s.farm.getID())) {
               s.test
                  .assertTrue(
                     stack.getCount() == 64 && stack.getMinimumCount() == 1,
                     "The real native Farmer must retain its original64-seed demand and partial minimum1"
                  );
               s.seedRoot = true;
            }
         }

         for (IRequest<?> request : requests) {
            if (request.getRequest() instanceof Delivery delivery
               && delivery.getStack().is(Items.POTATO)
               && delivery.getTarget().getInDimensionLocation().equals(s.farm.getID())) {
               s.test
                  .assertTrue(
                     s.seedRoot && delivery.getStack().getCount() == s.seedCount,
                     "The native seed child must pay exactly64 minus the actual covered-resident reserve: " + s.seedCount
                  );
               if (s.seedDelivery == null) {
                  s.seedDelivery = request.getId();
               }

               s.test.assertTrue(s.seedDelivery.equals(request.getId()), "No extra synthetic seed delivery may replace the original partial native route");
            }

            if (request.getRequest() instanceof StackList list && list.getDescription().startsWith("Colony Autopilot early care / ")) {
               s.roots.add(request.getId());
            }

            if (request.getRequest() instanceof Delivery delivery && (delivery.getStack().is(Items.CARROT) || delivery.getStack().is(Items.POTATO))) {
               for (EarlyCitizenCareGameTest.AllocationPatient patient : s.allocationPatients) {
                  if (delivery.getTarget().getInDimensionLocation().equals(patient.hut.getID())) {
                     s.test.assertTrue(delivery.getStack().getCount() == 1, "Every distinct native patient remedy delivery must be exactly one real item");
                     IToken<?> previous = patient.deliveries.putIfAbsent(delivery.getStack().getItem(), request.getId());
                     s.test
                        .assertTrue(
                           previous == null || previous.equals(request.getId()),
                           "A second patient needs its own exact request, never a duplicate or replaced delivery"
                        );
                  }
               }
            }
         }

         if (count(s.courier.getInventory(), Items.POTATO) == s.seedCount) {
            s.test
               .assertTrue(
                  s.seedDelivery != null && ((NativeJob)s.courier.getJob()).colonyautopilot$mealCustody().ongoing().contains(s.seedDelivery),
                  "The actual partial seeds must be held under their native paid delivery receipt"
               );
            s.seedCargo = true;
         }

         int planted = planted(s);
         int farmPotatoes = count(s.farm.getItemHandlerCap(), Items.POTATO) + count(s.farmer.getInventory(), Items.POTATO) + planted;
         if (farmPotatoes > 0) {
            s.test
               .assertTrue(
                  s.seedCargo && farmPotatoes == s.seedCount,
                  "The native Farmer's entire allocated seed quantity must trace to the original partial Courier delivery"
               );
            s.seedArrival = true;
         }

         if (!s.careReleased) {
            for (EarlyCitizenCareGameTest.AllocationPatient patient : s.allocationPatients) {
               s.test
                  .assertTrue(
                     patient.person.isPaused()
                        && patient.person.getCitizenDiseaseHandler().isSick()
                        && count(patient.person.getInventory(), Items.POTATO) == 0
                        && count(patient.person.getInventory(), Items.CARROT) == 0,
                     "Neither staged native patient may receive or spend an item before actual seed planting"
                  );
            }

            if (s.seedArrival && planted > 0) {
               s.test
                  .assertTrue(
                     count(s.source.getInventory(), Items.POTATO) == s.medicalReserve
                        && count(s.source.getInventory(), Items.CARROT) == s.allocationPatients.size(),
                     "Native partial delivery and real planting must leave the exact original resident treatment allocation in Warehouse stock"
                  );
               s.careReleased = true;

               for (EarlyCitizenCareGameTest.AllocationPatient patient : s.allocationPatients) {
                  patient.person.setPaused(false);
                  patient.actor.setNoAi(false);
                  patient.previous = patient.actor.position();
               }
            }
         } else {
            for (EarlyCitizenCareGameTest.AllocationPatient patient : s.allocationPatients) {
               Vec3 now = patient.actor.position();
               double step = now.distanceTo(patient.previous);
               patient.walked += step;
               patient.previous = now;
               s.test.assertTrue(step <= 2.5, "Each released native patient must walk without fixture movement");

               for (Item item : List.of(Items.CARROT, Items.POTATO)) {
                  IToken<?> token = patient.deliveries.get(item);
                  if (token != null) {
                     for (ICitizenData carrier : s.colony.getCitizenManager().getCitizens()) {
                        if (carrier.getJob() instanceof JobDeliveryman job
                           && count(carrier.getInventory(), item) > 0
                           && ((NativeJob)job).colonyautopilot$mealCustody().ongoing().contains(token)) {
                           patient.cargos.add(item);
                        }
                     }
                  }

                  if (count(patient.hut.getItemHandlerCap(), item) > 0) {
                     patient.arrivals.add(item);
                     patient.sampledArrivals.add(item);
                  }

                  if (count(patient.person.getInventory(), item) > 0) {
                     boolean firstPickup = patient.pickups.add(item);
                     EarlyCitizenCareGameTest.AllocationDeposit deposit = patient.deposits.get(item);
                     s.test
                        .assertTrue(
                           patient.deliveries.containsKey(item)
                              && patient.cargos.contains(item)
                              && patient.arrivals.contains(item)
                              && deposit != null
                              && deposit.token().equals(token),
                           "Each patient's medicine must follow its own paid delivery receipt, physical cargo, arrival and reached own-hut pickup; tick="
                              + s.level.getGameTime()
                              + " patient="
                              + patient.person.getId()
                              + " item="
                              + BuiltInRegistries.ITEM.getKey(item)
                              + " token="
                              + token
                              + " route="
                              + patient.deliveries.containsKey(item)
                              + " cargo="
                              + patient.cargos.contains(item)
                              + " arrival="
                              + patient.arrivals.contains(item)
                              + " sampledArrival="
                              + patient.sampledArrivals.contains(item)
                              + " deposit="
                              + deposit
                              + " hutStock="
                              + count(patient.hut.getItemHandlerCap(), item)
                              + " personal="
                              + count(patient.person.getInventory(), item)
                              + " position="
                              + patient.actor.position()
                        );
                     if (firstPickup) {
                        LogUtils.getLogger()
                           .info(
                              "[EARLY CARE ALLOCATION PICKUP] tick={} patient={} item={} token={} depositTick={} sampledArrival={} hutStock={} personal={} position={}",
                              new Object[]{
                                 s.level.getGameTime(),
                                 patient.person.getId(),
                                 BuiltInRegistries.ITEM.getKey(item),
                                 String.valueOf(token),
                                 deposit.tick(),
                                 patient.sampledArrivals.contains(item),
                                 count(patient.hut.getItemHandlerCap(), item),
                                 count(patient.person.getInventory(), item),
                                 patient.actor.position()
                              }
                           );
                     }
                  }
               }
            }
         }

         Map<Item, Integer> stock = totals(s);
         int cured = (int)s.allocationPatients.stream().filter(patientx -> !patientx.person.getCitizenDiseaseHandler().isSick()).count();
         s.test
            .assertTrue(
               stock.getOrDefault(Items.POTATO, 0) + planted == 64 - cured && stock.getOrDefault(Items.CARROT, 0) == s.allocationPatients.size() - cured,
               "All finite stock plus planted crops must be conserved until each native cure independently debits1Potato+1Carrot: "
                  + stock
                  + " planted="
                  + planted
                  + " cured="
                  + cured
            );
         if (cured != s.allocationPatients.size()) {
            if (s.ticks % 500 == 0) {
               var farmer = (EntityCitizen)s.farmer.getEntity().orElseThrow();
               LogUtils.getLogger().info("[SEED WATCH] farmer={} controller={} job={} leisure={} sick={} rain={} position={} navigating={}",
                   s.farmer.getId(), farmer.getCitizenAI().getState(), s.farmer.getJob().getWorkerAI().getState(), s.farmer.getLeisureTime(),
                   s.farmer.getCitizenDiseaseHandler().isSick(), s.level.isRaining(), farmer.position(), !farmer.getNavigation().isDone());
               LogUtils.getLogger()
                  .info(
                     "[EARLY CARE ALLOCATION] ticks={} seedRoot={} seedPaid={} seedArrived={} planted={} careReleased={} cured={} roots={} source={} farm={} worker={}",
                     new Object[]{
                        s.ticks,
                        s.seedRoot,
                        s.seedCargo,
                        s.seedArrival,
                        planted,
                        s.careReleased,
                        cured,
                        s.roots.size(),
                        inventory(s, s.source.getInventory()),
                        inventory(s, s.farm.getItemHandlerCap()),
                        inventory(s, s.farmer.getInventory())
                     }
                  );
            }

            s.test.assertTrue(s.ticks < 22000, "Native partial seed/medical allocation did not complete");
            s.test.runAfterDelay(1L, () -> watchAllocation(s));
         } else {
            Set<Item> remedies = Set.of(Items.CARROT, Items.POTATO);
            s.test
               .assertTrue(
                  s.careReleased
                     && s.seedRoot
                     && s.seedCargo
                     && s.seedArrival
                     && planted > 0
                     && farmPotatoes == s.seedCount
                     && s.roots.size() == 2 * s.allocationPatients.size(),
                  "Native partial seed delivery must actually plant, then each native patient needs independent exact medicine requests"
               );

            for (EarlyCitizenCareGameTest.AllocationPatient patient : s.allocationPatients) {
               s.test
                  .assertTrue(
                     patient.deliveries.keySet().equals(remedies)
                        && patient.cargos.equals(remedies)
                        && patient.arrivals.equals(remedies)
                        && patient.pickups.equals(remedies)
                        && patient.deposits.keySet().equals(remedies),
                     "Both distinct patients must complete their own paid physical route and native cure from the original finite medical allocation"
                  );
            }

            s.test
               .assertTrue(
                  s.farm
                     .getRequiredItemsAndAmount()
                     .entrySet()
                     .stream()
                     .anyMatch(
                        entry -> ((Predicate)entry.getKey()).test(new ItemStack(Items.POTATO))
                           && (Integer)((net.minecraft.util.Tuple)entry.getValue()).getA() == 64
                     ),
                  "The native Farmer's own64-seed keep rule must remain unchanged"
               );
            LogUtils.getLogger()
               .info(
                  "[EARLY CARE ALLOCATION] PASS native Warehouse64 -> Farmer{} -> realplanted{}; reserved{} -> two separate nativeCourier/ownhut routes -> two nativecures1+1; Farmerkeep64 unchanged; ticks={}",
                  new Object[]{s.seedCount, planted, s.medicalReserve, s.ticks}
               );
            s.test.succeed();
         }
      } catch (Throwable error) {
         throw failure(error);
      }
   }

   private static void allocationGuards(EarlyCitizenCareGameTest.Scene s) throws Exception {
      IRequestManager manager = s.colony.getRequestManager();
      IBuilding builder = hut(s.test, s.colony, ModBlocks.blockHutBuilder, s.hut.getID().north(8), "fundamentals/builder");
      ICitizenData worker = staff(s.test, s.colony, builder, builder.getID().south());
      IRequest<?> construction = registerNativeSeedRequest(s, builder, worker);
      IRequest<?> request = registerNativeSeedRequest(s, s.farm, s.farmer);
      ItemStack named = new ItemStack(Items.POTATO);
      named.set(DataComponents.CUSTOM_NAME, Component.literal("Named stock stays exact"));
      ItemStack plain = new ItemStack(Items.POTATO, 64);
      List<Tuple<ItemStack, BlockPos>> candidates = List.of(new Tuple(named, s.source.getBlockPos()), new Tuple(plain, s.source.getBlockPos()));
      Map<Item, Integer> before = totals(s);
      List<CompoundTag> source = inventory(s, s.source.getInventory());
      int reserve = EarlyCitizenCare.nativeRemedyReserve(s.colony, plain);
      s.test
         .assertTrue(
            reserve == 4 && EarlyCitizenCare.nativeRemedyReserve(s.colony, new ItemStack(Items.CARROT)) == 4,
            "Each supported plain native item must retain one batch for each of the four actual covered adults"
         );
      List<Tuple<ItemStack, BlockPos>> initial = ReservedWarehouseStock.filterOperatingRemedies(manager, request, candidates);
      s.test
         .assertTrue(
            initial.size() == 2
               && ItemStack.isSameItemSameComponents((ItemStack)initial.getFirst().getA(), named)
               && ((ItemStack)initial.getFirst().getA()).getCount() == 1
               && ((ItemStack)initial.get(1).getA()).getCount() == 64 - reserve
               && ItemStack.isSameItemSameComponents((ItemStack)initial.get(1).getA(), plain)
               && plain.getCount() == 64
               && named.getCount() == 1,
            "A named candidate preceding plain stock cannot suppress or pay the resident-sized plain native reserve; input observations stay unchanged"
         );
      s.farmer.setPaused(true);
      unclipped(s, request, candidates, "paused native Farmer");
      s.test.assertTrue(EarlyCitizenCare.nativeRemedyReserve(s.colony, plain) == 3, "A paused adult must not inflate prospective medical coverage");
      s.farmer.setPaused(false);
      WorkerBuildingModule workers = (WorkerBuildingModule)s.farm.getModule(WorkerBuildingModule.class);
      HiringMode hiring = workers.getHiringMode();
      workers.setHiringMode(HiringMode.MANUAL);
      unclipped(s, request, candidates, "manual native Farmer employment");
      s.test
         .assertTrue(
            EarlyCitizenCare.nativeRemedyReserve(s.colony, plain) == 3, "Manually controlled native employment must not inflate automatic medical coverage"
         );
      workers.setHiringMode(hiring);
      setting(s.test, s.colony, "strategy.allowSpending", "false");
      unclipped(s, request, candidates, "withdrawn spending delegation");
      setting(s.test, s.colony, "strategy.allowSpending", "true");
      setting(s.test, s.colony, "growth.enabled", "false");
      unclipped(s, request, candidates, "disabled ordinary growth");
      setting(s.test, s.colony, "growth.enabled", "true");
      MinimumStockModule minimum = (MinimumStockModule)s.farm.getModule(MinimumStockModule.class);
      s.test.assertTrue(minimum != null, "The native Farmer must expose its player's minimum-stock settings");
      minimum.addMinimumStock(new ItemStack(Items.POTATO), 1);
      unclipped(s, request, candidates, "explicit native player Potato stock policy");
      minimum.removeMinimumStock(new ItemStack(Items.POTATO));
      unclipped(s, construction, candidates, "registered native Builder material request");
      s.test
         .assertTrue(
            request.getState() == RequestState.CANCELLED
               && !s.farm.getOpenRequestsByRequestableType().getOrDefault(TypeToken.of(Stack.class), List.of()).contains(request.getId()),
            "Removing a native minimum-stock policy must retain its real cancellation of the old matching request"
         );
      IRequest<?> replacement = registerNativeSeedRequest(s, s.farm, s.farmer);
      List<Tuple<ItemStack, BlockPos>> restored = ReservedWarehouseStock.filterOperatingRemedies(manager, replacement, candidates);
      s.test
         .assertTrue(
            restored.size() == 2 && ((ItemStack)restored.get(1).getA()).getCount() == 64 - reserve,
            "Restoring automatic native Farmer authority must restore the same exact resident-sized medicine allocation"
         );
      s.test
         .assertTrue(
            totals(s).getOrDefault(Items.POTATO, 0).equals(before.get(Items.POTATO))
               && totals(s).getOrDefault(Items.CARROT, 0).equals(before.get(Items.CARROT))
               && inventory(s, s.source.getInventory()).equals(source)
               && s.patient.getCitizenDiseaseHandler().isSick(),
            "Every allocation control observes copied stock without moving medicine, changing cargo, planting or curing"
         );
      LogUtils.getLogger()
         .info(
            "[EARLY CARE ALLOCATION] PASS exact named/plain candidate conservation; pause, manual employment, spending, growth, explicit native minimum stock and Builder authority"
         );
   }

   private static IRequest<?> registerNativeSeedRequest(EarlyCitizenCareGameTest.Scene s, IBuilding building, ICitizenData citizen) throws Exception {
      Class<Stack> type = Stack.class;
      IToken<?> token = s.colony.getRequestManager().createRequest(building.getRequester(), new Stack(new ItemStack(Items.POTATO), 64, 1));
      method("com.minecolonies.core.colony.buildings.AbstractBuilding", "addRequestToMaps", int.class, IToken.class, TypeToken.class)
         .invoke(building, citizen.getId(), token, TypeToken.of(type));
      return s.colony.getRequestManager().getRequestForToken(token);
   }

   private static void unclipped(EarlyCitizenCareGameTest.Scene s, IRequest<?> request, List<Tuple<ItemStack, BlockPos>> candidates, String boundary) {
      List<Tuple<ItemStack, BlockPos>> result = ReservedWarehouseStock.filterOperatingRemedies(s.colony.getRequestManager(), request, candidates);
      s.test
         .assertTrue(
            result == candidates && ((ItemStack)result.get(0).getA()).getCount() == 1 && ((ItemStack)result.get(1).getA()).getCount() == 64,
            "Medical planning must retain ordinary native allocation under " + boundary
         );
   }

   private static void declarePaidCourierParcel(EarlyCitizenCareGameTest.Scene s) throws Exception {
      JobDeliveryman job = (JobDeliveryman)s.patient.getJob();
      job.createAI();
      int sourceCarrots = count(s.source.getInventory(), Items.CARROT);
      IBuilding customer = hut(s.test, s.colony, ModBlocks.blockHutBuilder, s.warehouse.getID().north(8), "fundamentals/builder");
      int declared = Math.max(1, 2 - sourceCarrots);
      stock(s.test, s.source.getInventory(), new ItemStack(Items.CARROT, declared));
      IToken<?> root = customer.createRequest(new StackList(List.of(new ItemStack(Items.CARROT)), "Declared native customer parcel", 1), false);
      IRequest<?> request = s.colony.getRequestManager().getRequestForToken(root);
      List<IRequest<?>> children = request.getChildren()
         .stream()
         .<IRequest<?>>map(s.colony.getRequestManager()::getRequestForToken)
         .filter(child -> child != null && child.getRequest() instanceof Delivery)
         .toList();
      s.test.assertTrue(children.size() == 1, "The actual customer supply request must create one native Delivery");
      IRequest<?> parcel = children.getFirst();
      s.paidRoot = root;
      s.paidCarrot = parcel.getId();
      int initialPotatoes = count(s.source.getInventory(), Items.POTATO);
      if (s.twoParcels) {
         var other = customer.createRequest(new StackList(List.of(new ItemStack(Items.POTATO)), "Second native parcel", 1), false);
         var manager = s.colony.getRequestManager();
         s.paidPotato = manager.getRequestForToken(other).getChildren().stream()
               .filter(child -> manager.getRequestForToken(child).getRequest() instanceof Delivery).findFirst().orElseThrow();
      }
      s.test.assertTrue(job.getCurrentTask() == parcel, "The native patient Courier must claim its original customer delivery");
      BlockPos from = ((Delivery)parcel.getRequest()).getStart().getInDimensionLocation();
      s.actor.setPos(Vec3.atBottomCenterOf(from.south()));
      s.actor.setOnGround(true);
      Method prepare = method(((EntityAIWorkDeliveryman)job.getWorkerAI()).getClass(), "prepareDelivery");

      for (int i = 0; i < 12 && !((NativeJob)job).colonyautopilot$mealCustody().ongoing().containsAll(s.parcels()); i++) {
         prepare.invoke(job.getWorkerAI());
      }

      s.test
         .assertTrue(
            s.hasPaidParcels(job)
               && count(s.patient.getInventory(), Items.CARROT) == 1
               && count(s.source.getInventory(), Items.CARROT) == sourceCarrots + declared - 1
               && (!s.twoParcels || count(s.source.getInventory(), Items.POTATO) == initialPotatoes - 1
                   && count(s.patient.getInventory(), Items.POTATO) == 1),
            "Native pickup must pay for every parcel. Expected " + s.parcels() + " queued " + job.getTaskQueue()
                  + " ongoing " + ((NativeJob)job).colonyautopilot$mealCustody().ongoing()
                  + " held carrot/potato " + count(s.patient.getInventory(), Items.CARROT) + "/" + count(s.patient.getInventory(), Items.POTATO)
         );
      forceHutState(s);
      s.test
         .assertTrue(
            EarlyCitizenCare.protectNativeCure(s.actor) == DiseaseState.GO_TO_HUT,
            "The paid customer Carrot cannot count as a personally spendable native cure"
         );
      s.test
         .assertTrue(
            method(EarlyCitizenCare.class, "context", EntityCitizen.class).invoke(null, s.actor) != null,
            "Known intact modern parcel custody must still permit a separate paid remedy supply"
         );
      if (count(s.hut.getItemHandlerCap(), Items.CARROT) == 0 && count(s.hut.getItemHandlerCap(), Items.POTATO) == 0) {
         CompoundTag before = ((CompoundTag)s.colony.getRequestManager().serializeNBT(s.level.registryAccess())).copy();
         List<CompoundTag> bag = inventory(s, s.patient.getInventory());
         s.test
            .assertTrue(
               EarlyCitizenCare.needsWarehouseSupply(s.colony, new ItemStack(Items.CARROT))
                  && EarlyCitizenCare.needsWarehouseSupply(s.colony, new ItemStack(Items.POTATO))
                  && !EarlyCitizenCare.needsWarehouseSupply(s.colony, new ItemStack(Items.BOOK)),
               "The bounded need query must recognize both absent personal remedies without treating customer cargo as medicine"
            );
         s.actor.getCitizenAI().checkTransition(new AITarget(s.actor.getCitizenAI().getState(), DiseaseState.WANDER, 0));
         s.test
            .assertTrue(
               EarlyCitizenCare.needsWarehouseSupply(s.colony, new ItemStack(Items.POTATO)) && EarlyCitizenCare.goToWorkHut(s.actor) == null,
               "Observing a real wandering patient may prioritize supply but cannot authorize a pickup outside native GO_TO_HUT"
            );
         s.patient.setPaused(true);
         s.test
            .assertTrue(!EarlyCitizenCare.needsWarehouseSupply(s.colony, new ItemStack(Items.POTATO)), "A paused patient cannot create economic care demand");
         s.patient.setPaused(false);
         setting(s.test, s.colony, "strategy.allowSpending", "false");
         s.test
            .assertTrue(
               !EarlyCitizenCare.needsWarehouseSupply(s.colony, new ItemStack(Items.POTATO)), "The read-only care need must retain spending delegation"
            );
         setting(s.test, s.colony, "strategy.allowSpending", "true");
         forceHutState(s);
         s.test
            .assertTrue(
               before.equals(s.colony.getRequestManager().serializeNBT(s.level.registryAccess())) && bag.equals(inventory(s, s.patient.getInventory())),
               "Need queries cannot claim work, create requests, spend stock or mutate native parcel custody"
            );
      }

      s.previous = s.actor.position();
   }

   private static void courierGuards(EarlyCitizenCareGameTest.Scene s) throws Exception {
      declarePaidCourierParcel(s);
      JobDeliveryman job = (JobDeliveryman)s.patient.getJob();
      EntityAISickTask nativeTask = new EntityAISickTask(s.actor);
      Method apply = method(EntityAISickTask.class, "applyCure");
      Method direct = method(EntityAISickTask.class, "cure");
      Map<Item, Integer> before = totals(s);
      List<IToken<?>> queue = job.getTaskQueue();
      NativeState paid = ((NativeJob)job).colonyautopilot$mealCustody();

      for (int i = 0; i < 70; i++) {
         apply.invoke(nativeTask);
      }

      direct.invoke(nativeTask);
      s.test
         .assertTrue(
            s.patient.getCitizenDiseaseHandler().isSick()
               && totals(s).equals(before)
               && count(s.patient.getInventory(), Items.CARROT) == 1
               && queue.equals(job.getTaskQueue())
               && paid.equals(((NativeJob)job).colonyautopilot$mealCustody()),
            "Actual native cure attempts must leave the only paid customer Carrot and its custody intact"
         );
      CompoundTag saved = job.serializeNBT(s.level.registryAccess());
      saved.putInt("ongoingDeliveries", 1);
      job.deserializeNBT(s.level.registryAccess(), saved);
      s.test
         .assertTrue(((NativeJob)job).colonyautopilot$mealCustody().legacyCount() == 1, "Native deserialization must establish the real legacy custody count");
      held(s, "legacy Courier custody");

      for (int i = 0; i < 70; i++) {
         apply.invoke(nativeTask);
      }

      direct.invoke(nativeTask);
      s.test.assertTrue(s.patient.getCitizenDiseaseHandler().isSick() && totals(s).equals(before), "Native treatment must not spend unknown legacy cargo");
      saved.putInt("ongoingDeliveries", 0);
      job.deserializeNBT(s.level.registryAccess(), saved);
      IToken<?> invalid = s.hut.createRequest(new StackList(List.of(new ItemStack(Items.DIRT)), "Unresolved custody control", 1), false);
      job.addConcurrentDelivery(invalid);
      held(s, "unresolved non-delivery custody token");

      for (int i = 0; i < 70; i++) {
         apply.invoke(nativeTask);
      }

      direct.invoke(nativeTask);
      s.test
         .assertTrue(
            s.patient.getCitizenDiseaseHandler().isSick() && totals(s).equals(before),
            "An unidentifiable paid token cannot grant native treatment or release real medicine"
         );
      job.removeConcurrentDelivery(invalid);
      s.colony.getRequestManager().updateRequestState(invalid, RequestState.CANCELLED);
      s.actor.setPos(Vec3.atBottomCenterOf(s.rack.getBlockPos().south()));
      s.actor.setOnGround(true);

      for (int i = 0; i < 2; i++) {
         forceHutState(s);
         s.test
            .assertTrue(
               EarlyCitizenCare.goToWorkHut(s.actor) == DiseaseState.CHECK_FOR_CURE,
               "Restored known custody must permit one actual paid own-hut remedy pickup per transition"
            );
      }

      s.test
         .assertTrue(
            count(s.patient.getInventory(), Items.CARROT) == 2 && count(s.patient.getInventory(), Items.POTATO) == 1 && totals(s).equals(before),
            "Pickup must obtain exact extra medicine without spending or substituting the paid parcel"
         );

      for (int i = 0; i < 70 && s.patient.getCitizenDiseaseHandler().isSick(); i++) {
         apply.invoke(nativeTask);
      }

      s.test
         .assertTrue(
            !s.patient.getCitizenDiseaseHandler().isSick()
               && count(s.patient.getInventory(), Items.CARROT) == 1
               && count(s.patient.getInventory(), Items.POTATO) == 0
               && queue.equals(job.getTaskQueue())
               && paid.equals(((NativeJob)job).colonyautopilot$mealCustody()),
            "Unchanged native cure may consume only the independently paid remedy surplus, preserving the original actual parcel and queue"
         );
      Map<Item, Integer> after = totals(s);
      s.test
         .assertTrue(
            after.getOrDefault(Items.CARROT, 0) == before.getOrDefault(Items.CARROT, 0) - 1
               && after.getOrDefault(Items.POTATO, 0) == before.getOrDefault(Items.POTATO, 0) - 1,
            "Native cure must debit exactly one of each remedy"
         );
      IBuilding hospital = hut(s.test, s.colony, ModBlocks.blockHutHospital, s.hut.getID().north(12), "fundamentals/hospital");
      s.test
         .assertTrue(
            s.colony.getServerBuildingManager().getBestBuilding(s.actor, BuildingHospital.class) != null,
            "This final authority control must have a real native Hospital destination"
         );
      CompoundTag measles = new CompoundTag();
      CompoundTag illness = new CompoundTag();
      illness.putString("disease_id", "minecolonies:measles");
      measles.put("disease", illness);
      s.patient.getCitizenDiseaseHandler().read(measles);
      s.test.assertTrue(s.patient.getCitizenDiseaseHandler().isSick(), "The native saved Measles input must establish unrelated Hospital treatment");
      Map<Item, Integer> hospitalBefore = totals(s);
      direct.invoke(nativeTask);
      s.test
         .assertTrue(
            !s.patient.getCitizenDiseaseHandler().isSick()
               && totals(s).equals(hospitalBefore)
               && count(s.patient.getInventory(), Items.CARROT) == 1
               && queue.equals(job.getTaskQueue())
               && paid.equals(((NativeJob)job).colonyautopilot$mealCustody()),
            "An unchanged native recovery debit that consumes no matching paid parcel must remain authorized, even with absent remedy lines"
         );
      LogUtils.getLogger()
         .info(
            "[EARLY CARE COURIER] PASS native direct/checked cure refuses paid-only, legacy and unresolved custody; exact paid surplus cures; unrelated native Hospital recovery retained at {}",
            hospital.getID()
         );
   }

   private static boolean accountedRemedy(Scene s, Item item, int start) {
      int otherBag = count(s.courier.getInventory(), item);
      int otherUsed = s.healthyColleague || s.courier.getCitizenDiseaseHandler().isSick() ? 0 : 1;
      return otherBag + otherUsed <= 1 && count(s.source.getInventory(), item) + otherBag + otherUsed + 1 == start;
   }

   private static void watchSickParcel(Scene s, int carrots, int potatoes) {
      // The second sick courier can collect its own dose before this cure finishes.
      JobDeliveryman job = (JobDeliveryman) s.patient.getJob();
      s.test.assertTrue(s.actor.isAlive() && s.patient.getJob() == s.job && s.patient.getWorkBuilding() == s.hut
            && (s.withdrawn ? job.getTaskQueue().isEmpty() : job.getTaskQueue().equals(s.parcels()))
            && s.hasPaidParcels(job)
            && count(s.patient.getInventory(), Items.CARROT) >= 1 && (!s.twoParcels || count(s.patient.getInventory(), Items.POTATO) >= 1),
            "The paid parcels and their deliveries must survive every treatment tick");
      if (!s.patient.getCitizenDiseaseHandler().isSick()) {
         s.test.assertTrue(count(s.patient.getInventory(), Items.CARROT) == 1 && count(s.patient.getInventory(), Items.POTATO) == (s.twoParcels ? 1 : 0)
               && accountedRemedy(s, Items.CARROT, carrots) && accountedRemedy(s, Items.POTATO, potatoes),
               "Pay for treatment separately and leave one original carrot in transit. Bag carrot/potato "
                  + count(s.patient.getInventory(), Items.CARROT) + "/" + count(s.patient.getInventory(), Items.POTATO)
                  + " source debits " + (carrots - count(s.source.getInventory(), Items.CARROT)) + "/"
                  + (potatoes - count(s.source.getInventory(), Items.POTATO)) + " elapsed " + s.ticks);
         s.test.succeed();
         return;
      }
      s.test.assertTrue(++s.ticks < 5000, "Carrier did not recover with its parcel at " + s.actor.position());
      s.test.runAfterDelay(1L, () -> watchSickParcel(s, carrots, potatoes));
   }

   private static void watchCourier(EarlyCitizenCareGameTest.Scene s) {
      try {
         s.ticks++;
         s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
         Vec3 now = s.actor.position();
         double distance = now.distanceTo(s.previous);
         s.walked += distance;
         s.previous = now;
         s.test.assertTrue(distance <= 2.5, "The sick Courier must walk without discontinuous movement");
         JobDeliveryman job = (JobDeliveryman)s.patient.getJob();
         s.test
            .assertTrue(
               s.actor.isAlive()
                  && s.patient.getJob() == s.job
                  && s.patient.getWorkBuilding() == s.hut
                  && job.getTaskQueue().equals(s.parcels())
                  && s.hasPaidParcels(job)
                  && count(s.patient.getInventory(), Items.CARROT) >= 1,
               "The original worker, actual paid customer parcel and its native queue/custody cannot be spent or discarded during care"
            );
         Set<Item> remedies = Set.of(Items.CARROT, Items.POTATO);

         for (IRequest<?> request : ((IStandardRequestManager)s.colony.getRequestManager()).getRequestIdentitiesDataStore().getIdentities().values()) {
            if (request.getRequest() instanceof StackList list && list.getDescription().startsWith("Colony Autopilot early care / ")) {
               s.roots.add(request.getId());
            }

            if (request.getRequest() instanceof Delivery delivery
               && delivery.getTarget().getInDimensionLocation().equals(s.hut.getID())
               && remedies.contains(delivery.getStack().getItem())) {
               s.routes.add(delivery.getStack().getItem());
            }
         }

         for (Item item : remedies) {
            if (count(s.courier.getInventory(), item) > 0) {
               s.cargos.add(item);
            }

            if (count(s.hut.getItemHandlerCap(), item) > 0) {
               s.arrivals.add(item);
            }

            if (count(s.patient.getInventory(), item) > (item == Items.CARROT ? 1 : 0)) {
               s.pickups.add(item);
               s.test
                  .assertTrue(
                     s.routes.contains(item) && s.cargos.contains(item) && s.arrivals.contains(item),
                     "Personal remedies must travel by their separate native Courier delivery into the patient's own hut inventory"
                  );
            }
         }

         Map<Item, Integer> physical = totals(s);
         boolean sick = s.patient.getCitizenDiseaseHandler().isSick();
         s.test
            .assertTrue(
               physical.getOrDefault(Items.CARROT, 0) == (sick ? 33 : 32) && physical.getOrDefault(Items.POTATO, 0) == (sick ? 32 : 31),
               "Finite original stock and the paid customer parcel remain conserved until native cure consumes exactly one personal remedy each: " + physical
            );
         if (sick) {
            if (s.ticks % 400 == 0) {
               LogUtils.getLogger()
                  .info(
                     "[EARLY CARE COURIER] ticks={} state={} roots={} routes={} cargos={} arrivals={} pickups={} source={} hut={} patient={}",
                     new Object[]{
                        s.ticks,
                        s.actor.getCitizenAI().getState(),
                        s.roots.size(),
                        s.routes,
                        s.cargos,
                        s.arrivals,
                        s.pickups,
                        inventory(s, s.source.getInventory()),
                        inventory(s, s.hut.getItemHandlerCap()),
                        inventory(s, s.patient.getInventory())
                     }
                  );
            }

            s.test.assertTrue(s.ticks < 16000, "Native sick Courier did not obtain its independently paid remedies");
            s.test.runAfterDelay(1L, () -> watchCourier(s));
         } else {
            s.test
               .assertTrue(
                  s.roots.size() == 2
                     && s.routes.equals(remedies)
                     && s.cargos.equals(remedies)
                     && s.arrivals.equals(remedies)
                     && s.pickups.equals(remedies)
                     && s.walked > 6.0
                     && count(s.patient.getInventory(), Items.CARROT) == 1,
                  "Native cure must consume only two separately delivered personal remedies while retaining the exact paid customer Carrot"
               );
            LogUtils.getLogger()
               .info(
                  "[EARLY CARE COURIER] PASS native parcel retained through Warehouse32+32 -> second Courier -> own hut -> native cure1+1; ticks={}, walked={}",
                  s.ticks,
                  s.walked
               );
            s.test.succeed();
         }
      } catch (Throwable error) {
         throw failure(error);
      }
   }

   private static void reserveNativePotatoes(EarlyCitizenCareGameTest.Scene s) throws Exception {
      Constructor<?> registry = Class.forName("com.backwards.colonyautopilot.RegistryRecipes").getDeclaredConstructor();
      registry.setAccessible(true);
      Object recipes = registry.newInstance();
      List<?> templates = (List<?>)method(recipes.getClass(), "forOutput", ServerLevel.class, ItemStack.class)
         .invoke(recipes, s.level, new ItemStack(Items.BAKED_POTATO));
      Object chosen = null;

      for (Object template : templates) {
         if (ResourceLocation.parse("minecraft:baked_potato").equals(method(template.getClass(), "id").invoke(template))) {
            chosen = template;
            break;
         }
      }

      s.test.assertTrue(chosen != null, "Reservation fixture must use the actual installed vanilla potato-smelting recipe");
      IRecipeStorage storage = (IRecipeStorage)method(chosen.getClass(), "storage", ServerLevel.class, List.class)
         .invoke(chosen, s.level, List.of(new ItemStack(Items.POTATO)));
      s.test.assertTrue(storage != null, "Native recipe storage must represent the registered potato recipe");
      IToken<?> token = IColonyManager.getInstance().getRecipeManager().checkOrAddRecipe(storage);
      s.test
         .assertTrue(
            ((SmeltingModule)s.hut.getModule(BuildingModules.CHEF_SMELT)).addRecipe(token), "Native Kitchen must admit its real potato-smelting recipe"
         );
      stock(s.test, s.rack.getInventory(), new ItemStack(Items.POTATO, 4));
      s.reservedCraft = s.hut.createRequest(s.patient, new PublicCrafting(new ItemStack(Items.BAKED_POTATO), 4, token), false);
      s.reservedPotatoes = 4;
      s.test.assertTrue(reservedPotatoes(s) == 4, "Four actual pending native smelting operations must reserve all four Kitchen Potatoes");
      forceHutState(s);
      Object context = method(EarlyCitizenCare.class, "context", EntityCitizen.class).invoke(null, s.actor);
      s.test.assertTrue(context != null, "The sick Chef must meet every unrelated care predicate before the reservation control");
      Object racks = method(EarlyCitizenCare.class, "racks", context.getClass()).invoke(null, context);
      s.test
         .assertTrue(
            (Integer)method(EarlyCitizenCare.class, "freeStock", context.getClass(), List.class, ItemStack.class)
                  .invoke(null, context, racks, new ItemStack(Items.POTATO))
               == 0,
            "Physically present native recipe inputs cannot appear as free medicine"
         );
   }

   private static int reservedPotatoes(EarlyCitizenCareGameTest.Scene s) {
      return s.hut
         .reservedStacksExcluding(null)
         .entrySet()
         .stream()
         .filter(entry -> ((ItemStorage)entry.getKey()).getItemStack().is(Items.POTATO))
         .mapToInt(Entry::getValue)
         .sum();
   }

   private static void authority(EarlyCitizenCareGameTest.Scene s) throws Exception {
      s.patient.setPaused(true);
      held(s, "paused citizen");
      s.patient.setPaused(false);
      setting(s.test, s.colony, "strategy.allowSpending", "false");
      held(s, "withdrawn spending delegation");
      setting(s.test, s.colony, "strategy.allowSpending", "true");
      setting(s.test, s.colony, "strategy.mode", "paused");
      held(s, "paused governor");
      setting(s.test, s.colony, "strategy.mode", "auto");
      setting(s.test, s.colony, "workforce.enabled", "true");
      Object saved = method("com.backwards.colonyautopilot.WorkforceAssignments", "get", ServerLevel.class).invoke(null, s.level);
      Method protect = method("com.backwards.colonyautopilot.WorkforceAssignments", "protect", int.class, UUID.class, boolean.class);
      protect.invoke(saved, s.colony.getID(), s.patient.getUUID(), true);
      held(s, "protected native employment");
      protect.invoke(saved, s.colony.getID(), s.patient.getUUID(), false);
      Rank rank = s.colony.getPermissions().getRankOwner();
      s.colony.getPermissions().setPermission(rank, Action.OPEN_CONTAINER, false);
      held(s, "withdrawn container permission");
      s.colony.getPermissions().setPermission(rank, Action.OPEN_CONTAINER, true);
      Object policy = method(MilitaryConsumerGameTest.class, "select", GameTestHelper.class, IColony.class, ServerPlayer.class)
         .invoke(null, s.test, s.colony, s.owner);
      method(policy.getClass(), "person", ICitizenData.class, Availability.class, boolean.class)
         .invoke(policy, s.patient, Availability.EXPEDITION_RESERVED, false);
      method(policy.getClass(), "changed").invoke(policy);
      s.test
         .assertTrue(
            ProviderMilitary.changeHold(s.patient, CitizenOperation.ECONOMIC_WORK, null, s.hut.getID()) != null,
            "The actual selected provider must reserve the original patient before testing refusal"
         );
      held(s, "selected military provider reservation");
      method(policy.getClass(), "person", ICitizenData.class, Availability.class, boolean.class).invoke(policy, s.patient, Availability.LOCAL_DEFENDER, true);
      method(policy.getClass(), "changed").invoke(policy);
      onePaidPickup(s);
      LogUtils.getLogger()
         .info("[EARLY CARE] PASS pause, delegation, employment, permission and selected-provider holds; restored authority permits one conserved pickup");
   }

   private static void stockGuards(EarlyCitizenCareGameTest.Scene s) throws Exception {
      Vec3 start = s.actor.position();
      s.actor.setPos(start.add(0.0, 0.0, 8.0));
      held(s, "outside physical reach");
      s.actor.setPos(start);
      BlockPos obstruction = s.rack.getBlockPos().south();
      s.level.setBlockAndUpdate(obstruction.above(), Blocks.STONE.defaultBlockState());
      held(s, "occluded storage");
      s.level.setBlockAndUpdate(obstruction.above(), Blocks.AIR.defaultBlockState());
      Field owner = AbstractTileEntityRack.class.getDeclaredField("buildingPos");
      owner.setAccessible(true);
      Object originalOwner = owner.get(s.rack);
      owner.set(s.rack, s.warehouse.getID());
      held(s, "foreign registered rack owner");
      owner.set(s.rack, originalOwner);
      InventoryCitizen bag = s.patient.getInventory();
      List<ItemStack> before = copy(bag);

      for (int slot = 0; slot < bag.getSlots(); slot++) {
         bag.setStackInSlot(slot, new ItemStack(Items.DIRT, 64));
      }

      held(s, "full native patient inventory");
      restore(bag, before);
      List<ItemStack> plain = copy(s.rack.getInventory());
      clear(s.rack.getInventory());
      ItemStack named = new ItemStack(Items.CARROT, 4);
      named.set(DataComponents.CUSTOM_NAME, Component.literal("Protected named sample"));
      stock(s.test, s.rack.getInventory(), named);
      held(s, "component-distinct remedy sample");
      restore(s.rack.getInventory(), plain);
      IToken<?> promised = s.colony
         .getRequestManager()
         .createRequest(s.hut.getRequester(), new StackList(List.of(new ItemStack(Items.CARROT)), "Independent owner supply", 4));
      IToken<?> promisedPotato = s.colony
         .getRequestManager()
         .createRequest(s.hut.getRequester(), new StackList(List.of(new ItemStack(Items.POTATO)), "Independent owner supply", 4));
      Method register = method("com.minecolonies.core.colony.buildings.AbstractBuilding", "addRequestToMaps", int.class, IToken.class, TypeToken.class);

      for (IToken<? extends Object> token : List.of(promised, promisedPotato)) {
         register.invoke(s.hut, -1, token, TypeToken.of(StackList.class));
      }

      s.test
         .assertTrue(
            s.colony.getRequestManager().getRequestForToken(promised) != null && s.colony.getRequestManager().getRequestForToken(promisedPotato) != null,
            "Competing exact native demand must exist"
         );
      held(s, "independent native remedy requests");
      s.colony.getRequestManager().updateRequestState(promised, RequestState.CANCELLED);
      s.colony.getRequestManager().updateRequestState(promisedPotato, RequestState.CANCELLED);
      onePaidPickup(s);
      LogUtils.getLogger().info("[EARLY CARE] PASS exact reach, obstruction, storage owner, capacity, component and native reservation refusals");
   }

   private static void boundary(EarlyCitizenCareGameTest.Scene s) throws Exception {
      ICitizenDiseaseHandler handler = s.patient.getCitizenDiseaseHandler();
      Field disease = handler.getClass().getDeclaredField("disease");
      disease.setAccessible(true);
      disease.set(
         handler,
         new Disease(ResourceLocation.parse("example:custom"), Component.literal("Foreign disease"), 1, List.of(new ItemStorage(new ItemStack(Items.CARROT))))
      );
      held(s, "foreign disease registry");
      disease.set(handler, new Disease(s.disease.id(), s.disease.name(), s.disease.rarity(), s.disease.cureItems()));
      held(s, "replaced disease instance");
      disease.set(handler, s.disease);
      IBuilding hospital = hut(s.test, s.colony, ModBlocks.blockHutHospital, s.hut.getID().north(12), "fundamentals/hospital");
      s.test
         .assertTrue(
            s.colony.getServerBuildingManager().getBestBuilding(s.actor, BuildingHospital.class) != null,
            "Native Hospital selection must be available for the ownership boundary"
         );
      held(s, "existing native Hospital");
      LogUtils.getLogger().info("[EARLY CARE] PASS foreign/replaced disease and native Hospital authority boundaries; hospital={}", hospital.getID());
   }

   private static void onePaidPickup(EarlyCitizenCareGameTest.Scene s) {
      Map<Item, Integer> before = totals(s);
      forceHutState(s);
      s.test
         .assertTrue(
            EarlyCitizenCare.goToWorkHut(s.actor) == DiseaseState.CHECK_FOR_CURE, "A restored eligible near-rack patient must pick up one real missing remedy"
         );
      s.test
         .assertTrue(
            totals(s).equals(before) && count(s.patient.getInventory(), Items.CARROT) + count(s.patient.getInventory(), Items.POTATO) == 1,
            "The restored pickup transfers exactly one existing item and conserves every input"
         );
      s.test.assertTrue(s.patient.getCitizenDiseaseHandler().isSick(), "The bridge itself cannot cure or consume a remedy");
   }

   private static void held(EarlyCitizenCareGameTest.Scene s, String reason) {
      forceHutState(s);
      Map<Item, Integer> stock = totals(s);
      List<CompoundTag> bag = inventory(s, s.patient.getInventory());
      List<CompoundTag> racks = inventory(s, s.rack.getInventory());
      CompoundTag requests = ((CompoundTag)s.colony.getRequestManager().serializeNBT(s.level.registryAccess())).copy();
      EarlyCitizenCare.goToWorkHut(s.actor);
      s.test
         .assertTrue(
            stock.equals(totals(s))
               && bag.equals(inventory(s, s.patient.getInventory()))
               && racks.equals(inventory(s, s.rack.getInventory()))
               && requests.equals(s.colony.getRequestManager().serializeNBT(s.level.registryAccess())),
            "Refusal changed real stock or native requests: " + reason
         );
   }

   private static void forceHutState(EarlyCitizenCareGameTest.Scene s) {
      ITickRateStateMachine<IState> ai = s.actor.getCitizenAI();
      s.test.assertTrue(ai.checkTransition(new AITarget(ai.getState(), DiseaseState.GO_TO_HUT, 0)), "Focused fixture must establish native GO_TO_HUT state");
   }

   private static IBuilding hut(GameTestHelper test, IColony colony, Block block, BlockPos at, String path) {
      return NativeStrategicGovernorGameTests.hut(test, colony, block, at, path, 1);
   }

   static TileEntityRack rack(GameTestHelper test, IBuilding hut) {
      BlockPos min = hut.getID().offset(-3, -1, -3);
      BlockPos max = hut.getID().offset(3, 3, 3);
      hut.setCorners(min, max);
      ((AbstractTileEntityColonyBuilding)test.getLevel().getBlockEntity(hut.getID())).setSchematicCorners(min, max);
      BlockPos pos = hut.getID().north(2);
      test.getLevel().setBlockAndUpdate(pos, ModBlocks.blockRack.defaultBlockState());
      hut.registerBlockPosition(test.getLevel().getBlockState(pos), pos, test.getLevel());
      return (TileEntityRack)test.getLevel().getBlockEntity(pos);
   }

   private static ICitizenData staff(GameTestHelper test, IColony colony, IBuilding hut, BlockPos at) {
      WorkerBuildingModule module = (WorkerBuildingModule)hut.getModule(WorkerBuildingModule.class);
      NativeStrategicGovernorGameTests.staff(test, colony, hut, module, at);
      ICitizenData citizen = module.getFirstCitizen();
      AbstractEntityCitizen actor = (AbstractEntityCitizen)citizen.getEntity().orElseThrow();
      actor.setNoAi(true);
      actor.setPersistenceRequired();
      actor.setPos(Vec3.atBottomCenterOf(at));
      actor.setOnGround(true);
      citizen.setSaturation(35.0);
      clear(citizen.getInventory());
      stock(test, citizen.getInventory(), new ItemStack(Items.BREAD, 16));
      return citizen;
   }

   private static ICitizenData resident(GameTestHelper test, IColony colony, IBuilding home, BlockPos at) {
      ICitizenData citizen = colony.getCitizenManager().createAndRegisterCivilianData();
      citizen.setIsChild(false);
      colony.getCitizenManager().spawnOrCreateCivilian(citizen, test.getLevel(), List.of(at), true);
      test.assertTrue(
         citizen.getEntity().isPresent()
            && ((LivingBuildingModule)home.getModule(LivingBuildingModule.class)).assignCitizen(citizen)
            && citizen.getHomeBuilding() == home
            && citizen.getWorkBuilding() == null
            && citizen.getJob() == null,
         "The declared unemployed adult must have an actual reciprocal native Residence assignment"
      );
      AbstractEntityCitizen actor = (AbstractEntityCitizen)citizen.getEntity().orElseThrow();
      actor.setNoAi(true);
      actor.setPersistenceRequired();
      actor.setPos(Vec3.atBottomCenterOf(at));
      actor.setOnGround(true);
      citizen.setSaturation(35.0);
      clear(citizen.getInventory());
      stock(test, citizen.getInventory(), new ItemStack(Items.BREAD, 16));
      return citizen;
   }

   private static Map<Item, Integer> totals(EarlyCitizenCareGameTest.Scene s) {
      HashMap<Item, Integer> totals = new HashMap<>();
      Set<BlockPos> seen = new HashSet<>();

      for (IBuilding hut : s.colony.getServerBuildingManager().getBuildings().values()) {
         Set<BlockPos> positions = new HashSet<>(hut.getContainers());
         positions.add(hut.getID());

         for (BlockPos at : positions) {
            if (seen.add(at) && s.level.getBlockEntity(at) instanceof TileEntityRack rack) {
               add(totals, rack.getInventory());
            }
         }
      }

      for (ICitizenData person : s.colony.getCitizenManager().getCitizens()) {
         add(totals, person.getInventory());
      }

      return totals;
   }

   private static void add(Map<Item, Integer> totals, IItemHandler inventory) {
      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         ItemStack stack = inventory.getStackInSlot(slot);
         if (!stack.isEmpty()) {
            totals.merge(stack.getItem(), stack.getCount(), Integer::sum);
         }
      }
   }

   private static int count(IItemHandler inventory, Item item) {
      int result = 0;

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         if (inventory.getStackInSlot(slot).is(item)) {
            result += inventory.getStackInSlot(slot).getCount();
         }
      }

      return result;
   }

   private static List<CompoundTag> inventory(EarlyCitizenCareGameTest.Scene s, IItemHandler inventory) {
      ArrayList<CompoundTag> result = new ArrayList<>();

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         result.add((CompoundTag)inventory.getStackInSlot(slot).saveOptional(s.level.registryAccess()));
      }

      return result;
   }

   private static List<ItemStack> copy(IItemHandler inventory) {
      ArrayList<ItemStack> result = new ArrayList<>();

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         result.add(inventory.getStackInSlot(slot).copy());
      }

      return result;
   }

   private static void restore(IItemHandlerModifiable inventory, List<ItemStack> saved) {
      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         inventory.setStackInSlot(slot, saved.get(slot).copy());
      }
   }

   private static void clear(IItemHandlerModifiable inventory) {
      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         inventory.setStackInSlot(slot, ItemStack.EMPTY);
      }
   }

   private static void stock(GameTestHelper test, IItemHandler inventory, ItemStack item) {
      test.assertTrue(ItemHandlerHelper.insertItemStacked(inventory, item, false).isEmpty(), "Finite fixture stock must fit");
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Cannot set early-care fixture option " + key);
   }

   private static Method method(String type, String name, Class<?>... parameters) throws Exception {
      return method(Class.forName(type), name, parameters);
   }

   private static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
      Method method = type.getDeclaredMethod(name, parameters);
      method.setAccessible(true);
      return method;
   }

   private static RuntimeException failure(Throwable error) {
      if (error instanceof InvocationTargetException wrapped && wrapped.getCause() != null) {
         return failure(wrapped.getCause());
      } else {
         return error instanceof RuntimeException runtime ? runtime : new IllegalStateException(error);
      }
   }

   private record AllocationCargo(
      EarlyCitizenCareGameTest.AllocationPatient patient, Item item, IToken<?> token, IToken<?> root, int carrier, int hut, int personal, int warehouse
   ) {
   }

   private record AllocationDelivery(
      EarlyCitizenCareGameTest.Scene scene,
      AbstractEntityCitizen actor,
      JobDeliveryman job,
      Object ai,
      long tick,
      Vec3 position,
      List<EarlyCitizenCareGameTest.AllocationCargo> cargo
   ) {
   }

   private record AllocationDeposit(IToken<?> token, long tick, String detail) {
   }

   private static final class AllocationPatient {
      final ICitizenData person;
      final IBuilding hut;
      final Object job;
      final EntityCitizen actor;
      final Map<Item, IToken<?>> deliveries = new HashMap<>();
      final Set<Item> cargos = new HashSet<>();
      final Set<Item> arrivals = new HashSet<>();
      final Set<Item> pickups = new HashSet<>();
      final Set<Item> sampledArrivals = new HashSet<>();
      final Map<Item, EarlyCitizenCareGameTest.AllocationDeposit> deposits = new HashMap<>();
      Vec3 previous;
      double walked;

      AllocationPatient(ICitizenData person, IBuilding hut) {
         this.person = person;
         this.hut = hut;
         this.job = person.getJob();
         this.actor = (EntityCitizen)person.getEntity().orElseThrow();
         this.previous = this.actor.position();
      }
   }

   private static final class Scene {
      final GameTestHelper test;
      final ServerLevel level;
      final Colony colony;
      final FakePlayer owner;
      final IBuilding warehouse;
      final IBuilding hut;
      final TileEntityRack source;
      final TileEntityRack rack;
      final ICitizenData patient;
      final ICitizenData courier;
      final EntityCitizen actor;
      final Disease disease;
      final Object job;
      final long began;
      final Set<Object> roots = new HashSet<>();
      final Set<Item> routes = new HashSet<>();
      final Set<Item> cargos = new HashSet<>();
      final Set<Item> arrivals = new HashSet<>();
      final Set<Item> pickups = new HashSet<>();
      boolean route;
      boolean cargo;
      boolean arrived;
      boolean paidPickup;
      int ticks;
      double walked;
      Vec3 previous;
      int reservedPotatoes;
      IToken<?> reservedCraft;
      IToken<?> paidRoot;
      IToken<?> paidCarrot;
      IBuilding farm;
      ICitizenData farmer;
      FarmField field;
      IToken<?> seedDelivery;
      boolean seedRoot;
      boolean seedCargo;
      boolean seedArrival;
      boolean careReleased;
      boolean healthyColleague, twoParcels, withdrawn;
      IToken<?> paidPotato;
      List<IToken<?>> parcels() { return twoParcels ? List.of(paidCarrot, paidPotato) : List.of(paidCarrot); }
      boolean hasPaidParcels(JobDeliveryman job) {
         // Native custody is a Set. Queue order is checked separately.
         var state = ((NativeJob)job).colonyautopilot$mealCustody();
         return state.legacyCount() == 0 && state.ongoing().size() == parcels().size() && state.ongoing().containsAll(parcels());
      }
      int medicalReserve;
      int seedCount;
      final List<EarlyCitizenCareGameTest.AllocationPatient> allocationPatients = new ArrayList<>();
      final List<String> allocationDepositErrors = new ArrayList<>();

      Scene(
         GameTestHelper test,
         Colony colony,
         FakePlayer owner,
         IBuilding warehouse,
         IBuilding hut,
         TileEntityRack source,
         TileEntityRack rack,
         ICitizenData patient,
         ICitizenData courier,
         Disease disease
      ) {
         this.test = test;
         this.level = test.getLevel();
         this.colony = colony;
         this.owner = owner;
         this.warehouse = warehouse;
         this.hut = hut;
         this.source = source;
         this.rack = rack;
         this.patient = patient;
         this.courier = courier;
         this.disease = disease;
         this.actor = (EntityCitizen)patient.getEntity().orElseThrow();
         this.job = patient.getJob();
         this.began = this.level.getGameTime();
         this.previous = this.actor.position();
      }
   }
}
