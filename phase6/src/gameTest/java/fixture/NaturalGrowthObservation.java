// GPL-3.0. Test-only census observation; never creates or ages a citizen.
package fixture;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.minecolonies.api.colony.IColony;
import net.minecraft.gametest.framework.GameTestHelper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Observed native child identities, including their test-output evidence across a copied save. */
final class NaturalGrowthObservation
{
    static final String SIDECAR = "founding-growth-observations.json";
    private static final int MAX_RECORDS = 64, MAX_BYTES = 65536;
    private record Prior(UUID entity, long loadedChildTick, long adultTick) {}

    private static final class Seen
    {
        private final boolean presentAtStart;
        private final boolean childAtFirstObservation;
        private final long firstTick;
        private UUID entity;
        private long loadedChildTick = -1;
        private long adultTick = -1;
        private boolean priorEvidence;

        private Seen(final boolean presentAtStart, final boolean child, final long tick)
        {
            this.presentAtStart = presentAtStart;
            this.childAtFirstObservation = child;
            this.firstTick = tick;
        }
    }

    private final GameTestHelper test;
    private final IColony colony;
    private final Map<Integer, Seen> citizens = new LinkedHashMap<>();
    // Structurally valid source records give no credit until the current loaded
    // citizen and entity UUID match. Keeping a pending child avoids losing its
    // observation if native maturation happens during reload startup.
    private final Map<Integer, Prior> pending = new LinkedHashMap<>();
    private final int initialAdults;

    NaturalGrowthObservation(final GameTestHelper test, final IColony colony)
    {
        this(test, colony, -1);
    }

    NaturalGrowthObservation(final GameTestHelper test, final IColony colony, final long savedSourceClock)
    {
        this.test = test;
        this.colony = colony;
        initialAdults = (int) colony.getCitizenManager().getCitizens().stream().filter(citizen -> !citizen.isChild()).count();
        final long now = test.getLevel().getGameTime();
        for (final var citizen : colony.getCitizenManager().getCitizens())
        {
            citizens.put(citizen.getId(), new Seen(true, citizen.isChild(), now));
        }
        if (savedSourceClock >= 0) { readPrior(savedSourceClock); }
        report();
    }

    void observe()
    {
        final long now = test.getLevel().getGameTime();
        boolean changed = false;
        for (final var citizen : colony.getCitizenManager().getCitizens())
        {
            final Seen seen = citizens.computeIfAbsent(citizen.getId(), id ->
            {
                com.mojang.logging.LogUtils.getLogger().info("NATURAL_GROWTH first_seen tick={} citizen={} child={}", now, id, citizen.isChild());
                return new Seen(false, citizen.isChild(), now);
            });
            final var entity = citizen.getEntity().orElse(null);
            if (entity == null || !entity.isAlive() || entity.level() != test.getLevel()
                  || !test.getLevel().isLoaded(entity.blockPosition())) { continue; }
            if (seen.entity == null) { seen.entity = entity.getUUID(); }
            test.assertTrue(seen.entity.equals(entity.getUUID()), "Growth observation must retain citizen " + citizen.getId() + " entity UUID");
            final Prior prior = pending.remove(citizen.getId());
            if (prior != null)
            {
                changed = true;
                if (prior.entity().equals(entity.getUUID()) && (prior.adultTick() < 0 || !citizen.isChild()))
                {
                    seen.loadedChildTick = prior.loadedChildTick();
                    seen.adultTick = prior.adultTick();
                    seen.priorEvidence = true;
                    com.mojang.logging.LogUtils.getLogger().info("NATURAL_GROWTH prior_verified citizen={} entity={} childTick={} adultTick={} currentTick={}",
                      citizen.getId(), seen.entity, seen.loadedChildTick, seen.adultTick, now);
                }
                else
                {
                    com.mojang.logging.LogUtils.getLogger().warn("NATURAL_GROWTH rejected prior identity/state citizen={}", citizen.getId());
                }
            }
            if (citizen.isChild() && seen.loadedChildTick < 0)
            {
                seen.loadedChildTick = now;
                changed = true;
            }
            if (seen.loadedChildTick >= 0 && now > seen.loadedChildTick && !citizen.isChild() && seen.adultTick < 0)
            {
                seen.adultTick = now;
                changed = true;
                com.mojang.logging.LogUtils.getLogger().info("NATURAL_GROWTH matured tick={} citizen={} entity={} childTick={} presentAtStart={} priorEvidence={}",
                  now, citizen.getId(), seen.entity, seen.loadedChildTick, seen.presentAtStart, seen.priorEvidence);
            }
        }
        if (changed) { persist(); }
    }

    void requireAdditionalAdult()
    {
        observe();
        final long currentAdults = colony.getCitizenManager().getCitizens().stream().filter(citizen -> !citizen.isChild()).count();
        final boolean witnessedMaturation = colony.getCitizenManager().getCitizens().stream().anyMatch(citizen ->
        {
            final Seen seen = citizens.get(citizen.getId());
            return !citizen.isChild() && seen != null && seen.loadedChildTick >= 0 && seen.adultTick > seen.loadedChildTick
              && citizen.getEntity().map(entity -> entity.isAlive() && entity.level() == test.getLevel()
                && test.getLevel().isLoaded(entity.blockPosition()) && entity.getUUID().equals(seen.entity)).orElse(false);
        });
        // More than four adults at reload is not proof of how they arrived.
        test.assertTrue(currentAdults > 4 && witnessedMaturation,
          "Day-40 workforce needs more than four adults and verified native child-to-adult evidence: " + summary());
    }

