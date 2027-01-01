// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.modules.IBuildingModule;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.core.blocks.MinecoloniesCropBlock;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.items.ItemCrop;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.StemBlock;

import java.lang.reflect.Method;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Optional, read-only observations of Greenhouse Gardener's native climate service. */
final class GreenhouseReadiness
{
    private static final ResourceLocation GREENHOUSE = ResourceLocation.fromNamespaceAndPath("greenhousegardener", "greenhouse");
    private static final ResourceLocation HORTICULTURIST = ResourceLocation.fromNamespaceAndPath("greenhousegardener", "horticulturist");
    private static final String BIOME_MODULE = "com.deathfrog.greenhousegardener.core.colony.buildings.modules.GreenhouseBiomeModule";
    private static final int MAX_FIELDS = 64;

    private GreenhouseReadiness() {}

    static boolean supports(final IBuilding hut)
    {
        return GREENHOUSE.equals(hut.getBuildingType().getRegistryName());
    }

    static NativeWorkplaceReadiness.Reading inspect(final ServerLevel level, final IBuilding hut)
    {
        if (!supports(hut)) { return null; }
        if (!level.isLoaded(hut.getID())) { return held("greenhouse is unloaded"); }
        if (hut.getBuildingLevel() < 1 || UpgradeDirector.tornDown(hut)) { return held("greenhouse awaits native construction"); }
        final String style = ColonyStylePolicy.recordedPackHold(hut);
        if (style != null) { return held(style); }
        if (!ColonyPlanning.unlocked(hut.getColony(), hut.getBuildingType().getBuildingBlock(), hut.getBuildingLevel()))
        {
            return held("greenhouse is research-locked");
        }
        final var workers = hut.getAllAssignedCitizen().stream().limit(8)
          .filter(worker -> worker.getWorkBuilding() == hut && worker.getJob() != null
            && HORTICULTURIST.equals(worker.getJob().getJobRegistryEntry().getKey())).toList();
        if (workers.isEmpty()) { return held("needs an assigned native Horticulturist"); }
        if (workers.stream().noneMatch(worker -> SpecialistReadiness.activeWorker(level, worker) && worker.getSaturation() >= 6))
        {
            return held("needs an available, healthy and fed Horticulturist");
        }
        final var module = hut.getModules(IBuildingModule.class).stream().limit(64)
          .filter(candidate -> candidate.getClass().getName().equals(BIOME_MODULE)).findFirst().orElse(null);
        if (module == null) { return held("installed greenhouse climate API is unavailable; operation is unverified"); }
        try
        {
            final Api api = new Api(module.getClass());
            final int owned = (Integer) api.ownedCount.invoke(module);
            final int capacity = (Integer) api.capacity.invoke(module);
            if (owned == 0) { return held("needs a native greenhouse-owned field and Climate Control Hub (capacity " + capacity + ")"); }
            if (owned < 0 || capacity < 1 || owned > capacity || owned > MAX_FIELDS)
            {
                return held("native greenhouse field capacity needs review (" + owned + "/" + capacity + ")");
            }
            final var fields = hut.getColony().getServerBuildingManager().getBuildingExtensions(extension -> extension instanceof FarmField)
              .stream().limit(MAX_FIELDS + 1L).map(FarmField.class::cast).toList();
            if (fields.size() > MAX_FIELDS) { return held("colony field observation limit reached; greenhouse operation is unverified"); }
            final List<FarmField> selected = new ArrayList<>();
            for (final FarmField field : fields)
            {
                if ((Boolean) api.owned.invoke(module, field.getPosition())) { selected.add(field); }
            }
            if (selected.size() != owned) { return held("native greenhouse ownership includes an unavailable field"); }
            selected.sort(Comparator.comparing(FarmField::getPosition));
            int ready = 0;
            final List<String> holds = new ArrayList<>();
            for (final FarmField field : selected)
            {
                final String hold = fieldHold(level, hut, field, module, api);
                if (hold == null) { ready++; }
                else if (holds.size() < 2) { holds.add(field.getPosition().toShortString() + ": " + hold); }
            }
            final String status = "greenhouse fields ready " + ready + "/" + owned + " (capacity " + capacity + ")";
            return new NativeWorkplaceReadiness.Reading(ready == owned, status
              + (holds.isEmpty() ? "; native climate and Farmer requirements observed; harvest and meals need separate evidence"
                : "; " + String.join("; ", holds)));
        }
        catch (final ReflectiveOperationException | RuntimeException | LinkageError ignored)
        {
            return held("installed greenhouse climate API could not be verified; native settings were left intact");
        }
    }

