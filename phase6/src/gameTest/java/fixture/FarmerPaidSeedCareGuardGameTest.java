package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.EarlyCitizenCare;
import com.backwards.colonyautopilot.ProviderMilitary;
import com.backwards.colonyautopilot.api.MilitaryApi.Availability;
import com.backwards.colonyautopilot.api.MilitaryApi.CitizenOperation;
import com.google.common.collect.ImmutableList;
import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CraftingWorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer.FarmerFieldsModule;
import com.minecolonies.core.entity.ai.minimal.EntityAISickTask.DiseaseState;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.mojang.logging.LogUtils;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_farmer_seed_care_guards")
@PrefixGameTestTemplate(false)
public final class FarmerPaidSeedCareGuardGameTest {
   @GameTest(template = "colony", batch = "farmer_paid_seed_accounting_guards", timeoutTicks = 6000)
   public static void completedNativeSeedReceiptsReserveEveryPaidItemAndRejectAmbiguousStockOrChangedFieldPolicy(GameTestHelper test) {
      FarmerPaidSeedCareGameTest.open(test, 20, scene -> {
         try {
            accounting(scene);
            test.succeed();
         } catch (Throwable error) {
            throw failed(error);
         }
      });
   }

   @GameTest(template = "colony", batch = "farmer_paid_seed_authority_guards", timeoutTicks = 6000)
   public static void paidSeedAccountingCannotOverrideCurrentPlayerProviderOrOtherNativeDeliveryAndPickupCustody(GameTestHelper test) {
      FarmerPaidSeedCareGameTest.open(test, 21, scene -> {
         try {
            authority(scene);
            test.succeed();
         } catch (Throwable error) {
            throw failed(error);
         }
      });
   }

   private static void accounting(FarmerPaidSeedCareGameTest.Scene s) throws Exception {
      baseline(s);
      ItemStack named = new ItemStack(Items.POTATO);
      named.set(DataComponents.CUSTOM_NAME, Component.literal("Different owned seed"));
      reserved(s, named, 0, "A component-distinct item cannot inherit the plain completed seed claim");
      List<ItemStack> deliveries = s.seed.getDeliveries().stream().<ItemStack>map(ItemStack::copy).toList();

      for (ItemStack ambiguous : List.of(new ItemStack(Items.CARROT), named, new ItemStack(Items.POTATO, 12))) {
         ArrayList<ItemStack> malformed = new ArrayList<>();

         for (ItemStack item : deliveries) {
            malformed.add(item.copy());
         }

         malformed.add(ambiguous.copy());
         s.seed.overrideCurrentDeliveries(ImmutableList.copyOf(malformed));
         s.test
            .assertTrue(
               s.seed.getDeliveries().size() == 2
                  && ItemStack.isSameItemSameComponents((ItemStack)s.seed.getDeliveries().getLast(), ambiguous)
                  && ((ItemStack)s.seed.getDeliveries().getLast()).getCount() == ambiguous.getCount()
                  && count(s.farmer.getItemHandlerCap()) == 53,
               "The literal mixed, named or65-item record must exist while the real paid seed stock remains53"
            );
         reserved(s, new ItemStack(Items.POTATO), 0, "Mixed, component-distinct or over-counted recorded output stays ambiguous");
         held(s, "Ambiguous native completed output " + ambiguous);
         s.seed.overrideCurrentDeliveries(ImmutableList.copyOf(deliveries.stream().map(ItemStack::copy).toList()));
         baseline(s);
      }

      ItemStack escrow = ItemStack.EMPTY;

      for (int slot = 0; slot < s.rack.getInventory().getSlots() && escrow.isEmpty(); slot++) {
         if (s.rack.getInventory().getStackInSlot(slot).is(Items.POTATO)) {
            escrow = s.rack.getInventory().extractItem(slot, 1, false);
         }
      }

      s.test
         .assertTrue(
            escrow.getCount() == 1 && count(s.farmer.getItemHandlerCap()) == 52,
            "Declare one real item in fixture escrow so the rack genuinely cannot cover its53-item native claim"
         );
      free(s, -1, "Physical seed stock below the native paid claim is unavailable, not a new free remedy");
      held(s, "Incomplete physical coverage of the native seed receipt");
      s.test
         .assertTrue(
            ItemHandlerHelper.insertItemStacked(s.rack.getInventory(), escrow, false).isEmpty(),
            "Restore the same physically withdrawn guard item without creating stock"
         );
      baseline(s);
      ItemStack originalSeed = s.field.getSeed().copy();
      s.field.setSeed(new ItemStack(Items.CARROT));
      reserved(s, new ItemStack(Items.POTATO), 0, "A different current native field seed cannot establish provenance for the old paid Potato root");
      held(s, "Player changed the actual registered field seed");
      s.field.setSeed(originalSeed);
      baseline(s);
      MinimumStockModule minimum = (MinimumStockModule)s.farmer.getModule(MinimumStockModule.class);
      s.test
         .assertTrue(
            minimum != null && !minimum.isStocked(new ItemStack(Items.POTATO)),
            "The native Farmer's actual player minimum-stock module must start without an explicit Potato line"
         );
      minimum.addMinimumStock(new ItemStack(Items.POTATO), 1);
      s.test.assertTrue(minimum.isStocked(new ItemStack(Items.POTATO)), "The real player stock policy must exist before refusal");
      reserved(s, new ItemStack(Items.POTATO), 0, "Explicit player minimum stock retains authority over the completed native seed demand");
      held(s, "Player-owned native Potato stock policy");
      LogUtils.getLogger()
         .info(
            "[FARMER SEED CARE GUARDS] PASS native paid53/free0; exact components, malformed output, physical deficit, current field and real player minimum stock; all measured custody unchanged"
         );
   }

