// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.WeakHashMap;

/** A single paid foothold for an otherwise inaccessible founding field during Hall excavation. */
final class FoundingAccess {
    private record Step(BlockPos low,BlockPos block,BlockPos high){}
    private record Attempt(BlockPos target,Step step,long expires){}
    private static final Map<AbstractEntityCitizen,Attempt> attempts=new WeakHashMap<>();
    private static final Map<IColony,Long> lastSearch=new WeakHashMap<>();
    private FoundingAccess(){}

    static boolean enabled(IColony colony){
        return AutopilotConfig.hutProcurement(colony) && AutopilotConfig.live(colony,AutopilotConfig.FOUNDING_ACCESS_STEP)
            && GovernorSettings.mode(colony)==GovernorSettings.Mode.AUTO && GovernorSettings.permits(colony,StrategicPolicy.Category.SPENDING);
    }

    static boolean approach(ServerLevel level,AbstractEntityCitizen actor,BlockPos target){
        long now=level.getGameTime();
        if(WorkstationWalk.exhausted(actor,target) || target.equals(approachingExit.get(actor))){
            if(finishedHallExit(level,actor,target,now)){approachingExit.put(actor,target);return true;}
            approachingExit.remove(actor);
        }
        var attempt=attempts.get(actor);
        if(attempt!=null && now<attempt.expires() && attempt.step()==null){return false;}
        if(attempt==null || now>=attempt.expires() || !attempt.target().equals(target)){
            if(!WorkstationWalk.exhausted(actor,target) || HutRecipeProcurement.inReach(level,actor,target)){return false;}
            attempts.put(actor,new Attempt(target,null,now+120));
            var colony=actor.getCitizenData().getColony();
            var hall=colony.getServerBuildingManager().getTownHall();
            if(hall==null || hall.getBuildingLevel()!=0 || !enabled(colony) || actor.blockPosition().distSqr(hall.getID())>32*32
                || DashboardSiteSettings.protectedBuilding(colony,hall.getID()) || paidSlot(actor)<0 || !TickBudget.optional()){return false;}
            var order=order(colony,hall.getID());
            var saved=ScaffoldLeases.find(level);
            if(order==null || saved!=null && !saved.canExtendFoundingExit(colony.getID(),order.getID())){return false;}
            var last=lastSearch.get(colony);
            if(last!=null && now>=last && now-last<80){return false;}
            lastSearch.put(colony,now);
            TickBudget.spend(24);
            var step=find(level,WorkstationWalk.standingCell(level,actor),target);
            if(step==null || !permitted(colony,level,hall.getID(),step.block())){return false;}
            attempt=new Attempt(target,step,now+400);
            attempts.put(actor,attempt);
        }
        var step=attempt.step();
        if(!WorkstationWalk.approach(level,actor,step.low(),true)){return true;}
        attempts.put(actor,new Attempt(target,null,now+120));
        var colony=actor.getCitizenData().getColony();
        var hall=colony.getServerBuildingManager().getTownHall();
        if(hall==null || hall.getBuildingLevel()!=0 || !enabled(colony) || DashboardSiteSettings.protectedBuilding(colony,hall.getID())
            || !permitted(colony,level,hall.getID(),step.block()) || !HutRecipeProcurement.inReach(level,actor,step.block())){return false;}
        var order=order(colony,hall.getID());
        if(order==null || !WorkstationWalk.standable(level,step.high()) || !WorkstationWalk.standable(level,step.low())){return false;}
        var pos=step.block();
        var saved=ScaffoldLeases.get(level);
        int slot=paidSlot(actor);
        if(slot<0 || saved.manuallyReleased(colony.getID(),order.getID(),pos)){return false;}
        var old=level.getBlockState(pos);
        var placed=Blocks.COBBLESTONE.defaultBlockState();
        var lease=new ScaffoldLeases.Lease(colony.getID(),order.getID(),order.getWorkOrderType(),order.getTargetLevel(),hall.getID(),
            order.getStructurePack(),order.getStructurePath(),0,step.low(),step.high(),pos,old,placed);
        var snapshot=BlockSnapshot.create(level.dimension(),level,pos);
        if(!saved.reserve(lease)){return false;}
        var bag=actor.getCitizenData().getInventory();
        var paid=bag.extractItem(slot,1,false);
        boolean installed=false;
        try{
            if(paid.is(Blocks.COBBLESTONE.asItem()) && TemporaryScaffolding.setOwnedBlock(level,pos,placed)
                && !EventHooks.onBlockPlace(HutPlacement.owner(colony,level),snapshot,Direction.UP)
                && saved.at(pos)==lease && level.getBlockState(pos)==placed){
                installed=true;
                TemporaryScaffolding.report(colony,"Citizen #"+actor.getCitizenData().getId()+" spent one cobblestone on a food access step at "+pos.toShortString()+" for Town Hall order #"+order.getID());
                actor.swing(InteractionHand.MAIN_HAND);
            }
        }finally{
            if(!installed && saved.at(pos)==lease){
                if(level.getBlockState(pos)==placed){TemporaryScaffolding.setOwnedBlock(level,pos,old);}
                if(level.getBlockState(pos)==old && saved.release(lease)){
                    var rest=bag.insertItem(slot,paid,false);
                    if(!rest.isEmpty()){Block.popResource(level,actor.blockPosition(),rest);}
                }
            }
        }
        return installed;
    }

