// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Archived objectives retain native identities independently of addon load order. */
final class AddonOrders extends SavedData
{
    static final int MAX_REQUESTS = 64;
    static final int MAX_PER_OWNER = 16;
    static final int MAX_ARCHIVED = 4_096;
    private static final String FILE = "colonyautopilot_addon_orders";
    private static final int FORMAT = 3;
    private static final int LEGACY_GRANT_MASK = 255;
    private static final int INCIDENT_GRANT = 256;
    private static final int PROGRESSION_GRANT = 512;
    private static final int MILITARY_GRANT = 1_024;
    private static final int MAX_KNOWN_STUDIES = 4_096;
    private static final Factory<AddonOrders> FACTORY = new Factory<>(AddonOrders::new, AddonOrders::read, null);
    private final Map<Integer, Ledger> ledgers = new LinkedHashMap<>();
    private final Map<ResourceLocation, ResourceLocation> knownStudies = new LinkedHashMap<>();
    private boolean unsupportedFormat;
    private CompoundTag unsupportedSnapshot;

    record Key(String owner, ResourceLocation id) {}
    record Entry(Key key, Request request, Result result, String nativeKey, long changedAt, long retryAt, AddonReservation reservation)
    {
        Entry(final Key key, final Request request, final Result result, final String nativeKey, final long changedAt, final long retryAt)
        {
            this(key, request, result, nativeKey, changedAt, retryAt, AddonReservation.EMPTY);
        }

        Entry update(final State state, final String reason, final String nativeKey, final long now, final long retryAt)
        {
            final String text = reason.length() > 256 ? reason.substring(0, 255) + "…" : reason;
            return new Entry(key, request, new Result(state, text, result.measurements()), nativeKey, now, retryAt, reservation);
        }

        Entry reserve(final State state, final String detail, final AddonReservation next, final long now, final long retry)
        {
            final int count = ((Resource) AddonRuntime.unwrap(request.objective())).count();
            return new Entry(key, request, new Result(state, detail, next.measurements(count)), "reservation", now, retry, next);
        }

        Entry delivery(final State state, final String detail, final String token, final int delivered, final long now, final long retry)
        {
            final int count = ((Resource) AddonRuntime.unwrap(request.objective())).count();
            if (delivered < 0 || delivered > count) { throw new IllegalArgumentException("Invalid native delivery quantity"); }
            return new Entry(key, request, new Result(state, detail, Map.of("delivered", (long) delivered, "remaining", (long) count - delivered,
              "requested", (long) count)), token, now, retry, reservation);
        }
    }

    private static final class Ledger
    {
        final Map<Key, Entry> entries = new LinkedHashMap<>();
        // Permanent exact request receipts. Never discard one to admit new work.
        final Map<Key, Entry> archived = new LinkedHashMap<>();
        final Map<String, Integer> permissions = new LinkedHashMap<>();
        String progressionOwner;
        String militaryOwner;
        boolean militaryNative;
        boolean receiptIntegrityLost;
    }

    static AddonOrders get(final ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(FACTORY, FILE);
    }

    static AddonOrders find(final ServerLevel level)
    {
        return level.getDataStorage().get(FACTORY, FILE);
    }

    boolean knowsStudy(final ResourceLocation branch, final ResourceLocation study)
    {
        return branch.equals(knownStudies.get(study));
    }

    boolean knowsStudyId(final ResourceLocation study) { return knownStudies.containsKey(study); }

    void observeStudies(final Map<ResourceLocation, ResourceLocation> installed)
    {
        if (unsupportedFormat) { return; }
        installed.forEach((study, branch) -> {
            if (knownStudies.containsKey(study) || knownStudies.size() < MAX_KNOWN_STUDIES)
            {
                if (!branch.equals(knownStudies.put(study, branch))) { setDirty(); }
            }
        });
    }

