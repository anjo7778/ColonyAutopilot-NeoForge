package fixture;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/** Passive diagnostic only: actual results and existing state, never actions or extra searches. */
@EventBusSubscriber(modid = "colonyautopilot_gametest")
public final class NaturalGatherReturnObservation {
    private static final String DRY_HALL = "colonyautopilot:founding_dry_cargo_hall";
    private static final int MAX_KEYS = 4096, MAX_ROWS = 12000, MAX_CONTEXT = 32, REPEATS = 4;
    private static final long INTERVAL = 400;
    private static final Gson JSON = new GsonBuilder().serializeNulls().create();
    private static final class Sample { long calls, samples, lastTick = Long.MIN_VALUE; }
    private static final class Frame {
        long id;
        int entity;
        boolean included;
        Map<String, Object> before;
        final List<Map<String, Object>> nested = new ArrayList<>();
    }
    private static final class Context {
        final ArrayDeque<Frame> frames = new ArrayDeque<>();
        int overflow;
    }
    private static final ThreadLocal<Context> gathers = ThreadLocal.withInitial(Context::new);
    private static final ThreadLocal<Context> prepares = ThreadLocal.withInitial(Context::new);
    private static final Map<String, Sample> samples = new LinkedHashMap<>();
    private static final Map<Integer, Long> acquisition = new LinkedHashMap<>();
    private static final Map<String, Field> fields = new LinkedHashMap<>();
    private static final Map<String, Method> methods = new LinkedHashMap<>();
    private static BufferedWriter output;
    private static long sequence, rows, candidates, keyDrops, rowDrops, captureErrors, contextErrors, nestedDrops;
    private static long paidReturnCalls;

    private NaturalGatherReturnObservation() {}

    public static boolean enabled() {
        return Boolean.getBoolean("colonyautopilot.fixture.naturalTerrain")
            && Boolean.getBoolean("colonyautopilot.fixture.naturalReadinessReplay")
            && Boolean.getBoolean("colonyautopilot.fixture.gatherReturnAudit")
            && "colonyautopilot_settlement_resume".equals(System.getProperty("neoforge.enabledGameTestNamespaces"));
    }

    private static boolean pending(AbstractEntityCitizen actor) {
        return actor.getPersistentData().contains(DRY_HALL);
    }

    private static Frame push(Context context, AbstractEntityCitizen actor, boolean included) {
        if (context.overflow > 0 || context.frames.size() >= MAX_CONTEXT) {
            context.overflow++; contextErrors++; return null;
        }
        Frame frame = new Frame(); frame.id = ++sequence; frame.entity = actor.getId(); frame.included = included;
        context.frames.push(frame); return frame;
    }

    private static Frame pop(Context context, AbstractEntityCitizen actor) {
        if (context.overflow > 0) { context.overflow--; return null; }
        if (context.frames.isEmpty()) { contextErrors++; return null; }
        Frame frame = context.frames.pop();
        if (frame.entity != actor.getId()) { contextErrors++; return null; }
        return frame;
    }

    private static Frame current(Context context) {
        return context.overflow > 0 ? null : context.frames.peek();
    }

    private static void failure(Exception failure) {
        captureErrors++;
        if (captureErrors <= 5) LogUtils.getLogger().error("Passive paid-return observer could not retain evidence", failure);
    }

    public static synchronized void gatherEntered(IColony colony, ServerLevel level, IBuilding hall,
            AbstractEntityCitizen actor, Object raw, boolean withinReach, BlockPos destination) {
        if (!enabled()) return;
        Frame frame = push(gathers.get(), actor, "STONE".equals(String.valueOf(raw)) || pending(actor));
        if (frame == null || !frame.included) return;
        try { frame.before = actorState(level, actor, hall, destination); }
        catch (Exception failure) { failure(failure); }
    }

