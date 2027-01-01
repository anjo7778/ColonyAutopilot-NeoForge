// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

final class WorkstationWalk {
   private static final Map<AbstractEntityCitizen, WorkstationWalk.Route> routes = new WeakHashMap<>();
   private static final Map<AbstractEntityCitizen, WorkstationWalk.TableApproach> tableApproaches = new WeakHashMap<>();
   private static final int APPROACH_SEARCH_NODES = 4096;
   private static final Map<AbstractEntityCitizen, WorkstationWalk.DryRoute> dryRoutes = new WeakHashMap<>();

    private WorkstationWalk(){}

    static boolean dryFooting(ServerLevel level,AbstractEntityCitizen worker){
        return worker.onGround() && standable(level,standingCell(level,worker))
            && level.getFluidState(worker.blockPosition()).isEmpty()
            && level.getFluidState(worker.blockPosition().above()).isEmpty();
    }

    static boolean entityActive(ServerLevel level,BlockPos at){
        return level.isLoaded(at) && level.isPositionEntityTicking(at);
    }

    static boolean activeDryFooting(ServerLevel level,AbstractEntityCitizen worker){
        return entityActive(level,worker.blockPosition()) && dryFooting(level,worker);
    }

   static BlockPos prepareDry(ServerLevel level, AbstractEntityCitizen worker, BlockPos target, boolean exact, boolean timber) {
      WorkstationWalk.DryRoute previous = dryRoutes.get(worker);
      if (matches(previous, target, exact, timber, level.getGameTime())
         && dryActivityValid(level, previous)
         && retainedDryPosition(level, worker, previous)
         && dryStepsValid(level, previous)) {
         return previous.endpoint;
      }

      dryRoutes.remove(worker);
      if (entityActive(level, target) && activeDryFooting(level, worker)) {
         BlockPos start = standingCell(level, worker);
         Predicate<BlockPos> usable = at -> exact
            ? at.equals(target)
            : HutRecipeProcurement.visibleFromStand(level, at, target)
               || timber && FoundingTimber.visibleLogFace(level, Vec3.atBottomCenterOf(at).add(0.0, 1.5, 0.0), target);
         ArrayDeque<BlockPos> path = new ArrayDeque<>();
         if (!usable.test(start)) {
            IColony colony = worker.getCitizenData().getColony();
            List<SiteSelector.Footprint> protectedPlots = ProtectedZones.footprintsFor(colony);
            List<BlockPos> goals = BlockPos.betweenClosedStream(target.offset(-3, -4, -3), target.offset(3, 1, 3))
               .filter(
                  at -> DistrictPlanning.claimedAnchor(colony, level, at)
                     && protectedPlots.stream().noneMatch(plot -> plot.intersects(at.getX(), at.getZ(), at.getX(), at.getZ()))
                     && entityActive(level, at)
                     && standable(level, at)
                     && usable.test(at)
               )
               .<BlockPos>map(BlockPos::immutable)
               .toList();
            path = interactionRoute(level, start, target, goals, at -> entityActive(level, at));
            if (path.isEmpty()) {
               return null;
            }
         }

         WorkstationWalk.DryRoute accepted = new WorkstationWalk.DryRoute(target, start, path, exact, timber, level.getGameTime() + 1200L);
         if (dryActivityValid(level, accepted) && dryStepsValid(level, accepted)) {
            dryRoutes.put(worker, accepted);
            return accepted.endpoint;
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   static BlockPos prepareDryReturn(ServerLevel level, AbstractEntityCitizen worker, IBuilding hall) {
      return prepareDryReturn(level, worker, hall, hall.getID());
   }

   static BlockPos prepareDryReturn(ServerLevel level, AbstractEntityCitizen worker, IBuilding hall, BlockPos target) {
      if (!FoundingTimber.dryCargo(worker, target)) {
         dryRoutes.remove(worker);
         return null;
      }

      WorkstationWalk.DryRoute previous = dryRoutes.get(worker);
      if (matches(previous, target, false, false, level.getGameTime())
         && dryActivityValid(level, previous)
         && retainedDryPosition(level, worker, previous)
         && dryStepsValid(level, previous)) {
         return previous.endpoint;
      }

      dryRoutes.remove(worker);
      if (entityActive(level, target) && activeDryFooting(level, worker)) {
         BlockPos start = standingCell(level, worker);
         FoundingQuarryAccess.Proof proof = FoundingQuarryAccess.fromActiveStand(hall.getColony(), level, target, start);
         if (proof != null
            && proof.hall().equals(target)
            && proof.removed().isEmpty()
            && proof.actorReturn() == null
            && !proof.steps().isEmpty()
            && proof.steps().getFirst().equals(start)
            && proof.validActive(hall.getColony(), level)) {
            ArrayDeque<BlockPos> steps = new ArrayDeque<>(proof.steps());
            steps.removeFirst();
            WorkstationWalk.DryRoute accepted = new WorkstationWalk.DryRoute(target, start, steps, false, false, level.getGameTime() + 1200L);
            if (dryActivityValid(level, accepted) && dryStepsValid(level, accepted)) {
               dryRoutes.put(worker, accepted);
               return accepted.endpoint;
            } else {
               return null;
            }
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

    static DryStatus approachDry(ServerLevel level,AbstractEntityCitizen worker,BlockPos target,boolean exact,boolean timber){
        return approachDry(level,worker,target,exact,timber,null);
    }

   static WorkstationWalk.DryStatus approachDryToWork(ServerLevel level, AbstractEntityCitizen worker, BlockPos stand, BlockPos work) {
      if (work == null) {
         worker.getNavigation().stop();
         return unavailableDry(worker);
      } else {
         return approachDry(level, worker, stand, true, false, work);
      }
   }

   private static WorkstationWalk.DryStatus approachDry(
      ServerLevel level, AbstractEntityCitizen worker, BlockPos target, boolean exact, boolean timber, BlockPos work
   ) {
      worker.getNavigation().stop();
      WorkstationWalk.DryRoute route = dryRoutes.get(worker);
      if (matches(route, target, exact, timber, level.getGameTime())
         && dryActivityValid(level, route)
         && retainedDryPosition(level, worker, route)
         && (work == null || route.endpoint.equals(target) && entityActive(level, work))) {
         boolean arrived = work != null
            ? standingCell(level, worker).equals(target) && HutRecipeProcurement.inReach(level, worker, work)
            : (
               exact
                  ? worker.position().distanceToSqr(Vec3.atBottomCenterOf(target)) < 0.4
                  : HutRecipeProcurement.inReach(level, worker, target) || timber && FoundingTimber.visibleLogFace(level, worker.getEyePosition(), target)
            );
         if (arrived && activeDryFooting(level, worker)) {
            dryRoutes.remove(worker);
            worker.getMoveControl().setWantedPosition(worker.getX(), worker.getY(), worker.getZ(), 0.0);
            return WorkstationWalk.DryStatus.ARRIVED;
         }

         while (!route.steps.isEmpty()) {
            BlockPos next = route.steps.getFirst();
            if (!dryEdge(level, route.from, next)) {
               return unavailableDry(worker);
            }

            double x = next.getX() + 0.5 - worker.getX();
            double z = next.getZ() + 0.5 - worker.getZ();
            if (!(x * x + z * z < 0.04) || !(Math.abs(next.getY() - worker.getY()) < 0.65) || !activeDryFooting(level, worker)) {
               double speed = next.getY() < route.from.getY() ? 0.5 : 1.0;
               if (alignBeforeAscent(worker, next)) {
                  return WorkstationWalk.DryStatus.WALKING;
               }

               worker.getMoveControl().setWantedPosition(next.getX() + 0.5, next.getY(), next.getZ() + 0.5, speed);
               if (next.getY() > worker.getY() + 0.4 && worker.onGround()) {
                  worker.getJumpControl().jump();
               }

               return WorkstationWalk.DryStatus.WALKING;
            }

            route.from = route.steps.removeFirst();
         }

         if (!worker.onGround()) {
            worker.getMoveControl().setWantedPosition(route.endpoint.getX() + 0.5, route.endpoint.getY(), route.endpoint.getZ() + 0.5, 1.0);
            return WorkstationWalk.DryStatus.WALKING;
         } else if (work != null) {
            return activeDryFooting(level, worker)
                  && standingCell(level, worker).equals(route.endpoint)
                  && finishInteractionApproach(level, worker, work, false)
               ? WorkstationWalk.DryStatus.WALKING
               : unavailableDry(worker);
         } else if (!exact && finishInteractionApproach(level, worker, target, timber)) {
            return WorkstationWalk.DryStatus.WALKING;
         } else if (exact && entityActive(level, route.endpoint) && standable(level, route.endpoint)) {
            worker.getMoveControl().setWantedPosition(route.endpoint.getX() + 0.5, route.endpoint.getY(), route.endpoint.getZ() + 0.5, 1.0);
            return WorkstationWalk.DryStatus.WALKING;
         } else {
            return unavailableDry(worker);
         }
      } else {
         return unavailableDry(worker);
      }
   }

    static void forgetDry(AbstractEntityCitizen worker){dryRoutes.remove(worker);}

   private static boolean alignBeforeAscent(AbstractEntityCitizen worker, BlockPos next) {
      if (worker.onGround() && !(next.getY() <= worker.getY() + 0.4)) {
         double x = next.getX() + 0.5 - worker.getX();
         double z = next.getZ() + 0.5 - worker.getZ();
         double horizontal = x * x + z * z;
         if (horizontal < 1.0E-6) {
            return false;
         }

         float heading = (float)(Math.atan2(z, x) * 180.0 / Math.PI) - 90.0F;
         double turn = Math.abs(Mth.wrapDegrees(heading - worker.getYRot()));
         Vec3 velocity = worker.getDeltaMovement();
         double sideways = Math.abs(velocity.x * z - velocity.z * x) / Math.sqrt(horizontal);
         if (turn <= 1.0 && sideways <= 0.01) {
            return false;
         }

         worker.getMoveControl().setWantedPosition(next.getX() + 0.5, worker.getY(), next.getZ() + 0.5, 0.0);
         return true;
      } else {
         return false;
      }
   }

   private static WorkstationWalk.DryStatus unavailableDry(AbstractEntityCitizen worker) {
      dryRoutes.remove(worker);
      worker.getMoveControl().setWantedPosition(worker.getX(), worker.getY(), worker.getZ(), 0.0);
      return WorkstationWalk.DryStatus.UNAVAILABLE;
   }

   private static boolean matches(WorkstationWalk.DryRoute route, BlockPos target, boolean exact, boolean timber, long now) {
      return route != null
         && route.target.equals(target)
         && route.exact == exact
         && route.timber == timber
         && route.expires >= now
         && route.expires - now <= 1200L;
   }

   private static boolean dryStepsValid(ServerLevel level, WorkstationWalk.DryRoute route) {
      if (!standable(level, route.from)) {
         return false;
      }

      BlockPos from = route.from;

      for (BlockPos next : route.steps) {
         if (!dryEdge(level, from, next)) {
            return false;
         }

         from = next;
      }

      return true;
   }

   private static boolean dryActivityValid(ServerLevel level, WorkstationWalk.DryRoute route) {
      if (route != null && entityActive(level, route.target) && entityActive(level, route.from)) {
         for (BlockPos next : route.steps) {
            if (!entityActive(level, next)) {
               return false;
            }
         }

         return true;
      } else {
         return false;
      }
   }

   private static boolean retainedDryPosition(ServerLevel level, AbstractEntityCitizen worker, WorkstationWalk.DryRoute route) {
      if (route != null
         && entityActive(level, route.from)
         && standable(level, route.from)
         && entityActive(level, worker.blockPosition())
         && level.getFluidState(worker.blockPosition()).isEmpty()
         && level.getFluidState(worker.blockPosition().above()).isEmpty()) {
         BlockPos next = route.steps.isEmpty() ? route.from : route.steps.getFirst();
         if (!dryEdge(level, route.from, next)) {
            return false;
         } else {
            BlockPos actual = worker.blockPosition();
            if (actual.getX() == route.from.getX() && actual.getZ() == route.from.getZ() || actual.getX() == next.getX() && actual.getZ() == next.getZ()) {
               double fromX = worker.getX() - route.from.getX() - 0.5;
               double fromZ = worker.getZ() - route.from.getZ() - 0.5;
               double nextX = worker.getX() - next.getX() - 0.5;
               double nextZ = worker.getZ() - next.getZ() - 0.5;
               return Math.min(fromX * fromX + fromZ * fromZ, nextX * nextX + nextZ * nextZ) <= 6.0
                  && worker.getY() >= Math.min(route.from.getY(), next.getY()) - 0.65
                  && worker.getY() <= Math.max(route.from.getY(), next.getY()) + 1.6;
            } else {
               return false;
            }
         }
      } else {
         return false;
      }
   }

    private static boolean dryEdge(ServerLevel level,BlockPos from,BlockPos to){
        if(!entityActive(level,from) || !entityActive(level,to)){return false;}
        if(from.equals(to)){return standable(level,from);}
        int dy=to.getY()-from.getY();
        return Math.abs(from.getX()-to.getX())+Math.abs(from.getZ()-to.getZ())==1 && Math.abs(dy)<=1
            && standable(level,from) && standable(level,to)
            && (dy<=0 || HousingCommutes.headroom(level,from.above(2)))
            && (dy>=0 || HousingCommutes.headroom(level,to.above(2)));
    }

    static boolean approach(ServerLevel level,AbstractEntityCitizen worker,BlockPos target){
        return approach(level,worker,target,false);
    }

    static boolean approach(ServerLevel level,AbstractEntityCitizen worker,BlockPos target,boolean exact){
        return approach(level,worker,target,exact,false);
    }

    static boolean approach(ServerLevel level,AbstractEntityCitizen worker,BlockPos target,boolean exact,boolean timber){
        return approach(level,worker,target,exact,timber,timber);
    }

    static boolean approachProspectingWork(ServerLevel level,AbstractEntityCitizen worker,BlockPos target){
        return approach(level,worker,target,true,false,true);
    }

   private static boolean approach(ServerLevel level, AbstractEntityCitizen worker, BlockPos target, boolean exact, boolean timber, boolean activeWork) {
      if (activeWork) {
         worker.getNavigation().stop();
         if (!entityActive(level, worker.blockPosition()) || !entityActive(level, target)) {
            routes.remove(worker);
            worker.getMoveControl().setWantedPosition(worker.getX(), worker.getY(), worker.getZ(), 0.0);
            return false;
         }
      }

      boolean arrived = exact
         ? worker.position().distanceToSqr(Vec3.atBottomCenterOf(target)) < 0.4
         : HutRecipeProcurement.inReach(level, worker, target) || timber && FoundingTimber.visibleLogFace(level, worker.getEyePosition(), target);
      if (!arrived || activeWork && !activeDryFooting(level, worker)) {
         WorkstationWalk.Route route = routes.get(worker);
         Predicate<BlockPos> traversable = at -> !activeWork || entityActive(level, at);
         if (route == null
            || route.exact() != exact
            || route.timber() != timber
            || route.activeWork() != activeWork
            || !route.target().equals(target)
            || route.expires() < level.getGameTime() && !canFinishExpiredDescent(level, worker, route)
            || activeWork && route.steps().stream().anyMatch(at -> !entityActive(level, at))) {
            if (activeWork && !activeDryFooting(level, worker)) {
               routes.remove(worker);
               worker.getMoveControl().setWantedPosition(worker.getX(), worker.getY(), worker.getZ(), 0.0);
               return false;
            }

            BlockPos start = standingCell(level, worker);
            ArrayDeque<BlockPos> path = route(
               level,
               start,
               target,
               at -> exact
                  ? at.equals(target)
                  : HutRecipeProcurement.visibleFromStand(level, at, target)
                     || timber && FoundingTimber.visibleLogFace(level, Vec3.atBottomCenterOf(at).add(0.0, 1.5, 0.0), target),
               traversable
            );
            boolean longerApproach = path.isEmpty();
            if (longerApproach) {
               IColony colony = worker.getCitizenData().getColony();
               List<SiteSelector.Footprint> protectedPlots = ProtectedZones.footprintsFor(colony);
               List<BlockPos> goals = BlockPos.betweenClosedStream(target.offset(-3, -4, -3), target.offset(3, 1, 3))
                  .filter(
                     at -> DistrictPlanning.claimedAnchor(colony, level, at)
                        && protectedPlots.stream().noneMatch(plot -> plot.intersects(at.getX(), at.getZ(), at.getX(), at.getZ()))
                        && traversable.test(at)
                        && standable(level, at)
                        && (
                           exact
                              ? at.equals(target)
                              : HutRecipeProcurement.visibleFromStand(level, at, target)
                                 || timber && FoundingTimber.visibleLogFace(level, Vec3.atBottomCenterOf(at).add(0.0, 1.5, 0.0), target)
                        )
                  )
                  .<BlockPos>map(BlockPos::immutable)
                  .toList();
               path = interactionRoute(level, start, target, goals, traversable);
            }

            route = new WorkstationWalk.Route(
               target.immutable(), start.immutable(), path, exact, timber, activeWork, level.getGameTime() + (longerApproach && !path.isEmpty() ? 1200 : 100)
            );
            routes.put(worker, route);
         }

         ArrayDeque<BlockPos> steps;
         for (steps = route.steps(); !steps.isEmpty(); route.from = steps.removeFirst()) {
            BlockPos next = steps.getFirst();
            double x = next.getX() + 0.5 - worker.getX();
            double z = next.getZ() + 0.5 - worker.getZ();
            if (!(x * x + z * z < (activeWork ? 0.04 : 0.14))
               || !(Math.abs(next.getY() - worker.getY()) < 0.65)
               || activeWork && !activeDryFooting(level, worker)) {
               if (standable(level, next) && !(x * x + z * z > 6.0)) {
                  double speed = activeWork && next.getY() < route.from.getY() ? 0.5 : 1.0;
                  if (alignBeforeAscent(worker, next)) {
                     return false;
                  }

                  worker.getMoveControl().setWantedPosition(next.getX() + 0.5, next.getY(), next.getZ() + 0.5, speed);
                  if (next.getY() > worker.getY() + 0.4 && worker.onGround()) {
                     worker.getJumpControl().jump();
                  }

                  return false;
               }

               routes.remove(worker);
               break;
            }
         }

         if (!exact && steps.isEmpty() && finishInteractionApproach(level, worker, target, timber)) {
            return false;
         }

         if (activeWork) {
            worker.getMoveControl().setWantedPosition(worker.getX(), worker.getY(), worker.getZ(), 0.0);
            return false;
         }

         if (worker.tickCount % 10 == 0) {
            if (exact) {
               worker.getNavigation().moveTo(target.getX() + 0.5, target.getY(), target.getZ() + 0.5, 1.0);
            } else {
               FoundingTimber.approach(level, worker, target, timber);
            }
         }

         return false;
      } else {
         routes.remove(worker);
         if (activeWork) {
            worker.getMoveControl().setWantedPosition(worker.getX(), worker.getY(), worker.getZ(), 0.0);
         }

         return true;
      }
   }

   private static boolean canFinishExpiredDescent(ServerLevel level, AbstractEntityCitizen worker, WorkstationWalk.Route route) {
      long age = level.getGameTime() - route.expires();
      if (route.activeWork()
         && age > 0L
         && age <= 20L
         && !activeDryFooting(level, worker)
         && !route.steps().isEmpty()
         && entityActive(level, route.target())
         && entityActive(level, worker.blockPosition())
         && level.getFluidState(worker.blockPosition()).isEmpty()
         && level.getFluidState(worker.blockPosition().above()).isEmpty()) {
         BlockPos from = route.from;
         BlockPos next = route.steps().getFirst();
         if (next.getY() == from.getY() - 1 && Math.abs(from.getX() - next.getX()) + Math.abs(from.getZ() - next.getZ()) == 1) {
            BlockPos actual = worker.blockPosition();
            if (actual.getX() == from.getX() && actual.getZ() == from.getZ() || actual.getX() == next.getX() && actual.getZ() == next.getZ()) {
               if (!(worker.getY() < next.getY() - 0.125) && !(worker.getY() > from.getY() + 0.125)) {
                  BlockPos previous = from;

                  for (BlockPos step : route.steps()) {
                     if (!dryEdge(level, previous, step)) {
                        return false;
                     }

                     previous = step;
                  }

                  return true;
               } else {
                  return false;
               }
            } else {
               return false;
            }
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   private static boolean finishInteractionApproach(ServerLevel level, AbstractEntityCitizen worker, BlockPos target, boolean timber) {
      BlockPos stand = standingCell(level, worker);
      if (standable(level, stand)
         && (
            HutRecipeProcurement.visibleFromStand(level, stand, target)
               || timber && FoundingTimber.visibleLogFace(level, Vec3.atBottomCenterOf(stand).add(0.0, 1.5, 0.0), target)
         )) {
         Vec3 center = new Vec3(stand.getX() + 0.5, worker.getY(), stand.getZ() + 0.5);
         Vec3 direction = new Vec3(target.getX() + 0.5 - center.x, 0.0, target.getZ() + 0.5 - center.z);
         if (direction.lengthSqr() < 1.0E-6) {
            return false;
         }

         direction = direction.normalize();

         for (double inset : new double[]{0.25, 0.125}) {
            Vec3 destination = center.add(direction.scale(inset));
            Vec3 eyes = destination.add(0.0, worker.getEyeHeight(), 0.0);
            boolean visible = eyes.distanceToSqr(Vec3.atCenterOf(target)) <= 13.0
               && level.clip(new ClipContext(eyes, Vec3.atCenterOf(target), Block.OUTLINE, Fluid.NONE, worker)).getBlockPos().equals(target);
            if ((visible || timber && FoundingTimber.visibleLogFace(level, eyes, target))
               && level.noCollision(worker, worker.getBoundingBox().move(destination.subtract(worker.position())))) {
               worker.getNavigation().stop();
               worker.getMoveControl().setWantedPosition(destination.x, destination.y, destination.z, 1.0);
               return true;
            }
         }

         return false;
      } else {
         return false;
      }
   }

   static boolean exhausted(AbstractEntityCitizen actor, BlockPos target) {
      WorkstationWalk.Route route = routes.get(actor);
      return route != null && route.target().equals(target) && route.steps().isEmpty();
   }

   static BlockPos standingCell(ServerLevel level, AbstractEntityCitizen worker) {
      BlockPos cell = worker.blockPosition();
      BlockState floor = level.getBlockState(cell);
      return !worker.onGround() || !floor.is(Blocks.FARMLAND) && !floor.is(Blocks.DIRT_PATH) ? cell : cell.above();
   }

   static boolean standable(ServerLevel level, BlockPos feet) {
      return HousingCommutes.standable(level, feet)
         ? true
         : level.isLoaded(feet)
            && level.getBlockState(feet.below()).is(Blocks.FARMLAND)
            && HousingCommutes.headroom(level, feet)
            && HousingCommutes.headroom(level, feet.above());
   }

    static BlockPos reachableTableStand(ServerLevel level,AbstractEntityCitizen worker,BlockPos table,BlockPos rack,BlockPos fallback){
        return reachableTableStand(level,worker,table,rack,fallback,at->true);
    }

   static BlockPos reachableTableStand(
      ServerLevel level, AbstractEntityCitizen worker, BlockPos table, BlockPos rack, BlockPos fallback, Predicate<BlockPos> permitted
   ) {
      if (!level.isEmptyBlock(table.below())) {
         return permitted.test(fallback) ? fallback : null;
      }

      BlockPos start = standingCell(level, worker);
      Predicate<BlockPos> usable = at -> permitted.test(at)
         && standable(level, at)
         && HutRecipeProcurement.visibleFromStand(level, at, table)
         && HutRecipeProcurement.visibleFromStand(level, at, rack);
      if (usable.test(start)) {
         return start;
      }

      WorkstationWalk.TableApproach cached = tableApproaches.get(worker);
      if (cached != null
         && cached.table().equals(table)
         && cached.rack().equals(rack)
         && cached.expires() > level.getGameTime()
         && cached.stand() != null
         && usable.test(cached.stand())) {
         return cached.stand();
      }

      List<BlockPos> goals = BlockPos.betweenClosedStream(table.offset(-3, -4, -3), table.offset(3, 1, 3))
         .filter(usable)
         .<BlockPos>map(BlockPos::immutable)
         .toList();
      if (cached != null
         && cached.table().equals(table)
         && cached.rack().equals(rack)
         && cached.expires() > level.getGameTime()
         && cached.stand() == null
         && cached.start().distSqr(start) <= 4.0) {
         return NativeWorkstationApproach.select(level, worker, table, rack, goals);
      }

      ArrayDeque<BlockPos> steps = interactionRoute(level, start, table, goals);
      BlockPos stand = steps.isEmpty() ? null : steps.getLast();
      tableApproaches.put(
         worker, new WorkstationWalk.TableApproach(table.immutable(), rack.immutable(), start, stand, level.getGameTime() + (stand == null ? 100 : 200))
      );
      if (stand != null) {
         routes.put(worker, new WorkstationWalk.Route(stand, start.immutable(), new ArrayDeque<>(steps), true, false, false, level.getGameTime() + 1200L));
      }

      return stand != null ? stand : NativeWorkstationApproach.select(level, worker, table, rack, goals);
   }

    private static java.util.ArrayDeque<BlockPos> interactionRoute(ServerLevel level,BlockPos start,BlockPos table,java.util.List<BlockPos> goals){
        return interactionRoute(level,start,table,goals,at->true);
    }

   private static ArrayDeque<BlockPos> interactionRoute(
      ServerLevel level, BlockPos start, BlockPos table, List<BlockPos> goals, Predicate<BlockPos> traversable
   ) {
      ArrayDeque<BlockPos> steps = new ArrayDeque<>();
      if (!goals.isEmpty() && !(start.distSqr(table) > 9216.0) && traversable.test(start)) {
         PriorityQueue<WorkstationWalk.ApproachNode> frontier = new PriorityQueue<>(
            Comparator.<WorkstationWalk.ApproachNode>comparingInt(nodex -> nodex.distance() + nodex.remaining())
               .thenComparingInt(WorkstationWalk.ApproachNode::remaining)
               .thenComparing(WorkstationWalk.ApproachNode::pos)
         );
         HashMap<BlockPos, Integer> distance = new HashMap<>();
         HashMap<BlockPos, BlockPos> parent = new HashMap<>();

         for (BlockPos goal : goals) {
            if (traversable.test(goal)) {
               distance.put(goal, 0);
               parent.put(goal, goal);
               frontier.add(new WorkstationWalk.ApproachNode(goal, 0, approachDistance(goal, start)));
            }
         }

         for (int checked = 0; checked < 4096 && !frontier.isEmpty(); checked++) {
            WorkstationWalk.ApproachNode node = frontier.remove();
            if (distance.get(node.pos()) == node.distance()) {
               if (node.pos().equals(start)) {
                  BlockPos at = start;

                  while (!at.equals(parent.get(at))) {
                     at = parent.get(at);
                     steps.addLast(at);
                  }

                  return steps;
               }

               for (Direction dir : Plane.HORIZONTAL) {
                  for (int dy = 1; dy >= -1; dy--) {
                     BlockPos next = node.pos().relative(dir).above(dy);
                     if (!(next.distSqr(table) > 9216.0)
                        && distance.getOrDefault(next, Integer.MAX_VALUE) > node.distance() + 1
                        && traversable.test(next)
                        && (next.equals(start) || standable(level, next))
                        && (dy <= 0 || HousingCommutes.headroom(level, node.pos().above(2)))
                        && (dy >= 0 || HousingCommutes.headroom(level, next.above(2)))) {
                        distance.put(next, node.distance() + 1);
                        parent.put(next, node.pos());
                        frontier.add(new WorkstationWalk.ApproachNode(next, node.distance() + 1, approachDistance(next, start)));
                     }
                  }
               }
            }
         }

         return exhaustedInteractionRoute(level, start, table, steps, frontier, distance, parent);
      } else {
         return steps;
      }
   }

    // Keep terminal search state available to passive diagnostics without relying on compiler local slots.
    private static ArrayDeque<BlockPos> exhaustedInteractionRoute(ServerLevel level, BlockPos start, BlockPos target, ArrayDeque<BlockPos> steps,
            PriorityQueue<ApproachNode> frontier, HashMap<BlockPos, Integer> distance, HashMap<BlockPos, BlockPos> parent) {
        return steps;
    }

    private static int approachDistance(BlockPos at,BlockPos goal){
        // A horizontal step can also change height by one block.
        return Math.max(Math.abs(at.getX()-goal.getX())+Math.abs(at.getZ()-goal.getZ()),Math.abs(at.getY()-goal.getY()));
    }

   private static ArrayDeque<BlockPos> route(ServerLevel level, BlockPos start, BlockPos target, Predicate<BlockPos> usable, Predicate<BlockPos> traversable) {
      ArrayDeque<BlockPos> steps = new ArrayDeque<>();
      if (!(start.distSqr(target) > 2304.0) && traversable.test(start)) {
         PriorityQueue<BlockPos> frontier = new PriorityQueue<>(Comparator.comparingDouble(p -> p.distSqr(target)));
         HashMap<BlockPos, BlockPos> parent = new HashMap<>();
         frontier.add(start);
         parent.put(start, start);

         while (!frontier.isEmpty() && parent.size() < 320) {
            BlockPos at = frontier.remove();
            if (usable.test(at)) {
               for (BlockPos p = at; !p.equals(start); p = parent.get(p)) {
                  steps.addFirst(p);
               }

               return steps;
            }

            for (Direction dir : Plane.HORIZONTAL) {
               for (int dy = 1; dy >= -1; dy--) {
                  BlockPos next = at.relative(dir).above(dy);
                  if (!parent.containsKey(next)
                     && traversable.test(next)
                     && standable(level, next)
                     && (dy <= 0 || HousingCommutes.headroom(level, at.above(2)))
                     && (dy >= 0 || HousingCommutes.headroom(level, next.above(2)))) {
                     parent.put(next, at);
                     frontier.add(next);
                  }
               }
            }
         }

         return steps;
      } else {
         return steps;
      }
   }

   private record ApproachNode(BlockPos pos, int distance, int remaining) {
   }

   private static final class DryRoute {
      final BlockPos target;
      final BlockPos endpoint;
      final ArrayDeque<BlockPos> steps;
      final boolean exact;
      final boolean timber;
      final long expires;
      BlockPos from;

        DryRoute(BlockPos target,BlockPos start,java.util.ArrayDeque<BlockPos> steps,boolean exact,boolean timber,long expires){
            this.target=target.immutable();this.from=start.immutable();this.steps=new java.util.ArrayDeque<>(steps);
            this.endpoint=steps.isEmpty()?start.immutable():steps.getLast().immutable();
            this.exact=exact;this.timber=timber;this.expires=expires;
        }
   }

   enum DryStatus {
      ARRIVED,
      WALKING,
      UNAVAILABLE;
   }

   private static final class Route {
      final BlockPos target;
      final ArrayDeque<BlockPos> steps;
      final boolean exact;
      final boolean timber;
      final boolean activeWork;
      final long expires;
      BlockPos from;

        Route(BlockPos target,BlockPos start,java.util.ArrayDeque<BlockPos> steps,boolean exact,boolean timber,boolean activeWork,long expires){
            this.target=target;this.from=start;this.steps=steps;this.exact=exact;this.timber=timber;this.activeWork=activeWork;this.expires=expires;
        }

      BlockPos target() {
         return this.target;
      }

      ArrayDeque<BlockPos> steps() {
         return this.steps;
      }

      boolean exact() {
         return this.exact;
      }

      boolean timber() {
         return this.timber;
      }

      boolean activeWork() {
         return this.activeWork;
      }

      long expires() {
         return this.expires;
      }
   }

   private record TableApproach(BlockPos table, BlockPos rack, BlockPos start, BlockPos stand, long expires) {
   }
}
