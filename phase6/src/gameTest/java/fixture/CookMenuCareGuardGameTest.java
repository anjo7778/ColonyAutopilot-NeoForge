package fixture;

import com.backwards.colonyautopilot.EarlyCitizenCare;
import com.backwards.colonyautopilot.ProviderMilitary;
import com.backwards.colonyautopilot.CourierMealCustody.NativeJob;
import com.backwards.colonyautopilot.CourierMealCustody.NativeState;
import com.backwards.colonyautopilot.api.MilitaryApi.Availability;
import com.backwards.colonyautopilot.api.MilitaryApi.CitizenOperation;
import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.MinimumStack;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.IDeliverymanRequestable;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.NoPrivateCrafterWorkerModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.entity.ai.minimal.EntityAISickTask.DiseaseState;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.mojang.logging.LogUtils;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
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

@GameTestHolder("colonyautopilot_cook_menu_care_guards")
@PrefixGameTestTemplate(false)
public final class CookMenuCareGuardGameTest {
   @GameTest(template = "colony", batch = "cook_menu_care_authority", timeoutTicks = 6000)
   public static void onlyUnfundedNativeMenuIntentMayCoexistWithCareUnderCurrentPlayerAndProviderAuthority(GameTestHelper test) {
      CookMenuCareGameTest.open(test, 20, 2, scene -> {
         try {
            authority(scene);
            test.succeed();
         } catch (Throwable error) {
            throw failed(error);
         }
      });
   }

   @GameTest(template = "colony", batch = "cook_menu_care_funded_custody", timeoutTicks = 6000)
   public static void fundedNativeMenuChildrenAndPhysicallyPaidCourierCargoStayUnavailableToPersonalCare(GameTestHelper test) {
      CookMenuCareGameTest.open(test, 21, 66, scene -> {
         try {
            funded(scene);
            test.succeed();
         } catch (Throwable error) {
            throw failed(error);
         }
      });
   }

