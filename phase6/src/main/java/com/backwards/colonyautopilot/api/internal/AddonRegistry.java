// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.api.internal;

import com.backwards.colonyautopilot.ColonyAutopilot;
import com.backwards.colonyautopilot.api.AddonApi;
import com.backwards.colonyautopilot.api.MilitaryApi;
import com.backwards.colonyautopilot.api.SupplyAcquisition;
import com.backwards.colonyautopilot.api.AddonApi.Access;
import com.backwards.colonyautopilot.api.AddonApi.AdapterCapability;
import com.backwards.colonyautopilot.api.AddonApi.AdapterWork;
import com.backwards.colonyautopilot.api.AddonApi.Capability;
import com.backwards.colonyautopilot.api.AddonApi.CapacityQuery;
import com.backwards.colonyautopilot.api.AddonApi.ColonyRef;
import com.backwards.colonyautopilot.api.AddonApi.Event;
import com.backwards.colonyautopilot.api.AddonApi.IncidentObservation;
import com.backwards.colonyautopilot.api.AddonApi.Notification;
import com.backwards.colonyautopilot.api.AddonApi.ProfileContribution;
import com.backwards.colonyautopilot.api.AddonApi.ProgressionDecision;
import com.backwards.colonyautopilot.api.AddonApi.ProgressionQuery;
import com.backwards.colonyautopilot.api.AddonApi.Region;
import com.backwards.colonyautopilot.api.AddonApi.Request;
import com.backwards.colonyautopilot.api.AddonApi.Requirement;
import com.backwards.colonyautopilot.api.AddonApi.Research;
import com.backwards.colonyautopilot.api.AddonApi.ResearchDetails;
import com.backwards.colonyautopilot.api.AddonApi.Resource;
import com.backwards.colonyautopilot.api.AddonApi.Result;
import com.backwards.colonyautopilot.api.AddonApi.State;
import com.backwards.colonyautopilot.api.AddonApi.Strategic;
import com.backwards.colonyautopilot.api.AddonApi.StorageCapability;
import com.backwards.colonyautopilot.api.AddonApi.Workforce;
import com.backwards.colonyautopilot.api.AddonApi.WorkforceUse;
import com.backwards.colonyautopilot.api.AddonApi.WorkplaceCapability;
import com.minecolonies.api.colony.buildings.registry.IBuildingRegistry;
import com.minecolonies.api.colony.jobs.registry.IJobRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;

/** Internal boundary between immutable addon requests and the server's native planning owners. */
public final class AddonRegistry
{
    private static final int MAX_ADDONS = 64;
    private static final int MAX_EVENTS = 512;
    private static final int EVENTS_PER_TICK = 32;
    private static final int CALLS_PER_OWNER_PER_TICK = 32;
    private static final int PROGRESSION_REVIEWS_PER_TICK = 256;
    private static final int PROGRESSION_RETRY_TICKS = 100;
    private static final Result OFFLINE = new Result(State.SUSPENDED, "Addon access is available only on the active server thread");
    private static final Result DENIED = new Result(State.REJECTED, "This colony has not authorized the required addon capability");
    private static final Result FOREIGN = new Result(State.REJECTED, "Use IDs in the namespace of the registered addon");
    private static final Result TOO_MANY = new Result(State.REJECTED, "The addon has reached its request limit for this tick");
    private static volatile Map<String, Registration> providers = Map.of();
    private static volatile Session session;

    private record Registration(AddonApi.Provider provider, Set<Capability> capabilities, List<ProfileContribution> profiles,
                                List<WorkplaceCapability> workplaces, List<StorageCapability> storage,
                                Map<ResourceLocation, AdapterCapability> adapters, Map<ResourceLocation, ResourceLocation> studies,
                                int militaryVersion) {}
    private record QueuedEvent(String owner, Event event, Capability required) {}
    private record CallWindow(long tick, int count) {}
    private record PolicyKey<T>(String owner, ColonyRef colony, T query) {}
    private record MilitaryKey(String owner, ColonyRef colony) {}
    private record MilitaryObservation(long tick, Optional<MilitaryApi.Snapshot> snapshot) {}

