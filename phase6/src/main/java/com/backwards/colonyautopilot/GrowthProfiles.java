// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi.ColonyRef;
import com.backwards.colonyautopilot.api.internal.AddonRegistry;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.research.util.ResearchState;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

final class GrowthProfiles
{
    private static final String DIRECTORY = "colonyautopilot/growth_profiles";
    private static final int MAX_PROFILES = 128;
    private static final int MAX_EXTRA_STEPS = 128;
    private static final int DEFAULT_PRIORITY = 50;
    private static final long PROVIDER_CACHE_TICKS = 20;
    private static final Map<IColony, Cached> CACHE = new WeakHashMap<>();
    private static final Map<ResourceLocation, ParsedAddon> ADDONS = new LinkedHashMap<>();
    private static volatile Map<ResourceLocation, Profile> catalog = Map.of();

    record Region(int minX, int minZ, int maxX, int maxZ)
    {
        Region
        {
            if (minX > maxX || minZ > maxZ || Math.abs((long) minX) > 30_000_000 || Math.abs((long) maxX) > 30_000_000
                  || Math.abs((long) minZ) > 30_000_000 || Math.abs((long) maxZ) > 30_000_000
                  || (long) maxX - minX > 1024 || (long) maxZ - minZ > 1024)
            {
                throw new IllegalArgumentException("A region must be an ordered rectangle up to 1025 blocks on each side");
            }
        }

        boolean contains(final BlockPos pos)
        {
            return contains(pos.getX(), pos.getZ(), pos.getX(), pos.getZ());
        }

        boolean contains(final int x1, final int z1, final int x2, final int z2)
        {
            return x1 >= minX && z1 >= minZ && x2 <= maxX && z2 <= maxZ;
        }
    }

    sealed interface Requirement permits BuildingNeed, ResearchNeed, ResourceNeed, CapacityNeed {}
    record BuildingNeed(ResourceLocation hut, int level, int count) implements Requirement {}
    record ResearchNeed(ResourceLocation branch, ResourceLocation research) implements Requirement {}
    record ResourceNeed(ResourceLocation item, int count) implements Requirement {}
    record CapacityNeed(String kind, int count) implements Requirement {}

    record Objective(ResourceLocation id, ResourceLocation profile, ResourceLocation hut, String name, int count, int level,
                     int population, int priority, List<List<Requirement>> requirements, List<String> packs, Region region)
    {
        Objective
        {
            requirements = requirements.stream().map(List::copyOf).toList();
            packs = List.copyOf(packs);
        }

        String summary()
        {
            return name + " · " + id;
        }
    }

    record Profile(ResourceLocation id, String name, boolean autoExtend, Set<ResourceLocation> exclusions, List<Objective> objectives)
    {
        Profile
        {
            exclusions = Set.copyOf(exclusions);
            objectives = List.copyOf(objectives);
        }
    }

    record View(List<GrowthDirector.ResolvedStep> steps, Map<Block, Integer> ranks, Set<Block> legacyHuts, Set<Block> profileHuts, Set<ResourceLocation> exclusions,
                Map<ResourceLocation, GrowthProfileSettings.Override> overrides, List<String> status)
    {
        View
        {
            steps = List.copyOf(steps);
            ranks = Map.copyOf(ranks);
            legacyHuts = Set.copyOf(legacyHuts);
            profileHuts = Set.copyOf(profileHuts);
            exclusions = Set.copyOf(exclusions);
            overrides = Map.copyOf(overrides);
            status = List.copyOf(status);
        }
    }

    private record ParsedAddon(String json, Profile profile) {}
    private record Cached(long observedAt, Map<ResourceLocation, Profile> catalog, List<Profile> addons, GrowthProfileSettings.Selection selection,
                          List<GrowthDirector.ResolvedStep> legacy, boolean adaptive, View view) {}
    private record Goal(ResourceLocation hut, int count, int level, List<List<Requirement>> requirements, List<String> packs, Region region) {}

    private GrowthProfiles() {}