   private static void authority(FarmerPaidSeedCareGameTest.Scene s) throws Exception {
      baseline(s);
      s.patient.setPaused(true);
      held(s, "Paused original Farmer");
      s.patient.setPaused(false);
      CraftingWorkerBuildingModule workers = (CraftingWorkerBuildingModule)s.farmer.getModule(BuildingModules.FARMER_CRAFT);

      for (HiringMode mode : List.of(HiringMode.MANUAL, HiringMode.LOCKED)) {
         workers.setHiringMode(mode);
         s.test.assertTrue(workers.getHiringMode() == mode, "The actual native worker module must hold the declared player mode");
         reserved(s, new ItemStack(Items.POTATO), 0, "Explicit native Farmer employment " + mode);
         held(s, "Explicit native Farmer employment " + mode);
      }

      workers.setHiringMode(HiringMode.AUTO);
      baseline(s);
      FarmerFieldsModule fields = (FarmerFieldsModule)s.farmer.getModule(BuildingModules.FARMER_FIELDS);
      fields.setAssignManually(true);
      reserved(s, new ItemStack(Items.POTATO), 0, "Manual native field authority cannot be reinterpreted as automatic seed provenance");
      held(s, "Manual native field assignment");
      fields.setAssignManually(false);
      baseline(s);

      for (String key : List.of("strategy.allowSpending", "growth.enabled")) {
         setting(s, key, "false");
         held(s, "Withdrawn authority " + key);
         setting(s, key, "true");
      }

      Object policy = method(MilitaryConsumerGameTest.class, "select", GameTestHelper.class, IColony.class, ServerPlayer.class)
         .invoke(null, s.test, s.colony, s.owner);
      Method person = method(policy.getClass(), "person", ICitizenData.class, Availability.class, boolean.class);
      person.invoke(policy, s.patient, Availability.EXPEDITION_RESERVED, false);
      method(policy.getClass(), "changed").invoke(policy);
      s.test
         .assertTrue(
            ProviderMilitary.changeHold(s.patient, CitizenOperation.ECONOMIC_WORK, null, s.farmer.getID()) != null,
            "The selected real provider must reserve this exact Farmer before the refusal control"
         );
      held(s, "Selected provider reservation");
      person.invoke(policy, s.patient, Availability.LOCAL_DEFENDER, true);
      method(policy.getClass(), "changed").invoke(policy);
      baseline(s);
      IRequestManager manager = s.colony.getRequestManager();
      IToken<?> other = manager.createRequest(
         s.farmer.getRequester(), new StackList(List.of(new ItemStack(Items.POTATO)), "Independent native owner demand", 1)
      );
      method(AbstractBuilding.class, "addRequestToMaps", int.class, IToken.class, TypeToken.class).invoke(s.farmer, -1, other, TypeToken.of(StackList.class));
      active(s, other, "The independent native requester-owned demand");
      conflict(s, "A different native ingredient demand remains authoritative");
      manager.updateRequestState(other, RequestState.CANCELLED);
      baseline(s);
      IToken<?> delivery = s.farmer.createRequest(new Delivery(s.warehouse.getLocation(), s.farmer.getLocation(), new ItemStack(Items.POTATO), 5), true);
      active(s, delivery, "The real explicit native Warehouse-to-Farm Delivery");
      Delivery route = (Delivery)manager.getRequestForToken(delivery).getRequest();
      s.test
         .assertTrue(
            route.getTarget().equals(s.farmer.getLocation())
               && route.getStart().equals(s.warehouse.getLocation())
               && route.getStack().getCount() == 1
               && count(s.source.getInventory()) == 2,
            "The active native delivery must describe real existing source stock and this actual destination"
         );
      conflict(s, "An independent active native Delivery cannot become the patient's medicine");
      manager.updateRequestState(delivery, RequestState.CANCELLED);
      baseline(s);
      IToken<?> pickup = s.farmer.createRequest(new Pickup(5, s.colony.getDay(), 1), true);
      active(s, pickup, "The real own-Farm native Pickup");
      conflict(s, "An active native Pickup retains its existing blanket custody hold");
      LogUtils.getLogger()
         .info(
            "[FARMER SEED CARE GUARDS] PASS native paid53 under pause/manual/field/spending/growth/provider authority; unrelated owned demand, actual Delivery and Pickup all retain separate custody"
         );
   }

