package fixture;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.entity.pathfinding.navigation.AbstractAdvancedPathNavigate;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.logging.LogUtils;
import java.io.BufferedWriter;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;

public final class PreparedConstructionObservation {
   public static final String PROPERTY = "colonyautopilot.fixture.constructionObservation";
   private static final int MAX_RECORDS = 20000;
   private static final int MAX_EVENTS = 256;
   private static final int MAX_SLOTS = 128;
   private static final int MAX_TEXT = 512;
   private static final int MAX_LINE_BYTES = 65536;
   private static final long MAX_BYTES = 67108864L;
   private static final Gson JSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();
   private static final Map<String, Field> FIELDS = new HashMap<>();
   private static final ThreadLocal<PreparedConstructionObservation.Frame> CURRENT = new ThreadLocal<>();
   private static PreparedConstructionObservation.Session active;

   private PreparedConstructionObservation() {
   }

   static void start(GameTestHelper test, IColony colony, boolean growth) {
      if (growth && Boolean.getBoolean("colonyautopilot.fixture.constructionObservation")) {
         try {
            if (active != null) {
               active.close("replaced fixture scope");
            }

            Path report = Path.of(System.getProperty("colonyautopilot.gameTestReport", "prepared.xml")).toAbsolutePath();
            Path path = report.resolveSibling(report.getFileName().toString().replaceFirst("\\.xml$", "") + "-prepared-construction.jsonl");
            Files.createDirectories(path.getParent());
            final PreparedConstructionObservation.Session session = new PreparedConstructionObservation.Session(colony, test.getLevel(), path);
            active = session;
            session.write(
               row(
                  "kind",
                  "start",
                  "tick",
                  test.getLevel().getGameTime(),
                  "colony",
                  colony.getID(),
                  "property",
                  "colonyautopilot.fixture.constructionObservation",
                  "scope",
                  "whole prepared growth; exact colony/world object identity",
                  "maxRecords",
                  20000,
                  "maxBytes",
                  67108864L,
                  "maxEventsPerProcure",
                  256,
                  "maxSlotsPerInventory",
                  128,
                  "passive",
                  true,
                  "extraProductionCalls",
                  false,
                  "gameStateWrites",
                  false
               )
            );
            session.flush();
            test.testInfo.addListener(new GameTestListener() {
               public void testStructureLoaded(GameTestInfo info) {
               }

               public void testPassed(GameTestInfo info, GameTestRunner runner) {
                  session.close("passed");
               }

               public void testFailed(GameTestInfo info, GameTestRunner runner) {
                  session.close("failed");
               }

               public void testAddedForRerun(GameTestInfo before, GameTestInfo after, GameTestRunner runner) {
                  session.close("rerun");
               }
            });
            Runtime.getRuntime().addShutdownHook(new Thread(() -> session.close("shutdown"), "prepared-construction-observer"));
            LogUtils.getLogger().info("PREPARED_CONSTRUCTION_OBSERVATION enabled colony={} trace={}", colony.getID(), path);
         } catch (IOException failure) {
            LogUtils.getLogger().warn("PREPARED_CONSTRUCTION_OBSERVATION could not start", failure);
         }
      }
   }

   public static void procureEntered(IColony colony, ServerLevel level, ItemStack wanted, Object preparation) {
      PreparedConstructionObservation.Session session = active;
      if (session != null) {
         PreparedConstructionObservation.Frame parent = CURRENT.get();
         if (parent != null && parent.tick != level.getGameTime()) {
            session.errors++;
            parent = null;
            CURRENT.remove();
         }

         PreparedConstructionObservation.Frame frame = new PreparedConstructionObservation.Frame(session, parent, colony, level, wanted, preparation != null);
         CURRENT.set(frame);
         if (frame.capture) {
            session.procures++;
         }
      }
   }