    boolean authorized(final int colony, final String owner, final Capability capability)
    {
        final var ledger = ledgers.get(colony);
        return ledger != null && (ledger.permissions.getOrDefault(owner, 0) & mask(capability)) != 0;
    }

    boolean permission(final int colony, final String owner, final Capability capability, final boolean allow)
    {
        if (unsupportedFormat) { return false; }
        final var ledger = ledgers.computeIfAbsent(colony, ignored -> new Ledger());
        final int before = ledger.permissions.getOrDefault(owner, 0);
        final int after = allow ? before | mask(capability) : before & ~mask(capability);
        if (before == after || before == 0 && ledger.permissions.size() >= MAX_REQUESTS)
        {
            return false;
        }
        if (after == 0)
        {
            ledger.permissions.remove(owner);
        }
        else
        {
            ledger.permissions.put(owner, after);
        }
        setDirty();
        return true;
    }

    String progressionOwner(final int colony)
    {
        final var ledger = ledgers.get(colony);
        return ledger == null ? null : ledger.progressionOwner;
    }

    boolean selectProgression(final int colony, final String owner)
    {
        if (unsupportedFormat) { return false; }
        if (owner != null && (!validOwner(owner) || !authorized(colony, owner, Capability.PROGRESSION))
              || java.util.Objects.equals(progressionOwner(colony), owner))
        {
            return false;
        }
        ledgers.get(colony).progressionOwner = owner;
        setDirty();
        return true;
    }

    String militaryOwner(final int colony)
    {
        final var ledger = ledgers.get(colony);
        return ledger == null ? null : ledger.militaryOwner;
    }

    /** An opaque newer save is not evidence that its military authority was released. */
    boolean militaryAuthorityReadable() { return !unsupportedFormat; }

    boolean selectMilitary(final int colony, final String owner)
    {
        if (unsupportedFormat) { return false; }
        if (owner != null && (!validOwner(owner) || !authorized(colony, owner, Capability.MILITARY))) { return false; }
        final var ledger = ledgers.computeIfAbsent(colony, ignored -> new Ledger());
        if (java.util.Objects.equals(ledger.militaryOwner, owner) && ledger.militaryNative == (owner == null)) { return false; }
        ledger.militaryOwner = owner;
        ledger.militaryNative = owner == null;
        setDirty();
        return true;
    }

    /** An explicit native-control choice survives provider auto-claim ticks and reloads. */
    boolean claimMilitary(final int colony, final String owner)
    {
        if (unsupportedFormat || !validOwner(owner) || !authorized(colony, owner, Capability.MILITARY)) { return false; }
        final var ledger = ledgers.get(colony);
        if (ledger.militaryNative) { return false; }
        return ledger.militaryOwner == null ? selectMilitary(colony, owner) : owner.equals(ledger.militaryOwner);
    }

    private static int mask(final Capability capability)
    {
        return switch (capability)
        {
            case CONSTRUCTION -> 1;
            case RESOURCES -> 2;
            case WORKFORCE -> 4;
            case RESEARCH -> 8;
            case STRATEGY -> 16;
            case INFRASTRUCTURE -> 32;
            case PROFILES -> 64;
            case REGIONS -> 128;
            case INCIDENTS -> INCIDENT_GRANT;
            case PROGRESSION -> PROGRESSION_GRANT;
            case MILITARY -> MILITARY_GRANT;
        };
    }

    Entry get(final int colony, final Key key)
    {
        final var ledger = ledgers.get(colony);
        return ledger == null ? null : ledger.entries.containsKey(key) ? ledger.entries.get(key) : ledger.archived.get(key);
    }

    List<Entry> entries(final int colony)
    {
        final var ledger = ledgers.get(colony);
        return ledger == null ? List.of() : List.copyOf(ledger.entries.values());
    }

