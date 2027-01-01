// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.jobs.JobBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

import java.util.UUID;

/** Native Builder staffing and sole ownership of the native hut iterator. */
public final class BuilderCrewPolicy
{
    private static final int MAX_CREW = 8;

    private BuilderCrewPolicy() {}

    public interface LeadershipAccess
    {
        Leadership colonyautopilot$crewLeadership();
    }

    public interface StructureOwnership
    {
        boolean colonyautopilot$discardStructure(int tenure);
    }

    public static final class Leadership
    {
        private static final String MANAGED = "managed";
        private static final String ORDER = "order";
        private static final String FOREMAN = "foreman";

        private boolean managed;
        private int order;
        private UUID foreman;
        private int generation;

        public void read(final CompoundTag data)
        {
            managed = data.getBoolean(MANAGED);
            order = data.getInt(ORDER);
            foreman = order > 0 && data.hasUUID(FOREMAN) ? data.getUUID(FOREMAN) : null;
            generation = 0;
        }

        public CompoundTag save()
        {
            final CompoundTag data = new CompoundTag();
            if (managed) { data.putBoolean(MANAGED, true); }
            if (foreman != null && order > 0)
            {
                data.putInt(ORDER, order);
                data.putUUID(FOREMAN, foreman);
            }
            return data;
        }
    }

    public static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_CONSTRUCTION)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_SHARED_SCHEMATIC)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_SAME_HUT_BUILDER_CREWS)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS) >= 2;
    }

    public static boolean supported(final IBuilding hut, final WorkerBuildingModule workers)
    {
        return hut != null && hut.getClass() == BuildingBuilder.class && workers != null && workers.getJobEntry() == ModJobs.builder.get()
          && hut.getModule(BuildingModules.BUILDER_WORK) == workers;
    }

    public static int capacity(final WorkerBuildingModule workers, final int nativeLimit, final boolean restoring)
    {
        final var hut = workers.getBuilding();
        if (!supported(hut, workers)) { return nativeLimit; }
        final var builder = (BuildingBuilder) hut;
        if (restoring && leadership(builder).managed)
        {
            // The native residents array is authoritative. Restore it before applying hiring limits.
            return Math.max(nativeLimit, Math.min(MAX_CREW, workers.getAssignedCitizen().size() + 1));
        }
        if (nativeLimit != 1 || !enabled(builder.getColony()) || builder.isDeconstructed()) { return nativeLimit; }
        final int ceiling = ceiling(builder.getColony(), builder.getBuildingLevel());
        return ProviderProgression.staffLimit(hut, workers, ceiling);
    }

    public static int capacity(final BuildingBuilder hut)
    {
        return hut.getModule(BuildingModules.BUILDER_WORK).getModuleMax();
    }

    private static int ceiling(final IColony colony, final int level)
    {
        final var setting = switch (level)
        {
            case 1 -> AutopilotConfig.COOP_BUILDER_CREW_LEVEL_1;
            case 2 -> AutopilotConfig.COOP_BUILDER_CREW_LEVEL_2;
            case 3 -> AutopilotConfig.COOP_BUILDER_CREW_LEVEL_3;
            case 4 -> AutopilotConfig.COOP_BUILDER_CREW_LEVEL_4;
            case 5 -> AutopilotConfig.COOP_BUILDER_CREW_LEVEL_5;
            default -> null;
        };
        return setting == null ? 1 : AutopilotConfig.get(colony, setting);
    }

    public static boolean optionalHire(final WorkerBuildingModule workers)
    {
        return workers != null && supported(workers.getBuilding(), workers) && !workers.getAssignedCitizen().isEmpty()
          && enabled(workers.getBuilding().getColony());
    }

    public static void assigned(final WorkerBuildingModule workers)
    {
        if (workers.getAssignedCitizen().size() > 1 && optionalHire(workers))
        {
            final var hut = (BuildingBuilder) workers.getBuilding();
            final var leadership = leadership(hut);
            if (!leadership.managed)
            {
                leadership.managed = true;
                hut.markDirty();
            }
        }
    }

    public static ICitizenData foreman(final BuildingBuilder hut)
    {
        final var workers = hut.getModule(BuildingModules.BUILDER_WORK);
        if (!supported(hut, workers) || !ownsIterator(hut)) { return workers.getFirstCitizen(); }
        final var order = hut.getWorkOrder();
        if (order == null) { return workers.getFirstCitizen(); }
        final var leadership = leadership(hut);
        ICitizenData successor = null;
        for (final var worker : workers.getAssignedCitizen())
        {
            if (!eligible(hut, worker)) { continue; }
            if (leadership.order == order.getID() && worker.getUUID().equals(leadership.foreman)) { return worker; }
            if (successor == null) { successor = worker; }
        }
        if (successor != null)
        {
            leadership.order = order.getID();
            leadership.foreman = successor.getUUID();
            leadership.generation++;
            hut.markDirty();
        }
        return successor;
    }

    public static boolean ownsIterator(final BuildingBuilder hut)
    {
        return hut.getClass() == BuildingBuilder.class && (leadership(hut).managed || enabled(hut.getColony()));
    }

    public static int tenure(final BuildingBuilder hut)
    {
        return leadership(hut).generation;
    }

    public static boolean isForeman(final ICitizenData citizen)
    {
        return citizen != null && (!(citizen.getWorkBuilding() instanceof BuildingBuilder hut) || !ownsIterator(hut)
          || foreman(hut) == citizen);
    }

    private static boolean eligible(final BuildingBuilder hut, final ICitizenData worker)
    {
        return worker.getWorkBuilding() == hut && worker.getJob() != null && worker.getJob().getClass() == JobBuilder.class
          && !worker.isPaused() && (worker.getCitizenDiseaseHandler() == null || !worker.getCitizenDiseaseHandler().isSick())
          && worker.getEntity().filter(AbstractEntityCitizen::isAlive).isPresent();
    }

    private static Leadership leadership(final BuildingBuilder hut)
    {
        return ((LeadershipAccess) hut).colonyautopilot$crewLeadership();
    }
}
