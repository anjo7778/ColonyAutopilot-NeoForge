// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.net.DashboardPayloads.Proposal;
import com.minecolonies.api.colony.IColony;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;

/** Changes shared by the legacy command tree and the dashboard packet handler. Callers authorize the player first. */
public final class DashboardControls
{
    private DashboardControls() {}

    public static List<Proposal> proposals(final IColony colony)
    {
        return StrategicGovernor.dashboardProposals(colony);
    }

    public static List<String> history(final IColony colony)
    {
        final var history = new ArrayList<>(ColonyJournal.history(colony));
        history.addAll(StrategicGovernor.history(colony));
        return List.copyOf(history);
    }

    /** A null rejection means that the operation has been accepted. */
    static String apply(final IColony colony, final String verb, final String id, final String actor)
    {
        final String rejection = switch (verb)
        {
            case "approve" -> StrategicGovernor.approve(colony, id);
            case "revoke" -> StrategicGovernor.revoke(colony, id) ? null : "No pending approval for " + id + ".";
            case "reject" -> StrategicGovernor.reject(colony, id) ? null : "That proposal cannot be rejected. Refresh the proposal list and check its status.";
            case "resume" -> StrategicGovernor.resume(colony, id) ? null : "That proposal has not been rejected by a colony manager.";
            default -> "Unknown project action.";
        };
        if (rejection == null)
        {
            ColonyJournal.recordPlayerDecision(colony, actor + " · " + confirmation(verb, id));
        }
        return rejection;
    }

    static String confirmation(final String verb, final String id)
    {
        return switch (verb)
        {
            case "approve" -> "Approved " + id + ".";
            case "revoke" -> "Revoked approval for " + id + ".";
            case "reject" -> "Rejected " + id + ". Resume it to return it to planning.";
            case "resume" -> "Resumed review of " + id + ". Prerequisites and permissions still apply.";
            default -> "Unknown project action.";
        };
    }

    public static String changeProposal(final IColony colony, final String verb, final String target, final String actor)
    {
        if (verb.equals("protect_area") || verb.equals("pin_road") || verb.equals("unpin_road"))
        {
            final String[] corners = target.split("\\|", -1);
            if (corners.length != 2) { return "Choose two area corners."; }
            try
            {
                final var first = BlockPos.of(Long.parseLong(corners[0]));
                final var second = BlockPos.of(Long.parseLong(corners[1]));
                final String rejection = verb.equals("protect_area") ? area(colony, first, second, actor)
                  : DashboardSiteSettings.changeRoadPin(colony, first, second, verb.equals("pin_road"));
                if (rejection != null) { return rejection; }
                final String receipt = switch (verb)
                {
                    case "pin_road" -> "Pinned the current road surface.";
                    case "unpin_road" -> "Released the road pin.";
                    default -> "Protected the marked area.";
                };
                if (!verb.equals("protect_area")) { ColonyJournal.recordPlayerDecision(colony, actor + " · " + receipt); }
                return receipt;
            }
            catch (final NumberFormatException ignored)
            {
                return "Invalid area corners.";
            }
        }
        if (verb.equals("reject_plot") || verb.equals("allow_plot"))
        {
            try
            {
                final BlockPos pos = BlockPos.of(Long.parseLong(target));
                final boolean reject = verb.equals("reject_plot");
                final String rejection = DashboardSiteSettings.changePlotRejection(colony, pos, reject);
                if (rejection != null) { return rejection; }
                final String receipt = (reject ? "Rejected plot column at " : "Returned plot to review at ") + pos.toShortString() + ".";
                ColonyJournal.recordPlayerDecision(colony, actor + " · " + receipt);
                return receipt;
            }
            catch (final NumberFormatException ignored) { return "Invalid plot position."; }
        }
        if (verb.equals("protect_building") || verb.equals("unprotect_building"))
        {
            try
            {
                final BlockPos pos = BlockPos.of(Long.parseLong(target));
                final boolean protect = verb.equals("protect_building");
                final String rejection = building(colony, pos, protect, actor);
                return rejection == null ? (protect ? "Protected building at " : "Removed building protection at ") + pos.toShortString() : rejection;
            }
            catch (final NumberFormatException ignored)
            {
                return "Invalid building position.";
            }
        }
        final String rejection = apply(colony, verb, target, actor);
        return rejection == null ? confirmation(verb, target) : rejection;
    }