    boolean add(final Entry entry)
    {
        final int colony = entry.request().colony().id();
        final var ledger = ledgers.computeIfAbsent(colony, ignored -> new Ledger());
        if (unsupportedFormat || ledger.receiptIntegrityLost || ledger.entries.containsKey(entry.key()) || ledger.archived.containsKey(entry.key()))
        {
            return false;
        }
        if (ledger.entries.values().stream().filter(other -> other.key().owner().equals(entry.key().owner())).count() >= MAX_PER_OWNER)
        {
            final var obsolete = ledger.entries.values().stream().filter(other -> other.key().owner().equals(entry.key().owner())
              && terminal(other.result().state())).findFirst().orElse(null);
            if (obsolete == null || !archive(ledger, obsolete))
            {
                return false;
            }
        }
        if (ledger.entries.size() >= MAX_REQUESTS)
        {
            final var obsolete = ledger.entries.values().stream().filter(other -> terminal(other.result().state())).findFirst().orElse(null);
            if (obsolete == null || !archive(ledger, obsolete))
            {
                return false;
            }
        }
        put(entry);
        return true;
    }

    private boolean archive(final Ledger ledger, final Entry entry)
    {
        if (!terminal(entry.result().state()) || ledger.archived.size() >= MAX_ARCHIVED) { return false; }
        ledger.archived.put(entry.key(), entry);
        ledger.entries.remove(entry.key());
        setDirty();
        return true;
    }

    int archivedCount(final int colony)
    {
        final var ledger = ledgers.get(colony);
        return ledger == null ? 0 : ledger.archived.size();
    }

    void put(final Entry entry)
    {
        final var ledger = ledgers.computeIfAbsent(entry.request().colony().id(), ignored -> new Ledger());
        // Archived terminal receipts are immutable; replay cannot reopen paid work.
        if (unsupportedFormat || ledger.archived.containsKey(entry.key())) { return; }
        final var entries = ledger.entries;
        if (!entry.equals(entries.put(entry.key(), entry)))
        {
            setDirty();
        }
    }

    void forget(final int colony)
    {
        if (unsupportedFormat) { return; }
        if (ledgers.remove(colony) != null)
        {
            setDirty();
        }
    }

    static boolean terminal(final State state)
    {
        return state == State.REJECTED || state == State.FAILED || state == State.CANCELLED || state == State.COMPLETED;
    }

    @Override
    public CompoundTag save(final CompoundTag root, final HolderLookup.Provider registries)
    {
        // A downgrade cannot understand future native identities. Preserve the
        // complete opaque record so a later supported version can recover them.
        if (unsupportedSnapshot != null) { return unsupportedSnapshot.copy(); }
        root.putInt("format", FORMAT);
        root.putBoolean("incidentGrants", true);
        root.putBoolean("progressionGrants", true);
        root.putBoolean("militaryGrants", true);
        root.putBoolean("unsupportedFormat", unsupportedFormat);
        final var studies = new CompoundTag();
        knownStudies.forEach((study, branch) -> studies.putString(study.toString(), branch.toString()));
        if (!studies.isEmpty()) { root.put("providerStudies", studies); }
        final var colonies = new ListTag();
        ledgers.forEach((id, ledger) -> {
            if (ledger.entries.isEmpty() && ledger.archived.isEmpty() && ledger.permissions.isEmpty()
                && ledger.progressionOwner == null && ledger.militaryOwner == null && !ledger.militaryNative && !ledger.receiptIntegrityLost)
            {
                return;
            }
            final var colony = new CompoundTag();
            colony.putInt("id", id);
            final var permissions = new CompoundTag();
            ledger.permissions.forEach(permissions::putInt);
            colony.put("grants", permissions);
            if (ledger.progressionOwner != null) { colony.putString("progressionOwner", ledger.progressionOwner); }
            if (ledger.militaryOwner != null) { colony.putString("militaryOwner", ledger.militaryOwner); }
            colony.putBoolean("militaryNative", ledger.militaryNative);
            colony.putBoolean("receiptIntegrityLost", ledger.receiptIntegrityLost);
            final var requests = new ListTag();
            ledger.entries.values().forEach(entry -> requests.add(write(entry)));
            colony.put("orders", requests);
            final var receipts = new ListTag();
            ledger.archived.values().forEach(entry -> receipts.add(write(entry)));
            colony.put("receipts", receipts);
            colonies.add(colony);
        });
        root.put("colonies", colonies);
        return root;
    }

