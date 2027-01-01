// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi.Capability;
import com.backwards.colonyautopilot.api.AddonApi.CapacityQuery;
import com.backwards.colonyautopilot.api.AddonApi.ProgressionDecision;
import com.backwards.colonyautopilot.api.AddonApi.ProgressionKind;
import com.backwards.colonyautopilot.api.AddonApi.ProgressionQuery;
import com.backwards.colonyautopilot.api.internal.AddonRegistry;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;

import java.util.OptionalInt;

/** One colony-selected rule may replace the automatic construction research check. */
public final class ProviderProgression
{
    private static final ThreadLocal<IBuilding> NATIVE_REQUEST_OVERRIDE = new ThreadLocal<>();

    private ProviderProgression() {}

    static String selected(final IColony colony)
    {
        final var data = AddonRuntime.store(colony);
        return data == null ? null : data.progressionOwner(colony.getID());
    }

    static String status(final IColony colony)
    {
        final String provider = selected(colony);
        if (provider == null) { return "Progression · native MineColonies rules"; }
        if (!AddonRegistry.hasCapability(provider, Capability.PROGRESSION))
        {
            return "Progression · " + provider + " unavailable or incompatible · native rules apply";
        }
        if (!AddonRuntime.granted(colony, provider, Capability.PROGRESSION))
        {
            return "Progression · " + provider + " lacks this colony's grant · native rules apply";
        }
        if (colony.getWorld() instanceof ServerLevel level && AddonRegistry.progressionCoolingDown(level.getServer(), provider))
        {
            return "Progression · " + provider + " callback unavailable · native rules apply while it recovers";
        }
        return "Progression · " + provider + " selected · undeclared gates use native rules";
    }

    static ProgressionDecision building(final IColony colony, final Block hut, final int target)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread() || target < 1 || target > 99)
        {
            return ProgressionDecision.NATIVE;
        }
        final String provider = selected(colony);
        return provider == null || !level.isLoaded(colony.getCenter()) ? ProgressionDecision.NATIVE
          : AddonRegistry.progression(level.getServer(), provider, AddonRuntime.ref(colony),
            new ProgressionQuery(ProgressionKind.BUILDING_LEVEL, ColonyPlanning.id(hut), target));
    }

    static String buildingHold(final IColony colony, final Block hut, final int target)
    {
        return building(colony, hut, target) == ProgressionDecision.DENY
          ? "the selected progression provider " + selected(colony) + " holds " + hut.getName().getString() + " level " + target : null;
    }

    static int staffLimit(final IBuilding building, final WorkerBuildingModule worker, final int nativeLimit)
    {
        return staffLimitAtLevel(building, worker, nativeLimit, building.getBuildingLevel());
    }

    /** A planning query must describe its proposed level without changing the native building. */
    static int staffLimitAtLevel(final IBuilding building, final WorkerBuildingModule worker, final int nativeLimit, final int targetLevel)
    {
        final IColony colony = building.getColony();
        if (targetLevel < 1 || targetLevel > 99) { return 1; }
        if (nativeLimit <= 1 || nativeLimit > com.backwards.colonyautopilot.api.AddonApi.MAX_WORKERS
              || !(colony.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread())
        {
            return nativeLimit;
        }
        final String provider = selected(colony);
        if (provider == null || !level.isLoaded(colony.getCenter())) { return nativeLimit; }
        final CapacityQuery query = new CapacityQuery(ColonyPlanning.id(building.getBuildingType().getBuildingBlock()),
          worker.getJobEntry().getKey(), targetLevel, nativeLimit);
        return effectiveStaffLimit(nativeLimit, AddonRegistry.workerCapacity(level.getServer(), provider, AddonRuntime.ref(colony), query));
    }

    static int effectiveStaffLimit(final int nativeLimit, final OptionalInt replacement)
    {
        final int supplied = replacement.orElse(nativeLimit);
        return supplied >= 1 && supplied <= nativeLimit ? supplied : nativeLimit;
    }

    static void requestUpgrade(final IBuilding building, final Player owner, final BlockPos crew)
    {
        final IBuilding previous = NATIVE_REQUEST_OVERRIDE.get();
        final Block hut = building.getBuildingType().getBuildingBlock();
        final ProgressionDecision policy = building(building.getColony(), hut, building.getBuildingLevel() + 1);
        if (policy == ProgressionDecision.DENY) { return; }
        if (policy == ProgressionDecision.NATIVE && previous == null)
        {
            building.requestUpgrade(owner, crew);
            return;
        }
        if (policy == ProgressionDecision.ALLOW) { NATIVE_REQUEST_OVERRIDE.set(building); }
        else { NATIVE_REQUEST_OVERRIDE.remove(); }
        try { building.requestUpgrade(owner, crew); }
        finally
        {
            if (previous == null) { NATIVE_REQUEST_OVERRIDE.remove(); }
            else { NATIVE_REQUEST_OVERRIDE.set(previous); }
        }
    }

    /** Visible to the native research gate mixin only for the matching automatic request. */
    public static boolean allowsNativeRequest(final IBuilding building)
    {
        return NATIVE_REQUEST_OVERRIDE.get() == building;
    }
}