   public static void procureReturned(IColony colony, ServerLevel level, ItemStack wanted, String result) {
      PreparedConstructionObservation.Frame frame = CURRENT.get();
      if (frame != null) {
         if (frame.colony == colony && frame.level == level && frame.wanted == wanted) {
            if (frame.parent == null) {
               CURRENT.remove();
            } else {
               CURRENT.set(frame.parent);
            }

            if (frame.capture && active == frame.session) {
               frame.session
                  .write(
                     row(
                        "kind",
                        "procure",
                        "tick",
                        frame.tick,
                        "invocation",
                        frame.id,
                        "wanted",
                        item(wanted),
                        "preparedMaterial",
                        frame.prepared,
                        "events",
                        frame.events,
                        "droppedEvents",
                        frame.dropped,
                        "result",
                        text(result)
                     )
                  );
            }
         } else {
            frame.session.errors++;
            CURRENT.remove();
         }
      }
   }

   public static void preflight(IColony colony, ServerLevel level, BlockPos site, String pack, String blueprint, Block hut, String result) {
      PreparedConstructionObservation.Session s = active;
      if (s != null && s.colony == colony && s.level == level && hut == ModBlocks.blockHutUniversity) {
         s.preflights++;
         s.write(
            row("kind", "preflight", "tick", level.getGameTime(), "site", pos(site), "pack", text(pack), "blueprint", text(blueprint), "result", text(result))
         );
      }
   }

   public static void placement(IColony colony, ServerLevel level, BlockPos site, Block hut, String result) {
      PreparedConstructionObservation.Session s = active;
      if (s != null && s.colony == colony && s.level == level && hut == ModBlocks.blockHutUniversity) {
         s.placements++;
         s.write(row("kind", "paid-placement", "tick", level.getGameTime(), "site", pos(site), "result", text(result)));
      }
   }

   public static void station(IBuilding owner, TileEntityRack rack, Object result) {
      capture(f -> {
         Map<String, Object> value = row("owner", building(owner), "rack", pos(rack.getBlockPos()), "admitted", result != null);
         if (result != null) {
            value.put("table", pos((BlockPos)field(result, "table")));
            value.put("stand", pos((BlockPos)field(result, "stand")));
            value.put("stock", inventory(rack.getInventory()));
            f.inventories.put(rack.getInventory(), pos(rack.getBlockPos()));
         }

         f.add("station", value);
      });
   }

   public static void availability(ICitizenData person, String reason) {
      capture(f -> {
         Map<String, Object> value = person(person);
         value.put("reason", text(reason));
         if (reason == null) {
            AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElse(null);
            f.remember(actor);
            value.put("actor", actor(actor));
         }

         f.add("worker-availability", value);
      });
   }

   public static void workers(List<AbstractEntityCitizen> result) {
      capture(f -> {
         ArrayList<Integer> ids = new ArrayList<>();

         for (AbstractEntityCitizen actor : result.stream().limit(64L).toList()) {
            ids.add(actor.getCivilianID());
            f.remember(actor);
         }

         f.add("workers-result", row("count", result.size(), "citizens", ids, "truncated", result.size() > 64));
      });
   }

   public static void serves(AbstractEntityCitizen worker, IBuilding owner, boolean result) {
      capture(f -> {
         f.remember(worker);
         f.add("serves", row("citizen", worker.getCivilianID(), "owner", building(owner), "result", result));
      });
   }

   public static void builder(ICitizenData worker, IBuilding owner, boolean result) {
      capture(f -> f.add("builder-availability", row("citizen", worker.getId(), "owner", building(owner), "result", result)));
   }

   public static void reach(AbstractEntityCitizen worker, BlockPos target, boolean result) {
      capture(f -> {
         f.remember(worker);
         f.add("reach", row("citizen", worker.getCivilianID(), "target", pos(target), "result", result, "actor", actor(worker)));
      });
   }

   public static void validStation(Object station, AbstractEntityCitizen worker, boolean prepared, boolean result) {
      capture(
         f -> f.add(
            "station-validation",
            row(
               "owner",
               building((IBuilding)field(station, "owner")),
               "rack",
               pos(((TileEntityRack)field(station, "rack")).getBlockPos()),
               "table",
               pos((BlockPos)field(station, "table")),
               "stand",
               pos((BlockPos)field(station, "stand")),
               "citizen",
               worker == null ? null : worker.getCivilianID(),
               "preparedMaterial",
               prepared,
               "result",
               result
            )
         )
      );
   }