    public static synchronized void returned(IColony colony, ServerLevel level, IBuilding hall,
            AbstractEntityCitizen actor, Object raw, ItemStack wanted, boolean withinReach,
            BlockPos destination, String status) {
        if (!enabled()) return;
        Frame frame = pop(gathers.get(), actor);
        if (frame == null || !frame.included) return;
        try {
            boolean wasPending = frame.before != null && Boolean.TRUE.equals(frame.before.get("dryCargoPending"));
            if (!wasPending && pending(actor)) acquisition.put(actor.getId(), frame.id);
            Map<String, Object> row = base("passive-gather-return", level, actor, frame.id);
            row.put("raw", String.valueOf(raw)); row.put("withinReachArgument", withinReach);
            row.put("requestedDestination", position(destination)); row.put("actualReturnedStatus", status);
            row.put("wanted", wanted.isEmpty() ? "empty" : wanted.save(level.registryAccess()).toString());
            Map<String, Object> after = actorState(level, actor, hall, destination);
            row.put("beforeCall", frame.before); row.put("afterCall", after);
            row.put("actualNestedQuarryProofs", frame.nested);
            emit(key(actor, "gather:" + raw + ":" + withinReach + ":" + position(destination) + ":" + status)
                + ":activeDry=" + after.get("sampledActiveDryFooting") + ":" + stateKey(actor, level), level.getGameTime(), row);
        } catch (Exception failure) { failure(failure); }
    }

    public static synchronized void prepareEntered(ServerLevel level, AbstractEntityCitizen actor,
            BlockPos target, boolean exact, boolean timber) {
        if (!enabled()) return;
        Frame frame = push(prepares.get(), actor, pending(actor));
        if (frame == null || !frame.included) return;
        try {
            frame.before = actorState(level, actor, actor.getCitizenData().getColony().getServerBuildingManager().getTownHall(), target);
        } catch (Exception failure) { failure(failure); }
    }

    public static synchronized void prepareReturned(ServerLevel level, AbstractEntityCitizen actor,
            BlockPos target, boolean exact, boolean timber, BlockPos endpoint) {
        if (!enabled()) return;
        Frame frame = pop(prepares.get(), actor);
        if (frame == null || !frame.included) return;
        try {
            Map<String, Object> row = base("passive-prepareDry-call", level, actor, frame.id);
            row.put("target", position(target)); row.put("exactArgument", exact); row.put("timberArgument", timber);
            row.put("headState", frame.before); row.put("actualReturnedEndpoint", position(endpoint));
            row.put("admitted", endpoint != null); row.put("actualNestedCacheAndPathReturns", frame.nested);
            Frame gather = current(gathers.get());
            row.put("activeGatherCall", gather != null && gather.entity == actor.getId() ? gather.id : null);
            row.put("scope", "HEAD state and actual RETURN only; no extra cache lookup, proof or route search");
            emit(key(actor, "prepare:" + position(target) + ":" + exact + ":" + timber + ":" + position(endpoint))
                + ":activeDry=" + (frame.before == null ? "unknown" : frame.before.get("sampledActiveDryFooting"))
                + ":" + stateKey(actor, level), level.getGameTime(), row);
        } catch (Exception failure) { failure(failure); }
    }

    /** Actual prepareDryReturn arguments only; no dry-footing, eligibility, cache, or proof predicate is re-run. */
    public static synchronized void paidReturnEntered(ServerLevel level, AbstractEntityCitizen actor, IBuilding hall) {
        if (!enabled()) return;
        paidReturnCalls++;
        Frame frame = push(prepares.get(), actor, pending(actor));
        if (frame == null || !frame.included) return;
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("position", actor.position().toString());
        before.put("hallArgument", position(hall.getID()));
        before.put("dryCargoMarkerPresent", pending(actor));
        before.put("cargo", actor.getPersistentData().getString("colonyautopilot:founding_log"));
        before.put("cargoCount", actor.getPersistentData().getInt("colonyautopilot:founding_cargo_count"));
        frame.before = before;
    }

