// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** A startup source of white wool for bedding before a shepherd is available. */
final class FoundingWool {
    private FoundingWool(){}

    /** Exact unfunded bill products and their observed minimum wool stock. */
    record Demand(ItemStack product,int woolTarget){
        Demand{product=product.copyWithCount(1);}
    }

    /** Unpaid, transient intent only. Paid wool keeps the existing saved cargo receipt. */
    record Trip(IBuilding hall,BuildingBuilder builder,WorkOrderBuilding order,IJob<?> job,
        IBuilding workplace,java.util.List<Demand> demands,Sheep sheep){}

    static AbstractEntityCitizen equippedWorker(IColony colony,ServerLevel level,IBuilding hall,
        java.util.List<AbstractEntityCitizen> candidates,AbstractEntityCitizen fallback){
        return candidates.stream().filter(worker->worker.getCitizenData().getSaturation()>=8
            && !FoundingTimber.carrying(worker) && !HutRecipeProcurement.onDelivery(worker)
            && HutRecipeProcurement.mayFinishFoundingPickup(colony,level,hall,worker))
            .filter(worker->{
                var inventory=worker.getCitizenData().getInventory();
                for(int slot=0;slot<inventory.getSlots();slot++){if(inventory.getStackInSlot(slot).is(Items.SHEARS)){return true;}}
                return false;
            }).findFirst().orElse(fallback);
    }

    static String collect(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen helper){
        return collect(colony,level,hall,helper,null,java.util.List.of());
    }

    static String collectForBill(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen helper,
        BuildingBuilder builder,java.util.List<Demand> demands){
        return collect(colony,level,hall,helper,builder,demands);
    }

    private static String collect(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen helper,
        BuildingBuilder builder,java.util.List<Demand> demands){
        if(FoundingTimber.carrying(helper) || HutRecipeProcurement.onDelivery(helper)){return null;}
        var owner=HutPlacement.owner(colony,level);
        if(!colony.getPermissions().hasPermission(owner,Action.RIGHTCLICK_ENTITY)){return null;}
        var sheep=level.getEntitiesOfClass(Sheep.class,new AABB(hall.getID()).inflate(40,12,40),
            animal->animal.readyForShearing() && animal.getColor()==DyeColor.WHITE && !animal.hasCustomName() && !animal.isLeashed())
            .stream().filter(animal->eligibleSheep(colony,level,hall,animal))
            .min(java.util.Comparator.comparingDouble(helper::distanceToSqr)).orElse(null);
        if(sheep==null){return null;}
        var shears=shears(helper);
        if(shears.isEmpty()){
            var recovered=recoverUnusedShears(colony,level,helper);
            return recovered!=null?recovered:HutRecipeProcurement.obtainFoundingShears(colony,level,hall,helper);
        }
        Trip trip=null;
        if(builder!=null){
            if(!(builder.getWorkOrder() instanceof WorkOrderBuilding order)){return null;}
            var person=helper.getCitizenData();
            trip=new Trip(hall,builder,order,person.getJob(),person.getWorkBuilding(),java.util.List.copyOf(demands),sheep);
            if(!current(level,helper,trip)){return null;}
        }
        if(helper.distanceToSqr(sheep)>9 || !helper.hasLineOfSight(sheep)){
            if(trip==null){FoundingFood.walkToEntity(level,helper,sheep);}
            else{FoundingFood.walkForWool(level,helper,trip);}
            return "walking to shear a sheep for the Builder's bedding";
        }
        return shear(colony,level,helper,sheep,shears);
    }