   public static void plan(Object search, Object before, ItemStack wanted, int depth, Object result) {
      if (depth == 0) {
         capture(
            f -> {
               ArrayList<Object> outputs = new ArrayList<>();
               if (result != null) {
                  for (Object step : ((List)field(result, "steps")).stream().limit(12L).toList()) {
                     outputs.add(item((ItemStack)field(step, "result")));
                  }
               }

               ArrayList<Object> missing = new ArrayList<>();

               for (Object stack : ((Map)field(search, "missing")).values().stream().limit(16L).toList()) {
                  missing.add(item((ItemStack)stack));
               }

               f.add(
                  "plan",
                  row(
                     "rack",
                     f.inventories.get(field(before, "policy")),
                     "wanted",
                     item(wanted),
                     "searchReturned",
                     result != null,
                     "funded",
                     result != null && !outputs.isEmpty(),
                     "steps",
                     outputs,
                     "missing",
                     missing,
                     "localBefore",
                     stacks((ItemStack[])field(before, "slots"))
                  )
               );
            }
         );
      }
   }

   public static void committed(Object trial, IItemHandler rack, Object step, boolean result) {
      capture(
         f -> f.add(
            "commit",
            row(
               "rack",
               f.inventories.get(rack),
               "result",
               result,
               "output",
               item((ItemStack)field(step, "result")),
               "localBefore",
               stacks((ItemStack[])field(trial, "slots")),
               "actualAfter",
               inventory(rack)
            )
         )
      );
   }

   public static void movementCall(AbstractAdvancedPathNavigate navigation, double x, double y, double z, Boolean result) {
      capture(
         f -> {
            AbstractEntityCitizen actor = f.navigators.get(navigation);
            f.add(
               result == null ? "move-enter" : "move-return",
               row("citizen", actor == null ? null : actor.getCivilianID(), "target", List.of(x, y, z), "accepted", result, "actor", actor(actor))
            );
         }
      );
   }

   public static void navigationDone(AbstractAdvancedPathNavigate navigation, boolean result) {
      capture(f -> {
         AbstractEntityCitizen actor = f.navigators.get(navigation);
         f.add("native-navigation-done", row("citizen", actor == null ? null : actor.getCivilianID(), "result", result));
      });
   }

   private static void capture(Consumer<PreparedConstructionObservation.Frame> action) {
      PreparedConstructionObservation.Frame f = CURRENT.get();
      if (f != null && f.capture && active == f.session && !f.session.closed && f.tick == f.level.getGameTime()) {
         if (!f.session.capped && f.events.size() < 256) {
            try {
               action.accept(f);
            } catch (RuntimeException failure) {
               f.session.errors++;
               f.add("observer-error", row("type", failure.getClass().getSimpleName(), "message", text(failure.getMessage())));
               if (f.session.errors == 1L) {
                  LogUtils.getLogger().warn("PREPARED_CONSTRUCTION_OBSERVATION capture error", failure);
               }
            }
         } else {
            f.dropped++;
            f.session.droppedEvents++;
         }
      }
   }

   private static Map<String, Object> person(ICitizenData person) {
      return row(
         "citizen",
         person.getId(),
         "food",
         person.getSaturation(),
         "child",
         person.isChild(),
         "paused",
         person.isPaused(),
         "asleep",
         person.isAsleep(),
         "jobStatus",
         String.valueOf(person.getJobStatus()),
         "job",
         person.getJob() == null ? null : person.getJob().getClass().getSimpleName(),
         "workplace",
         building(person.getWorkBuilding())
      );
   }

   private static Object actor(AbstractEntityCitizen actor) {
      if (actor == null) {
         return null;
      }

      Vec3 p = actor.position();
      Vec3 eye = actor.getEyePosition();
      AbstractAdvancedPathNavigate nav = actor.getNavigation();
      Map<String, Object> value = person(actor.getCitizenData());
      value.put("entity", actor.getId());
      value.put("uuid", actor.getUUID().toString());
      value.put("position", List.of(p.x, p.y, p.z));
      value.put("eye", List.of(eye.x, eye.y, eye.z));
      value.put("navTarget", pos(nav.getTargetPos()));
      value.put("pathEnd", nav.getPath() == null ? null : pos(nav.getPath().getTarget()));
      value.put("nativeAi", actor instanceof EntityCitizen citizen ? String.valueOf(citizen.getCitizenAI().getState()) : null);
      return value;
   }

