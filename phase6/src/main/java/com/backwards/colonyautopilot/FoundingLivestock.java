// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import java.util.Comparator;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.BabyEntitySpawnEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** Before a Cowhand is available, raise an additional animal using real grain and vanilla breeding. */
final class FoundingLivestock {
    private static final String FED="colonyautopilot:founding_cattle_fed";
    private static final String UNTIL=FED+"_until";
    private static final String CALF="colonyautopilot:founding_calf";
    private FoundingLivestock(){}

    static void born(BabyEntitySpawnEvent event){
        if(!(event.getChild() instanceof Cow calf) || !(event.getParentA() instanceof Cow a) || !(event.getParentB() instanceof Cow b)
            || !(a.level() instanceof ServerLevel level)){return;}
        var first=a.getPersistentData();
        var second=b.getPersistentData();
        if(first.contains(FED) && first.getInt(FED)==second.getInt(FED) && second.contains(FED)
            && first.getLong(UNTIL)>=level.getGameTime() && second.getLong(UNTIL)>=level.getGameTime()){
            calf.getPersistentData().putInt(CALF,first.getInt(FED));
            first.remove(FED);
            second.remove(FED);
        }
    }

    static String collect(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen worker){
        if(colony.getCitizenManager().getCitizens().stream().flatMap(c->c.getEntity().stream())
            .anyMatch(other->other!=worker && FoundingFood.hasHerdErrand(other,level.getGameTime()))){return null;}
        if(!AutopilotConfig.live(colony,AutopilotConfig.FOUNDING_LIVESTOCK) || HutRecipeProcurement.staffedSupplier(colony,level,com.minecolonies.core.colony.buildings.workerbuildings.BuildingCowboy.class) || FoundingTimber.carrying(worker)
            || HutRecipeProcurement.onDelivery(worker) || worker.getCitizenData().getSaturation()<8){return null;}
        var owner=HutPlacement.owner(colony,level);
        var permissions=colony.getPermissions();
        if(!permissions.hasPermission(owner,Action.RIGHTCLICK_ENTITY) || !permissions.hasPermission(owner,Action.ATTACK_ENTITY)
            || !permissions.hasPermission(owner,Action.OPEN_CONTAINER) || !permissions.hasPermission(owner,Action.PICKUP_ITEM)){return null;}
        var zones=ProtectedZones.footprintsFor(colony);
        var herd=level.getEntitiesOfClass(Cow.class,new AABB(hall.getID()).inflate(48,12,48),cow->{
            if(cow.getType()!=net.minecraft.world.entity.EntityType.COW || !cow.isAlive() || cow.hasCustomName() || cow.isLeashed() || cow.isPassenger()){return false;}
            var p=cow.blockPosition();
            return DistrictPlanning.claimedAnchor(colony,level,p) && level.mayInteract(owner,p)
                && zones.stream().noneMatch(zone->zone.intersects(p.getX(),p.getZ(),p.getX(),p.getZ()))
                && colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(hut->hut.isInBuilding(p));
        }).stream().sorted(Comparator.comparingDouble(worker::distanceToSqr)).toList();
        var own=herd.stream().filter(cow->cow.getPersistentData().contains(CALF) && cow.getPersistentData().getInt(CALF)==colony.getID()).findFirst();
        if(own.isPresent()){
            var cow=own.get();
            if(cow.isBaby() || herd.stream().filter(c->!c.isBaby() && c!=cow).limit(2).count()<2){return null;}
            if(worker.distanceToSqr(cow)>9 || !worker.hasLineOfSight(cow)){FoundingFood.walkForHerd(level,worker,cow.blockPosition(),hall.getID());return "walking to collect leather from colony-raised cattle";}
            if(NeoForge.EVENT_BUS.post(new AttackEntityEvent(owner,cow)).isCanceled()){return null;}
            var area=cow.getBoundingBox().inflate(2);
            var existing=level.getEntitiesOfClass(ItemEntity.class,area).stream().map(ItemEntity::getUUID).collect(java.util.stream.Collectors.toSet());
            var attack=net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE;
            var damage=worker.getAttributes().hasAttribute(attack)?(float)worker.getAttributeValue(attack):1F;
            if(!cow.hurt(level.damageSources().mobAttack(worker),damage)){return null;}
            worker.swing(InteractionHand.MAIN_HAND);
            int carried=0;
            for(var drop:level.getEntitiesOfClass(ItemEntity.class,area)){
                if(existing.contains(drop.getUUID()) || !drop.getItem().is(Items.LEATHER)){continue;}
                var rest=ItemHandlerHelper.insertItemStacked(worker.getCitizenData().getInventory(),drop.getItem().copy(),false);
                carried+=drop.getItem().getCount()-rest.getCount();
                if(rest.isEmpty()){drop.discard();}else{drop.setItem(rest);}
            }
            if(carried>0){FoundingTimber.markCollectedSupply(worker,new ItemStack(Items.LEATHER,carried));}
            return "collecting native drops from colony-raised cattle";
        }
        var candidates=herd.stream().filter(c->!c.getPersistentData().contains(CALF) && c.getAge()==0
            && (!c.isInLove() || c.getPersistentData().contains(FED) && c.getPersistentData().getInt(FED)==colony.getID()
                && c.getPersistentData().getLong(UNTIL)>=level.getGameTime())).toList();
        // Both parents already passed the bounded, claimed pasture scan. Natural
        // wandering beyond 32 blocks must not disable the physical herding path.
        var cow=candidates.stream().filter(c->!c.isInLove() && candidates.stream().anyMatch(mate->mate!=c)).findFirst().orElse(null);
        if(cow==null){return null;}
        var mate=candidates.stream().filter(c->c!=cow).min(Comparator.comparingDouble(cow::distanceToSqr)).orElseThrow();
        int meals=Math.max(2,colony.getCitizenManager().getCurrentCitizenCount());
        int bread=EmergencySupplies.count(hall,s->s.is(Items.BREAD));
        int grain=EmergencySupplies.count(hall,s->s.is(Items.WHEAT));
        boolean urgent=colony.getCitizenManager().getCitizens().stream().anyMatch(c->!c.isChild() && c.getSaturation()<8);
        if(3L*bread+grain<3L*meals+2 && bread<meals || urgent && (bread==0 || 3L*bread+grain<6L*meals+2)){return null;}
        var bag=worker.getCitizenData().getInventory();
        int carried=0;
        for(int slot=0;slot<bag.getSlots();slot++){
            var stack=bag.getStackInSlot(slot);
            if(stack.is(Items.WHEAT)){carried+=stack.getCount();}
        }
        int required=Math.max(0,(mate.isInLove()?1:2)-carried);
        for(int slot=0;slot<bag.getSlots();slot++){
            var wheat=bag.getStackInSlot(slot);
            if(!wheat.is(Items.WHEAT) || required>0){continue;}
            // A paid parent already in love can seek its mate using the native breeding goal.
            double pairingRange=mate.isInLove()?8:4;
            if(cow.distanceToSqr(mate)>pairingRange*pairingRange){
                // A real held ingredient attracts nearby cattle. Have the worker
                // meet between them so the native breeding AI can find a partner.
                double distance=cow.distanceTo(mate);
                var meeting=net.minecraft.core.BlockPos.containing(cow.position().lerp(mate.position(),Math.min(.5,5.0/distance)));
                if(!DistrictPlanning.claimedAnchor(colony,level,meeting) || !level.mayInteract(owner,meeting)
                    || zones.stream().anyMatch(zone->zone.intersects(meeting.getX(),meeting.getZ(),meeting.getX(),meeting.getZ()))){return null;}
                worker.getInventoryCitizen().setHeldItem(InteractionHand.MAIN_HAND,slot);
                FoundingFood.leadHerd(level,worker,meeting,hall.getID(),cow,mate);
                lead(cow,mate,worker);
                lead(mate,cow,worker);
                return "bringing the breeding pair together with real wheat";
            }
            // Nearby parents can be fed in succession. The native interaction and
            // the second trip both recheck reach, so only actual feedings spend grain.
            if(worker.distanceToSqr(cow)>9 || !worker.hasLineOfSight(cow)){
                FoundingFood.walkForHerd(level,worker,cow.blockPosition(),hall.getID());
                return "taking wheat to a breeding pair";
            }
            var hand=owner.getMainHandItem();
            int fed=0;
            try{
                for(var parent:java.util.List.of(cow,mate)){
                    if(parent.isInLove()){continue;}
                    while(slot<bag.getSlots() && !bag.getStackInSlot(slot).is(Items.WHEAT)){slot++;}
                    if(slot>=bag.getSlots()){break;}
                    var paid=bag.getStackInSlot(slot);
                    if(!paid.is(Items.WHEAT) || worker.distanceToSqr(parent)>9 || !worker.hasLineOfSight(parent)){break;}
                    owner.setItemInHand(InteractionHand.MAIN_HAND,paid.copyWithCount(1));
                    if(NeoForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteract(owner,InteractionHand.MAIN_HAND,parent)).isCanceled()){break;}
                    parent.interact(owner,InteractionHand.MAIN_HAND);
                    if(!parent.isInLove()){break;}
                    bag.setStackInSlot(slot,paid.copyWithCount(paid.getCount()-1));
                    parent.getPersistentData().putInt(FED,colony.getID());
                    parent.getPersistentData().putLong(UNTIL,level.getGameTime()+600);
                    worker.swing(InteractionHand.MAIN_HAND);
                    fed++;
                }
            }finally{owner.setItemInHand(InteractionHand.MAIN_HAND,hand);}
            if(fed==0){return null;}
            if(!mate.isInLove()){FoundingFood.walkForHerd(level,worker,mate.blockPosition(),hall.getID());}
            return "fed "+fed+" real wheat to breeding cattle";
        }
        if(required==0 || grain<required){return null;}
        for(int i=0;i<rack.getInventory().getSlots();i++){
            var offer=rack.getInventory().extractItem(i,required,true);
            if(!offer.is(Items.WHEAT) || !ItemHandlerHelper.insertItemStacked(bag,offer,true).isEmpty()){continue;}
            if(!FoundingFood.approachFoundingTask(level,worker,hall.getID())){return "collecting surplus wheat at the Town Hall";}
            var paid=rack.getInventory().extractItem(i,offer.getCount(),false);
            var rest=ItemHandlerHelper.insertItemStacked(bag,paid,false);
            if(!rest.isEmpty()){var overflow=rack.getInventory().insertItem(i,rest,false);if(!overflow.isEmpty()){net.minecraft.world.level.block.Block.popResource(level,hall.getID(),overflow);}}
            rack.setChanged();HutRecipeProcurement.stockChanged(colony);
            return "collected surplus wheat for breeding";
        }
        return null;
    }

    static void lead(Cow animal,Cow partner,AbstractEntityCitizen worker){
        if(animal.level()!=worker.level() || partner.level()!=worker.level() || !animal.isAlive() || !partner.isAlive()
            || animal.isBaby() || animal.isInLove() || animal.hasCustomName() || animal.isLeashed() || animal.isPassenger()
            || animal.distanceToSqr(worker)>100 || worker.distanceToSqr(partner)>=animal.distanceToSqr(partner)
            || wheatSlot(worker)<0 || !FoundingFood.hasHerdErrand(worker,worker.level().getGameTime())
            || !animal.hasLineOfSight(worker)){return;}
        var colony=worker.getCitizenData().getColony();
        var level=(ServerLevel)worker.level();
        var from=animal.blockPosition();
        var to=worker.blockPosition();
        if(!DistrictPlanning.claimedAnchor(colony,level,from) || !DistrictPlanning.claimedAnchor(colony,level,to)
            || ProtectedZones.footprintsFor(colony).stream().anyMatch(zone->zone.intersects(from.getX(),from.getZ(),from.getX(),from.getZ())
                || zone.intersects(to.getX(),to.getZ(),to.getX(),to.getZ()))){return;}
        var task=animal.goalSelector.getAvailableGoals().stream().map(g->g.getGoal()).filter(CitizenTemptGoal.class::isInstance)
            .map(CitizenTemptGoal.class::cast).findFirst().orElse(null);
        if(task==null){task=new CitizenTemptGoal(animal);animal.goalSelector.addGoal(3,task);}
        task.worker=worker;
        task.expires=level.getGameTime()+40;
    }

    private static int wheatSlot(AbstractEntityCitizen worker){
        var bag=worker.getCitizenData().getInventory();
        for(int slot=0;slot<bag.getSlots();slot++){if(bag.getStackInSlot(slot).is(Items.WHEAT)){return slot;}}
        return -1;
    }

    private static final class CitizenTemptGoal extends net.minecraft.world.entity.ai.goal.Goal {
        private final Cow cow;
        private AbstractEntityCitizen worker;
        private long expires;
        CitizenTemptGoal(Cow cow){
            this.cow=cow;
            setFlags(java.util.EnumSet.of(Flag.MOVE,Flag.LOOK));
        }
        @Override public boolean canUse(){
            return worker!=null && worker.isAlive() && cow.isAlive() && !cow.isBaby() && !cow.isInLove()
                && !cow.isLeashed() && !cow.hasCustomName() && cow.level().getGameTime()<=expires
                && cow.distanceToSqr(worker)<=100 && wheatSlot(worker)>=0 && cow.hasLineOfSight(worker)
                && FoundingFood.hasHerdErrand(worker,cow.level().getGameTime());
        }
        @Override public void tick(){
            int slot=wheatSlot(worker);
            if(slot<0){return;}
            worker.getInventoryCitizen().setHeldItem(InteractionHand.MAIN_HAND,slot);
            cow.getLookControl().setLookAt(worker,30,30);
            if(cow.distanceToSqr(worker)>2.25){cow.getNavigation().moveTo(worker,1);}
            else{cow.getNavigation().stop();}
        }
        @Override public void stop(){cow.getNavigation().stop();}
    }
}
