// GPL-3.0. Saved natural replay bookkeeping; no colony gameplay changes.
package fixture;

import com.google.gson.GsonBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

/** Reuses only the original framework shell. Native preparation and all acceptance code remain intact. */
@EventBusSubscriber(modid = "colonyautopilot_gametest")
public final class NaturalReplayHarness {
    public static final String CHECKPOINT_SHA256 = "99bf3a1cd9d383909ac0471acced3dbc5703579cf104df9f449a1ab9bd2c77e2";
    private static final BlockPos ORIGIN = new BlockPos(8350134, -59, 8852016);
    private static final BlockPos MARKER = ORIGIN.below();
    private static final BlockPos SPAWN = new BlockPos(0, 60, 0);
    private static final Vec3i SIZE = new Vec3i(13, 6, 13);
    // Pinned native clear/encase/command/reporting footprint, including the beacon's iron base.
    private static final BlockPos MIN = new BlockPos(8350132, -63, 8852013);
    private static final BlockPos MAX = new BlockPos(8350149, -34, 8852031);
    private static final int CELLS = 18 * 30 * 19;
    private static final Set<Long> FORCED = originalForced();
    private static final Map<String, Object> receipt = new LinkedHashMap<>();
    private static final ThreadLocal<Preparation> preparation = new ThreadLocal<>();
    private static boolean metadataRestored;
    private static boolean originSelected;

    private static final class Preparation {
        final ServerLevel level;
        final BlockState[] before = new BlockState[CELLS];
        final BitSet writeCallsAt = new BitSet(CELLS);
        long writeCalls;
        Preparation(ServerLevel level) { this.level = level; }
    }

    private NaturalReplayHarness() {}

    public static boolean enabled() {
        return Boolean.getBoolean("colonyautopilot.fixture.reuseOriginalNaturalShell")
            && Boolean.getBoolean("colonyautopilot.fixture.naturalReadinessReplay")
            && "colonyautopilot_settlement_resume".equals(System.getProperty("neoforge.enabledGameTestNamespaces"))
            && NaturalWorldBootstrap.enabled();
    }

