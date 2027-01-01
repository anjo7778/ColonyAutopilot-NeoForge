// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.api;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/** Versioned server-side contracts for independently developed Colony Autopilot addons. */
public final class AddonApi
{
    public static final int VERSION = 1;
    public static final int ADAPTER_API_MINOR = 1;
    public static final int MAX_REQUIREMENTS = 16;
    public static final int MAX_PROFILES = 16;
    public static final int MAX_PROFILE_CHARS = 32_768;
    public static final int MAX_BUILDINGS = 32;
    public static final int MAX_PROVIDER_STUDIES = 32;
    public static final int MAX_STACKED_ITEMS = 4_096;
    public static final int MAX_WORKERS = 32;
    public static final ResourceLocation NATIVE_RAID_INCIDENT = ResourceLocation.fromNamespaceAndPath("colonyautopilot", "native_raid");

    private AddonApi() {}

    public enum Capability { CONSTRUCTION, RESOURCES, WORKFORCE, RESEARCH, STRATEGY, INFRASTRUCTURE, PROFILES, REGIONS, INCIDENTS, PROGRESSION, MILITARY }

    public enum ProgressionKind { BUILDING_LEVEL }

    /** NATIVE defers to MineColonies. ALLOW and DENY replace one construction research gate. */
    public enum ProgressionDecision { NATIVE, ALLOW, DENY }

    public record ProgressionQuery(ProgressionKind kind, ResourceLocation building, int level)
    {
        public ProgressionQuery
        {
            Objects.requireNonNull(kind, "progression kind");
            identifier(building);
            range(level, 1, 99, "Building level");
        }
    }

    /** The native limit is the real capacity this worker module can execute safely. */
    public record CapacityQuery(ResourceLocation building, ResourceLocation job, int level, int nativeLimit)
    {
        public CapacityQuery
        {
            identifier(building);
            identifier(job);
            range(level, 1, 99, "Building level");
            range(nativeLimit, 1, MAX_WORKERS, "Native worker limit");
        }
    }

    public enum State
    {
        UNKNOWN, REJECTED, ACCEPTED, BLOCKED, STARTED, COMPLETED, FAILED, CANCELLED, SUSPENDED;

        public boolean terminal()
        {
            return this == REJECTED || this == COMPLETED || this == FAILED || this == CANCELLED;
        }
    }

    public enum ResourceUse { REQUEST, DELIVER, RESERVE, RESERVE_PARTIAL }
    public enum AdapterKind { PRODUCTION, TRANSPORT }
    public enum WorkforceUse { STAFF, TRAIN, REASSIGN }
    public enum RequirementType { POPULATION, BUILDING_COUNT, BUILDING_LEVEL, HOUSING, WORKFORCE, RESOURCE, RESEARCH, INFRASTRUCTURE, CUSTOM }
    public enum EventType
    {
        ACCEPTED, REJECTED, STARTED, BLOCKED, RESUMED, CONSTRUCTION_COMPLETED, UPGRADE_COMPLETED, RESEARCH_COMPLETED,
        RESOURCE_SHORTAGE, RESOURCE_DELIVERED, WORKFORCE_SATISFIED, CANCELLED, POLICY_CHANGED, FAILED, SUSPENDED
    }

    /** IDs are local to a loaded server and dimension. */
    public record ColonyRef(ResourceLocation dimension, int id)
    {
        public ColonyRef
        {
            identifier(dimension);
            range(id, 1, Integer.MAX_VALUE, "Colony ID");
        }
    }

    /** An authoritative fact observed in a loaded colony at the given Minecraft world game tick. */
    public record IncidentObservation(ResourceLocation id, boolean active, long observedAtTick)
    {
        public IncidentObservation
        {
            identifier(id);
            if (observedAtTick < 0)
            {
                throw new IllegalArgumentException("An observation needs a non-negative game tick");
            }
        }
    }

