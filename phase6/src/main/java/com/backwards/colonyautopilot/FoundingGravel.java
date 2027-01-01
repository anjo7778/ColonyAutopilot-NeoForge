// Colony Autopilot - GPL-3.0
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
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Reuses real harvested gravel with native placement and native loot rolls. */
final class FoundingGravel {
    private static final String SITE="colonyautopilot:gravel_worksite";
    private static final String ATTEMPTS="colonyautopilot:gravel_attempts";
    private static final String REMAINDER="colonyautopilot:gravel_to_return";
    private FoundingGravel(){}

    static void finished(AbstractEntityCitizen worker){
        worker.getPersistentData().remove(SITE);
        worker.getPersistentData().remove(ATTEMPTS);
        var bag=worker.getCitizenData().getInventory();
        int gravel=availableGravel(worker);
        if(gravel>0){worker.getPersistentData().putInt(REMAINDER,gravel);}
    }

    static void queueRemainder(AbstractEntityCitizen worker){
        var memory=worker.getPersistentData();
        if(!memory.contains(REMAINDER) || FoundingTimber.carrying(worker) || HutRecipeProcurement.onDelivery(worker)){return;}
        int available=0;
        var bag=worker.getCitizenData().getInventory();
        for(int i=0;i<bag.getSlots();i++){if(bag.getStackInSlot(i).is(Items.GRAVEL)){available+=bag.getStackInSlot(i).getCount();}}
        int returning=Math.min(availableGravel(worker),memory.getInt(REMAINDER));
        memory.remove(REMAINDER);
        if(returning>0){FoundingTimber.markCollectedSupply(worker,new ItemStack(Items.GRAVEL,returning));}
    }

    static int availableGravel(AbstractEntityCitizen worker){
        int carried=0;
        var bag=worker.getCitizenData().getInventory();
        for(int i=0;i<bag.getSlots();i++){if(bag.getStackInSlot(i).is(Items.GRAVEL)){carried+=bag.getStackInSlot(i).getCount();}}
        var workplace=worker.getCitizenData().getWorkBuilding();
        if(workplace instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder builder){
            int committed=builder.getNeededResources().values().stream()
                .filter(line->line.getItemStack().is(Items.GRAVEL)).mapToInt(line->line.getAmount()).sum();
            carried=Math.max(0,carried-committed);
        }
        return carried;
    }

    static AbstractEntityCitizen carrier(IColony colony,ServerLevel level,IBuilding hall,
        java.util.List<AbstractEntityCitizen> candidates,AbstractEntityCitizen fallback){
        return candidates.stream().filter(worker->worker.getCitizenData().getSaturation()>=8
            && !FoundingTimber.carrying(worker) && !HutRecipeProcurement.onDelivery(worker)
            && HutRecipeProcurement.mayFinishFoundingPickup(colony,level,hall,worker))
            .filter(worker->{
                if(worker.getPersistentData().contains(SITE)){return true;}
                var bag=worker.getCitizenData().getInventory();
                for(int i=0;i<bag.getSlots();i++){
                    if(bag.getStackInSlot(i).is(Items.FLINT)){return true;}
                }
                return availableGravel(worker)>0;
            }).sorted(java.util.Comparator.comparingInt(worker->worker.getCitizenData().getJob()==null?0:1)).findFirst().orElse(fallback);
    }