    public static synchronized void paidReturnReturned(ServerLevel level, AbstractEntityCitizen actor,
            IBuilding hall, BlockPos endpoint) {
        if (!enabled()) return;
        Frame frame = pop(prepares.get(), actor);
        if (frame == null || !frame.included) return;
        try {
            Map<String, Object> row = base("passive-prepareDryReturn-call", level, actor, frame.id);
            row.put("headArgumentsAndFields", frame.before);
            row.put("hallArgument", position(hall.getID()));
            row.put("actualReturnedEndpoint", position(endpoint));
            row.put("admitted", endpoint != null);
            row.put("actualNestedCacheAndProofReturns", frame.nested);
            row.put("scope", "Existing HEAD arguments/fields and actual RETURN; no route/proof search, cache lookup, admission predicate, or state mutation");
            emit(key(actor, "prepareDryReturn:" + position(hall.getID()) + ":" + position(endpoint)
                    + ":cargo=" + frame.before.get("cargoCount") + ":pending=" + frame.before.get("dryCargoMarkerPresent")),
                level.getGameTime(), row);
        } catch (Exception failure) { failure(failure); }
    }

    /** Receives an already computed forward proof object; never calls fromActiveStand or validActive again. */
    public static synchronized void paidReturnProofReturned(ServerLevel level, IBuilding hall, BlockPos start, Object proof) {
        if (!enabled()) return;
        Frame frame = current(prepares.get());
        if (frame == null || !frame.included) return;
        try {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("kind", "actual-fromActiveStand-return");
            row.put("tick", level.getGameTime());
            row.put("hallArgument", position(hall.getID()));
            row.put("startArgument", position(start));
            row.put("actualProof", proofState(proof, 0));
            append(frame, row);
        } catch (Exception failure) { failure(failure); }
    }

    /** Receives the existing matches call's route argument; never reads the WeakHashMap again. */
    public static synchronized void cacheMatchReturned(Object route, BlockPos target, boolean exact,
            boolean timber, long now, boolean result) {
        if (!enabled()) return;
        Frame frame = current(prepares.get());
        if (frame == null || !frame.included) return;
        try {
            Map<String, Object> row = new LinkedHashMap<>(); row.put("kind", "actual-cache-matches-return");
            row.put("tickArgument", now); row.put("targetArgument", position(target));
            row.put("exactArgument", exact); row.put("timberArgument", timber); row.put("result", result);
            row.put("routeArgument", route == null ? null : routeState(route)); append(frame, row);
        } catch (Exception failure) { failure(failure); }
    }

    public static synchronized void interactionReturned(ServerLevel level, BlockPos start, BlockPos target,
            List<BlockPos> goals, ArrayDeque<BlockPos> result) {
        if (!enabled()) return;
        Frame frame = current(prepares.get());
        if (frame == null || !frame.included) return;
        try {
            Map<String, Object> row = new LinkedHashMap<>(); row.put("kind", "actual-interactionRoute-return");
            row.put("tick", level.getGameTime()); row.put("startArgument", position(start)); row.put("targetArgument", position(target));
            row.put("suppliedGoalCount", goals.size()); row.put("suppliedGoalPreview", preview(goals));
            row.put("actualReturnedPath", pathState(result));
            row.put("emptyResultMeaning", "path-empty only; no inferred budget-exhaustion or disconnected-graph diagnosis");
            append(frame, row);
        } catch (Exception failure) { failure(failure); }
    }

    /** Actual final-loop RETURN only. Reads already computed collection sizes; no pops or searches. */
    public static synchronized void interactionTerminal(ServerLevel level, BlockPos start, BlockPos target,
            int frontierSize, boolean frontierEmpty, int distanceSize, int parentSize) {
        if (!enabled()) return;
        Frame frame = current(prepares.get());
        if (frame == null || !frame.included) return;
        try {
            Map<String, Object> row = new LinkedHashMap<>(); row.put("kind", "actual-interactionRoute-terminal-loop-return");
            row.put("tick", level.getGameTime()); row.put("startArgument", position(start)); row.put("targetArgument", position(target));
            row.put("frontierSize", frontierSize); row.put("frontierEmpty", frontierEmpty);
            row.put("distanceSize", distanceSize); row.put("parentSize", parentSize);
            row.put("terminalClassification", frontierEmpty ? "searched-component-exhausted" : "4096-loop-bound-reached");
            row.put("scope", "Exhausted interaction search before return; no second search or loop counter capture");
            append(frame, row);
        } catch (Exception failure) { failure(failure); }
    }

