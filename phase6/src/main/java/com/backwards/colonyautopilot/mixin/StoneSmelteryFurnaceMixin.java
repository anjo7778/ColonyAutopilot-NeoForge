// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeStoneSmelteryTeams;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mixin(value = FurnaceUserModule.class, remap = false)
abstract class StoneSmelteryFurnaceMixin implements NativeStoneSmelteryTeams.SavedFurnaces
{
    @Unique private static final String CREW_TAG = "colonyautopilot:stone_smeltery_furnaces";
    @Unique private final Map<BlockPos, UUID> colonyautopilot$furnaceOwners = new HashMap<>();

    @Override
    public Map<BlockPos, UUID> colonyautopilot$furnaceOwners()
    {
        return colonyautopilot$furnaceOwners;
    }

    @Inject(method = "deserializeNBT", at = @At("TAIL"))
    private void colonyautopilot$readFurnaceOwners(final HolderLookup.Provider registries, final CompoundTag root, final CallbackInfo callback)
    {
        colonyautopilot$furnaceOwners.clear();
        final ListTag records = root.getList(CREW_TAG, Tag.TAG_COMPOUND);
        for (int record = 0; record < Math.min(records.size(), NativeStoneSmelteryTeams.MAX_FURNACES); record++)
        {
            final CompoundTag entry = records.getCompound(record);
            if (entry.contains("position", Tag.TAG_LONG) && entry.hasUUID("worker"))
            {
                colonyautopilot$furnaceOwners.putIfAbsent(BlockPos.of(entry.getLong("position")), entry.getUUID("worker"));
            }
        }
    }

    @Inject(method = "serializeNBT", at = @At("TAIL"))
    private void colonyautopilot$writeFurnaceOwners(final HolderLookup.Provider registries, final CompoundTag root, final CallbackInfo callback)
    {
        if (colonyautopilot$furnaceOwners.isEmpty()) { return; }
        final var records = new ListTag();
        colonyautopilot$furnaceOwners.forEach((position, worker) -> {
            final var entry = new CompoundTag();
            entry.putLong("position", position.asLong());
            entry.putUUID("worker", worker);
            records.add(entry);
        });
        root.put(CREW_TAG, records);
    }
}
