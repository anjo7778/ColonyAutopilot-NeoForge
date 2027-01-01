// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBeekeeper;
import com.minecolonies.core.colony.jobs.JobBeekeeper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Shares exclusive access to already registered vanilla hives without changing native registrations. */
public final class NativeApiaryTeams
{
    private static final int MAX_BUILDINGS = 320;
    private static final int MAX_APIARIES = 24;

    private record Apiary(BuildingBeekeeper hut, Set<BlockPos> registered, boolean managed) {}

    private NativeApiaryTeams() {}

    private static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_APIARIES)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS) >= 2;
    }

    public static Set<BlockPos> harvestHives(final BuildingBeekeeper hut, final ICitizenData worker, final Set<BlockPos> registered)
    {
        final IColony colony = hut.getColony();
        if (registered.isEmpty() || !enabled(colony) || !(colony.getWorld() instanceof ServerLevel level)
              || hut.getClass() != BuildingBeekeeper.class || worker == null || worker.getWorkBuilding() != hut
              || worker.getJob() == null || worker.getJob().getClass() != JobBeekeeper.class
              || WorkforceDirector.protectedEmployment(colony, worker))
        {
            return registered;
        }
        final List<Apiary> active = activeApiaries(colony);
        if (active.stream().noneMatch(apiary -> apiary.hut() == hut && apiary.managed()))
        {
            return registered;
        }
        final var plots = ProtectedZones.footprintsFor(colony);
        final Set<BlockPos> exclusive = new LinkedHashSet<>();
        for (final BlockPos hive : registered)
        {
            if (!level.isLoaded(hive) || IColonyManager.getInstance().getColonyByPosFromWorld(level, hive) != colony
                  || plots.stream().anyMatch(plot -> plot.intersects(hive.getX(), hive.getZ(), hive.getX(), hive.getZ())))
            {
                continue;
            }
            final var state = level.getBlockState(hive);
            if (state.is(Blocks.BEEHIVE) || state.is(Blocks.BEE_NEST))
            {
                if (!(level.getBlockEntity(hive) instanceof BeehiveBlockEntity)
                      || active.stream().anyMatch(rival -> rival.hut() != hut && rival.registered().contains(hive)
                      && (!rival.managed() || precedes(rival.hut().getID(), hut.getID(), hive))))
                {
                    continue;
                }
            }
            // The native AI can discard invalid registrations or handle compatible addon blocks here.
            exclusive.add(hive);
        }
        return exclusive;
    }

    private static boolean precedes(final BlockPos first, final BlockPos second, final BlockPos hive)
    {
        final int distanceOrder = Double.compare(first.distSqr(hive), second.distSqr(hive));
        return distanceOrder < 0 || distanceOrder == 0 && first.compareTo(second) < 0;
    }

    private static List<Apiary> activeApiaries(final IColony colony)
    {
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        if (buildings.size() > MAX_BUILDINGS)
        {
            return List.of();
        }
        final List<Apiary> active = new ArrayList<>();
        for (final var building : buildings)
        {
            if (!(building instanceof BuildingBeekeeper apiary) || apiary.getBuildingLevel() <= 0 || apiary.isDeconstructed())
            {
                continue;
            }
            final var workers = apiary.getAllAssignedCitizen().stream().filter(citizen -> citizen.getWorkBuilding() == apiary
                  && !citizen.isPaused() && citizen.getJob() != null && citizen.getEntity().filter(entity -> entity.isAlive()).isPresent()
                  && (citizen.getCitizenDiseaseHandler() == null || !citizen.getCitizenDiseaseHandler().isSick())).toList();
            if (workers.isEmpty())
            {
                continue;
            }
            final Set<BlockPos> registrations = apiary.getHives();
            if (active.size() >= MAX_APIARIES || registrations.size() > apiary.getMaximumHives())
            {
                return List.of();
            }
            final boolean managed = apiary.getClass() == BuildingBeekeeper.class && workers.size() == 1
              && workers.getFirst().getJob().getClass() == JobBeekeeper.class && !WorkforceDirector.protectedEmployment(colony, workers.getFirst());
            active.add(new Apiary(apiary, registrations, managed));
        }
        return active;
    }

    static List<String> status(final IColony colony)
    {
        if (!enabled(colony) || !(colony.getWorld() instanceof ServerLevel))
        {
            return List.of();
        }
        final List<Apiary> active = activeApiaries(colony);
        final Set<BlockPos> registered = new HashSet<>();
        final Set<BlockPos> shared = new HashSet<>();
        for (final Apiary apiary : active)
        {
            apiary.registered().stream().filter(hive -> !registered.add(hive)).forEach(shared::add);
        }
        return List.of("Apiaries · " + active.stream().filter(Apiary::managed).count() + " eligible, "
          + registered.size() + " registered hive positions, " + shared.size() + " shared");
    }
}