    private static final class Session
    {
        private final MinecraftServer server;
        private final Bridge bridge;
        private final ArrayDeque<QueuedEvent> events = new ArrayDeque<>();
        private final Map<String, CallWindow> calls = new LinkedHashMap<>();
        private final Map<PolicyKey<ProgressionQuery>, ProgressionDecision> progression = new HashMap<>();
        private final Map<PolicyKey<CapacityQuery>, OptionalInt> capacities = new HashMap<>();
        private final Set<String> reviewingPolicy = new HashSet<>();
        private final Map<String, Long> retryPolicy = new HashMap<>();
        private final Map<MilitaryKey, MilitaryObservation> military = new LinkedHashMap<>();
        private final Set<String> reviewingMilitary = new HashSet<>();
        private final Map<String, Long> militaryRetry = new HashMap<>();
        private long policyTick = Long.MIN_VALUE;
        private int policyReviews;

        private Session(final MinecraftServer server, final Bridge bridge)
        {
            this.server = server;
            this.bridge = bridge;
        }

        private boolean allow(final String owner)
        {
            final long tick = server.overworld().getGameTime();
            final CallWindow previous = calls.get(owner);
            final int callsThisTick = previous == null || previous.tick() != tick ? 0 : previous.count();
            if (callsThisTick >= CALLS_PER_OWNER_PER_TICK)
            {
                return false;
            }
            calls.put(owner, new CallWindow(tick, callsThisTick + 1));
            return true;
        }

        private void advancePolicyTick()
        {
            final long tick = server.overworld().getGameTime();
            if (tick != policyTick)
            {
                policyTick = tick;
                policyReviews = 0;
                progression.clear();
                capacities.clear();
            }
        }

        private <T, R> R reviewPolicy(final String owner, final Registration registration, final PolicyKey<T> key,
          final Map<PolicyKey<T>, R> cached, final Function<AddonApi.Provider, R> read, final R fallback)
        {
            advancePolicyTick();
            if (policyTick < retryPolicy.getOrDefault(owner, 0L)) { return fallback; }
            final R previous = cached.get(key);
            if (previous != null) { return previous; }
            if (policyReviews >= PROGRESSION_REVIEWS_PER_TICK || !reviewingPolicy.add(owner))
            {
                return fallback;
            }
            try
            {
                policyReviews++;
                final R observed = Objects.requireNonNull(read.apply(registration.provider()), "Progression decision");
                cached.put(key, observed);
                return observed;
            }
            catch (final RuntimeException | LinkageError failure)
            {
                retryPolicy.put(owner, policyTick + PROGRESSION_RETRY_TICKS);
                progression.keySet().removeIf(observation -> observation.owner().equals(owner));
                capacities.keySet().removeIf(observation -> observation.owner().equals(owner));
                ColonyAutopilot.LOGGER.warn("Colony Autopilot provider {} failed a progression callback. Native rules apply while it is unavailable.", owner, failure);
                return fallback;
            }
            finally { reviewingPolicy.remove(owner); }
        }
    }

    /** Called only on the active logical server thread. The implementation owns authorization and native state. */
    public interface Bridge
    {
        Result submit(String owner, Request request);
        Result status(String owner, ColonyRef colony, ResourceLocation id);
        Result cancel(String owner, ColonyRef colony, ResourceLocation id);
        default Result releaseReservation(final String owner, final ColonyRef colony, final ResourceLocation id, final int count)
        {
            return DENIED;
        }
        default Optional<AdapterWork> activeAdapterWork(final String owner, final ColonyRef colony, final ResourceLocation id)
        {
            return Optional.empty();
        }
        Result stock(String owner, ColonyRef colony, Resource resource, Region region);
        Result workforce(String owner, ColonyRef colony, Workforce workforce, Region region);
        Result research(String owner, ColonyRef colony, Research research);
        default Optional<ResearchDetails> researchDetails(final String owner, final ColonyRef colony, final Research research)
        {
            return Optional.empty();
        }
        Optional<IncidentObservation> incident(ColonyRef colony, ResourceLocation id);
        boolean authorized(String owner, ColonyRef colony, Capability capability);
        default boolean progressionChanged(final String owner, final ColonyRef colony) { return false; }
        default boolean claimMilitaryAuthority(final String owner, final ColonyRef colony) { return false; }
        default boolean militaryChanged(final String owner, final ColonyRef colony) { return false; }
        default Result constructionSite(final String owner, final ColonyRef colony, final Region region) { return DENIED; }
        default Result notifyState(final String owner, final ColonyRef colony, final Notification notification) { return DENIED; }
    }