    static AddonOrders read(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final var data = new AddonOrders();
        if (root.getInt("format") != 1 && root.getInt("format") != 2 && root.getInt("format") != FORMAT)
        {
            data.unsupportedFormat = true;
            data.unsupportedSnapshot = root.copy();
            return data;
        }
        data.unsupportedFormat = root.getBoolean("unsupportedFormat");
        final int grantMask = LEGACY_GRANT_MASK | (root.getBoolean("incidentGrants") ? INCIDENT_GRANT : 0)
          | (root.getBoolean("progressionGrants") ? PROGRESSION_GRANT : 0)
          | (root.getBoolean("militaryGrants") ? MILITARY_GRANT : 0);
        final var studies = root.getCompound("providerStudies");
        studies.getAllKeys().stream().limit(MAX_KNOWN_STUDIES).forEach(key -> {
            final var study = ResourceLocation.tryParse(key);
            final String value = studies.getString(key);
            final var branch = ResourceLocation.tryParse(value);
            if (study != null && branch != null && key.length() <= 160 && value.length() <= 160 && validOwner(study.getNamespace()))
            {
                data.knownStudies.put(study, branch);
            }
        });
        for (final Tag tag : root.getList("colonies", Tag.TAG_COMPOUND))
        {
            final var colony = (CompoundTag) tag;
            final int id = colony.getInt("id");
            if (id <= 0)
            {
                continue;
            }
            final var ledger = new Ledger();
            final var grants = colony.getCompound("grants");
            grants.getAllKeys().stream().sorted().limit(MAX_REQUESTS).filter(AddonOrders::validOwner)
              .forEach(owner -> ledger.permissions.put(owner, grants.getInt(owner) & grantMask));
            final String selected = colony.getString("progressionOwner");
            if (root.getBoolean("progressionGrants") && validOwner(selected)) { ledger.progressionOwner = selected; }
            final String military = colony.getString("militaryOwner");
            if (root.getBoolean("militaryGrants") && validOwner(military)) { ledger.militaryOwner = military; }
            ledger.militaryNative = root.getBoolean("militaryGrants") && ledger.militaryOwner == null && colony.getBoolean("militaryNative");
            ledger.receiptIntegrityLost = colony.getBoolean("receiptIntegrityLost");
            final var orders = colony.getList("orders", Tag.TAG_COMPOUND);
            if (orders.size() > MAX_REQUESTS) { ledger.receiptIntegrityLost = true; }
            for (final Tag raw : orders.stream().limit(MAX_REQUESTS).toList())
            {
                try
                {
                    final Entry entry = readEntry(id, (CompoundTag) raw);
                    if (ledger.entries.keySet().stream().filter(key -> key.owner().equals(entry.key().owner())).count() < MAX_PER_OWNER)
                    {
                        if (ledger.entries.putIfAbsent(entry.key(), entry) != null) { ledger.receiptIntegrityLost = true; }
                    }
                    else { ledger.receiptIntegrityLost = true; }
                }
                catch (final RuntimeException malformed)
                {
                    // Other valid work can continue, but a lost native identity
                    // cannot authorize a fresh payment under the same request ID.
                    ledger.receiptIntegrityLost = true;
                }
            }
            final var receipts = colony.getList("receipts", Tag.TAG_COMPOUND);
            if (receipts.size() > MAX_ARCHIVED) { ledger.receiptIntegrityLost = true; }
            for (final Tag raw : receipts.stream().limit(MAX_ARCHIVED).toList())
            {
                try
                {
                    final Entry entry = readEntry(id, (CompoundTag) raw);
                    if (!terminal(entry.result().state()) || ledger.entries.containsKey(entry.key()) || ledger.archived.containsKey(entry.key()))
                    {
                        ledger.receiptIntegrityLost = true;
                    }
                    else { ledger.archived.put(entry.key(), entry); }
                }
                catch (final RuntimeException malformed)
                {
                    // Never convert a corrupt once-only payment receipt into permission to pay again.
                    ledger.receiptIntegrityLost = true;
                }
            }
            final var existing = data.ledgers.putIfAbsent(id, ledger);
            if (existing != null) { existing.receiptIntegrityLost = true; }
        }
        return data;
    }