   private static void authority(CookMenuCareGameTest.Scene s) throws Exception {
      forceHut(s);
      s.test
         .assertTrue(
            s.menu.getRequest().getClass() == MinimumStack.class
               && s.menu.getState() == RequestState.IN_PROGRESS
               && !s.menu.hasParent()
               && !s.menu.hasChildren()
               && s.menu.getDeliveries().isEmpty()
               && context(s) != null,
            "The real menu tick must leave an owned unfunded native MinimumStack and an otherwise eligible sick Cook"
         );
      MinimumStack demand = (MinimumStack)s.menu.getRequest();
      s.test
         .assertTrue(
            demand.getMinimumCount() == 1
               && demand.getCount() == 64
               && !demand.canBeResolvedByBuilding()
               && !demand.matchDamage()
               && demand.matchNBT()
               && demand.getResult().isEmpty()
               && count(s.source.getInventory()) == 2
               && count(s.rack.getInventory()) == 0
               && s.furnace.getItem(0).is(Items.POTATO)
               && s.furnace.getItem(0).getCount() == 4,
            "Use actual native restock semantics, two finite Warehouse remedies and four separate furnace inputs"
         );
      query(s, s.menu, new ItemStack(Items.POTATO), true, "The exact unpaid ordinary native menu intent");
      ItemStack named = new ItemStack(Items.POTATO);
      named.set(DataComponents.CUSTOM_NAME, Component.literal("Different owned ingredient"));
      query(s, s.menu, named, false, "Component-distinct ingredients cannot inherit the plain native menu exception");
      s.patient.setPaused(true);
      held(s, "Paused native Cook");
      s.patient.setPaused(false);
      NoPrivateCrafterWorkerModule workers = (NoPrivateCrafterWorkerModule)s.cook.getModule(BuildingModules.COOK_WORK);

      for (HiringMode mode : List.of(HiringMode.MANUAL, HiringMode.LOCKED)) {
         workers.setHiringMode(mode);
         s.test.assertTrue(workers.getHiringMode() == mode, "The real native employment mode must change before refusal");
         query(s, s.menu, new ItemStack(Items.POTATO), false, "Explicit native employment " + mode);
         held(s, "Explicit native employment " + mode);
      }

      workers.setHiringMode(HiringMode.AUTO);
      query(s, s.menu, new ItemStack(Items.POTATO), true, "Restored automatic native Cook employment");
      CookMenuCareGameTest.setting(s, "strategy.allowSpending", "false");
      held(s, "Withdrawn explicit spending delegation");
      CookMenuCareGameTest.setting(s, "strategy.allowSpending", "true");
      Object policy = method(MilitaryConsumerGameTest.class, "select", GameTestHelper.class, IColony.class, ServerPlayer.class)
         .invoke(null, s.test, s.colony, s.owner);
      Method person = method(policy.getClass(), "person", ICitizenData.class, Availability.class, boolean.class);
      person.invoke(policy, s.patient, Availability.EXPEDITION_RESERVED, false);
      method(policy.getClass(), "changed").invoke(policy);
      s.test
         .assertTrue(
            ProviderMilitary.changeHold(s.patient, CitizenOperation.ECONOMIC_WORK, null, s.cook.getID()) != null,
            "The selected real provider must reserve this actual Cook before the refusal control"
         );
      held(s, "Selected provider reservation");
      person.invoke(policy, s.patient, Availability.LOCAL_DEFENDER, true);
      method(policy.getClass(), "changed").invoke(policy);
      query(s, s.menu, new ItemStack(Items.POTATO), true, "Restored provider authority");
      IRequestManager manager = s.colony.getRequestManager();
      IToken<?> other = manager.createRequest(s.cook.getRequester(), new StackList(List.of(new ItemStack(Items.POTATO)), "Independent owned Potato demand", 1));
      method(AbstractBuilding.class, "addRequestToMaps", int.class, IToken.class, TypeToken.class).invoke(s.cook, -1, other, TypeToken.of(StackList.class));
      IRequest<?> unknown = manager.getRequestForToken(other);
      s.test
         .assertTrue(
            unknown != null && s.cook.getOpenRequests(-1).stream().anyMatch(request -> request == unknown),
            "The unrelated native demand must have a real manager and owner-map identity"
         );
      query(s, unknown, new ItemStack(Items.POTATO), false, "An unrelated native request cannot masquerade as menu replenishment");
      held(s, "Independent native owned ingredient demand");
      manager.updateRequestState(other, RequestState.CANCELLED);
      query(s, s.menu, new ItemStack(Items.POTATO), true, "Completing the unrelated guard restores the unchanged menu intent");
      RestaurantMenuModule menu = (RestaurantMenuModule)s.cook.getModule(BuildingModules.RESTAURANT_MENU);
      menu.removeMenuItem(new ItemStack(Items.BAKED_POTATO));
      s.test
         .assertTrue(
            menu.getMenu().stream().noneMatch(food -> food.getItemStack().is(Items.BAKED_POTATO))
               && s.menu.getState() == RequestState.IN_PROGRESS
               && s.cook.getOpenRequests(-1).stream().anyMatch(request -> request == s.menu),
            "The real menu withdrawal must remove the cooked choice while this original raw native demand remains open"
         );
      query(s, s.menu, new ItemStack(Items.POTATO), false, "A withdrawn native meal no longer identifies ordinary menu ingredients");
      held(s, "The remaining raw demand after actual player menu withdrawal");
      menu.addMenuItem(new ItemStack(Items.BAKED_POTATO));
      query(s, s.menu, new ItemStack(Items.POTATO), true, "Restoring the actual native menu restores only its unchanged unpaid intent");
      LogUtils.getLogger()
         .info(
            "[COOK MENU CARE GUARDS] PASS actual unfunded menu identity; components, pause, manual/locked employment, spending, provider, unrelated request and player menu withdrawal/restoration; all native custody unchanged"
         );
   }

