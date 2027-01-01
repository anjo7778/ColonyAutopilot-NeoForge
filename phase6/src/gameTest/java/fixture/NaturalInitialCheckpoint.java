// GPL-3.0. Fixture-only normal save and exact archive at the first native four-founder census.
package fixture;

import com.google.gson.GsonBuilder;
import com.minecolonies.core.colony.Colony;
import com.mojang.logging.LogUtils;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Save-only observation. No clock, inventory, health, job, order or population writes. */
final class NaturalInitialCheckpoint {
    private static final long MAX_ARCHIVE_INPUT = 200L * 1024 * 1024;
    private record Payload(Path source, String entry, long bytes, long modifiedMillis, String sha256) {}
    private final GameTestHelper test;
    private final Colony colony;
    private final NaturalGrowthObservation growth;
    private final boolean firstBuilder;
    private final String stem;
    private boolean attempted;

    NaturalInitialCheckpoint(GameTestHelper test, Colony colony, NaturalGrowthObservation growth) {
        this(test, colony, growth, false);
    }

    private NaturalInitialCheckpoint(GameTestHelper test, Colony colony, NaturalGrowthObservation growth, boolean firstBuilder) {
        this.test = test;
        this.colony = colony;
        this.growth = growth;
        this.firstBuilder = firstBuilder;
        this.stem = firstBuilder ? "natural-first-paid-builder" : "natural-first-four-founders";
    }

    static NaturalInitialCheckpoint firstPaidBuilder(GameTestHelper test, Colony colony, NaturalGrowthObservation growth) {
        return new NaturalInitialCheckpoint(test, colony, growth, true);
    }

    void observe() {
        if (attempted) return;
        if (firstBuilder) {
            if (!builderMilestone()) return;
        } else if (colony.getCitizenManager().getCurrentCitizenCount() != 4
            || colony.getCitizenManager().getCitizens().stream().anyMatch(c -> c.getEntity().map(e -> !e.isAlive()).orElse(true))) return;
        attempted = true;
        try {
            capture();
        } catch (IOException failure) {
            throw new IllegalStateException("Could not preserve the native milestone checkpoint", failure);
        }
    }

