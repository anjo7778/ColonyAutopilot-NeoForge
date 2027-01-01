// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static com.backwards.colonyautopilot.UpgradeFootprints.UpgradeReview;

/** Reviews a replacement approach before native admission. */
final class SpatialUpgradeAccess
{
    private static final int MAX_REVIEWS = 32;
    private static final long RETRY = 100;
    private static final long ASSET_RETRY = 600;
    private static final Map<IColony, Map<BlockPos, Review>> REVIEWS = new WeakHashMap<>();

    private record Review(int target, SpatialCommitments.Plan original, SiteSelector.Footprint plot,
                          String path, RotationMirror rotation, CompletableFuture<Blueprint> blueprint, long loadedAt,
                          long checkedAt, SpatialCommitments.Plan candidate) {}

    private SpatialUpgradeAccess() {}

    static UpgradeReview review(final IColony colony, final ServerLevel level, final IBuilding hut, final SiteSelector.Footprint proposed)
    {
        final var original = SpatialCommitments.plan(colony, hut.getID());
        if (original == null) { return new UpgradeReview("its reserved access could not be recovered", null); }
        final String extensionHold = CoordinatedSites.extensionHold(level, original, proposed);
        if (extensionHold != null) { return new UpgradeReview(extensionHold, null); }
        final int target = hut.getBuildingLevel() + 1;
        final long now = level.getGameTime();
        final String path = DamageWatch.pathForLevel(hut.getBlueprintPath(), target);
        final var tile = level.isLoaded(hut.getID()) ? hut.getTileEntity() : null;
        final var rotation = tile == null ? hut.getRotationMirror() : tile.getRotationMirror();
        final var cache = REVIEWS.computeIfAbsent(colony, ignored -> new HashMap<>());
        var review = cache.get(hut.getID());
        if (review == null || !review.original().equals(original) || review.target() != target || !review.plot().equals(proposed))
        {
            cache.remove(hut.getID());
            review = null;
        }
        if (review == null || !review.path().equals(path) || review.rotation() != rotation
              || now - review.loadedAt() >= ASSET_RETRY && review.blueprint().isDone() && review.blueprint().getNow(null) == null)
        {
            cache.entrySet().removeIf(entry -> now - Math.max(entry.getValue().loadedAt(), entry.getValue().checkedAt()) > ASSET_RETRY);
            if (cache.size() >= MAX_REVIEWS && !cache.containsKey(hut.getID()) || !TickBudget.optional())
            {
                return new UpgradeReview("waiting to review an alternate upgrade approach", null);
            }
            final var future = StructurePacks.getBlueprintFuture(hut.getStructurePack(), path, true, level.registryAccess())
              .copy().completeOnTimeout(null, 10, TimeUnit.SECONDS).exceptionally(failure -> null);
            review = new Review(target, original, proposed, path, rotation, future, now, now - RETRY, null);
            cache.put(hut.getID(), review);
        }
        if (!review.blueprint().isDone()) { return new UpgradeReview("waiting for the upgraded blueprint entrance", null); }
        if (now - review.checkedAt() >= RETRY && TickBudget.optional())
        {
            final Blueprint blueprint = review.blueprint().getNow(null);
            SpatialCommitments.Plan candidate = null;
            if (blueprint != null && rotation != null && (long) blueprint.getSizeX() * blueprint.getSizeY() * blueprint.getSizeZ() <= 32768)
            {
                blueprint.setRotationMirror(rotation, level);
                candidate = CoordinatedSites.replacement(colony, level, hut, original, proposed, blueprint);
            }
            review = new Review(target, original, proposed, path, rotation, review.blueprint(), review.loadedAt(), now,
              candidate != null && SpatialCommitments.valid(candidate) ? candidate : null);
            cache.put(hut.getID(), review);
        }
        if (review.candidate() == null) { return new UpgradeReview("no verified alternate approach fits the upgrade", null); }
        final String hold = CoordinatedSites.planHold(colony, hut, level, review.candidate());
        return new UpgradeReview(hold, hold == null ? review.candidate() : null);
    }

    static void filed(final IColony colony, final ServerLevel level, final IBuilding building, final WorkOrderBuilding order,
      final SpatialCommitments.Plan replacement)
    {
        if (replacement != null && SpatialCommitments.get(level).stage(colony.getID(), order, replacement))
        {
            CoordinatedSites.report(colony, SiteSelector.plainName(building) + " · reserved an alternate approach for level " + order.getTargetLevel());
        }
    }
}
