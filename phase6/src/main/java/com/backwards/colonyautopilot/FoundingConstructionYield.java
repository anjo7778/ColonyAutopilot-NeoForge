// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** Saves one managed founding order while its alternative housing dependency is established. */
final class FoundingConstructionYield {
    static final String KEY="colonyautopilot:founding_construction_yield";
    private FoundingConstructionYield() {}

    static boolean held(IColony colony,BlockPos site){
        var tile=colony.getWorld()==null?null:colony.getWorld().getBlockEntity(site);
        return tile!=null && tile.getPersistentData().getCompound(KEY).contains("order");
    }

    static void review(IColony colony,ServerLevel level,ColonyPlanning planning,GrowthDirector growth){
        if(!AdaptiveDevelopment.enabled(colony) || !AutopilotConfig.hutProcurement(colony)){return;}
        for(var building:colony.getServerBuildingManager().getBuildings().values().stream().limit(64).toList()){
            if(held(colony,building.getID())){resume(colony,level,building);}
        }
        if(!HutRecipeProcurement.withoutWarehouse(colony)){return;}
        var material=HutRecipeProcurement.materialWorkshopDemand(colony,level.getGameTime());
        if(material==null || !StrategicGovernor.mayDispatch(colony,StrategicPolicy.Category.PLACEMENT)){return;}
        // A held Residence must not block a subsequent Tavern from releasing the
        // Builder for the actual research/workshop prerequisite in the planner.
        var dependency=planning.current(colony).stream().filter(f->f.decision().state()==DependencyResolver.State.ACTION)
            .map(f->f.decision().action()).filter(ResearchPlanning.Place.class::isInstance).map(ResearchPlanning.Place.class::cast)
            .map(p->net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(p.hut()))
            .filter(block->block==ModBlocks.blockHutTavern || block==ModBlocks.blockHutUniversity || material.alternatives().contains(block))
            .filter(block->ColonyPlanning.unlocked(colony,block,1)
                && StrategicGovernor.permits(colony,StrategicGovernor.placement(colony,block))
                && growth.prerequisitePlacementHold(colony,level,block)==null).findFirst().orElse(null);
        if(dependency==null){return;}
        for(var order:colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class)){
            var home=colony.getServerBuildingManager().getBuilding(order.getLocation());
            if(home==null || (home.getBuildingType().getBuildingBlock()!=ModBlocks.blockHutHome && home.getBuildingType().getBuildingBlock()!=ModBlocks.blockHutTavern)
                || home.getBuildingType().getBuildingBlock()==dependency || home.getBuildingLevel()!=0
                || order.getWorkOrderType()!=WorkOrderType.BUILD || !StrategicGovernor.managedPlacement(colony,home.getID(),ColonyPlanning.id(home.getBuildingType().getBuildingBlock()))
                || DashboardSiteSettings.protectedBuilding(colony,home.getID())){continue;}
            if(!(colony.getServerBuildingManager().getBuilding(order.getClaimedBy()) instanceof BuildingBuilder crew) || crew.getManualMode()){continue;}
            observe(colony,level,home,crew,order);
            return;
        }
    }

    static void observe(IColony colony,ServerLevel level,IBuilding home,BuildingBuilder crew,WorkOrderBuilding order){
        if(DashboardSiteSettings.protectedBuilding(colony,home.getID()) || crew.getManualMode()
            || !StrategicGovernor.managedPlacement(colony,home.getID(),ColonyPlanning.id(home.getBuildingType().getBuildingBlock()))){return;}
        var tile=level.getBlockEntity(home.getID());
        if(tile==null){return;}
        var missing=new ListTag();
        for(var line:crew.getNeededResources().values()){
            if(line.getAmount()>line.getAvailable()+line.getAmountInDelivery()){
                var row=new CompoundTag();
                row.put("item",line.getItemStack().copyWithCount(1).save(level.registryAccess()));
                row.putInt("count",line.getAmount());missing.add(row);
            }
        }
        if(missing.isEmpty()){tile.getPersistentData().remove(KEY);tile.setChanged();return;}
        var state=tile.getPersistentData().getCompound(KEY);
        long now=level.getGameTime();
        if(!state.getList("missing",10).equals(missing) || now<state.getLong("since") || !state.contains("since")){
            state=new CompoundTag();state.putLong("since",now);state.put("missing",missing);
            tile.getPersistentData().put(KEY,state);tile.setChanged();return;
        }
        if(now-state.getLong("since")<1200 || state.contains("order")){return;}
        var saved=new CompoundTag();order.write(saved);
        state.put("order",saved);state.putLong("crew",crew.getID().asLong());
        state.putString("sitePack",home.getStructurePack());state.putString("sitePath",home.getBlueprintPath());tile.setChanged();
        // Native cancellation releases the assigned worker and requests, without deleting placed blocks or inventory.
        colony.getWorkManager().removeWorkOrder(order.getID());
        ColonyAutopilot.LOGGER.info("[{}] postponed managed housing {} for a verified founding prerequisite; saved native order {}",
            colony.getName(),home.getID(),order.getID());
    }

    static void resume(IColony colony,ServerLevel level,IBuilding building){
        var tile=level.getBlockEntity(building.getID());
        if(tile==null || DashboardSiteSettings.protectedBuilding(colony,building.getID())){return;}
        var state=tile.getPersistentData().getCompound(KEY);
        if(!state.contains("order")){return;}
        var orders=colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class);
        if(building.getBuildingLevel()>0 || orders.stream().anyMatch(o->o.getLocation().equals(building.getID()))){
            tile.getPersistentData().remove(KEY);tile.setChanged();return;
        }
        if(!orders.isEmpty() || !ColonyPlanning.unlocked(colony,building.getBuildingType().getBuildingBlock(),1)
            || !GrowthProfiles.mayUpgrade(colony,building) || ColonyStylePolicy.recordedPackHold(building)!=null
            || !state.getString("sitePack").equals(building.getStructurePack()) || !state.getString("sitePath").equals(building.getBlueprintPath())
            || !StrategicGovernor.permits(colony,StrategicAction.upgrade(building.getID(),ColonyPlanning.id(building.getBuildingType().getBuildingBlock()),1))){return;}
        var crew=colony.getServerBuildingManager().getBuilding(BlockPos.of(state.getLong("crew")));
        var hall=colony.getServerBuildingManager().getTownHall();
        if(!(crew instanceof BuildingBuilder builder) || builder.getManualMode() || builder.getAllAssignedCitizen().isEmpty()){return;}
        for(var entry:state.getList("missing",10)){
            var row=(CompoundTag)entry;
            var item=ItemStack.parseOptional(level.registryAccess(),row.getCompound("item"));
            if(item.isEmpty()){return;}
            java.util.function.Predicate<ItemStack> matches=s->ItemStack.isSameItemSameComponents(item,s);
            int present=EmergencySupplies.count(crew,matches)+(hall==null || hall==crew?0:EmergencySupplies.count(hall,matches));
            if(present<row.getInt("count")){return;}
        }
        if(!BuilderCap.mayUpgrade(colony,level,true)){return;}
        var order=new WorkOrderBuilding();order.read(state.getCompound("order"),colony.getWorkManager());order.setColony(colony);
        order.setClaimedBy(BlockPos.ZERO);
        // Reuse the saved identity and exact blueprint; no second order or refund is created.
        if(colony.getWorkManager().getWorkOrder(order.getID())!=null){return;}
        colony.getWorkManager().addWorkOrder(order,false);
        if(colony.getWorkManager().getWorkOrder(order.getID())!=null){
            tile.getPersistentData().remove(KEY);tile.setChanged();
            ColonyAutopilot.LOGGER.info("[{}] resumed funded founding Residence order {}",colony.getName(),order.getID());
        }
    }
}
