// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.blocks.AbstractBlockHut;
import com.minecolonies.api.colony.buildings.registry.BuildingEntry;
import com.minecolonies.api.colony.buildings.registry.IBuildingRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;

/** Read-only resolution of native MineColonies building IDs and legacy growth-plan hut block IDs. */
final class RegisteredHuts
{
    record Resolution(AbstractBlockHut<?> block, String refusal)
    {
        boolean accepted() { return block != null; }
    }

    private RegisteredHuts() {}

    static Resolution resolve(final String identifier)
    {
        final var id = identifier == null ? null : ResourceLocation.tryParse(identifier);
        if (id == null || id.getPath().isBlank())
        {
            return new Resolution(null, "invalid building or hut block identifier");
        }
        final var registry = IBuildingRegistry.getInstance();
        final Block direct = BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
        final BuildingEntry named = registry.getOptional(id).orElse(null);
        // An existing explicit hut block always wins, preserving the legacy file's interpretation.
        final BuildingEntry entry = direct instanceof AbstractBlockHut<?> hut ? hut.getBuildingEntry() : named;
        if (entry == null || entry.getRegistryName() == null || registry.getOptional(entry.getRegistryName()).orElse(null) != entry)
        {
            return new Resolution(null, "no registered MineColonies building for that identifier");
        }
        if (!(entry.getBuildingBlock() instanceof AbstractBlockHut<?> hut) || hut.getBuildingEntry() != entry
              || (direct instanceof AbstractBlockHut<?> && direct != hut)
              || BuiltInRegistries.BLOCK.getOptional(BuiltInRegistries.BLOCK.getKey(hut)).orElse(null) != hut)
        {
            return new Resolution(null, "the native building has no compatible hut blueprint anchor");
        }
        return new Resolution(hut, null);
    }
}