    void report()
    {
        observe();
        persist();
        com.mojang.logging.LogUtils.getLogger().info("NATURAL_GROWTH census tick={} {}", test.getLevel().getGameTime(), summary());
    }

    private void readPrior(final long savedSourceClock)
    {
        final Path file = Path.of(SIDECAR);
        if (!Files.isRegularFile(file)) { return; }
        try
        {
            if (Files.size(file) > MAX_BYTES) { throw new IllegalArgumentException("sidecar exceeds its size bound"); }
            final var data = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            final long observedAt = number(data, "observedAt", false);
            if (number(data, "version", false) != 1 || number(data, "colony", false) != colony.getID()
                  || !colony.getPermissions().getOwner().toString().equals(data.get("owner").getAsString())
                  || !test.getLevel().dimension().location().toString().equals(data.get("dimension").getAsString())
                  || observedAt > savedSourceClock) { throw new IllegalArgumentException("source identity or clock mismatch"); }
            final var records = data.getAsJsonArray("records");
            if (records.size() > MAX_RECORDS) { throw new IllegalArgumentException("too many source observations"); }
            final var parsed = new LinkedHashMap<Integer, Prior>();
            final var entities = new java.util.HashSet<UUID>();
            for (final var entry : records)
            {
                final var record = entry.getAsJsonObject();
                final long id = number(record, "citizen", false);
                final long child = number(record, "loadedChildTick", false), adult = number(record, "adultTick", true);
                final String rawEntity = record.get("entity").getAsString();
                final UUID entity = UUID.fromString(rawEntity);
                if (id < 1 || id > Integer.MAX_VALUE || child > observedAt || adult >= 0 && (adult <= child || adult > observedAt)
                      || !rawEntity.equals(entity.toString()) || parsed.containsKey((int) id) || !entities.add(entity))
                {
                    throw new IllegalArgumentException("invalid source child/UUID chronology");
                }
                parsed.put((int) id, new Prior(entity, child, adult));
            }
            pending.putAll(parsed);
            com.mojang.logging.LogUtils.getLogger().info("NATURAL_GROWTH prior_pending records={} observedAt={} savedClock={} file={}", pending.size(), observedAt, savedSourceClock, file.toAbsolutePath());
        }
        catch (final java.io.IOException | RuntimeException invalid)
        {
            pending.clear();
            com.mojang.logging.LogUtils.getLogger().warn("NATURAL_GROWTH ignored invalid prior evidence: {}", invalid.toString());
        }
    }

    private static long number(final JsonObject data, final String name, final boolean allowAbsentAdult)
    {
        final var value = data.getAsJsonPrimitive(name);
        final String text = value.getAsString();
        if (!value.isNumber() || !text.matches(allowAbsentAdult ? "-1|0|[1-9][0-9]*" : "0|[1-9][0-9]*"))
        {
            throw new IllegalArgumentException("invalid numeric field " + name);
        }
        return Long.parseLong(text);
    }

    private void persist()
    {
        final var records = new java.util.TreeMap<Integer, Prior>();
        // Preserve an earlier actual child observation while its current entity
        // is still loading. It remains pending, with no acceptance credit.
        pending.forEach((id, prior) -> { if (colony.getCitizenManager().getCivilian(id) != null) { records.put(id, prior); } });
        citizens.forEach((id, seen) ->
        {
            if (seen.loadedChildTick >= 0 && seen.entity != null && colony.getCitizenManager().getCivilian(id) != null)
            {
                records.put(id, new Prior(seen.entity, seen.loadedChildTick, seen.adultTick));
            }
        });
        test.assertTrue(records.size() <= MAX_RECORDS, "Natural growth evidence exceeds its bounded observation format");
        final var data = new JsonObject();
        data.addProperty("version", 1); data.addProperty("colony", colony.getID());
        data.addProperty("owner", colony.getPermissions().getOwner().toString());
        data.addProperty("dimension", test.getLevel().dimension().location().toString());
        data.addProperty("observedAt", test.getLevel().getGameTime());
        final var list = new com.google.gson.JsonArray();
        records.forEach((id, prior) ->
        {
            final var record = new JsonObject(); record.addProperty("citizen", id); record.addProperty("entity", prior.entity().toString());
            record.addProperty("loadedChildTick", prior.loadedChildTick()); record.addProperty("adultTick", prior.adultTick()); list.add(record);
        });
        data.add("records", list);
        final Path target = Path.of(SIDECAR), temporary = Path.of(SIDECAR + ".tmp");
        try
        {
            final String json = new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(data) + "\n";
            if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) { throw new java.io.IOException("growth sidecar exceeds its size bound"); }
            Files.writeString(temporary, json, StandardCharsets.UTF_8);
            try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (final java.nio.file.AtomicMoveNotSupportedException unsupported) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
        }
        catch (final java.io.IOException failure) { test.fail("Cannot save native growth observation evidence: " + failure); }
    }

    private String summary()
    {
        return "initialAdults=" + initialAdults + " pendingPrior=" + pending.size() + " citizens=" + citizens.entrySet().stream().map(entry ->
          entry.getKey() + ":initial=" + entry.getValue().presentAtStart + ":firstChild=" + entry.getValue().childAtFirstObservation
            + ":firstTick=" + entry.getValue().firstTick + ":loadedChildTick=" + entry.getValue().loadedChildTick
            + ":adultTick=" + entry.getValue().adultTick + ":entity=" + entry.getValue().entity + ":prior=" + entry.getValue().priorEvidence).toList();
    }
}