   private static void baseline(FarmerPaidSeedCareGameTest.Scene s) throws Exception {
      forceHut(s);
      s.test
         .assertTrue(
            s.seed.getState() == RequestState.COMPLETED
               && !s.seed.hasParent()
               && !s.seed.hasChildren()
               && count(s.rack.getInventory()) == 53
               && count(s.source.getInventory()) == 2
               && count(s.patient.getInventory()) == 0
               && s.patient.getCitizenDiseaseHandler().isSick(),
            "The actual completed native53-Potato seed root,53 Farm stock and two separate Warehouse remedies must remain intact"
         );
      reserved(s, new ItemStack(Items.POTATO), 53, "Only the exact native paid seed record supplies a bounded53-item reservation");
      free(s, 0, "All53 original seeds are reserved before personal medicine availability");
      Object live = context(s);
      Object requests = requests(live);
      s.test
         .assertTrue(
            !(Boolean)method(EarlyCitizenCare.class, "competing", live.getClass(), ItemStack.class, List.class)
               .invoke(null, live, new ItemStack(Items.POTATO), requests),
            "The completed seed record must be the only matching claim before an independent conflict is staged"
         );
      FarmerPaidSeedCareGuardGameTest.Custody before = snapshot(s);
      s.test
         .assertTrue(
            EarlyCitizenCare.needsWarehouseSupply(s.colony, new ItemStack(Items.POTATO)),
            "Zero free personal stock must expose one genuinely missing remedy without spending the53 paid seeds"
         );
      s.test.assertTrue(before.equals(snapshot(s)), "The need query must not create or claim any request or move stock");
      identities(s);
   }