    public static synchronized void quarryReturned(ServerLevel level, IBuilding hall,
            AbstractEntityCitizen actor, BlockPos crown, Object proof) {
        if (!enabled()) return;
        Frame frame = current(gathers.get());
        if (frame == null || !frame.included || frame.entity != actor.getId()) return;
        try {
            Map<String, Object> row = new LinkedHashMap<>(); row.put("kind", "actual-afterRemovalActive-return");
            row.put("tick", level.getGameTime()); row.put("crownArgument", position(crown));
            row.put("actualProof", proofState(proof, 0));
            row.put("actorAtReturn", actorState(level, actor, hall, crown)); append(frame, row);
        } catch (Exception failure) { failure(failure); }
    }

    private static void append(Frame frame, Map<String, Object> row) {
        if (frame.nested.size() < 16) frame.nested.add(row); else nestedDrops++;
    }

    @SubscribeEvent
    public static synchronized void pendingCargo(ServerTickEvent.Post ignored) {
        if (!enabled()) return;
        try {
            for (IColony colony : IColonyManager.getInstance().getAllColonies().stream().limit(4).toList()) {
                if (!(colony.getWorld() instanceof ServerLevel level) || level.getGameTime() % 20 != 0) continue;
                IBuilding hall = colony.getServerBuildingManager().getTownHall();
                for (var person : colony.getCitizenManager().getCitizens().stream().limit(16).toList()) {
                    // CitizenData.getEntity() can clear its native weak reference when removed.
                    // Dereference the existing field directly; never invoke that cleanup getter.
                    Object existing = ((java.lang.ref.WeakReference<?>) field(person, "entity")).get();
                    if (!(existing instanceof AbstractEntityCitizen actor) || actor.isRemoved() || !pending(actor)) continue;
                    Map<String, Object> row = base("passive-pending-cargo-state", level, actor, ++sequence);
                    Map<String, Object> state = actorState(level, actor, hall, hall == null ? null : hall.getID());
                    row.put("state", state);
                    row.put("scope", "20tick read-only pending-marker sample; no eligibility/action predicate invoked");
                    emit(key(actor, "pending") + ":activeDry=" + state.get("sampledActiveDryFooting")
                        + ":" + stateKey(actor, level), level.getGameTime(), row);
                }
            }
        } catch (Exception failure) { failure(failure); }
    }

    private static String key(AbstractEntityCitizen actor, String purpose) {
        return actor.getCitizenData().getColony().getID() + ":" + actor.getCitizenData().getId() + ":" + actor.getId()
            + ":paidGather=" + acquisition.getOrDefault(actor.getId(), 0L) + ":" + purpose;
    }

