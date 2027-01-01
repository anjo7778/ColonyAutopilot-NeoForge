package fixture;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.entity.pathfinding.IStuckHandler;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.core.entity.pathfinding.navigation.MinecoloniesAdvancedPathNavigate;
import com.minecolonies.core.entity.pathfinding.navigation.PathingStuckHandler;
import com.mojang.logging.LogUtils;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Map.Entry;
import java.util.function.Consumer;
import java.util.zip.GZIPOutputStream;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

final class FoundingMovementAudit {
   private final GameTestHelper test;
   private final IColony colony;
   private final Map<Integer, FoundingMovementAudit.Sample> samples = new HashMap<>();
   private final Map<AbstractEntityCitizen, IStuckHandler<?>> handlers = new IdentityHashMap<>();
   private final Map<Integer, Double> walked = new HashMap<>();
   private BufferedWriter trace;
   private Path tracePath;
   private boolean finished;
   private long observations;
   private long inventoryObservations;
   private long gaps;
   private int replacements;
   private long nativeSeatMounts;
   private long nativeBedWakes;
   private long nativeBedEntries;
   private double maximumStep;
   private double maximumHorizontalStep;
   private Consumer<FoundingMovementAudit> observedTick;

   private FoundingMovementAudit(GameTestHelper test, IColony colony) {
      this.test = test;
      this.colony = colony;
   }

   static FoundingMovementAudit start(GameTestHelper test, IColony colony, boolean enabled) {
      return start(test, colony, enabled, "");
   }

