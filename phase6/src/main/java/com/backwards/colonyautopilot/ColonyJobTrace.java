// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import jdk.jfr.Category;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;
import jdk.jfr.StackTrace;
import jdk.jfr.Threshold;

/** Detailed timing is opt-in and writes to a local Java Flight Recorder session. */
final class ColonyJobTrace
{
    private static final boolean ENABLED = Boolean.getBoolean("colonyautopilot.performanceTrace");

    private ColonyJobTrace() {}

    static Job begin(final String subsystem)
    {
        if (!ENABLED)
        {
            return null;
        }
        final Job event = new Job();
        event.subsystem = subsystem;
        event.begin();
        return event;
    }

    @Name("colonyautopilot.Work")
    @Label("Autopilot work sample")
    @Category({"Minecraft", "Colony Autopilot"})
    @StackTrace(false)
    @Threshold("250 us")
    static final class Job extends Event implements AutoCloseable
    {
        @Label("Subsystem")
        String subsystem;

        @Override
        public void close()
        {
            commit();
        }
    }
}
