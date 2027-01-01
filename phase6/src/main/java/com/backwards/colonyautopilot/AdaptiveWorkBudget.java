// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

/** Smooths the optional scheduling budget using completed tick windows. Essential limits are separate. */
final class AdaptiveWorkBudget
{
    static final int WINDOW_TICKS = 40;
    private static final int STEP_PERCENT = 10;
    private static final int PRESSURE_WINDOWS = 2;
    private static final int RECOVERY_WINDOWS = 3;

    private int percent = 100;
    private int hotWindows;
    private int coolWindows;
    private long elapsed;
    private long average;
    private int samples;

    void observe(final long tickNanos, final long targetNanos, final int floor)
    {
        percent = Math.max(floor, percent);
        // Bound one OS scheduling pause while retaining a lag signal in its window.
        elapsed += Math.clamp(tickNanos, 0L, targetNanos * 8L);
        if (++samples < WINDOW_TICKS)
        {
            return;
        }
        average = elapsed / samples;
        elapsed = 0L;
        samples = 0;
        if (average >= targetNanos)
        {
            coolWindows = 0;
            if (++hotWindows >= PRESSURE_WINDOWS)
            {
                percent = Math.max(floor, percent - STEP_PERCENT);
                hotWindows = 0;
            }
        }
        else if (average <= targetNanos * 4L / 5L)
        {
            hotWindows = 0;
            if (++coolWindows >= RECOVERY_WINDOWS)
            {
                percent = Math.min(100, percent + STEP_PERCENT);
                coolWindows = 0;
            }
        }
        else
        {
            hotWindows = 0;
            coolWindows = 0;
        }
    }

    int percent()
    {
        return percent;
    }

    long averageNanos()
    {
        return average;
    }

    int optionalLimit(final int budget)
    {
        return Math.max(1, budget * percent / 100);
    }

    int interval(final int normalTicks)
    {
        return (normalTicks * 100 + percent - 1) / percent;
    }

    void reset()
    {
        percent = 100;
        hotWindows = 0;
        coolWindows = 0;
        elapsed = 0L;
        average = 0L;
        samples = 0;
    }
}
