// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

/** Targets for the paid Hall plot while the first food workplace comes online. */
record FoundingProvision(int population, boolean transition)
{
    static FoundingProvision observe(int population, boolean local, boolean shelterStarted, boolean staffedFood)
    {
        return new FoundingProvision(Math.max(0, population),
            population == 4 && local && shelterStarted && !staffedFood);
    }

    int plotLimit(boolean crisis)
    {
        if (crisis) { return Math.clamp(16L * population, 32, 96); }
        // Leave room to plant before two people are already starving.
        return Math.clamp((transition ? 12L : 8L) * population, 16, 48);
    }

    // Once the founders live away from the Hall, provide the full crisis-sized
    // plot before the first shortage. No extra land once food service is staffed.
    int plotLimit(boolean crisis, boolean housed)
    {
        return plotLimit(crisis || transition && housed);
    }

    int reservePlotLimit(boolean crisis, boolean housed, int loaves, int wheat) {
        return plotLimit(crisis, housed || transition && !tend(loaves,wheat,false));
    }

    boolean yieldLoaf(double saturation, int stock, long hungryAtHall)
    {
        return transition && saturation >= 10 && stock > 0 && stock <= hungryAtHall;
    }

    boolean refillPlots(int recorded, int empty) {
        // Reuse tilled ground while there is time for the next crop to mature.
        return transition && recorded >= population && recorded <= plotLimit(true)
            && empty >= Math.max(population, Math.ceilDiv(recorded,4)) && empty <= recorded;
    }

    int breadTarget(boolean grainBill)
    {
        return grainBill ? Math.min(8, population) : Math.clamp(2L * population, 0, 16);
    }

    boolean tend(int loaves, int wheat, boolean grainBill)
    {
        // While the Tavern is being built, save one bale's worth of grain
        // beyond the ordinary bread target. Never count growing crops as food.
        return loaves < breadTarget(false) || (transition || grainBill) && wheat < 9;
    }

    boolean mayMakeHay(int loaves, int wheat)
    {
        // Preserve the existing single-meal floor outside the transition.
        if (!transition) { return loaves > 0 || wheat >= 12; }
        return wheat >= 9 && (long)loaves + (wheat - 9L) / 3 >= population;
    }

    // A hungry adult is still a member of the workforce. Avoid treating a
    // temporary loss of available workers as a request for another resident.
    static boolean pauseNewSeat(int population, int observed, int hungry, int unhoused, int freeBeds)
    {
        return population == 4 && observed == population && hungry >= 2 && unhoused == 0 && freeBeds == 0;
    }

    static int hiringOrder(boolean foodResponse, String job, int priority, boolean additional)
    {
        // Order only. No new essential jobs, transfers or reserve exemptions.
        return foodResponse && !additional && priority == 80 && "farmer".equals(job) ? 92 : priority;
    }

    String describe(int loaves, int wheat, boolean grainBill)
    {
        int target = breadTarget(grainBill);
        String next = loaves < target && wheat >= 3 ? "bake bread"
            : grainBill && mayMakeHay(loaves, wheat) ? "grain available for the hay bill"
            : tend(loaves, wheat, grainBill) ? "harvest and replant" : "maintain the reserve";
        return "Founding Hall · " + loaves + " bread, " + wheat + " wheat · " + next
            + " · first Residence needs a full Tavern and working food service";
    }
}
