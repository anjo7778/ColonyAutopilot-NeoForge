// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.backwards.colonyautopilot.api.internal.AddonRegistry;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Read-only military consumer. No assignments, rank table, tactical orders or copied roster live here. */
public final class ProviderMilitary
{
    private ProviderMilitary() {}

    static String selected(final IColony colony)
    {
        final var saved = AddonRuntime.store(colony);
        return saved == null ? null : saved.militaryOwner(colony.getID());
    }

    /** A temporarily missing selected authority remains authoritative; never silently reclaim its citizens. */
    public static boolean authoritative(final IColony colony) { return unreadableAuthority(colony) || selected(colony) != null; }

    private static boolean unreadableAuthority(final IColony colony)
    {
        final var saved = AddonRuntime.store(colony);
        return saved != null && !saved.militaryAuthorityReadable();
    }

    public static Optional<MilitaryApi.Snapshot> snapshot(final IColony colony)
    {
        final String owner = selected(colony);
        if (owner == null || !(colony.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread())
        {
            return Optional.empty();
        }
        final long now = level.getGameTime();
        return AddonRegistry.military(level.getServer(), owner, AddonRuntime.ref(colony))
          .filter(view -> view.observedAtTick() <= now && now - view.observedAtTick() <= 40);
    }

    /** Identity-preserving absence is census evidence, never ready workforce or a free home slot. */
    public static boolean retainedAbsence(final ICitizenData citizen)
    {
        if (citizen == null || citizen.getColony() == null) { return false; }
        return snapshot(citizen.getColony()).filter(MilitaryApi.Snapshot::complete).stream()
          .flatMap(view -> view.personnel().stream()).anyMatch(person -> person.citizen() == citizen.getId()
            && person.identity().equals(citizen.getUUID()) && person.retainedAbsence());
    }

    /** Call immediately before mutation; callback results are deliberately not cached. */
    public static String changeHold(final ICitizenData citizen, final MilitaryApi.CitizenOperation operation,
      final ResourceLocation targetJob, final BlockPos target)
    {
        if (citizen == null || citizen.getColony() == null) { return "Native citizen identity is unavailable"; }
        final IColony colony = citizen.getColony();
        if (unreadableAuthority(colony))
        {
            return "The saved military authority uses an unsupported format; automatic citizen changes are held";
        }
        final String owner = selected(colony);
        if (owner == null) { return null; }
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread()
          || snapshot(colony).filter(MilitaryApi.Snapshot::complete).isEmpty())
        {
            return "Military authority " + owner + " has not verified current assignments";
        }
        final var query = new MilitaryApi.CitizenQuery(citizen.getId(), citizen.getUUID(), operation, targetJob, target);
        final var result = AddonRegistry.citizenChange(level.getServer(), owner, AddonRuntime.ref(colony), query);
        return result.allowed() ? null : result.detail();
    }

    public static Optional<MilitaryApi.EquipmentStandard> equipmentStandard(final ICitizenData citizen)
    {
        if (citizen == null || citizen.getColony() == null || !(citizen.getColony().getWorld() instanceof ServerLevel level))
        {
            return Optional.empty();
        }
        final String owner = selected(citizen.getColony());
        return owner == null ? Optional.empty() : AddonRegistry.equipmentStandard(level.getServer(), owner, AddonRuntime.ref(citizen.getColony()),
          new MilitaryApi.CitizenQuery(citizen.getId(), citizen.getUUID(), MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, null));
    }

    static void changed(final IColony colony)
    {
        if (colony.getWorld() instanceof ServerLevel level) { AddonRegistry.invalidateMilitary(level.getServer(), AddonRuntime.ref(colony)); }
        ColonyDashboard.invalidate(colony);
    }

    static List<String> statusLines(final IColony colony, final int limit)
    {
        if (limit <= 0) { return List.of(); }
        if (unreadableAuthority(colony))
        {
            return List.of("Military · saved authority format unavailable · automatic citizen changes are held");
        }
        final String owner = selected(colony);
        if (owner == null) { return List.of("Military · native MineColonies defence; no addon authority selected"); }
        final var observed = snapshot(colony);
        if (observed.isEmpty())
        {
            return List.of("Military · " + owner + " unavailable · assigned citizens and their homes remain protected");
        }
        final var view = observed.get();
        final var lines = new ArrayList<String>();
        lines.add("Defence · " + view.availableDefenders() + " available · " + view.recallableDefenders() + " recallable · "
          + view.fixedCrews() + " fixed crew · " + view.committed() + " committed · home gap " + view.defenceGap()
          + (view.complete() ? "" : " · incomplete observation"));
        if (lines.size() < limit && view.committedSquads() > 0)
        {
            lines.add("Committed squads · " + view.committedSquads() + " · explicit player deployments remain in force");
        }
        if (lines.size() < limit && !view.stations().isEmpty())
        {
            final long ready = view.stations().stream().filter(station -> station.readiness() == MilitaryApi.Readiness.READY).count();
            lines.add("Ballistas · " + ready + "/" + view.stations().size() + " ready");
        }
        for (final var station : view.stations())
        {
            if (lines.size() >= limit) { break; }
            if (station.readiness() != MilitaryApi.Readiness.READY)
            {
                lines.add(station.id() + " · " + station.readiness().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ') + " · " + station.detail());
            }
        }
        for (final var shortage : view.shortages())
        {
            if (lines.size() >= limit) { break; }
            lines.add("Military support · " + shortage.kind().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ') + " · " + shortage.detail()
              + (shortage.requestId() == null ? "" : " · " + shortage.requestId()));
        }
        return List.copyOf(lines);
    }
}