   private static Object building(IBuilding building) {
      return building == null
         ? null
         : row("position", pos(building.getID()), "type", building.getClass().getSimpleName(), "level", building.getBuildingLevel());
   }

   private static Object item(ItemStack stack) {
      return stack != null && !stack.isEmpty()
         ? row(
            "item",
            BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
            "count",
            stack.getCount(),
            "components",
            text(stack.getComponentsPatch().toString())
         )
         : null;
   }

   private static List<Object> inventory(IItemHandler inventory) {
      ArrayList<Object> values = new ArrayList<>();

      for (int slot = 0; slot < Math.min(128, inventory.getSlots()); slot++) {
         ItemStack stack = inventory.getStackInSlot(slot);
         if (!stack.isEmpty()) {
            values.add(row("slot", slot, "stack", item(stack)));
         }
      }

      if (inventory.getSlots() > 128) {
         values.add(row("truncatedSlots", inventory.getSlots() - 128));
      }

      return values;
   }

   private static List<Object> stacks(ItemStack[] stacks) {
      ArrayList<Object> values = new ArrayList<>();

      for (int slot = 0; slot < Math.min(128, stacks.length); slot++) {
         if (!stacks[slot].isEmpty()) {
            values.add(row("slot", slot, "stack", item(stacks[slot])));
         }
      }

      if (stacks.length > 128) {
         values.add(row("truncatedSlots", stacks.length - 128));
      }

      return values;
   }

   private static Object field(Object value, String name) {
      try {
         String key = value.getClass().getName() + "#" + name;
         Field field = FIELDS.get(key);
         if (field == null) {
            if (FIELDS.size() >= 32) {
               throw new IllegalStateException("Bounded observer field cache exhausted");
            }

            field = value.getClass().getDeclaredField(name);
            field.setAccessible(true);
            FIELDS.put(key, field);
         }

         return field.get(value);
      } catch (ReflectiveOperationException failure) {
         throw new IllegalStateException("Observer field unavailable: " + name, failure);
      }
   }

   private static String pos(BlockPos pos) {
      return pos == null ? null : pos.toShortString();
   }

   private static String text(String value) {
      return value != null && value.length() > 512 ? value.substring(0, 512) + " [truncated]" : value;
   }

   private static Map<String, Object> row(Object... entries) {
      LinkedHashMap<String, Object> value = new LinkedHashMap<>();

      for (int i = 0; i < entries.length; i += 2) {
         value.put((String)entries[i], entries[i + 1]);
      }

      return value;
   }

   private static final class Frame {
      final PreparedConstructionObservation.Session session;
      final PreparedConstructionObservation.Frame parent;
      final IColony colony;
      final ServerLevel level;
      final ItemStack wanted;
      final long tick;
      final long id;
      final boolean capture;
      final boolean prepared;
      final List<Map<String, Object>> events = new ArrayList<>();
      final Map<AbstractAdvancedPathNavigate, AbstractEntityCitizen> navigators = new IdentityHashMap<>();
      final Map<Object, String> inventories = new IdentityHashMap<>();
      int dropped;

      Frame(
         PreparedConstructionObservation.Session session,
         PreparedConstructionObservation.Frame parent,
         IColony colony,
         ServerLevel level,
         ItemStack wanted,
         boolean prepared
      ) {
         this.session = session;
         this.parent = parent;
         this.colony = colony;
         this.level = level;
         this.wanted = wanted;
         this.prepared = prepared;
         this.tick = level.getGameTime();
         this.id = ++session.sequence;
         this.capture = session.colony == colony && session.level == level && (prepared || wanted.is(ModBlocks.blockHutUniversity.asItem()));
      }

      void add(String kind, Map<String, Object> value) {
         if (this.events.size() >= 256) {
            this.dropped++;
            this.session.droppedEvents++;
         } else {
            Map<String, Object> event = PreparedConstructionObservation.row("event", kind);
            event.putAll(value);
            this.events.add(event);
         }
      }