    private static String stateKey(AbstractEntityCitizen actor, ServerLevel level) throws Exception {
        var person = actor.getCitizenData();
        StringBuilder result = new StringBuilder().append(actor.onGround()).append(':').append(person.isAsleep())
            .append(':').append(person.isPaused()).append(':').append(pending(actor)).append(':')
            .append(person.getSaturation() < 16).append(':').append(person.getSaturation() < 8).append(':')
            .append(person.getSaturation() < 6).append(':').append(actor.getHealth() < actor.getMaxHealth() * .8F)
            .append(':').append(actor instanceof EntityCitizen nativeActor ? nativeActor.getCitizenAI().getState() : "unknown");
        for (var wrapper : actor.goalSelector.getAvailableGoals()) {
            Object goal = wrapper.getGoal();
            if (!goal.getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")) continue;
            long expiry = ((Number) field(goal, "expires")).longValue();
            result.append(':').append(wrapper.isRunning()).append(':').append(field(goal, "raw"))
                .append(':').append(field(goal, "bush")).append(':').append(field(goal, "dryTrip"))
                .append(':').append(expiry).append(':').append(level.getGameTime() > expiry);
        }
        return result.toString();
    }

    private static Map<String, Object> base(String kind, ServerLevel level, AbstractEntityCitizen actor, long call) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("kind", kind); row.put("tick", level.getGameTime()); row.put("observerCall", call);
        row.put("colony", actor.getCitizenData().getColony().getID()); row.put("citizen", actor.getCitizenData().getId());
        row.put("liveEntityId", actor.getId()); row.put("uuid", actor.getUUID().toString());
        row.put("latestObservedPaidGatherCall", acquisition.getOrDefault(actor.getId(), 0L)); return row;
    }