    /** A bounded inclusive region. The named territory belongs to the submitting provider's namespace. */
    public record Region(ResourceLocation id, BlockPos min, BlockPos max)
    {
        public Region
        {
            identifier(id);
            min = position(min);
            max = position(max);
            if (min == null || max == null || min.getX() > max.getX() || min.getY() > max.getY() || min.getZ() > max.getZ()
                  || (long) max.getX() - min.getX() + 1 > 4_096 || (long) max.getZ() - min.getZ() + 1 > 4_096)
            {
                throw new IllegalArgumentException("Territory must have ordered corners and span at most 4,096 blocks per horizontal edge");
            }
        }

        public boolean contains(final BlockPos at)
        {
            return at != null && at.getX() >= min.getX() && at.getX() <= max.getX()
              && at.getY() >= min.getY() && at.getY() <= max.getY() && at.getZ() >= min.getZ() && at.getZ() <= max.getZ();
        }
    }

    /** Requirements supplement the native gates. Research uses the study ID as key and branch ID as qualifier. */
    public record Requirement(RequirementType type, ResourceLocation key, int amount, ResourceLocation qualifier)
    {
        public Requirement
        {
            Objects.requireNonNull(type, "type");
            if (key == null && type != RequirementType.POPULATION && type != RequirementType.HOUSING)
            {
                throw new IllegalArgumentException("This requirement needs a registry or provider ID");
            }
            if (key != null)
            {
                identifier(key);
            }
            if (qualifier != null)
            {
                identifier(qualifier);
            }
            if (type == RequirementType.RESEARCH && qualifier == null)
            {
                throw new IllegalArgumentException("A research requirement needs its branch ID");
            }
            range(amount, 1, MAX_STACKED_ITEMS, "Required amount");
        }
    }

    public sealed interface Objective permits Construction, Resource, Workforce, Research, Strategic, Infrastructure, AdapterWork
    {
        Capability capability();
    }

    /** Desired standing hut count and minimum target level. A non-null anchor requests an exact site. */
    public record Construction(ResourceLocation building, int count, int level, BlockPos anchor, List<String> styles) implements Objective
    {
        public Construction
        {
            identifier(building);
            range(count, 1, MAX_BUILDINGS, "Building count");
            range(level, 1, 16, "Building level");
            anchor = position(anchor);
            styles = boundedList(styles, 8, "Style preferences");
            for (final String style : styles)
            {
                if (style.isBlank() || style.length() > 96 || style.contains("/") || style.contains("\\") || style.contains(":")
                      || style.codePoints().anyMatch(Character::isISOControl))
                {
                    throw new IllegalArgumentException("Use an installed style name");
                }
            }
        }

        @Override public Capability capability() { return Capability.CONSTRUCTION; }
    }

    /** Requests plain registry items. Native storage and delivery determine the physically available stock. */
    public record Resource(ResourceLocation item, int count, ResourceUse use, BlockPos destination) implements Objective
    {
        public Resource
        {
            identifier(item);
            range(count, 1, MAX_STACKED_ITEMS, "Item count");
            Objects.requireNonNull(use, "use");
            destination = position(destination);
            if (use == ResourceUse.DELIVER && destination == null)
            {
                throw new IllegalArgumentException("A delivery needs a registered destination");
            }
        }

        @Override public Capability capability() { return Capability.RESOURCES; }
    }

    /** Physical work by a registered addon machine or carrier between two distinct, loaded colony ports. */
    public record AdapterWork(ResourceLocation adapter, AdapterKind kind, ResourceLocation item, int count, BlockPos source,
                              BlockPos destination) implements Objective
    {
        public AdapterWork
        {
            identifier(adapter);
            Objects.requireNonNull(kind, "kind");
            identifier(item);
            range(count, 1, MAX_STACKED_ITEMS, "Adapter item count");
            source = Objects.requireNonNull(position(source), "source");
            destination = Objects.requireNonNull(position(destination), "destination");
            if (source.equals(destination))
            {
                throw new IllegalArgumentException("Adapter work must use distinct source and destination ports");
            }
        }

        @Override public Capability capability() { return Capability.RESOURCES; }
    }

    /** Recipe validation uses the installed server recipe. Cells are row-major and can be empty. */
    public record AdapterRecipe(ResourceLocation recipe, int width, int height, List<RecipeCell> cells, ResourceLocation fuel)
    {
        public AdapterRecipe(final ResourceLocation recipe, final int width, final int height, final List<RecipeCell> cells)
        {
            this(recipe, width, height, cells, null);
        }

