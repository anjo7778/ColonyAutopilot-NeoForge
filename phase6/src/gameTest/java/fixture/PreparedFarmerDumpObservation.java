package fixture;

import com.backwards.colonyautopilot.mixin.RackOwnerAccessor;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.requestsystem.data.IDataStoreManager;
import com.minecolonies.api.colony.requestsystem.data.IRequestSystemCrafterJobDataStore;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CraftingWorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer.FarmerFieldsModule;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.colony.requestsystem.data.StandardDataStoreManager;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkFarmer;
import com.minecolonies.core.entity.citizen.EntityCitizen;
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
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;

public final class PreparedFarmerDumpObservation {
   public static final String PROPERTY = "colonyautopilot.fixture.farmerDumpObservation";
   private static final int MAX_RECORDS = 8000;
   private static final int MAX_LINE_BYTES = 32768;
   private static final int MAX_SLOTS = 128;
   private static final int MAX_FARMS = 8;
   private static final int MAX_RACKS = 64;
   private static final long MAX_BYTES = 16777216L;
   private static final long HEARTBEAT = 1200L;
   private static final Gson JSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();
   private static final Map<String, Field> FIELDS = new HashMap<>();
   private static final ThreadLocal<PreparedFarmerDumpObservation.Frame> CURRENT = new ThreadLocal<>();
   private static PreparedFarmerDumpObservation.Session active;

   private PreparedFarmerDumpObservation() {
   }

   static void start(GameTestHelper test, IColony colony, boolean growth) {
      if (growth && Boolean.getBoolean("colonyautopilot.fixture.farmerDumpObservation")) {
         try {
            if (active != null) {
               active.close("replaced scope");
            }

            Path report = Path.of(System.getProperty("colonyautopilot.gameTestReport", "prepared.xml")).toAbsolutePath();
            Path path = report.resolveSibling(report.getFileName().toString().replaceFirst("\\.xml$", "") + "-prepared-farmer-dump.jsonl");
            Files.createDirectories(path.getParent());
            final PreparedFarmerDumpObservation.Session s = new PreparedFarmerDumpObservation.Session(colony, test.getLevel(), path);
            active = s;
            s.write(
               row(
                  "kind",
                  "start",
                  "tick",
                  s.level.getGameTime(),
                  "colony",
                  colony.getID(),
                  "property",
                  "colonyautopilot.fixture.farmerDumpObservation",
                  "maxRecords",
                  8000,
                  "maxBytes",
                  16777216L,
                  "heartbeatTicks",
                  1200L,
                  "scope",
                  "exact whole prepared colony/world; native calls plus existing200-tick observation cadence",
                  "passive",
                  true,
                  "extraNativeCalls",
                  false,
                  "gameStateWrites",
                  false
               )
            );
            test.testInfo.addListener(new GameTestListener() {
               public void testStructureLoaded(GameTestInfo info) {
               }

               public void testPassed(GameTestInfo info, GameTestRunner runner) {
                  s.close("passed");
               }

               public void testFailed(GameTestInfo info, GameTestRunner runner) {
                  s.close("failed");
               }

               public void testAddedForRerun(GameTestInfo before, GameTestInfo after, GameTestRunner runner) {
                  s.close("rerun");
               }
            });
            Runtime.getRuntime().addShutdownHook(new Thread(() -> s.close("shutdown"), "prepared-farmer-observer"));
            LogUtils.getLogger().info("PREPARED_FARMER_DUMP_OBSERVATION enabled colony={} trace={}", colony.getID(), path);
         } catch (IOException error) {
            LogUtils.getLogger().warn("PREPARED_FARMER_DUMP_OBSERVATION could not start", error);
         }
      }
   }

   public static Object begin(EntityAIWorkFarmer ai, String kind) {
      PreparedFarmerDumpObservation.Session s = session(ai);
      if (s == null) {
         return null;
      }

      try {
         PreparedFarmerDumpObservation.Frame f = new PreparedFarmerDumpObservation.Frame(s, ai, kind);
         CURRENT.set(f);
         return f;
      } catch (RuntimeException error) {
         error(s, error);
         return null;
      }
   }

   public static void nativeIdle(EntityAIWorkFarmer ai, boolean result) {
      PreparedFarmerDumpObservation.Frame f = frame(ai);
      if (f != null && f.kind.equals("canGoIdle")) {
         f.nativeIdle = result;
      }
   }

   public static void admission(EntityAIWorkFarmer ai, boolean pending, boolean admitted, boolean result) {
      PreparedFarmerDumpObservation.Frame f = frame(ai);
      if (f != null) {
         f.helperCalled = true;
         f.pendingArgument = pending;
         f.admittedArgument = admitted;
         f.admission = result;
      }
   }