    private static Map<String, Object> actorState(ServerLevel level, AbstractEntityCitizen actor,
            IBuilding hall, BlockPos target) throws Exception {
        Map<String, Object> row = new LinkedHashMap<>(); var person = actor.getCitizenData(); var data = actor.getPersistentData();
        BlockPos feet = actor.blockPosition();
        row.put("position", actor.position().toString()); row.put("feetCell", position(feet)); row.put("onGround", actor.onGround());
        row.put("velocity", actor.getDeltaMovement().toString()); row.put("actorActivity", activity(level, feet));
        row.put("targetActivity", target == null ? null : activity(level, target));
        row.put("hallActivity", hall == null ? null : activity(level, hall.getID()));
        row.put("sampledActiveDryFooting", pureWalk("activeDryFooting", new Class<?>[]{ServerLevel.class, AbstractEntityCitizen.class}, level, actor));
        row.put("sampledStandingCell", String.valueOf(pureWalk("standingCell", new Class<?>[]{ServerLevel.class, AbstractEntityCitizen.class}, level, actor)));
        row.put("feetBlock", loadedState(level, feet)); row.put("supportBlock", loadedState(level, feet.below()));
        row.put("headBlock", loadedState(level, feet.above()));
        row.put("asleep", person.isAsleep()); row.put("paused", person.isPaused()); row.put("child", person.isChild());
        row.put("saturation", person.getSaturation()); row.put("health", actor.getHealth()); row.put("maxHealth", actor.getMaxHealth());
        row.put("alive", actor.isAlive()); row.put("passenger", actor.isPassenger()); row.put("hasCombatTarget", actor.getTarget() != null);
        row.put("job", person.getJob() == null ? "none" : person.getJob().getClass().getSimpleName());
        row.put("workplace", person.getWorkBuilding() == null ? null : position(person.getWorkBuilding().getID()));
        row.put("nativeAI", actor instanceof EntityCitizen nativeActor ? String.valueOf(nativeActor.getCitizenAI().getState()) : "unknown");
        // Both native getters are verified field reads; JobBuilder.getWorkerAI() is not.
        var nativeWork = actor.getCitizenJobHandler().getWorkAI();
        row.put("nativeWorkerAI", nativeWork == null ? null : String.valueOf(nativeWork.getState()));
        row.put("dryCargoPending", pending(actor)); row.put("dryCargoHall", pending(actor) ? position(BlockPos.of(data.getLong(DRY_HALL))) : null);
        row.put("cargo", data.getString("colonyautopilot:founding_log")); row.put("cargoCount", data.getInt("colonyautopilot:founding_cargo_count"));
        row.put("lastFoodTurn", data.getLong("colonyautopilot:last_forage_turn"));
        row.put("rawTrip", data.getCompound("colonyautopilot:founding_trip").toString());
        row.put("approach", data.getCompound("colonyautopilot:founding_approach").toString());
        row.put("navigationTarget", position(actor.getNavigation().getTargetPos())); row.put("navigationDone", actor.getNavigation().isDone());
        List<Map<String, Object>> goals = new ArrayList<>();
        for (var wrapper : actor.goalSelector.getAvailableGoals()) {
            Object goal = wrapper.getGoal();
            if (!goal.getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")) continue;
            Map<String, Object> g = new LinkedHashMap<>(); g.put("running", wrapper.isRunning());
            for (String name : List.of("bush", "hallPos", "expires", "raw", "dryTrip", "travelOnly", "exact", "grainTrip", "mealTrip", "rackPickup", "foodSupplyTrip", "bakeForHall", "prospectingHall")) {
                Object value = field(goal, name); g.put(name, value instanceof BlockPos block ? position(block) : value instanceof Enum<?> ? value.toString() : value);
            }
            g.put("grainJourneyPresent", field(goal, "grainJourney") != null); g.put("ownToolPresent", field(goal, "ownTool") != null);
            goals.add(g); if (goals.size() >= 16) break;
        }
        row.put("forageFields", goals);
        row.put("runningGoalTypes", actor.goalSelector.getAvailableGoals().stream().filter(g -> g.isRunning())
            .limit(32).map(g -> g.getGoal().getClass().getName()).toList());
        List<Map<String, Object>> inventory = new ArrayList<>(); var bag = person.getInventory();
        for (int slot = 0; slot < Math.min(64, bag.getSlots()); slot++) {
            ItemStack stack = bag.getStackInSlot(slot); if (stack.isEmpty()) continue;
            Map<String, Object> item = new LinkedHashMap<>(); item.put("slot", slot);
            item.put("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()); item.put("count", stack.getCount());
            item.put("damage", stack.getDamageValue()); item.put("maxDamage", stack.getMaxDamage()); inventory.add(item);
        }
        row.put("inventory", inventory); row.put("inventorySlotsBeyondBound", Math.max(0, bag.getSlots() - 64)); return row;
    }

    private static Map<String, Object> activity(ServerLevel level, BlockPos at) {
        Map<String, Object> row = new LinkedHashMap<>(); row.put("position", position(at));
        row.put("loaded", level.isLoaded(at)); row.put("entityTicking", level.isPositionEntityTicking(at)); return row;
    }

    private static String loadedState(ServerLevel level, BlockPos at) {
        return level.isLoaded(at) ? level.getBlockState(at).toString() : "not-loaded";
    }

    private static Object pureWalk(String name, Class<?>[] parameters, Object... arguments) throws Exception {
        Method method = methods.get(name);
        if (method == null) {
            method = Class.forName("com.backwards.colonyautopilot.WorkstationWalk").getDeclaredMethod(name, parameters);
            method.setAccessible(true); methods.put(name, method);
        }
        return method.invoke(null, arguments);
    }

    private static Object field(Object object, String name) throws Exception {
        String key = object.getClass().getName() + ":" + name; Field field = fields.get(key);
        if (field == null) { field = object.getClass().getDeclaredField(name); field.setAccessible(true); fields.put(key, field); }
        return field.get(object);
    }

    private static Map<String, Object> routeState(Object route) throws Exception {
        Map<String, Object> row = new LinkedHashMap<>();
        for (String name : List.of("target", "from", "endpoint", "exact", "timber", "expires")) {
            Object value = field(route, name); row.put(name, value instanceof BlockPos block ? position(block) : value);
        }
        row.put("steps", pathState((Collection<?>) field(route, "steps"))); return row;
    }

    private static Map<String, Object> proofState(Object proof, int depth) throws Exception {
        if (proof == null) return null;
        Map<String, Object> row = new LinkedHashMap<>(); row.put("hall", position((BlockPos) field(proof, "hall")));
        row.put("removed", pathState((Collection<?>) field(proof, "removed")));
        row.put("steps", pathState((Collection<?>) field(proof, "steps")));
        Object nested = field(proof, "actorReturn"); row.put("actorReturnPresent", nested != null);
        if (nested != null && depth < 2) row.put("actorReturn", proofState(nested, depth + 1));
        else if (nested != null) row.put("actorReturnPreviewTruncated", true);
        return row;
    }

    private static Map<String, Object> pathState(Collection<?> values) {
        if (values == null) return null;
        Map<String, Object> row = new LinkedHashMap<>(); row.put("count", values.size());
        Object first = null, last = null;
        for (Object value : values) { if (first == null) first = value; last = value; }
        row.put("first", first instanceof BlockPos block ? position(block) : first);
        row.put("last", last instanceof BlockPos block ? position(block) : last); row.put("preview", preview(values)); return row;
    }

    private static List<Object> preview(Collection<?> values) {
        List<Object> result = new ArrayList<>();
        for (Object value : values) { result.add(value instanceof BlockPos block ? position(block) : String.valueOf(value)); if (result.size() == 8) break; }
        return result;
    }

    private static String position(BlockPos at) { return at == null ? null : at.toShortString(); }

    private static void emit(String key, long now, Map<String, Object> row) throws Exception {
        candidates++;
        Sample sample = samples.get(key);
        if (sample == null) {
            if (samples.size() >= MAX_KEYS) { keyDrops++; return; }
            sample = new Sample(); samples.put(key, sample);
        }
        sample.calls++;
        if (sample.samples >= REPEATS || sample.samples > 0 && now - sample.lastTick < INTERVAL) return;
        if (rows >= MAX_ROWS) { rowDrops++; return; }
        sample.samples++; sample.lastTick = now;
        row.put("sampleForState", sample.samples); row.put("callsForState", sample.calls);
        if (output == null) output = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(
            Files.newOutputStream(Path.of("natural-paid-return-observations.jsonl.gz")), 65536, true), StandardCharsets.UTF_8));
        output.write(JSON.toJson(row)); output.newLine(); output.flush(); rows++;
        if (!"passive-pending-cargo-state".equals(row.get("kind"))) {
            LogUtils.getLogger().info("NATURAL_PAID_RETURN kind={} tick={} citizen={} call={} status={} endpoint={}",
                row.get("kind"), now, row.get("citizen"), row.get("observerCall"), row.get("actualReturnedStatus"), row.get("actualReturnedEndpoint"));
        }
    }