    static boolean current(ServerLevel level,AbstractEntityCitizen helper,Trip trip){
        var person=helper.getCitizenData();
        if(person==null || !helper.isAlive() || helper.level()!=level || helper.getTarget()!=null || helper.isPassenger()
            || helper.isSleeping() || helper.getHealth()<helper.getMaxHealth()*0.8F || person.isChild() || person.isPaused()
            || person.isAsleep() || person.getSaturation()<8 || FoundingFood.nativeResting(helper)
            || person.getJob()!=trip.job() || person.getWorkBuilding()!=trip.workplace()
            || !FoundingFood.canPrepareFoundingFood(level,person) || CareerDirector.training(person)
            || FoundingTimber.carrying(helper) || HutRecipeProcurement.onDelivery(helper) || shears(helper).isEmpty()){return false;}
        var colony=person.getColony();
        if(colony==null || !AutopilotConfig.hutProcurement(colony) || !AutopilotConfig.live(colony,AutopilotConfig.GROWTH_ENABLED)
            || GovernorSettings.mode(colony)!=GovernorSettings.Mode.AUTO || !GovernorSettings.permits(colony,StrategicPolicy.Category.SPENDING)
            || !HutRecipeProcurement.withoutWarehouse(colony) || WorkforceDirector.protectedEmployment(colony,person)
            || ProviderMilitary.changeHold(person,com.backwards.colonyautopilot.api.MilitaryApi.CitizenOperation.ECONOMIC_WORK,null,trip.sheep().blockPosition())!=null
            || EmergencyDirector.active(colony,EmergencyDirector.Kind.DEFENSE) || EmergencyDirector.active(colony,EmergencyDirector.Kind.MEDICAL)){return false;}
        var hall=trip.hall();var builder=trip.builder();
        if(colony.getServerBuildingManager().getTownHall()!=hall || hall.isDeconstructed()
            || colony.getServerBuildingManager().getBuilding(builder.getID())!=builder || builder.isDeconstructed() || builder.getManualMode()
            || builder.getWorkOrder()!=trip.order() || colony.getWorkManager().getWorkOrder(trip.order().getID())!=trip.order()
            || !builder.getID().equals(trip.order().getClaimedBy())
            || !level.isLoaded(hall.getID()) || !level.isLoaded(builder.getID())
            || !(level.getBlockEntity(hall.getID()) instanceof com.minecolonies.core.tileentities.TileEntityRack)
            || DashboardSiteSettings.protectedBuilding(colony,hall.getID()) || DashboardSiteSettings.protectedBuilding(colony,builder.getID())
            || DashboardSiteSettings.protectedBuilding(colony,trip.order().getLocation())){return false;}
        var owner=HutPlacement.owner(colony,level);
        var plots=ProtectedZones.footprintsFor(colony);
        if(!colony.getPermissions().hasPermission(owner,Action.OPEN_CONTAINER)
            || !colony.getPermissions().hasPermission(owner,Action.RIGHTCLICK_BLOCK)
            || !colony.getPermissions().hasPermission(owner,Action.RIGHTCLICK_ENTITY)
            || !HutRecipeProcurement.allowed(colony,level,hall.getID(),null,plots)
            || !HutRecipeProcurement.allowed(colony,level,builder.getID(),null,plots)
            || !DistrictPlanning.claimedAnchor(colony,level,helper.blockPosition())
            || !eligibleSheep(colony,level,hall,trip.sheep())){return false;}
        int wool=EmergencySupplies.count(hall,item->item.is(Items.WHITE_WOOL));
        return trip.demands().stream().anyMatch(demand->wool<demand.woolTarget()
            && builder.getNeededResources().values().stream().anyMatch(line->{
                var product=demand.product();
                if(!ItemStack.isSameItemSameComponents(line.getItemStack(),product)){return false;}
                int local=EmergencySupplies.count(builder,item->ItemStack.isSameItemSameComponents(item,product));
                int ready=EmergencySupplies.count(hall,item->ItemStack.isSameItemSameComponents(item,product));
                return line.getAmount()-Math.max(local,line.getAvailable())-line.getAmountInDelivery()-ready>0;
            }));
    }

    static void finish(ServerLevel level,AbstractEntityCitizen helper,Trip trip){
        if(current(level,helper,trip) && helper.distanceToSqr(trip.sheep())<=9 && helper.hasLineOfSight(trip.sheep())){
            shear(helper.getCitizenData().getColony(),level,helper,trip.sheep(),shears(helper));
        }
    }

    private static ItemStack shears(AbstractEntityCitizen helper){
        var bag=helper.getCitizenData().getInventory();
        for(int i=0;i<bag.getSlots();i++){
            var item=bag.getStackInSlot(i);
            if(item.is(Items.SHEARS) && item.getDamageValue()<item.getMaxDamage()){return item;}
        }
        return ItemStack.EMPTY;
    }

    private static boolean eligibleSheep(IColony colony,ServerLevel level,IBuilding hall,Sheep sheep){
        if(!sheep.isAlive() || sheep.level()!=level || !sheep.readyForShearing() || sheep.getColor()!=DyeColor.WHITE
            || sheep.hasCustomName() || sheep.isLeashed() || !new AABB(hall.getID()).inflate(40,12,40).intersects(sheep.getBoundingBox())){return false;}
        var p=sheep.blockPosition();
        return DistrictPlanning.claimedAnchor(colony,level,p) && level.mayInteract(HutPlacement.owner(colony,level),p)
            && ProtectedZones.footprintsFor(colony).stream().noneMatch(plot->plot.intersects(p.getX(),p.getZ(),p.getX(),p.getZ()))
            && colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(hut->blocksShearing(colony,hut,p));
    }

