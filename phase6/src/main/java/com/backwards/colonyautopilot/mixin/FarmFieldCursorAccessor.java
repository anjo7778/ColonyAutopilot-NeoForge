// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.minecolonies.api.colony.buildingextensions.IBuildingExtension.ExtensionId;
import com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = BuildingExtensionsModule.class, remap = false)
public interface FarmFieldCursorAccessor
{
    @Accessor("currentExtensionId")
    ExtensionId colonyautopilot$currentField();

    @Accessor("currentExtensionId")
    void colonyautopilot$setCurrentField(ExtensionId field);
}
