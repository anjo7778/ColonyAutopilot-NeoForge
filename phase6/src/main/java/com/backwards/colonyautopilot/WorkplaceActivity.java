// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/** Compares loaded native worker observations collected by the existing economy review. */
final class WorkplaceActivity
{
    private static final int MAX_GAP = 400;

    enum Mode
    {
        CRAFTING("crafting"), WAITING("waiting for materials"), TRAVEL("travel"), RESTOCK("stock handling"),
        REST("sleep"), IDLE("idle"), UNAVAILABLE("paused or unwell");

        private final String label;

        Mode(final String label) { this.label = label; }
    }

    record Worker(BlockPos worksite, BlockPos position, Mode mode) {}
    record Scan(long tick, Map<UUID, Worker> workers) {}

    private WorkplaceActivity() {}

    static Worker observe(final ICitizenData citizen, final ServerLevel level)
    {
        final var entity = citizen.getEntity().orElse(null);
        final var work = citizen.getWorkBuilding();
        final var job = citizen.getJob();
        if (work == null || job == null || entity == null || entity.level() != level || !entity.isAlive()) { return null; }
        final var ai = job.getWorkerAI();
        final Mode mode = classify(citizen.isPaused() || citizen.getCitizenDiseaseHandler() != null && citizen.getCitizenDiseaseHandler().isSick(),
          entity.isSleeping(), entity.getNavigation().isInProgress(), ai == null ? null : ai.getState());
        return mode == null ? null : new Worker(work.getID(), entity.blockPosition(), mode);
    }

    static Mode classify(final boolean unavailable, final boolean sleeping, final boolean navigating, final IState state)
    {
        if (unavailable) { return Mode.UNAVAILABLE; }
        if (sleeping) { return Mode.REST; }
        if (navigating) { return Mode.TRAVEL; }
        if (!(state instanceof AIWorkerState nativeState)) { return null; }
        return switch (nativeState)
        {
            case CRAFT -> Mode.CRAFTING;
            case NEEDS_ITEM, QUERY_ITEMS, REQUEST_CURE -> Mode.WAITING;
            case PICK_UP, PICKUP, GATHERING_REQUIRED_MATERIALS, GET_MATERIALS, INVENTORY_FULL -> Mode.RESTOCK;
            case IDLE -> Mode.IDLE;
            default -> null;
        };
    }

    static Map<Mode, Long> elapsed(final Scan previous, final Scan current)
    {
        if (previous == null || current.tick() <= previous.tick() || current.tick() - previous.tick() > MAX_GAP) { return Map.of(); }
        final var totals = new EnumMap<Mode, Long>(Mode.class);
        current.workers().forEach((id, worker) -> {
            final var earlier = previous.workers().get(id);
            if (earlier != null && worker.worksite().equals(earlier.worksite()) && worker.mode() == earlier.mode()
                  && (worker.mode() != Mode.TRAVEL || !worker.position().equals(earlier.position())))
            {
                totals.merge(worker.mode(), current.tick() - previous.tick(), Long::sum);
            }
        });
        return Map.copyOf(totals);
    }

    static String report(final Scan previous, final Scan current)
    {
        final var estimates = elapsed(previous, current);
        if (estimates.isEmpty()) { return null; }
        final var labels = new ArrayList<String>();
        for (final var mode : Mode.values())
        {
            final long ticks = estimates.getOrDefault(mode, 0L);
            if (ticks > 0) { labels.add(mode.label + " " + ticks / 20 + (ticks % 20 == 0 ? "s" : "s+")); }
        }
        return "Workplace activity · sampled worker time since the previous review · " + String.join(", ", labels);
    }
}