    static void addReloadListener(final AddReloadListenerEvent event)
    {
        event.addListener((barrier, resources, preparation, application, background, main) ->
          CompletableFuture.supplyAsync(() -> load(resources), background).thenCompose(barrier::wait).thenAcceptAsync(loaded -> {
              catalog = loaded;
              CACHE.clear();
              ADDONS.clear();
              final var growth = GrowthDirector.active();
              if (growth != null && growth.colonyPlanning() != null)
              {
                  growth.growthProfilesReloaded();
              }
          }, main));
    }

    private static Map<ResourceLocation, Profile> load(final ResourceManager resources)
    {
        final Map<ResourceLocation, Profile> result = new LinkedHashMap<>();
        resources.listResources(DIRECTORY, id -> id.getPath().endsWith(".json")).entrySet().stream().sorted(Map.Entry.comparingByKey())
          .limit(MAX_PROFILES).forEach(entry -> {
              final var key = entry.getKey();
              try (final var stream = entry.getValue().open())
              {
                  final var expected = ResourceLocation.fromNamespaceAndPath(key.getNamespace(),
                    key.getPath().substring(DIRECTORY.length() + 1, key.getPath().length() - ".json".length()));
                  register(result, parse(read(stream), expected), key.toString());
              }
              catch (final RuntimeException | IOException error)
              {
                  refusal(key.toString(), error);
              }
          });
        final var directory = FMLPaths.CONFIGDIR.get().resolve("colonyautopilot-growth_profiles");
        if (Files.isDirectory(directory))
        {
            try (final var files = Files.list(directory))
            {
                files.filter(path -> Files.isRegularFile(path) && path.getFileName().toString().endsWith(".json")).sorted()
                  .limit(MAX_PROFILES).forEach(path -> {
                      try (final var stream = Files.newInputStream(path))
                      {
                          register(result, parse(read(stream), null), path.getFileName().toString());
                      }
                      catch (final RuntimeException | IOException error)
                      {
                          refusal(path.getFileName().toString(), error);
                      }
                  });
            }
            catch (final IOException error)
            {
                refusal(directory.toString(), error);
            }
        }
        ColonyAutopilot.LOGGER.info("Loaded {} modular growth profiles", result.size());
        return Map.copyOf(result);
    }

    private static Profile parse(final String json, final ResourceLocation id)
    {
        final var mods = ModList.get();
        return GrowthProfileDefinition.parse(json, id, RegisteredHuts::resolve, mod -> mods != null && mods.isLoaded(mod),
          mod -> mods == null ? null : mods.getModContainerById(mod).map(container -> container.getModInfo().getVersion().toString()).orElse(null));
    }

    private static void register(final Map<ResourceLocation, Profile> result, final Profile profile, final String source)
    {
        if (result.size() >= MAX_PROFILES || result.putIfAbsent(profile.id(), profile) != null)
        {
            ColonyAutopilot.LOGGER.warn("Ignored growth profile {} from {} because its ID is already registered or the catalog is full", profile.id(), source);
        }
    }