    @SubscribeEvent
    public static synchronized void finish(ServerStoppedEvent ignored) {
        if (!enabled()) return;
        try {
            if (output != null) { output.close(); output = null; }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("scope", "Passive existing-results diagnostic; no return replacement, extra route/proof search, cache lookup, goal/action/clock/world mutation");
            result.put("candidates", candidates); result.put("emittedRows", rows); result.put("stateKeys", samples.size());
            result.put("observedPrepareDryReturnCalls", paidReturnCalls);
            result.put("maxRows", MAX_ROWS); result.put("maxKeys", MAX_KEYS); result.put("samplesPerState", REPEATS); result.put("repeatInterval", INTERVAL);
            result.put("keyDrops", keyDrops); result.put("rowDrops", rowDrops); result.put("captureErrors", captureErrors);
            result.put("contextErrors", contextErrors); result.put("nestedRecordDrops", nestedDrops);
            result.put("unclosedGatherFrames", gathers.get().frames.size()); result.put("unclosedPrepareFrames", prepares.get().frames.size());
            Map<String, Object> counts = new LinkedHashMap<>();
            samples.forEach((key, sample) -> counts.put(key, Map.of("calls", sample.calls, "samples", sample.samples, "lastTick", sample.lastTick)));
            result.put("stateCounts", counts);
            Files.writeString(Path.of("natural-paid-return-summary.json"), new GsonBuilder().serializeNulls().setPrettyPrinting().create().toJson(result) + "\n");
            LogUtils.getLogger().info("NATURAL_PAID_RETURN complete rows={} keys={} errors={} contextErrors={} dropped={}", rows, samples.size(), captureErrors, contextErrors, keyDrops + rowDrops);
        } catch (Exception failure) { failure(failure); }
    }
}
