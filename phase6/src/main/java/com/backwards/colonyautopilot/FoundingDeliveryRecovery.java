// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.jobs.JobBuilder;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.util.List;

/** Restore paid stock to a stranded native source, then let an observed delivery run normally. */
final class FoundingDeliveryRecovery {
    private static final String RETURNS="colonyautopilot:founding_native_source_returns";
    private static final String CAPACITY="colonyautopilot:founding_native_capacity";
    private static final String RECEIVER_CAPACITY="colonyautopilot:founding_native_receiver_capacity";
    private static final int MAX_CAPACITY_REQUESTS=512,MAX_CAPACITY_BUILDINGS=64,MAX_CAPACITY_CITIZENS=64,MAX_CAPACITY_ASSIGNMENTS=1024;
    private FoundingDeliveryRecovery() {}

    static String review(IColony colony,ServerLevel level,IBuilding hall,BuildingBuilder builder,AbstractEntityCitizen actor){
        var citizen=actor.getCitizenData();
        if(!HutRecipeProcurement.withoutWarehouse(colony) || citizen.getWorkBuilding()!=builder || !builder.hasWorkOrder() || builder.getManualMode()
            || !(citizen.getJob() instanceof JobBuilder job) || job.getWorkerAI()==null
            || job.getWorkerAI().getState()!=com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.NEEDS_ITEM
            || citizen.isPaused() || citizen.isChild() || citizen.isAsleep() || citizen.getSaturation()<10
            || WorkforceDirector.protectedEmployment(colony,citizen) || CareerDirector.training(citizen)
            || HutRecipeProcurement.onDelivery(actor) || FoundingTimber.carrying(actor) || FoundingFood.nativeResting(actor)
            || !permitted(colony,level,builder) || DashboardSiteSettings.protectedBuilding(colony,builder.getWorkOrder().getLocation())){return null;}
        for(var source:colony.getServerBuildingManager().getBuildings().values()){
            if(!(source instanceof BuildingLumberjack) || !permitted(colony,level,source) || source.getBuildingLevel()<1
                || source.getContainers().stream().anyMatch(pos->!level.isLoaded(pos))
                || source.getAllAssignedCitizen().stream().anyMatch(worker->worker.getEntity().isEmpty())
                || !(level.getBlockEntity(source.getID()) instanceof TileEntityRack anchor)){continue;}
            for(var request:outputRequests(source)){
                var delivery=(Delivery)request.getRequest();var item=delivery.getStack();
                if(!delivery.getTarget().equals(builder.getLocation()) || !HutRecipeProcurement.unassignedToCourier(colony,request.getId())
                    || item.isEmpty() || item.getCount()>item.getMaxStackSize()
                    || anchor.getPersistentData().getCompound(HutRecipeProcurement.NATIVE_DELIVERY_OWNERS)
                        .contains(request.getId().getIdentifier().toString())){continue;}
                var root=originalRoot(colony,builder,actor,request,item);
                if(root==null || builder.getNeededResources().values().stream().noneMatch(line->line.getAmount()>0 && ItemStack.isSameItemSameComponents(line.getItemStack(),item))){continue;}
                // Actual stock at the native source always uses the ordinary
                // observed withdrawal/receipt path, even if cached bill stock
                // says the Builder already holds enough of the same item.
                if(EmergencySupplies.count(source,held->ItemStack.isSameItemSameComponents(held,item))>0){
                    // Only an observed paid source return may authorize this
                    // separate historical receiver errand. All five original
                    // items stay reserved at their native source throughout.
                    if(receiving(colony,level,builder,item)==null
                        && anchor.getPersistentData().getCompound(RECEIVER_CAPACITY).getCompound(request.getId().getIdentifier().toString()).isEmpty()
                        && observedSourceReturn(level,anchor,builder,actor,root,request,item)
                        && sourceStock(level,source,item)>=item.getCount() && !competing(colony,builder,source,root,request,item)){
                        var capacity=makeCapacity(colony,level,hall,builder,source,anchor,actor,root,request,item,true);
                        if(capacity!=null){return capacity;}
                    }
                    var action=HutRecipeProcurement.collectSpecialistOutput(colony,level,actor,List.of(item),java.util.Set.of(),false,false,false,builder);
                    if(action!=null){return action;}
                    continue;
                }
                if(anchor.getPersistentData().getCompound(RETURNS).contains(request.getId().getIdentifier().toString())){continue;}
                if(competing(colony,builder,source,root,request,item)){continue;}
                var bag=citizen.getInventory();
                if(count(bag,item)<item.getCount() && racks(level,builder).stream().noneMatch(rack->permittedRack(colony,level,rack.getBlockPos())
                    && count(rack.getInventory(),item)>=item.getCount())){continue;}
                var capacity=anchor.getPersistentData().getCompound(CAPACITY).getCompound(request.getId().getIdentifier().toString());
                if(!capacity.isEmpty() && !capacity.getBoolean("deposited")){continue;}
                if(receiving(colony,level,source,item)==null){
                    if(capacity.isEmpty()){
                        var action=makeCapacity(colony,level,hall,builder,source,anchor,actor,root,request,item,false);
                        if(action!=null){return action;}
                    }
                    continue;
                }
                if(count(bag,item)<item.getCount()){
                    var paidSource=racks(level,builder).stream().filter(rack->permittedRack(colony,level,rack.getBlockPos())
                        && count(rack.getInventory(),item)>=item.getCount()).findFirst().orElse(null);
                    if(paidSource==null || HutRecipeProcurement.deliveryRoom(bag,item)<item.getCount()){continue;}
                    if(!FoundingFood.approachSupplyRack(level,actor,paidSource.getBlockPos())){return "walking to the Builder's paid stock for a native source return";}
                    if(!moveWhole(level,paidSource.getInventory(),bag,item,paidSource.getBlockPos())){return "waiting for the whole paid native return parcel";}
                    paidSource.setChanged();
                }
                var parcel=new CompoundTag();
                parcel.putString("nativeReturn",request.getId().getIdentifier().toString());
                parcel.putString("nativeProduction",request.getParent().getIdentifier().toString());
                parcel.putString("nativeRoot",root.getId().getIdentifier().toString());
                parcel.putLong("nativeSource",source.getID().asLong());parcel.putLong("destination",builder.getID().asLong());
                parcel.putInt("order",builder.getWorkOrder().getID());parcel.putInt("worker",citizen.getId());
                parcel.put("stack",item.save(level.registryAccess()));
                actor.getPersistentData().put(HutRecipeProcurement.PARCEL,parcel);
                var owners=anchor.getPersistentData().getCompound(HutRecipeProcurement.NATIVE_DELIVERY_OWNERS);
                owners.putUUID(parcel.getString("nativeReturn"),actor.getUUID());anchor.getPersistentData().put(HutRecipeProcurement.NATIVE_DELIVERY_OWNERS,owners);anchor.setChanged();
                // This is a return reservation, not evidence of a past delivery.
                // No request state, amount, parent, resolver or job is changed.
                return "returning the Builder's paid stock to its original native source before re-delivery";
            }
        }
        return null;
    }

