// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Plans and applies a synchronous change through a residence's supported assignment methods. */
final class HousingMoves
{
    interface Residence<C>
    {
        int capacity();
        int occupancy();
        boolean contains(C citizen);
        boolean assign(C citizen);
        boolean remove(C citizen);
    }

    record Transfer<C>(C citizen, Residence<C> from, Residence<C> to)
    {
    }

    enum Result
    {
        APPLIED, REFUSED, RESTORED, INCONSISTENT
    }

    private HousingMoves()
    {
    }

    static boolean eligible(final boolean protectedAssignment, final boolean family, final boolean paused, final long now,
      final long lastMove, final long cooldown)
    {
        return !protectedAssignment && !family && !paused && (lastMove < 0 || now >= lastMove && now - lastMove >= cooldown);
    }

    static boolean improves(final int current, final int proposed, final int minimum)
    {
        return current - proposed >= Math.max(minimum, (current + 4) / 5);
    }

    static <C> Result apply(final List<Transfer<C>> transfers)
    {
        final Map<Residence<C>, Integer> change = new HashMap<>();
        final Set<C> people = new HashSet<>();
        for (final Transfer<C> transfer : transfers)
        {
            if (!people.add(transfer.citizen()) || !valid(transfer))
            {
                return Result.REFUSED;
            }
            change.merge(transfer.from(), -1, Integer::sum);
            change.merge(transfer.to(), 1, Integer::sum);
        }
        if (transfers.isEmpty() || change.entrySet().stream().anyMatch(entry -> {
            final Residence<C> home = entry.getKey();
            final int count = home.occupancy() + entry.getValue();
            return home.occupancy() > home.capacity() || count < 0 || count > home.capacity();
        }))
        {
            return Result.REFUSED;
        }
        try
        {
            if (transfers.stream().allMatch(HousingMoves::leave) && transfers.stream().allMatch(HousingMoves::arrive)
                  && transfers.stream().allMatch(HousingMoves::settled))
            {
                return Result.APPLIED;
            }
        }
        catch (final RuntimeException ignored)
        {
            // Both native operations can notify the colony after changing membership.
        }
        for (final Transfer<C> transfer : transfers)
        {
            attemptRecovery(() -> undoArrival(transfer));
        }
        for (final Transfer<C> transfer : transfers)
        {
            attemptRecovery(() -> restoreSource(transfer));
        }
        return transfers.stream().allMatch(HousingMoves::restored) ? Result.RESTORED : Result.INCONSISTENT;
    }

    private static void attemptRecovery(final Runnable action)
    {
        try
        {
            action.run();
        }
        catch (final RuntimeException ignored)
        {
            // Restore the other assignments before checking the final state.
        }
    }

    private static <C> boolean valid(final Transfer<C> transfer)
    {
        return !transfer.from().equals(transfer.to()) && transfer.from().contains(transfer.citizen())
          && !transfer.to().contains(transfer.citizen());
    }

    private static <C> boolean leave(final Transfer<C> transfer)
    {
        return transfer.from().remove(transfer.citizen());
    }

    private static <C> boolean arrive(final Transfer<C> transfer)
    {
        return transfer.to().assign(transfer.citizen());
    }

    private static <C> boolean settled(final Transfer<C> transfer)
    {
        return transfer.to().contains(transfer.citizen()) && !transfer.from().contains(transfer.citizen());
    }

    private static <C> void undoArrival(final Transfer<C> transfer)
    {
        if (transfer.to().contains(transfer.citizen()))
        {
            transfer.to().remove(transfer.citizen());
        }
    }

    private static <C> void restoreSource(final Transfer<C> transfer)
    {
        if (!transfer.from().contains(transfer.citizen()))
        {
            transfer.from().assign(transfer.citizen());
        }
    }

    private static <C> boolean restored(final Transfer<C> transfer)
    {
        return transfer.from().contains(transfer.citizen()) && !transfer.to().contains(transfer.citizen());
    }
}
