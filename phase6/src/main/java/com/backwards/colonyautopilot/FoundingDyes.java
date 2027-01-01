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
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** Citizen-operated native composting and grass growth for early dye prerequisites. */
final class FoundingDyes {
    private static final String COMPOSTER="colonyautopilot:founding_composter";
    private FoundingDyes(){}

    static boolean waiting(String result){
        return result.equals("founding dye compost waits for surplus seeds beyond the planting reserve")
            || result.equals("waiting for native compost maturation")
            || result.equals("waiting for the founding composter to load")
            || result.equals("founding composter is protected")
            || result.equals("founding dye work lacks permission")
            || result.equals("no permitted clear grass for founding dye production")
            || result.equals("native grass growth refused; retained the bone meal");
    }

    static String review(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,
                         AbstractEntityCitizen worker,java.util.List<ItemStack> flowers){
        if(flowers.isEmpty()){return null;}
        if(FoundingTimber.carrying(worker)){return FoundingTimber.review(colony,level,hall,rack,worker);}
        // Native drops and registered crafting recipes, including modded flowers.
        var flower=flowers.get(Math.floorMod(rack.getPersistentData().getInt("colonyautopilot:flower_choice"),flowers.size()));
        var gathered=FoundingTimber.gather(colony,level,hall,rack,worker,FoundingTimber.Raw.FLOWER,flower);
        if(!gathered.startsWith("founding adult needs reachable ")){return gathered;}
        rack.getPersistentData().putInt("colonyautopilot:flower_choice",Math.floorMod(rack.getPersistentData().getInt("colonyautopilot:flower_choice")+1,flowers.size()));
        rack.setChanged();
        var owner=HutPlacement.owner(colony,level);
        if(owner.getAbilities().instabuild || !colony.getPermissions().hasPermission(owner,Action.RIGHTCLICK_BLOCK)
            || !colony.getPermissions().hasPermission(owner,Action.PLACE_BLOCKS)
            || !colony.getPermissions().hasPermission(owner,Action.OPEN_CONTAINER)){return "founding dye work lacks permission";}
        var bag=worker.getCitizenData().getInventory();
        int meal=slot(bag,Items.BONE_MEAL);
        if(meal<0 && slot(rack.getInventory(),Items.BONE_MEAL)>=0){
            return HutRecipeProcurement.foundingMealCraft(colony,level,hall,worker,new ItemStack(Items.BONE_MEAL));
        }
        if(meal>=0){
            var zones=ProtectedZones.footprintsFor(colony);
            // Large Fortress footprints occupy the first cardinal probes. Search
            // the bounded claimed pasture, including diagonal clearings, without
            // relaxing the native growth-area protection checks.
            for(int distance=6;distance<=46;distance+=4){
                for(int edge=0;edge<8;edge++){
                    int dx=switch(edge){case 0,1,7 -> distance;case 3,4,5 -> -distance;default -> 0;};
                    int dz=switch(edge){case 1,2,3 -> distance;case 5,6,7 -> -distance;default -> 0;};
                    var probe=hall.getID().offset(dx,0,dz);
                    if(!level.isLoaded(probe)){continue;}
                    var at=level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,probe).below();
                    if(!level.getBlockState(at).is(Blocks.GRASS_BLOCK) || !level.isEmptyBlock(at.above())
                        || !level.mayInteract(owner,at) || !DistrictPlanning.claimedAnchor(colony,level,at)
                        || zones.stream().anyMatch(z->z.intersects(at.getX()-8,at.getZ()-8,at.getX()+8,at.getZ()+8))
                        || !growthAreaAllowed(colony,level,at,owner)){continue;}
                    if(!FoundingFood.approachFoundingTask(level,worker,at)){return "walking to grow native flowers with paid bone meal";}
                    int before=bag.getStackInSlot(meal).getCount();
                    use(colony,level,worker,bag,meal,at);
                    return bag.getStackInSlot(meal).getCount()<before
                        ?"used actual bone meal on native grass; waiting for a compatible flower"
                        :"native grass growth refused; retained the bone meal";
                }
            }
            return "no permitted clear grass for founding dye production";
        }
        var memory=rack.getPersistentData();
        var at=BlockPos.of(memory.getLong(COMPOSTER));
        if(!memory.contains(COMPOSTER) || level.isLoaded(at) && !level.getBlockState(at).is(Blocks.COMPOSTER)){
            int kit=slot(rack.getInventory(),Items.COMPOSTER);
            if(kit<0){return HutRecipeProcurement.foundingMealCraft(colony,level,hall,worker,new ItemStack(Items.COMPOSTER),false);}
            return FoundingSmelting.install(colony,level,hall,rack,worker,kit,Blocks.COMPOSTER,COMPOSTER);
        }
        if(!level.isLoaded(at)){return "waiting for the founding composter to load";}
        if(!level.mayInteract(owner,at) || !DistrictPlanning.claimedAnchor(colony,level,at)
            || ProtectedZones.footprintsFor(colony).stream().anyMatch(z->z.intersects(at.getX(),at.getZ(),at.getX(),at.getZ()))){return "founding composter is protected";}
        int fill=level.getBlockState(at).getValue(ComposterBlock.LEVEL);
        if(fill<7 && (long)count(bag,Items.WHEAT_SEEDS)+count(rack.getInventory(),Items.WHEAT_SEEDS)<=64){
            var collected=collectSurplusSeeds(colony,level,worker);
            return collected!=null?collected:"founding dye compost waits for surplus seeds beyond the planting reserve";
        }
        if(!FoundingFood.approachFoundingTask(level,worker,at)){return "walking to the paid founding composter";}
        if(fill==7){return "waiting for native compost maturation";}
        if(fill==8){
            var box=new AABB(at).inflate(2);
            var before=level.getEntitiesOfClass(ItemEntity.class,box).stream().map(ItemEntity::getUUID).collect(java.util.stream.Collectors.toSet());
            use(colony,level,worker,null,-1,at);
            for(var drop:level.getEntitiesOfClass(ItemEntity.class,box,e->!before.contains(e.getUUID()) && e.getItem().is(Items.BONE_MEAL))){
                var rest=ItemHandlerHelper.insertItemStacked(bag,drop.getItem().copy(),false);
                if(rest.isEmpty()){drop.discard();}else{drop.setItem(rest);}
            }
            return "collected native compost output";
        }
        IItemHandlerModifiable supply=bag;
        // Reserve one shared planting stack, not one in each inventory. Splitting
        // 80 real seeds between the Hall and helper must not hide 16 surplus seeds.
        int carried=count(bag,Items.WHEAT_SEEDS);
        if((long)carried+count(rack.getInventory(),Items.WHEAT_SEEDS)<=64){
            return "founding dye compost waits for surplus seeds beyond the planting reserve";
        }
        if(carried==0){
            supply=rack.getInventory();
            if(!FoundingFood.approachFoundingTask(level,worker,hall.getID())){return "walking to collect surplus compost seeds";}
        }
        use(colony,level,worker,supply,slot(supply,Items.WHEAT_SEEDS),at);
        rack.setChanged();
        HutRecipeProcurement.stockChanged(colony);
        return "fed one real surplus seed to the native composter";
    }

    private static String collectSurplusSeeds(IColony colony,ServerLevel level,AbstractEntityCitizen worker){
        var owner=HutPlacement.owner(colony,level);
        if(!colony.getPermissions().hasPermission(owner,Action.PICKUP_ITEM)){return null;}
        for(var citizen:colony.getCitizenManager().getCitizens().stream().limit(64).toList()){
            if(citizen==worker.getCitizenData() || citizen.isChild() || citizen.isPaused()
                || WorkforceDirector.protectedEmployment(colony,citizen)){continue;}
            var donor=citizen.getEntity().orElse(null);
            var workplace=citizen.getWorkBuilding();
            if(donor==null || donor.level()!=level || !donor.isAlive() || HutRecipeProcurement.onDelivery(donor)
                || FoundingTimber.carrying(donor) || workplace!=null && DashboardSiteSettings.protectedBuilding(colony,workplace.getID())){continue;}
            var position=donor.blockPosition();
            if(!level.mayInteract(owner,position) || !DistrictPlanning.claimedAnchor(colony,level,position)
                || ProtectedZones.footprintsFor(colony).stream().anyMatch(zone->zone.intersects(position.getX(),position.getZ(),position.getX(),position.getZ()))){continue;}
            var inventory=citizen.getInventory();
            int surplus=count(inventory,Items.WHEAT_SEEDS)-64;
            if(surplus<=0){continue;}
            for(int slot=0;slot<inventory.getSlots();slot++){
                var stored=inventory.getStackInSlot(slot);
                if(!stored.is(Items.WHEAT_SEEDS)){continue;}
                var offered=stored.copyWithCount(Math.min(64,Math.min(surplus,stored.getCount())));
                if(!ItemHandlerHelper.insertItemStacked(worker.getCitizenData().getInventory(),offered,true).isEmpty()){continue;}
                if(!FoundingFood.approachFoundingTask(level,worker,position) || !worker.hasLineOfSight(donor)){
                    return "walking to collect surplus seeds from citizen #"+citizen.getId();
                }
                var paid=inventory.extractItem(slot,offered.getCount(),false);
                var rest=ItemHandlerHelper.insertItemStacked(worker.getCitizenData().getInventory(),paid,false);
                if(!rest.isEmpty()){inventory.insertItem(slot,rest,false);}
                HutRecipeProcurement.stockChanged(colony);
                return "collected real surplus seeds from citizen #"+citizen.getId()+"; retained their planting stack";
            }
        }
        return null;
    }

    private static boolean growthAreaAllowed(IColony colony,ServerLevel level,BlockPos at,net.minecraft.server.level.ServerPlayer owner){
        // Native grass growth can wander beyond the clicked block. Check its
        // surrounding area before invoking that operation, not only the center.
        for(var cell:BlockPos.betweenClosed(at.offset(-8,0,-8),at.offset(8,0,8))){
            if(!level.isLoaded(cell) || !level.mayInteract(owner,cell) || !DistrictPlanning.claimedAnchor(colony,level,cell)
                || colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(b->b.isInBuilding(cell))){return false;}
        }
        return true;
    }

    private static void use(IColony colony,ServerLevel level,AbstractEntityCitizen worker,IItemHandlerModifiable inventory,int slot,BlockPos at){
        var owner=HutPlacement.owner(colony,level);
        var held=slot<0?ItemStack.EMPTY:inventory.getStackInSlot(slot).copy();
        var previous=owner.getMainHandItem();
        var previousPosition=owner.position();
        try{
            owner.setPos(worker.position());
            owner.setItemInHand(InteractionHand.MAIN_HAND,held);
            owner.gameMode.useItemOn(owner,level,held,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(at),Direction.UP,at,false));
            if(slot>=0){inventory.setStackInSlot(slot,held);}
            worker.swing(InteractionHand.MAIN_HAND);
        }finally{owner.setItemInHand(InteractionHand.MAIN_HAND,previous);owner.setPos(previousPosition);}
    }

    private static int slot(net.neoforged.neoforge.items.IItemHandler inventory,net.minecraft.world.item.Item item){
        for(int i=0;i<inventory.getSlots();i++){if(inventory.getStackInSlot(i).is(item)){return i;}}
        return -1;
    }
    private static int count(net.neoforged.neoforge.items.IItemHandler inventory,net.minecraft.world.item.Item item){
        int total=0;
        for(int i=0;i<inventory.getSlots();i++){if(inventory.getStackInSlot(i).is(item)){total+=inventory.getStackInSlot(i).getCount();}}
        return total;
    }
}