    /** At most one source errand and one separately recorded receiver errand. */
    private static String makeCapacity(IColony colony,ServerLevel level,IBuilding hall,BuildingBuilder builder,IBuilding source,
        TileEntityRack anchor,AbstractEntityCitizen actor,IRequest<?> root,IRequest<?> request,ItemStack promised,boolean receiver){
        if(!capacityObservationBounded(colony)){return "native capacity relief waits because the complete observation exceeds its founding bound";}
        IBuilding origin=receiver?builder:source;
        if(!permitted(colony,level,hall) || !permitted(colony,level,origin)){return null;}
        var retained=new java.util.ArrayList<com.minecolonies.api.crafting.ItemStorage>();
        for(var rack:racks(level,origin)){
            var inventory=rack.getInventory();
            for(int slot=0;slot<inventory.getSlots();slot++){
                var stack=inventory.getStackInSlot(slot);
                int surplus=com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman.workerRequiresItem(origin,stack,retained);
                if(stack.isEmpty() || surplus<stack.getCount() || stack.getCount()>stack.getMaxStackSize()
                    || ItemStack.isSameItemSameComponents(stack,promised) || !permittedRack(colony,level,rack.getBlockPos())
                    || receiving(colony,level,hall,stack)==null || HutRecipeProcurement.deliveryRoom(actor.getCitizenData().getInventory(),stack)<stack.getCount()
                    || capacityAllowance(colony,level,origin,rack,slot,stack,request.getId().getIdentifier().toString())==null){continue;}
                var whole=stack.copy();
                if(!FoundingFood.approachSupplyRack(level,actor,rack.getBlockPos())){return receiver?"walking to clear one uncommitted Builder receiving slot":"walking to clear one uncommitted native supplier slot";}
                // Revalidate the exact physical slot and native retention at the
                // actual withdrawal boundary, not only when walking began.
                var allowance=capacityAllowance(colony,level,origin,rack,slot,whole,request.getId().getIdentifier().toString());
                if(!ItemStack.matches(inventory.getStackInSlot(slot),whole) || allowance==null
                    || receiving(colony,level,hall,whole)==null
                    || receiver && (!observedSourceReturn(level,anchor,builder,actor,root,request,promised)
                        || sourceStock(level,source,promised)<promised.getCount())){return null;}
                var taken=inventory.extractItem(slot,whole.getCount(),false);
                if(!ItemStack.matches(taken,whole)){
                    var rejected=ItemHandlerHelper.insertItemStacked(inventory,taken,false);
                    if(!rejected.isEmpty()){Block.popResource(level,rack.getBlockPos(),rejected);}
                    return "waiting for the whole uncommitted supplier slot";
                }
                var excess=ItemHandlerHelper.insertItemStacked(actor.getCitizenData().getInventory(),taken.copy(),false);
                if(!excess.isEmpty()){
                    // Standard native inventories accept the simulated whole
                    // stack. Preserve every item if another handler refuses.
                    int inserted=taken.getCount()-excess.getCount(),restored=excess.getCount();var bag=actor.getCitizenData().getInventory();
                    for(int i=0;i<bag.getSlots() && inserted>0;i++){
                        if(ItemStack.isSameItemSameComponents(bag.getStackInSlot(i),whole)){
                            int recovered=bag.extractItem(i,inserted,false).getCount();inserted-=recovered;restored+=recovered;
                        }
                    }
                    var rejected=ItemHandlerHelper.insertItemStacked(inventory,taken.copyWithCount(restored),false);
                    if(!rejected.isEmpty()){Block.popResource(level,rack.getBlockPos(),rejected);}
                    rack.setChanged();return "waiting for an accepting whole surplus parcel";
                }
                var parcel=new CompoundTag();
                var stage=receiver?"nativeReceiverCapacity":"nativeCapacity";
                parcel.putString(stage,request.getId().getIdentifier().toString());
                parcel.putString("nativeProduction",request.getParent().getIdentifier().toString());parcel.putString("nativeRoot",root.getId().getIdentifier().toString());
                parcel.putLong("nativeSource",source.getID().asLong());parcel.putLong("destination",hall.getID().asLong());
                parcel.putLong("capacityOrigin",origin.getID().asLong());
                parcel.putLong("builder",builder.getID().asLong());parcel.putInt("worker",actor.getCitizenData().getId());parcel.putInt("order",builder.getWorkOrder().getID());
                parcel.put("stack",whole.save(level.registryAccess()));parcel.put("nativeStack",promised.save(level.registryAccess()));
                parcel.put("pickups",allowance.copy());
                actor.getPersistentData().put(HutRecipeProcurement.PARCEL,parcel);
                var owners=anchor.getPersistentData().getCompound(HutRecipeProcurement.NATIVE_DELIVERY_OWNERS);
                owners.putUUID(parcel.getString(stage),actor.getUUID());anchor.getPersistentData().put(HutRecipeProcurement.NATIVE_DELIVERY_OWNERS,owners);
                var records=anchor.getPersistentData().getCompound(receiver?RECEIVER_CAPACITY:CAPACITY);var record=new CompoundTag();
                record.put("stack",whole.save(level.registryAccess()));record.putUUID("worker",actor.getUUID());record.putLong("at",level.getGameTime());
                record.put("pickups",allowance.copy());
                record.putLong("origin",origin.getID().asLong());
                records.put(parcel.getString(stage),record);anchor.getPersistentData().put(receiver?RECEIVER_CAPACITY:CAPACITY,records);
                anchor.setChanged();rack.setChanged();HutRecipeProcurement.stockChanged(colony);
                return receiver?"carrying one uncommitted Builder slot to Hall while all five native items remain at source":"carrying one uncommitted supplier slot to Hall before borrowing any Builder stock";
            }
        }
        return null;
    }