   static FoundingMovementAudit start(GameTestHelper test, IColony colony, boolean enabled, String traceSuffix) {
      if (traceSuffix != null && traceSuffix.length() <= 64 && traceSuffix.matches("[a-z0-9-]*")) {
         FoundingMovementAudit audit = new FoundingMovementAudit(test, colony);
         if (!enabled) {
            audit.finished = true;
            return audit;
         }

         try {
            Path report = Path.of(System.getProperty("colonyautopilot.gameTestReport", "founding.xml")).toAbsolutePath();
            audit.tracePath = report.resolveSibling(
               report.getFileName().toString().replaceFirst("\\.xml$", "")
                  + (traceSuffix.isEmpty() ? "" : "-" + traceSuffix)
                  + "-colony-"
                  + colony.getID()
                  + "-movement.tsv.gz"
            );
            Files.createDirectories(audit.tracePath.getParent());
            audit.trace = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(audit.tracePath), true), StandardCharsets.UTF_8));
            audit.trace.write("tick\tcitizen\tentity\tx\ty\tz\tdx\tdy\tdz\tprevious_vy\tcargo\tnative_seat_mount\tnative_bed_wake\tnative_bed_entry\toverhaul_seat_exit\n");
            Runtime.getRuntime().addShutdownHook(new Thread(audit::closeQuietly, "founding-movement-trace"));
            LogUtils.getLogger()
               .info("FOUNDING_MOVEMENT start colony={} native goal teleport=false native step teleport=0 trace={}", colony.getID(), audit.tracePath);
            test.runAfterDelay(1L, audit::tick);
         } catch (IOException failure) {
            test.fail("Could not create founding movement trace: " + failure);
         }

         return audit;
      } else {
         throw new IllegalArgumentException("Use a short lowercase fixture trace suffix");
      }
   }

   private void tick() {
      if (!this.finished) {
         try {
            this.capture(false);
            if (this.observedTick != null && !this.finished) {
               this.observedTick.accept(this);
            }

            if (!this.finished) {
               this.test.runAfterDelay(1L, this::tick);
            }
         } catch (IOException failure) {
            this.fail("Could not record founding movement: " + failure);
         }
      }
   }

   void onObservedTick(Consumer<FoundingMovementAudit> observer) {
      if (this.observedTick != null) {
         throw new IllegalStateException("A movement audit already has its per-tick observer");
      }

      this.observedTick = observer;
   }

   private void capture(boolean finalCapture) throws IOException {
      long now = this.test.getLevel().getGameTime();
      HashSet<Integer> observed = new HashSet<>();

      for (ICitizenData citizen : this.colony.getCitizenManager().getCitizens()) {
         AbstractEntityCitizen actor = (AbstractEntityCitizen)citizen.getEntity().orElse(null);
         if (actor != null && actor.isAlive()) {
            observed.add(citizen.getId());
            if (!(actor.getNavigation() instanceof MinecoloniesAdvancedPathNavigate navigator)) {
               this.fail("Unsupported native navigator for citizen " + citizen.getId());
               return;
            }

            if (!this.handlers.containsKey(actor)) {
               PathingStuckHandler<MinecoloniesAdvancedPathNavigate> handler = PathingStuckHandler.createStuckHandler();
               navigator.setStuckHandler(handler);
               this.handlers.put(actor, handler);
               LogUtils.getLogger()
                  .info("FOUNDING_MOVEMENT disabled native teleport citizen={} entity={} at={}", new Object[]{citizen.getId(), actor.getId(), actor.position()});
            }

            if (navigator.getStuckHandler() != this.handlers.get(actor)) {
               this.fail("Native stuck handler was replaced during movement audit for citizen " + citizen.getId());
               return;
            }

            Vec3 current = actor.position();
            String cargo = cargo(citizen);
            FoundingMovementAudit.Sample previous = this.samples.get(citizen.getId());
            Vec3 delta = Vec3.ZERO;
            double previousVelocity = 0.0;
            boolean seatExit = false;
            boolean nativeSeatMount = false;
            boolean nativeBedWake = false;
            boolean nativeBedEntry = false;
            if (previous != null && previous.entity() == actor) {
               if (now == previous.tick()) {
                  continue;
               }

               if (now != previous.tick() + 1L) {
                  this.gaps++;
                  this.fail("Movement observation gap for citizen " + citizen.getId() + " from " + previous.tick() + " to " + now);
                  return;
               }

               delta = current.subtract(previous.position());
               previousVelocity = previous.velocity().y;
               double horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
               this.maximumStep = Math.max(this.maximumStep, delta.length());
               this.maximumHorizontalStep = Math.max(this.maximumHorizontalStep, horizontal);
               nativeSeatMount = NativeSeatingObservation.consumeMount(actor, previous.position(), previous.velocity(), now);
               nativeBedEntry = NativeBedObservation.consumeEntry(actor, previous.position(), previous.velocity(), now);
               nativeBedWake = NativeBedObservation.consumeWake(actor, previous.position(), previous.velocity(), now);
               seatExit = NativeSeatingObservation.consumeExit(actor, previous.position(), previous.velocity(), now);
               if (seatExit) {
                  LogUtils.getLogger().info("FOUNDING_MOVEMENT observed local Overhaul seat exit citizen={} tick={} delta={}", citizen.getId(), now, delta);
               } else if (nativeSeatMount) {
                  this.nativeSeatMounts++;
               } else if (nativeBedWake) {
                  this.nativeBedWakes++;
               } else if (nativeBedEntry) {
                  this.nativeBedEntries++;
               } else {
                  this.walked.merge(citizen.getId(), delta.length(), Double::sum);
               }

               if (!seatExit && !nativeSeatMount && !nativeBedWake && !nativeBedEntry && !ordinaryStep(delta, previousVelocity)) {
                  this.write(now, citizen, actor, current, delta, previousVelocity, cargo, false, false, false, false);
                  this.fail(
                     "Unexplained movement jump citizen="
                        + citizen.getId()
                        + " from="
                        + previous.position()
                        + " to="
                        + current
                        + " previousVelocity="
                        + previous.velocity()
                        + " priorCargo="
                        + previous.cargo()
                        + " cargo="
                        + cargo
                  );
                  return;
               }
            } else if (previous != null) {
               this.replacements++;
               this.fail("Citizen entity was replaced during strict movement audit: " + citizen.getId());
               return;
            }

            this.samples.put(citizen.getId(), new FoundingMovementAudit.Sample(actor, current, actor.getDeltaMovement(), now, cargo));
            this.observations++;
            if (!cargo.isEmpty()) {
               this.inventoryObservations++;
            }

            this.write(now, citizen, actor, current, delta, previousVelocity, cargo, nativeSeatMount, nativeBedWake, nativeBedEntry, seatExit);
         } else if (finalCapture) {
            this.fail("Native citizen has no living final movement observation: " + citizen.getId());
         }
      }

      if (finalCapture) {
         if (this.samples.isEmpty()) {
            this.fail("Strict founding movement audit observed no native citizens");
         }

         for (Entry<Integer, FoundingMovementAudit.Sample> entry : this.samples.entrySet()) {
            if (!observed.contains(entry.getKey()) || entry.getValue().tick() != now || !entry.getValue().entity().isAlive()) {
               this.fail("Incomplete final movement coverage for native citizen " + entry.getKey() + " at tick " + now);
               return;
            }
         }
      }

      if (now % 200L == 0L) {
         this.trace.flush();
      }
   }

   private void write(
      long now,
      ICitizenData citizen,
      AbstractEntityCitizen actor,
      Vec3 current,
      Vec3 delta,
      double previousVelocity,
      String cargo,
      boolean nativeSeatMount,
      boolean nativeBedWake,
      boolean nativeBedEntry,
      boolean seatExit
   ) throws IOException {
      this.trace
         .write(
            now
               + "\t"
               + citizen.getId()
               + "\t"
               + actor.getId()
               + "\t"
               + current.x
               + "\t"
               + current.y
               + "\t"
               + current.z
               + "\t"
               + delta.x
               + "\t"
               + delta.y
               + "\t"
               + delta.z
               + "\t"
               + previousVelocity
               + "\t"
               + cargo
               + "\t"
               + nativeSeatMount
               + "\t"
               + nativeBedWake
               + "\t"
               + nativeBedEntry
               + "\t"
               + seatExit
               + "\n"
         );
   }

   static boolean ordinaryStep(Vec3 delta, double previousVelocity) {
      return delta.horizontalDistance() <= 1.5 && delta.y <= 1.5 && delta.y >= -Math.max(1.5, Math.abs(previousVelocity) + 0.25);
   }

   long nativeSeatMounts() {
      return this.nativeSeatMounts;
   }

   long nativeBedWakes() {
      return this.nativeBedWakes;
   }

   long nativeBedEntries() {
      return this.nativeBedEntries;
   }

   private static String cargo(ICitizenData citizen) {
      StringBuilder items = new StringBuilder();
      InventoryCitizen inventory = citizen.getInventory();

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         ItemStack stack = inventory.getStackInSlot(slot);
         if (!stack.isEmpty()) {
            if (!items.isEmpty()) {
               items.append(';');
            }

            items.append(slot).append(':').append(BuiltInRegistries.ITEM.getKey(stack.getItem())).append('*').append(stack.getCount());
            if (stack.isDamageableItem()) {
               items.append("@damage=").append(stack.getDamageValue());
            }
         }
      }

      return items.toString();
   }

   private void fail(String message) {
      this.complete();
      this.test.fail(message);
   }

   void finish() {
      if (!this.finished) {
         try {
            this.capture(true);
         } catch (IOException failure) {
            this.fail("Could not record final founding movement: " + failure);
            return;
         }

         this.complete();
      }
   }

   private void complete() {
      if (!this.finished) {
         this.finished = true;
         this.closeQuietly();
         LogUtils.getLogger()
            .info(
               "FOUNDING_MOVEMENT complete colony={} citizens={} observations={} inventoryObservations={} gaps={} replacements={} maxStep={} maxHorizontalStep={} walked={} nativeSeatMounts={} nativeBedWakes={} nativeBedEntries={} trace={}",
               new Object[]{
                  this.colony.getID(),
                  this.samples.size(),
                  this.observations,
                  this.inventoryObservations,
                  this.gaps,
                  this.replacements,
                  this.maximumStep,
                  this.maximumHorizontalStep,
                  this.walked,
                  this.nativeSeatMounts,
                  this.nativeBedWakes,
                  this.nativeBedEntries,
                  this.tracePath
               }
            );
      }
   }

   private synchronized void closeQuietly() {
      if (this.trace != null) {
         try {
            this.trace.close();
         } catch (IOException failure) {
            LogUtils.getLogger().warn("Could not close founding movement trace", failure);
         }

         this.trace = null;
      }
   }

   private record Sample(AbstractEntityCitizen entity, Vec3 position, Vec3 velocity, long tick, String cargo) {
   }
}