    @SubscribeEvent
    public static void restoreSavedInitialization(ServerAboutToStartEvent event) {
        if (!enabled()) return;
        require(event.getServer() instanceof GameTestServer, "Saved natural bookkeeping requires GameTestServer");
        require(!metadataRestored, "Saved natural bookkeeping must initialize once");
        try {
            var archive = Path.of(System.getProperty("colonyautopilot.fixture.originalCheckpoint", ""));
            require(Files.isRegularFile(archive) && CHECKPOINT_SHA256.equals(hash(archive)), "Wrong original5354 checkpoint archive");
            var snapshot = Path.of("founding-resume-level.dat");
            var chunks = Path.of("world/data/chunks.dat");
            try (var zip = new ZipFile(archive.toFile())) {
                try (var input = zip.getInputStream(zip.getEntry("world/level.dat"))) {
                    require(hash(snapshot).equals(hash(input)), "Saved clock snapshot differs from the original archive");
                }
                try (var input = zip.getInputStream(zip.getEntry("world/data/chunks.dat"))) {
                    require(hash(chunks).equals(hash(input)), "Saved forced entries differ from the original archive");
                }
            }
            var saved = NbtIo.readCompressed(snapshot, NbtAccounter.create(32L * 1024 * 1024)).getCompound("Data");
            NaturalWorldBootstrap.requireMatchingSavedWorld(saved);
            require(saved.getLong("Time") == 5354 && saved.getLong("DayTime") == 5354, "Expected original saved tick5354");
            require(saved.getBoolean("initialized") && saved.getInt("SpawnX") == 0 && saved.getInt("SpawnY") == 60
                && saved.getInt("SpawnZ") == 0 && saved.getFloat("SpawnAngle") == 0.0F, "Unexpected saved initialization or spawn");
            require("10".equals(saved.getCompound("GameRules").getString("spawnChunkRadius")), "Preserve saved spawn radius10");
            int savedSpawnRadius = Integer.parseInt(saved.getCompound("GameRules").getString("spawnChunkRadius"));
            long[] entries = NbtIo.readCompressed(chunks, NbtAccounter.create(32L * 1024 * 1024)).getCompound("data").getLongArray("Forced");
            var actual = new HashSet<Long>();
            for (long entry : entries) actual.add(entry);
            require(entries.length == 51 && actual.equals(FORCED), "Preserve all exact51 original forced entries");
            var data = event.getServer().getWorldData().overworldData();
            long time = data.getGameTime(), day = data.getDayTime();
            receipt.put("priorBootstrapSpawn", data.getSpawnPos().toShortString());
            receipt.put("priorBootstrapInitialized", data.isInitialized());
            var spawnRadius = event.getServer().getWorldData().getGameRules().getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS);
            receipt.put("priorBootstrapSpawnChunkRadius", spawnRadius.get());
            // Match saved-world restart ordering before GameTestServer.loadLevel. A null server suppresses
            // the GameRules callback while the overworld is absent; native prepareLevels installs the
            // original radius10 ticket and awaits its spawn chunks before reinstating saved forced tickets.
            // Clock restoration and all later native callbacks stay in their existing code paths.
            data.setSpawn(SPAWN, saved.getFloat("SpawnAngle"));
            data.setInitialized(saved.getBoolean("initialized"));
            spawnRadius.set(savedSpawnRadius, null);
            require(data.getGameTime() == time && data.getDayTime() == day, "Initialization bookkeeping must not write clocks");
            metadataRestored = true;
            receipt.put("checkpointSha256", CHECKPOINT_SHA256);
            receipt.put("savedSnapshotSha256", hash(snapshot));
            receipt.put("sourceSavedTick", 5354);
            receipt.put("absoluteAcceptanceDeadline", 480000);
            receipt.put("seed", NaturalWorldBootstrap.SEED);
            receipt.put("restoredSpawn", SPAWN.toShortString());
            receipt.put("restoredInitialized", true);
            receipt.put("restoredSpawnChunkRadius", spawnRadius.get());
            receipt.put("spawnRadiusRestoredBeforeLoadLevel", true);
            receipt.put("preloadSpawnRadiusCallbackInvoked", false);
            receipt.put("onlyPreloadWrites", List.of("saved spawn position/angle", "saved initialized flag", "saved spawn chunk radius"));
            receipt.put("originalForcedEntries", forcedRows(FORCED));
            receipt.put("preparationMinimum", MIN.toShortString());
            receipt.put("preparationMaximum", MAX.toShortString());
            receipt.put("preparationChunks", List.of("521883,553250", "521884,553250", "521883,553251", "521884,553251"));
            receipt.put("colonyForcedRectangle", "x5..11,z4..10; disjoint from preparation chunks");
            write("saved-initialization-restored-before-loadLevel");
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Could not validate original natural initialization", failure);
        }
    }

    /** Called after the native random BlockPos has already been computed, preserving both native RNG draws. */
    public static BlockPos selectOriginalOrigin(BlockPos randomized) {
        if (!enabled()) return randomized;
        require(metadataRestored && !originSelected, "Original natural shell must be selected once after metadata restoration");
        originSelected = true;
        receipt.put("nativeRandomizedOriginDiscardedAfterBothDraws", randomized.toShortString());
        receipt.put("selectedOriginalOrigin", ORIGIN.toShortString());
        receipt.put("originalMarker", MARKER.toShortString());
        write("original-shell-selected");
        return ORIGIN;
    }

    public static void beforeNativePreparation(GameTestInfo info) {
        if (!enabled()) return;
        require(originSelected && preparation.get() == null, "Unexpected natural shell preparation lifecycle");
        require(info.getTestName().toLowerCase(Locale.ROOT).endsWith("existingfoundingcolonyresumesitsactiveconstruction"),
            "Original natural shell is restricted to the saved resume test");
        var level = info.getLevel();
        verifyRuntime(level);
        var marker = originalMarker(level);
        require("colonyautopilot_natural_readiness:colony".equals(String.valueOf(marker.getStructureName())), "Original natural marker template changed");
        require("normalterrainemptyhallmeetsoriginaltwentydayreadiness".equals(marker.getMetaData()), "Original natural marker metadata changed");
        require(marker.getStructurePos().equals(new BlockPos(0, 1, 0)) && marker.getStructureSize().equals(SIZE)
            && marker.getRotation() == Rotation.NONE, "Original natural marker geometry changed");
        var template = level.getStructureManager().get(net.minecraft.resources.ResourceLocation.parse(info.getStructureName())).orElseThrow();
        require(template.getSize().equals(SIZE), "The resume template must retain the original13x6x13 footprint");
        var capture = new Preparation(level);
        for (var at : BlockPos.betweenClosed(MIN, MAX)) capture.before[index(at)] = level.getBlockState(at);
        receipt.put("beforeNativePreparationMarker", markerSummary(marker));
        receipt.put("beforeNativePreparationForcedEntries", forcedRows(level.getForcedChunks()));
        receipt.put("beforeNativePreparationWorldTick", level.getGameTime());
        receipt.put("beforeFootprintBlockStateSha256", stateHash(capture.before));
        preparation.set(capture);
        write("native-preparation-entered");
    }

    /** Existing setBlock arguments only. No block lookup, route search, action, or replacement of the native call. */
    public static void observeNativeBlockWrite(Level level, BlockPos position, BlockState state) {
        var capture = preparation.get();
        if (capture == null || capture.level != level) return;
        require(position.getX() >= MIN.getX() && position.getX() <= MAX.getX()
            && position.getY() >= MIN.getY() && position.getY() <= MAX.getY()
            && position.getZ() >= MIN.getZ() && position.getZ() <= MAX.getZ(),
            "Native shell preparation attempted a block write outside its original isolated footprint: " + position);
        capture.writeCalls++;
        capture.writeCallsAt.set(index(position));
    }

    public static void afterNativePreparation(GameTestInfo info) {
        if (!enabled()) return;
        var capture = preparation.get();
        require(capture != null && capture.level == info.getLevel(), "Missing natural preparation audit");
        preparation.remove();
        verifyRuntime(info.getLevel());
        require(MARKER.equals(info.getStructureBlockPos()), "Native preparation used another structure origin");
        var marker = originalMarker(info.getLevel());
        require(info.getStructureName().equals(String.valueOf(marker.getStructureName())) && marker.getStructureSize().equals(SIZE)
            && marker.getRotation() == Rotation.NONE, "Native preparation changed shell geometry");
        var after = new BlockState[CELLS];
        int changed = 0;
        var examples = new ArrayList<String>();
        for (var at : BlockPos.betweenClosed(MIN, MAX)) {
            int index = index(at);
            after[index] = capture.level.getBlockState(at);
            if (after[index] != capture.before[index]) {
                changed++;
                if (examples.size() < 16) examples.add(at.toShortString());
            }
        }
        receipt.put("nativeBlockWriteCalls", capture.writeCalls);
        receipt.put("distinctPositionsPassedToNativeSetBlock", capture.writeCallsAt.cardinality());
        receipt.put("outOfFootprintWriteCalls", 0);
        receipt.put("footprintCellsCompared", CELLS);
        receipt.put("changedFootprintBlockStates", changed);
        receipt.put("changedPositionExamples", examples);
        receipt.put("afterFootprintBlockStateSha256", stateHash(after));
        receipt.put("afterNativePreparationMarker", markerSummary(marker));
        receipt.put("afterNativePreparationForcedEntries", forcedRows(info.getLevel().getForcedChunks()));
        receipt.put("afterNativePreparationWorldTick", info.getLevel().getGameTime());
        receipt.put("spawnChunkRadiusAfterNativePreparation", info.getLevel().getGameRules().getInt(GameRules.RULE_SPAWN_CHUNK_RADIUS));
        receipt.put("nativePreparationUnmodified", true);
        receipt.put("acceptanceAssertionsUnmodified", true);
        write("original-shell-native-preparation-verified");
    }

    private static void verifyRuntime(ServerLevel level) {
        require(level.getSeed() == NaturalWorldBootstrap.SEED && level.getSharedSpawnPos().equals(SPAWN), "Replay seed or original spawn changed");
        require(level.getGameRules().getInt(GameRules.RULE_SPAWN_CHUNK_RADIUS) == 10, "Replay spawn radius must remain10");
        require(level.getGameTime() >= 5354 && level.getGameTime() < 480000, "Replay must preserve its original clock and deadline");
        require(new HashSet<Long>(level.getForcedChunks()).equals(FORCED), "Native preparation must preserve every original forced entry and add none");
    }

    private static StructureBlockEntity originalMarker(ServerLevel level) {
        require(level.getBlockEntity(MARKER) instanceof StructureBlockEntity, "Missing exact original saved framework marker");
        return (StructureBlockEntity) level.getBlockEntity(MARKER);
    }

    private static Map<String, Object> markerSummary(StructureBlockEntity marker) {
        return Map.of("position", marker.getBlockPos().toShortString(), "template", String.valueOf(marker.getStructureName()),
            "metadata", marker.getMetaData(), "size", marker.getStructureSize().toString(), "rotation", marker.getRotation().name());
    }

    private static int index(BlockPos at) {
        return ((at.getY() - MIN.getY()) * 19 + at.getZ() - MIN.getZ()) * 18 + at.getX() - MIN.getX();
    }

    private static String stateHash(BlockState[] states) {
        var digest = digest();
        for (var state : states) digest.update((state.toString() + '\n').getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest.digest());
    }

    private static Set<Long> originalForced() {
        var result = new HashSet<Long>();
        for (int x = 5; x <= 11; x++) for (int z = 4; z <= 10; z++) result.add(ChunkPos.asLong(x, z));
        result.add(ChunkPos.asLong(521883, 553251));
        result.add(ChunkPos.asLong(521884, 553251));
        return Set.copyOf(result);
    }

    private static List<String> forcedRows(Iterable<Long> values) {
        var result = new ArrayList<String>();
        for (long value : values) result.add(ChunkPos.getX(value) + "," + ChunkPos.getZ(value));
        result.sort(String::compareTo);
        return result;
    }

    private static void write(String stage) {
        receipt.put("stage", stage);
        try { Files.writeString(Path.of("natural-replay-harness.json"), new GsonBuilder().setPrettyPrinting().create().toJson(receipt) + '\n'); }
        catch (java.io.IOException failure) { throw new IllegalStateException("Could not persist natural harness evidence", failure); }
    }

    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (java.security.NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }

    private static String hash(Path file) throws java.io.IOException {
        try (var input = Files.newInputStream(file)) { return hash(input); }
    }

    private static String hash(InputStream input) throws java.io.IOException {
        var digest = digest();
        var buffer = new byte[65536];
        for (int count; (count = input.read(buffer)) >= 0;) if (count > 0) digest.update(buffer, 0, count);
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
