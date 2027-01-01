// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.api;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Military observations in the existing AddonApi provider contract. The selected
 * provider owns assignments, commands, standards and their persistence. These
 * immutable values are observations, never an Autopilot assignment registry.
 * Economic work continues to use AddonApi.Request and its stable owner/id ledger.
 */
public final class MilitaryApi
{
    public static final int VERSION = 1;
    public static final int MAX_PERSONNEL = 512;
    public static final int MAX_STATIONS = 128;
    public static final int MAX_SHORTAGES = 64;

    private MilitaryApi() {}

    public enum Availability
    {
        LOCAL_DEFENDER, LOCAL_PATROL, INTERRUPTIBLE_TRAINING, FIXED_BALLISTA_CREW,
        EXPEDITION_RESERVED, VOYAGER_MISSION, PLAYER_FOLLOW, DEPLOYED_AWAY,
        RETURNING_CHECK_IN, MEDICAL_UNAVAILABLE, OTHER_RESERVED, UNOBSERVED
    }

    public enum CitizenOperation { STAFF, TRANSFER, TRAIN, HOUSING, ECONOMIC_WORK }
    public enum Disposition { ALLOW, DENY, UNAVAILABLE }
    public enum StationMode { ALWAYS_STAFFED, STAFF_ON_ALARM, MANUAL }
    public enum Readiness
    {
        WAITING_FOR_PLATFORM, WAITING_FOR_WEAPON, WAITING_FOR_CREW,
        WAITING_FOR_AMMUNITION, WAITING_FOR_REPAIR, BLOCKED_FIRING_POSITION,
        BLOCKED_ACCESS, UNOBSERVED, READY
    }
    public enum NeedKind
    {
        HOUSING, POPULATION, RECRUITMENT_CAPACITY, BARRACKS, TRAINING, EQUIPMENT,
        AMMUNITION, REPAIR, COURIER, RESEARCH, CONSTRUCTION, MEDICAL, CHECK_IN
    }

    /** Re-evaluated synchronously immediately before a native job/home/work mutation. */
    public record CitizenQuery(int citizen, UUID identity, CitizenOperation operation,
                               ResourceLocation targetJob, BlockPos target)
    {
        public CitizenQuery
        {
            positive(citizen, "Citizen ID");
            Objects.requireNonNull(identity, "Citizen identity");
            Objects.requireNonNull(operation, "Citizen operation");
            if (targetJob != null) { identifier(targetJob); }
            target = position(target);
        }
    }

    /** UNAVAILABLE is a veto while a selected authority cannot verify its registry. */
    public record Decision(Disposition disposition, String detail)
    {
        public static final Decision ALLOW = new Decision(Disposition.ALLOW, "No military commitment prevents this change");
        public static final Decision UNAVAILABLE = new Decision(Disposition.UNAVAILABLE, "The military authority cannot verify this citizen");
        public Decision
        {
            Objects.requireNonNull(disposition, "Disposition");
            detail = text(detail);
        }
        public boolean allowed() { return disposition == Disposition.ALLOW; }
    }

    /** Native citizen identity and home survive unloaded entities and simulated missions. */
    public record Personnel(int citizen, UUID identity, ResourceLocation assignment, ResourceLocation squad,
                            Availability availability, BlockPos home, boolean loaded, boolean ready,
                            boolean explicitPlayerOrder, String detail)
    {
        public Personnel
        {
            positive(citizen, "Citizen ID");
            Objects.requireNonNull(identity, "Citizen identity");
            if (assignment != null) { identifier(assignment); }
            if (squad != null) { identifier(squad); }
            Objects.requireNonNull(availability, "Availability");
            home = position(home);
            detail = text(detail);
        }
        public boolean availableDefender() { return loaded && ready && availability == Availability.LOCAL_DEFENDER; }
        public boolean recallableDefender()
        {
            return loaded && ready && (availability == Availability.LOCAL_PATROL || availability == Availability.INTERRUPTIBLE_TRAINING);
        }
        public boolean fixedCrew() { return loaded && ready && availability == Availability.FIXED_BALLISTA_CREW; }
        public boolean retainedAbsence()
        {
            return assignment != null && switch (availability)
            {
                case EXPEDITION_RESERVED, VOYAGER_MISSION, PLAYER_FOLLOW, DEPLOYED_AWAY, RETURNING_CHECK_IN -> true;
                default -> false;
            };
        }
    }

    public record Station(ResourceLocation id, UUID weapon, BlockPos position, StationMode mode,
                          Readiness readiness, int assignedCrew, int requiredCrew, int ammunition,
                          boolean locked, String detail)
    {
        public Station
        {
            identifier(id);
            position = Objects.requireNonNull(MilitaryApi.position(position), "Station position");
            Objects.requireNonNull(mode, "Station mode");
            Objects.requireNonNull(readiness, "Station readiness");
            bounded(assignedCrew, 0, MAX_PERSONNEL, "Assigned crew");
            bounded(requiredCrew, 1, MAX_PERSONNEL, "Required crew");
            bounded(ammunition, 0, 1_000_000, "Ammunition");
            detail = text(detail);
            if (readiness == Readiness.READY && (weapon == null || assignedCrew < requiredCrew || ammunition < 1))
            {
                throw new IllegalArgumentException("Ready artillery requires an actual weapon, crew and ammunition");
            }
        }
    }

    /** The authority diagnoses the prerequisite; requestId links to ordinary paid economic work. */
    public record Shortage(ResourceLocation id, NeedKind kind, int missing, ResourceLocation requestId, String detail)
    {
        public Shortage
        {
            identifier(id);
            Objects.requireNonNull(kind, "Shortage kind");
            bounded(missing, 1, 1_000_000, "Missing quantity");
            if (requestId != null) { identifier(requestId); }
            detail = text(detail);
        }
    }

