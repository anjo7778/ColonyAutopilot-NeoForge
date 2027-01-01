// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenDiedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenJobChangedModEvent;
import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

final class CooperationDirector
{
    private final ColonyRota rota = new ColonyRota();
    private final Map<ColonyId, Long> next = new HashMap<>();
    private final Map<ColonyId, Long> nextOptionalReview = new HashMap<>();
    private final NativeFarmTeams farms = new NativeFarmTeams();
    private final NativeProfessionTeams professions = new NativeProfessionTeams();
    private final NativeQuarryTeams quarries = new NativeQuarryTeams();
    private final NativeConstructionTeams construction = new NativeConstructionTeams();
    private final PublicWorks publicWorks;
    private final List<Consumer<IColony>> reviews;
    private int ticks;

    CooperationDirector(final PublicWorks publicWorks)
    {
        this.publicWorks = publicWorks;
        reviews = List.of(construction::review, SharedSchematicBuilders::review, farms::review, professions::review,
          quarries::review, NativeMineTeams::review, NativeForestryTeams::review, NativeHusbandryTeams::review,
          NativeStableTeams::review, publicWorks::review);
    }

    void subscribeToMineColonies()
    {
        construction.subscribeToMineColonies();
        publicWorks.subscribeToMineColonies();
        final var events = IMinecoloniesAPI.getInstance().getEventBus();
        events.subscribe(CitizenDiedModEvent.class, event -> workerChanged(event.getColony(), event.getCitizen()));
        events.subscribe(CitizenJobChangedModEvent.class, event -> workerChanged(event.getColony(), event.getCitizen()));
        events.subscribe(ColonyDeletedModEvent.class, event -> {
            final IColony colony = event.getColony();
            if (colony != null && colony.getWorld() instanceof ServerLevel level)
            {
                final var saved = CooperativeTasks.find(level);
                if (saved != null)
                {
                    saved.remove(colony.getID());
                }
                next.remove(ColonyAutopilot.colonyKey(colony));
                nextOptionalReview.remove(ColonyAutopilot.colonyKey(colony));
            }
        });
    }

    private static void workerChanged(final IColony colony, final Object person)
    {
        if (enabled(colony) && colony.getWorld() instanceof ServerLevel level && person instanceof ICitizenData citizen)
        {
            final var saved = CooperativeTasks.find(level);
            if (saved != null)
            {
                saved.ledger(colony.getID()).releaseWorker(citizen.getUUID());
            }
        }
    }

    @SubscribeEvent
    public void start(final ServerStartedEvent event)
    {
        ticks = 0;
        next.clear();
        nextOptionalReview.clear();
        farms.clear();
        professions.clear();
        quarries.clear();
        NativeMineTeams.clear();
        construction.clear();
        SharedSchematicBuilders.clear();
        NativeForestryTeams.clear();
        NativeHusbandryTeams.clear();
        NativeStableTeams.clear();
        publicWorks.clear();
    }