    static String resumeCapacity(IColony colony,ServerLevel level,AbstractEntityCitizen actor,CompoundTag parcel){
        if(!capacityObservationBounded(colony)){return "holding the whole capacity parcel until its complete founding observation is within bounds";}
        var sourcePos=BlockPos.of(parcel.getLong("nativeSource"));var hallPos=BlockPos.of(parcel.getLong("destination"));
        var builderPos=BlockPos.of(parcel.getLong("builder"));
        if(!level.isLoaded(sourcePos) || !level.isLoaded(hallPos) || !level.isLoaded(builderPos)){return "waiting for the capacity errand's original endpoints to load";}
        var source=colony.getServerBuildingManager().getBuilding(sourcePos);var hall=colony.getServerBuildingManager().getTownHall();
        var destination=colony.getServerBuildingManager().getBuilding(builderPos);
        boolean receiver=parcel.contains("nativeReceiverCapacity");
        if(receiver && !(destination instanceof BuildingBuilder)){return "waiting for the original Builder receiving storage";}
        IBuilding origin=receiver?destination:source;
        var stack=ItemStack.parseOptional(level.registryAccess(),parcel.getCompound("stack"));
        var promised=ItemStack.parseOptional(level.registryAccess(),parcel.getCompound("nativeStack"));
        if(!(source instanceof BuildingLumberjack) || stack.isEmpty() || stack.getCount()>stack.getMaxStackSize()
            || !(level.getBlockEntity(sourcePos) instanceof TileEntityRack anchor)){return "waiting for the original supplier and exact capacity cargo";}
        var key=parcel.getString(receiver?"nativeReceiverCapacity":"nativeCapacity");var owners=anchor.getPersistentData().getCompound(HutRecipeProcurement.NATIVE_DELIVERY_OWNERS);
        var record=anchor.getPersistentData().getCompound(receiver?RECEIVER_CAPACITY:CAPACITY).getCompound(key);
        if(!owners.hasUUID(key) || !owners.getUUID(key).equals(actor.getUUID()) || !record.hasUUID("worker")
            || !record.getUUID("worker").equals(actor.getUUID()) || !ItemStack.matches(ItemStack.parseOptional(level.registryAccess(),record.getCompound("stack")),stack)
            || !record.getCompound("pickups").equals(parcel.getCompound("pickups"))
            || origin==null || receiver && (record.getLong("origin")!=builderPos.asLong() || parcel.getLong("capacityOrigin")!=builderPos.asLong())
            || record.getBoolean("deposited") || record.getBoolean("returned")){return "waiting for the original capacity parcel ownership";}
        var request=outputRequests(source).stream().filter(r->r.getId().getIdentifier().toString().equals(key)
            && r.getParent().getIdentifier().toString().equals(parcel.getString("nativeProduction"))
            && r.getRequest() instanceof Delivery delivery && delivery.getTarget().getInDimensionLocation().equals(builderPos)
            && ItemStack.matches(delivery.getStack(),promised)).findFirst().orElse(null);
        var root=destination instanceof BuildingBuilder builder && request!=null?originalRoot(colony,builder,actor,request,promised):null;
        boolean current=root!=null && root.getId().getIdentifier().toString().equals(parcel.getString("nativeRoot"))
            && destination instanceof BuildingBuilder builder && builder.hasWorkOrder() && !builder.getManualMode()
            && builder.getWorkOrder().getID()==parcel.getInt("order") && actor.getCitizenData().getId()==parcel.getInt("worker")
            && actor.getCitizenData().getWorkBuilding()==builder && !WorkforceDirector.protectedEmployment(colony,actor.getCitizenData())
            && !CareerDirector.training(actor.getCitizenData()) && permitted(colony,level,builder)
            && !DashboardSiteSettings.protectedBuilding(colony,builder.getWorkOrder().getLocation())
            && HutRecipeProcurement.unassignedToCourier(colony,request.getId()) && !competing(colony,builder,source,root,request,promised);
        if(current && receiver && ((BuildingBuilder)destination).getNeededResources().isEmpty()){
            return "holding the whole receiver-capacity parcel until the original native Builder bill reloads";
        }
        if(current){
            current=(!receiver || observedSourceReturn(level,anchor,(BuildingBuilder)destination,actor,root,request,promised)
                && sourceStock(level,source,promised)>=promised.getCount())
                && parcel.getCompound("pickups").equals(capacityAllowance(colony,level,origin,null,-1,stack,key));
        }
        var target=current?hall:origin;
        if(current && (hall==null || !hall.getID().equals(hallPos)) || target==null || !permitted(colony,level,source)
            || !permitted(colony,level,origin) || !permitted(colony,level,target)){
            return "waiting for permitted storage for the whole capacity parcel";
        }
        var rack=receiving(colony,level,target,stack);
        if(rack==null){return receiver?"waiting for room for the whole receiver-capacity parcel; the original five stay at source":"waiting for room for the whole capacity parcel; Builder stock is untouched";}
        if(!FoundingFood.approachFoundingTask(level,actor,rack.getBlockPos())){
            return current?"carrying uncommitted storage surplus to Hall":"returning the interrupted capacity parcel to its original storage";
        }
        if(!moveWhole(level,actor.getCitizenData().getInventory(),rack.getInventory(),stack,rack.getBlockPos())){return "waiting for the whole recorded capacity cargo";}
        record.putBoolean(current?"deposited":"returned",true);record.putLong("settledAt",level.getGameTime());
        owners.remove(key);anchor.setChanged();rack.setChanged();actor.getPersistentData().remove(HutRecipeProcurement.PARCEL);HutRecipeProcurement.stockChanged(colony);
        return current?(receiver?"stored one whole Builder surplus slot at Hall; the original five remain at source":"stored one whole surplus slot at Hall; the original Builder items have not been borrowed")
            :"restored the interrupted capacity parcel to its original storage";
    }