    private AddonRegistry() {}

    public static void attach(final IEventBus modBus)
    {
        modBus.addListener((final FMLLoadCompleteEvent event) -> event.enqueueWork(AddonRegistry::discover));
        NeoForge.EVENT_BUS.addListener((final ServerTickEvent.Post event) -> flush(event.getServer()));
        NeoForge.EVENT_BUS.addListener((final ServerStoppedEvent event) -> unbind(event.getServer()));
    }

    private static void discover()
    {
        final Map<String, Registration> collected = new LinkedHashMap<>();
        for (final var container : ModList.get().getSortedMods())
        {
            final String owner = container.getModId();
            if (collected.size() >= MAX_ADDONS)
            {
                ColonyAutopilot.LOGGER.warn("Colony Autopilot's {} addon registration slots are full", MAX_ADDONS);
                break;
            }
            try
            {
                final var attachment = container.getCustomExtension(AddonApi.Provider.class);
                if (attachment.isEmpty())
                {
                    continue;
                }
                final var registration = validate(owner, attachment.get());
                if (registration == null)
                {
                    ColonyAutopilot.LOGGER.warn("Ignoring Colony Autopilot addon {} using incompatible API version {}", owner, attachment.get().apiVersion());
                    continue;
                }
                collected.put(owner, registration);
            }
            catch (final RuntimeException | LinkageError failure)
            {
                ColonyAutopilot.LOGGER.warn("Could not register Colony Autopilot addon {}", owner, failure);
            }
        }
        providers = java.util.Collections.unmodifiableMap(collected);
    }

    private static Registration validate(final String owner, final AddonApi.Provider provider)
    {
        if (provider.apiVersion() != AddonApi.VERSION)
        {
            return null;
        }
        final Set<Capability> capabilities = Set.copyOf(provider.capabilities());
        final Map<ResourceLocation, ProfileContribution> profiles = new LinkedHashMap<>();
        if (capabilities.contains(Capability.PROFILES))
        {
            for (final ProfileContribution profile : provider.profiles().stream().limit(AddonApi.MAX_PROFILES).toList())
            {
                if (owned(owner, profile.id()))
                {
                    profiles.putIfAbsent(profile.id(), profile);
                }
            }
        }
        final List<WorkplaceCapability> workplaces = capabilities.contains(Capability.WORKFORCE) ? provider.workplaces().stream()
          .limit(16).filter(value -> owned(owner, value.job()) && IJobRegistry.getInstance().containsKey(value.job())
            && IBuildingRegistry.getInstance().containsKey(value.building())).distinct().toList() : List.of();
        final List<StorageCapability> storage = capabilities.contains(Capability.RESOURCES) ? provider.storage().stream()
          .limit(16).filter(value -> owned(owner, value.id()) && IBuildingRegistry.getInstance().containsKey(value.building()))
          .distinct().toList() : List.of();
        final Map<ResourceLocation, AdapterCapability> adapters = new LinkedHashMap<>();
        if (capabilities.contains(Capability.RESOURCES))
        {
            for (final AdapterCapability adapter : provider.adapters().stream().limit(16).toList())
            {
                if (owned(owner, adapter.id()) && owned(owner, adapter.sourceBlock()) && owned(owner, adapter.destinationBlock())
                      && BuiltInRegistries.BLOCK.containsKey(adapter.sourceBlock()) && BuiltInRegistries.BLOCK.containsKey(adapter.destinationBlock()))
                {
                    adapters.putIfAbsent(adapter.id(), adapter);
                }
            }
        }
        final Map<ResourceLocation, ResourceLocation> studies = new LinkedHashMap<>();
        if (capabilities.contains(Capability.RESEARCH) && capabilities.contains(Capability.PROGRESSION))
        {
            for (final Research study : provider.researchStudies().stream().limit(AddonApi.MAX_PROVIDER_STUDIES).toList())
            {
                if (owned(owner, study.study())) { studies.putIfAbsent(study.study(), study.branch()); }
            }
        }
        return new Registration(provider, capabilities, List.copyOf(profiles.values()), workplaces, storage, Map.copyOf(adapters), Map.copyOf(studies),
          capabilities.contains(Capability.MILITARY) ? provider.militaryVersion() : 0);
    }