    @SubscribeEvent
    public void tick(final ServerTickEvent.Post event)
    {
        if (!AutopilotConfig.masterOn())
        {
            return;
        }
        if (++ticks >= 40)
        {
            ticks = 0;
            final var live = rota.fill(event.getServer());
            next.keySet().retainAll(live);
            nextOptionalReview.keySet().retainAll(live);
            farms.retain(live);
            professions.retain(live);
            quarries.retain(live);
            NativeMineTeams.retain(live);
            construction.retain(live);
            SharedSchematicBuilders.retain(live);
            NativeForestryTeams.retain(live);
            NativeHusbandryTeams.retain(live);
            NativeStableTeams.retain(live);
            publicWorks.retain(live);
        }
        final IColony colony = rota.next(event.getServer());
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()) || !enabled(colony))
        {
            return;
        }
        final var id = ColonyAutopilot.colonyKey(colony);
        final long now = level.getGameTime();
        if (now < next.getOrDefault(id, 0L))
        {
            return;
        }
        final int normalInterval = AutopilotConfig.get(colony, AutopilotConfig.COOP_REVIEW_TICKS);
        next.put(id, now + normalInterval);
        final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
        ledger.expire(now);
        ledger.tasks().stream().filter(task -> task.state() != CooperativeTasks.State.ACTIVE
          && NativeMetalSmelteryTeams.isCredit(task.id()) && !NativeMetalSmelteryTeams.retainsCredit(colony, task.id()))
          .forEach(task -> ledger.forget(task.id()));
        final var active = ledger.active();
        if (!active.isEmpty())
        {
            final Map<UUID, ICitizenData> residents = new HashMap<>();
            for (final var citizen : colony.getCitizenManager().getCitizens())
            {
                residents.put(citizen.getUUID(), citizen);
            }
            for (final var task : active)
            {
                final var citizen = residents.get(task.worker());
                if (citizen == null || citizen.getJob() == null || citizen.isPaused()
                      || citizen.getEntity().filter(entity -> entity.isAlive()).isEmpty()
                      || citizen.getCitizenDiseaseHandler() != null && citizen.getCitizenDiseaseHandler().isSick())
                {
                    ledger.release(task.id(), task.worker());
                }
            }
        }
        final boolean paced = TickBudget.optionalPercent() < 100;
        if (!canSchedule(colony, level) || !TickBudget.optional() || paced && now < nextOptionalReview.getOrDefault(id, 0L))
        {
            return;
        }
        if (paced)
        {
            nextOptionalReview.put(id, now + TickBudget.optionalInterval(normalInterval));
        }
        // Mandatory cleanup above runs on its normal cadence. Optional capability discovery waits under pressure.
        for (final var review : reviews)
        {
            try (var trace = ColonyJobTrace.begin("cooperative work"))
            {
                review.accept(colony);
            }
            catch (final RuntimeException failure)
            {
                ColonyAutopilot.LOGGER.warn("[{}] A cooperation review stopped for this pass", colony.getName(), failure);
            }
            if (!TickBudget.has())
            {
                break;
            }
        }
    }

    static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.live(colony, AutopilotConfig.COOP_ENABLED);
    }

    static boolean canSchedule(final IColony colony, final ServerLevel level)
    {
        return TickBudget.has() && level.getServer().getAverageTickTimeNanos()
          <= AutopilotConfig.get(colony, AutopilotConfig.COOP_SERVER_MS_LIMIT) * 1_000_000L;
    }

    List<String> status(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return List.of();
        }
        if (!enabled(colony))
        {
            return publicWorks.status(colony);
        }
        final List<String> report = new ArrayList<>();
        final var saved = CooperativeTasks.find(level);
        if (saved != null)
        {
            final var ledger = saved.ledger(colony.getID());
            final var tasks = ledger.tasks();
            report.add("Cooperation · " + ledger.active().size() + " active, "
              + tasks.stream().filter(task -> task.state() == CooperativeTasks.State.QUEUED).count() + " queued");
        }
        if (!canSchedule(colony, level))
        {
            report.add("Cooperation · optional planning paused for the server work budget");
        }
        report.addAll(farms.status(colony));
        report.addAll(construction.status(colony));
        report.addAll(SharedSchematicBuilders.status(colony));
        report.addAll(professions.status(colony));
        report.addAll(quarries.status(colony));
        report.addAll(NativeMineTeams.status(colony));
        if (MetalSmelteryTeamStaffing.enabled(colony))
        {
            colony.getServerBuildingManager().getBuildings().values().stream().limit(320)
              .filter(BuildingSmeltery.class::isInstance).map(BuildingSmeltery.class::cast).map(NativeMetalSmelteryTeams::supplyStatus)
              .filter(java.util.Objects::nonNull).limit(3).forEach(report::add);
        }
        report.addAll(NativeForestryTeams.status(colony));
        report.addAll(NativeHusbandryTeams.status(colony));
        report.addAll(NativeStableTeams.status(colony));
        report.addAll(NativeApiaryTeams.status(colony));
        report.addAll(publicWorks.status(colony));
        return List.copyOf(report);
    }
}