    static boolean validOwner(final String owner)
    {
        return owner != null && owner.matches("[a-z][a-z0-9_]{1,63}");
    }

    private static CompoundTag write(final Entry entry)
    {
        final var tag = new CompoundTag();
        final var request = entry.request();
        tag.putString("owner", entry.key().owner());
        tag.putString("id", request.id().toString());
        tag.putString("dimension", request.colony().dimension().toString());
        tag.putInt("priority", request.priority());
        tag.putString("state", entry.result().state().name());
        tag.putString("detail", entry.result().detail());
        tag.putString("native", entry.nativeKey());
        tag.putLong("changed", entry.changedAt());
        tag.putLong("retry", entry.retryAt());
        if (!entry.reservation().equals(AddonReservation.EMPTY))
        {
            final var commitment = new CompoundTag();
            commitment.putInt("reserved", entry.reservation().amount());
            commitment.putInt("released", entry.reservation().released());
            commitment.putLong("expires", entry.reservation().expiresAt());
            tag.put("reservation", commitment);
        }
        if (!entry.result().measurements().isEmpty() && AddonRuntime.unwrap(request.objective()) instanceof AdapterWork)
        {
            final var measurements = new CompoundTag();
            entry.result().measurements().forEach(measurements::putLong);
            tag.put("measurements", measurements);
        }
        final long delivered = entry.result().measurements().getOrDefault("delivered", 0L);
        if (delivered > 0) { tag.putInt("delivered", Math.toIntExact(delivered)); }
        tag.put("objective", writeObjective(request.objective()));
        if (request.region() != null)
        {
            final var region = new CompoundTag();
            region.putString("id", request.region().id().toString());
            region.putLong("min", request.region().min().asLong());
            region.putLong("max", request.region().max().asLong());
            tag.put("region", region);
        }
        final var requirements = new ListTag();
        request.requirements().forEach(requirement -> {
            final var row = new CompoundTag();
            row.putString("type", requirement.type().name());
            if (requirement.key() != null) { row.putString("key", requirement.key().toString()); }
            row.putInt("amount", requirement.amount());
            if (requirement.qualifier() != null) { row.putString("qualifier", requirement.qualifier().toString()); }
            requirements.add(row);
        });
        tag.put("requirements", requirements);
        return tag;
    }