    private void capture() throws IOException {
        var level = test.getLevel();
        var server = level.getServer();
        long tick = level.getGameTime(), dayTime = level.getDayTime(), startedNanos = System.nanoTime();
        var world = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        var run = Path.of("").toAbsolutePath().normalize();
        growth.report();
        // The normal synchronous save flushes chunk/entity/POI/data storage before copying.
        server.saveEverything(false, true, true);
        var saved = NbtIo.readCompressed(world.resolve("level.dat"), NbtAccounter.create(32L * 1024 * 1024)).getCompound("Data");
        test.assertTrue(saved.getLong("Time") == tick && saved.getLong("DayTime") == dayTime,
          "The initial checkpoint must contain the actual native clock, without a reset");
        var files = new LinkedHashMap<String, Path>();
        collect(world, "world/", files);
        collect(run.resolve("config"), "config/", files);
        for (String name : new String[] { "server.properties", "natural-world-bootstrap.json", "natural-runtime-registry.json", NaturalGrowthObservation.SIDECAR }) {
            if (Files.isRegularFile(run.resolve(name))) files.put(name, run.resolve(name));
        }
        long total = 0;
        for (var source : files.values()) total += Files.size(source);
        var receipt = new LinkedHashMap<String, Object>();
        receipt.put("checkpointKind", stem);
        receipt.put("stage", firstBuilder ? "first-observed-paid-Builder-kit-or-native-Builder-registration; original clock and paid work retained"
          : "first-four-founders; actual native activity before this observation is retained, not time-zero");
        receipt.put("worldTick", tick);
        receipt.put("dayTime", dayTime);
        receipt.put("nativeSaveAndFlush", true);
        receipt.put("clockReset", false);
        receipt.put("originalReadinessDeadline", 480000L);
        receipt.put("worldRoot", world.toString());
        receipt.put("archiveInputBytes", total);
        receipt.put("archiveInputSizeBound", MAX_ARCHIVE_INPUT);
        receipt.put("nativeCitizens", colony.getCitizenManager().getCitizens().stream().map(c -> Map.of(
          "id", c.getId(), "entity", c.getEntity().orElseThrow().getUUID().toString(), "child", c.isChild(),
          "job", c.getJob() == null ? "none" : c.getJob().getJobRegistryEntry().getKey().toString(),
          "position", c.getEntity().orElseThrow().position().toString(),
          "inventory", java.util.stream.IntStream.range(0, c.getInventory().getSlots())
            .mapToObj(slot -> c.getInventory().getStackInSlot(slot).saveOptional(level.registryAccess()).toString()).toList())).toList());
        receipt.put("alreadyPresentNativeBuildings", colony.getServerBuildingManager().getBuildings().values().stream()
          .map(b -> b.getBuildingType().getBuildingBlock() + ":level=" + b.getBuildingLevel() + ":at=" + b.getID()).toList());
        receipt.put("alreadyPresentNativeOrders", colony.getWorkManager().getWorkOrders().values().stream()
          .map(o -> "#" + o.getID() + ":" + o.getLocation() + ":level=" + o.getTargetLevel() + ":claimed=" + o.isClaimed()).toList());
        var hall = colony.getServerBuildingManager().getTownHall();
        if (hall != null && level.getBlockEntity(hall.getID()) instanceof com.minecolonies.core.tileentities.TileEntityRack rack) {
            receipt.put("actualHallInventory", java.util.stream.IntStream.range(0, rack.getInventory().getSlots())
              .filter(slot -> !rack.getInventory().getStackInSlot(slot).isEmpty())
              .mapToObj(slot -> slot + ":" + rack.getInventory().getStackInSlot(slot).save(level.registryAccess())).toList());
        }
        receipt.put("movementTrace", "Kept separately as the complete streamed run trace; never copied while its GZIP stream is open");
        if (total > MAX_ARCHIVE_INPUT) {
            receipt.put("archiveStatus", "not-created-input-exceeds-declared-200MiB-bound; native save succeeded but no immutable initial archive is claimed");
            writeJson(run.resolve(stem + "-receipt.json"), receipt);
            LogUtils.getLogger().warn("NATURAL_INITIAL_CHECKPOINT skipped archive at tick={} inputBytes={} bound={}", tick, total, MAX_ARCHIVE_INPUT);
            return;
        }

        var archive = run.resolve(stem + "-checkpoint.zip");
        var payloads = new ArrayList<Payload>();
        try (var output = new ZipOutputStream(Files.newOutputStream(archive, StandardOpenOption.CREATE_NEW))) {
            output.setLevel(1);
            for (var item : files.entrySet()) {
                var source = item.getValue();
                long bytes = Files.size(source), modified = Files.getLastModifiedTime(source).toMillis();
                var entry = new ZipEntry(item.getKey());
                entry.setTime(modified);
                output.putNextEntry(entry);
                var digest = digest();
                long written = 0;
                try (var input = Files.newInputStream(source)) {
                    var buffer = new byte[65536];
                    for (int count; (count = input.read(buffer)) >= 0; ) {
                        if (count == 0) continue;
                        output.write(buffer, 0, count);
                        digest.update(buffer, 0, count);
                        written += count;
                    }
                }
                output.closeEntry();
                test.assertTrue(written == bytes, "A checkpoint payload changed length during the synchronous archive");
                payloads.add(new Payload(source, item.getKey(), bytes, modified, HexFormat.of().formatHex(digest.digest())));
            }
            var manifest = payloads.stream().map(p -> Map.of("entry", p.entry(), "bytes", p.bytes(), "sha256", p.sha256(), "modifiedMillis", p.modifiedMillis())).toList();
            var manifestText = new GsonBuilder().setPrettyPrinting().create().toJson(manifest) + "\n";
            output.putNextEntry(new ZipEntry("_checkpoint/full-file-manifest.json"));
            output.write(manifestText.getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
            Files.writeString(run.resolve(stem + "-manifest.json"), manifestText, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        }
        // Compare every archived payload to the retained source while the simulation remains at the same tick.
        try (var zip = new ZipFile(archive.toFile())) {
            for (var payload : payloads) {
                var entry = zip.getEntry(payload.entry());
                var crc = new CRC32();
                String archived;
                try (var input = zip.getInputStream(entry)) { archived = hash(input, crc); }
                String original;
                try (var input = Files.newInputStream(payload.source())) { original = hash(input, null); }
                test.assertTrue(entry.getSize() == payload.bytes() && entry.getCrc() == crc.getValue()
                  && archived.equals(payload.sha256()) && original.equals(payload.sha256()),
                  "The initial archive must match every native saved payload exactly: " + payload.entry());
            }
        }
        test.assertTrue(level.getGameTime() == tick && level.getDayTime() == dayTime, "Archival must not advance or reset the game clock");
        receipt.put("archiveStatus", "complete-every-payload-SHA256-and-CRC-verified");
        receipt.put("archive", archive.toString());
        receipt.put("archiveBytes", Files.size(archive));
        try (var input = Files.newInputStream(archive)) { receipt.put("archiveSha256", hash(input, null)); }
        receipt.put("payloadFileCount", payloads.size());
        receipt.put("worldTickAfterArchive", level.getGameTime());
        receipt.put("wallMilliseconds", (System.nanoTime() - startedNanos) / 1000000L);
        writeJson(run.resolve(stem + "-receipt.json"), receipt);
        LogUtils.getLogger().info("NATURAL_MILESTONE_CHECKPOINT kind={} complete tick={} files={} archiveBytes={} sha256={} wallMilliseconds={}",
          stem, tick, payloads.size(), receipt.get("archiveBytes"), receipt.get("archiveSha256"), receipt.get("wallMilliseconds"));
    }

    private boolean builderMilestone() {
        if (colony.getServerBuildingManager().getBuildings().values().stream()
            .anyMatch(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder.class::isInstance)) return true;
        var item = com.minecolonies.api.blocks.ModBlocks.blockHutBuilder.asItem();
        for (var citizen : colony.getCitizenManager().getCitizens()) {
            var bag = citizen.getInventory();
            for (int slot = 0; slot < bag.getSlots(); slot++) if (bag.getStackInSlot(slot).is(item)) return true;
        }
        var hall = colony.getServerBuildingManager().getTownHall();
        if (hall != null && test.getLevel().getBlockEntity(hall.getID()) instanceof com.minecolonies.core.tileentities.TileEntityRack rack) {
            for (int slot = 0; slot < rack.getInventory().getSlots(); slot++) if (rack.getInventory().getStackInSlot(slot).is(item)) return true;
        }
        return false;
    }

    private static void collect(Path root, String prefix, Map<String, Path> files) throws IOException {
        if (!Files.isDirectory(root)) return;
        try (var walk = Files.walk(root)) {
            for (var file : walk.filter(Files::isRegularFile).sorted().toList()) {
                if (Files.isSymbolicLink(file)) throw new IOException("Native checkpoint unexpectedly contains a symbolic link: " + file);
                files.put(prefix + root.relativize(file).toString().replace('\\', '/'), file);
            }
        }
    }

    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (java.security.NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }

    private static String hash(InputStream input, CRC32 crc) throws IOException {
        var digest = digest();
        var buffer = new byte[65536];
        for (int count; (count = input.read(buffer)) >= 0; ) {
            if (count == 0) continue;
            digest.update(buffer, 0, count);
            if (crc != null) crc.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void writeJson(Path file, Object value) throws IOException {
        Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(value) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
    }
}