   private static void funded(CookMenuCareGameTest.Scene s) throws Exception {
      forceHut(s);
      s.test
         .assertTrue(
            context(s) != null && s.menu.getRequest().getClass() == MinimumStack.class && s.menu.hasChildren(),
            "The actual menu tick must produce a funded native root while unrelated personal-care predicates remain eligible"
         );
      List<IRequest<?>> deliveries = descendants(s, s.menu).stream().filter(requestx -> requestx.getRequest() instanceof Delivery).toList();
      LogUtils.getLogger()
         .info(
            "[COOK MENU CARE GUARDS] Actual funded native children "
               + deliveries.stream().map(requestx -> requestx.getId() + "=" + ((Delivery)requestx.getRequest()).getStack().getCount()).toList()
         );
      s.test.assertTrue(!deliveries.isEmpty() && deliveries.size() <= 32, "The funded menu must have a bounded nonempty actual native Delivery tree");
      int allocated = 0;

      for (IRequest<?> child : deliveries) {
         Delivery route = (Delivery)child.getRequest();
         s.test
            .assertTrue(
               ItemStack.isSameItemSameComponents(route.getStack(), new ItemStack(Items.POTATO))
                  && route.getStack().getCount() > 0
                  && route.getStack().getCount() <= 64
                  && route.getStart().getDimension().equals(s.level.dimension())
                  && route.getStart().getInDimensionLocation().equals(s.source.getBlockPos())
                  && route.getTarget().getDimension().equals(s.level.dimension())
                  && route.getTarget().getInDimensionLocation().equals(s.cook.getID())
                  && child.hasParent(),
               "Every real funded child must own plain Potatoes from this actual source for this Restaurant"
            );
         allocated += route.getStack().getCount();
      }

      s.test
         .assertTrue(
            allocated == 64
               && s.menu.getDeliveries().stream().allMatch(item -> ItemStack.isSameItemSameComponents(item, new ItemStack(Items.POTATO)))
               && s.menu.getDeliveries().stream().mapToInt(ItemStack::getCount).sum() == 64,
            "The actual children and recorded native allocation must each total exactly64 Potatoes"
         );
      query(s, s.menu, new ItemStack(Items.POTATO), false, "A native menu with an actual funded child");

      for (IRequest<?> child : deliveries) {
         query(s, child, new ItemStack(Items.POTATO), false, "An allocated native Delivery is never an unfunded menu intent");
      }

      held(s, "An allocated native64-Potato menu batch");
      JobDeliveryman courierJob = (JobDeliveryman)s.courier.getJob();
      IRequest<IDeliverymanRequestable> request = courierJob.getCurrentTask();
      s.test
         .assertTrue(
            courierJob.getWorkerAI() != null && deliveries.stream().anyMatch(childx -> childx == request),
            "Declare actual native Courier claiming of one registered menu child before the paid-cargo observation"
         );
      Delivery route = (Delivery)request.getRequest();
      BlockPos start = route.getStart().getInDimensionLocation();
      s.carrier.setPos(Vec3.atBottomCenterOf(start.south()));
      s.carrier.setOnGround(true);
      int before = count(s.source.getInventory());
      s.test
         .assertTrue(before == 66 && count(s.courier.getInventory()) == 0, "Actual cargo starts empty while all66 source Potatoes remain physically present");
      Method prepare = method(((EntityAIWorkDeliveryman)courierJob.getWorkerAI()).getClass(), "prepareDelivery");
      NativeJob nativeCustody = (NativeJob)courierJob;

      for (int attempt = 0; attempt < 12 && !nativeCustody.colonyautopilot$mealCustody().ongoing().contains(request.getId()); attempt++) {
         prepare.invoke(courierJob.getWorkerAI());
      }

      NativeState paid = nativeCustody.colonyautopilot$mealCustody();
      int paidCount = 0;
      s.test
         .assertTrue(
            paid.ongoing().contains(request.getId()) && paid.legacyCount() == 0,
            "The selected actual menu child must acquire an explicit native paid-custody receipt"
         );

      for (IToken<?> token : paid.ongoing()) {
         IRequest<?> child = s.colony.getRequestManager().getRequestForToken(token);
         s.test.assertTrue(deliveries.stream().anyMatch(owned -> owned == child), "Every actual paid receipt must belong to this originally funded menu tree");
         paidCount += ((Delivery)child.getRequest()).getStack().getCount();
      }

      s.test
         .assertTrue(
            paidCount > 0
               && paidCount <= 64
               && count(s.courier.getInventory()) == paidCount
               && count(s.source.getInventory()) == before - paidCount
               && count(s.source.getInventory()) >= 2
               && count(s.rack.getInventory()) == 0
               && s.furnace.getItem(0).is(Items.POTATO)
               && s.furnace.getItem(0).getCount() == 4,
            "Native prepareDelivery must really debit exactly its paid menu cargo, retaining both remedies and four separate furnace inputs"
         );
      held(s, "Physically paid native Courier menu cargo of" + paidCount + " Potatoes");
      query(s, s.menu, new ItemStack(Items.POTATO), false, "A funded menu cannot become unfunded after native source withdrawal");
      LogUtils.getLogger()
         .info(
            "[COOK MENU CARE GUARDS] PASS real native menu allocation64 across "
               + deliveries.size()
               + " children; actual Warehouse debit and Courier paid cargo="
               + paidCount
               + "; all allocations retained, no medicine request or furnace-input theft"
         );
   }

   private static List<IRequest<?>> descendants(CookMenuCareGameTest.Scene s, IRequest<?> root) {
      ArrayDeque<IToken<?>> pending = new ArrayDeque<>();
      pending.addAll(root.getChildren());
      Set<IToken<?>> seen = new HashSet<>();
      ArrayList<IRequest<?>> result = new ArrayList<>();

      while (!pending.isEmpty()) {
         IToken<?> token = pending.removeFirst();
         s.test.assertTrue(seen.add(token) && seen.size() <= 32, "The actual menu request tree must be finite and acyclic");
         IRequest<?> request = s.colony.getRequestManager().getRequestForToken(token);
         s.test.assertTrue(request != null, "Every native child token must resolve to its registered request");
         result.add(request);
         pending.addAll(request.getChildren());
      }

      return List.copyOf(result);
   }