    private static Entry readEntry(final int colony, final CompoundTag tag)
    {
        final String owner = tag.getString("owner");
        final var id = id(tag, "id");
        if (!validOwner(owner) || !id.getNamespace().equals(owner))
        {
            throw new IllegalArgumentException("Invalid saved addon owner");
        }
        final List<Requirement> requirements = new ArrayList<>();
        for (final Tag raw : tag.getList("requirements", Tag.TAG_COMPOUND).stream().limit(16).toList())
        {
            final var row = (CompoundTag) raw;
            requirements.add(new Requirement(RequirementType.valueOf(row.getString("type")), optionalId(row, "key"), row.getInt("amount"), optionalId(row, "qualifier")));
        }
        final var location = tag.getCompound("region");
        final Region region = tag.contains("region", Tag.TAG_COMPOUND)
          ? new Region(id(location, "id"), position(location, "min"), position(location, "max")) : null;
        final var request = new Request(new ColonyRef(id(tag, "dimension"), colony), id, tag.getInt("priority"),
          readObjective(tag.getCompound("objective"), true), region, requirements);
        final String nativeKey = tag.getString("native");
        validateNativeIdentity(nativeKey);
        final String detail = tag.getString("detail");
        final var state = State.valueOf(tag.getString("state"));
        final long retry = Math.max(0, tag.getLong("retry"));
        final Objective action = request.objective() instanceof Strategic strategy ? strategy.action() : request.objective();
        final AddonReservation reservation;
        final Map<String, Long> measurements;
        if (action instanceof Resource supply && (supply.use() == ResourceUse.RESERVE || supply.use() == ResourceUse.RESERVE_PARTIAL))
        {
            final var saved = tag.getCompound("reservation");
            reservation = tag.contains("reservation", Tag.TAG_COMPOUND)
              ? new AddonReservation(saved.getInt("reserved"), saved.getInt("released"), saved.getLong("expires"))
              : nativeKey.equals("reservation") && (state == State.STARTED || state == State.SUSPENDED) && supply.use() == ResourceUse.RESERVE
                ? new AddonReservation(supply.count(), 0, retry) : AddonReservation.EMPTY;
            reservation.remaining(supply.count());
            measurements = reservation.measurements(supply.count());
        }
        else if (action instanceof AdapterWork)
        {
            reservation = AddonReservation.EMPTY;
            final var saved = tag.getCompound("measurements");
            final var values = new LinkedHashMap<String, Long>();
            for (final String key : List.of("requested", "arrived", "estimatedTicks"))
            {
                if (saved.contains(key, Tag.TAG_LONG)) { values.put(key, saved.getLong(key)); }
            }
            measurements = values;
        }
        else if (action instanceof Resource supply && supply.destination() != null)
        {
            reservation = AddonReservation.EMPTY;
            final int delivered = tag.contains("delivered", Tag.TAG_INT) ? tag.getInt("delivered") : state == State.COMPLETED ? supply.count() : 0;
            if (delivered < 0 || delivered > supply.count()) { throw new IllegalArgumentException("Invalid saved delivery quantity"); }
            measurements = Map.of("requested", (long) supply.count(), "delivered", (long) delivered, "remaining", (long) supply.count() - delivered);
        }
        else
        {
            reservation = AddonReservation.EMPTY;
            measurements = Map.of();
        }
        return new Entry(new Key(owner, id), request, new Result(state, detail.substring(0, Math.min(256, detail.length())), measurements),
          nativeKey, Math.max(0, tag.getLong("changed")), retry, reservation);
    }

    private static void validateNativeIdentity(final String nativeKey)
    {
        if (nativeKey.isEmpty() || List.of("research", "research-supply", "reservation", "production", "adapter").contains(nativeKey)) { return; }
        final String[] parts = nativeKey.length() <= 256 ? nativeKey.split("\\|", -1) : new String[0];
        if ((parts.length == 2 || parts.length == 3) && parts[0].equals("delivery"))
        {
            java.util.UUID.fromString(parts[1]);
            if (parts.length == 2) { return; }
            final int batch = Integer.parseInt(parts[2]);
            if (batch > 0 && batch <= com.backwards.colonyautopilot.api.AddonApi.MAX_STACKED_ITEMS) { return; }
        }
        if ((parts.length == 2 || parts.length == 3) && parts[0].equals("infra"))
        {
            Long.parseLong(parts[1]);
            if (parts.length == 2 || Integer.parseInt(parts[2]) > 0) { return; }
        }
        if (parts.length == 4 && parts[0].equals("build"))
        {
            final int order = Integer.parseInt(parts[1]);
            Long.parseLong(parts[2]);
            final int level = Integer.parseInt(parts[3]);
            if (order >= -1 && level > 0) { return; }
        }
        throw new IllegalArgumentException("Invalid persisted native addon work identity");
    }