   public static void check(String kind, Object subject, boolean result) {
      PreparedFarmerDumpObservation.Frame f = CURRENT.get();
      if (f != null && f.checks.size() < 68) {
         f.checks.add(row("check", kind, "subject", String.valueOf(subject), "result", result));
      }
   }

   public static void finish(Object observation, Object result) {
      if (observation instanceof PreparedFarmerDumpObservation.Frame f) {
         if (CURRENT.get() == f) {
            if (f.parent == null) {
               CURRENT.remove();
            } else {
               CURRENT.set(f.parent);
            }
         } else {
            f.session.errors++;
         }

         if (active == f.session) {
            try {
               Map<String, Object> decision = row("returned", result == null ? null : String.valueOf(result));
               if (f.kind.equals("canGoIdle")) {
                  boolean coherent = f.nativeIdle != null
                     && f.helperCalled == f.nativeIdle
                     && result instanceof Boolean finalIdle
                     && finalIdle == (f.nativeIdle && !Boolean.TRUE.equals(f.admission));
                  decision.putAll(
                     row(
                        "nativeCanGoIdle",
                        f.nativeIdle,
                        "apCanGoIdle",
                        result,
                        "helperCalled",
                        f.helperCalled,
                        "nativePendingArgument",
                        f.pendingArgument,
                        "admittedArgument",
                        f.admittedArgument,
                        "admissionResult",
                        f.admission,
                        "returnObservationCoherent",
                        coherent,
                        "checks",
                        f.checks
                     )
                  );
                  if (!coherent) {
                     f.session.errors++;
                  }
               }

               f.session.event(f.ai, f.kind, f.before, snapshot(f.session, f.ai), decision);
            } catch (RuntimeException error) {
               error(f.session, error);
            }
         }
      }
   }

   static void sample(IColony colony) {
      PreparedFarmerDumpObservation.Session s = active;
      if (s != null && s.colony == colony && !s.closed && !s.capped) {
         try {
            int farms = 0;

            for (ICitizenData person : colony.getCitizenManager().getCitizens()) {
               if (person.getJob() instanceof JobFarmer job && job.getWorkerAI() instanceof EntityAIWorkFarmer ai) {
                  if (++farms > 8) {
                     s.dropped++;
                     break;
                  }

                  Map<String, Object> state = snapshot(s, ai);
                  s.event(ai, "periodic", Map.of(), state, Map.of());
               }
            }
         } catch (RuntimeException error) {
            error(s, error);
         }
      }
   }

   private static PreparedFarmerDumpObservation.Frame frame(EntityAIWorkFarmer ai) {
      for (PreparedFarmerDumpObservation.Frame f = CURRENT.get(); f != null; f = f.parent) {
         if (f.ai == ai && f.kind.equals("canGoIdle")) {
            return f;
         }
      }

      return null;
   }

   private static PreparedFarmerDumpObservation.Session session(EntityAIWorkFarmer ai) {
      PreparedFarmerDumpObservation.Session s = active;
      if (s != null && !s.closed && !s.capped && ai != null) {
         AbstractEntityCitizen actor = ai.getCitizen();
         return actor != null && actor.level() == s.level && actor.getCitizenData() != null && actor.getCitizenData().getColony() == s.colony ? s : null;
      } else {
         return null;
      }
   }

