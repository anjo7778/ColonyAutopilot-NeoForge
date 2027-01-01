// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi;
import com.backwards.colonyautopilot.api.AddonApi.Capability;
import com.backwards.colonyautopilot.api.internal.AddonRegistry;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.research.IGlobalResearch;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.research.ILocalResearch;
import com.minecolonies.api.research.ILocalResearchTree;
import com.minecolonies.api.research.util.ResearchState;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.core.research.LocalResearchTree;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

import java.util.Arrays;
import java.util.Optional;

/** Provider ownership is separate from the native definition and from the native study's payment and progress. */
public final class ProviderResearch
{
    private static final ThreadLocal<IGlobalResearch> DISPATCHED = new ThreadLocal<>();

    private ProviderResearch() {}

    static String owner(final IColony colony, final ResourceLocation branch, final ResourceLocation id)
    {
        if (AddonRegistry.declaresStudyId(id)) { return id.getNamespace(); }
        if (!(colony.getWorld() instanceof ServerLevel level)) { return null; }
        final var known = AddonOrders.find(level.getServer().overworld());
        return known != null && known.knowsStudyId(id) ? id.getNamespace() : null;
    }

    static boolean available(final IColony colony, final ResourceLocation branch, final ResourceLocation id)
    {
        return admissionHold(colony, null, branch, id) == null;
    }

    static String admissionHold(final IColony colony, final String caller, final ResourceLocation branch, final ResourceLocation id)
    {
        final String owner = owner(colony, branch, id);
        if (owner == null) { return null; }
        if (caller != null && !caller.equals(owner)) { return "The study belongs to a different progression provider"; }
        if (!AddonRegistry.declaresStudy(branch, id)) { return "The declared study provider " + owner + " is unavailable or no longer declares this study"; }
        if (!owner.equals(ProviderProgression.selected(colony)) || !AddonRuntime.granted(colony, owner, Capability.PROGRESSION)
          || !AddonRuntime.granted(colony, owner, Capability.RESEARCH))
        {
            return "Select " + owner + " and authorize both progression and research for this colony";
        }
        return definitionHold(IGlobalResearchTree.getInstance().getResearch(branch, id));
    }

    static String definitionHold(final IGlobalResearch study)
    {
        return study == null ? "The native research datapack does not define this study"
          : study.isAutostart() || study.isInstant() ? "Provider studies must use normal staffed native University research" : null;
    }

    static Optional<AddonApi.ResearchDetails> details(final IColony colony, final String caller, final AddonApi.Research requested,
      final AddonApi.Result readiness)
    {
        if (!caller.equals(owner(colony, requested.branch(), requested.study()))
          || !available(colony, requested.branch(), requested.study())) { return Optional.empty(); }
        final var global = IGlobalResearchTree.getInstance();
        final var definition = global.getResearch(requested.branch(), requested.study());
        final var branch = global.getBranchData(requested.branch());
        if (definition == null || branch == null) { return Optional.empty(); }
        final var local = colony.getResearchManager().getResearchTree().getResearch(requested.branch(), requested.study());
        final var parent = definition.getParent() == null ? null : new AddonApi.Research(requested.branch(), definition.getParent());
        final int limit = AddonApi.MAX_REQUIREMENTS;
        final var costs = definition.getCostList().stream().limit(limit).map(cost -> {
            final var items = Arrays.stream(cost.ingredient().getItems()).limit(17)
              .map(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem())).distinct().toList();
            return new AddonApi.ResearchCost(cost.count(), items.stream().limit(16).toList(),
              cost.ingredient().isCustom() || cost.ingredient().getItems().length > 16);
        }).toList();
        final var effects = definition.getEffects().stream().limit(limit)
          .map(effect -> new AddonApi.ResearchEffect(effect.getId(), effect.getEffect())).toList();
        final var conditions = definition.getResearchRequirements().stream().limit(limit)
          .map(requirement -> new AddonApi.ResearchCondition(requirement.getRegistryEntry().getRegistryName(),
            bounded(requirement.getDesc().getString()), requirement.isFulfilled(colony))).toList();
        return Optional.of(new AddonApi.ResearchDetails(requested, readiness.state(), bounded(readiness.detail()),
          definition.getDepth(), local == null ? 0 : Math.max(0, local.getProgress()), Math.max(0, branch.getBaseTime(definition.getDepth())),
          parent, conditions, costs, effects, definition.getResearchRequirements().size() > limit
            || definition.getCostList().size() > limit || definition.getEffects().size() > limit || costs.stream().anyMatch(AddonApi.ResearchCost::choicesLimited)));
    }

    static void begin(final ILocalResearchTree tree, final Player actor, final IColony colony, final BuildingUniversity university,
      final IGlobalResearch study)
    {
        if (owner(colony, study.getBranch(), study.getId()) == null)
        {
            tree.attemptBeginResearch(actor, colony, university, study);
            return;
        }
        final var previous = DISPATCHED.get();
        DISPATCHED.set(study);
        try { tree.attemptBeginResearch(actor, colony, university, study); }
        finally
        {
            if (previous == null) { DISPATCHED.remove(); }
            else { DISPATCHED.set(previous); }
        }
    }

    /** The pinned native start method charges only after this policy check. Existing unrelated studies retain native handling. */
    public static boolean permitsNativeStart(final IColony colony, final Player actor, final BuildingUniversity university,
      final ILocalResearchTree tree, final IGlobalResearch study)
    {
        if (owner(colony, study.getBranch(), study.getId()) == null) { return true; }
        return !actor.isCreative() && definitionHold(study) == null && available(colony, study.getBranch(), study.getId())
          && (DISPATCHED.get() == study || !AddonRuntime.claimsStudy(colony, study.getBranch(), study.getId()))
          && ResearchDirector.canSelectResearch(university, study, tree)
          && ResearchDirector.hasResearchSlot(university.getBuildingLevel(), ResearchDirector.researcherCount(university), tree.getResearchInProgress().size());
    }

    public static boolean permitsNativeAutostart(final IColony colony, final IGlobalResearch study)
    {
        return owner(colony, study.getBranch(), study.getId()) == null;
    }

    /** A paid native record stays saved, but its absent definition must not consume a research slot or accrue progress. */
    public static boolean parked(final ILocalResearchTree tree, final ILocalResearch study)
    {
        return tree instanceof LocalResearchTree local && study.getState() == ResearchState.IN_PROGRESS
          && owner(local.colony, study.getBranch(), study.getId()) != null
          && (!AddonRegistry.declaresStudy(study.getBranch(), study.getId())
            || definitionHold(IGlobalResearchTree.getInstance().getResearch(study.getBranch(), study.getId())) != null);
    }

    private static String bounded(final String text) { return text.length() <= 256 ? text : text.substring(0, 255) + "…"; }
}