    private static CompoundTag writeObjective(final Objective objective)
    {
        final var tag = new CompoundTag();
        switch (objective)
        {
            case Construction value -> {
                tag.putString("type", "construction");
                tag.putString("building", value.building().toString());
                tag.putInt("count", value.count());
                tag.putInt("level", value.level());
                storePosition(tag, "anchor", value.anchor());
                final var styles = new ListTag();
                value.styles().forEach(style -> styles.add(net.minecraft.nbt.StringTag.valueOf(style)));
                tag.put("styles", styles);
            }
            case Resource value -> {
                tag.putString("type", "resource");
                tag.putString("item", value.item().toString());
                tag.putInt("count", value.count());
                tag.putString("use", value.use().name());
                storePosition(tag, "destination", value.destination());
            }
            case Workforce value -> {
                tag.putString("type", "workforce");
                tag.putString("job", value.job().toString());
                tag.putInt("count", value.count());
                tag.putString("use", value.use().name());
                storePosition(tag, "workplace", value.workplace());
            }
            case Research value -> {
                tag.putString("type", "research");
                tag.putString("branch", value.branch().toString());
                tag.putString("study", value.study().toString());
            }
            case Infrastructure value -> {
                tag.putString("type", "infrastructure");
                tag.putString("blueprint", value.blueprint().toString());
                storePosition(tag, "anchor", value.anchor());
                tag.putInt("quarterTurns", value.quarterTurns());
            }
            case AdapterWork value -> {
                tag.putString("type", "adapter");
                tag.putString("adapter", value.adapter().toString());
                tag.putString("kind", value.kind().name());
                tag.putString("item", value.item().toString());
                tag.putInt("count", value.count());
                storePosition(tag, "source", value.source());
                storePosition(tag, "destination", value.destination());
            }
            case Strategic value -> {
                tag.putString("type", "strategic");
                tag.putString("kind", value.type().toString());
                tag.put("action", writeObjective(value.action()));
            }
        }
        return tag;
    }

    private static Objective readObjective(final CompoundTag tag, final boolean strategic)
    {
        return switch (tag.getString("type"))
        {
            case "construction" -> new Construction(id(tag, "building"), tag.getInt("count"), tag.getInt("level"), position(tag, "anchor"),
              tag.getList("styles", Tag.TAG_STRING).stream().limit(8).map(Tag::getAsString).toList());
            case "resource" -> new Resource(id(tag, "item"), tag.getInt("count"), ResourceUse.valueOf(tag.getString("use")), position(tag, "destination"));
            case "workforce" -> new Workforce(id(tag, "job"), tag.getInt("count"), WorkforceUse.valueOf(tag.getString("use")), position(tag, "workplace"));
            case "research" -> new Research(id(tag, "branch"), id(tag, "study"));
            case "infrastructure" -> new Infrastructure(id(tag, "blueprint"), position(tag, "anchor"), tag.getInt("quarterTurns"));
            case "adapter" -> new AdapterWork(id(tag, "adapter"), AdapterKind.valueOf(tag.getString("kind")), id(tag, "item"), tag.getInt("count"),
              position(tag, "source"), position(tag, "destination"));
            case "strategic" -> {
                if (!strategic) { throw new IllegalArgumentException("Nested strategic objective"); }
                yield new Strategic(id(tag, "kind"), readObjective(tag.getCompound("action"), false));
            }
            default -> throw new IllegalArgumentException("Unknown addon objective");
        };
    }

    private static ResourceLocation id(final CompoundTag tag, final String key)
    {
        return ResourceLocation.parse(tag.getString(key));
    }

    private static ResourceLocation optionalId(final CompoundTag tag, final String key)
    {
        return tag.contains(key, Tag.TAG_STRING) ? id(tag, key) : null;
    }

    private static void storePosition(final CompoundTag tag, final String key, final BlockPos pos)
    {
        if (pos != null) { tag.putLong(key, pos.asLong()); }
    }

    private static BlockPos position(final CompoundTag tag, final String key)
    {
        return tag.contains(key, Tag.TAG_LONG) ? BlockPos.of(tag.getLong(key)) : null;
    }
}