   private static Map<String, Object> snapshot(PreparedFarmerDumpObservation.Session s, EntityAIWorkFarmer ai) {
      AbstractEntityCitizen actor = ai.getCitizen();
      if (actor != null && actor.getCitizenData() != null) {
         ICitizenData person = actor.getCitizenData();
         BuildingFarmer farm = person.getWorkBuilding() instanceof BuildingFarmer value ? value : null;
         double food = person.getSaturation();
         Map<String, Object> out = row(
            "entity",
            actor.getUUID().toString(),
            "aiIdentity",
            System.identityHashCode(ai),
            "originalController",
            person.getJob() instanceof JobFarmer job && job.getWorkerAI() == ai,
            "registeredActor",
            person.getEntity().orElse(null) == actor && s.colony.getCitizenManager().getCivilian(person.getId()) == person,
            "position",
            List.of(actor.getX(), actor.getY(), actor.getZ()),
            "actorLoaded",
            s.level.isLoaded(actor.blockPosition()),
            "actorEntityTicking",
            s.level.isPositionEntityTicking(actor.blockPosition()),
            "alive",
            actor.isAlive(),
            "removed",
            actor.isRemoved(),
            "workState",
            String.valueOf(ai.getState()),
            "citizenState",
            actor instanceof EntityCitizen nativeActor ? String.valueOf(nativeActor.getCitizenAI().getState()) : null,
            "nativePendingDump",
            flag(ai, "shouldDumpInventory"),
            "finishingDump",
            flag(ai, "colonyautopilot$finishingDump"),
            "didWork",
            flag(ai, "didWork"),
            "skippedState",
            flag(ai, "skippedState"),
            "saturation",
            food,
            "foodBand",
            food <= 0.0 ? "zero" : (food <= 2.5 ? "critical" : (food < 6.0 ? "below6" : (food < 10.0 ? "below10" : "atLeast10"))),
            "paused",
            person.isPaused(),
            "asleep",
            person.isAsleep(),
            "sick",
            person.getCitizenDiseaseHandler().isSick(),
            "working",
            person.isWorking(),
            "justAte",
            person.justAte(),
            "child",
            person.isChild(),
            "inventory",
            inventory(person.getInventory())
         );
         if (person.getJob() instanceof JobFarmer job) {
            IToken<?> token = (IToken<?>)read(job, AbstractJobCrafter.class, "rsDataStoreToken");
            IDataStoreManager manager = s.colony.getRequestManager().getDataStoreManager();
            if (token == null || manager.getClass() != StandardDataStoreManager.class) {
               throw new IllegalStateException("Unsupported existing Farmer job store");
            }

            if (!(manager.get(token, () -> {
               throw new IllegalStateException("Missing existing Farmer job store");
            }) instanceof IRequestSystemCrafterJobDataStore data) || !token.equals(data.getId())) {
               throw new IllegalStateException("Wrong existing Farmer job store");
            }

            out.put(
               "nativeJob",
               row(
                  "actionsDone",
                  job.getActionsDone(),
                  "store",
                  String.valueOf(token),
                  "queue",
                  tokens(data.getQueue()),
                  "assigned",
                  tokens(data.getAssignedTasks()),
                  "craftCounter",
                  job.getCraftCounter(),
                  "maxCraftingCount",
                  job.getMaxCraftingCount(),
                  "progress",
                  job.getProgress(),
                  "secondaryOutputs",
                  job.getSecondaryOutputs()
                     .object2IntEntrySet()
                     .stream()
                     .limit(16L)
                     .map(entry -> row("item", String.valueOf(entry.getKey()), "count", entry.getIntValue()))
                     .toList()
               )
            );
         }

         if (farm == null) {
            out.put("farm", null);
            return out;
         }

         out.put("farm", farm.getID().toShortString());
         out.put("registeredFarm", s.colony.getServerBuildingManager().getBuilding(farm.getID()) == farm);
         out.put("aiBuildingIdentity", ai.building == farm);
         out.put("actorUuidIdentity", person.getUUID().equals(actor.getUUID()));
         out.put("farmLevel", farm.getBuildingLevel());
         out.put("pickupPriority", farm.getPickUpPriority());
         out.put("inFarm", farm.isInBuilding(actor.blockPosition()));
         out.put("distanceSquaredToFarm", actor.blockPosition().distSqr(farm.getID()));
         out.put("workingOffset", String.valueOf(farm.getWorkingOffset()));
         out.put("previousFieldPosition", String.valueOf(farm.getPrevPos()));
         CraftingWorkerBuildingModule workers = (CraftingWorkerBuildingModule)farm.getModule(BuildingModules.FARMER_CRAFT);
         FarmerFieldsModule fields = (FarmerFieldsModule)farm.getModule(BuildingModules.FARMER_FIELDS);
         out.put(
            "employment", workers == null ? null : row("hiringMode", String.valueOf(workers.getHiringMode()), "assigned", workers.hasAssignedCitizen(person))
         );
         out.put("manualFields", fields == null ? null : fields.assignManually());
         out.put("currentField", fields == null ? null : field(s, farm, fields.getCurrentExtension()));
         out.put(
            "ownedFields", fields == null ? List.of() : fields.getOwnedExtensions().stream().limit(16L).map(extension -> field(s, farm, extension)).toList()
         );
         LinkedHashSet<BlockPos> positions = new LinkedHashSet<>();
         positions.add(farm.getID());
         positions.addAll(farm.getContainers());
         List<Map<String, Object>> racks = new ArrayList<>();

         for (BlockPos at : positions) {
            if (racks.size() >= 64) {
               out.put("racksTruncated", true);
               break;
            }

            boolean loaded = s.level.isLoaded(at);
            BlockEntity tile = loaded ? s.level.getBlockEntity(at) : null;
            racks.add(
               row(
                  "position",
                  at.toShortString(),
                  "loaded",
                  loaded,
                  "entityTicking",
                  s.level.isPositionEntityTicking(at),
                  "hutPosition",
                  at.equals(farm.getID()),
                  "tileIdentity",
                  tile == null ? null : System.identityHashCode(tile),
                  "rack",
                  tile instanceof TileEntityRack,
                  "owner",
                  tile instanceof RackOwnerAccessor access ? String.valueOf(access.colonyautopilot$buildingPosition()) : null,
                  "inventory",
                  tile instanceof TileEntityRack rack ? inventory(rack.getInventory()) : null
               )
            );
         }

         out.put("racks", racks);
         return out;
      } else {
         return row("actor", null, "workState", String.valueOf(ai.getState()));
      }
   }