   private static void query(CookMenuCareGameTest.Scene s, IRequest<?> request, ItemStack item, boolean expected, String reason) throws Exception {
      Object live = context(s);
      s.test.assertTrue(live != null, reason + " must not be a vacuous unrelated-context refusal");
      CookMenuCareGuardGameTest.Custody before = snapshot(s);
      boolean actual = (Boolean)method(EarlyCitizenCare.class, "unfundedCookMenuDemand", live.getClass(), IRequest.class, ItemStack.class)
         .invoke(null, live, request, item);
      s.test.assertTrue(actual == expected, reason + ": actual=" + actual);
      s.test.assertTrue(before.equals(snapshot(s)), reason + " must only classify the existing native request and stock");
      identities(s);
   }

   private static void held(CookMenuCareGameTest.Scene s, String reason) throws Exception {
      forceHut(s);
      CookMenuCareGuardGameTest.Custody before = snapshot(s);
      IState result = EarlyCitizenCare.goToWorkHut(s.actor);
      s.test
         .assertTrue(
            result == null && before.equals(snapshot(s)),
            reason + " must not create a remedy request, debit any source, change cargo or alter native actor/task state: result=" + result
         );
      identities(s);
   }

   private static Object context(CookMenuCareGameTest.Scene s) throws Exception {
      return method(EarlyCitizenCare.class, "context", EntityCitizen.class).invoke(null, s.actor);
   }

   private static void identities(CookMenuCareGameTest.Scene s) {
      s.test
         .assertTrue(
            s.patient.getEntity().orElse(null) == s.actor
               && s.actor.getCitizenData() == s.patient
               && s.patient.getJob() == s.job
               && s.patient.getWorkBuilding() == s.cook
               && s.courier.getEntity().orElse(null) == s.carrier
               && s.courier.getJob() == s.courierJob
               && s.colony.getRequestManager().getRequestForToken(s.menu.getId()) == s.menu,
            "Every guard must preserve the exact original patients, native jobs and ordinary menu request identity"
         );
   }

   private static CookMenuCareGuardGameTest.Custody snapshot(CookMenuCareGameTest.Scene s) {
      ArrayList<Tag> furnace = new ArrayList<>();

      for (int slot = 0; slot < 3; slot++) {
         furnace.add(s.furnace.getItem(slot).saveOptional(s.level.registryAccess()).copy());
      }

      return new CookMenuCareGuardGameTest.Custody(
         ((CompoundTag)s.colony.getRequestManager().serializeNBT(s.level.registryAccess())).copy(),
         ((CompoundTag)s.patient.getJob().serializeNBT(s.level.registryAccess())).copy(),
         ((CompoundTag)s.courier.getJob().serializeNBT(s.level.registryAccess())).copy(),
         s.actor.getPersistentData().copy(),
         s.carrier.getPersistentData().copy(),
         inventory(s, s.patient.getInventory()),
         inventory(s, s.courier.getInventory()),
         inventory(s, s.source.getInventory()),
         inventory(s, s.rack.getInventory()),
         List.copyOf(furnace),
         s.actor.getCitizenAI().getState(),
         s.carrier.getCitizenAI().getState(),
         s.actor.position(),
         s.carrier.position(),
         s.patient.getSaturation(),
         s.courier.getSaturation(),
         s.patient.getCitizenDiseaseHandler().isSick()
      );
   }

   private static List<Tag> inventory(CookMenuCareGameTest.Scene s, IItemHandler inventory) {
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

   private static void forceHut(CookMenuCareGameTest.Scene s) {
      s.test
         .assertTrue(
            s.actor.getCitizenAI().checkTransition(new AITarget(s.actor.getCitizenAI().getState(), DiseaseState.GO_TO_HUT, 0))
               && s.actor.getCitizenAI().getState() == DiseaseState.GO_TO_HUT,
            "Explicit guard staging must use the actual native GO_TO_HUT state"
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
      LogUtils.getLogger().error("Native Cook menu-care guard failed", cause);
      return cause instanceof RuntimeException runtime ? runtime : new IllegalStateException("Native Cook menu-care guard failed: " + cause, cause);
   }

   private record Custody(
      CompoundTag requests,
      CompoundTag patientJob,
      CompoundTag courierJob,
      CompoundTag patientData,
      CompoundTag courierData,
      List<Tag> patientBag,
      List<Tag> courierBag,
      List<Tag> warehouse,
      List<Tag> restaurant,
      List<Tag> furnace,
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
