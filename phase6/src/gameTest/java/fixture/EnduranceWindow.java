// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package fixture;

/** Continuous prepared-world observations. Cannot approve a Town Hall start. */
final class EnduranceWindow {
    static final int INTERVAL = 200;
    static final int DAY = 24000;
    static final long ORIGINAL = 40L * DAY;

    record Day(int day, int samples, long firstGrowthTick, boolean reachedBy40, boolean growthNow,
               int underfedOrUnhousedSamples, long harvested, long served, long ticksSinceHarvest,
               long ticksSinceServing, long longestHarvestGap, long longestServingGap) {}

    private final int days;
    private long last = -1, first = -1, crops, meals, lastCrop, lastMeal, worstCrop, worstMeal;
    private int observed, distress;

    EnduranceWindow(int days) {
        if (days != 90 && days != 365) { throw new IllegalArgumentException("Select 90 or 365 prepared days"); }
        this.days = days;
    }

    long deadline() { return (long) days * DAY; }

    Day observe(long tick, long harvested, long served, boolean fedAndHoused, boolean growth) {
        if (tick < 0 || tick > deadline() || (last < 0 ? tick != 0 && tick != INTERVAL : tick != last + INTERVAL)) {
            throw new IllegalStateException("Missing or repeated observation after " + last + " at " + tick);
        }
        if (harvested < crops || served < meals) { throw new IllegalStateException("Endurance counters rolled back at " + tick); }
        last = tick;
        worstCrop = Math.max(worstCrop,tick - lastCrop);
        worstMeal = Math.max(worstMeal,tick - lastMeal);
        if (harvested > crops) { lastCrop = tick; }
        if (served > meals) { lastMeal = tick; }
        crops = harvested;
        meals = served;
        if (growth && first < 0) { first = tick; }
        if (tick == 0) { return null; }
        observed++;
        if (!fedAndHoused) { distress++; }
        if (tick % DAY != 0) { return null; }
        if (observed != DAY / INTERVAL) { throw new IllegalStateException("Incomplete day at " + tick); }
        var row = new Day((int)(tick / DAY),observed,first,first >= 0 && first <= ORIGINAL,growth,
            distress,crops,meals,tick-lastCrop,tick-lastMeal,worstCrop,worstMeal);
        observed = distress = 0;
        return row;
    }
}
