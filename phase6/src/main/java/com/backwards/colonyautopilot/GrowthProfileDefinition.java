// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.minecolonies.api.blocks.ModBlocks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

final class GrowthProfileDefinition
{
    static final int MAX_BYTES = 65_536;
    private static final int MAX_OBJECTIVES = 64;
    private static final Gson JSON = new Gson();

    private GrowthProfileDefinition() {}

    static ResourceLocation id(final String text)
    {
        final int colon = text == null ? -1 : text.indexOf(':');
        return colon < 1 || colon == text.length() - 1 || text.length() > 192 ? null : ResourceLocation.tryParse(text);
    }

    static GrowthProfiles.Profile parse(final String json, final ResourceLocation expected,
      final Function<String, RegisteredHuts.Resolution> buildings, final Predicate<String> installed,
      final Function<String, String> version)
    {
        if (json == null || json.length() > MAX_BYTES)
        {
            throw new IllegalArgumentException("Growth profile is missing or too large");
        }
        final var root = JSON.fromJson(json, JsonObject.class);
        if (root == null || integer(root, "schemaVersion", 0, 1, 1) != 1)
        {
            throw new IllegalArgumentException("Growth profile requires schemaVersion 1");
        }
        keys(root, Set.of("schemaVersion", "id", "name", "autoExtend", "requiresMods", "requiresVersions", "minimumApi", "objectives", "excludes"));
        final var id = requiredId(root, "id");
        if (expected != null && !expected.equals(id))
        {
            throw new IllegalArgumentException("Profile ID must equal " + expected);
        }
        for (final JsonElement mod : array(root, "requiresMods", 16))
        {
            final String name = string(mod, "requiresMods");
            if (!name.matches("[a-z][a-z0-9_]{1,63}") || !installed.test(name))
            {
                throw new IllegalArgumentException("Unavailable required mod " + name);
            }
        }
        final int minimumApi = integer(root, "minimumApi", 1, 1, Integer.MAX_VALUE);
        if (minimumApi > AddonApi.VERSION)
        {
            throw new IllegalArgumentException("Growth profile requires Autopilot API " + minimumApi);
        }
        if (root.has("requiresVersions"))
        {
            final var versions = root.getAsJsonObject("requiresVersions");
            if (versions.size() > 16)
            {
                throw new IllegalArgumentException("At most 16 required mod versions are supported");
            }
            for (final var entry : versions.entrySet())
            {
                final String mod = entry.getKey();
                final var required = string(entry.getValue(), mod);
                if (!mod.matches("[a-z][a-z0-9_]{1,63}") || required.isBlank() || !required.equals(version.apply(mod)))
                {
                    throw new IllegalArgumentException("Unavailable required version " + mod + " " + required);
                }
            }
        }
        final Set<ResourceLocation> exclusions = new LinkedHashSet<>();
        for (final JsonElement entry : array(root, "excludes", MAX_OBJECTIVES))
        {
            try
            {
                exclusions.add(hut(string(entry, "excludes"), buildings));
            }
            catch (final RuntimeException error)
            {
                warn(id, error);
            }
        }
        final boolean automatic = root.has("autoExtend") && bool(root.get("autoExtend"), "autoExtend");
        final var goals = new LinkedHashMap<ResourceLocation, GrowthProfiles.Objective>();
        for (final JsonElement entry : array(root, "objectives", MAX_OBJECTIVES))
        {
            try
            {
                final var objective = objective(id, entry.getAsJsonObject(), buildings);
                if (goals.putIfAbsent(objective.id(), objective) != null)
                {
                    throw new IllegalArgumentException("Duplicate objective " + objective.id());
                }
            }
            catch (final RuntimeException error)
            {
                warn(id, error);
            }
        }
        if (goals.isEmpty() && exclusions.isEmpty())
        {
            throw new IllegalArgumentException("No valid objectives or exclusions");
        }
        return new GrowthProfiles.Profile(id, string(root, "name", id.toString()), automatic, exclusions, List.copyOf(goals.values()));
    }

    private static GrowthProfiles.Objective objective(final ResourceLocation profile, final JsonObject row,
      final Function<String, RegisteredHuts.Resolution> buildings)
    {
        keys(row, Set.of("id", "hut", "name", "targetCount", "targetLevel", "population", "priority", "allOf", "preferredPacks", "fallbackPacks", "region"));
        final var id = requiredId(row, "id");
        if (!id.getNamespace().equals(profile.getNamespace()))
        {
            throw new IllegalArgumentException("Objective IDs must use the profile namespace");
        }
        final var block = hut(string(row, "hut", null), buildings);
        final int count = integer(row, "targetCount", 1, 1, 256);
        final int level = integer(row, "targetLevel", 0, 0, 5);
        if (level > 0 && count != 1)
        {
            throw new IllegalArgumentException("Level objectives target one hut; use a separate count objective");
        }
        final var packs = new LinkedHashSet<String>();
        for (final String key : List.of("preferredPacks", "fallbackPacks"))
        {
            for (final JsonElement entry : array(row, key, 8))
            {
                final String name = string(entry, key);
                if (name.isBlank())
                {
                    throw new IllegalArgumentException("Schematic pack names cannot be blank");
                }
                packs.add(name);
            }
        }
        if (level > 0 && !packs.isEmpty())
        {
            throw new IllegalArgumentException("Native upgrades use the existing hut style");
        }
        final GrowthProfiles.Region region;
        if (row.has("region"))
        {
            final var rectangle = row.getAsJsonObject("region");
            keys(rectangle, Set.of("minX", "minZ", "maxX", "maxZ"));
            if (rectangle.size() != 4)
            {
                throw new IllegalArgumentException("A region requires minX, minZ, maxX and maxZ");
            }
            region = new GrowthProfiles.Region(coordinate(rectangle, "minX"), coordinate(rectangle, "minZ"),
              coordinate(rectangle, "maxX"), coordinate(rectangle, "maxZ"));
        }
        else
        {
            region = null;
        }
        final List<List<GrowthProfiles.Requirement>> requirements = new ArrayList<>();
        for (final JsonElement group : array(row, "allOf", 12))
        {
            if (group instanceof JsonArray alternatives)
            {
                if (alternatives.isEmpty() || alternatives.size() > 6)
                {
                    throw new IllegalArgumentException("A prerequisite permits one through six alternatives");
                }
                requirements.add(alternatives.asList().stream().map(option -> requirement(option.getAsJsonObject(), buildings)).toList());
            }
            else
            {
                requirements.add(List.of(requirement(group.getAsJsonObject(), buildings)));
            }
        }
        return new GrowthProfiles.Objective(id, profile, block, string(row, "name", id.toString()), count, level,
          integer(row, "population", 0, 0, 512), integer(row, "priority", 50, 0, 100), requirements, List.copyOf(packs), region);
    }

