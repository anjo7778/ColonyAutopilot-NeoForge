package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** Install a delivered tool on a worktable without replacing any part of the hut. */
final class WoodWorkstation {
    private static final String INSTALLED="colonyautopilot:installed_wood_station";
    private WoodWorkstation(){}

    static boolean request(IColony colony,ServerLevel level,IBuilding hut,TileEntityRack rack){
        if(hut.getBuildingLevel()<1 || hut.getTileEntity()==null || !ResearchSupplyRequests.hasWarehouseCourier(colony)){return false;}
        var memory=hut.getTileEntity().getPersistentData();
        if(memory.getLong("colonyautopilot:next_cutter_request")>level.getGameTime()){return false;}
        var item=new ItemStack(Blocks.STONECUTTER);
        if(EmergencySupplies.count(hut,s->s.is(item.getItem()))>0 || ResearchSupplyRequests.freeRackSpace(colony,hut,item,1)<1){return false;}
        if(memory.contains(INSTALLED)){
            var existing=BlockPos.of(memory.getLong(INSTALLED));
            if(!level.isLoaded(existing) || level.getBlockState(existing).is(Blocks.STONECUTTER)){return false;}
        }
        boolean support=false;
        for(var point:HutPlacement.storagePoints(hut).limit(12).toList()){
            for(var pos:BlockPos.betweenClosed(point.offset(-3,-1,-3),point.offset(3,2,3))){
                if(!level.isLoaded(pos)){continue;}
                var state=level.getBlockState(pos);
                if(state.is(Blocks.STONECUTTER)){return false;}
                if(point.equals(rack.getBlockPos()) && state.is(Blocks.CRAFTING_TABLE) && hut.isInBuilding(pos.above()) && level.isEmptyBlock(pos.above())){support=true;}
            }
        }
        if(!support){return false;}
        var manager=colony.getRequestManager();
        for(var tokens:hut.getOpenRequestsByRequestableType().values()){
            for(var token:tokens){
                var request=manager.getRequestForToken(token);
                if(request!=null && ColonyLogistics.isOpen(request.getState())
                    && request.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.IDeliverable delivery && delivery.matches(item)){return false;}
            }
        }
        hut.createRequest(ResearchSupplyRequests.newRequest(java.util.List.of(item),"Autopilot wood conversion station",1),true);
        memory.putLong("colonyautopilot:next_cutter_request",level.getGameTime()+6000);
        hut.getTileEntity().setChanged();
        return true;
    }

    static boolean install(IColony colony,ServerLevel level,IBuilding hut,AbstractEntityCitizen worker,TileEntityRack rack){
        if(hut.getBuildingLevel()<1 || !level.isLoaded(hut.getID()) || hut.getTileEntity()==null){return false;}
        var saved=hut.getTileEntity().getPersistentData();
        if(saved.contains(INSTALLED)){
            var existing=BlockPos.of(saved.getLong(INSTALLED));
            if(!level.isLoaded(existing) || level.getBlockState(existing).is(Blocks.STONECUTTER)){return false;}
        }
        var owner=HutPlacement.owner(colony,level);
        if(!colony.getPermissions().hasPermission(owner,Action.PLACE_BLOCKS)){return false;}
        var inventory=rack.getInventory();
        for(int slot=0;slot<inventory.getSlots();slot++){
            if(!inventory.extractItem(slot,1,true).is(Blocks.STONECUTTER.asItem())){continue;}
            for(var table:BlockPos.betweenClosed(rack.getBlockPos().offset(-3,-1,-3),rack.getBlockPos().offset(3,1,3))){
                var top=table.above();
                if(!level.isLoaded(top) || !hut.isInBuilding(top) || !level.getBlockState(table).is(Blocks.CRAFTING_TABLE)
                    || !level.isEmptyBlock(top) || !level.mayInteract(owner,top) || !DistrictPlanning.claimedAnchor(colony,level,top)
                    || !HutRecipeProcurement.inReach(level,worker,table)
                    || !level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,new AABB(top)).isEmpty()
                    || ProtectedZones.footprintsFor(colony).stream().anyMatch(p->p.intersects(top.getX(),top.getZ(),top.getX(),top.getZ()))){continue;}
                var paid=inventory.extractItem(slot,1,false);
                if(paid.isEmpty()){return false;}
                var previous=owner.getMainHandItem();
                boolean crouching=owner.isShiftKeyDown();
                try{
                    owner.setItemInHand(InteractionHand.MAIN_HAND,paid);
                    var hit=new BlockHitResult(Vec3.atBottomCenterOf(top),Direction.UP,table.immutable(),false);
                    // A crafting table otherwise opens its menu on right-click.
                    owner.setShiftKeyDown(true);
                    owner.gameMode.useItemOn(owner,level,paid,InteractionHand.MAIN_HAND,hit);
                    if(level.getBlockState(top).is(Blocks.STONECUTTER)){
                        saved.putLong(INSTALLED,top.asLong());
                        hut.getTileEntity().setChanged();
                        worker.swing(InteractionHand.MAIN_HAND);
                        return true;
                    }
                }finally{
                    owner.setShiftKeyDown(crouching);
                    owner.setItemInHand(InteractionHand.MAIN_HAND,previous);
                    if(!level.getBlockState(top).is(Blocks.STONECUTTER) && !paid.isEmpty()){
                        ItemStack excess=ItemHandlerHelper.insertItemStacked(inventory,paid,false);
                        if(!excess.isEmpty()){Block.popResource(level,rack.getBlockPos(),excess);}
                    }
                    rack.setChanged();
                    HutRecipeProcurement.stockChanged(colony);
                }
            }
        }
        return false;
    }
}
