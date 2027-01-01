package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.DeliverymanAssignmentModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingDeliveryman;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import java.util.List;
import net.minecraft.world.item.ItemStack;

public final class CourierMealCustody {
   private CourierMealCustody() {
   }

   /** A queued collection does not own a meal when the courier is still empty-handed. */
   public static boolean emptyPickup(JobDeliveryman job) {
      return emptyQueueWork(job, false);
   }

   static boolean emptyQueueWork(JobDeliveryman job, boolean includeUncollected) {
      if (!(job instanceof NativeJob access)) { return false; }
      var person = job.getCitizen();
      if (person == null || person.getJob() != job || person.getInventory().getSlots() > 128) { return false; }
      for (int i = 0; i < person.getInventory().getSlots(); i++) {
         if (!person.getInventory().getStackInSlot(i).isEmpty()) { return false; }
      }
      try {
         var queue = job.getTaskQueue();
         var custody = access.colonyautopilot$mealCustody();
         if (queue.isEmpty() || queue.size() > 64 || custody == null || custody.legacyCount() != 0
               || custody.ongoing() == null || custody.ongoing().size() > 64) { return false; }
         var requests = person.getColony().getRequestManager();
         // A new pickup can coexist with an unrelated, deleted order.
         // Only the critical restaurant path may disregard these markers.
         for (var old : custody.ongoing()) {
            if (!includeUncollected || old == null || queue.contains(old)
                  || requests.getRequestForToken(old) != null) { return false; }
         }
         for (var token : queue) {
            var task = requests.getRequestForToken(token);
            if (task == null || !token.equals(task.getId())
                  || !(task.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup)
                     && !(includeUncollected && task.getRequest() instanceof Delivery)
                  || task.getState() != com.minecolonies.api.colony.requestsystem.request.RequestState.IN_PROGRESS) { return false; }
         }
         return true;
      } catch (RuntimeException unavailable) {
         return false;
      }
   }

   // This scope only covers the native restaurant query and withdrawal.
   // A missing delivery record must never make a carried item edible.
   private static final ThreadLocal<JobDeliveryman> SELECTING = new ThreadLocal<>();
   private record Plate(ItemStack stack, ItemStack sample, long expires, List<IToken<?>> queue, NativeState custody) {}
   private static final java.util.Map<JobDeliveryman, Plate> PAID = new java.util.WeakHashMap<>();

   public static <T> T restaurant(com.minecolonies.core.entity.citizen.EntityCitizen actor, java.util.function.Supplier<T> query) {
      var person = actor.getCitizenData();
      if (person == null || !(person.getJob() instanceof JobDeliveryman job)
            || person.getSaturation() > 2.5 || person.getInventory().getSlots() > 128) { return query.get(); }
      var prior = SELECTING.get();
      SELECTING.set(job);
      try { return query.get(); }
      finally {
         if (prior == null) { SELECTING.remove(); } else { SELECTING.set(prior); }
      }
   }

   private static boolean independent(JobDeliveryman job, NativeState state, ItemStack food) {
      if (state.legacyCount() != 0 || state.ongoing().size() > 64 || job.getTaskQueue().size() > 64) { return false; }
      var person = job.getCitizen();
      var bag = person.getInventory();
      if (bag.getSlots() > 128 || person.getSaturation() > 2.5) { return false; }
      ItemStack only = ItemStack.EMPTY;
      for (int i = 0; i < bag.getSlots(); i++) {
         ItemStack stack = bag.getStackInSlot(i);
         if (stack.isEmpty()) { continue; }
         if (!only.isEmpty() || stack.getCount() != 1) { return false; }
         only = stack;
      }
      if (only.isEmpty()) { return SELECTING.get() == job; }
      var plate = PAID.get(job);
      return plate != null && plate.stack() == only && ItemStack.matches(only, plate.sample())
            && ItemStack.isSameItemSameComponents(only, food) && plate.custody().equals(state)
            && plate.queue().equals(job.getTaskQueue()) && person.getColony().getWorld().getGameTime() <= plate.expires();
   }

