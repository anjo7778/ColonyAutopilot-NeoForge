package fixture;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.jobs.JobCook;
import com.mojang.logging.LogUtils;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.IItemHandler;

public final class NativeCookObservation {
   private static final Map<IColony, NativeCookObservation.Tally> COUNTS = new WeakHashMap<>();

   private NativeCookObservation() {
   }

   public static void reset(IColony colony) {
      COUNTS.remove(colony);
   }

   public static NativeCookObservation.Tally tally(IColony colony) {
      return COUNTS.getOrDefault(colony, new NativeCookObservation.Tally(0L, 0L, 0L));
   }

   public static NativeCookObservation.Witness begin(AbstractEntityCitizen cook, AbstractEntityCitizen diner, Object ai) {
      return valid(cook, diner, ai) && cook.level() instanceof ServerLevel level
         ? new NativeCookObservation.Witness(
            cook,
            diner,
            ai,
            cook.getCitizenData().getColony(),
            level.getGameTime(),
            potatoes(cook.getInventoryCitizen()),
            potatoes(diner.getInventoryCitizen()),
            diner.getCitizenData().getSaturation(),
            !diner.getInventoryCitizen().hasSpace()
         )
         : null;
   }

   public static void finished(NativeCookObservation.Witness witness) {
      if (witness != null) {
         AbstractEntityCitizen cook = witness.cook();
         AbstractEntityCitizen diner = witness.diner();
         if (valid(cook, diner, witness.ai()) && cook.level().getGameTime() == witness.tick() && cook.getCitizenData().getColony() == witness.colony()) {
            int removed = witness.source() - potatoes(cook.getInventoryCitizen());
            int received = potatoes(diner.getInventoryCitizen()) - witness.target();
            if (removed != 0 || received != 0) {
               boolean transferred = removed > 0 && received == removed;
               boolean directlyFed = removed > 0 && received == 0 && witness.full() && diner.getCitizenData().getSaturation() > witness.saturation();
               NativeCookObservation.Tally before = tally(witness.colony());
               NativeCookObservation.Tally after = new NativeCookObservation.Tally(
                  before.transferred() + (transferred ? removed : 0),
                  before.directlyFed() + (directlyFed ? removed : 0),
                  before.invalid() + (!transferred && !directlyFed ? 1 : 0)
               );
               COUNTS.put(witness.colony(), after);
               LogUtils.getLogger()
                  .info(
                     "[NATIVE COOK OBSERVATION] colony={} tick={} cook={} diner={} sourceDelta={} targetDelta={} saturationDelta={} transferred={} directlyFed={} invalid={}",
                     new Object[]{
                        witness.colony().getID(),
                        witness.tick(),
                        cook.getCivilianID(),
                        diner.getCivilianID(),
                        removed,
                        received,
                        diner.getCitizenData().getSaturation() - witness.saturation(),
                        transferred,
                        directlyFed,
                        after.invalid()
                     }
                  );
            }
         }
      }
   }

   private static boolean valid(AbstractEntityCitizen cook, AbstractEntityCitizen diner, Object ai) {
      if (cook != null
         && diner != null
         && cook != diner
         && cook.isAlive()
         && diner.isAlive()
         && cook.level() == diner.level()
         && cook.getCitizenData() != null
         && diner.getCitizenData() != null) {
         ICitizenData worker = cook.getCitizenData();
         ICitizenData customer = diner.getCitizenData();
         IColony colony = worker.getColony();
         return colony != null
            && customer.getColony() == colony
            && worker.getEntity().orElse(null) == cook
            && customer.getEntity().orElse(null) == diner
            && colony.getCitizenManager().getCitizens().contains(worker)
            && colony.getCitizenManager().getCitizens().contains(customer)
            && worker.getWorkBuilding() instanceof BuildingCook restaurant
            && restaurant.isBuilt()
            && colony.getServerBuildingManager().getBuilding(restaurant.getID()) == restaurant
            && restaurant.getAllAssignedCitizen().contains(worker)
            && worker.getJob() instanceof JobCook job
            && job.getWorkerAI() == ai;
      } else {
         return false;
      }
   }

   private static int potatoes(IItemHandler inventory) {
      ItemStack sample = new ItemStack(Items.BAKED_POTATO);
      int count = 0;

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         ItemStack stack = inventory.getStackInSlot(slot);
         if (ItemStack.isSameItemSameComponents(stack, sample)) {
            count += stack.getCount();
         }
      }

      return count;
   }

   public record Tally(long transferred, long directlyFed, long invalid) {
      public long served() {
         return this.transferred + this.directlyFed;
      }
   }

   public record Witness(
      AbstractEntityCitizen cook, AbstractEntityCitizen diner, Object ai, IColony colony, long tick, int source, int target, double saturation, boolean full
   ) {
   }
}
