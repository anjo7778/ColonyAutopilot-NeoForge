// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.util.constant.TagConstants;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.Direction.Plane;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.minecraft.world.level.levelgen.Heightmap;

final class FoundingQuarryAccess {
   private static final int SEARCH_LIMIT = 4096;
   private static final int RANGE = 96;
   private static final TagKey<Block> DANGEROUS = TagKey.create(Registries.BLOCK, TagConstants.DANGEROUS_BLOCKS);
   private static final Map<AbstractEntityCitizen, FoundingQuarryAccess.Attempt> attempts = new WeakHashMap<>();

    private FoundingQuarryAccess(){}

    static Proof afterRemoval(ServerLevel level,IBuilding hall,AbstractEntityCitizen actor,BlockPos crown){
        return afterRemoval(level,hall,actor,crown,false);
    }

    static Proof afterRemovalActive(ServerLevel level,IBuilding hall,AbstractEntityCitizen actor,BlockPos crown){
        return afterRemoval(level,hall,actor,crown,true);
    }

   static FoundingQuarryAccess.Proof afterRemovalActive(ServerLevel level, IBuilding owner, BlockPos storage, AbstractEntityCitizen actor, BlockPos crown) {
      return afterRemoval(level, owner, storage, actor, crown, true);
   }

   private static FoundingQuarryAccess.Proof afterRemoval(ServerLevel level, IBuilding hall, AbstractEntityCitizen actor, BlockPos crown, boolean active) {
      return afterRemoval(level, hall, hall.getID(), actor, crown, active);
   }

   private static FoundingQuarryAccess.Proof afterRemoval(
      ServerLevel level, IBuilding hall, BlockPos storage, AbstractEntityCitizen actor, BlockPos crown, boolean active
   ) {
      if (!active
         || WorkstationWalk.activeDryFooting(level, actor) && WorkstationWalk.entityActive(level, crown) && WorkstationWalk.entityActive(level, storage)) {
         FoundingQuarryAccess.Budget budget = new FoundingQuarryAccess.Budget();
         List<BlockPos> removed = List.of(crown.immutable());
         BlockPos feet = WorkstationWalk.standingCell(level, actor);
         BlockPos after = feet.below().equals(crown) ? crown : feet;
         return search(hall.getColony(), level, after, storage, removed, budget, active).proof();
      } else {
         return null;
      }
   }

    static Proof fromStand(IColony colony,ServerLevel level,IBuilding hall,BlockPos stand){
        return search(colony,level,stand,hall.getID(),List.of(),new Budget()).proof();
    }

    static Proof fromActiveStand(IColony colony,ServerLevel level,IBuilding hall,BlockPos stand){
        return search(colony,level,stand,hall.getID(),List.of(),new Budget(),true).proof();
    }

   static FoundingQuarryAccess.Proof fromActiveStand(IColony colony, ServerLevel level, BlockPos storage, BlockPos stand) {
      return search(colony, level, stand, storage, List.of(), new FoundingQuarryAccess.Budget(), true).proof();
   }

    static Proof afterRemovalToStand(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen actor,
        BlockPos block,BlockPos next){
        return afterRemovalToStand(colony,level,hall,actor,block,next,false);
    }

    static Proof afterRemovalToActiveStand(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen actor,
        BlockPos block,BlockPos next){
        return afterRemovalToStand(colony,level,hall,actor,block,next,true);
    }

    private static Proof afterRemovalToStand(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen actor,
        BlockPos block,BlockPos next,boolean active){
        var actual=afterRemoval(level,hall,actor,block,active);
        if(actual==null){return null;}
        var future=search(colony,level,next,hall.getID(),List.of(block.immutable()),new Budget(),active).proof();
        return future==null?null:new Proof(actual.hall(),actual.removed(),actual.steps(),future);
    }