    private static String shear(IColony colony,ServerLevel level,AbstractEntityCitizen helper,Sheep sheep,ItemStack shears){
        var owner=HutPlacement.owner(colony,level);
        var bag=helper.getCitizenData().getInventory();
        var api=(net.neoforged.neoforge.common.IShearable)sheep;
        var previous=owner.getMainHandItem();
        try{
            owner.setItemInHand(InteractionHand.MAIN_HAND,shears);
            if(NeoForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteract(owner,InteractionHand.MAIN_HAND,sheep)).isCanceled()
                || !api.isShearable(owner,shears,level,sheep.blockPosition())){return null;}
            var drops=api.onSheared(owner,shears,level,sheep.blockPosition());
            shears.hurtAndBreak(1,helper,EquipmentSlot.MAINHAND);
            int carried=0;
            for(var drop:drops){
                if(!drop.is(Items.WHITE_WOOL)){api.spawnShearedDrop(level,sheep.blockPosition(),drop);continue;}
                var excess=ItemHandlerHelper.insertItemStacked(bag,drop.copy(),false);
                carried+=drop.getCount()-excess.getCount();
                if(!excess.isEmpty()){api.spawnShearedDrop(level,sheep.blockPosition(),excess);}
            }
            if(carried>0){FoundingTimber.markCollectedSupply(helper,new ItemStack(Items.WHITE_WOOL,carried));}
            helper.swing(InteractionHand.MAIN_HAND);
            return "sheared a sheep and collected "+carried+" white wool for bedding";
        }finally{owner.setItemInHand(InteractionHand.MAIN_HAND,previous);}
    }

    private static boolean blocksShearing(IColony colony,IBuilding hut,net.minecraft.core.BlockPos position){
        if(!hut.isInBuilding(position)){return false;}
        // Wild sheep can wander into a new excavation. A managed, unfinished
        // Mine is not a livestock pen; its own bedding must not lock that wool.
        // Completed/manual sites and all other building types keep their protection.
        return !(hut instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner
            && hut.getBuildingLevel()==0
            && !DashboardSiteSettings.protectedBuilding(colony,hut.getID())
            && StrategicGovernor.managedPlacement(colony,hut.getID(),ColonyPlanning.id(hut.getBuildingType().getBuildingBlock())));
    }

    static String recoverUnusedShears(IColony colony,ServerLevel level,AbstractEntityCitizen helper){
        if(!HutRecipeProcurement.withoutWarehouse(colony)){return null;}
        var owner=HutPlacement.owner(colony,level);
        if(!colony.getPermissions().hasPermission(owner,Action.PICKUP_ITEM)
            || !colony.getPermissions().hasPermission(owner,Action.OPEN_CONTAINER)){return null;}
        for(var citizen:colony.getCitizenManager().getCitizens().stream().limit(64).toList()){
            if(citizen==helper.getCitizenData() || citizen.isChild() || citizen.isPaused()
                || WorkforceDirector.protectedEmployment(colony,citizen)
                || !(citizen.getWorkBuilding() instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner mine)
                || DashboardSiteSettings.protectedBuilding(colony,mine.getID())){continue;}
            var carrier=citizen.getEntity().orElse(null);
            if(carrier==null || carrier.level()!=level || !carrier.isAlive() || HutRecipeProcurement.onDelivery(carrier)
                || FoundingTimber.carrying(carrier)){continue;}
            var bag=citizen.getInventory();
            var retained=new java.util.ArrayList<com.minecolonies.api.crafting.ItemStorage>();
            for(int slot=0;slot<bag.getSlots();slot++){
                var sample=bag.getStackInSlot(slot);
                if(!sample.is(Items.SHEARS) || sample.getDamageValue()>=sample.getMaxDamage()
                    || com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman.workerRequiresItem(mine,sample,retained)<=0
                    || !ItemHandlerHelper.insertItemStacked(helper.getCitizenData().getInventory(),sample.copyWithCount(1),true).isEmpty()){continue;}
                if(helper.distanceToSqr(carrier)>9 || !helper.hasLineOfSight(carrier)){
                    FoundingFood.walkToEntity(level,helper,carrier);
                    return "walking to recover the Miner's unused founding shears";
                }
                var paid=bag.extractItem(slot,1,false);
                var rest=ItemHandlerHelper.insertItemStacked(helper.getCitizenData().getInventory(),paid,false);
                if(!rest.isEmpty()){bag.insertItem(slot,rest,false);return null;}
                helper.swing(InteractionHand.MAIN_HAND);
                return "recovered the existing unused shears from the Miner";
            }
        }
        return null;
    }
}