    private static String read(final InputStream stream) throws IOException
    {
        final byte[] bytes = stream.readNBytes(GrowthProfileDefinition.MAX_BYTES + 1);
        if (bytes.length > GrowthProfileDefinition.MAX_BYTES)
        {
            throw new IOException("Growth profile is too large");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void refusal(final String name, final Exception error)
    {
        ColonyAutopilot.LOGGER.warn("Ignored growth profile {} ({})", name, error.getMessage());
    }

    private static List<Profile> addonProfiles(final IColony colony, final GrowthProfileSettings.Selection selection)
    {
        if (selection.mode() == GrowthProfileSettings.Mode.DEFAULT)
        {
            return List.of();
        }
        final List<Profile> result = new ArrayList<>();
        final var colonyRef = new ColonyRef(colony.getDimension().location(), colony.getID());
        AddonRegistry.profiles(colonyRef).stream().limit(MAX_PROFILES).forEach(registration -> {
            final var key = registration.id();
            final String json = registration.json();
            var previous = ADDONS.get(key);
            if (previous == null || !previous.json().equals(json))
            {
                Profile parsed = null;
                try
                {
                    parsed = parse(json, key);
                }
                catch (final RuntimeException error)
                {
                    refusal(key.toString(), error);
                }
                if (ADDONS.size() >= MAX_PROFILES && !ADDONS.containsKey(key))
                {
                    ADDONS.remove(ADDONS.keySet().iterator().next());
                }
                previous = new ParsedAddon(json, parsed);
                ADDONS.put(key, previous);
            }
            if (previous.profile() != null)
            {
                result.add(previous.profile());
            }
        });
        return List.copyOf(result);
    }

    static View view(final IColony colony, final List<GrowthDirector.ResolvedStep> legacy)
    {
        final var selection = GrowthProfileSettings.get(colony);
        final boolean adaptive = AdaptiveDevelopment.enabled(colony);
        final var base = catalog;
        final var previous = CACHE.get(colony);
        final long now = colony.getWorld() == null ? 0 : colony.getWorld().getGameTime();
        final boolean sameBase = previous != null && previous.catalog() == base && previous.legacy() == legacy
          && previous.adaptive() == adaptive && previous.selection().equals(selection);
        if (sameBase && now >= previous.observedAt() && now - previous.observedAt() < PROVIDER_CACHE_TICKS)
        {
            return previous.view();
        }
        final var addons = addonProfiles(colony, selection);
        if (sameBase && previous.addons().equals(addons))
        {
            CACHE.put(colony, new Cached(now, base, addons, selection, legacy, adaptive, previous.view()));
            return previous.view();
        }
        final Map<ResourceLocation, Profile> available = new LinkedHashMap<>(base);
        addons.forEach(profile -> available.putIfAbsent(profile.id(), profile));
        final View next = combine(legacy, selection, available, adaptive);
        CACHE.put(colony, new Cached(now, base, addons, selection, legacy, adaptive, next));
        return next;
    }

    static View combine(final List<GrowthDirector.ResolvedStep> legacy, final GrowthProfileSettings.Selection selection,
      final Map<ResourceLocation, Profile> available)
    {
        return combine(legacy, selection, available, false);
    }

    static View combine(final List<GrowthDirector.ResolvedStep> legacy, final GrowthProfileSettings.Selection selection,
      final Map<ResourceLocation, Profile> available, final boolean adaptive)
    {
        final var mode = selection.mode();
        final List<String> notes = new ArrayList<>();
        final Set<Profile> selected = select(legacy, selection, available, notes, adaptive);
        final Set<ResourceLocation> exclusions = new LinkedHashSet<>();
        final var overrides = mode == GrowthProfileSettings.Mode.CUSTOMIZE ? selection.overrides() : Map.<ResourceLocation, GrowthProfileSettings.Override>of();
        if (mode == GrowthProfileSettings.Mode.COMBINE || mode == GrowthProfileSettings.Mode.REPLACE || mode == GrowthProfileSettings.Mode.CUSTOMIZE)
        {
            selected.forEach(profile -> exclusions.addAll(profile.exclusions()));
        }
        overrides.forEach((hut, setting) -> {
            if (setting.cap() == 0)
            {
                exclusions.add(hut);
            }
        });
        final List<GrowthDirector.ResolvedStep> steps = new ArrayList<>();
        if (!adaptive && (mode != GrowthProfileSettings.Mode.REPLACE || selected.isEmpty()))
        {
            if (mode == GrowthProfileSettings.Mode.REPLACE)
            {
                notes.add("No selected replacement is available; the legacy plan is active");
            }
            for (var step : legacy)
            {
                final var hut = ColonyPlanning.id(step.hut());
                final var setting = overrides.get(hut);
                if (exclusions.contains(hut))
                {
                    continue;
                }
                if (setting != null && setting.cap() > 0 && step.targetLevel() == 0)
                {
                    step = new GrowthDirector.ResolvedStep(step.hut(), step.name(), step.minCitizens(), Math.min(setting.cap(), step.targetCount()));
                }
                steps.add(step);
            }
        }
        merge(selected, exclusions, overrides, notes).stream().limit(MAX_EXTRA_STEPS).forEach(objective -> {
            final var block = BuiltInRegistries.BLOCK.getOptional(objective.hut()).orElse(null);
            if (block != null)
            {
                steps.add(new GrowthDirector.ResolvedStep(block, objective.name(), objective.population(), objective.count(), objective.level(), objective));
            }
        });
        final Map<Block, Integer> ranks = new LinkedHashMap<>();
        final Set<Block> legacyHuts = new LinkedHashSet<>();
        final Set<Block> profileHuts = new LinkedHashSet<>();
        for (int index = 0; index < steps.size(); index++)
        {
            final var step = steps.get(index);
            ranks.putIfAbsent(step.hut(), index);
            (step.origin() == null ? legacyHuts : profileHuts).add(step.hut());
        }
        final var profiles = selected.stream().map(profile -> profile.id().toString()).collect(Collectors.joining(", "));
        notes.addFirst("Growth profiles · " + mode.name().toLowerCase(Locale.ROOT) + " · "
          + (adaptive ? "needs-driven" + (profiles.isEmpty() ? "" : " + " + profiles) : profiles.isEmpty() ? "legacy plan" : profiles)
          + " · " + steps.size() + " steps");
        return new View(steps, ranks, legacyHuts, profileHuts, exclusions, overrides, notes.stream().limit(8).toList());
    }

    private static Set<Profile> select(final List<GrowthDirector.ResolvedStep> legacy, final GrowthProfileSettings.Selection selection,
      final Map<ResourceLocation, Profile> available, final List<String> notes, final boolean adaptive)
    {
        final Set<Profile> selected = new LinkedHashSet<>();
        final var mode = selection.mode();
        if (mode == GrowthProfileSettings.Mode.DEFAULT || !adaptive && legacy.isEmpty() && mode != GrowthProfileSettings.Mode.REPLACE)
        {
            return selected;
        }
        for (final var wanted : selection.profiles())
        {
            final Profile profile = available.get(wanted);
            if (profile == null)
            {
                notes.add("Unavailable profile " + wanted);
            }
            else
            {
                selected.add(profile);
            }
        }
        if (!adaptive && mode == GrowthProfileSettings.Mode.EXTEND)
        {
            available.values().stream().filter(Profile::autoExtend).filter(profile -> !selected.contains(profile))
              .sorted(Comparator.comparing(Profile::id)).limit(GrowthProfileSettings.PROFILE_LIMIT - selected.size()).forEach(selected::add);
        }
        return selected;
    }

    private static List<Objective> merge(final Set<Profile> profiles, final Set<ResourceLocation> exclusions,
      final Map<ResourceLocation, GrowthProfileSettings.Override> overrides, final List<String> notes)
    {
        final Map<ResourceLocation, Objective> byId = new LinkedHashMap<>();
        final Map<Goal, Objective> byGoal = new LinkedHashMap<>();
        for (final Profile profile : profiles)
        {
            for (final Objective original : profile.objectives())
            {
                if (exclusions.contains(original.hut()))
                {
                    continue;
                }
                final var setting = overrides.get(original.hut());
                final int count = setting != null && original.level() == 0 && setting.cap() > 0
                  ? Math.min(setting.cap(), original.count()) : original.count();
                final int priority = setting != null && setting.priority() >= 0 ? setting.priority() : original.priority();
                final var next = new Objective(original.id(), original.profile(), original.hut(), original.name(), count, original.level(),
                  original.population(), priority, original.requirements(), original.packs(), original.region());
                final var previous = byId.putIfAbsent(next.id(), next);
                if (previous != null)
                {
                    if (!key(previous).equals(key(next)))
                    {
                        notes.add("Conflicting objective " + next.id() + " kept from " + previous.profile());
                    }
                    continue;
                }
                byGoal.merge(key(next), next, (first, second) -> first.population() < second.population()
                  || first.population() == second.population() && first.priority() >= second.priority() ? first : second);
            }
        }
        return byGoal.values().stream().sorted(Comparator.comparingInt(Objective::priority).reversed().thenComparing(Objective::id)).toList();
    }

    private static Goal key(final Objective objective)
    {
        return new Goal(objective.hut(), objective.count(), objective.level(), objective.requirements(), objective.packs(), objective.region());
    }

    static List<ResourceLocation> available(final IColony colony)
    {
        final Set<ResourceLocation> ids = new TreeSet<>(catalog.keySet());
        addonProfiles(colony, GrowthProfileSettings.Selection.IMPLICIT).forEach(profile -> ids.add(profile.id()));
        return List.copyOf(ids);
    }

    static void selectionChanged(final IColony colony)
    {
        CACHE.remove(colony);
        final var growth = GrowthDirector.active();
        if (growth != null && growth.colonyPlanning() != null)
        {
            growth.growthProfileChanged(colony);
        }
    }

    static void authorizationChanged()
    {
        CACHE.clear();
    }

    static void forget(final IColony colony)
    {
        CACHE.remove(colony);
        GrowthProfileSettings.forget(colony);
    }

    static void stopping()
    {
        CACHE.clear();
        ADDONS.clear();
        catalog = Map.of();
    }

    static List<String> status(final IColony colony)
    {
        final var growth = GrowthDirector.active();
        if (growth == null)
        {
            return List.of();
        }
        final View view = growth.growthProfileView(colony);
        final List<String> status = new ArrayList<>(view.status());
        view.overrides().entrySet().stream().filter(entry -> !entry.getValue().preferredPack().isBlank())
          .sorted(Map.Entry.comparingByKey()).limit(4).forEach(entry ->
            status.add(entry.getKey() + " · preferred schematic pack " + entry.getValue().preferredPack()));
        view.steps().stream().filter(step -> step.origin() != null).limit(8).forEach(step -> {
            final Objective objective = step.origin();
            final String reason = satisfied(colony, objective) ? "complete" : hold(colony, objective);
            status.add(objective.summary() + " · " + (reason == null ? "awaiting native feasibility review" : reason));
        });
        return List.copyOf(status);
    }

    static List<String> stylePacks(final IColony colony, final GrowthDirector.ResolvedStep step)
    {
        final var growth = GrowthDirector.active();
        final var packs = step.origin() == null ? List.<String>of() : step.origin().packs();
        if (growth == null)
        {
            return packs;
        }
        final var setting = growth.growthProfileView(colony).overrides().get(ColonyPlanning.id(step.hut()));
        if (setting == null || setting.preferredPack().isBlank() || !packs.isEmpty() && !packs.contains(setting.preferredPack()))
        {
            return packs;
        }
        final var preferred = new LinkedHashSet<String>();
        preferred.add(setting.preferredPack());
        preferred.addAll(packs);
        if (packs.isEmpty() && colony.getStructurePack() != null)
        {
            preferred.add(colony.getStructurePack());
        }
        return List.copyOf(preferred);
    }

    static Region region(final GrowthDirector.ResolvedStep step)
    {
        return step.origin() == null ? null : step.origin().region();
    }

    static int priority(final View view, final GrowthDirector.ResolvedStep step)
    {
        final var option = view.overrides().get(ColonyPlanning.id(step.hut()));
        return option != null && option.priority() >= 0 ? option.priority()
          : step.origin() == null ? DEFAULT_PRIORITY : step.origin().priority();
    }

    static GrowthDirector.ResolvedStep placementStep(final IColony colony, final Block hut, final ResourceLocation objective)
    {
        final var growth = GrowthDirector.active();
        if (growth == null)
        {
            return null;
        }
        return growth.planFor(colony).stream().filter(step -> step.hut() == hut && step.origin() != null && step.origin().id().equals(objective)
          && !satisfied(colony, step.origin())
          && hold(colony, step.origin()) == null).findFirst().orElse(null);
    }

    static boolean mayPlace(final IColony colony, final Block hut, final GrowthDirector.ResolvedStep intended)
    {
        final var growth = GrowthDirector.active();
        if (growth == null)
        {
            return intended.origin() == null;
        }
        final var view = growth.growthProfileView(colony);
        if (!mayAutoTarget(colony, hut, view))
        {
            return false;
        }
        final var origin = intended.origin();
        if (origin == null)
        {
            return legacyControls(hut, view);
        }
        return intended.hut() == hut && view.steps().stream().anyMatch(step -> origin.equals(step.origin()))
          && !satisfied(colony, origin) && hold(colony, origin) == null;
    }

    static boolean mayAutoTarget(final IColony colony, final Block hut)
    {
        final var growth = GrowthDirector.active();
        return growth == null || mayAutoTarget(colony, hut, growth.growthProfileView(colony));
    }

    private static boolean mayAutoTarget(final IColony colony, final Block hut, final View view)
    {
        final var key = ColonyPlanning.id(hut);
        final var option = view.overrides().get(key);
        return !view.exclusions().contains(key) && (option == null || option.cap() < 0
          || standing(colony, key, 0, null, List.of()) < option.cap());
    }

    static boolean mayLegacyTarget(final IColony colony, final Block hut)
    {
        final var growth = GrowthDirector.active();
        if (growth == null)
        {
            return true;
        }
        final var view = growth.growthProfileView(colony);
        return legacyControls(hut, view) && mayAutoTarget(colony, hut, view);
    }

    private static boolean legacyControls(final Block hut, final View view)
    {
        return view.legacyHuts().contains(hut) || !view.profileHuts().contains(hut);
    }

    static boolean mayUpgrade(final IColony colony, final IBuilding target)
    {
        final var growth = GrowthDirector.active();
        if (growth == null)
        {
            return true;
        }
        final var view = growth.growthProfileView(colony);
        final Block hut = target.getBuildingType().getBuildingBlock();
        if (view.exclusions().contains(ColonyPlanning.id(hut)))
        {
            return false;
        }
        if (!view.profileHuts().contains(hut))
        {
            return true;
        }
        if (view.steps().stream().anyMatch(step -> step.hut() == hut && step.origin() == null && step.targetLevel() > 0))
        {
            return true;
        }
        final var goals = view.steps().stream().filter(step -> step.hut() == hut && step.origin() != null && step.targetLevel() > 0
          && (step.origin().region() == null || step.origin().region().contains(target.getID()))).toList();
        final var pending = goals.stream().filter(step -> !satisfied(colony, step.origin())).toList();
        return pending.isEmpty() || pending.stream().anyMatch(step -> hold(colony, step.origin()) == null);
    }

    static String cycle(final Objective objective, final View view)
    {
        final Map<ResourceLocation, Objective> byHut = new LinkedHashMap<>();
        view.steps().stream().map(GrowthDirector.ResolvedStep::origin).filter(java.util.Objects::nonNull)
          .forEach(goal -> byHut.putIfAbsent(goal.hut(), goal));
        return cyclic(objective, byHut, new LinkedHashSet<>(), new LinkedHashSet<>(), 0)
          ? "circular construction prerequisites involving " + objective.hut() : null;
    }

    private static boolean cyclic(final Objective objective, final Map<ResourceLocation, Objective> byHut,
      final Set<ResourceLocation> path, final Set<ResourceLocation> visited, final int depth)
    {
        if (depth >= 16)
        {
            return false;
        }
        if (path.contains(objective.hut()))
        {
            return true;
        }
        if (!visited.add(objective.hut()))
        {
            return false;
        }
        path.add(objective.hut());
        try
        {
            for (final var group : objective.requirements())
            {
                if (group.size() != 1 || !(group.getFirst() instanceof BuildingNeed need))
                {
                    continue;
                }
                final var parent = byHut.get(need.hut());
                if (parent != null && cyclic(parent, byHut, path, visited, depth + 1))
                {
                    return true;
                }
            }
            return false;
        }
        finally
        {
            path.remove(objective.hut());
        }
    }

    static GrowthDirector.ResolvedStep preferredLevelStep(final IColony colony, final Block hut)
    {
        final var growth = GrowthDirector.active();
        return growth == null ? null : growth.planFor(colony).stream().filter(step -> step.hut() == hut && step.origin() != null
          && step.targetLevel() > 0 && !satisfied(colony, step.origin())).findFirst().orElse(null);
    }

    static boolean excluded(final IColony colony, final ResourceLocation hut)
    {
        final var growth = GrowthDirector.active();
        return growth != null && growth.growthProfileView(colony).exclusions().contains(hut);
    }

    static boolean satisfied(final IColony colony, final Objective goal)
    {
        return standing(colony, goal.hut(), goal.level(), goal.region(), goal.packs()) >= goal.count();
    }

    static int standing(final IColony colony, final ResourceLocation hut, final int level, final Region region, final List<String> packs)
    {
        return (int) colony.getServerBuildingManager().getBuildings().values().stream()
          .filter(building -> ColonyPlanning.id(building.getBuildingType().getBuildingBlock()).equals(hut) && building.getBuildingLevel() >= level
            && (region == null || region.contains(building.getID())) && (packs.isEmpty() || packs.contains(building.getStructurePack())))
          .filter(building -> !UpgradeDirector.tornDown(building)).limit(512).count();
    }

    static String hold(final IColony colony, final Objective goal)
    {
        if (colony.getCitizenManager().getCurrentCitizenCount() < goal.population())
        {
            return "requires " + goal.population() + " citizens";
        }
        if (!goal.packs().isEmpty() && goal.packs().stream().noneMatch(pack -> StructurePacks.getStructurePack(pack) != null))
        {
            return "none of its schematic packs are installed";
        }
        final String missing = firstMissing(goal.requirements(), requirement -> missing(colony, requirement));
        final var growth = GrowthDirector.active();
        if (missing != null && growth != null)
        {
            final String circular = cycle(goal, growth.growthProfileView(colony));
            if (circular != null)
            {
                return circular + " · " + missing;
            }
        }
        return missing;
    }

    static String firstMissing(final List<List<Requirement>> requirements, final java.util.function.Function<Requirement, String> inspect)
    {
        for (final var group : requirements)
        {
            final List<String> reasons = new ArrayList<>();
            for (final Requirement option : group)
            {
                final String reason = inspect.apply(option);
                if (reason == null)
                {
                    reasons.clear();
                    break;
                }
                reasons.add(reason);
            }
            if (!reasons.isEmpty())
            {
                return String.join(" or ", reasons);
            }
        }
        return null;
    }

    private static String missing(final IColony colony, final Requirement requirement)
    {
        return switch (requirement)
        {
            case BuildingNeed need -> standing(colony, need.hut(), need.level(), null, List.of()) < need.count()
              ? "requires " + need.count() + " " + need.hut() + " at level " + need.level() : null;
            case ResearchNeed need -> {
                final var research = colony.getResearchManager().getResearchTree().getResearch(need.branch(), need.research());
                if (research != null && research.getState() == ResearchState.FINISHED)
                {
                    yield null;
                }
                yield IGlobalResearchTree.getInstance().getResearch(need.branch(), need.research()) == null
                  ? "research " + need.research() + " is unavailable" : "requires completed research " + need.research();
            }
            case ResourceNeed need -> {
                final var growth = GrowthDirector.active();
                final var planner = growth == null ? null : growth.colonyPlanning();
                final var economy = planner == null ? null : planner.economy();
                final var item = BuiltInRegistries.ITEM.getOptional(need.item()).orElse(null);
                yield economy != null && item != null && economy.addonStock(colony, new ItemStack(item), null, null) >= need.count() ? null
                  : "requires " + need.count() + " unreserved " + need.item() + " in a completely observed Warehouse inventory";
            }
            case CapacityNeed need -> {
                final long actual = switch (need.kind())
                {
                    case "housing" -> colony.getServerBuildingManager().getBuildings().values().stream()
                      .filter(building -> building.getBuildingLevel() > 0 && !UpgradeDirector.tornDown(building))
                      .flatMap(building -> building.getModules(LivingBuildingModule.class).stream())
                      .mapToLong(module -> Math.max(0, module.getModuleMax() - module.getAssignedCitizen().size())).sum();
                    case "workers" -> colony.getCitizenManager().getCitizens().stream().filter(citizen -> WorkforceDirector.availableAdult(colony, citizen))
                      .limit(need.count()).count();
                    case "road" -> colony.getWorld() instanceof ServerLevel level ? ColonyGrounds.get(level).roads(colony.getID()).size() : 0;
                    default -> 0;
                };
                yield actual >= need.count() ? null : "requires " + need.count() + " " + switch (need.kind())
                {
                    case "housing" -> "free residence beds";
                    case "workers" -> "available adult workers";
                    default -> "recorded roads";
                };
            }
        };
    }
}