        public AdapterRecipe
        {
            identifier(recipe);
            range(width, 1, 3, "Recipe width");
            range(height, 1, 3, "Recipe height");
            cells = boundedList(cells, 9, "Recipe cells");
            if (fuel != null) { identifier(fuel); }
            if (cells.size() != width * height || cells.stream().allMatch(cell -> cell.item() == null))
            {
                throw new IllegalArgumentException("Declare the complete native recipe input grid");
            }
        }
    }

    public record RecipeCell(ResourceLocation item)
    {
        public RecipeCell { if (item != null) { identifier(item); } }
    }

    /** Source and destination are sided item handlers on blocks registered in the provider's namespace. */
    public record AdapterCapability(ResourceLocation id, AdapterKind kind, ResourceLocation sourceBlock, Direction sourceFace,
                                    ResourceLocation destinationBlock, Direction destinationFace, AdapterRecipe recipe, int estimatedTicks)
    {
        public AdapterCapability(final ResourceLocation id, final AdapterKind kind, final ResourceLocation sourceBlock, final Direction sourceFace,
          final ResourceLocation destinationBlock, final Direction destinationFace, final AdapterRecipe recipe)
        {
            this(id, kind, sourceBlock, sourceFace, destinationBlock, destinationFace, recipe, 0);
        }

        public AdapterCapability
        {
            identifier(id);
            Objects.requireNonNull(kind, "kind");
            identifier(sourceBlock);
            identifier(destinationBlock);
            Objects.requireNonNull(sourceFace, "sourceFace");
            Objects.requireNonNull(destinationFace, "destinationFace");
            range(estimatedTicks, 0, 24_000, "Estimated work ticks");
            if ((kind == AdapterKind.PRODUCTION) != (recipe != null))
            {
                throw new IllegalArgumentException("Only a production adapter declares a recipe");
            }
        }
    }

    /** A request for a supported job. Native hiring policy and protected assignments take precedence. */
    public record Workforce(ResourceLocation job, int count, WorkforceUse use, BlockPos workplace) implements Objective
    {
        public Workforce
        {
            identifier(job);
            range(count, 1, MAX_WORKERS, "Worker count");
            Objects.requireNonNull(use, "use");
            workplace = position(workplace);
        }

        @Override public Capability capability() { return Capability.WORKFORCE; }
    }

    public record Research(ResourceLocation branch, ResourceLocation study) implements Objective
    {
        public Research
        {
            identifier(branch);
            identifier(study);
        }

        @Override public Capability capability() { return Capability.RESEARCH; }
    }

    /** Preview of a native ingredient. MineColonies validates the full ingredient predicate when charging the study. */
    public record ResearchCost(int count, List<ResourceLocation> items, boolean choicesLimited)
    {
        public ResearchCost
        {
            range(count, 1, Integer.MAX_VALUE, "Native research ingredient count");
            items = boundedList(items, 16, "Native ingredient preview");
            items.forEach(AddonApi::identifier);
        }
    }

    public record ResearchEffect(ResourceLocation id, double amount)
    {
        public ResearchEffect
        {
            identifier(id);
            if (!Double.isFinite(amount)) { throw new IllegalArgumentException("A native research effect must be finite"); }
        }
    }

    public record ResearchCondition(ResourceLocation type, String description, boolean satisfied)
    {
        public ResearchCondition
        {
            identifier(type);
            Objects.requireNonNull(description, "description");
            if (description.length() > 256) { throw new IllegalArgumentException("Research condition description exceeds 256 characters"); }
        }
    }