    public static void bind(final MinecraftServer server, final Bridge bridge)
    {
        Objects.requireNonNull(server, "server");
        Objects.requireNonNull(bridge, "bridge");
        if (!server.isSameThread() || session != null)
        {
            throw new IllegalStateException("Bind the addon API from the active server thread once per server");
        }
        final Session current = new Session(server, bridge);
        session = current;
        providers.forEach((owner, registered) -> invoke(owner, registered, provider -> {
            provider.onReady(new ScopedAccess(owner, current));
            return true;
        }, false));
    }

    public static void unbind(final MinecraftServer server)
    {
        final Session current = active(server);
        if (current == null)
        {
            return;
        }
        session = null;
        current.events.clear();
        providers.forEach((owner, registered) -> invoke(owner, registered, provider -> {
            provider.onStop();
            return true;
        }, false));
    }

    public static boolean registered(final String owner)
    {
        return providers.containsKey(owner);
    }

    public static boolean hasCapability(final String owner, final Capability capability)
    {
        final Registration registration = providers.get(owner);
        return registration != null && registration.capabilities().contains(capability);
    }

    public static boolean declaresStudy(final ResourceLocation branch, final ResourceLocation id)
    {
        final Registration provider = providers.get(id.getNamespace());
        return provider != null && branch.equals(provider.studies().get(id));
    }

    public static boolean declaresStudyId(final ResourceLocation id)
    {
        final Registration provider = providers.get(id.getNamespace());
        return provider != null && provider.studies().containsKey(id);
    }

    public static Map<ResourceLocation, ResourceLocation> researchStudies()
    {
        final Map<ResourceLocation, ResourceLocation> studies = new LinkedHashMap<>();
        providers.values().forEach(provider -> studies.putAll(provider.studies()));
        return Map.copyOf(studies);
    }

    public static ProgressionDecision progression(final MinecraftServer server, final String owner, final ColonyRef colony,
      final ProgressionQuery query)
    {
        final Session current = active(server);
        if (current == null || !permitted(current, owner, colony, Capability.PROGRESSION)) { return ProgressionDecision.NATIVE; }
        return current.reviewPolicy(owner, providers.get(owner), new PolicyKey<>(owner, colony, query), current.progression,
          provider -> provider.progression(colony, query), ProgressionDecision.NATIVE);
    }

    public static OptionalInt workerCapacity(final MinecraftServer server, final String owner, final ColonyRef colony,
      final CapacityQuery query)
    {
        final Session current = active(server);
        if (current == null || !permitted(current, owner, colony, Capability.PROGRESSION)) { return OptionalInt.empty(); }
        return current.reviewPolicy(owner, providers.get(owner), new PolicyKey<>(owner, colony, query), current.capacities,
          provider -> provider.workerCapacity(colony, query), OptionalInt.empty());
    }

    public static boolean progressionCoolingDown(final MinecraftServer server, final String owner)
    {
        final Session current = active(server);
        return current != null && server.overworld().getGameTime() < current.retryPolicy.getOrDefault(owner, 0L);
    }

    public static void invalidateProgression(final MinecraftServer server, final ColonyRef colony, final String owner)
    {
        final Session current = active(server);
        if (current != null)
        {
            current.progression.keySet().removeIf(key -> key.colony().equals(colony));
            current.capacities.keySet().removeIf(key -> key.colony().equals(colony));
            if (owner != null) { current.retryPolicy.remove(owner); }
        }
    }

    public static boolean supportedJob(final ResourceLocation job)
    {
        final Registration registration = providers.get(job.getNamespace());
        return registration != null && registration.workplaces().stream()
          .anyMatch(value -> value.job().equals(job) && value.actions().contains(WorkforceUse.STAFF));
    }