    private static GrowthProfiles.Requirement requirement(final JsonObject row, final Function<String, RegisteredHuts.Resolution> buildings)
    {
        final String type = string(row, "type", "");
        return switch (type)
        {
            case "research" -> {
                keys(row, Set.of("type", "branch", "research"));
                yield new GrowthProfiles.ResearchNeed(requiredId(row, "branch"), requiredId(row, "research"));
            }
            case "building" -> {
                keys(row, Set.of("type", "hut", "level", "count"));
                yield new GrowthProfiles.BuildingNeed(hut(string(row, "hut", null), buildings),
                  integer(row, "level", 1, 1, 5), integer(row, "count", 1, 1, 256));
            }
            case "resource" -> {
                keys(row, Set.of("type", "item", "count"));
                final var item = requiredId(row, "item");
                if (!BuiltInRegistries.ITEM.containsKey(item))
                {
                    throw new IllegalArgumentException("Unavailable item " + item);
                }
                yield new GrowthProfiles.ResourceNeed(item, integer(row, "count", 1, 1, 4096));
            }
            case "workers", "housing", "road" -> {
                keys(row, Set.of("type", "count"));
                yield new GrowthProfiles.CapacityNeed(type, integer(row, "count", 1, 1, 512));
            }
            default -> throw new IllegalArgumentException("Unsupported prerequisite " + type);
        };
    }

    private static int coordinate(final JsonObject row, final String field)
    {
        return integer(row, field, 0, -30_000_000, 30_000_000);
    }

    private static ResourceLocation hut(final String input, final Function<String, RegisteredHuts.Resolution> buildings)
    {
        if (id(input) == null)
        {
            throw new IllegalArgumentException("Hut ID must be namespaced");
        }
        final var result = buildings.apply(input);
        if (!result.accepted() || result.block() == ModBlocks.blockHutBarracksTower)
        {
            throw new IllegalArgumentException("Hut " + input + " is unavailable or linked to a parent building");
        }
        return ColonyPlanning.id(result.block());
    }

    private static ResourceLocation requiredId(final JsonObject row, final String key)
    {
        final var value = id(string(row, key, null));
        if (value == null)
        {
            throw new IllegalArgumentException(key + " must be a namespaced ID");
        }
        return value;
    }

    private static void keys(final JsonObject row, final Set<String> known)
    {
        for (final var actual : row.keySet())
        {
            if (!known.contains(actual))
            {
                throw new IllegalArgumentException("Unknown growth profile field " + actual);
            }
        }
    }

    private static String string(final JsonObject row, final String key, final String fallback)
    {
        return row.has(key) ? string(row.get(key), key) : fallback;
    }

    private static String string(final JsonElement value, final String key)
    {
        if (!(value instanceof JsonPrimitive primitive) || !primitive.isString() || primitive.getAsString().length() > 192)
        {
            throw new IllegalArgumentException(key + " must be a string of up to 192 characters");
        }
        return primitive.getAsString();
    }

    private static boolean bool(final JsonElement value, final String key)
    {
        if (!(value instanceof JsonPrimitive primitive) || !primitive.isBoolean())
        {
            throw new IllegalArgumentException(key + " must be true or false");
        }
        return primitive.getAsBoolean();
    }

    private static int integer(final JsonObject row, final String key, final int fallback, final int min, final int max)
    {
        if (!row.has(key))
        {
            return fallback;
        }
        if (!(row.get(key) instanceof JsonPrimitive primitive) || !primitive.isNumber())
        {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        try
        {
            final int value = primitive.getAsBigDecimal().intValueExact();
            if (value >= min && value <= max)
            {
                return value;
            }
        }
        catch (final ArithmeticException ignored)
        {
        }
        throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
    }

    private static List<JsonElement> array(final JsonObject row, final String key, final int max)
    {
        if (!row.has(key))
        {
            return List.of();
        }
        if (!(row.get(key) instanceof JsonArray array) || array.size() > max)
        {
            throw new IllegalArgumentException(key + " must be an array with at most " + max + " entries");
        }
        return array.asList();
    }

    private static void warn(final ResourceLocation id, final RuntimeException error)
    {
        ColonyAutopilot.LOGGER.warn("Ignored growth objective or exclusion in {} ({})", id, error.getMessage());
    }
}
