// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import java.util.Map;

/** A saved stock commitment. Release lowers the approved target so the same request cannot reclaim it. */
record AddonReservation(int amount, int released, long expiresAt)
{
    static final AddonReservation EMPTY = new AddonReservation(0, 0, 0);

    AddonReservation
    {
        if (amount < 0 || released < 0 || expiresAt < 0 || amount > 0 && expiresAt == 0)
        {
            throw new IllegalArgumentException("Invalid addon stock commitment");
        }
    }

    int remaining(final int requested)
    {
        if ((long) amount + released > requested) { throw new IllegalArgumentException("Stock commitment exceeds its request"); }
        return requested - released - amount;
    }

    AddonReservation allocate(final int requested, final int available, final boolean partial, final long expiry)
    {
        final int target = amount + remaining(requested);
        final int held = available >= target ? target : partial ? Math.max(amount, available) : amount;
        return held == amount ? this : new AddonReservation(held, released, expiresAt == 0 ? expiry : expiresAt);
    }

    AddonReservation release(final int quantity)
    {
        if (quantity <= 0 || quantity > amount) { throw new IllegalArgumentException("Release exceeds held stock"); }
        return new AddonReservation(amount - quantity, released + quantity, expiresAt);
    }

    AddonReservation reconcile(final int available)
    {
        return available >= amount ? this : new AddonReservation(Math.max(0, available), released, expiresAt);
    }

    AddonReservation expire()
    {
        return new AddonReservation(0, released + amount, 0);
    }

    Map<String, Long> measurements(final int requested)
    {
        return Map.of("reserved", (long) amount, "released", (long) released, "requested", (long) requested,
          "remaining", (long) remaining(requested), "expiresAt", expiresAt);
    }
}
