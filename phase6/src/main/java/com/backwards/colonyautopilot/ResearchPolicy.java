// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.nbt.CompoundTag;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Decisions only: the native University continues to own payment and running studies. */
final class ResearchPolicy
{
    static final int ESSENTIAL_URGENCY = 85;
    static final long SLOT_WAIT_TICKS = 6_000;
    static final long DELIVERY_WINDOW = 48_000;

    static boolean deliveryWindow(long started, long now)
    {
        return started >= 0 && now >= started && now - started < DELIVERY_WINDOW;
    }

    enum Priority
    {
        ESSENTIAL("Essential"), UPCOMING("Upcoming"), IMPROVEMENT("Working-service improvement"), BACKGROUND("Background");
        final String label;
        Priority(final String label) { this.label = label; }
        boolean planned() { return ordinal() <= UPCOMING.ordinal(); }
    }

    record Value<K>(K id, List<K> prerequisites, boolean beneficial, boolean permitted) {}

    /** Keep a masked/no-effect node when an allowed useful descendant still needs it. */
    static <K> Set<K> usefulClosure(final Collection<Value<K>> nodes)
    {
        final Map<K, Value<K>> definitions = new LinkedHashMap<>();
        nodes.forEach(node -> definitions.put(node.id(), node));
        final var waiting = new ArrayDeque<K>();
        nodes.stream().filter(node -> node.permitted() && node.beneficial()).forEach(node -> waiting.add(node.id()));
        final Set<K> needed = new LinkedHashSet<>();
        while (!waiting.isEmpty())
        {
            final K id = waiting.removeFirst();
            final var node = definitions.get(id);
            if (node == null || !node.permitted() || !needed.add(id)) { continue; }
            waiting.addAll(node.prerequisites());
        }
        return Set.copyOf(needed);
    }

    static Priority priority(final ResearchPlanning.Focus focus)
    {
        return focus.researchPriority() != null ? focus.researchPriority()
          : focus.priority() >= ESSENTIAL_URGENCY ? Priority.ESSENTIAL : Priority.UPCOMING;
    }

    /** Matches MineColonies' floor, integer conversion, and configured server ceiling. */
    static boolean raisesPopulationCapacity(final double current, final double proposed, final int serverMaximum)
    {
        return Math.min(serverMaximum, Math.max(25, (int) proposed))
          > Math.min(serverMaximum, Math.max(25, (int) current));
    }

    static String downtimeHold(final boolean emergency, final boolean hungry, final int reserveGaps,
      final int replacementGaps, final boolean urgentExecutable, final boolean observationPending)
    {
        if (emergency || hungry) { return "restore the colony's immediate survival services"; }
        if (reserveGaps > 0) { return "restore critical operating reserves (" + reserveGaps + " shortages)"; }
        if (replacementGaps > 0) { return "supply active workers' replacement tools or fuel"; }
        if (urgentExecutable) { return "dispatch the executable essential prerequisite first"; }
        return observationPending ? "await the current supply/reserve observation" : null;
    }

    /** The wait survives reload. Only real material arrival renews an otherwise stalled wait. */
    record SlotWait(String study, int supplied, long since, long lastObserved)
    {
        SlotWait observe(final String wanted, final int available, final long now)
        {
            if (!study.equals(wanted) || now < lastObserved || available > supplied)
            {
                return new SlotWait(wanted, available, now, now);
            }
            return new SlotWait(study, supplied, since, now);
        }

        boolean protect(final long now)
        {
            return now >= since && now - since < SLOT_WAIT_TICKS;
        }

        CompoundTag save()
        {
            final var tag = new CompoundTag();
            tag.putString("study", study);
            tag.putInt("supplied", supplied);
            tag.putLong("since", since);
            tag.putLong("observed", lastObserved);
            return tag;
        }

        static SlotWait load(final CompoundTag tag)
        {
            return new SlotWait(tag.getString("study"), Math.max(0, tag.getInt("supplied")),
              tag.getLong("since"), tag.getLong("observed"));
        }
    }

    private ResearchPolicy() {}
}
