// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;

/** Caps the extra path searches initiated by cooperative workers. */
public final class CooperativePathBudget
{
    private static final Window PATHS = new Window();

    private CooperativePathBudget() {}

    public static boolean allow(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !CooperationDirector.canSchedule(colony, level))
        {
            return false;
        }
        final MinecraftServer server = level.getServer();
        if (!PATHS.take(server, server.getTickCount(), ColonyAutopilot.colonyKey(colony),
              AutopilotConfig.get(colony, AutopilotConfig.COOP_BUILDER_PATH_BUDGET)))
        {
            return false;
        }
        TickBudget.spend(8);
        return true;
    }

    public static int retryInterval(final IColony colony)
    {
        return AutopilotConfig.get(colony, AutopilotConfig.COOP_BUILDER_PATH_INTERVAL);
    }

    static final class Window
    {
        private WeakReference<Object> server = new WeakReference<>(null);
        private int tick;
        private final Map<ColonyId, Integer> searches = new HashMap<>();

        boolean take(final Object context, final int currentTick, final ColonyId colony, final int limit)
        {
            if (server.get() != context || tick != currentTick)
            {
                server = new WeakReference<>(context);
                tick = currentTick;
                searches.clear();
            }
            final int used = searches.getOrDefault(colony, 0);
            if (used >= limit)
            {
                return false;
            }
            searches.put(colony, used + 1);
            return true;
        }
    }
}
