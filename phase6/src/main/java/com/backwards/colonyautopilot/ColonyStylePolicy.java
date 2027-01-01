package com.backwards.colonyautopilot;

import com.ldtteam.structurize.storage.StructurePackMeta;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;

import java.util.Objects;

final class ColonyStylePolicy
{
    private ColonyStylePolicy()
    {
    }

    static StructurePackMeta availablePack(final String name)
    {
        if (name == null || name.isBlank())
        {
            return null;
        }
        final StructurePackMeta pack = StructurePacks.getStructurePack(name);
        return pack == null || pack.isDisabled() ? null : pack;
    }

    static boolean matchesDefault(final IColony colony, final String name, final StructurePackMeta pack)
    {
        // The Town Hall's pack selector updates the colony field. Individual hut placements update only that hut.
        return pack != null && Objects.equals(name, colony.getStructurePack()) && availablePack(name) == pack;
    }

    static String recordedPackHold(final IBuilding building)
    {
        final String pack = building.getStructurePack();
        if (pack == null || pack.isBlank() || availablePack(pack) != null)
        {
            return null;
        }
        return "needs its recorded structure pack '" + pack + "' installed and enabled";
    }
}