   public record Debit(JobDeliveryman job, NativeState state, List<IToken<?>> queue,
         net.neoforged.neoforge.items.IItemHandler kitchen, ItemStack meal, long before) {
      public void finish() {
         if (count(kitchen, meal) != before - 1 || !(job instanceof NativeJob access)
               || !state.equals(access.colonyautopilot$mealCustody()) || !queue.equals(job.getTaskQueue())) { return; }
         var bag = job.getCitizen().getInventory();
         ItemStack paid = ItemStack.EMPTY;
         for (int i = 0; i < bag.getSlots(); i++) {
            var held = bag.getStackInSlot(i);
            if (held.isEmpty()) { continue; }
            if (!paid.isEmpty() || !ItemStack.matches(held, meal)) { return; }
            paid = held;
         }
         if (!paid.isEmpty()) {
            PAID.put(job, new Plate(paid, meal, job.getCitizen().getColony().getWorld().getGameTime() + 1200L, queue, state));
         }
      }
   }

   private static long count(net.neoforged.neoforge.items.IItemHandler stock, ItemStack food) {
      if (stock == null || stock.getSlots() > 4096) { return -1; }
      long total = 0;
      for (int i = 0; i < stock.getSlots(); i++) {
         var stack = stock.getStackInSlot(i);
         if (ItemStack.isSameItemSameComponents(stack, food)) { total += stack.getCount(); }
      }
      return total;
   }

   public static Debit beforeMeal(com.minecolonies.core.entity.citizen.EntityCitizen actor,
         com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook cook, ItemStack food) {
      var job = SELECTING.get();
      if (job == null || job.getCitizen() != actor.getCitizenData() || !(job instanceof NativeJob access)) { return null; }
      var state = access.colonyautopilot$mealCustody();
      if (state.ongoing().isEmpty() || !independent(job, state, food)
            || !NativeDiningRations.criticalCourier(actor, cook.getID())) { return null; }
      var kitchen = cook.getItemHandlerCap();
      long before = count(kitchen, food);
      return before > 0 ? new Debit(job, state, List.copyOf(job.getTaskQueue()), kitchen, food.copyWithCount(1), before) : null;
   }

   public static boolean protects(BuildingDeliveryman hut, ItemStack food) {
      DeliverymanAssignmentModule workers = (DeliverymanAssignmentModule)hut.getModule(BuildingModules.COURIER_WORK);
      if (workers == null) {
         return true;
      }

      for (ICitizenData resident : workers.getAssignedCitizen()) {
         if (!(resident.getJob() instanceof JobDeliveryman job) || protects(job, food)) {
            return true;
         }
      }

      return false;
   }

   private static boolean protects(JobDeliveryman job, ItemStack food) {
      if (job instanceof CourierMealCustody.NativeJob access) {
         try {
            CourierMealCustody.NativeState custody = access.colonyautopilot$mealCustody();
            if (custody != null && custody.ongoing() != null && custody.legacyCount() >= 0) {
               IRequestManager requests = job.getCitizen().getColony().getRequestManager();

               for (IToken<?> token : custody.ongoing()) {
                  IRequest<?> request = requests.getRequestForToken(token);
                  if (request == null && token != null && !job.getTaskQueue().contains(token) && independent(job, custody, food)) {
                     continue;
                  }
                  if (request == null || !(request.getRequest() instanceof Delivery delivery)) {
                     return true;
                  }

                  if (ItemStack.isSameItem(food, delivery.getStack())) {
                     return true;
                  }
               }

               boolean knownLegacyDelivery = false;

               for (IToken<?> token : job.getTaskQueue()) {
                  IRequest<?> request = requests.getRequestForToken(token);
                  if (request == null) {
                     return true;
                  }

                  if (custody.legacyCount() > 0 && request.getRequest() instanceof Delivery delivery) {
                     knownLegacyDelivery = true;
                     if (ItemStack.isSameItem(food, delivery.getStack())) {
                        return true;
                     }
                  }
               }

               return custody.legacyCount() > 0 && !knownLegacyDelivery;
            } else {
               return true;
            }
         } catch (RuntimeException unavailable) {
            return true;
         }
      } else {
         return true;
      }
   }

   public interface NativeJob {
      CourierMealCustody.NativeState colonyautopilot$mealCustody();
      default ItemStack colonyautopilot$observedParcel(IToken<?> token) { return ItemStack.EMPTY; }
   }

   public record NativeState(List<IToken<?>> ongoing, int legacyCount) {
   }
}