    /** Loaded native study definition and current eligibility. Parent is null when the study starts a branch. */
    public record ResearchDetails(Research research, State state, String detail, int depth, int progress, int requiredProgress,
                                  Research parent, List<ResearchCondition> conditions, List<ResearchCost> costs,
                                  List<ResearchEffect> effects, boolean choicesLimited)
    {
        public ResearchDetails
        {
            Objects.requireNonNull(research, "research");
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(detail, "detail");
            if (detail.length() > 256) { throw new IllegalArgumentException("Research detail exceeds 256 characters"); }
            range(depth, 1, 99, "Research depth");
            range(progress, 0, Integer.MAX_VALUE, "Research progress");
            range(requiredProgress, 0, Integer.MAX_VALUE, "Required research progress");
            conditions = boundedList(conditions, MAX_REQUIREMENTS, "Native research condition preview");
            costs = boundedList(costs, MAX_REQUIREMENTS, "Native research cost preview");
            effects = boundedList(effects, MAX_REQUIREMENTS, "Native research effect preview");
        }
    }

    /** Describes a policy-ranked goal with the native action to evaluate. */
    public record Strategic(ResourceLocation type, Objective action) implements Objective
    {
        public Strategic
        {
            identifier(type);
            Objects.requireNonNull(action, "action");
            if (action instanceof Strategic)
            {
                throw new IllegalArgumentException("Strategic goals cannot be nested");
            }
        }

        @Override public Capability capability() { return Capability.STRATEGY; }
    }

    /** Native eligible public works. The installed blueprint and site remain subject to validation. */
    public record Infrastructure(ResourceLocation blueprint, BlockPos anchor, int quarterTurns) implements Objective
    {
        public Infrastructure(final ResourceLocation blueprint, final BlockPos anchor) { this(blueprint, anchor, 0); }
        public Infrastructure
        {
            identifier(blueprint);
            anchor = Objects.requireNonNull(position(anchor), "anchor");
            range(quarterTurns, 0, 3, "Clockwise quarter turns");
        }

        @Override public Capability capability() { return Capability.INFRASTRUCTURE; }
    }

    /** Requests are identified by colony, registering addon and stable namespaced ID. Priority ranges from 0 to 100. */
    public record Request(ColonyRef colony, ResourceLocation id, int priority, Objective objective, Region region, List<Requirement> requirements)
    {
        public Request
        {
            Objects.requireNonNull(colony, "colony");
            identifier(id);
            range(priority, 0, 100, "Priority");
            Objects.requireNonNull(objective, "objective");
            requirements = boundedList(requirements, MAX_REQUIREMENTS, "Requirements");
            final Objective nativeAction = objective instanceof Strategic strategic ? strategic.action() : objective;
            final BlockPos at = switch (nativeAction)
            {
                case Construction build -> build.anchor();
                case Resource supply -> supply.destination();
                case AdapterWork work -> work.destination();
                case Workforce staff -> staff.workplace();
                case Infrastructure works -> works.anchor();
                default -> null;
            };
            if (region != null && at != null && !region.contains(at))
            {
                throw new IllegalArgumentException("Requested coordinates must be inside the supplied territory");
            }
            if (region != null && nativeAction instanceof AdapterWork work && !region.contains(work.source()))
            {
                throw new IllegalArgumentException("Adapter source must be inside the supplied territory");
            }
        }
    }

    /** A fact or a refusal supplied by the server. Named measurements are optional and immutable. */
    public record Result(State state, String detail, Map<String, Long> measurements)
    {
        public Result
        {
            Objects.requireNonNull(state, "state");
            detail = Objects.requireNonNullElse(detail, "").replace('\r', ' ').replace('\n', ' ');
            if (detail.length() > 320)
            {
                detail = detail.substring(0, Character.isHighSurrogate(detail.charAt(318)) ? 318 : 319) + "…";
            }
            if (measurements.size() > 16 || measurements.keySet().stream().anyMatch(key -> key.isBlank() || key.length() > 32))
            {
                throw new IllegalArgumentException("Use at most 16 short measurement names");
            }
            measurements = Map.copyOf(measurements);
        }

        public Result(final State state, final String detail)
        {
            this(state, detail, Map.of());
        }
    }

    /** Objective events have the corresponding request ID. Colony-wide events may omit it. */
    public record Event(EventType type, ColonyRef colony, ResourceLocation id, Result result, long gameTime)
    {
        public Event
        {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(colony, "colony");
            Objects.requireNonNull(result, "result");
            if (id != null)
            {
                identifier(id);
            }
            if (gameTime < 0)
            {
                throw new IllegalArgumentException("Event time must be nonnegative");
            }
        }
    }