    public static List<String> acquisitionProviders(final MinecraftServer server, final ColonyRef colony) {
        var current = active(server);
        return current == null ? List.of() : providers.keySet().stream()
            .filter(owner -> permitted(current, owner, colony, Capability.RESOURCES)).sorted().toList();
    }

    public static SupplyAcquisition.Reply acquisition(MinecraftServer server, String owner, SupplyAcquisition.Action action,
            SupplyAcquisition.Demand demand) {
        var current = active(server);
        var unknown = SupplyAcquisition.Reply.of(SupplyAcquisition.State.UNKNOWN);
        if (current == null || !permitted(current, owner, demand.colony(), Capability.RESOURCES)) { return unknown; }
        return invoke(owner, providers.get(owner), provider -> provider.acquisition(action, demand), unknown);
    }

    public static boolean supportsMilitary(final String owner)
    {
        final Registration registration = providers.get(owner);
        return registration != null && registration.capabilities().contains(Capability.MILITARY)
          && registration.militaryVersion() == MilitaryApi.VERSION;
    }

    /** Bounded twenty-tick observation cache; events invalidate it immediately. */
    public static Optional<MilitaryApi.Snapshot> military(final MinecraftServer server, final String owner, final ColonyRef colony)
    {
        final Session current = active(server);
        if (current == null || !supportsMilitary(owner) || !permitted(current, owner, colony, Capability.MILITARY)) { return Optional.empty(); }
        final long now = current.server.overworld().getGameTime();
        final MilitaryKey key = new MilitaryKey(owner, colony);
        final var previous = current.military.get(key);
        if (previous != null && now >= previous.tick() && now - previous.tick() < 20) { return previous.snapshot(); }
        final var result = reviewMilitary(current, owner, provider -> provider.military(colony), Optional.<MilitaryApi.Snapshot>empty());
        if (current.military.size() >= 256 && !current.military.containsKey(key))
        {
            current.military.remove(current.military.keySet().iterator().next());
        }
        current.military.put(key, new MilitaryObservation(now, result));
        return result;
    }

    /** Deliberately uncached: assignments may change after planning during the same server tick. */
    public static MilitaryApi.Decision citizenChange(final MinecraftServer server, final String owner, final ColonyRef colony,
      final MilitaryApi.CitizenQuery query)
    {
        final Session current = active(server);
        if (current == null || !supportsMilitary(owner) || !permitted(current, owner, colony, Capability.MILITARY))
        {
            return MilitaryApi.Decision.UNAVAILABLE;
        }
        return reviewMilitary(current, owner, provider -> provider.citizenChange(colony, query), MilitaryApi.Decision.UNAVAILABLE);
    }

    public static Optional<MilitaryApi.EquipmentStandard> equipmentStandard(final MinecraftServer server, final String owner,
      final ColonyRef colony, final MilitaryApi.CitizenQuery query)
    {
        final Session current = active(server);
        return current == null || !supportsMilitary(owner) || !permitted(current, owner, colony, Capability.MILITARY) ? Optional.empty()
          : reviewMilitary(current, owner, provider -> provider.equipmentStandard(colony, query), Optional.<MilitaryApi.EquipmentStandard>empty());
    }

    public static void invalidateMilitary(final MinecraftServer server, final ColonyRef colony)
    {
        final Session current = active(server);
        if (current != null) { current.military.keySet().removeIf(key -> key.colony().equals(colony)); }
    }

    private static <T> T reviewMilitary(final Session current, final String owner, final Function<AddonApi.Provider, T> read, final T fallback)
    {
        final long now = current.server.overworld().getGameTime();
        if (now < current.militaryRetry.getOrDefault(owner, 0L) || !current.reviewingMilitary.add(owner)) { return fallback; }
        try { return Objects.requireNonNull(read.apply(providers.get(owner).provider()), "Military provider response"); }
        catch (final RuntimeException | LinkageError failure)
        {
            current.militaryRetry.put(owner, now + 100);
            current.military.keySet().removeIf(key -> key.owner().equals(owner));
            ColonyAutopilot.LOGGER.warn("Military authority {} could not verify its records; automatic citizen changes are held.", owner, failure);
            return fallback;
        }
        finally { current.reviewingMilitary.remove(owner); }
    }

