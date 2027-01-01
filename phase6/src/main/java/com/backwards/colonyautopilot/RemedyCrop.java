// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkFarmer;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent.BreakEvent;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import java.util.List;

/** A single irrigated remedy crop tended in passing by a working Farmer.
 * No path changes, replacement of existing crops, forced growth or virtual yields. */
final class RemedyCrop {
    private static final String PLOT = "colonyautopilot:remedy_soil";
    private static final String SEED = "colonyautopilot:remedy_seed_field";
    private static final String ORDER = "Farmer remedy planting";
    private static final String NEXT_SEED = "colonyautopilot:next_remedy_seed";
    private static final String REVIEW = "colonyautopilot:next_remedy_review";
    private RemedyCrop() {}

    static void tend(ColonyEconomy economy, IColony colony, ServerLevel level) {
        var huts = colony.getServerBuildingManager().getBuildings().values();
        if (huts.size() > 128 || !AutopilotConfig.hutProcurement(colony)) { return; }
        var farms = huts.stream().filter(BuildingFarmer.class::isInstance).map(BuildingFarmer.class::cast).limit(2).toList();
        if (farms.size() != 1) { return; }
        var farm = farms.getFirst();
        if (farm.getAllAssignedCitizen().size() != 1 || !level.isLoaded(farm.getID())
              || !(level.getBlockEntity(farm.getID()) instanceof TileEntityRack base)) { return; }
        var person = farm.getAllAssignedCitizen().iterator().next();


        if (!(person.getJob() instanceof JobFarmer job) || !(job.getWorkerAI() instanceof EntityAIWorkFarmer ai)
              || !(person.getEntity().orElse(null) instanceof EntityCitizen actor) || actor.getCitizenAI() == null
              || actor.getCitizenAI().getState() != CitizenAIState.WORKING
              || !NativeFarmerDump.authorized(ai)) { return; }
        var fields = farm.getModule(BuildingModules.FARMER_FIELDS);
        if (fields.getOwnedExtensions().size() != 1 || !(fields.getOwnedExtensions().iterator().next() instanceof FarmField field)
              || !farm.getID().equals(field.getBuildingId()) || !NativeFarmerDump.seed(field).is(Items.POTATO)
              || !NativeFarmerDump.allowed(colony, level, field.getPosition())) { return; }
        var data = base.getPersistentData();
        var seed = new ItemStack(Items.CARROT);
        var origin = field.getPosition();
        if (fields.getCurrentExtension() == field && AutopilotConfig.live(colony, AutopilotConfig.RIPE_FIELD_PICKING)
              && pickRipe(colony, level, actor, ai, field)) { return; }
        if (person.getSaturation() < 8 || !AutopilotConfig.live(colony, AutopilotConfig.PAID_REMEDY_CROP) || !EarlyCitizenCare.reservesNativeRemedies(colony)
              || data.contains(SEED) && data.getLong(SEED) != origin.asLong()) { return; }
        var owner = HutPlacement.owner(colony, level);
        if (!colony.getPermissions().hasPermission(owner, Action.PLACE_BLOCKS)
              || !colony.getPermissions().hasPermission(owner, Action.BREAK_BLOCKS)) { return; }
        var warehouses = ColonyEconomy.registeredWarehouses(colony);
        if (warehouses.size() != 1 || !ResearchSupplyRequests.hasWarehouseCourier(colony)) { return; }
        var warehouse = warehouses.getFirst();
        if (!level.isLoaded(warehouse.getID()) || DashboardSiteSettings.protectedBuilding(colony, warehouse.getID())) { return; }
        var bag = person.getInventory();
        int carried = bagSlot(actor, false);
        BlockPos soil = data.contains(PLOT) ? BlockPos.of(data.getLong(PLOT)) : null;
        long now = level.getGameTime();
        // A delivered seed may have become an actual patient dose before the
        // farmer visited the rack. Recheck once per day and never stack orders.
        if (!data.contains(SEED) || soil == null && carried < 0 && now >= data.getLong(NEXT_SEED)
              && EmergencySupplies.count(farm, s -> s.is(Items.CARROT)) == 0) {
            if (data.getLong(REVIEW) > now && data.getLong(REVIEW) <= now + 600) { return; }
            data.putLong(REVIEW, now + 600);
            int reserve = EarlyCitizenCare.nativeRemedyReserve(colony, seed);
            if (reserve == 0 || colony.getStatisticsManager().getStatTotal(
                  com.minecolonies.api.util.constant.StatisticsConstants.CROPS_HARVESTED) < 64
                  || carried >= 0 || EmergencySupplies.count(farm, s -> s.is(Items.CARROT)) != 0
                  || farm.getOpenRequests(-1).stream().anyMatch(request -> request.getRequest() instanceof
                       com.minecolonies.api.colony.requestsystem.requestable.StackList list && ORDER.equals(list.getDescription()))) { return; }
            int free = economy.availableRecruitmentStock(colony).getOrDefault(ColonyEconomy.key(seed), 0);
            int space = ResearchSupplyRequests.freeRackSpace(colony, farm, seed, 1);
            var candidate = site(colony, level, field, null);
            if (free < 1 || space < 1 || candidate == null) {
                ColonyAutopilot.LOGGER.debug("Remedy crop waiting at {} free={} space={} site={}", farm.getID(), free, space, candidate);
                return;
            }
            var token = farm.createRequest(ResearchSupplyRequests.newRequest(List.of(seed), ORDER, 1, reserve), true);
            if (token != null) {
                data.putLong(SEED, origin.asLong());
                data.putLong(NEXT_SEED, now + 24000L);
                base.setChanged();
                ColonyAutopilot.LOGGER.debug("Remedy crop requested one paid carrot at {}", farm.getID());
            }
            return;
        }


        if (carried < 0 && soil == null && actor.blockPosition().distSqr(farm.getID()) <= 256
              && StockPolicyPickup.exportable(farm, seed) > 0) {
            var racks = new java.util.ArrayList<>(farm.getContainers());
            racks.add(farm.getID());
            for (var at : racks) {
                if (level.getBlockEntity(at) instanceof TileEntityRack rack && HutRecipeProcurement.inReach(level, actor, at)
                      && NativeDiningRations.deposit(rack.getInventory(), bag, seed)) {
                    rack.setChanged();
                    ColonyAutopilot.LOGGER.debug("Remedy crop farmer collected seed at {}", at);
                    return;
                }
            }
        }
        if (actor.blockPosition().distSqr(origin) > 225) { return; }
        if (soil == null) {
            int hoe = bagSlot(actor, true);
            if (carried < 0 || hoe < 0) { return; }
            soil = site(colony, level, field, actor);
            if (soil == null || !use(level, actor, soil, hoe) || !level.getBlockState(soil).is(Blocks.FARMLAND)) { return; }
            data.putLong(PLOT, soil.asLong());
            base.setChanged();
        }
        if (!edge(field, soil) || !NativeFarmerDump.allowed(colony, level, soil) || !level.getBlockState(soil).is(Blocks.FARMLAND)) { return; }
        BlockPos crop = soil.above();
        var state = level.getBlockState(crop);
        if (state.is(Blocks.CARROTS) && ((CropBlock)state.getBlock()).isMaxAge(state)
              && HutRecipeProcurement.inReach(level, actor, crop)
              && level.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)
              && EmergencySupplies.count(warehouse, s -> s.is(Items.CARROT)) < 40
              && !NeoForge.EVENT_BUS.post(new BreakEvent(level, crop, state, owner)).isCanceled()
              && level.getBlockState(crop) == state && NativeFarmerDump.authorized(ai)) {
            var drops = Block.getDrops(state, level, crop, null, actor, ItemStack.EMPTY);
            if (!level.destroyBlock(crop, false, actor)) { return; }
            for (var drop : drops) {
                var left = ItemHandlerHelper.insertItemStacked(bag, drop.copy(), false);
                if (!left.isEmpty()) { Block.popResource(level, crop, left); }
            }
            actor.swing(InteractionHand.MAIN_HAND);
            ColonyAutopilot.LOGGER.debug("Remedy crop harvested {} at {}", drops, crop);
            carried = bagSlot(actor, false);
        }
        if (carried >= 0 && level.getBlockState(crop).isAir() && HutRecipeProcurement.inReach(level, actor, soil)
              && use(level, actor, soil, carried)) {
            ColonyAutopilot.LOGGER.debug("Remedy crop planted at {}", crop);
        }
    }

    // Do not advance the native cursor or add to the native harvest statistic.
    // The normal harvest phase still has to pay for and perform its own work.
    private static boolean pickRipe(IColony colony, ServerLevel level, EntityCitizen actor, EntityAIWorkFarmer ai, FarmField field) {
        if (ai.getState() != AIWorkerState.FARMER_HOE && ai.getState() != AIWorkerState.FARMER_PLANT
              || !level.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS) || bagSlot(actor, true) < 0) { return false; }
        var center = field.getPosition();
        var at = actor.blockPosition();
        if (at.distSqr(center) > 144 || Math.abs(at.getY() - center.getY()) > 2) { return false; }
        var bag = actor.getCitizenData().getInventory();
        int count = 0;
        for (int i = 0; i < bag.getSlots(); i++) {
            if (bag.getStackInSlot(i).is(Items.POTATO)) { count += bag.getStackInSlot(i).getCount(); }
        }
        if (count >= 112 || !ItemHandlerHelper.insertItemStacked(bag, new ItemStack(Items.POTATO, 6), true).isEmpty()) { return false; }
        int west = field.getRadius(Direction.WEST), east = field.getRadius(Direction.EAST);
        int north = field.getRadius(Direction.NORTH), south = field.getRadius(Direction.SOUTH);
        if (west < 0 || east < 0 || north < 0 || south < 0 || west > 8 || east > 8 || north > 8 || south > 8) { return false; }
        var owner = HutPlacement.owner(colony, level);
        if (!colony.getPermissions().hasPermission(owner, Action.PLACE_BLOCKS)
              || !colony.getPermissions().hasPermission(owner, Action.BREAK_BLOCKS)) { return false; }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                var crop = new BlockPos(at.getX() + dx, center.getY(), at.getZ() + dz);
                if (crop.getX() < center.getX() - west || crop.getX() > center.getX() + east
                      || crop.getZ() < center.getZ() - north || crop.getZ() > center.getZ() + south || !level.isLoaded(crop)) { continue; }
                var state = level.getBlockState(crop);
                var soil = crop.below();
                if (!state.is(Blocks.POTATOES) || !((CropBlock)state.getBlock()).isMaxAge(state)
                      || !level.getBlockState(soil).is(Blocks.FARMLAND) || !HutRecipeProcurement.inReach(level, actor, crop)
                      || actor.getEyePosition().distanceToSqr(Vec3.atCenterOf(soil)) > 13 || !NativeFarmerDump.allowed(colony, level, crop)
                      || !NativeFarmerDump.allowed(colony, level, soil)) { continue; }
                var kitchens = colony.getServerBuildingManager().getBuildings().values().stream()
                      .filter(BuildingCook.class::isInstance).limit(2).toList();
                if (kitchens.size() != 1 || !level.isLoaded(kitchens.getFirst().getID())
                      || DashboardSiteSettings.protectedBuilding(colony, kitchens.getFirst().getID())
                      || EmergencySupplies.count(kitchens.getFirst(), s -> s.is(Items.BAKED_POTATO) || s.is(Items.BREAD))
                         >= 2 * colony.getCitizenManager().getCurrentCitizenCount()) { return false; }
                if (NeoForge.EVENT_BUS.post(new BreakEvent(level, crop, state, owner)).isCanceled()
                      || level.getBlockState(crop) != state || !NativeFarmerDump.authorized(ai)) { return false; }
                var drops = Block.getDrops(state, level, crop, null, actor, ItemStack.EMPTY);
                if (drops.stream().noneMatch(s -> s.is(Items.POTATO) && SupplyAcquisitions.plain(s) && s.getCount() > 0)
                      || !level.destroyBlock(crop, false, actor)) { return false; }
                for (var drop : drops) {
                    var left = ItemHandlerHelper.insertItemStacked(bag, drop.copy(), false);
                    if (!left.isEmpty()) { Block.popResource(level, crop, left); }
                }
                actor.swing(InteractionHand.MAIN_HAND);
                for (int i = 0; i < bag.getSlots(); i++) {
                    if (bag.getStackInSlot(i).is(Items.POTATO) && SupplyAcquisitions.plain(bag.getStackInSlot(i))
                          && level.getBlockState(crop).isAir() && HutRecipeProcurement.inReach(level, actor, soil)) {
                        boolean planted = use(level, actor, soil, i);
                        ColonyAutopilot.LOGGER.debug("Farmer picked ripe potato at {} drops={} replanted={}", crop, drops, planted);
                        break;
                    }
                }
                return true;
            }
        }
        return false;
    }

    private static int bagSlot(AbstractEntityCitizen actor, boolean tool) {
        var bag = actor.getCitizenData().getInventory();
        for (int i = 0; i < bag.getSlots(); i++) {
            var item = bag.getStackInSlot(i);
            if (tool ? item.getItem() instanceof HoeItem && item.getDamageValue() + 1 < item.getMaxDamage()
                     : item.is(Items.CARROT) && SupplyAcquisitions.plain(item)) { return i; }
        }
        return -1;
    }

    private static boolean use(ServerLevel level, AbstractEntityCitizen actor, BlockPos soil, int slot) {
        var owner = HutPlacement.owner(actor.getCitizenData().getColony(), level);
        var bag = actor.getCitizenData().getInventory();
        var old = owner.getMainHandItem();
        try {
            owner.setItemInHand(InteractionHand.MAIN_HAND, bag.getStackInSlot(slot).copy());
            var result = owner.gameMode.useItemOn(owner, level, owner.getMainHandItem(), InteractionHand.MAIN_HAND,
                  new BlockHitResult(Vec3.atCenterOf(soil).add(0, .49, 0), Direction.UP, soil, false));
            bag.setStackInSlot(slot, owner.getMainHandItem().copy());
            return result.consumesAction();
        } finally {
            owner.setItemInHand(InteractionHand.MAIN_HAND, old);
        }
    }

    private static boolean edge(FarmField field, BlockPos soil) {
        var center = field.getPosition().below();
        for (var side : Direction.Plane.HORIZONTAL) {
            if (center.relative(side, field.getRadius(side) + 1).equals(soil)) { return true; }
        }
        return false;
    }

    private static BlockPos site(IColony colony, ServerLevel level, FarmField field, AbstractEntityCitizen actor) {
        for (var side : Direction.Plane.HORIZONTAL) {
            int radius = field.getRadius(side);
            if (radius < 2 || radius > 8) { continue; }
            var water = field.getPosition().below().relative(side, radius);
            var soil = water.relative(side);
            if (!NativeFarmerDump.allowed(colony, level, soil) || !level.isLoaded(water)
                  || !level.getBlockState(water).is(Blocks.WATER) || !level.getBlockState(soil.above()).isAir()
                  || !level.getBlockState(soil.above(2)).isAir() || !level.canSeeSky(soil.above())
                  || !level.getBlockState(soil).is(Blocks.GRASS_BLOCK) && !level.getBlockState(soil).is(Blocks.DIRT)
                  || actor != null && !HutRecipeProcurement.inReach(level, actor, soil)) { continue; }
            return soil;
        }
        return null;
    }
}
