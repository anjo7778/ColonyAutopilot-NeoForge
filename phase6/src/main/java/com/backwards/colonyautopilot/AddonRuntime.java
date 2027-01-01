// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi.*;
import com.backwards.colonyautopilot.api.internal.AddonRegistry;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.research.util.ResearchState;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.backwards.colonyautopilot.api.AddonApi.NATIVE_RAID_INCIDENT;

/** Connects owner-scoped requests to the governor and native project owners. */
final class AddonRuntime implements AddonRegistry.Bridge
{
    static final String DELIVERY_PREFIX = "Colony Autopilot addon supply / ";
    private static final long RETRY = 200;
    private static final long RESERVATION_TICKS = 24_000;
    private static final String SITE_OR_SCHEMATIC_UNAVAILABLE = "The native site or schematic is unavailable";
    private static AddonRuntime active;
    private final GrowthDirector growth;
    private final UpgradeDirector upgrades;
    private final ResearchDirector research;
    private final ColonyEconomy economy;
    private final WorkforceDirector workforce;
    private final PublicWorks publicWorks;
    private MinecraftServer server;

    record Candidate(StrategicAction action, int priority, State state, String title, String reason) {}

    AddonRuntime(final GrowthDirector growth, final UpgradeDirector upgrades, final ResearchDirector research,
      final ColonyEconomy economy, final WorkforceDirector workforce, final PublicWorks publicWorks)
    {
        this.growth = growth;
        this.upgrades = upgrades;
        this.research = research;
        this.economy = economy;
        this.workforce = workforce;
        this.publicWorks = publicWorks;
        active = this;
    }

    @SubscribeEvent
    public void start(final ServerStartedEvent event)
    {
        server = event.getServer();
        final var studies = AddonRegistry.researchStudies();
        if (!studies.isEmpty()) { AddonOrders.get(server.overworld()).observeStudies(studies); }
        AddonRegistry.bind(server, this);
        GrowthProfiles.authorizationChanged();
    }

    @SubscribeEvent
    public void stop(final ServerStoppingEvent event)
    {
        AddonRegistry.unbind(event.getServer());
        GrowthProfiles.authorizationChanged();
        server = null;
    }

    static ColonyRef ref(final IColony colony)
    {
        return new ColonyRef(colony.getDimension().location(), colony.getID());
    }

    private IColony resolve(final ColonyRef target)
    {
        if (server == null || !server.isSameThread())
        {
            return null;
        }
        for (final ServerLevel level : server.getAllLevels())
        {
            if (level.dimension().location().equals(target.dimension()))
            {
                return IColonyManager.getInstance().getColonyByWorld(target.id(), level);
            }
        }
        return null;
    }

    static AddonOrders store(final IColony colony)
    {
        return colony.getWorld() instanceof ServerLevel level ? AddonOrders.find(level) : null;
    }

    static List<String> statusLines(final IColony colony, final int limit)
    {
        final var data = store(colony);
        if (data == null || limit <= 0) { return List.of(); }
        final List<String> lines = new ArrayList<>();
        if (data.progressionOwner(colony.getID()) != null) { lines.add(ProviderProgression.status(colony)); }
        if (ProviderMilitary.authoritative(colony)) { lines.addAll(ProviderMilitary.statusLines(colony, Math.min(4, limit - lines.size()))); }
        data.entries(colony.getID()).stream().filter(entry -> !AddonOrders.terminal(entry.result().state()))
          .limit(limit - lines.size()).map(entry -> entry.key().id() + " · " + entry.result().state() + " · " + entry.result().detail()).forEach(lines::add);
        lines.addAll(ColonyJournal.providerStatus(colony, limit - lines.size()));
        return List.copyOf(lines);
    }

    static boolean granted(final IColony colony, final String owner, final Capability capability)
    {
        final var data = store(colony);
        return data != null && data.authorized(colony.getID(), owner, capability);
    }

    @Override
    public boolean authorized(final String owner, final ColonyRef target, final Capability capability)
    {
        final IColony colony = resolve(target);
        return colony != null && granted(colony, owner, capability);
    }

    @Override
    public Result notifyState(final String owner, final ColonyRef target, final Notification notification)
    {
        final IColony colony = resolve(target);
        if (colony == null || notification == null || !owner.equals(notification.id().getNamespace())
              || !granted(colony, owner, notification.capability()))
        {
            return new Result(State.REJECTED, "The provider notification is not authorized for this loaded colony");
        }
        final boolean changed = ColonyJournal.providerState(colony, notification);
        return new Result(State.ACCEPTED, changed ? "Provider state recorded" : "Provider state unchanged");
    }