    public static boolean hasAdapter(final String owner, final AdapterWork work)
    {
        return adapter(owner, work) != null;
    }

    public static AdapterCapability adapter(final String owner, final AdapterWork work)
    {
        final Registration registered = providers.get(owner);
        final AdapterCapability adapter = registered == null ? null : registered.adapters().get(work.adapter());
        return adapter != null && adapter.kind() == work.kind() ? adapter : null;
    }

    public static List<ProfileContribution> profiles(final ColonyRef colony)
    {
        final Session current = active(null);
        if (current == null)
        {
            return List.of();
        }
        final List<ProfileContribution> result = new ArrayList<>();
        for (final var entry : providers.entrySet())
        {
            if (!entry.getValue().profiles().isEmpty() && permitted(current, entry.getKey(), colony, Capability.PROFILES))
            {
                result.addAll(entry.getValue().profiles());
            }
        }
        return List.copyOf(result);
    }

    public static Result checkRequirement(final MinecraftServer server, final String owner, final ColonyRef colony, final Requirement requirement)
    {
        final Session current = active(server);
        final Registration registration = providers.get(owner);
        if (current == null || registration == null || !owned(owner, requirement.key()) || !anyPermitted(current, owner, colony))
        {
            return new Result(State.UNKNOWN, "This addon prerequisite cannot be verified for the colony");
        }
        return invoke(owner, registration, provider -> provider.checkRequirement(colony, requirement),
          new Result(State.UNKNOWN, "The addon could not evaluate this prerequisite"));
    }

    public static Optional<Region> resolveRegion(final MinecraftServer server, final String owner, final ColonyRef colony, final ResourceLocation id)
    {
        final Session current = active(server);
        final Registration registration = providers.get(owner);
        if (current == null || registration == null || !owned(owner, id) || !permitted(current, owner, colony, Capability.REGIONS))
        {
            return Optional.empty();
        }
        return invoke(owner, registration, provider -> provider.territory(colony, id), Optional.<Region>empty())
          .filter(region -> id.equals(region.id()));
    }

    public static void publish(final MinecraftServer server, final String owner, final Event event)
    {
        publish(server, owner, event, null);
    }

    public static void publish(final MinecraftServer server, final String owner, final Event event, final Capability required)
    {
        final Session current = active(server);
        if (current != null && (event.id() == null || owned(owner, event.id())) && current.events.size() < MAX_EVENTS && registered(owner))
        {
            current.events.addLast(new QueuedEvent(owner, event, required));
        }
    }

    public static void publishColony(final MinecraftServer server, final Event event, final Capability required)
    {
        final Session current = active(server);
        if (current == null || event.id() != null)
        {
            return;
        }
        providers.forEach((owner, registration) -> {
            if (current.events.size() < MAX_EVENTS && permitted(current, owner, event.colony(), required))
            {
                current.events.addLast(new QueuedEvent(owner, event, required));
            }
        });
    }

    private static void flush(final MinecraftServer server)
    {
        final Session current = active(server);
        if (current == null)
        {
            return;
        }
        for (int index = 0, pending = Math.min(EVENTS_PER_TICK, current.events.size()); index < pending; index++)
        {
            final var queued = current.events.removeFirst();
            final var registration = providers.get(queued.owner());
            if (registration != null && (queued.required() == null ? anyPermitted(current, queued.owner(), queued.event().colony())
                  : permitted(current, queued.owner(), queued.event().colony(), queued.required())))
            {
                invoke(queued.owner(), registration, provider -> {
                    provider.onEvent(queued.event());
                    return true;
                }, false);
            }
        }
    }

    private static Session active(final MinecraftServer expected)
    {
        final Session current = session;
        return current != null && (expected == null || expected == current.server) && current.server.isSameThread() ? current : null;
    }

    private static boolean anyPermitted(final Session current, final String owner, final ColonyRef colony)
    {
        final Registration registration = providers.get(owner);
        return registration != null && registration.capabilities().stream().filter(cap -> cap != Capability.INCIDENTS && cap != Capability.PROGRESSION)
          .anyMatch(cap -> current.bridge.authorized(owner, colony, cap));
    }

