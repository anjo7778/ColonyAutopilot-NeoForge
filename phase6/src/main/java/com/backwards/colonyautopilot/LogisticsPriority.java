// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.Food;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.AbstractDeliverymanRequestable;
import com.minecolonies.core.colony.buildings.AbstractBuildingStructureBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingHospital;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingKitchen;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBaker;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingGuardTower;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBarracksTower;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import net.minecraft.core.BlockPos;

/** Weights new Warehouse deliveries within the range that MineColonies can age. */
public enum LogisticsPriority
{
    EMERGENCY("emergency food or supplies", 1),
    ESSENTIAL_WORKER("worker tools", 0),
    ACTIVE_CONSTRUCTION("active construction", -1),
    RESEARCH("research", -2),
    FORECAST("forecast stock", -3),
    OPTIONAL("other work", -4);

    static final String RESEARCH_PREFIX = "Colony Autopilot research supplies / ";
    static final String PRODUCTION_PREFIX = "Colony Autopilot production / ";
    static final String EMERGENCY_STOCK = "emergency / ";
    static final String WORKER_STOCK = "worker / ";
    static final String RESEARCH_STOCK = "research / ";
    static final String RESPONSE_PREFIX = "Colony Autopilot emergency / ";
    private static final int MAX_REQUEST_ANCESTORS = 8;
    private static final int INCIDENT_DELIVERY_BOOST = 2;

    private final String label;
    private final int priorityOffset;

    LogisticsPriority(final String label, final int priorityOffset)
    {
        this.label = label;
        this.priorityOffset = priorityOffset;
    }

    String label()
    {
        return label;
    }

    int nativeScore(final int vanillaPriority, final int maximumAgedScore)
    {
        return Math.clamp(vanillaPriority + priorityOffset, 1, maximumAgedScore);
    }

    // Only adjust a fresh selection. Preserve travel distance and queue age,
    // and never exceed the highest ordinary aged priority or demote a player.
    static int harvestScore(int score, int priority, int maxAged, int day, int due)
    {
        if (priority < 1 || priority > maxAged) { return score; }
        // In 1.1.1403 getRequestPriority subtracts 100 before the
        // preferred collection day. This is a scoring penalty only:
        // the native courier can already select this exact request.
        int waitPenalty = day < due ? 100 : 0;
        return (int) Math.min(Integer.MAX_VALUE, (long) score + waitPenalty + maxAged - priority);
    }

    static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.masterOn() && AutopilotConfig.productionPlanning(colony)
          && AutopilotConfig.get(colony, AutopilotConfig.COURIER_PRIORITIES);
    }

    public static int warehouseDelivery(final IRequestManager manager, final IRequest<?> request, final int vanillaPriority)
    {
        final var colony = manager.getColony();
        if (colony == null)
        {
            return vanillaPriority;
        }
        final boolean ordinary = enabled(colony);
        if (!ordinary && !EmergencyDirector.enabled(colony))
        {
            return vanillaPriority;
        }
        final BlockPos destination = request.getRequester().getLocation().getInDimensionLocation();
        final Classification classification = identify(manager, request, destination);
        return deliveryScore(vanillaPriority, AbstractDeliverymanRequestable.getMaxAgingPriority(true),
          ordinary, classification.priority(), classification.incidentResponse());
    }

    static LogisticsPriority classify(final IRequestManager manager, final IRequest<?> request, final BlockPos destination)
    {
        return identify(manager, request, destination).priority();
    }

    private record Classification(LogisticsPriority priority, boolean incidentResponse) {}

    private static Classification identify(final IRequestManager manager, final IRequest<?> request, final BlockPos destination)
    {
        final var colony = manager.getColony();
        boolean food = false;
        boolean tool = false;
        String purpose = "";
        boolean response = false;
        BlockPos finalDestination = destination;
        IRequest<?> node = request;
        for (int count = 0; node != null && count < MAX_REQUEST_ANCESTORS; count++)
        {
            food |= node.getRequest() instanceof Food;
            tool |= node.getRequest() instanceof Tool;
            if (node.getRequest() instanceof StackList list)
            {
                final String description = list.getDescription();
                if (description.startsWith(PRODUCTION_PREFIX) || description.startsWith(RESEARCH_PREFIX))
                {
                    purpose = description;
                }
                response |= description.startsWith(RESPONSE_PREFIX);
            }
            if (node != request)
            {
                finalDestination = node.getRequester().getLocation().getInDimensionLocation();
            }
            node = node.hasParent() ? manager.getRequestForToken(node.getParent()) : null;
        }
        final var building = colony.getServerBuildingManager().getBuilding(finalDestination);
        final boolean construction = building instanceof AbstractBuildingStructureBuilder builder && builder.hasWorkOrder();
        final boolean repair = construction && ((AbstractBuildingStructureBuilder) building).getWorkOrder().getWorkOrderType() == WorkOrderType.REPAIR;
        final boolean urgent = response
          || (food || building instanceof BuildingCook || building instanceof BuildingKitchen || building instanceof BuildingBaker)
            && EmergencyDirector.active(colony, EmergencyDirector.Kind.FOOD)
          || building instanceof BuildingHospital && EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)
          || tool && (building instanceof BuildingGuardTower || building instanceof BuildingBarracksTower)
            && EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
          || repair && EmergencyDirector.active(colony, EmergencyDirector.Kind.INFRASTRUCTURE);
        return new Classification(forRequest(urgent || food || building instanceof BuildingHospital, tool, construction,
          building instanceof BuildingUniversity, purpose), urgent);
    }

    static int deliveryScore(final int vanilla, final int maximum, final boolean production, final LogisticsPriority category, final boolean urgent)
    {
        return urgent ? Math.max(vanilla, Math.min(maximum, vanilla + INCIDENT_DELIVERY_BOOST))
          : production ? category.nativeScore(vanilla, maximum) : vanilla;
    }

    static boolean emergencyResponse(final IRequestManager manager, final IRequest<?> request)
    {
        IRequest<?> node = request;
        for (int count = 0; node != null && count < MAX_REQUEST_ANCESTORS; count++)
        {
            if (node.getRequest() instanceof StackList list && list.getDescription().startsWith(RESPONSE_PREFIX))
            {
                return true;
            }
            node = node.hasParent() ? manager.getRequestForToken(node.getParent()) : null;
        }
        return false;
    }

    static LogisticsPriority forRequest(final boolean emergency, final boolean tool, final boolean builder,
      final boolean university, final String description)
    {
        if (emergency)
        {
            return EMERGENCY;
        }
        if (tool)
        {
            return ESSENTIAL_WORKER;
        }
        if (description.startsWith(PRODUCTION_PREFIX))
        {
            final String purpose = description.substring(PRODUCTION_PREFIX.length());
            if (purpose.startsWith(EMERGENCY_STOCK))
            {
                return EMERGENCY;
            }
            if (purpose.startsWith(WORKER_STOCK))
            {
                return ESSENTIAL_WORKER;
            }
            if (purpose.startsWith(RESEARCH_STOCK))
            {
                return RESEARCH;
            }
            return FORECAST;
        }
        if (builder)
        {
            return ACTIVE_CONSTRUCTION;
        }
        if (university || description.startsWith(RESEARCH_PREFIX))
        {
            return RESEARCH;
        }
        return OPTIONAL;
    }
}