   private static Object field(PreparedFarmerDumpObservation.Session s, BuildingFarmer farm, Object extension) {
      if (extension instanceof FarmField field) {
         ItemStack seed = ((ItemStack)read(field, FarmField.class, "seed")).copy();
         return row(
            "id",
            String.valueOf(field.getId()),
            "identity",
            System.identityHashCode(field),
            "position",
            field.getPosition().toShortString(),
            "owner",
            String.valueOf(field.getBuildingId()),
            "owned",
            farm.getID().equals(field.getBuildingId()),
            "registered",
            s.colony.getServerBuildingManager().getMatchingBuildingExtension(field.getId()) == field,
            "loaded",
            s.level.isLoaded(field.getPosition()),
            "stage",
            String.valueOf(field.getFieldStage()),
            "seed",
            String.valueOf(seed)
         );
      } else {
         return extension == null ? null : extension.getClass().getName();
      }
   }

   private static Object flag(EntityAIWorkFarmer ai, String name) {
      return read(ai, EntityAIWorkFarmer.class, name);
   }

   private static Object read(Object object, Class<?> owner, String name) {
      try {
         String key = owner.getName() + "." + name;
         Field field = FIELDS.get(key);
         if (field == null) {
            field = owner.getDeclaredField(name);
            field.setAccessible(true);
            FIELDS.put(key, field);
         }

         return field.get(object);
      } catch (ReflectiveOperationException error) {
         throw new IllegalStateException("Missing observed Farmer field " + name, error);
      }
   }

   private static Object tokens(Collection<?> tokens) {
      return row("count", tokens.size(), "tokens", tokens.stream().limit(16L).map(String::valueOf).toList());
   }

   private static Object inventory(IItemHandler inventory) {
      List<Map<String, Object>> slots = new ArrayList<>();

      for (int i = 0; i < Math.min(128, inventory.getSlots()); i++) {
         ItemStack stack = inventory.getStackInSlot(i);
         if (!stack.isEmpty()) {
            String components = stack.getComponents().toString();
            slots.add(
               row(
                  "slot",
                  i,
                  "item",
                  BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
                  "count",
                  stack.getCount(),
                  "damage",
                  stack.getDamageValue(),
                  "components",
                  components.substring(0, Math.min(512, components.length())),
                  "componentsTruncated",
                  components.length() > 512
               )
            );
         }
      }

      return row("slots", inventory.getSlots(), "truncated", inventory.getSlots() > 128, "items", slots);
   }

   private static void error(PreparedFarmerDumpObservation.Session s, RuntimeException error) {
      s.errors++;
      if (s.errors == 1L) {
         LogUtils.getLogger().warn("PREPARED_FARMER_DUMP_OBSERVATION observation failed", error);
      }

      s.write(row("kind", "observer-error", "tick", s.level.getGameTime(), "type", error.getClass().getName(), "message", String.valueOf(error.getMessage())));
   }

   private static Map<String, Object> row(Object... pairs) {
      Map<String, Object> row = new LinkedHashMap<>();

      for (int i = 0; i < pairs.length; i += 2) {
         row.put((String)pairs[i], pairs[i + 1]);
      }

      return row;
   }

   private static final class Frame {
      final PreparedFarmerDumpObservation.Session session;
      final PreparedFarmerDumpObservation.Frame parent;
      final EntityAIWorkFarmer ai;
      final String kind;
      final Map<String, Object> before;
      final List<Map<String, Object>> checks = new ArrayList<>();
      Boolean nativeIdle;
      Boolean admission;
      boolean helperCalled;
      Boolean pendingArgument;
      Boolean admittedArgument;