    /** One complete, bounded observation. Incomplete snapshots never authorize citizen changes. */
    public record Snapshot(int schema, long revision, long observedAtTick, boolean complete,
                           int minimumHomeDefenders, List<Personnel> personnel,
                           List<Station> stations, List<Shortage> shortages)
    {
        public Snapshot
        {
            if (schema != VERSION || revision < 0 || observedAtTick < 0) { throw new IllegalArgumentException("Unsupported military observation"); }
            bounded(minimumHomeDefenders, 0, MAX_PERSONNEL, "Minimum home defenders");
            personnel = list(personnel, MAX_PERSONNEL, "Personnel");
            stations = list(stations, MAX_STATIONS, "Stations");
            shortages = list(shortages, MAX_SHORTAGES, "Shortages");
            final var citizens = new HashSet<Integer>();
            final var identities = new HashSet<UUID>();
            for (final var person : personnel)
            {
                if (!citizens.add(person.citizen()) || !identities.add(person.identity()))
                {
                    throw new IllegalArgumentException("A citizen may appear only once in authoritative availability");
                }
            }
            final var stationIds = new HashSet<ResourceLocation>();
            final var weapons = new HashSet<UUID>();
            for (final var station : stations)
            {
                if (!stationIds.add(station.id()) || station.weapon() != null && !weapons.add(station.weapon()))
                {
                    throw new IllegalArgumentException("A weapon may belong to only one station");
                }
            }
        }
        public int availableDefenders() { return (int) personnel.stream().filter(Personnel::availableDefender).count(); }
        public int recallableDefenders() { return (int) personnel.stream().filter(Personnel::recallableDefender).count(); }
        public int fixedCrews() { return (int) personnel.stream().filter(Personnel::fixedCrew).count(); }
        public int committed() { return (int) personnel.stream().filter(person -> person.assignment() != null).count(); }
        public int committedSquads()
        {
            return (int) personnel.stream().filter(person -> person.assignment() != null && person.squad() != null)
              .map(Personnel::squad).distinct().count();
        }
        /** Immediately available mobile defence excludes recallable patrols and fixed engines. */
        public int defenceGap() { return Math.max(0, minimumHomeDefenders - availableDefenders()); }
    }

    /** Registered corrected items and enchantments are chosen solely by the authority. */
    public record EquipmentTarget(String slot, ResourceLocation item, Map<ResourceLocation, Integer> enchantments)
    {
        public EquipmentTarget
        {
            if (!List.of("head", "chest", "legs", "feet", "mainhand", "offhand").contains(slot))
            {
                throw new IllegalArgumentException("Unsupported equipment slot");
            }
            identifier(item);
            if (enchantments.size() > 16) { throw new IllegalArgumentException("Too many enchantment requirements"); }
            enchantments = Map.copyOf(enchantments);
            enchantments.forEach((id, level) -> { identifier(id); bounded(level, 1, 255, "Enchantment level"); });
        }
    }

    /** Existing suitable equipment remains issued while the native Armoury fulfils this standard. */
    public record EquipmentStandard(ResourceLocation id, long revision, ResourceLocation role,
                                    List<EquipmentTarget> targets, List<EquipmentTarget> fallbacks, boolean awaitingRankEquipment, String detail)
    {
        public EquipmentStandard(final ResourceLocation id, final long revision, final ResourceLocation role,
          final List<EquipmentTarget> targets, final boolean awaitingRankEquipment, final String detail)
        {
            this(id, revision, role, targets, List.of(), awaitingRankEquipment, detail);
        }
        public EquipmentStandard
        {
            identifier(id);
            identifier(role);
            if (revision < 0) { throw new IllegalArgumentException("Negative equipment revision"); }
            targets = list(targets, 6, "Equipment targets");
            fallbacks = list(fallbacks, 24, "Approved fallback equipment");
            final var slots = new HashSet<String>();
            if (targets.stream().anyMatch(target -> !slots.add(target.slot()))) { throw new IllegalArgumentException("Duplicate equipment slot"); }
            detail = text(detail);
        }
    }

    private static String text(final String text)
    {
        Objects.requireNonNull(text, "Detail");
        if (text.length() > 320) { throw new IllegalArgumentException("Detail exceeds 320 characters"); }
        return text;
    }
    private static void identifier(final ResourceLocation id)
    {
        if (Objects.requireNonNull(id, "Identifier").toString().length() > 160) { throw new IllegalArgumentException("Identifier exceeds 160 characters"); }
    }
    private static BlockPos position(final BlockPos pos)
    {
        if (pos != null && (Math.abs((long) pos.getX()) >= 30_000_000 || Math.abs((long) pos.getZ()) >= 30_000_000
            || pos.getY() < -2_048 || pos.getY() >= 2_048)) { throw new IllegalArgumentException("Invalid world position"); }
        return pos == null ? null : pos.immutable();
    }
    private static void positive(final int value, final String label) { bounded(value, 1, Integer.MAX_VALUE, label); }
    private static void bounded(final int value, final int min, final int max, final String label)
    {
        if (value < min || value > max) { throw new IllegalArgumentException(label + " is outside supported bounds"); }
    }
    private static <T> List<T> list(final List<T> values, final int limit, final String label)
    {
        if (values.size() > limit) { throw new IllegalArgumentException(label + " exceeds the bounded observation limit"); }
        return List.copyOf(values);
    }
}