    /**
     * One provider-owned status. Keep id and state stable while the same work or blocker remains unchanged.
     * Detail may change with progress without creating another chat event. Routine checks must use actionable=false.
     * Chat is optional, follows the colony's notification setting, and is delivered only to its authorized managers.
     */
    public record Notification(ResourceLocation id, Capability capability, String state, String detail, boolean actionable)
    {
        public Notification
        {
            identifier(id);
            Objects.requireNonNull(capability, "notification capability");
            Objects.requireNonNull(state, "notification state");
            if (state.isBlank() || state.length() > 160 || state.codePoints().anyMatch(Character::isISOControl))
            {
                throw new IllegalArgumentException("A notification needs a stable state of at most 160 characters");
            }
            detail = new Result(State.ACCEPTED, detail).detail();
            if (detail.isBlank()) { throw new IllegalArgumentException("A notification needs a readable detail"); }
        }
    }

    public record ProfileContribution(ResourceLocation id, String json)
    {
        public ProfileContribution
        {
            identifier(id);
            Objects.requireNonNull(json, "json");
            if (json.isBlank() || json.length() > MAX_PROFILE_CHARS)
            {
                throw new IllegalArgumentException("Growth profiles must contain at most " + MAX_PROFILE_CHARS + " characters");
            }
        }
    }

    /** An addon can describe a native job and the registered building that hosts it. */
    public record WorkplaceCapability(ResourceLocation job, ResourceLocation building, Set<WorkforceUse> actions)
    {
        public WorkplaceCapability
        {
            identifier(job);
            identifier(building);
            actions = Set.copyOf(actions);
        }
    }

    /** Describes optional storage interoperability. Native capacity and delivery ownership still apply. */
    public record StorageCapability(ResourceLocation id, ResourceLocation building, boolean suppliesRequests, boolean receivesDeliveries)
    {
        public StorageCapability
        {
            identifier(id);
            identifier(building);
            if (!suppliesRequests && !receivesDeliveries)
            {
                throw new IllegalArgumentException("Describe at least one storage capability");
            }
        }
    }

    /** Public server-scoped access granted to the provider by Autopilot. Calls must be made on the server thread. */
    public interface Access
    {
        String owner();
        Result submit(Request request);
        Result status(ColonyRef colony, ResourceLocation id);
        Result cancel(ColonyRef colony, ResourceLocation id);
        default Result releaseReservation(final ColonyRef colony, final ResourceLocation id, final int count)
        {
            return new Result(State.REJECTED, "Partial reservation release is unavailable");
        }
        /** Returns the approved physical operation only while active colony safeguards still permit it. */
        default Optional<AdapterWork> activeAdapterWork(final ColonyRef colony, final ResourceLocation id) { return Optional.empty(); }
        Result stock(ColonyRef colony, Resource resource, Region region);
        Result workforce(ColonyRef colony, Workforce workforce, Region region);
        Result research(ColonyRef colony, Research research);
        /** Returns an observation of this selected provider's declared native study. */
        default Optional<ResearchDetails> researchDetails(final ColonyRef colony, final Research research) { return Optional.empty(); }
        Optional<Region> territory(ColonyRef colony, ResourceLocation id);
        List<WorkplaceCapability> workplaces(ColonyRef colony);
        List<StorageCapability> storage(ColonyRef colony);
        /** Returns a known incident fact with the colony's INCIDENTS grant. Empty means the fact is unavailable. */
        default Optional<IncidentObservation> incident(final ColonyRef colony, final ResourceLocation id) { return Optional.empty(); }
        /** Invalidate a selected provider's progression decisions after its authoritative state changes. */
        default boolean progressionChanged(final ColonyRef colony) { return false; }
        /** Claim an unselected colony only with its MILITARY grant; never replaces another selected authority. */
        default boolean claimMilitaryAuthority(final ColonyRef colony) { return false; }
        /** Invalidate cached observations after an authoritative assignment, station or medical transition. */
        default boolean militaryChanged(final ColonyRef colony) { return false; }
        /** Live protection/claim/active-work checks for an already selected site, without placing anything. */
        default Result constructionSite(final ColonyRef colony, final Region region)
        {
            return new Result(State.REJECTED, "Construction site observation is unavailable");
        }
        /** Persist a provider-owned status, notifying once per actual state change when requested and enabled. */
        default Result notifyState(final ColonyRef colony, final Notification notification)
        {
            return new Result(State.REJECTED, "Provider notifications are unavailable");
        }
    }