      Frame(PreparedFarmerDumpObservation.Session s, EntityAIWorkFarmer ai, String kind) {
         this.session = s;
         this.parent = PreparedFarmerDumpObservation.CURRENT.get();
         this.ai = ai;
         this.kind = kind;
         this.before = PreparedFarmerDumpObservation.snapshot(s, ai);
      }
   }

   private record Previous(String signature, long tick) {
   }

   private static final class Session {
      final IColony colony;
      final ServerLevel level;
      final Path path;
      final BufferedWriter writer;
      final Map<String, PreparedFarmerDumpObservation.Previous> previous = new HashMap<>();
      long sequence;
      long records;
      long bytes;
      long suppressed;
      long dropped;
      long errors;
      boolean closed;
      boolean capped;
      boolean ioFailed;

      Session(IColony colony, ServerLevel level, Path path) throws IOException {
         this.colony = colony;
         this.level = level;
         this.path = path;
         this.writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
      }

      void event(EntityAIWorkFarmer ai, String kind, Map<String, Object> before, Map<String, Object> after, Map<String, Object> decision) {
         if (!this.closed && !this.capped && !this.ioFailed) {
            String key = kind + ":" + System.identityHashCode(ai);
            LinkedHashMap<String, Object> state = new LinkedHashMap<>(after);

            for (String name : List.of("position", "saturation", "workingOffset", "previousFieldPosition", "distanceSquaredToFarm")) {
               state.remove(name);
            }

            LinkedHashMap<String, Object> sigDecision = new LinkedHashMap<>(decision);
            sigDecision.remove("checks");
            String signature = PreparedFarmerDumpObservation.JSON.toJson(PreparedFarmerDumpObservation.row("state", state, "decision", sigDecision));
            long tick = this.level.getGameTime();
            PreparedFarmerDumpObservation.Previous last = this.previous.get(key);
            if (last != null && last.signature().equals(signature) && tick - last.tick() < 1200L) {
               this.suppressed++;
            } else {
               this.previous.put(key, new PreparedFarmerDumpObservation.Previous(signature, tick));
               this.write(
                  PreparedFarmerDumpObservation.row(
                     "kind",
                     kind,
                     "tick",
                     tick,
                     "invocation",
                     ++this.sequence,
                     "actor",
                     ai.getCitizen() == null ? null : ai.getCitizen().getCivilianID(),
                     "before",
                     before,
                     "after",
                     after,
                     "decision",
                     decision
                  )
               );
            }
         } else {
            this.dropped++;
         }
      }

      synchronized void write(Map<String, Object> value) {
         if (!this.closed && !this.ioFailed) {
            if (this.capped) {
               this.dropped++;
            } else {
               String line = PreparedFarmerDumpObservation.JSON.toJson(value);
               int size = line.getBytes(StandardCharsets.UTF_8).length + 1;
               if (size > 32768) {
                  this.dropped++;
                  this.errors++;
               } else if (this.records < 8000L && this.bytes + size <= 16777216L) {
                  try {
                     this.writer.write(line);
                     this.writer.newLine();
                     this.records++;
                     this.bytes += size;
                     if (this.records % 16L == 0L) {
                        this.writer.flush();
                     }
                  } catch (IOException error) {
                     this.ioFailed = true;
                     LogUtils.getLogger().warn("PREPARED_FARMER_DUMP_OBSERVATION write failed", error);
                  }
               } else {
                  this.capped = true;
                  this.dropped++;
               }
            }
         }
      }

      synchronized void close(String reason) {
         if (!this.closed) {
            this.closed = true;
            if (PreparedFarmerDumpObservation.active == this) {
               PreparedFarmerDumpObservation.active = null;
               PreparedFarmerDumpObservation.CURRENT.remove();
            }

            Map<String, Object> summary = PreparedFarmerDumpObservation.row(
               "kind",
               "closed",
               "reason",
               reason,
               "tick",
               this.level.getGameTime(),
               "records",
               this.records,
               "bytes",
               this.bytes,
               "suppressed",
               this.suppressed,
               "dropped",
               this.dropped,
               "observerErrors",
               this.errors,
               "capped",
               this.capped,
               "ioFailed",
               this.ioFailed
            );

            try {
               this.writer.write(PreparedFarmerDumpObservation.JSON.toJson(summary));
               this.writer.newLine();
               this.writer.close();
            } catch (IOException error) {
               LogUtils.getLogger().warn("PREPARED_FARMER_DUMP_OBSERVATION close failed", error);
            }

            LogUtils.getLogger().info("PREPARED_FARMER_DUMP_OBSERVATION closed {} trace={}", PreparedFarmerDumpObservation.JSON.toJson(summary), this.path);
         }
      }
   }
}
