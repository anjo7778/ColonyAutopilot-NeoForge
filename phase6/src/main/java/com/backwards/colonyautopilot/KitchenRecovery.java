// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

/** A short-lived observation, never an inventory entitlement or delivery receipt. */
record KitchenRecovery(long site, long since, long seen, int wood, int charcoal, String detail)
{
    private static final long NO_SITE = Long.MIN_VALUE;
    static final int STALLED = 1200;
    static final int EXPIRES = 2400;

    static KitchenRecovery observe(KitchenRecovery previous, long site, long now, int wood, int charcoal)
    {
        boolean continuing = previous != null && previous.site == site && previous.recent(now)
            && previous.wood == wood && previous.charcoal == charcoal;
        return new KitchenRecovery(site, continuing ? previous.since : now, now, wood, charcoal, "");
    }

    static KitchenRecovery waiting(long now, String reason)
    {
        return new KitchenRecovery(NO_SITE, now, now, 0, 0, reason);
    }

    KitchenRecovery describe(String action)
    {
        return new KitchenRecovery(site, since, seen, wood, charcoal, action == null ? "" : action);
    }

    boolean recent(long now) { return now >= seen && now - seen < EXPIRES; }
    boolean stalled() { return seen - since >= STALLED; }

    // Normally collect seven per trip. A stranded smaller load can keep a
    // kitchen running while the next logs are on order. Keep one for ignition.
    int shipment()
    {
        return charcoal >= 8 || stalled() && charcoal >= 2 && wood < 2 ? charcoal - 1 : 0;
    }

    int woodOrder(int free)
    {
        if (wood >= 2 || free < (stalled() ? 2 : 16)) { return 0; }
        return Math.min(free, 16);
    }

    static int fuelTarget(int residents)
    {
        return Math.clamp(2L * residents, 24, 40);
    }

    String report()
    {
        if (site == NO_SITE) { return "Kitchen fuel · " + detail; }
        return "Kitchen fuel · " + wood + " logs in largest stack, " + charcoal + " charcoal at the Builder"
            + (stalled() ? " · unchanged for " + (seen - since) + " ticks" : "")
            + (detail.isBlank() ? " · checking the furnace and courier route" : " · " + detail);
    }
}
