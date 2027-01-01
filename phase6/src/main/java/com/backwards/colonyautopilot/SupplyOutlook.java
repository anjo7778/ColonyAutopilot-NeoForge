// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import java.util.ArrayList;
import java.util.List;

/** Observations only. A carried stack is never credit against an unpaid bill. */
record SupplyOutlook(Sample sample, long since, long seen, int closest)
{
    static final int STALLED = 1200;
    static final int EXPIRES = 2400;

    record Route(String token, String load, int distance) {
        boolean matchingCargo() { return distance >= 0; }
        boolean sameStage(Route prior) {
            return prior != null && token.equals(prior.token) && load.equals(prior.load)
                && matchingCargo() == prior.matchingCargo();
        }
    }
    record Sample(int menuStock, int servedYesterday, int seedGap, int warehouseFuel,
                  int kitchenShortfall, int buildingGap, int openRoutes, int matchedLoads,
                  int unavailable, int couriers, boolean partial, Route route) {}

    static SupplyOutlook update(SupplyOutlook previous, long now, Sample next)
    {
        boolean continuous = previous != null && now >= previous.seen && now - previous.seen < EXPIRES
            && !next.partial && !previous.sample.partial && next.route != null
            && next.route.sameStage(previous.sample.route);
        // Walking toward the recipient is progress. Merely oscillating
        // between two positions cannot renew this window indefinitely.
        int distance = next.route == null ? -1 : next.route.distance;
        boolean advancing = continuous && distance >= 0 && distance < previous.closest;
        return new SupplyOutlook(next, continuous && !advancing ? previous.since : now, now,
            continuous ? Math.min(distance,previous.closest) : distance);
    }

    boolean stalled()
    {
        return sample.route != null && !sample.partial && seen - since >= STALLED;
    }

    boolean refreshDue(SupplyOutlook previous)
    {
        return stalled() && previous != null && !previous.stalled();
    }

    boolean lowMenuStock()
    {
        return !sample.partial && sample.servedYesterday > 0 && sample.menuStock >= 0
            && sample.menuStock < sample.servedYesterday;
    }

    // One charcoal-equivalent unit is the actual burn time of a standard
    // charcoal item in this registry. Never assume every fuel burns equally.
    static int fuelUnits(long ticks, int charcoalTicks)
    {
        return ticks <= 0 || charcoalTicks <= 0 ? 0 : Math.clamp(Math.ceilDiv(ticks,(long)charcoalTicks),0,1_000_000);
    }

    static int fuelTarget(int population, int uncovered, boolean adaptive)
    {
        int usual = KitchenRecovery.fuelTarget(population);
        return adaptive ? usual + Math.clamp(uncovered,0,8) : usual;
    }

    String meals()
    {
        if (sample.partial || sample.menuStock < 0) { return "Meals · free menu stock uncertain, review loaded storage and kitchen menus"; }
        String stock = "Meals · " + sample.menuStock + " free Warehouse menu items";
        if (sample.servedYesterday <= 0) { return stock + " · no verified rate for the previous day"; }
        long tenths = 10L * sample.menuStock / sample.servedYesterday;
        return stock + " · " + sample.servedYesterday + " recorded handouts yesterday · "
            + (tenths >= 100 ? "10+ days" : (tenths / 10) + "." + (tenths % 10) + " days") + " at that pace, diets vary"
            + (lowMenuStock() ? " · under one day" : "");
    }

    List<String> lines()
    {
        var result = new ArrayList<String>();
        result.add(meals());
        if (sample.partial) {
            result.add("Supplies · incomplete stock, route or workplace scan · recheck loaded sites before relying on deliveries");
            return List.copyOf(result);
        }
        result.add("Warehouse · " + (sample.seedGap < 0 ? "seed targets unknown" : sample.seedGap + " seed items below target")
            + " · " + sample.buildingGap + " construction items short · " + sample.warehouseFuel + " free coal or charcoal"
            + (sample.kitchenShortfall < 0 ? " · kitchen demand unknown"
                : " · " + sample.kitchenShortfall + " charcoal equivalents missing from reviewed queues without a fuel request"));
        if (sample.openRoutes > 0) {
            result.add("Warehouse deliveries · " + sample.openRoutes + " open, " + sample.matchedLoads
                + " with matching cargo · arrival unconfirmed");
        }
        if (sample.unavailable > 0) {
            result.add("Delivery hold · " + sample.unavailable + " routes have unloaded endpoints · restore access before retrying");
        } else if (sample.openRoutes > 0 && sample.couriers == 0) {
            result.add("Delivery hold · no available Courier · check health and permitted staffing at the Warehouse");
        } else if (stalled()) {
            result.add("Delivery watch · " + sample.route.load + " without observed progress for " + (seen - since)
                + " ticks · " + (sample.route.matchingCargo() ? "check the destination path and receiving space"
                : "check pickup stock and the assigned route") + " · keep the native order");
        } else if (sample.kitchenShortfall > 0 && sample.warehouseFuel == 0) {
            result.add("Kitchen · queued cooking lacks local fuel · check enabled fuels and the paid charcoal route");
        } else if (sample.menuStock == 0) {
            result.add("Meals · check staffed menus and local kitchen stock before relying on raw harvest");
        } else if (sample.seedGap > 0) {
            result.add("Fields · retain replanting stock before spending surplus crops");
        }
        return List.copyOf(result);
    }
}