    private static String fieldHold(final ServerLevel level, final IBuilding greenhouse, final FarmField field,
      final Object module, final Api api) throws ReflectiveOperationException
    {
        final BlockPos position = field.getPosition();
        if (!level.isLoaded(position) || !greenhouse.getColony().isCoordInColony(level, position)) { return "field is unloaded or outside this colony"; }
        if ((Boolean) api.otherOwner.invoke(module, position)) { return "field is owned by another greenhouse"; }
        if (!(Boolean) api.hub.invoke(module, position)) { return "needs its native Climate Control Hub"; }
        if ((Boolean) api.roofProblem.invoke(module, position)) { return "native roof inspection reports a problem"; }
        if (!(Boolean) api.recorded.invoke(module, position)) { return "awaits native climate conversion and roof inspection"; }
        if (!(Boolean) api.overlay.invoke(module, field)) { return "configured climate has no active native biome overlay"; }
        final int west = field.getRadius(Direction.WEST), east = field.getRadius(Direction.EAST);
        final int north = field.getRadius(Direction.NORTH), south = field.getRadius(Direction.SOUTH);
        if (west < 0 || east < 0 || north < 0 || south < 0 || west + (long) east > 64 || north + (long) south > 64)
        {
            return "native field footprint exceeds the supported observation bounds";
        }
        final Object assignment = api.assignment.invoke(module, position);
        if (assignment == null) { return "native climate assignment is unavailable"; }
        final Object climate = api.climate.newInstance(api.temperature.invoke(assignment), api.humidity.invoke(assignment));
        if (api.biomeFor.invoke(null, climate) == null) { return "native target climate has no registered reference biome"; }
        final Object footprint = api.directional.invoke(null, position, west, east, north, south);
        final Object rawApplied = api.applied.invoke(module);
        if (!(rawApplied instanceof Map<?, ?> applied)) { return "native climate overlay tracking is unavailable"; }
        // A recent maintenance day can describe an old assignment. Use the same
        // loaded-cell inspection as the Horticulturist, including its legitimate
        // tracked legacy cells. The unmodifiable view also rejects accidental writes.
        final Object overlay = api.checkOverlay.invoke(null, level, footprint, climate, java.util.Collections.unmodifiableMap(applied));
        if ((Integer) api.loadedCells.invoke(overlay) < 1 || (Boolean) api.unloaded.invoke(overlay))
        {
            return "the complete native climate footprint is not loaded";
        }
        if ((Integer) api.mismatches.invoke(overlay) != 0) { return "actual field biome does not yet match the selected climate"; }
        if ((Boolean) api.conditioning.invoke(module, level, position))
        {
            final long day = greenhouse.getColony().getDay();
            if (!(Boolean) api.active.invoke(module, position, day))
            {
                final int remaining = (Integer) api.remaining.invoke(module, position, day);
                return "native climate maintenance is overdue; reversion in " + Math.max(0, remaining) + " colony days";
            }
        }
        if (!field.isTaken()) { return "needs a native Farmer field assignment"; }
        final var farm = greenhouse.getColony().getServerBuildingManager().getBuilding(field.getBuildingId());
        if (!(farm instanceof BuildingFarmer farmer)) { return "needs a native Farmer field assignment"; }
        if (!level.isLoaded(farm.getID()) || farm.getBuildingLevel() < 1 || UpgradeDirector.tornDown(farm)) { return "assigned Farm is unavailable"; }
        if (field.getSeed().isEmpty()) { return "needs a selected and supplied seed"; }
        if (!(field.getSeed().getItem() instanceof BlockItem seed)
              || !(seed.getBlock() instanceof CropBlock || seed.getBlock() instanceof StemBlock || seed.getBlock() instanceof MinecoloniesCropBlock))
        {
            return "selected crop has no verified native Farmer planting and harvest path";
        }
        if (seed instanceof ItemCrop crop && !crop.canBePlantedIn(level.getBiome(position))) { return "selected crop needs a different effective climate"; }
        if (!NativeFarmTeams.observableCommissioningField(farmer, level, field)) { return "native field footprint, seed or access is unverified"; }
        final var hoe = new Tool(ModEquipmentTypes.hoe.get(), 0, farmer.getMaxEquipmentLevel());
        if (farmer.getAllAssignedCitizen().stream().noneMatch(worker -> worker.getWorkBuilding() == farmer
              && worker.getJob() instanceof JobFarmer && SpecialistReadiness.activeWorker(level, worker)
              && worker.getSaturation() >= 6 && ToolIncidents.hasTool(worker, hoe))) { return "needs an available Farmer with a compatible hoe"; }
        if (field.getFieldStage() != FarmField.Stage.PLANTED
              && EmergencySupplies.count(farmer, stack -> ItemStack.isSameItemSameComponents(stack, field.getSeed())) < 1)
        {
            return "Farmer needs the selected seed in real local stock";
        }
        return null;
    }

