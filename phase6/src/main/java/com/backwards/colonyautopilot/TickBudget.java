// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Locale;

final class TickBudget
{
    private static final int DEFAULT = 2000;
    private static final AdaptiveWorkBudget ADAPTIVE = new AdaptiveWorkBudget();
    private static int total = DEFAULT;
    private static int left = DEFAULT;
    private static boolean enabled;
    private static int targetMs;
    private static int floor;
    private static long start;
    private static long deferred;

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onServerTick(final ServerTickEvent.Pre event)
    {
        final boolean loaded = AutopilotConfig.SPEC.isLoaded();
        total = loaded ? AutopilotConfig.WORK_BUDGET_PER_TICK.get() : DEFAULT;
        left = total;
        final boolean adaptive = loaded && AutopilotConfig.PERFORMANCE_ADAPTIVE_BUDGET.get() && AutopilotConfig.masterOn();
        final int requestedTargetMs = adaptive ? AutopilotConfig.PERFORMANCE_TARGET_TICK_MS.get() : 0;
        final int requestedFloor = adaptive ? AutopilotConfig.PERFORMANCE_MIN_OPTIONAL_PERCENT.get() : 0;
        if (adaptive != enabled || targetMs != requestedTargetMs || floor != requestedFloor)
        {
            ADAPTIVE.reset();
            deferred = 0L;
        }
        enabled = adaptive;
        targetMs = requestedTargetMs;
        floor = requestedFloor;
        if (enabled)
        {
            start = System.nanoTime();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void finish(final ServerTickEvent.Post event)
    {
        if (enabled)
        {
            ADAPTIVE.observe(System.nanoTime() - start, targetMs * 1_000_000L, floor);
        }
    }

    @SubscribeEvent
    public void stopped(final ServerStoppedEvent event)
    {
        ADAPTIVE.reset();
        enabled = false;
        targetMs = 0;
        floor = 0;
        deferred = 0L;
        total = DEFAULT;
        left = DEFAULT;
    }

    static boolean has()
    {
        return left > 0;
    }

    static void spend(final int units)
    {
        left = units <= 0 || left <= 0 ? left : Math.max(0, left - units);
    }

    static boolean optional()
    {
        final boolean allowed = has() && (!enabled || total - left < ADAPTIVE.optionalLimit(total));
        if (!allowed && enabled)
        {
            deferred++;
        }
        return allowed;
    }

    static int optionalPercent()
    {
        return enabled ? ADAPTIVE.percent() : 100;
    }

    static int optionalInterval(final int normalTicks)
    {
        return enabled ? ADAPTIVE.interval(normalTicks) : normalTicks;
    }

    static String status()
    {
        if (!enabled)
        {
            return "";
        }
        return String.format(Locale.ROOT, "Performance · optional scheduling %d%% · tick window %.1f ms · %,d optional admissions deferred this session",
          optionalPercent(), ADAPTIVE.averageNanos() / 1_000_000.0, deferred);
    }
}