      void remember(AbstractEntityCitizen actor) {
         if (actor != null && this.navigators.size() < 64) {
            this.navigators.put(actor.getNavigation(), actor);
         }
      }
   }

   private static final class Session {
      final IColony colony;
      final ServerLevel level;
      final Path path;
      final BufferedWriter writer;
      long sequence;
      long records;
      long bytes;
      long droppedRecords;
      long droppedEvents;
      long errors;
      long procures;
      long preflights;
      long placements;
      boolean closed;
      boolean ioFailed;
      boolean capped;

      Session(IColony colony, ServerLevel level, Path path) throws IOException {
         this.colony = colony;
         this.level = level;
         this.path = path;
         this.writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
      }

      synchronized void write(Map<String, Object> value) {
         if (!this.closed && !this.ioFailed) {
            if (this.capped) {
               this.droppedRecords++;
            } else {
               String line;
               try {
                  line = PreparedConstructionObservation.JSON.toJson(value);
               } catch (RuntimeException failure) {
                  this.errors++;
                  this.droppedRecords++;
                  if (this.errors == 1L) {
                     LogUtils.getLogger().warn("PREPARED_CONSTRUCTION_OBSERVATION serialization failed", failure);
                  }

                  return;
               }

               int size = line.getBytes(StandardCharsets.UTF_8).length + 1;
               if (size > 65536) {
                  line = PreparedConstructionObservation.JSON
                     .toJson(
                        PreparedConstructionObservation.row(
                           "kind",
                           "oversize-record",
                           "tick",
                           value.get("tick"),
                           "invocation",
                           value.get("invocation"),
                           "originalKind",
                           value.get("kind"),
                           "originalBytes",
                           size,
                           "result",
                           value.get("result")
                        )
                     );
                  size = line.getBytes(StandardCharsets.UTF_8).length + 1;
                  this.droppedRecords++;
               }

               if (this.records < 20000L && this.bytes + size <= 67108864L) {
                  try {
                     this.writer.write(line);
                     this.writer.newLine();
                     this.records++;
                     this.bytes += size;
                     if (this.records % 16L == 0L) {
                        this.writer.flush();
                     }
                  } catch (IOException failure) {
                     this.ioFailed = true;
                     LogUtils.getLogger().warn("PREPARED_CONSTRUCTION_OBSERVATION write failed", failure);
                  }
               } else {
                  this.capped = true;
                  this.droppedRecords++;
               }
            }
         }
      }

      synchronized void flush() {
         if (!this.closed && !this.ioFailed) {
            try {
               this.writer.flush();
            } catch (IOException failure) {
               this.ioFailed = true;
               LogUtils.getLogger().warn("PREPARED_CONSTRUCTION_OBSERVATION flush failed", failure);
            }
         }
      }

      synchronized void close(String reason) {
         if (!this.closed) {
            this.closed = true;
            if (PreparedConstructionObservation.active == this) {
               PreparedConstructionObservation.active = null;
               PreparedConstructionObservation.CURRENT.remove();
            }

            Map<String, Object> summary = PreparedConstructionObservation.row(
               "kind",
               "closed",
               "reason",
               reason,
               "records",
               this.records,
               "bytes",
               this.bytes,
               "droppedRecords",
               this.droppedRecords,
               "droppedEvents",
               this.droppedEvents,
               "observerErrors",
               this.errors,
               "ioFailed",
               this.ioFailed,
               "capped",
               this.capped,
               "procureCalls",
               this.procures,
               "preflightCalls",
               this.preflights,
               "paidPlacementCalls",
               this.placements
            );

            try {
               this.writer.write(PreparedConstructionObservation.JSON.toJson(summary));
               this.writer.newLine();
               this.writer.close();
            } catch (IOException failure) {
               LogUtils.getLogger().warn("PREPARED_CONSTRUCTION_OBSERVATION close failed", failure);
            }

            LogUtils.getLogger().info("PREPARED_CONSTRUCTION_OBSERVATION closed {} trace={}", PreparedConstructionObservation.JSON.toJson(summary), this.path);
         }
      }
   }
}