    static String review(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen worker){
        var memory=worker.getPersistentData();
        var owner=HutPlacement.owner(colony,level);
        if(owner.getAbilities().instabuild || !colony.getPermissions().hasPermission(owner,Action.PLACE_BLOCKS)
            || !colony.getPermissions().hasPermission(owner,Action.BREAK_BLOCKS)){return null;}
        var zones=ProtectedZones.footprintsFor(colony);
        var roads=ColonyGrounds.get(level).roads(colony.getID()).values().stream().flatMap(java.util.Collection::stream)
            .map(p->net.minecraft.world.level.ChunkPos.asLong(p.getX(),p.getZ())).collect(java.util.stream.Collectors.toSet());
        java.util.function.Predicate<BlockPos> safe=p->level.isLoaded(p) && level.mayInteract(owner,p)
            && DistrictPlanning.claimedAnchor(colony,level,p) && level.getBlockEntity(p)==null
            && level.getBlockState(p.below()).isFaceSturdy(level,p.below(),Direction.UP)
            && !level.getBlockState(p.below()).is(Blocks.FARMLAND) && !level.getBlockState(p.below()).is(Blocks.DIRT_PATH)
            && zones.stream().noneMatch(z->z.intersects(p.getX(),p.getZ(),p.getX(),p.getZ()))
            && !roads.contains(net.minecraft.world.level.ChunkPos.asLong(p.getX(),p.getZ()))
            && colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(b->b.isInBuilding(p));
        BlockPos site=memory.contains(SITE)?BlockPos.of(memory.getLong(SITE)):null;
        if(site!=null && (!safe.test(site) || !level.isEmptyBlock(site) && !level.getBlockState(site).is(Blocks.GRAVEL))){
            memory.remove(SITE);site=null;
        }
        if(site!=null && level.getBlockState(site).is(Blocks.GRAVEL)){
            if(!HutRecipeProcurement.inReach(level,worker,site)){
                FoundingFood.walkToSupply(level,worker,site,hall.getID(),FoundingTimber.Raw.FLINT,ItemStack.EMPTY);
                return "walking to the paid gravel worksite";
            }
            return FoundingTimber.gather(colony,level,hall,rack,worker,FoundingTimber.Raw.FLINT,ItemStack.EMPTY,true,site);
        }
        var bag=worker.getCitizenData().getInventory();
        int slot=-1;
        for(int i=0;i<bag.getSlots();i++){if(bag.getStackInSlot(i).is(Items.GRAVEL)){slot=i;break;}}
        if(slot<0 || availableGravel(worker)==0){return null;}
        if(memory.getInt(ATTEMPTS)>=64){return "gravel work paused after 64 native attempts without flint; another legitimate source is needed";}
        if(site==null){
            var feet=worker.blockPosition();
            // The carrier may be inside the unfinished Hall's protected footprint.
            // Check a bounded set of exterior spokes, then physically walk there.
            // Adjacent cells are valid: a citizen cannot necessarily see the centre
            // of a ground block two cells away over the intervening ground.
            search:for(int distance=1;distance<=24;distance++){
                for(int dx=-1;dx<=1;dx++){
                    for(int dz=-1;dz<=1;dz++){
                        if(dx==0 && dz==0){continue;}
                        for(int dy=0;dy>=-1;dy--){
                            var at=feet.offset(dx*distance,dy,dz*distance);
                            if(level.isEmptyBlock(at) && safe.test(at)){site=at;break search;}
                        }
                    }
                }
            }
            if(site==null){return null;}
            memory.putLong(SITE,site.asLong());
        }
        if(!FoundingFood.approachFoundingTask(level,worker,site.below())){return "walking to place carried gravel for flint";}
        var previous=owner.getMainHandItem();
        var previousPosition=owner.position();
        try{
            owner.setPos(worker.position());
            owner.setItemInHand(InteractionHand.MAIN_HAND,bag.getStackInSlot(slot).copy());
            owner.gameMode.useItemOn(owner,level,owner.getMainHandItem(),InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atBottomCenterOf(site),Direction.UP,site.below(),false));
            bag.setStackInSlot(slot,owner.getMainHandItem().copy());
            if(!level.getBlockState(site).is(Blocks.GRAVEL)){return "waiting for permission and space to place carried gravel";}
            memory.putInt(ATTEMPTS,memory.getInt(ATTEMPTS)+1);
            worker.swing(InteractionHand.MAIN_HAND);
            return "placed one carried gravel block for native flint harvesting";
        }finally{owner.setItemInHand(InteractionHand.MAIN_HAND,previous);owner.setPos(previousPosition);}
    }
}
