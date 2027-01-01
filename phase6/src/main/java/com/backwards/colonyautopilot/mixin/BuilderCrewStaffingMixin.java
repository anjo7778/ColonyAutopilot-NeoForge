// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.BuilderCrewPolicy;
import com.backwards.colonyautopilot.CourierTeamStaffing;
import com.backwards.colonyautopilot.DiningTeamStaffing;
import com.backwards.colonyautopilot.FarmTeamStaffing;
import com.backwards.colonyautopilot.ForesterTeamStaffing;
import com.backwards.colonyautopilot.HandcraftTeamStaffing;
import com.backwards.colonyautopilot.MetalSmelteryTeamStaffing;
import com.backwards.colonyautopilot.MineTeamStaffing;
import com.backwards.colonyautopilot.StoneSmelteryTeamStaffing;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = WorkerBuildingModule.class, remap = false)
abstract class BuilderCrewStaffingMixin implements FarmTeamStaffing.SavedRoster, ForesterTeamStaffing.SavedRoster,
    MineTeamStaffing.SavedRoster, StoneSmelteryTeamStaffing.SavedRoster, CourierTeamStaffing.SavedRoster,
    HandcraftTeamStaffing.SavedRoster, DiningTeamStaffing.SavedRoster, MetalSmelteryTeamStaffing.SavedRoster
{
    @Unique private static final String FARM_ROSTER = "colonyautopilot:farm_team_roster";
    @Unique private static final String FORESTER_ROSTER = "colonyautopilot:forester_team_roster";
    @Unique private static final String MINE_ROSTER = "colonyautopilot:mine_team_roster";
    @Unique private static final String STONE_SMELTERY_ROSTER = "colonyautopilot:stone_smeltery_team_roster";
    @Unique private static final String METAL_SMELTERY_ROSTER = "colonyautopilot:metal_smeltery_team_roster";
    @Unique private static final String COURIER_ROSTER = "colonyautopilot:courier_team_roster";
    @Unique private static final String HANDCRAFT_ROSTER = "colonyautopilot:handcraft_team_roster";
    @Unique private static final String DINING_ROSTER = "colonyautopilot:dining_team_roster";
    @Unique private boolean colonyautopilot$restoringResident;
    @Unique private boolean colonyautopilot$managedTeamRoster;

    @Inject(method = "getModuleMax", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$limitCrewSize(final CallbackInfoReturnable<Integer> result)
    {
        final int nativeLimit = result.getReturnValueI();
        final var workers = (WorkerBuildingModule) (Object) this;
        final int builderLimit = BuilderCrewPolicy.capacity(workers, nativeLimit, colonyautopilot$restoringResident);
        final int farmLimit = FarmTeamStaffing.capacity(workers, builderLimit, colonyautopilot$restoringResident);
        final int foresterLimit = ForesterTeamStaffing.capacity(workers, farmLimit, colonyautopilot$restoringResident);
        final int mineLimit = MineTeamStaffing.capacity(workers, foresterLimit, colonyautopilot$restoringResident);
        final int smelteryLimit = StoneSmelteryTeamStaffing.capacity(workers, mineLimit, colonyautopilot$restoringResident);
        final int metalLimit = MetalSmelteryTeamStaffing.capacity(workers, smelteryLimit, colonyautopilot$restoringResident);
        final int courierLimit = CourierTeamStaffing.capacity(workers, metalLimit, colonyautopilot$restoringResident);
        final int handcraftLimit = HandcraftTeamStaffing.capacity(workers, courierLimit, colonyautopilot$restoringResident);
        final int crewLimit = DiningTeamStaffing.capacity(workers, handcraftLimit, colonyautopilot$restoringResident);
        if (crewLimit != nativeLimit) { result.setReturnValue(crewLimit); }
    }

    @Override
    public boolean colonyautopilot$managedFarmRoster()
    {
        return colonyautopilot$managedTeamRoster;
    }

    @Override
    public boolean colonyautopilot$managedForesterRoster()
    {
        return colonyautopilot$managedTeamRoster;
    }

    @Override
    public boolean colonyautopilot$managedMineRoster()
    {
        return colonyautopilot$managedTeamRoster;
    }

    @Override
    public boolean colonyautopilot$managedStoneSmelteryRoster()
    {
        return colonyautopilot$managedTeamRoster;
    }

    @Override
    public boolean colonyautopilot$managedMetalSmelteryRoster()
    {
        return colonyautopilot$managedTeamRoster;
    }

    @Override
    public boolean colonyautopilot$managedCourierRoster()
    {
        return colonyautopilot$managedTeamRoster;
    }

    @Override
    public boolean colonyautopilot$managedHandcraftRoster()
    {
        return colonyautopilot$managedTeamRoster;
    }

    @Override
    public boolean colonyautopilot$managedDiningRoster()
    {
        return colonyautopilot$managedTeamRoster;
    }

    @Unique
    private static String colonyautopilot$rosterKey(final WorkerBuildingModule workers)
    {
        if (FarmTeamStaffing.supported(workers.getBuilding(), workers)) { return FARM_ROSTER; }
        if (ForesterTeamStaffing.supported(workers.getBuilding(), workers)) { return FORESTER_ROSTER; }
        if (MineTeamStaffing.supported(workers.getBuilding(), workers)) { return MINE_ROSTER; }
        if (StoneSmelteryTeamStaffing.supported(workers.getBuilding(), workers)) { return STONE_SMELTERY_ROSTER; }
        if (MetalSmelteryTeamStaffing.supported(workers.getBuilding(), workers)) { return METAL_SMELTERY_ROSTER; }
        if (CourierTeamStaffing.supported(workers.getBuilding(), workers)) { return COURIER_ROSTER; }
        if (HandcraftTeamStaffing.supported(workers.getBuilding(), workers)) { return HANDCRAFT_ROSTER; }
        return DiningTeamStaffing.supported(workers.getBuilding(), workers) ? DINING_ROSTER : null;
    }

    @Inject(method = "deserializeNBT", at = @At("HEAD"))
    private void colonyautopilot$readTeamRoster(final HolderLookup.Provider registries, final CompoundTag tag, final CallbackInfo callback)
    {
        final String key = colonyautopilot$rosterKey((WorkerBuildingModule) (Object) this);
        colonyautopilot$managedTeamRoster = key != null && tag.getBoolean(key);
    }

    @Inject(method = "serializeNBT", at = @At("TAIL"))
    private void colonyautopilot$writeTeamRoster(final HolderLookup.Provider registries, final CompoundTag tag, final CallbackInfo callback)
    {
        if (!colonyautopilot$managedTeamRoster) { return; }
        final String key = colonyautopilot$rosterKey((WorkerBuildingModule) (Object) this);
        if (key != null) { tag.putBoolean(key, true); }
    }

    @WrapOperation(method = "deserializeNBT", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/colony/buildings/modules/WorkerBuildingModule;assignCitizen(Lcom/minecolonies/api/colony/ICitizenData;)Z"), require = 3)
    private boolean colonyautopilot$restoreNativeResident(final WorkerBuildingModule workers, final ICitizenData citizen,
      final Operation<Boolean> original)
    {
        colonyautopilot$restoringResident = true;
        try { return original.call(workers, citizen); }
        finally { colonyautopilot$restoringResident = false; }
    }

    @Inject(method = "assignCitizen", at = @At("RETURN"))
    private void colonyautopilot$recordCrewMembership(final ICitizenData citizen, final CallbackInfoReturnable<Boolean> result)
    {
        if (result.getReturnValueZ() && !colonyautopilot$restoringResident)
        {
            final var workers = (WorkerBuildingModule) (Object) this;
            BuilderCrewPolicy.assigned(workers);
            if (workers.getAssignedCitizen().size() > 1 && (FarmTeamStaffing.optionalHire(workers) || ForesterTeamStaffing.optionalHire(workers)
                  || MineTeamStaffing.optionalHire(workers) || StoneSmelteryTeamStaffing.optionalHire(workers)
                  || MetalSmelteryTeamStaffing.optionalHire(workers)
                  || CourierTeamStaffing.optionalHire(workers) || HandcraftTeamStaffing.optionalHire(workers)
                  || DiningTeamStaffing.optionalHire(workers)))
            {
                colonyautopilot$managedTeamRoster = true;
            }
        }
    }
}