    /**
     * A native Pickup is a generic surplus sweep, not an item reservation. Its
     * quantity is only an estimate and native pickup uses workerRequiresItem at
     * each actual slot. Here an unassigned automatic Pickup keeps its complete
     * identity and at least its estimate in other actually exportable stock.
     * We never execute, reduce, reassign or acknowledge that Pickup.
     */
    private static CompoundTag capacityAllowance(IColony colony,ServerLevel level,IBuilding source,TileEntityRack excluded,int slot,ItemStack offered,String child){
        if(!capacityObservationBounded(colony) || !(colony.getRequestManager() instanceof IStandardRequestManager manager)
            || !HutRecipeProcurement.withoutWarehouse(colony) || source.getContainers().size()>12){return null;}
        var positions=java.util.stream.Stream.concat(java.util.stream.Stream.of(source.getID()),source.getContainers().stream()).distinct().sorted().toList();
        if(positions.size()>12 || positions.stream().anyMatch(pos->!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof TileEntityRack))){return null;}
        var anchor=(TileEntityRack)level.getBlockEntity(source.getID());
        if(anchor.getPersistentData().getCompound(HutRecipeProcurement.NATIVE_DELIVERY_OWNERS).getAllKeys().stream().anyMatch(key->!key.equals(child))
            || source.getAllAssignedCitizen().stream().anyMatch(worker->worker.getEntity().isEmpty())){return null;}
        // Read the authoritative complete request registry, not only a cached
        // per-building index which could omit another source's promise.
        var requests=new java.util.ArrayList<>(manager.getRequestIdentitiesDataStore().getIdentities().values());
        if(billNeeded(source,offered) || componentClaimed(requests,offered)){return null;}
        for(var building:colony.getServerBuildingManager().getBuildings().values()){
            if(building instanceof com.minecolonies.api.colony.buildings.workerbuildings.IWareHouse
                && (!building.getModule(com.minecolonies.core.colony.buildings.modules.BuildingModules.WAREHOUSE_REQUEST_QUEUE).getMutableRequestList().isEmpty()
                    || !building.getModule(com.minecolonies.core.colony.buildings.modules.BuildingModules.WAREHOUSE_COURIERS).getAssignedCitizen().isEmpty())){return null;}
        }
        // A native Courier job is an absolute hold. This avoids copying an
        // unknown-size private task queue just to decide founding eligibility.
        if(colony.getCitizenManager().getCitizens().stream().anyMatch(c->c.getJob() instanceof com.minecolonies.core.colony.jobs.JobDeliveryman)){return null;}
        var player=manager.getPlayerResolver();var retry=manager.getRetryingRequestResolver();
        var playerRequests=player.getAllAssignedRequests();var retryRequests=retry.getAllAssignedRequests();
        if(playerRequests.size()>MAX_CAPACITY_REQUESTS || retryRequests.size()>MAX_CAPACITY_REQUESTS){return null;}
        long reserved=0;var pickups=new CompoundTag();
        for(var request:requests){
            if(!(request.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup pickup)
                || !request.getRequester().getLocation().equals(source.getLocation())
                || settled(request)){continue;}
            if(request.getState()!=RequestState.IN_PROGRESS || request.hasParent() || !request.getChildren().isEmpty() || !request.getDeliveries().isEmpty()
                || !request.getRequester().getId().equals(source.getRequester().getId()) || pickup.getQuantity()<0){return null;}
            var owners=manager.getRequestResolverRequestAssignmentDataStore().getAssignments().entrySet().stream()
                .filter(entry->entry.getValue().contains(request.getId())).map(java.util.Map.Entry::getKey).toList();
            boolean byPlayer=playerRequests.contains(request.getId()),byRetry=retryRequests.contains(request.getId());
            if(owners.size()!=1 || byPlayer==byRetry || !owners.getFirst().equals(byPlayer?player.getId():retry.getId())
                || manager.getRequestResolverIdentitiesDataStore().getIdentities().get(owners.getFirst())!=(byPlayer?player:retry)){return null;}
            var reservation=new CompoundTag();reservation.putInt("quantity",pickup.getQuantity());reservation.putInt("day",pickup.getDay());
            reservation.putInt("priority",pickup.getPriority());reservation.putString("resolver",owners.getFirst().getIdentifier().toString());
            pickups.put(request.getId().getIdentifier().toString(),reservation);reserved+=pickup.getQuantity();
        }
        long available=0;
        var kept=new java.util.ArrayList<com.minecolonies.api.crafting.ItemStorage>();
        for(var pos:positions){
            var rack=(TileEntityRack)level.getBlockEntity(pos);
            for(int i=0;i<rack.getInventory().getSlots();i++){
                if(rack==excluded && i==slot){continue;}
                var stack=rack.getInventory().getStackInSlot(i);
                int surplus=com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman.workerRequiresItem(source,stack,kept);
                if(!stack.isEmpty() && permittedRack(colony,level,pos) && !billNeeded(source,stack) && !componentClaimed(requests,stack)){available+=Math.max(0,surplus);}
            }
        }
        return available>=reserved && com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman.workerRequiresItem(source,offered,kept)>=offered.getCount()?pickups:null;
    }

    private static boolean capacityObservationBounded(IColony colony){
        if(!(colony.getRequestManager() instanceof IStandardRequestManager manager)
            || colony.getServerBuildingManager().getBuildings().size()>MAX_CAPACITY_BUILDINGS
            || colony.getCitizenManager().getCurrentCitizenCount()>MAX_CAPACITY_CITIZENS
            || manager.getRequestIdentitiesDataStore().getIdentities().size()>MAX_CAPACITY_REQUESTS
            || manager.getRequestResolverIdentitiesDataStore().getIdentities().size()>MAX_CAPACITY_REQUESTS){return false;}
        var assignments=manager.getRequestResolverRequestAssignmentDataStore().getAssignments();
        if(assignments.size()>MAX_CAPACITY_REQUESTS){return false;}
        long entries=0;
        for(var values:assignments.values()){
            if(values.size()>MAX_CAPACITY_REQUESTS || (entries+=values.size())>MAX_CAPACITY_ASSIGNMENTS){return false;}
        }
        long graphEntries=0;
        for(var request:manager.getRequestIdentitiesDataStore().getIdentities().values()){
            if(request.getChildren().size()>MAX_CAPACITY_REQUESTS || request.getDeliveries().size()>MAX_CAPACITY_REQUESTS
                || (graphEntries+=(long)request.getChildren().size()+request.getDeliveries().size())>MAX_CAPACITY_ASSIGNMENTS){return false;}
        }
        return true;
    }

    private static boolean billNeeded(IBuilding building,ItemStack item){
        return building instanceof BuildingBuilder builder && builder.getNeededResources().values().stream()
            .anyMatch(line->line.getAmount()>0 && ItemStack.isSameItemSameComponents(line.getItemStack(),item));
    }

    private static int sourceStock(ServerLevel level,IBuilding source,ItemStack item){
        if(source.getContainers().size()>12){return 0;}
        var positions=java.util.stream.Stream.concat(java.util.stream.Stream.of(source.getID()),source.getContainers().stream()).distinct().sorted().toList();
        if(positions.size()>12 || positions.stream().anyMatch(pos->!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof TileEntityRack))){return 0;}
        return positions.stream().map(pos->(TileEntityRack)level.getBlockEntity(pos)).mapToInt(rack->count(rack.getInventory(),item)).sum();
    }

    private static boolean observedSourceReturn(ServerLevel level,TileEntityRack source,BuildingBuilder builder,AbstractEntityCitizen actor,
        IRequest<?> root,IRequest<?> request,ItemStack item){
        if(root==null || request==null || !builder.hasWorkOrder()){return false;}
        var receipt=source.getPersistentData().getCompound(RETURNS).getCompound(request.getId().getIdentifier().toString());
        return receipt.hasUUID("worker") && receipt.getUUID("worker").equals(actor.getUUID())
            && receipt.getInt("workerId")==actor.getCitizenData().getId() && receipt.getInt("order")==builder.getWorkOrder().getID()
            && receipt.getString("nativeRoot").equals(root.getId().getIdentifier().toString())
            && receipt.getString("nativeProduction").equals(request.getParent().getIdentifier().toString())
            && ItemStack.matches(ItemStack.parseOptional(level.registryAccess(),receipt.getCompound("stack")),item);
    }

    private static boolean componentClaimed(List<IRequest<?>> requests,ItemStack stack){
        for(var request:requests){
            if(settled(request)){continue;}
            if(request.getRequest() instanceof IDeliverable wanted && wanted.matches(stack)
                || request.getRequest() instanceof Delivery delivery && ItemStack.isSameItemSameComponents(delivery.getStack(),stack)
                || request.getDeliveries().stream().anyMatch(item->ItemStack.isSameItemSameComponents(item,stack))){return true;}
        }
        return false;
    }

    /** Output and child cleanup remain owned until the native receipt or final empty cleanup. */
    private static boolean settled(IRequest<?> request){
        return request.getState()==RequestState.RECEIVED
            || (request.getState()==RequestState.CANCELLED || request.getState()==RequestState.FAILED)
                && request.getChildren().isEmpty() && request.getDeliveries().isEmpty();
    }

    static String resume(IColony colony,ServerLevel level,AbstractEntityCitizen actor,CompoundTag parcel){
        var sourcePos=BlockPos.of(parcel.getLong("nativeSource"));var destinationPos=BlockPos.of(parcel.getLong("destination"));
        if(!level.isLoaded(sourcePos) || !level.isLoaded(destinationPos)){return "waiting for the native return endpoints to load";}
        var source=colony.getServerBuildingManager().getBuilding(sourcePos);
        var destination=colony.getServerBuildingManager().getBuilding(destinationPos);
        var item=ItemStack.parseOptional(level.registryAccess(),parcel.getCompound("stack"));
        if(item.isEmpty() || item.getCount()>item.getMaxStackSize()){return "the native return parcel has an invalid saved item";}
        var request=source==null?null:outputRequests(source).stream()
            .filter(r->r.getId().getIdentifier().toString().equals(parcel.getString("nativeReturn"))
                && r.getParent().getIdentifier().toString().equals(parcel.getString("nativeProduction"))
                && r.getRequest() instanceof Delivery delivery && delivery.getTarget().getInDimensionLocation().equals(destinationPos)
                && ItemStack.matches(delivery.getStack(),item)).findFirst().orElse(null);
        var root=destination instanceof BuildingBuilder builder && request!=null?originalRoot(colony,builder,actor,request,item):null;
        boolean restore=root!=null && root.getId().getIdentifier().toString().equals(parcel.getString("nativeRoot"))
            && destination instanceof BuildingBuilder builder && builder.hasWorkOrder() && !builder.getManualMode() && builder.getWorkOrder().getID()==parcel.getInt("order")
            && actor.getCitizenData().getId()==parcel.getInt("worker") && actor.getCitizenData().getWorkBuilding()==builder
            && permitted(colony,level,builder) && !DashboardSiteSettings.protectedBuilding(colony,builder.getWorkOrder().getLocation())
            && !WorkforceDirector.protectedEmployment(colony,actor.getCitizenData()) && !CareerDirector.training(actor.getCitizenData())
            && !competing(colony,builder,source,root,request,item);
        // If the contract was cancelled, its job/order changed, or a competing
        // reservation appeared, return the borrowed material to its actual
        // original destination. Never infer or manufacture a delivery receipt.
        var target=restore?source:destination;
        if(target==null || !permitted(colony,level,target)){return "waiting for permitted storage for the paid native return";}
        if(!(level.getBlockEntity(sourcePos) instanceof TileEntityRack anchor)
            || !anchor.getPersistentData().getCompound(HutRecipeProcurement.NATIVE_DELIVERY_OWNERS).hasUUID(parcel.getString("nativeReturn"))
            || !anchor.getPersistentData().getCompound(HutRecipeProcurement.NATIVE_DELIVERY_OWNERS).getUUID(parcel.getString("nativeReturn")).equals(actor.getUUID())){
            return "waiting for the original native return ownership";
        }
        var rack=receiving(colony,level,target,item);
        if(rack==null){return "waiting for space for the whole paid native return";}
        if(!FoundingFood.approachFoundingTask(level,actor,rack.getBlockPos())){
            return restore?"carrying paid stock back to its original native source":"returning the interrupted native parcel to the Builder";
        }
        if(!moveWhole(level,actor.getCitizenData().getInventory(),rack.getInventory(),item,rack.getBlockPos())){
            return "waiting for the whole recorded native return cargo";
        }
        var owners=anchor.getPersistentData().getCompound(HutRecipeProcurement.NATIVE_DELIVERY_OWNERS);
        if(restore){
            // A per-child receipt bounds historical restitution to this one
            // observed insertion. If native work later consumes that source
            // stock, it cannot repeatedly drain further destination stock.
            var returned=anchor.getPersistentData().getCompound(RETURNS);var receipt=new CompoundTag();
            receipt.put("stack",item.save(level.registryAccess()));receipt.putUUID("worker",actor.getUUID());receipt.putLong("at",level.getGameTime());
            receipt.putInt("workerId",parcel.getInt("worker"));receipt.putInt("order",parcel.getInt("order"));
            receipt.putString("nativeRoot",parcel.getString("nativeRoot"));receipt.putString("nativeProduction",parcel.getString("nativeProduction"));
            returned.put(parcel.getString("nativeReturn"),receipt);anchor.getPersistentData().put(RETURNS,returned);
        }
        owners.remove(parcel.getString("nativeReturn"));anchor.setChanged();rack.setChanged();
        actor.getPersistentData().remove(HutRecipeProcurement.PARCEL);HutRecipeProcurement.stockChanged(colony);
        // The next normal review must observe these items at the actual source
        // and perform a fresh exact-child withdrawal before it may acknowledge
        // the original source-to-destination Delivery at final insertion.
        return restore?"restored paid stock to the native source; original Delivery remains pending":"restored the interrupted paid parcel to the Builder";
    }

    static void completed(ServerLevel level,CompoundTag parcel){
        if(level.getBlockEntity(BlockPos.of(parcel.getLong("nativeSource"))) instanceof TileEntityRack source){
            source.getPersistentData().getCompound(RETURNS).remove(parcel.getString("nativeDelivery"));source.setChanged();
            source.getPersistentData().getCompound(CAPACITY).remove(parcel.getString("nativeDelivery"));
            source.getPersistentData().getCompound(RECEIVER_CAPACITY).remove(parcel.getString("nativeDelivery"));
        }
    }

    // The native resource-bill map is transient and rebuilds after reload.
    // Entry proves a current bill separately; carried cargo remains owned by
    // these persisted original request and work-order identities throughout.
    private static IRequest<?> originalRoot(IColony colony,BuildingBuilder builder,AbstractEntityCitizen actor,IRequest<?> request,ItemStack item){
        var manager=colony.getRequestManager();var production=manager.getRequestForToken(request.getParent());
        var root=production!=null && production.hasParent()?manager.getRequestForToken(production.getParent()):null;
        if(root==null || root.getState()!=RequestState.IN_PROGRESS || !(root.getRequest() instanceof Stack wanted) || !wanted.matches(item)
            || !root.getChildren().contains(production.getId()) || !root.getRequester().getLocation().equals(builder.getLocation())
            || builder.getOpenRequestsOfType(actor.getCitizenData().getId(),TypeToken.of(Stack.class)).stream().noneMatch(r->r.getId().equals(root.getId()))){return null;}
        return root;
    }

    private static List<IRequest<?>> outputRequests(IBuilding source){
        var result=new java.util.ArrayList<IRequest<?>>();
        if(!(source instanceof BuildingLumberjack) || !(source.getColony().getRequestManager() instanceof IStandardRequestManager manager)){return result;}
        for(var resolver:source.getResolvers()){
            for(var request:manager.getRequestHandler().getRequestsMadeByRequester(resolver)){
                if(request.getState()!=RequestState.IN_PROGRESS || !(request.getRequest() instanceof Delivery delivery) || !request.hasParent()
                    || !delivery.getStart().equals(source.getLocation())){continue;}
                var production=manager.getRequestForToken(request.getParent());
                if(production!=null && production.getRequest() instanceof PublicCrafting && production.getState()==RequestState.FOLLOWUP_IN_PROGRESS
                    && production.getChildren().contains(request.getId()) && production.getDeliveries().stream()
                        .filter(stack->ItemStack.isSameItemSameComponents(stack,delivery.getStack())).mapToInt(ItemStack::getCount).sum()>=delivery.getStack().getCount()){
                    result.add(request);
                }
            }
        }
        return result;
    }

    private static boolean competing(IColony colony,IBuilding destination,IBuilding source,IRequest<?> root,IRequest<?> delivery,ItemStack item){
        if(!(colony.getRequestManager() instanceof IStandardRequestManager manager)){return true;}
        for(var building:List.of(destination,source)){
            var requests=new java.util.ArrayList<IRequest<?>>();
            building.getOpenRequestsByRequestableType().values().stream().flatMap(java.util.Collection::stream).distinct()
                .map(manager::getRequestForToken).filter(java.util.Objects::nonNull).forEach(requests::add);
            requests.addAll(building.getCompletedRequestsOfCitizenOrBuilding(null));
            for(var worker:building.getAllAssignedCitizen()){requests.addAll(building.getCompletedRequestsOfCitizenOrBuilding(worker));}
            for(var resolver:building.getResolvers()){requests.addAll(manager.getRequestHandler().getRequestsMadeByRequester(resolver));}
            for(var request:requests){
                if((!ColonyLogistics.isOpen(request.getState()) && request.getState()!=RequestState.COMPLETED)
                    || request.getId().equals(root.getId()) || request.getId().equals(delivery.getId())){continue;}
                if(request.getRequest() instanceof IDeliverable wanted && wanted.matches(item)
                    || request.getRequest() instanceof Delivery other && ItemStack.isSameItemSameComponents(other.getStack(),item)){return true;}
            }
        }
        return false;
    }

    private static boolean permitted(IColony colony,ServerLevel level,IBuilding building){
        return !building.isDeconstructed() && level.isLoaded(building.getID()) && !DashboardSiteSettings.protectedBuilding(colony,building.getID())
            && permittedRack(colony,level,building.getID());
    }
    private static boolean permittedRack(IColony colony,ServerLevel level,BlockPos at){
        return colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(),Action.OPEN_CONTAINER)
            && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(),Action.RIGHTCLICK_BLOCK)
            && HutRecipeProcurement.allowed(colony,level,at,null,ProtectedZones.footprintsFor(colony));
    }
    private static List<TileEntityRack> racks(ServerLevel level,IBuilding building){
        return java.util.stream.Stream.concat(java.util.stream.Stream.of(building.getID()),building.getContainers().stream().sorted()).distinct().limit(12)
            .filter(level::isLoaded).map(level::getBlockEntity).filter(TileEntityRack.class::isInstance).map(TileEntityRack.class::cast).toList();
    }
    private static TileEntityRack receiving(IColony colony,ServerLevel level,IBuilding building,ItemStack item){
        return racks(level,building).stream().filter(rack->permittedRack(colony,level,rack.getBlockPos())
            && HutRecipeProcurement.deliveryRoom(rack.getInventory(),item)>=item.getCount()).findFirst().orElse(null);
    }
    private static int count(IItemHandler inventory,ItemStack item){
        int count=0;for(int slot=0;slot<inventory.getSlots();slot++){
            if(ItemStack.isSameItemSameComponents(inventory.getStackInSlot(slot),item)){count+=inventory.getStackInSlot(slot).getCount();}
        }return count;
    }
    private static boolean moveWhole(ServerLevel level,IItemHandler from,IItemHandler to,ItemStack item,BlockPos at){
        if(count(from,item)<item.getCount() || HutRecipeProcurement.deliveryRoom(to,item)<item.getCount()){return false;}
        int remaining=item.getCount();
        for(int slot=0;slot<from.getSlots() && remaining>0;slot++){
            if(ItemStack.isSameItemSameComponents(from.getStackInSlot(slot),item)){remaining-=from.extractItem(slot,remaining,false).getCount();}
        }
        var paid=item.copyWithCount(item.getCount()-remaining);
        var excess=remaining==0?ItemHandlerHelper.insertItemStacked(to,paid.copy(),false):paid.copy();
        if(remaining==0 && excess.isEmpty()){return true;}
        int inserted=paid.getCount()-excess.getCount(),restored=excess.getCount();
        for(int slot=0;slot<to.getSlots() && inserted>0;slot++){
            if(ItemStack.isSameItemSameComponents(to.getStackInSlot(slot),item)){
                int recovered=to.extractItem(slot,inserted,false).getCount();inserted-=recovered;restored+=recovered;
            }
        }
        var rejected=ItemHandlerHelper.insertItemStacked(from,paid.copyWithCount(restored),false);
        if(!rejected.isEmpty()){Block.popResource(level,at,rejected);}
        return false;
    }
}