    private static WorkOrderBuilding order(IColony colony,BlockPos hall){
        return colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class).stream()
            .filter(o->o.getLocation().equals(hall) && o.getTargetLevel()==1 && o.getWorkOrderType()==com.minecolonies.api.colony.workorders.WorkOrderType.BUILD)
            .findFirst().orElse(null);
    }

    private static final Map<AbstractEntityCitizen,BlockPos> approachingExit=new WeakHashMap<>();
    private static final Map<IColony,String> exitReview=new WeakHashMap<>();
    static String exitStatus(IColony colony){return exitReview.getOrDefault(colony,"no failed food route reviewed");}
    private static final String EXIT = "colonyautopilot:founding_earth_exit";

    // Cut a single, two-tread exit in the exterior earth bank of a finished Hall.
    // Retain the selected approach on its rack across worker changes and reloads.
    private static boolean finishedHallExit(ServerLevel level,AbstractEntityCitizen actor,BlockPos target,long now){
        if(actor.getCitizenData().getSaturation()>=6){return false;}
        var colony=actor.getCitizenData().getColony();
        var hall=colony.getServerBuildingManager().getTownHall();
        if(hall==null || hall.getBuildingLevel()!=1 || actor.blockPosition().distSqr(hall.getID())>32*32
            || !enabled(colony) || !AutopilotConfig.live(colony,AutopilotConfig.FOUNDING_EARTH_EXIT)
            || !HutRecipeProcurement.withoutWarehouse(colony) || DashboardSiteSettings.protectedBuilding(colony,hall.getID())
            || !(level.getBlockEntity(hall.getID()) instanceof com.minecolonies.core.tileentities.TileEntityRack rack)){return false;}
        var saved=rack.getPersistentData();
        var data=saved.getLongArray(EXIT);
        if(data.length==1){return false;}
        if(data.length!=2){
            var last=lastSearch.get(colony);
            if(last!=null && now>=last && now-last<200 || !TickBudget.optional()){return false;}
            lastSearch.put(colony,now);
            TickBudget.spend(24);
            exitReview.put(colony,"checking whether the hungry worker is trapped inside the Hall");
            var from=WorkstationWalk.standingCell(level,actor);
            if(!hall.isInBuilding(from)){return false;}
            var reachable=walk(level,from,target,null,false);
            if(reachable.size()>=768 || reachable.stream().anyMatch(p->HutRecipeProcurement.visibleFromStand(level,p,target))){return false;}
            exitReview.put(colony,"searching the exterior dirt bank for a safe exit");
            int routeChecks=0;
            for(var base:reachable.stream().sorted(Comparator.comparingDouble(p->p.distSqr(from))).toList()){
                for(var side:Direction.Plane.HORIZONTAL){
                    var first=base.relative(side);
                    var second=first.relative(side);
                    var end=second.relative(side).above(3);
                    if(!insideHallSchematic(hall,base)
                        || !naturalBank(level,first.above()) || !naturalBank(level,first.above(2)) || !naturalBank(level,second.above(2))
                        || !level.isEmptyBlock(first.above(3)) || !level.isEmptyBlock(second.above(3))
                        || !WorkstationWalk.standable(level,end) || !level.getBlockState(first).isFaceSturdy(level,first,Direction.UP)
                        || !level.getBlockState(second.above()).isFaceSturdy(level,second.above(),Direction.UP)
                        || !editableBank(colony,level,first.above()) || !editableBank(colony,level,first.above(2)) || !editableBank(colony,level,second.above(2))
                        ){continue;}
                    exitReview.put(colony,"checking the path from the bank to the food");
                    if(++routeChecks>3){return false;}
                    if(!walk(level,end,target,null,false).stream().anyMatch(p->HutRecipeProcurement.visibleFromStand(level,p,target))){continue;}
                    exitReview.put(colony,"selected an exterior earth stair at "+first.toShortString());
                    data=new long[]{first.asLong(),second.asLong()};
                    saved.putLongArray(EXIT,data);rack.setChanged();break;
                }
                if(data.length==2){break;}
            }
        }
        if(data.length!=2){return false;}
        var first=BlockPos.of(data[0]);var second=BlockPos.of(data[1]);
        if(first.distManhattan(second)!=1 || first.getY()!=second.getY() || first.distSqr(hall.getID())>32*32){return false;}
        var owner=HutPlacement.owner(colony,level);
        for(var cut:java.util.List.of(first.above(2),first.above(),second.above(2))){
            if(!level.isLoaded(cut)){return false;}
            if(level.isEmptyBlock(cut)){continue;}
            if(!naturalBank(level,cut) || !editableBank(colony,level,cut)
                || !level.getEntitiesOfClass(LivingEntity.class,new AABB(cut.above())).isEmpty()){return false;}
            if(!HutRecipeProcurement.inReach(level,actor,cut)){
                WorkstationWalk.approach(level,actor,cut);return true;
            }
            var state=level.getBlockState(cut);
            if(net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(level,cut,state,owner)).isCanceled()
                || level.getBlockState(cut)!=state){return false;}
            if(level.destroyBlock(cut,true,actor)){
                actor.swing(InteractionHand.MAIN_HAND);
                TemporaryScaffolding.report(colony,"Citizen opened an earth step outside the Town Hall at "+cut.toShortString());
                return true;
            }
            return false;
        }
        exitReview.put(colony,"finished the exterior earth stair at "+first.toShortString());
        saved.putLongArray(EXIT,new long[]{first.asLong()});rack.setChanged();return false;
    }

    private static boolean naturalBank(ServerLevel level,BlockPos at){
        var state=level.getBlockState(at);
        return state.is(Blocks.DIRT) || state.is(Blocks.GRASS_BLOCK);
    }

    private static boolean insideHallSchematic(com.minecolonies.api.colony.buildings.IBuilding hall,BlockPos at){
        var corners=hall.getCorners();
        return net.minecraft.world.level.levelgen.structure.BoundingBox.fromCorners(corners.getA(),corners.getB()).isInside(at);
    }

    private static boolean editableBank(IColony colony,ServerLevel level,BlockPos at){
        var owner=HutPlacement.owner(colony,level);
        return level.isLoaded(at) && level.mayInteract(owner,at) && DistrictPlanning.claimedAnchor(colony,level,at)
            && colony.getPermissions().hasPermission(owner,Action.BREAK_BLOCKS)
            // MineColonies pads isInBuilding by one block outside the actual corners. The first tread is in that apron.
            && colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(b->b==colony.getServerBuildingManager().getTownHall()
                ? insideHallSchematic(b,at) : b.isInBuilding(at))
            && ProtectedZones.footprintsFor(colony).stream().noneMatch(z->z.intersects(at.getX(),at.getZ(),at.getX(),at.getZ()))
            && DashboardSiteSettings.pinnedRoadFootprints(colony).stream().noneMatch(z->z.intersects(at.getX(),at.getZ(),at.getX(),at.getZ()));
    }

    private static int paidSlot(AbstractEntityCitizen actor){
        if(HutRecipeProcurement.onDelivery(actor) || FoundingTimber.carrying(actor)){return -1;}
        var bag=actor.getCitizenData().getInventory();
        for(int slot=0;slot<bag.getSlots();slot++){
            if(bag.extractItem(slot,1,true).is(Blocks.COBBLESTONE.asItem())){return slot;}
        }
        return -1;
    }

    private static boolean permitted(IColony colony,ServerLevel level,BlockPos hall,BlockPos pos){
        var owner=HutPlacement.owner(colony,level);
        return !pos.equals(hall) && pos.distSqr(hall)<=32*32 && level.isLoaded(pos) && level.isEmptyBlock(pos)
            && level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)
            && HousingCommutes.headroom(level,pos.above()) && HousingCommutes.headroom(level,pos.above(2))
            && DistrictPlanning.claimedAnchor(colony,level,pos) && level.mayInteract(owner,pos)
            && colony.getPermissions().hasPermission(owner,Action.PLACE_BLOCKS)
            && ProtectedZones.footprintsFor(colony).stream().noneMatch(z->z.intersects(pos.getX(),pos.getZ(),pos.getX(),pos.getZ()))
            && DashboardSiteSettings.pinnedRoadFootprints(colony).stream().noneMatch(z->z.intersects(pos.getX(),pos.getZ(),pos.getX(),pos.getZ()))
            && colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(b->!b.getID().equals(hall) && b.isInBuilding(pos))
            && level.getEntitiesOfClass(LivingEntity.class,new AABB(pos)).isEmpty();
    }

    private static Step find(ServerLevel level,BlockPos from,BlockPos target){
        var reachable=walk(level,from,target,null,false);
        // An incomplete limited search cannot establish that a new block is necessary.
        if(reachable.size()>=768 || reachable.stream().anyMatch(p->HutRecipeProcurement.visibleFromStand(level,p,target))){return null;}
        var choices=new java.util.ArrayList<Step>();
        for(var pos:reachable){
            if(!level.isEmptyBlock(pos) || !HousingCommutes.headroom(level,pos.above(2))){continue;}
            for(var side:Direction.Plane.HORIZONTAL){
                var high=pos.relative(side).above(2);
                var low=pos.relative(side.getOpposite());
                if(reachable.contains(low) && !reachable.contains(high) && WorkstationWalk.standable(level,high)){
                    choices.add(new Step(low,pos,high));
                }
            }
        }
        choices.sort(Comparator.comparingDouble(s->s.high().distSqr(target)+s.low().distSqr(from)*0.25));
        for(var candidate:choices.stream().limit(3).toList()){
            if(walk(level,candidate.high(),target,null,false).stream().anyMatch(p->HutRecipeProcurement.visibleFromStand(level,p,target))){return candidate;}
        }
        return null;
    }

    static boolean safeWithout(ServerLevel level,ScaffoldLeases.Lease lease){
        return walk(level,lease.before(),lease.after(),lease.pos(),true).contains(lease.after());
    }

    private static LinkedHashSet<BlockPos> walk(ServerLevel level,BlockPos from,BlockPos target,BlockPos ignore,boolean exact){
        var seen=new LinkedHashSet<BlockPos>();
        var queue=new ArrayDeque<BlockPos>();
        queue.add(from);seen.add(from);
        while(!queue.isEmpty() && seen.size()<768){
            var at=queue.removeFirst();
            if(exact?at.equals(target):HutRecipeProcurement.visibleFromStand(level,at,target)){break;}
            for(var side:Direction.Plane.HORIZONTAL){
                for(int dy=-1;dy<=1;dy++){
                    var next=at.relative(side).above(dy);
                    if(next.equals(ignore) || next.below().equals(ignore) || next.distSqr(from)>48*48 || seen.contains(next)
                        || !WorkstationWalk.standable(level,next) || dy==1 && !HousingCommutes.headroom(level,at.above(2))
                        || dy==-1 && !HousingCommutes.headroom(level,next.above(2))){continue;}
                    seen.add(next);queue.add(next);
                }
            }
        }
        return seen;
    }
}