    @Override
    public Optional<IncidentObservation> incident(final ColonyRef target, final ResourceLocation id)
    {
        if (!NATIVE_RAID_INCIDENT.equals(id)) { return Optional.empty(); }
        final IColony colony = resolve(target);
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            return Optional.empty();
        }
        return Optional.of(new IncidentObservation(id, EmergencyDefense.activeRaid(colony), level.getGameTime()));
    }

    @Override
    public boolean progressionChanged(final String owner, final ColonyRef target)
    {
        final IColony colony = resolve(target);
        if (colony == null || !owner.equals(ProviderProgression.selected(colony))) { return false; }
        progressionUpdated(colony);
        return true;
    }

    @Override
    public boolean claimMilitaryAuthority(final String owner, final ColonyRef target)
    {
        final IColony colony = resolve(target);
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level) || !AddonRegistry.supportsMilitary(owner)
          || !granted(colony, owner, Capability.MILITARY)) { return false; }
        final var data = AddonOrders.get(level);
        final String previous = data.militaryOwner(colony.getID());
        if (previous != null) { return previous.equals(owner); }
        final boolean changed = data.claimMilitary(colony.getID(), owner);
        if (changed) { ProviderMilitary.changed(colony); }
        return changed;
    }

    @Override
    public boolean militaryChanged(final String owner, final ColonyRef target)
    {
        final IColony colony = resolve(target);
        if (colony == null || !owner.equals(ProviderMilitary.selected(colony))) { return false; }
        ProviderMilitary.changed(colony);
        return true;
    }

    @Override
    public Result constructionSite(final String owner, final ColonyRef target, final Region region)
    {
        final IColony colony = resolve(target);
        if (colony == null || region == null || !region.id().getNamespace().equals(owner)
          || !granted(colony, owner, Capability.INFRASTRUCTURE) || !granted(colony, owner, Capability.REGIONS))
        {
            return new Result(State.REJECTED, "The construction site observation is not authorized");
        }
        return AddonConstructionSite.observe(colony, region);
    }

    static void progressionUpdated(final IColony colony)
    {
        if (colony.getWorld() instanceof ServerLevel level)
        {
            AddonRegistry.invalidateProgression(level.getServer(), ref(colony), ProviderProgression.selected(colony));
        }
        if (active != null) { active.growth.progressionChanged(colony); }
        permissionChanged(colony);
        ColonyDashboard.invalidate(colony);
    }

    @Override
    public Result submit(final String owner, final Request request)
    {
        final IColony colony = resolve(request.colony());
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level))
        {
            return new Result(State.REJECTED, "The native colony is unavailable");
        }
        final String refusal = admission(colony, owner, request);
        if (refusal != null)
        {
            return new Result(State.REJECTED, refusal);
        }
        final var data = AddonOrders.get(level);
        final var key = new AddonOrders.Key(owner, request.id());
        final var before = data.get(colony.getID(), key);
        if (before != null)
        {
            return before.request().equals(request) ? before.result() : new Result(State.REJECTED, "This request ID already describes a different objective");
        }
        if (unwrap(request.objective()) instanceof Research study && ProviderResearch.owner(colony, study.branch(), study.study()) != null
          && claimsStudy(colony, study.branch(), study.study()))
        {
            return new Result(State.REJECTED, "A pending provider request already owns this exact native study");
        }
        final var initial = new Result(State.ACCEPTED, "Waiting for the colony governor to review the objective");
        final long now = level.getGameTime();
        if (!data.add(new AddonOrders.Entry(key, request, initial, "", now, 0)))
        {
            return new Result(State.BLOCKED, "Addon work or permanent receipt capacity is full, or a saved receipt needs repair; no old request ID was discarded");
        }
        emit(colony, key, EventType.ACCEPTED, initial);
        return initial;
    }

    private static String admission(final IColony colony, final String owner, final Request request)
    {
        if (!ref(colony).equals(request.colony())) { return "The saved request belongs to a different colony or dimension"; }
        final var objective = unwrap(request.objective());
        final Capability wrapper = request.objective().capability();
        final Capability action = objective.capability();
        if (objective instanceof Research study)
        {
            final String hold = ProviderResearch.admissionHold(colony, owner, study.branch(), study.study());
            if (hold != null) { return hold; }
        }
        if (!AddonOrders.validOwner(owner) || !request.id().getNamespace().equals(owner) || !AddonRegistry.registered(owner)
              || !AddonRegistry.hasCapability(owner, wrapper) || !granted(colony, owner, wrapper)
              || !AddonRegistry.hasCapability(owner, action) || !granted(colony, owner, action))
        {
            return "The colony has not authorized this addon and its underlying capability";
        }
        if (objective instanceof AdapterWork work && (!work.adapter().getNamespace().equals(owner) || !AddonRegistry.hasAdapter(owner, work)))
        {
            return "The owner has no matching production or transport adapter registration";
        }
        return request.region() != null && (!request.region().id().getNamespace().equals(owner)
              || !granted(colony, owner, Capability.REGIONS) || !AddonRegistry.hasCapability(owner, Capability.REGIONS))
          ? "The owner has no territory grant for this colony" : null;
    }

    @Override
    public Result status(final String owner, final ColonyRef target, final ResourceLocation id)
    {
        final IColony colony = resolve(target);
        final var data = colony == null ? null : store(colony);
        final var entry = data == null ? null : data.get(colony.getID(), new AddonOrders.Key(owner, id));
        return entry == null ? new Result(State.UNKNOWN, "No owned request has that ID") : entry.result();
    }

    @Override
    public Optional<AdapterWork> activeAdapterWork(final String owner, final ColonyRef target, final ResourceLocation id)
    {
        final IColony colony = resolve(target);
        final var entry = colony == null ? null : current(colony, new AddonOrders.Key(owner, id));
        if (entry == null || entry.result().state() != State.STARTED || !entry.nativeKey().equals("adapter")
              || !AutopilotConfig.masterOn() || !GovernorSettings.enabled(colony) || GovernorSettings.mode(colony) == GovernorSettings.Mode.PAUSED
              || !GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING) || admission(colony, owner, entry.request()) != null
              || !(unwrap(entry.request().objective()) instanceof AdapterWork work) || !AddonAdapters.active(colony, entry))
        {
            return Optional.empty();
        }
        return Optional.of(work);
    }

    @Override
    public Result cancel(final String owner, final ColonyRef target, final ResourceLocation id)
    {
        final IColony colony = resolve(target);
        return colony == null ? new Result(State.UNKNOWN, "Colony is unavailable") : cancel(colony, new AddonOrders.Key(owner, id));
    }

    static Result cancel(final IColony colony, final AddonOrders.Key key)
    {
        final var data = store(colony);
        final var entry = data == null ? null : data.get(colony.getID(), key);
        if (entry == null || active == null || AddonOrders.terminal(entry.result().state()))
        {
            return entry == null ? new Result(State.UNKNOWN, "No owned request") : entry.result();
        }
        active.cancelDelivery(colony, entry);
        if (reserves(unwrap(entry.request().objective())) && entry.reservation().amount() > 0)
        {
            return active.storeReservation(colony, entry, State.CANCELLED, "Reservation cancelled and released", entry.reservation().expire(), 0).result();
        }
        return active.changed(colony, entry, State.CANCELLED, "Cancelled. Existing native construction and research continue.", "", 0).result();
    }

    @Override
    public Result releaseReservation(final String owner, final ColonyRef target, final ResourceLocation id, final int count)
    {
        final IColony colony = resolve(target);
        return colony == null ? new Result(State.UNKNOWN, "Colony is unavailable") : releaseReservation(colony, new AddonOrders.Key(owner, id), count);
    }

    static Result releaseReservation(final IColony colony, final AddonOrders.Key key, final int count)
    {
        final var entry = current(colony, key);
        if (entry == null || active == null) { return new Result(State.UNKNOWN, "No owned reservation has that ID"); }
        final var reservation = entry.reservation();
        final long now = colony.getWorld().getGameTime();
        if (!(unwrap(entry.request().objective()) instanceof Resource supply) || !reserves(supply)
              || entry.result().state() != State.STARTED || now >= reservation.expiresAt())
        {
            return new Result(State.REJECTED, "This request has no active reservation");
        }
        if (count <= 0 || count > reservation.amount())
        {
            return new Result(State.REJECTED, "Release exceeds the reserved quantity", reservation.measurements(supply.count()));
        }
        final var next = reservation.release(count);
        if (next.amount() + next.remaining(supply.count()) == 0)
        {
            return active.storeReservation(colony, entry, State.CANCELLED, "All reserved stock released", next.expire(), 0).result();
        }
        return active.storeReservation(colony, entry, State.STARTED, reservationDetail(supply, next), next, entry.retryAt()).result();
    }

    @Override
    public Result stock(final String owner, final ColonyRef target, final Resource request, final Region region)
    {
        final IColony colony = resolve(target);
        return colony == null ? new Result(State.UNKNOWN, "Colony is unavailable") : stock(colony, request, region, null);
    }

    private Result stock(final IColony colony, final Resource supply, final Region region, final AddonOrders.Key ignore)
    {
        final var item = BuiltInRegistries.ITEM.getOptional(supply.item()).orElse(Items.AIR);
        if (item == Items.AIR)
        {
            return new Result(State.BLOCKED, "Item registration is unavailable: " + supply.item());
        }
        final int free = economy.addonStock(colony, new ItemStack(item), region, ignore);
        return free < 0 ? new Result(State.UNKNOWN, "Warehouse stock is not fully observed") : new Result(free >= supply.count() ? State.COMPLETED : State.BLOCKED,
          free + " uncommitted " + supply.item() + " available", Map.of("available", (long) free, "requested", (long) supply.count()));
    }

    @Override
    public Result workforce(final String owner, final ColonyRef target, final Workforce request, final Region region)
    {
        final IColony colony = resolve(target);
        return colony == null ? new Result(State.UNKNOWN, "Colony is unavailable") : workforce.addonWorkforce(colony, request, region, false);
    }

    @Override
    public Result research(final String owner, final ColonyRef target, final Research request)
    {
        final IColony colony = resolve(target);
        if (colony == null) { return new Result(State.UNKNOWN, "Colony is unavailable"); }
        final String hold = ProviderResearch.admissionHold(colony, owner, request.branch(), request.study());
        return hold == null ? research.addonResearch(colony, request, null, false) : new Result(State.BLOCKED, hold);
    }

    @Override
    public Optional<ResearchDetails> researchDetails(final String owner, final ColonyRef target, final Research request)
    {
        final IColony colony = resolve(target);
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter())
              || !owner.equals(ProviderResearch.owner(colony, request.branch(), request.study()))
              || !ProviderResearch.available(colony, request.branch(), request.study()))
        {
            return Optional.empty();
        }
        return ProviderResearch.details(colony, owner, request, research.addonResearch(colony, request, null, false));
    }

    static boolean claimsStudy(final IColony colony, final ResourceLocation branch, final ResourceLocation study)
    {
        final var data = store(colony);
        return data != null && data.entries(colony.getID()).stream().anyMatch(entry -> !AddonOrders.terminal(entry.result().state())
          && unwrap(entry.request().objective()) instanceof Research work && branch.equals(work.branch()) && study.equals(work.study()));
    }

    static List<Candidate> candidates(final IColony colony)
    {
        final var runtime = active;
        final var data = store(colony);
        if (runtime == null || runtime.server == null || data == null)
        {
            return List.of();
        }
        final List<Candidate> result = new ArrayList<>();
        final long now = colony.getWorld().getGameTime();
        final var entries = data.entries(colony.getID());
        if (entries.stream().anyMatch(entry -> reservation(entry) && entry.reservation().amount() > 0 && now < entry.reservation().expiresAt()))
        {
            runtime.reconcileReservations(colony, entries, now);
        }
        for (var entry : data.entries(colony.getID()))
        {
            if (AddonOrders.terminal(entry.result().state())) { continue; }
            if (runtime.suspendIfUnauthorized(colony, entry)) { continue; }
            entry = runtime.observe(colony, entry);
            if (AddonOrders.terminal(entry.result().state())) { continue; }
            if (reservation(entry) && unwrap(entry.request().objective()) instanceof Resource supply)
            {
                if (entry.reservation().remaining(supply.count()) == 0) { continue; }
                final String hold = runtime.hold(colony, entry);
                result.add(new Candidate(action(entry), Math.min(entry.request().priority(), 65), hold == null ? State.ACCEPTED : State.BLOCKED,
                  entry.request().id().toString(), entry.result().detail() + (hold == null ? " · ready to reserve more" : " · " + hold)));
                continue;
            }
            if (entry.result().state() != State.STARTED && entry.retryAt() <= colony.getWorld().getGameTime())
            {
                final String hold = runtime.hold(colony, entry);
                if (hold == null && entry.result().state() == State.BLOCKED && entry.nativeKey().isEmpty()
                      && unwrap(entry.request().objective()) instanceof Construction
                      && SITE_OR_SCHEMATIC_UNAVAILABLE.equals(entry.result().detail()))
                {
                    // A retry may revalidate the design, but its eligibility does not establish that
                    // the previous site/schematic failure has cleared. Keep that public status until
                    // the asynchronous placement result, retaining the same owner and request.
                    result.add(new Candidate(action(entry), Math.min(entry.request().priority(), 65), State.ACCEPTED,
                      entry.request().id().toString(), entry.result().detail() + " · ready to recheck"));
                    continue;
                }
                entry = runtime.changed(colony, entry, hold == null ? State.ACCEPTED : State.BLOCKED,
                  hold == null ? "Eligible for governor selection" : hold, entry.nativeKey(), entry.retryAt());
            }
            result.add(new Candidate(action(entry), Math.min(entry.request().priority(), 65), entry.result().state(),
              entry.request().id().toString(), entry.result().detail()));
        }
        return List.copyOf(result);
    }

    private void reconcileReservations(final IColony colony, final List<AddonOrders.Entry> entries, final long now)
    {
        final var review = economy.reservationStock(colony);
        for (final var entry : entries)
        {
            if (!reservation(entry) || now >= entry.reservation().expiresAt() || entry.reservation().amount() == 0
                  || !(unwrap(entry.request().objective()) instanceof Resource supply) || admission(colony, entry.key().owner(), entry.request()) != null)
            {
                continue;
            }
            final var item = BuiltInRegistries.ITEM.getOptional(supply.item()).orElse(null);
            final int backed = item == null ? 0 : review.verify(new ItemStack(item), entry.request().region(), entry.reservation().amount());
            if (backed >= 0 && backed < entry.reservation().amount())
            {
                final var next = entry.reservation().reconcile(backed);
                final var state = backed == 0 ? State.BLOCKED : State.STARTED;
                storeReservation(colony, entry, state, reservationDetail(supply, next) + " · warehouse stock changed", next, now);
            }
        }
    }

    static void permissionChanged(final IColony colony)
    {
        final var data = store(colony);
        if (active != null && data != null)
        {
            data.entries(colony.getID()).stream().filter(entry -> !AddonOrders.terminal(entry.result().state()))
              .forEach(entry -> active.suspendIfUnauthorized(colony, entry));
        }
    }

    private boolean suspendIfUnauthorized(final IColony colony, final AddonOrders.Entry entry)
    {
        final String unavailable = admission(colony, entry.key().owner(), entry.request());
        if (unavailable == null) { return false; }
        if (entry.result().state() != State.SUSPENDED)
        {
            final boolean deliveryDispatched = entry.nativeKey().startsWith("delivery|") && economy.addonDeliveryDispatched(colony, deliveryToken(entry), entry.key());
            if (!entry.nativeKey().equals("adapter") && !deliveryDispatched) { cancelDelivery(colony, entry); }
            final boolean uncommitted = !deliveryDispatched && (entry.nativeKey().startsWith("delivery|")
              || entry.nativeKey().equals("research-supply") || entry.nativeKey().equals("production"));
            changed(colony, entry, State.SUSPENDED, unavailable, uncommitted ? "" : entry.nativeKey(), entry.retryAt());
        }
        return true;
    }

    static boolean external(final StrategicAction action)
    {
        return action.key().startsWith("addon|");
    }

    static boolean stillReady(final IColony colony, final StrategicAction action)
    {
        final var entry = offered(colony, action);
        return active != null && entry != null && active.hold(colony, entry) == null;
    }

    static long lastReviewed(final IColony colony, final StrategicAction action)
    {
        final var entry = offered(colony, action);
        return entry == null ? Long.MAX_VALUE : entry.retryAt();
    }

    static void dispatch(final IColony colony, final StrategicAction action)
    {
        final var entry = offered(colony, action);
        if (active != null && entry != null && StrategicGovernor.permits(colony, action) && active.hold(colony, entry) == null)
        {
            active.dispatch(colony, entry, action);
        }
    }

    static boolean defense(final IColony colony, final StrategicAction action)
    {
        final var entry = offered(colony, action);
        if (entry == null || !(unwrap(entry.request().objective()) instanceof Construction construction)) { return false; }
        final var hut = RegisteredHuts.resolve(construction.building().toString());
        return hut.accepted() && StrategicGovernor.defenseHut(hut.block());
    }

    private static AddonOrders.Entry offered(final IColony colony, final StrategicAction strategic)
    {
        final var data = store(colony);
        if (!external(strategic) || data == null) { return null; }
        final String[] key = strategic.key().split("\\|", 3);
        final var id = key.length == 3 ? ResourceLocation.tryParse(key[2]) : null;
        final var entry = id == null ? null : data.get(colony.getID(), new AddonOrders.Key(key[1], id));
        return entry != null && !AddonOrders.terminal(entry.result().state()) && action(entry).equals(strategic) ? entry : null;
    }

    private String hold(final IColony colony, final AddonOrders.Entry entry)
    {
        if (!GovernorSettings.enabled(colony) || !(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            return "Enable the governor for this loaded colony";
        }
        final var request = entry.request();
        final String grant = admission(colony, entry.key().owner(), request);
        if (grant != null) { return grant; }
        if (entry.result().state() == State.STARTED && !reservation(entry) || entry.retryAt() > level.getGameTime())
        {
            return "Waiting for the next eligible native review";
        }
        final var category = action(entry).category();
        if (!GovernorSettings.delegated(colony, category) || !GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)
              || defense(colony, action(entry)) && !GovernorSettings.delegated(colony, StrategicPolicy.Category.DEFENSE))
        {
            return "Category authority withheld";
        }
        for (final Requirement requirement : request.requirements())
        {
            if (!satisfies(colony, entry.key().owner(), request.region(), requirement))
            {
                return "Unmet " + requirement.type().name().toLowerCase(java.util.Locale.ROOT) + " prerequisite"
                  + (requirement.key() == null ? "" : " · " + requirement.key()) + " × " + requirement.amount();
            }
        }
        final var target = unwrap(request.objective());
        final BlockPos site = position(target);
        if (site != null && !DistrictPlanning.claimedAnchor(colony, level, site)) { return "The requested site is outside the colony's loaded claims"; }
        return switch (target)
        {
            case Construction build -> constructionHold(colony, level, build, request.region());
            case Resource supply -> resourceHold(colony, supply, entry);
            case Workforce staff -> check(workforce.addonWorkforce(colony, staff, request.region(), false));
            case Research study -> request.region() == null ? researchHold(colony, study, entry)
              : "Native University selection does not support a constrained research territory";
            case Infrastructure works -> publicWorks.addonHold(colony, works);
            case AdapterWork ignored -> AddonAdapters.hold(colony, entry);
            case Strategic ignored -> "Nested objectives are unsupported";
        };
    }

    private static String check(final Result result)
    {
        return result.state() == State.ACCEPTED || result.state() == State.COMPLETED ? null : result.detail();
    }

    private String researchHold(final IColony colony, final Research study, final AddonOrders.Entry entry)
    {
        final var result = research.addonResearch(colony, study, entry.key(), false);
        return result.state() == State.STARTED ? null : check(result);
    }

    private boolean satisfies(final IColony colony, final String owner, final Region region, final Requirement requirement)
    {
        final int amount = requirement.amount();
        return switch (requirement.type())
        {
            case POPULATION -> colony.getCitizenManager().getCurrentCitizenCount() >= amount;
            case HOUSING -> colony.getServerBuildingManager().getBuildings().values().stream().limit(512).filter(hut -> inside(region, hut.getID()) && hut.getBuildingLevel() > 0)
              .flatMap(hut -> hut.getModules(LivingBuildingModule.class).stream())
              .mapToInt(module -> Math.max(0, module.getModuleMax() - module.getAssignedCitizen().size())).sum() >= amount;
            case BUILDING_COUNT, BUILDING_LEVEL -> {
                final var hut = RegisteredHuts.resolve(requirement.key().toString());
                yield hut.accepted() && colony.getServerBuildingManager().getBuildings().values().stream().limit(512)
                  .filter(building -> inside(region, building.getID()) && building.getBuildingType().getBuildingBlock() == hut.block())
                  .mapToInt(building -> requirement.type() == RequirementType.BUILDING_COUNT ? (building.getBuildingLevel() > 0 ? 1 : 0) : building.getBuildingLevel())
                  .sum() >= amount;
            }
            case WORKFORCE -> workforce.addonWorkforce(colony, new Workforce(requirement.key(), Math.min(amount, 32), WorkforceUse.STAFF, null), region, false)
              .measurements().getOrDefault("assigned", 0L) >= amount;
            case RESOURCE -> stock(colony, new Resource(requirement.key(), amount, ResourceUse.REQUEST, null), region, null).state() == State.COMPLETED;
            case RESEARCH -> {
                final var study = colony.getResearchManager().getResearchTree().getResearch(requirement.qualifier(), requirement.key());
                yield study != null && study.getState() == ResearchState.FINISHED;
            }
            case INFRASTRUCTURE -> publicWorks.countAddonWorks(colony, requirement.key(), region) >= amount;
            case CUSTOM -> AddonRegistry.checkRequirement(server, owner, ref(colony), requirement).state() == State.COMPLETED;
        };
    }

    static boolean inside(final Region region, final BlockPos pos)
    {
        return region == null || region.contains(pos);
    }

    private String constructionHold(final IColony colony, final ServerLevel level, final Construction build, final Region region)
    {
        final var hut = RegisteredHuts.resolve(build.building().toString());
        if (!hut.accepted()) { return hut.refusal(); }
        final var targets = targets(colony, build, region);
        if (targets.stream().filter(existing -> existing.getBuildingLevel() >= build.level()).count() >= build.count()) { return null; }
        if (targets.size() >= build.count())
        {
            if (!GovernorSettings.delegated(colony, StrategicPolicy.Category.UPGRADES)) { return "Native upgrade authority withheld"; }
            final var waiting = targets.stream().filter(existing -> existing.getBuildingLevel() < build.level()).toList();
            if (waiting.stream().anyMatch(existing -> upgradeHold(colony, existing, region) == null)) { return null; }
            return upgradeHold(colony, waiting.getFirst(), region);
        }
        if (!GovernorSettings.delegated(colony, StrategicPolicy.Category.PLACEMENT)) { return "Native placement authority withheld"; }
        final BlockPos playerSite = DashboardSiteSettings.preferred(colony, build.building());
        if (playerSite != null && (!inside(region, playerSite) || build.anchor() != null && !sameColumn(build.anchor(), playerSite)))
        {
            return "The requested site conflicts with the player's selected plot";
        }
        if (build.anchor() != null && (build.count() != 1 || colony.getServerBuildingManager().getBuilding(build.anchor()) != null))
        {
            return "An exact placement needs one vacant anchor";
        }
        if (!AutopilotConfig.get(colony, AutopilotConfig.EXPANSION_ENABLED) || !ColonyPlanning.unlocked(colony, hut.block(), 1))
        {
            return "Expansion is off or the hut is locked by MineColonies research";
        }
        if (!build.styles().isEmpty() && build.styles().stream().noneMatch(style -> ColonyStylePolicy.availablePack(style) != null))
        {
            // Check live pack metadata on each review so installation/enabling can release this
            // hold without replacing the objective or substituting the Town Hall's default style.
            return "Requested schematic packs are unavailable or disabled: " + String.join(", ", build.styles());
        }
        return growth.prerequisitePlacementHold(colony, level, hut.block());
    }

    private String upgradeHold(final IColony colony, final IBuilding site, final Region region)
    {
        if (DashboardSiteSettings.protectedBuilding(colony, site.getID())) { return "The target building has player protection"; }
        final String nativeHold = upgrades.addonUpgradeHold(colony, site);
        return nativeHold == null ? UpgradeFootprints.addonRegionHold(colony, site, region) : nativeHold;
    }

    static boolean sameColumn(final BlockPos left, final BlockPos right)
    {
        return left.getX() == right.getX() && left.getZ() == right.getZ();
    }

    private static List<IBuilding> targets(final IColony colony, final Construction build, final Region region)
    {
        final var hut = RegisteredHuts.resolve(build.building().toString());
        return hut.accepted() ? colony.getServerBuildingManager().getBuildings().values().stream().limit(512)
          .filter(candidate -> candidate.getBuildingType().getBuildingBlock() == hut.block() && !candidate.isDeconstructed()
            && inside(region, candidate.getID()) && (build.anchor() == null || build.anchor().getX() == candidate.getID().getX()
              && build.anchor().getZ() == candidate.getID().getZ()) && (build.styles().isEmpty() || build.styles().contains(candidate.getStructurePack())))
          .sorted(Comparator.comparing(IBuilding::getID)).toList() : List.of();
    }

    private String resourceHold(final IColony colony, final Resource supply, final AddonOrders.Entry entry)
    {
        final var region = entry.request().region();
        return switch (supply.use())
        {
            case RESERVE, RESERVE_PARTIAL -> reservationHold(colony, supply, entry);
            case REQUEST -> supply.destination() == null && stock(colony, supply, region, entry.key()).state() == State.COMPLETED ? null
              : supply.destination() == null ? region == null ? economy.addonProduction(colony, supply, entry.key(), false)
                : "Waiting for verified stock inside the requested region"
              : economy.addonDeliveryHold(colony, outstanding(supply, entry), region, entry.key());
            case DELIVER -> economy.addonDeliveryHold(colony, outstanding(supply, entry), region, entry.key());
        };
    }

    private static Resource outstanding(final Resource supply, final AddonOrders.Entry entry)
    {
        return new Resource(supply.item(), remainingDelivery(entry, supply), supply.use(), supply.destination());
    }

    static int remainingDelivery(final AddonOrders.Entry entry, final Resource supply)
    {
        return supply.count() - deliveryProgress(entry);
    }

    static int deliveryProgress(final AddonOrders.Entry entry)
    {
        return entry.result().measurements().getOrDefault("delivered", 0L).intValue();
    }

    static int deliveryBatch(final AddonOrders.Entry entry)
    {
        final String identity = entry.nativeKey();
        if (!identity.startsWith("delivery|")) { return 0; }
        final int separator = identity.indexOf('|', 9);
        if (separator >= 0) { return Integer.parseInt(identity.substring(separator + 1)); }
        return ((Resource) unwrap(entry.request().objective())).count();
    }

    static String deliveryToken(final AddonOrders.Entry entry)
    {
        final String identity = entry.nativeKey();
        final int separator = identity.indexOf('|', 9);
        return separator < 0 ? identity.substring(9) : identity.substring(9, separator);
    }

    private String reservationHold(final IColony colony, final Resource supply, final AddonOrders.Entry entry)
    {
        final var current = entry.reservation();
        final var stock = stock(colony, supply, entry.request().region(), entry.key());
        final int available = stock.measurements().getOrDefault("available", -1L).intValue();
        if (available < 0) { return stock.detail(); }
        if (current.remaining(supply.count()) == 0) { return "Reservation target already held"; }
        if (current.allocate(supply.count(), available, supply.use() == ResourceUse.RESERVE_PARTIAL, Long.MAX_VALUE).amount() > current.amount())
        {
            return null;
        }
        return stock.detail();
    }

    private void allocateReservation(final IColony colony, final Resource supply, final AddonOrders.Entry entry, final long now)
    {
        final var view = stock(colony, supply, entry.request().region(), entry.key());
        final int available = view.measurements().getOrDefault("available", -1L).intValue();
        final var next = entry.reservation().allocate(supply.count(), available, supply.use() == ResourceUse.RESERVE_PARTIAL, now + RESERVATION_TICKS);
        if (next.amount() > entry.reservation().amount())
        {
            if (next.remaining(supply.count()) == 0) { StrategicGovernor.consumeAddonApproval(colony, action(entry)); }
            storeReservation(colony, entry, State.STARTED, reservationDetail(supply, next), next, now + RETRY);
        }
    }

    private static String reservationDetail(final Resource supply, final AddonReservation reservation)
    {
        return reservation.amount() + " " + supply.item() + " reserved · " + reservation.remaining(supply.count()) + " still requested"
          + (reservation.released() == 0 ? "" : " · " + reservation.released() + " released");
    }

    private AddonOrders.Entry storeReservation(final IColony colony, final AddonOrders.Entry entry, final State state,
      final String detail, final AddonReservation reservation, final long retry)
    {
        final var next = entry.reserve(state, detail, reservation, colony.getWorld().getGameTime(), retry);
        store(colony).put(next);
        if (entry.result().state() != state)
        {
            final EventType event = switch (state)
            {
                case STARTED -> EventType.STARTED;
                case CANCELLED -> EventType.CANCELLED;
                case BLOCKED -> EventType.RESOURCE_SHORTAGE;
                default -> EventType.RESUMED;
            };
            emit(colony, entry.key(), event, next.result());
        }
        return next;
    }

    private void dispatch(final IColony colony, final AddonOrders.Entry entry, final StrategicAction action)
    {
        final var request = entry.request();
        final long now = colony.getWorld().getGameTime();
        final long retry = now + RETRY;
        switch (unwrap(request.objective()))
        {
            case Construction build -> dispatchConstruction(colony, entry, action, build, retry);
            case Resource supply -> {
                if (reserves(supply))
                {
                    allocateReservation(colony, supply, entry, now);
                }
                else if (supply.use() == ResourceUse.REQUEST && supply.destination() == null
                      && stock(colony, supply, request.region(), entry.key()).state() == State.COMPLETED)
                {
                    economy.cancelAddonProduction(colony, entry.key());
                    changed(colony, entry, State.COMPLETED, "Verified stock available", "", 0);
                }
                else if (supply.use() == ResourceUse.REQUEST && supply.destination() == null && request.region() == null)
                {
                    final String detail = economy.addonProduction(colony, supply, entry.key(), true);
                    changed(colony, entry, State.BLOCKED, detail == null ? "Verifying Warehouse stock" : detail, "production", retry);
                }
                else
                {
                    final var batch = economy.addonDelivery(colony, outstanding(supply, entry), request.region(), entry.key());
                    final int delivered = deliveryProgress(entry);
                    final String detail = batch == null ? "Stock or destination changed" : "Filed native batch of " + batch.count();
                    saveDelivery(colony, entry, batch == null ? State.BLOCKED : State.STARTED, detail,
                      batch == null ? "" : "delivery|" + batch.token() + "|" + batch.count(), delivered, retry);
                }
            }
            case Workforce staff -> {
                final var result = workforce.addonWorkforce(colony, staff, request.region(), true);
                changed(colony, entry, result.state() == State.COMPLETED ? State.COMPLETED : State.BLOCKED, result.detail(), "", retry);
            }
            case Research study -> {
                final var result = research.addonResearch(colony, study, entry.key(), true);
                changed(colony, entry, result.state(), result.detail(), switch (result.state()) {
                    case STARTED -> "research";
                    case BLOCKED -> "research-supply";
                    default -> "";
                }, retry);
            }
            case Infrastructure works -> asynchronous(colony, entry, (allowed, completed) ->
              publicWorks.addonInfrastructure(colony, works, request.region(), allowed, completed));
            case AdapterWork ignored -> {
                final String identity = AddonAdapters.start(colony, entry);
                changed(colony, entry, identity == null ? State.BLOCKED : State.STARTED,
                  identity == null ? "Adapter endpoints changed before dispatch" : "Authorized adapter work with tracked inputs and output", identity == null ? "" : identity, retry);
            }
            case Strategic ignored -> { }
        }
    }

    private void dispatchConstruction(final IColony colony, final AddonOrders.Entry entry, final StrategicAction action,
      final Construction build, final long retry)
    {
        final var hut = RegisteredHuts.resolve(build.building().toString());
        final var region = entry.request().region();
        final var existing = targets(colony, build, region);
        if (existing.stream().filter(candidate -> candidate.getBuildingLevel() >= build.level()).count() >= build.count())
        {
            changed(colony, entry, State.COMPLETED, "Requested buildings and levels already present", "", 0);
        }
        else if (existing.size() >= build.count())
        {
            final var site = existing.stream().filter(candidate -> candidate.getBuildingLevel() < build.level() && upgradeHold(colony, candidate, region) == null)
              .findFirst().orElse(null);
            if (site != null && upgrades.addonUpgrade(colony, site, action))
            {
                final var order = colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class).stream()
                  .filter(work -> work.getLocation().equals(site.getID())).findFirst().orElse(null);
                if (order != null)
                {
                    changed(colony, entry, State.STARTED, "Native Builder order filed", "build|" + order.getID() + "|" + site.getID().asLong() + "|" + order.getTargetLevel(), retry);
                }
            }
        }
        else if (hut.accepted())
        {
            asynchronous(colony, entry, (valid, finished) -> growth.addonPlacement(colony, hut.block(), build, region, action, valid, finished));
        }
    }

    private interface AsyncWork
    {
        void start(java.util.function.BooleanSupplier allowed, java.util.function.Consumer<String> completed);
    }

    private void asynchronous(final IColony colony, final AddonOrders.Entry entry, final AsyncWork work)
    {
        final long retry = colony.getWorld().getGameTime() + RETRY;
        changed(colony, entry, State.BLOCKED, "Validating native schematic and site", "", retry);
        work.start(() -> {
            final var live = current(colony, entry.key());
            return live != null && !AddonOrders.terminal(live.result().state()) && live.retryAt() == retry
              && resolve(entry.request().colony()) == colony && StrategicGovernor.permits(colony, action(entry))
              && admission(colony, entry.key().owner(), entry.request()) == null
              && entry.request().requirements().stream().allMatch(rule -> satisfies(colony, entry.key().owner(), entry.request().region(), rule));
        }, nativeKey -> {
            final var live = current(colony, entry.key());
            if (live != null && !AddonOrders.terminal(live.result().state()) && live.retryAt() == retry)
            {
                changed(colony, live, nativeKey == null ? State.BLOCKED : State.STARTED,
                  nativeKey == null ? SITE_OR_SCHEMATIC_UNAVAILABLE : "Handed off to MineColonies",
                  nativeKey == null ? "" : nativeKey, retry);
            }
        });
    }

    private static AddonOrders.Entry current(final IColony colony, final AddonOrders.Key key)
    {
        final var data = store(colony);
        return data == null ? null : data.get(colony.getID(), key);
    }

    static void nativeDeliveryCompleted(final IBuilding building, final IRequest<?> nativeRequest)
    {
        final var runtime = active;
        if (runtime == null || runtime.server == null || !runtime.server.isSameThread() || nativeRequest.getState() != RequestState.COMPLETED
              || !(nativeRequest.getRequest() instanceof StackList stack)
              || !(nativeRequest.getId().getIdentifier() instanceof java.util.UUID nativeId)) { return; }
        final var id = AddonDeliveryRoute.requestId(stack);
        if (id == null) { return; }
        final var colony = building.getColony();
        final var entry = current(colony, new AddonOrders.Key(id.getNamespace(), id));
        if (entry != null && (entry.result().state() == State.STARTED || entry.result().state() == State.SUSPENDED)
              && entry.nativeKey().startsWith("delivery|") && deliveryToken(entry).equals(nativeId.toString())
              && unwrap(entry.request().objective()) instanceof Resource supply && building.getID().equals(supply.destination())
              && stack.getStacks().size() == 1 && supply.item().equals(BuiltInRegistries.ITEM.getKey(stack.getStacks().getFirst().getItem()))
              && deliveryBatch(entry) == stack.getCount())
        {
            runtime.receivedBatch(colony, entry, supply);
        }
    }

    private AddonOrders.Entry receivedBatch(final IColony colony, final AddonOrders.Entry entry, final Resource supply)
    {
        final int delivered = deliveryProgress(entry) + deliveryBatch(entry);
        if (delivered > supply.count())
        {
            return saveDelivery(colony, entry, State.FAILED, "Native batch exceeded its saved quantity", "", deliveryProgress(entry), 0);
        }
        final boolean done = delivered == supply.count();
        if (done) { StrategicGovernor.consumeAddonApproval(colony, action(entry)); }
        final var state = done ? State.COMPLETED : entry.result().state() == State.SUSPENDED ? State.SUSPENDED : State.ACCEPTED;
        return saveDelivery(colony, entry, state,
          done ? "MineColonies completed the delivery" : "Native batch delivered. Awaiting the next batch", "", delivered,
          done ? 0 : colony.getWorld().getGameTime() + RETRY);
    }

    private AddonOrders.Entry saveDelivery(final IColony colony, final AddonOrders.Entry entry, final State state, final String detail,
      final String nativeKey, final int delivered, final long retry)
    {
        final int requested = ((Resource) unwrap(entry.request().objective())).count();
        final var next = entry.delivery(state, detail + " · " + delivered + "/" + requested + " delivered", nativeKey, delivered, colony.getWorld().getGameTime(), retry);
        store(colony).put(next);
        if (entry.result().state() != state)
        {
            final var event = switch (state)
            {
                case STARTED -> EventType.STARTED;
                case COMPLETED -> EventType.RESOURCE_DELIVERED;
                case FAILED -> EventType.FAILED;
                case BLOCKED -> EventType.RESOURCE_SHORTAGE;
                default -> EventType.RESUMED;
            };
            emit(colony, entry.key(), event, next.result());
        }
        return next;
    }

    private AddonOrders.Entry observe(final IColony colony, final AddonOrders.Entry entry)
    {
        final var target = unwrap(entry.request().objective());
        final long now = colony.getWorld().getGameTime();
        if (entry.result().state() == State.SUSPENDED)
        {
            if (reserves(target) && entry.reservation().expiresAt() > 0)
            {
                final var held = entry.reservation();
                if (now >= held.expiresAt())
                {
                    return storeReservation(colony, entry, State.CANCELLED, "Reservation expired while suspended", held.expire(), 0);
                }
                // Released stock may have moved to another project while the owner lacked permission.
                return storeReservation(colony, entry, State.ACCEPTED, "Permissions restored. Waiting to revalidate stock",
                  new AddonReservation(0, held.released(), held.expiresAt()), now);
            }
            return changed(colony, entry, entry.nativeKey().isEmpty() ? State.ACCEPTED : State.STARTED, "Addon and permissions restored", entry.nativeKey(), entry.retryAt());
        }
        if (reserves(target) && entry.reservation().expiresAt() > 0 && now >= entry.reservation().expiresAt())
        {
            return storeReservation(colony, entry, State.CANCELLED, "Reservation expired and released", entry.reservation().expire(), 0);
        }
        if (entry.result().state() != State.STARTED) { return entry; }
        if (target instanceof Construction build && targets(colony, build, entry.request().region()).stream()
              .filter(site -> site.getBuildingLevel() >= build.level()).count() >= build.count())
        {
            return changed(colony, entry, State.COMPLETED, "Native construction target verified", "", 0);
        }
        if (reservation(entry)) { return entry; }
        if (target instanceof AdapterWork)
        {
            final Result result = AddonAdapters.observe(colony, entry);
            if (entry.result().equals(result)) { return entry; }
            final var next = new AddonOrders.Entry(entry.key(), entry.request(), result, AddonOrders.terminal(result.state()) ? "" : entry.nativeKey(),
              now, AddonOrders.terminal(result.state()) ? 0 : entry.retryAt(), entry.reservation());
            store(colony).put(next);
            if (AddonOrders.terminal(result.state()))
            {
                emit(colony, entry.key(), result.state() == State.COMPLETED ? EventType.RESOURCE_DELIVERED : EventType.FAILED, result);
                AddonAdapters.release(colony, entry);
            }
            return next;
        }
        if (target instanceof Research study)
        {
            final var nativeStudy = colony.getResearchManager().getResearchTree().getResearch(study.branch(), study.study());
            if (nativeStudy == null && now >= entry.retryAt())
            {
                return changed(colony, entry, State.FAILED, "The native study was removed before completion", "", 0);
            }
            return nativeStudy != null && nativeStudy.getState() == ResearchState.FINISHED
              ? changed(colony, entry, State.COMPLETED, "MineColonies completed the study", "", 0) : entry;
        }
        if (target instanceof Resource supply && entry.nativeKey().startsWith("delivery|"))
        {
            final String token = deliveryToken(entry);
            final State state = economy.addonDeliveryState(colony, token, entry.key());
            if (state == State.COMPLETED) { return receivedBatch(colony, entry, supply); }
            if (state == State.FAILED)
            {
                return saveDelivery(colony, entry, state, "The native request was cancelled or could no longer be verified", "", deliveryProgress(entry), 0);
            }
            final String hold = economy.addonDeliveryHoldWhileActive(colony, token, entry.key());
            if (hold != null)
            {
                economy.cancelAddonDelivery(colony, token, entry.key());
                return saveDelivery(colony, entry, State.BLOCKED, hold, "", deliveryProgress(entry), now + RETRY);
            }
            return entry;
        }
        if (target instanceof Infrastructure works)
        {
            if (now >= entry.retryAt())
            {
                final String failure = publicWorks.addonInfrastructureFailure(colony, works, entry.nativeKey());
                if (failure != null) { return changed(colony, entry, State.FAILED, failure, entry.nativeKey(), 0); }
            }
            if (publicWorks.addonInfrastructureComplete(colony, works))
            {
                return changed(colony, entry, State.COMPLETED, "Native infrastructure order finished", entry.nativeKey(), 0);
            }
        }
        if (now >= entry.retryAt() && target instanceof Construction && entry.nativeKey().startsWith("build|"))
        {
            final String[] parts = entry.nativeKey().split("\\|");
            final var site = BlockPos.of(Long.parseLong(parts[2]));
            final var level = (ServerLevel) colony.getWorld();
            if (level.isLoaded(site) && colony.getWorkManager().getWorkOrder(Integer.parseInt(parts[1])) == null)
            {
                final var building = colony.getServerBuildingManager().getBuilding(site);
                if (building == null) { return changed(colony, entry, State.FAILED, "The native construction site disappeared", "", 0); }
                final int rung = Integer.parseInt(parts[3]);
                if (building.getBuildingLevel() >= rung)
                {
                    return changed(colony, entry, State.ACCEPTED, "Native step ended. Reviewing the remaining target", "", 0);
                }
                if (Integer.parseInt(parts[1]) >= 0)
                {
                    return changed(colony, entry, State.FAILED, "The original native order ended without reaching its level", "", 0);
                }
            }
        }
        return entry;
    }

    private void cancelDelivery(final IColony colony, final AddonOrders.Entry entry)
    {
        if (entry.nativeKey().startsWith("delivery|")) { economy.cancelAddonDelivery(colony, deliveryToken(entry), entry.key()); }
        if (entry.nativeKey().equals("research-supply")) { ResearchSupplyRequests.cancelAddon(colony, entry.key()); }
        if (entry.nativeKey().equals("production")) { economy.cancelAddonProduction(colony, entry.key()); }
        if (entry.nativeKey().equals("adapter")) { AddonAdapters.release(colony, entry); }
    }

    private AddonOrders.Entry change(final IColony colony, final AddonOrders data, final AddonOrders.Entry entry, final State state,
      final String reason, final String nativeKey, final long retry)
    {
        if (entry.result().state() == state && entry.result().detail().equals(reason) && entry.nativeKey().equals(nativeKey) && entry.retryAt() == retry) { return entry; }
        final var next = entry.update(state, reason, nativeKey, colony.getWorld().getGameTime(), retry);
        data.put(next);
        if (entry.result().state() != state)
        {
            final EventType type = switch (state)
            {
                case STARTED -> EventType.STARTED;
                case BLOCKED -> unwrap(entry.request().objective()) instanceof Resource ? EventType.RESOURCE_SHORTAGE : EventType.BLOCKED;
                case SUSPENDED -> EventType.SUSPENDED;
                case ACCEPTED -> EventType.RESUMED;
                case COMPLETED -> completion(entry.request().objective());
                case FAILED -> EventType.FAILED;
                case REJECTED -> EventType.REJECTED;
                case CANCELLED -> EventType.CANCELLED;
                default -> null;
            };
            if (type != null) { emit(colony, entry.key(), type, next.result()); }
        }
        return next;
    }

    private AddonOrders.Entry changed(final IColony colony, final AddonOrders.Entry entry, final State state,
      final String reason, final String nativeKey, final long retry)
    {
        if (state == State.STARTED || state == State.COMPLETED)
        {
            StrategicGovernor.consumeAddonApproval(colony, action(entry));
        }
        return change(colony, store(colony), entry, state, reason, nativeKey, retry);
    }

    private void emit(final IColony colony, final AddonOrders.Key key, final EventType kind, final Result value)
    {
        final var targetServer = server;
        if (targetServer != null)
        {
            final var event = new Event(kind, ref(colony), key.id(), value, colony.getWorld().getGameTime());
            final var entry = current(colony, key);
            final var capability = entry == null ? Capability.STRATEGY : entry.request().objective().capability();
            targetServer.tell(new TickTask(targetServer.getTickCount(), () -> AddonRegistry.publish(targetServer, key.owner(), event, capability)));
        }
    }

    private static EventType completion(final Objective objective)
    {
        return switch (unwrap(objective))
        {
            case Construction build -> build.level() > 1 ? EventType.UPGRADE_COMPLETED : EventType.CONSTRUCTION_COMPLETED;
            case Infrastructure ignored -> EventType.CONSTRUCTION_COMPLETED;
            case Research ignored -> EventType.RESEARCH_COMPLETED;
            case Resource ignored -> EventType.RESOURCE_DELIVERED;
            case AdapterWork ignored -> EventType.RESOURCE_DELIVERED;
            case Workforce ignored -> EventType.WORKFORCE_SATISFIED;
            case Strategic ignored -> EventType.FAILED;
        };
    }

    private static boolean reservation(final AddonOrders.Entry entry)
    {
        return entry.result().state() == State.STARTED && reserves(unwrap(entry.request().objective()));
    }

    private static boolean reserves(final Objective target)
    {
        return target instanceof Resource supply && (supply.use() == ResourceUse.RESERVE || supply.use() == ResourceUse.RESERVE_PARTIAL);
    }

    static void reserve(final IColony colony, final Map<com.minecolonies.api.crafting.ItemStorage, Integer> stock, final AddonOrders.Key ignore)
    {
        final var data = store(colony);
        if (data == null) { return; }
        final long now = colony.getWorld().getGameTime();
        for (final var entry : data.entries(colony.getID()))
        {
            if (reservation(entry) && now < entry.reservation().expiresAt() && entry.reservation().amount() > 0 && !entry.key().equals(ignore)
                  && admission(colony, entry.key().owner(), entry.request()) == null && unwrap(entry.request().objective()) instanceof Resource supply)
            {
                BuiltInRegistries.ITEM.getOptional(supply.item()).ifPresent(item ->
                  ConstructionStock.reserve(stock, Map.of(ColonyEconomy.key(new ItemStack(item)), entry.reservation().amount())));
            }
        }
    }

    static void forget(final IColony colony)
    {
        AddonAdapters.forget(colony);
        final var data = store(colony);
        if (data != null) { data.forget(colony.getID()); }
    }

    private static StrategicAction action(final AddonOrders.Entry entry)
    {
        final var category = switch (unwrap(entry.request().objective()))
        {
            case Construction build -> build.level() > 1 ? StrategicPolicy.Category.UPGRADES : StrategicPolicy.Category.PLACEMENT;
            case Infrastructure ignored -> StrategicPolicy.Category.ROADS;
            case Workforce ignored -> StrategicPolicy.Category.EMPLOYMENT;
            case Research ignored -> StrategicPolicy.Category.RESEARCH;
            case Resource ignored -> StrategicPolicy.Category.SPENDING;
            case AdapterWork ignored -> StrategicPolicy.Category.SPENDING;
            case Strategic ignored -> throw new IllegalArgumentException("Nested strategic objective");
        };
        return new StrategicAction(category, "addon|" + entry.key().owner() + "|" + entry.key().id());
    }

    static Objective unwrap(final Objective objective)
    {
        return objective instanceof Strategic strategic ? strategic.action() : objective;
    }

    private static BlockPos position(final Objective target)
    {
        return switch (target)
        {
            case Construction build -> build.anchor();
            case Infrastructure works -> works.anchor();
            case Workforce worker -> worker.workplace();
            case Resource supply -> supply.destination();
            default -> null;
        };
    }
}