    /** Register one provider with your own NeoForge mod container during mod construction. */
    public interface Provider extends net.neoforged.fml.IExtensionPoint
    {
        /** QUOTE and STATUS are read-only. Repeating START or CANCEL with the same demand is idempotent. */
        default SupplyAcquisition.Reply acquisition(SupplyAcquisition.Action action, SupplyAcquisition.Demand demand) {
            return SupplyAcquisition.Reply.of(SupplyAcquisition.State.UNSUPPORTED);
        }
        default int apiVersion() { return VERSION; }
        Set<Capability> capabilities();
        default List<ProfileContribution> profiles() { return List.of(); }
        default List<WorkplaceCapability> workplaces() { return List.of(); }
        default List<StorageCapability> storage() { return List.of(); }
        default List<AdapterCapability> adapters() { return List.of(); }
        /** Declares native datapack studies owned by this provider. Study IDs must use the provider mod namespace. */
        default List<Research> researchStudies() { return List.of(); }
        /** Evaluates a single automatic construction gate. The callback must be read-only. */
        default ProgressionDecision progression(final ColonyRef colony, final ProgressionQuery query) { return ProgressionDecision.NATIVE; }
        /** Optional total Autopilot staffing limit for an already supported native worker module. */
        default OptionalInt workerCapacity(final ColonyRef colony, final CapacityQuery query) { return OptionalInt.empty(); }
        /** Zero means this provider does not implement the optional military observation contract. */
        default int militaryVersion() { return 0; }
        default Optional<MilitaryApi.Snapshot> military(final ColonyRef colony) { return Optional.empty(); }
        /** Live, read-only veto, called again at each economic job/home/work commit. */
        default MilitaryApi.Decision citizenChange(final ColonyRef colony, final MilitaryApi.CitizenQuery query)
        {
            return MilitaryApi.Decision.UNAVAILABLE;
        }
        default Optional<MilitaryApi.EquipmentStandard> equipmentStandard(final ColonyRef colony, final MilitaryApi.CitizenQuery query)
        {
            return Optional.empty();
        }
        default void onReady(final Access access) {}
        default void onEvent(final Event event) {}
        default void onStop() {}
        default Optional<Region> territory(final ColonyRef colony, final ResourceLocation id) { return Optional.empty(); }
        default Result checkRequirement(final ColonyRef colony, final Requirement requirement)
        {
            return new Result(State.UNKNOWN, "Unsupported provider prerequisite");
        }
    }

    private static ResourceLocation identifier(final ResourceLocation id)
    {
        Objects.requireNonNull(id, "identifier");
        if (id.getPath().isBlank() || id.toString().length() > 160)
        {
            throw new IllegalArgumentException("Use a namespaced identifier of at most 160 characters");
        }
        return id;
    }

    private static BlockPos position(final BlockPos pos)
    {
        if (pos != null && (Math.abs((long) pos.getX()) >= 30_000_000 || Math.abs((long) pos.getZ()) >= 30_000_000
              || pos.getY() < -2_048 || pos.getY() >= 2_048))
        {
            throw new IllegalArgumentException("Coordinates fall outside supported Minecraft world limits");
        }
        return pos == null ? null : pos.immutable();
    }

    private static void range(final int value, final int min, final int max, final String label)
    {
        if (value < min || value > max)
        {
            throw new IllegalArgumentException(label + " must be between " + min + " and " + max);
        }
    }

    private static <T> List<T> boundedList(final List<T> values, final int limit, final String label)
    {
        Objects.requireNonNull(values, label);
        if (values.size() > limit)
        {
            throw new IllegalArgumentException(label + " cannot exceed " + limit + " entries");
        }
        return List.copyOf(values);
    }
}