    static Review review(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen actor,BlockPos target){
        if(!WorkstationWalk.exhausted(actor,target)){return null;}
        var person=actor.getCitizenData();
        if(person==null || person.getColony()!=colony || actor.level()!=level || !actor.isAlive() || !actor.onGround()
            || person.isChild() || person.isPaused() || person.isAsleep() || FoundingFood.nativeResting(actor)
            || person.getSaturation()<6 || actor.getHealth()<actor.getMaxHealth()*.8F || actor.getTarget()!=null || actor.isPassenger()
            || WorkforceDirector.protectedEmployment(colony,person) || CareerDirector.training(person)
            || EmergencyDirector.active(colony,EmergencyDirector.Kind.DEFENSE) || EmergencyDirector.active(colony,EmergencyDirector.Kind.MEDICAL)
            || !AutopilotConfig.hutProcurement(colony) || !AutopilotConfig.live(colony,AutopilotConfig.GROWTH_ENABLED)
            || GovernorSettings.mode(colony)!=GovernorSettings.Mode.AUTO || !GovernorSettings.permits(colony,StrategicPolicy.Category.SPENDING)
            || !(HutRecipeProcurement.onDelivery(actor) || FoundingTimber.carrying(actor)) || !HutRecipeProcurement.withoutWarehouse(colony)
            || DashboardSiteSettings.protectedBuilding(colony,hall.getID()) || actor.blockPosition().distSqr(hall.getID())>RANGE*RANGE
            || actor.getBlockY()<hall.getID().getY()-2){return null;}
        var from=WorkstationWalk.standingCell(level,actor);
        long now=level.getGameTime();
        var previous=attempts.get(actor);
        if(previous!=null && previous.target().equals(target) && previous.start().distSqr(from)<=1 && previous.expires()>now
            && previous.expires()-now<=80){
            // A successful plan is rechecked by the real mining transaction. A
            // completed cut cannot be replayed because its crown no longer exists.
            if(previous.review()==null || previous.review().cut()==null || validCut(colony,level,hall,actor,previous.review().cut())){
                return previous.review();
            }
        }
        var budget=new Budget();
        var current=search(colony,level,from,hall.getID(),List.of(),budget);
        if(current.proof()!=null){attempts.put(actor,new Attempt(from,target,now+80,null));return null;}
        if(!current.exhausted()){
            return remember(actor,from,target,now,new Review(null,"waiting for a proved walking return from the quarry; the bounded route search is incomplete"));
        }
        var tool=FoundingTimber.pickaxe(actor);
        if(tool.isEmpty()){
            return remember(actor,from,target,now,new Review(null,"a trapped founding carrier needs an existing usable pickaxe for a safe quarry exit"));
        }
        // Native navigation may move within the pocket between reviews. Finish
        // an already opened, still reachable two-block exit before surveying a
        // different crown; otherwise each new stand can abandon the paid upper
        // cut and mine another column without completing a way out.
        if(previous!=null && previous.target().equals(target) && previous.expires()>now && previous.expires()-now<=80
            && previous.review()!=null && previous.review().cut()!=null){
            var old=previous.review().cut();var planned=old.proof().removed();
            if(planned.size()==2 && old.proof().hall().equals(hall.getID()) && level.isEmptyBlock(planned.getFirst())){
                var remaining=planned.get(1);
                if(raw(level,remaining)!=null && mineable(colony,level,remaining,tool) && inMiningReach(level,actor,remaining)){
                    var proof=search(colony,level,from,hall.getID(),List.of(remaining),budget).proof();
                    var cut=proof==null?null:new Cut(raw(level,remaining),remaining,proof);
                    if(cut!=null && validCut(colony,level,hall,actor,cut)){
                        return remember(actor,from,target,now,new Review(cut,"finishing the remaining paid surface step for the quarry return"));
                    }
                }
            }
        }
        var candidates=new ArrayList<BlockPos>();
        for(int x=from.getX()-3;x<=from.getX()+3;x++){
            for(int z=from.getZ()-3;z<=from.getZ()+3;z++){
                if(!level.hasChunk(x>>4,z>>4)){continue;}
                int top=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)-1;
                var crown=new BlockPos(x,top,z);
                if(top<from.getY()+1 || top>from.getY()+3 || top<hall.getID().getY()-1
                    || raw(level,crown)==null || !mineable(colony,level,crown,tool)
                    || !inMiningReach(level,actor,crown)){continue;}
                candidates.add(crown);
            }
        }
        candidates.sort(Comparator.comparingDouble((BlockPos at)->at.distSqr(from)+at.distSqr(hall.getID())*.05).thenComparing(BlockPos::compareTo));
        for(var crown:candidates.stream().limit(12).toList()){
            for(int count=1;count<=2;count++){
                if(tool.isDamageableItem() && tool.getMaxDamage()-tool.getDamageValue()<count){continue;}
                var removed=new ArrayList<BlockPos>();
                boolean allowed=true;
                for(int i=0;i<count;i++){
                    var cut=crown.below(i);
                    if(raw(level,cut)==null || cut.getY()<hall.getID().getY()-1 || !mineable(colony,level,cut,tool)){allowed=false;break;}
                    removed.add(cut);
                }
                if(!allowed || !level.getBlockState(crown.below(count)).isFaceSturdy(level,crown.below(count),Direction.UP)){continue;}
                var opened=search(colony,level,from,hall.getID(),removed,budget);
                if(opened.proof()!=null){
                    return remember(actor,from,target,now,new Review(new Cut(raw(level,crown),crown,opened.proof()),
                        "mining an in-reach surface step to return the existing paid quarry cargo"));
                }
                if(budget.remaining<=0){break;}
            }
            if(budget.remaining<=0){break;}
        }
        return remember(actor,from,target,now,new Review(null,"the founding carrier is trapped in the quarry; no permitted two-block surface exit is proved"));
    }

    static boolean validCut(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen actor,Cut cut){
        var blocks=cut.proof().removed();
        if(blocks.isEmpty() || blocks.size()>2 || !blocks.getFirst().equals(cut.block()) || !cut.proof().hall().equals(hall.getID())
            || !WorkstationWalk.standingCell(level,actor).equals(cut.proof().steps().getFirst()) || !inMiningReach(level,actor,cut.block())){return false;}
        var tool=FoundingTimber.pickaxe(actor);
        if(tool.isEmpty() || tool.isDamageableItem() && tool.getMaxDamage()-tool.getDamageValue()<blocks.size()){return false;}
        for(int i=0;i<blocks.size();i++){
            var at=blocks.get(i);
            if(!at.equals(cut.block().below(i)) || at.getY()<hall.getID().getY()-1 || raw(level,at)==null || !mineable(colony,level,at,tool)){return false;}
        }
        return cut.proof().valid(colony,level);
    }

    static boolean inMiningReach(ServerLevel level,AbstractEntityCitizen actor,BlockPos at){
        if(!level.isLoaded(at) || level.isEmptyBlock(at)){return false;}
        var eyes=actor.getEyePosition();
        for(double x:new double[]{.001,.5,.999}){
            for(double y:new double[]{.001,.5,.999}){
                for(double z:new double[]{.001,.5,.999}){
                    var point=net.minecraft.world.phys.Vec3.atLowerCornerOf(at).add(x,y,z);
                    if(eyes.distanceToSqr(point)>13){continue;}
                    var hit=level.clip(new net.minecraft.world.level.ClipContext(eyes,point,net.minecraft.world.level.ClipContext.Block.OUTLINE,
                        net.minecraft.world.level.ClipContext.Fluid.NONE,actor));
                    if(hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK && hit.getBlockPos().equals(at)){return true;}
                }
            }
        }
        return false;
    }

    private static Review remember(AbstractEntityCitizen actor,BlockPos from,BlockPos target,long now,Review review){
        attempts.put(actor,new Attempt(from.immutable(),target.immutable(),now+80,review));return review;
    }

    private static FoundingTimber.Raw raw(ServerLevel level,BlockPos at){
        var block=level.getBlockState(at);
        if(block.is(Blocks.STONE)){return FoundingTimber.Raw.STONE;}
        if(block.is(Blocks.DIORITE)){return FoundingTimber.Raw.DIORITE;}
        if(block.is(BlockTags.COAL_ORES)){return FoundingTimber.Raw.COAL;}
        return block.is(BlockTags.IRON_ORES)?FoundingTimber.Raw.IRON:null;
    }

    private static boolean mineable(IColony colony,ServerLevel level,BlockPos at,ItemStack tool){
        var owner=HutPlacement.owner(colony,level);
        if(!level.isLoaded(at) || level.getBlockEntity(at)!=null || !tool.isCorrectToolForDrops(level.getBlockState(at))
            || !level.getBlockState(at.below()).isFaceSturdy(level,at.below(),Direction.UP)
            || !colony.getPermissions().hasPermission(owner,Action.BREAK_BLOCKS) || !level.mayInteract(owner,at)
            || !DistrictPlanning.claimedAnchor(colony,level,at)
            || colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(building->building.isInBuilding(at))
            || ProtectedZones.footprintsFor(colony).stream().anyMatch(plot->plot.intersects(at.getX(),at.getZ(),at.getX(),at.getZ()))
            || DashboardSiteSettings.pinnedRoadFootprints(colony).stream().anyMatch(plot->plot.intersects(at.getX(),at.getZ(),at.getX(),at.getZ()))){return false;}
        return ColonyGrounds.get(level).roads(colony.getID()).values().stream().flatMap(List::stream)
            .noneMatch(pos->pos.getX()==at.getX() && pos.getZ()==at.getZ());
    }

    private static Search search(IColony colony,ServerLevel level,BlockPos start,BlockPos hall,List<BlockPos> removed,Budget budget){
        return search(colony,level,start,hall,removed,budget,false);
    }

    private static Search search(IColony colony,ServerLevel level,BlockPos start,BlockPos hall,List<BlockPos> removed,Budget budget,boolean active){
        var cleared=new HashSet<>(removed);
        if(start.distSqr(hall)>RANGE*RANGE || active && (!WorkstationWalk.entityActive(level,hall)
            || !WorkstationWalk.entityActive(level,start) || removed.stream().anyMatch(at->!WorkstationWalk.entityActive(level,at)))
            || !standable(level,start,cleared)){return new Search(null,false);}
        var protectedPlots=ProtectedZones.footprintsFor(colony);
        var goals=BlockPos.betweenClosedStream(hall.offset(-3,-4,-3),hall.offset(3,1,3))
            .filter(at->DistrictPlanning.claimedAnchor(colony,level,at)
                && protectedPlots.stream().noneMatch(plot->plot.intersects(at.getX(),at.getZ(),at.getX(),at.getZ()))
                && (!active || WorkstationWalk.entityActive(level,at))
                && standable(level,at,cleared) && HutRecipeProcurement.visibleFromStand(level,at,hall))
            .map(BlockPos::immutable).toList();
        if(goals.isEmpty()){return new Search(null,false);}
        var targets=new HashSet<>(goals);
        var frontier=new PriorityQueue<Node>(Comparator.comparingInt((Node n)->n.distance()+n.remaining())
            .thenComparingInt(Node::remaining).thenComparing(Node::pos));
        var distance=new HashMap<BlockPos,Integer>();var parent=new HashMap<BlockPos,BlockPos>();
        distance.put(start,0);parent.put(start,start);frontier.add(new Node(start,0,remaining(start,goals)));
        while(!frontier.isEmpty() && budget.remaining-->0){
            var current=frontier.remove();
            if(distance.get(current.pos())!=current.distance()){continue;}
            if(targets.contains(current.pos())){
                var path=new java.util.ArrayDeque<BlockPos>();
                for(var at=current.pos();;at=parent.get(at)){path.addFirst(at);if(at.equals(start)){break;}}
                return new Search(new Proof(hall.immutable(),List.copyOf(removed),List.copyOf(path),null),false);
            }
            for(var side:Direction.Plane.HORIZONTAL){
                for(int dy=-1;dy<=1;dy++){
                    var next=current.pos().relative(side).above(dy);
                    if(next.distSqr(hall)>RANGE*RANGE || distance.getOrDefault(next,Integer.MAX_VALUE)<=current.distance()+1
                        || active && !WorkstationWalk.entityActive(level,next)
                        || !edge(level,current.pos(),next,cleared)){continue;}
                    distance.put(next,current.distance()+1);parent.put(next,current.pos());
                    frontier.add(new Node(next,current.distance()+1,remaining(next,goals)));
                }
            }
        }
        return new Search(null,frontier.isEmpty());
    }

    private static boolean permittedGoal(IColony colony,ServerLevel level,BlockPos at){
        return DistrictPlanning.claimedAnchor(colony,level,at)
            && ProtectedZones.footprintsFor(colony).stream().noneMatch(plot->plot.intersects(at.getX(),at.getZ(),at.getX(),at.getZ()));
    }

    private static int remaining(BlockPos from,List<BlockPos> goals){
        int best=Integer.MAX_VALUE;
        for(var at:goals){best=Math.min(best,Math.max(Math.abs(from.getX()-at.getX())+Math.abs(from.getZ()-at.getZ()),Math.abs(from.getY()-at.getY())));}
        return best;
    }

    private static boolean edge(ServerLevel level,BlockPos from,BlockPos to,Set<BlockPos> cleared){
        int dy=to.getY()-from.getY();
        return Math.abs(to.getX()-from.getX())+Math.abs(to.getZ()-from.getZ())==1 && Math.abs(dy)<=1
            && standable(level,to,cleared) && (dy<=0 || headroom(level,from.above(2),cleared))
            && (dy>=0 || headroom(level,to.above(2),cleared));
    }

    private static boolean standable(ServerLevel level,BlockPos feet,Set<BlockPos> cleared){
        if(cleared.contains(feet.below())){return false;}
        if(!cleared.contains(feet) && !cleared.contains(feet.above())){return WorkstationWalk.standable(level,feet);}
        return level.isLoaded(feet.below()) && headroom(level,feet,cleared) && headroom(level,feet.above(),cleared)
            && level.getBlockState(feet.below()).getFluidState().isEmpty()
            && !level.getBlockState(feet.below()).is(DANGEROUS)
            && level.getBlockState(feet.below()).isFaceSturdy(level,feet.below(),Direction.UP);
    }

    private static boolean headroom(ServerLevel level,BlockPos at,Set<BlockPos> cleared){
        return level.isLoaded(at) && !level.isOutsideBuildHeight(at) && (cleared.contains(at) || HousingCommutes.headroom(level,at));
    }

   private record Attempt(BlockPos start, BlockPos target, long expires, FoundingQuarryAccess.Review review) {
   }

   private static final class Budget {
      int remaining = 4096;
   }

   record Cut(FoundingTimber.Raw raw, BlockPos block, FoundingQuarryAccess.Proof proof) {
   }

   private record Node(BlockPos pos, int distance, int remaining) {
   }

   record Proof(BlockPos hall, List<BlockPos> removed, List<BlockPos> steps, FoundingQuarryAccess.Proof actorReturn) {
        boolean valid(IColony colony,ServerLevel level){
            return valid(colony,level,false);
        }

        boolean validActive(IColony colony,ServerLevel level){
            return valid(colony,level,true);
        }

        private boolean valid(IColony colony,ServerLevel level,boolean active){
            if(active && (!WorkstationWalk.entityActive(level,hall)
                || removed.stream().anyMatch(at->!WorkstationWalk.entityActive(level,at))
                || steps.stream().anyMatch(at->!WorkstationWalk.entityActive(level,at)))){return false;}
            var cleared=new HashSet<>(removed);
            if(steps.isEmpty() || !standable(level,steps.getFirst(),cleared)){return false;}
            for(int i=1;i<steps.size();i++){
                if(!edge(level,steps.get(i-1),steps.get(i),cleared)){return false;}
            }
            return permittedGoal(colony,level,steps.getLast()) && HutRecipeProcurement.visibleFromStand(level,steps.getLast(),hall)
                && (actorReturn==null || actorReturn.valid(colony,level,active));
        }
   }

   record Review(FoundingQuarryAccess.Cut cut, String hold) {
   }

   private record Search(FoundingQuarryAccess.Proof proof, boolean exhausted) {
   }
}