    static String building(final IColony colony, final BlockPos pos, final boolean protect, final String actor)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !DistrictPlanning.claimedAnchor(colony, level, pos))
        {
            return "Choose a building in a loaded claim belonging to this colony.";
        }
        final var hut = colony.getServerBuildingManager().getBuilding(pos);
        if (hut == null)
        {
            return "No registered building at " + pos.toShortString() + ".";
        }
        if (!DashboardSiteSettings.setBuilding(colony, pos, ColonyPlanning.id(hut.getBuildingType().getBuildingBlock()), protect))
        {
            return protect ? "The building protection list is full." : "That building has no Autopilot protection.";
        }
        GrowthDirector.playerPlotChanged(colony, hut.getBuildingType().getBuildingBlock());
        ColonyDashboard.invalidate(colony);
        ColonyJournal.recordPlayerDecision(colony, actor + (protect ? " protected " : " unprotected ") + SiteSelector.plainName(hut) + " at " + pos.toShortString());
        return null;
    }

    static String plot(final IColony colony, final ResourceLocation hutId, final BlockPos pos, final String actor)
    {
        final var hut = BuiltInRegistries.BLOCK.get(hutId);
        if (!(hut instanceof com.minecolonies.api.blocks.AbstractColonyBlock<?>))
        {
            return "Use the block registry ID of a MineColonies hut.";
        }
        if (!(colony.getWorld() instanceof ServerLevel level) || pos != null && !DistrictPlanning.claimedAnchor(colony, level, pos))
        {
            return "Choose a loaded plot in this colony's claims.";
        }
        if (pos != null && Math.max(Math.abs((long) pos.getX() - colony.getCenter().getX()),
              Math.abs((long) pos.getZ() - colony.getCenter().getZ())) > 200)
        {
            return "Choose an anchor within 200 blocks of the colony center.";
        }
        if (!DashboardSiteSettings.setPlot(colony, hutId, pos))
        {
            return pos == null ? "There is no plot override for this hut." : "The plot override list is full.";
        }
        GrowthDirector.playerPlotChanged(colony, hut);
        ColonyDashboard.invalidate(colony);
        ColonyJournal.recordPlayerDecision(colony, actor + (pos == null ? " cleared the selected plot for " + hutId
          : " selected plot " + pos.toShortString() + " for " + hutId));
        return null;
    }

    static String area(final IColony colony, final BlockPos first, final BlockPos second, final String actor)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !AutopilotConfig.get(colony, AutopilotConfig.ZONES_ENABLED))
        {
            return "Enable protected zones for this colony first.";
        }
        final int minX = Math.min(first.getX(), second.getX());
        final int maxX = Math.max(first.getX(), second.getX());
        final int minZ = Math.min(first.getZ(), second.getZ());
        final int maxZ = Math.max(first.getZ(), second.getZ());
        final int limit = AutopilotConfig.get(colony, AutopilotConfig.ZONE_MAX_EDGE);
        if ((long) maxX - minX + 1 > limit || (long) maxZ - minZ + 1 > limit)
        {
            return "A protected zone can be at most " + limit + " blocks per edge.";
        }
        for (int x = minX >> 4; x <= maxX >> 4; x++)
        {
            for (int z = minZ >> 4; z <= maxZ >> 4; z++)
            {
                final var anchor = new BlockPos(Math.max(minX, x << 4), first.getY(), Math.max(minZ, z << 4));
                if (!DistrictPlanning.claimedAnchor(colony, level, anchor))
                {
                    return "The whole zone must be in loaded claims belonging to this colony.";
                }
            }
        }
        final var box = new SiteSelector.Footprint(minX, minZ, maxX, maxZ);
        final String occupant = SiteSelector.occupantOverlapping(colony, box);
        if (occupant != null)
        {
            return "The zone overlaps " + occupant + ". Use building protection for registered huts.";
        }
        final var zones = ProtectedZones.get(level);
        if (zones.boxesFor(colony.getID()).contains(box))
        {
            return "This area is already protected.";
        }
        if (!zones.add(colony.getID(), box))
        {
            return "The protected zone list is full.";
        }
        ColonyDashboard.invalidate(colony);
        ColonyJournal.recordPlayerDecision(colony, actor + " protected an area from " + minX + ", " + minZ + " to " + maxX + ", " + maxZ);
        return null;
    }
}
