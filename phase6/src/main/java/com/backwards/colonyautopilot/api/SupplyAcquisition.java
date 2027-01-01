// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.api;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/** Optional server-thread sourcing of ordinary, unmodified items. Providers own their physical transactions. */
public final class SupplyAcquisition {
    private SupplyAcquisition() {}
    public record Demand(AddonApi.ColonyRef colony, UUID request, ResourceLocation item, int count, BlockPos warehouse) {
        public Demand {
            Objects.requireNonNull(colony); Objects.requireNonNull(request); Objects.requireNonNull(item);
            warehouse = Objects.requireNonNull(warehouse).immutable();
            if (count < 1 || count > 64) { throw new IllegalArgumentException("A supply batch needs 1 to 64 items"); }
        }
    }
    public enum Action { QUOTE, STATUS, START, CANCEL }
    public enum State { UNSUPPORTED, BLOCKED, AVAILABLE, UNKNOWN, OWNED, RETURNING, DELIVERED, PARTIAL, LOST, CANCELLED }
    /** Delivered counts only items physically received at the provider's colony depot.
     * The native warehouse and courier continue to account for delivery to the requesting building. */
    public record Reply(State state, int delivered, int inTransit, int priority, BlockPos depot) {
        public Reply(State state, int delivered, int inTransit, int priority) { this(state, delivered, inTransit, priority, null); }
        public Reply {
            Objects.requireNonNull(state);
            if (depot != null) { depot = depot.immutable(); }
            if (delivered < 0 || inTransit < 0 || delivered + (long) inTransit > 64 || priority < 0 || priority > 100) {
                throw new IllegalArgumentException("Invalid acquisition observation");
            }
        }
        public static Reply of(State state) { return new Reply(state, 0, 0, 0); }
        public boolean terminal() { return switch (state) {
            case DELIVERED, PARTIAL, LOST, CANCELLED -> true;
            default -> false;
        }; }
    }
}