    private static boolean permitted(final Session current, final String owner, final ColonyRef colony, final Capability capability)
    {
        return hasCapability(owner, capability) && current.bridge.authorized(owner, colony, capability);
    }

    private static boolean owned(final String owner, final ResourceLocation id)
    {
        return id != null && owner.equals(id.getNamespace());
    }

    private static <T> T invoke(final String owner, final Registration registration, final Function<AddonApi.Provider, T> call, final T fallback)
    {
        try
        {
            return Objects.requireNonNullElse(call.apply(registration.provider()), fallback);
        }
        catch (final RuntimeException | LinkageError failure)
        {
            ColonyAutopilot.LOGGER.warn("Colony Autopilot addon {} failed during an API callback", owner, failure);
            return fallback;
        }
    }

    private record ScopedAccess(String owner, Session current) implements Access
    {
        private boolean live()
        {
            return current == active(current.server) && !current.reviewingPolicy.contains(owner) && !current.reviewingMilitary.contains(owner);
        }

        private boolean regionAllowed(final ColonyRef colony, final Region region)
        {
            return region == null || owned(owner, region.id()) && permitted(current, owner, colony, Capability.REGIONS);
        }

        @Override
        public Result submit(final Request request)
        {
            if (!live())
            {
                return OFFLINE;
            }
            if (!current.allow(owner))
            {
                return TOO_MANY;
            }
            if (!owned(owner, request.id()) || request.region() != null && !owned(owner, request.region().id()))
            {
                return FOREIGN;
            }
            final var objective = request.objective();
            final var nativeAction = objective instanceof Strategic strategic ? strategic.action() : objective;
            if (nativeAction instanceof AdapterWork work && !hasAdapter(owner, work))
            {
                return new Result(State.REJECTED, "The owner did not register that physical adapter and operation");
            }
            if (!permitted(current, owner, request.colony(), objective.capability()) || !regionAllowed(request.colony(), request.region())
                  || objective instanceof Strategic strategic && !permitted(current, owner, request.colony(), strategic.action().capability()))
            {
                return DENIED;
            }
            if (request.requirements().stream().anyMatch(requirement -> requirement.type() == AddonApi.RequirementType.CUSTOM && !owned(owner, requirement.key())))
            {
                return FOREIGN;
            }
            return current.bridge.submit(owner, request);
        }

        @Override
        public Result status(final ColonyRef colony, final ResourceLocation id)
        {
            return lookup(colony, id, false);
        }

        @Override
        public Result cancel(final ColonyRef colony, final ResourceLocation id)
        {
            return lookup(colony, id, true);
        }

        @Override
        public Result releaseReservation(final ColonyRef colony, final ResourceLocation id, final int count)
        {
            if (!live()) { return OFFLINE; }
            if (!current.allow(owner)) { return TOO_MANY; }
            if (!owned(owner, id)) { return FOREIGN; }
            if (!permitted(current, owner, colony, Capability.RESOURCES)) { return DENIED; }
            if (count < 1 || count > AddonApi.MAX_STACKED_ITEMS)
            {
                return new Result(State.REJECTED, "Invalid release quantity");
            }
            return current.bridge.releaseReservation(owner, colony, id, count);
        }

        @Override
        public Optional<AdapterWork> activeAdapterWork(final ColonyRef colony, final ResourceLocation id)
        {
            return live() && current.allow(owner) && owned(owner, id) && permitted(current, owner, colony, Capability.RESOURCES)
              ? current.bridge.activeAdapterWork(owner, colony, id) : Optional.empty();
        }

        private Result lookup(final ColonyRef colony, final ResourceLocation id, final boolean cancel)
        {
            if (!live())
            {
                return OFFLINE;
            }
            if (!current.allow(owner))
            {
                return TOO_MANY;
            }
            if (!owned(owner, id))
            {
                return FOREIGN;
            }
            if (!anyPermitted(current, owner, colony))
            {
                return DENIED;
            }
            return cancel ? current.bridge.cancel(owner, colony, id) : current.bridge.status(owner, colony, id);
        }

