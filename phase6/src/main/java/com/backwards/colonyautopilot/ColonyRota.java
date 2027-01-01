// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class ColonyRota
{
    private final DueColonies due = new DueColonies();

    private WeakReference<MinecraftServer> filledFor = new WeakReference<>(null);

    Set<ColonyId> fill(final MinecraftServer server)
    {
        forServer(server);
        final Set<ColonyId> live = new HashSet<>();
        for (final IColony colony : IColonyManager.getInstance().getAllColonies())
        {
            final ColonyId key = ColonyAutopilot.colonyKey(colony);
            live.add(key);
            due.add(key);
        }
        due.retainAll(live);
        return live;
    }

    void add(final MinecraftServer server, final IColony colony)
    {
        forServer(server);
        due.add(ColonyAutopilot.colonyKey(colony));
    }

    IColony next(final MinecraftServer server)
    {
        forServer(server);
        for (ColonyId key = due.poll(); key != null; key = due.poll())
        {
            final ServerLevel level = server.getLevel(key.dimension());
            final IColony colony = level == null ? null : IColonyManager.getInstance().getColonyByWorld(key.id(), level);
            if (colony != null)
            {
                return colony;
            }
        }
        return null;
    }

    List<IColony> take(final MinecraftServer server)
    {
        final IColony colony = next(server);
        return colony == null ? List.of() : List.of(colony);
    }

    private void forServer(final MinecraftServer server)
    {
        if (filledFor.get() != server)
        {
            due.clear();
            filledFor = new WeakReference<>(server);
        }
    }

    /** Preserves the wake order while keeping repeated admission independent of the backlog size. */
    static final class DueColonies
    {
        private final LinkedHashSet<ColonyId> queue = new LinkedHashSet<>();

        void add(final ColonyId colony)
        {
            queue.add(colony);
        }

        void retainAll(final Set<ColonyId> live)
        {
            queue.retainAll(live);
        }

        ColonyId poll()
        {
            return queue.isEmpty() ? null : queue.removeFirst();
        }

        void clear()
        {
            queue.clear();
        }
    }
}
