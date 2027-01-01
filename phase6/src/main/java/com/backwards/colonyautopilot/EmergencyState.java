// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

/** A condition changes priorities only after repeated evidence. A sampling gap cannot count as recovery. */
record EmergencyState(boolean active, long changingSince, long lastObserved, String evidence)
{
    static final EmergencyState CLEAR = new EmergencyState(false, -1, -1, "");

    EmergencyState observe(final long now, final EmergencyDirector.Observation observation,
      final int confirmTicks, final int recoveryTicks, final int maximumGap)
    {
        final boolean continuous = lastObserved >= 0 && now >= lastObserved && now - lastObserved <= maximumGap;
        if (observation == null)
        {
            return new EmergencyState(active && continuous, -1, lastObserved, evidence);
        }
        final boolean current = active && continuous;
        final boolean severe = observation.severe();
        final String reason = severe ? observation.detail() : current ? evidence : "";
        if (severe == current)
        {
            return new EmergencyState(current, -1, now, reason);
        }
        final long since = continuous && changingSince >= 0 ? changingSince : now;
        if (severe && observation.immediate() || now - since >= (severe ? confirmTicks : recoveryTicks))
        {
            return new EmergencyState(severe, -1, now, severe ? reason : "");
        }
        return new EmergencyState(current, since, now, reason);
    }
}