        @Override
        public Result stock(final ColonyRef colony, final Resource resource, final Region region)
        {
            return query(colony, region, Capability.RESOURCES, bridge -> bridge.stock(owner, colony, resource, region));
        }

        @Override
        public Result workforce(final ColonyRef colony, final Workforce workforce, final Region region)
        {
            return query(colony, region, Capability.WORKFORCE, bridge -> bridge.workforce(owner, colony, workforce, region));
        }

        @Override
        public Result research(final ColonyRef colony, final Research research)
        {
            return query(colony, null, Capability.RESEARCH, bridge -> bridge.research(owner, colony, research));
        }

        @Override
        public Optional<ResearchDetails> researchDetails(final ColonyRef colony, final Research research)
        {
            return colony != null && research != null && live() && current.allow(owner) && owned(owner, research.study())
              && permitted(current, owner, colony, Capability.RESEARCH) && permitted(current, owner, colony, Capability.PROGRESSION)
              ? current.bridge.researchDetails(owner, colony, research) : Optional.empty();
        }

        @Override
        public Optional<Region> territory(final ColonyRef colony, final ResourceLocation id)
        {
            return live() && current.allow(owner) ? resolveRegion(current.server, owner, colony, id) : Optional.empty();
        }

        @Override
        public List<WorkplaceCapability> workplaces(final ColonyRef colony)
        {
            return live() && current.allow(owner) && permitted(current, owner, colony, Capability.WORKFORCE)
              ? providers.get(owner).workplaces() : List.of();
        }

        @Override
        public List<StorageCapability> storage(final ColonyRef colony)
        {
            return live() && current.allow(owner) && permitted(current, owner, colony, Capability.RESOURCES)
              ? providers.get(owner).storage() : List.of();
        }

        @Override
        public Optional<IncidentObservation> incident(final ColonyRef colony, final ResourceLocation id)
        {
            return colony != null && id != null && live() && current.allow(owner) && permitted(current, owner, colony, Capability.INCIDENTS)
              ? current.bridge.incident(colony, id) : Optional.empty();
        }

        @Override
        public boolean progressionChanged(final ColonyRef colony)
        {
            return live() && current.allow(owner)
              && permitted(current, owner, colony, Capability.PROGRESSION) && current.bridge.progressionChanged(owner, colony);
        }

        @Override
        public boolean claimMilitaryAuthority(final ColonyRef colony)
        {
            return colony != null && live() && current.allow(owner) && supportsMilitary(owner)
              && permitted(current, owner, colony, Capability.MILITARY) && current.bridge.claimMilitaryAuthority(owner, colony);
        }

        @Override
        public boolean militaryChanged(final ColonyRef colony)
        {
            return colony != null && live() && current.allow(owner)
              && permitted(current, owner, colony, Capability.MILITARY) && current.bridge.militaryChanged(owner, colony);
        }

        @Override
        public Result constructionSite(final ColonyRef colony, final Region region)
        {
            if (!live()) { return OFFLINE; }
            if (!current.allow(owner)) { return TOO_MANY; }
            return colony != null && region != null && regionAllowed(colony, region)
              && permitted(current, owner, colony, Capability.INFRASTRUCTURE)
              ? current.bridge.constructionSite(owner, colony, region) : DENIED;
        }

        @Override
        public Result notifyState(final ColonyRef colony, final Notification notification)
        {
            if (!live()) { return OFFLINE; }
            if (!current.allow(owner)) { return TOO_MANY; }
            if (colony == null || notification == null) { return DENIED; }
            if (!owned(owner, notification.id())) { return FOREIGN; }
            if (!permitted(current, owner, colony, notification.capability())) { return DENIED; }
            return current.bridge.notifyState(owner, colony, notification);
        }

        private Result query(final ColonyRef colony, final Region region, final Capability capability, final Function<Bridge, Result> operation)
        {
            if (!live())
            {
                return OFFLINE;
            }
            if (!current.allow(owner))
            {
                return TOO_MANY;
            }
            if (!permitted(current, owner, colony, capability) || !regionAllowed(colony, region))
            {
                return DENIED;
            }
            return operation.apply(current.bridge);
        }
    }
}