   private static void reserved(FarmerPaidSeedCareGameTest.Scene s, ItemStack item, int expected, String reason) throws Exception {
      Object live = context(s);
      s.test.assertTrue(live != null, reason + " must retain unrelated care eligibility");
      FarmerPaidSeedCareGuardGameTest.Custody before = snapshot(s);
      Map<?, ?> protectedSeeds = (Map<?, ?>)method(EarlyCitizenCare.class, "completedFarmerSeeds", live.getClass(), ItemStack.class, List.class)
         .invoke(null, live, item, requests(live));
      int actual = (protectedSeeds == null ? null : protectedSeeds.get(s.seed.getId())) instanceof Number count ? count.intValue() : 0;
      s.test.assertTrue(actual == expected && (expected == 0 || protectedSeeds.size() == 1), reason + ": actual=" + protectedSeeds);
      s.test.assertTrue(before.equals(snapshot(s)), reason + " must not clean up completed requests, claim work or change stock");
      identities(s);
   }

   private static void free(FarmerPaidSeedCareGameTest.Scene s, int expected, String reason) throws Exception {
      Object live = context(s);
      s.test.assertTrue(live != null, reason + " must retain unrelated care eligibility");
      FarmerPaidSeedCareGuardGameTest.Custody before = snapshot(s);
      Object racks = method(EarlyCitizenCare.class, "racks", live.getClass()).invoke(null, live);
      int actual = (Integer)method(EarlyCitizenCare.class, "freeStock", live.getClass(), List.class, ItemStack.class)
         .invoke(null, live, racks, new ItemStack(Items.POTATO));
      s.test.assertTrue(actual == expected, reason + ": actual=" + actual);
      s.test.assertTrue(before.equals(snapshot(s)), reason + " must only inspect existing native stock and request custody");
   }

   private static void conflict(FarmerPaidSeedCareGameTest.Scene s, String reason) throws Exception {
      Object live = context(s);
      s.test.assertTrue(live != null, reason + " must not be a vacuous unrelated-context refusal");
      FarmerPaidSeedCareGuardGameTest.Custody before = snapshot(s);
      s.test
         .assertTrue(
            (Boolean)method(EarlyCitizenCare.class, "competing", live.getClass(), ItemStack.class, List.class)
               .invoke(null, live, new ItemStack(Items.POTATO), requests(live)),
            reason
         );
      s.test.assertTrue(before.equals(snapshot(s)), "Conflict review must preserve all existing native custody");
      held(s, reason);
   }

   private static void held(FarmerPaidSeedCareGameTest.Scene s, String reason) throws Exception {
      forceHut(s);
      FarmerPaidSeedCareGuardGameTest.Custody before = snapshot(s);
      IState result = EarlyCitizenCare.goToWorkHut(s.actor);
      s.test
         .assertTrue(
            result == null && before.equals(snapshot(s)),
            reason + " must not request a remedy, withdraw paid seed, move cargo or alter native state: result=" + result
         );
      identities(s);
   }

   private static void active(FarmerPaidSeedCareGameTest.Scene s, IToken<?> token, String reason) {
      IRequest<?> request = s.colony.getRequestManager().getRequestForToken(token);
      s.test
         .assertTrue(
            request != null
               && request.getState() != RequestState.CANCELLED
               && request.getState() != RequestState.FAILED
               && request.getState() != RequestState.RECEIVED
               && request.getState() != RequestState.COMPLETED
               && s.farmer.getOpenRequests(-1).stream().anyMatch(owned -> owned == request),
            reason + " must actually remain active and owned"
         );
   }

   private static Object context(FarmerPaidSeedCareGameTest.Scene s) throws Exception {
      return method(EarlyCitizenCare.class, "context", EntityCitizen.class).invoke(null, s.actor);
   }

   private static Object requests(Object context) throws Exception {
      return method(EarlyCitizenCare.class, "requests", context.getClass()).invoke(null, context);
   }

   private static void identities(FarmerPaidSeedCareGameTest.Scene s) {
      s.test
         .assertTrue(
            s.patient.getEntity().orElse(null) == s.actor
               && s.actor.getCitizenData() == s.patient
               && s.patient.getJob() == s.job
               && s.patient.getWorkBuilding() == s.farmer
               && s.courier.getEntity().orElse(null) == s.carrier
               && s.courier.getJob() == s.courierJob
               && s.colony.getRequestManager().getRequestForToken(s.seed.getId()) == s.seed,
            "Every observation retains the exact original native citizens, jobs, destination and completed seed request"
         );
   }