    private static NativeWorkplaceReadiness.Reading held(final String detail)
    {
        return new NativeWorkplaceReadiness.Reading(false, detail);
    }

    /** Resolve only the read methods of the observed optional module; no optional classes load when the mod is absent. */
    private static final class Api
    {
        final Method ownedCount, capacity, owned, otherOwner, hub, roofProblem, conditioning, recorded, overlay, active, remaining;
        final Method assignment, temperature, humidity, applied, directional, biomeFor, checkOverlay, loadedCells, unloaded, mismatches;
        final Constructor<?> climate;

        Api(final Class<?> type) throws ReflectiveOperationException
        {
            ownedCount = type.getMethod("getOwnedFieldCount");
            capacity = type.getMethod("getSupportedFieldCount");
            owned = type.getMethod("isOwned", BlockPos.class);
            otherOwner = type.getMethod("isOwnedByAnotherGreenhouse", BlockPos.class);
            hub = type.getMethod("hasClimateControlHub", BlockPos.class);
            roofProblem = type.getMethod("hasRoofProblem", BlockPos.class);
            conditioning = type.getMethod("requiresClimateConditioning", ServerLevel.class, BlockPos.class);
            recorded = type.getMethod("hasRecordedClimateWork", BlockPos.class);
            overlay = type.getMethod("hasTrackedOverlay", FarmField.class);
            active = type.getMethod("isFieldConditioningActiveForDay", BlockPos.class, long.class);
            remaining = type.getMethod("daysUntilMaintenanceReversion", BlockPos.class, long.class);
            assignment = type.getMethod("getAssignment", BlockPos.class);
            temperature = assignment.getReturnType().getMethod("temperature");
            humidity = assignment.getReturnType().getMethod("humidity");
            applied = type.getMethod("getAppliedBiomes");
            final String servicePackage = "com.deathfrog.greenhousegardener.core.world.biomeservice.";
            final Class<?> climateType = Class.forName(servicePackage + "GreenhouseClimate", false, type.getClassLoader());
            final Class<?> footprintType = Class.forName(servicePackage + "FieldBiomeFootprint", false, type.getClassLoader());
            final Class<?> service = Class.forName(servicePackage + "GreenhouseBiomeOverlayService", false, type.getClassLoader());
            climate = climateType.getConstructor(temperature.getReturnType(), humidity.getReturnType());
            directional = footprintType.getMethod("directional", BlockPos.class, int.class, int.class, int.class, int.class);
            biomeFor = service.getMethod("biomeFor", climateType);
            checkOverlay = service.getMethod("checkOverlay", ServerLevel.class, footprintType, climateType, Map.class);
            final Class<?> reading = checkOverlay.getReturnType();
            loadedCells = reading.getMethod("loadedCells");
            unloaded = reading.getMethod("hadUnloadedChunks");
            mismatches = reading.getMethod("mismatchedCells");
        }
    }
}