   private static FarmerPaidSeedCareGuardGameTest.Custody snapshot(FarmerPaidSeedCareGameTest.Scene s) {
      return new FarmerPaidSeedCareGuardGameTest.Custody(
         ((CompoundTag)s.colony.getRequestManager().serializeNBT(s.level.registryAccess())).copy(),
         s.farmer.serializeNBT(s.level.registryAccess()).copy(),
         ((CompoundTag)s.patient.getJob().serializeNBT(s.level.registryAccess())).copy(),
         ((CompoundTag)s.courier.getJob().serializeNBT(s.level.registryAccess())).copy(),
         s.actor.getPersistentData().copy(),
         s.carrier.getPersistentData().copy(),
         inventory(s, s.patient.getInventory()),
         inventory(s, s.courier.getInventory()),
         inventory(s, s.warehouse.getItemHandlerCap()),
         inventory(s, s.farmer.getItemHandlerCap()),
         s.actor.getCitizenAI().getState(),
         s.carrier.getCitizenAI().getState(),
         s.actor.position(),
         s.carrier.position(),
         s.patient.getSaturation(),
         s.courier.getSaturation(),
         s.patient.getCitizenDiseaseHandler().isSick()
      );
   }

   private static List<Tag> inventory(FarmerPaidSeedCareGameTest.Scene s, IItemHandler inventory) {
      ArrayList<Tag> result = new ArrayList<>();

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         result.add(inventory.getStackInSlot(slot).saveOptional(s.level.registryAccess()).copy());
      }

      return List.copyOf(result);
   }

   private static int count(IItemHandler inventory) {
      int total = 0;

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         if (inventory.getStackInSlot(slot).is(Items.POTATO)) {
            total += inventory.getStackInSlot(slot).getCount();
         }
      }

      return total;
   }

   private static void forceHut(FarmerPaidSeedCareGameTest.Scene s) {
      s.test
         .assertTrue(
            s.actor.getCitizenAI().checkTransition(new AITarget(s.actor.getCitizenAI().getState(), DiseaseState.GO_TO_HUT, 0))
               && s.actor.getCitizenAI().getState() == DiseaseState.GO_TO_HUT,
            "Explicit guard staging must use the actual native sick-task state"
         );
   }

   private static void setting(FarmerPaidSeedCareGameTest.Scene s, String key, String value) {
      s.test
         .assertTrue(
            ColonySettings.set(s.colony, ColonySettings.key(key), value, "Native Farmer seed care guard", false) == null,
            "The fixture setting must exist: " + key
         );
   }

   private static Method method(Class<?> type, String name, Class<?>... parameters) throws NoSuchMethodException {
      for (Class<?> current = type; current != null; current = current.getSuperclass()) {
         try {
            Method result = current.getDeclaredMethod(name, parameters);
            result.setAccessible(true);
            return result;
         } catch (NoSuchMethodException var5) {
         }
      }

      throw new NoSuchMethodException(type.getName() + "." + name);
   }

   private static RuntimeException failed(Throwable error) {
      Throwable cause = error instanceof InvocationTargetException wrapped && wrapped.getCause() != null ? wrapped.getCause() : error;
      LogUtils.getLogger().error("Native Farmer paid-seed care guard failed", cause);
      return cause instanceof RuntimeException runtime ? runtime : new IllegalStateException("Native Farmer paid-seed care guard failed: " + cause, cause);
   }

   private record Custody(
      CompoundTag requests,
      CompoundTag farm,
      CompoundTag patientJob,
      CompoundTag courierJob,
      CompoundTag patientData,
      CompoundTag courierData,
      List<Tag> patientBag,
      List<Tag> courierBag,
      List<Tag> warehouse,
      List<Tag> farmStock,
      Object patientState,
      Object courierState,
      Vec3 patientPosition,
      Vec3 courierPosition,
      double patientSaturation,
      double courierSaturation,
      boolean sick
   ) {
   }
}
