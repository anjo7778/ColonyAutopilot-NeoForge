// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.blocks.BlockScarecrow;
import com.minecolonies.core.tileentities.TileEntityScarecrow;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Commission the first field through the real scarecrow placement hook using colony stock. */
final class FoundingFarmField {
    private static final String PLACED="colonyautopilot:paid_field";
    private static final String SITE="colonyautopilot:paid_field_site";
    private static final String CONFIGURED="colonyautopilot:paid_field_configured";
    private static final String ORIGIN="colonyautopilot:paid_field_origin";
    private static final String RELOCATION="colonyautopilot:field_relocation";
    private static final java.util.Map<IColony,String> recent=new java.util.WeakHashMap<>();
    private FoundingFarmField(){}

    static boolean mayProcure(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen worker){
        if(!mayWork(colony,level,hall,worker)){return false;}
        var farm=(BuildingFarmer)worker.getCitizenData().getWorkBuilding();
        var rack=(TileEntityRack)level.getBlockEntity(farm.getID());
        var module=farm.getModule(BuildingExtensionsModule.class);
        return module!=null && module.getOwnedExtensions().isEmpty() && !rack.getPersistentData().contains(PLACED)
            && EmergencySupplies.count(hall,s->s.is(Items.BREAD))>=Math.max(2,colony.getCitizenManager().getCurrentCitizenCount());
    }

    private static boolean mayWork(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen worker){
        var citizen=worker.getCitizenData();
        if(citizen==null || citizen.getColony()!=colony || citizen.getJob()==null || citizen.getSaturation()<8
            || citizen.isChild() || citizen.isPaused() || citizen.isAsleep() || CareerDirector.training(citizen)
            || WorkforceDirector.protectedEmployment(colony,citizen) || !worker.isAlive() || worker.getTarget()!=null
            || worker.isSleeping() || worker.isPassenger() || worker.level()!=level || worker.getHealth()<worker.getMaxHealth()*.8F
            || !DistrictPlanning.claimedAnchor(colony,level,worker.blockPosition()) || HutRecipeProcurement.onDelivery(worker)
            || EmergencyDirector.active(colony,EmergencyDirector.Kind.DEFENSE) || EmergencyDirector.active(colony,EmergencyDirector.Kind.MEDICAL)
            || !(citizen.getWorkBuilding() instanceof BuildingFarmer farm) || farm.getColony()!=colony
            || !(citizen.getJob() instanceof com.minecolonies.core.colony.jobs.JobFarmer) || !farm.getAllAssignedCitizen().contains(citizen)
            || farm.getBuildingLevel()<1 || farm.isDeconstructed() || !level.isLoaded(farm.getID())
            || DashboardSiteSettings.protectedBuilding(colony,farm.getID())
            || hall==null || hall!=colony.getServerBuildingManager().getTownHall() || !level.isLoaded(hall.getID())
            || DashboardSiteSettings.protectedBuilding(colony,hall.getID()) || !HutRecipeProcurement.withoutWarehouse(colony)
            || !AutopilotConfig.live(colony,AutopilotConfig.FOUNDING_PAID_FIELD) || !AutopilotConfig.hutProcurement(colony)
            || !AutopilotConfig.live(colony,AutopilotConfig.GROWTH_ENABLED) || GovernorSettings.mode(colony)!=GovernorSettings.Mode.AUTO
            || !GovernorSettings.permits(colony,StrategicPolicy.Category.SPENDING)
            || !(level.getBlockEntity(farm.getID()) instanceof TileEntityRack)
            || !(level.getBlockEntity(hall.getID()) instanceof TileEntityRack)){
            return false;
        }
        var owner=HutPlacement.owner(colony,level);
        var permissions=colony.getPermissions();
        return permissions.hasPermission(owner,Action.PLACE_BLOCKS) && permissions.hasPermission(owner,Action.PLACE_HUTS)
            && permissions.hasPermission(owner,Action.OPEN_CONTAINER) && permissions.hasPermission(owner,Action.RIGHTCLICK_BLOCK);
    }

    static boolean mayContinueTask(ServerLevel level,AbstractEntityCitizen worker,IBuilding originalFarm){
        var citizen=worker.getCitizenData();
        if(citizen==null || citizen.getWorkBuilding()!=originalFarm){return false;}
        var colony=citizen.getColony();
        if(colony==null || !mayWork(colony,level,colony.getServerBuildingManager().getTownHall(),worker)){return false;}
        var rack=(TileEntityRack)level.getBlockEntity(originalFarm.getID());
        var intent=rack.getPersistentData().getCompound(RELOCATION);
        return !rack.getPersistentData().contains(RELOCATION) || intent.hasUUID("worker") && intent.getUUID("worker").equals(citizen.getUUID());
    }

    static boolean carryingFieldTask(ServerLevel level,AbstractEntityCitizen worker){
        if(!(worker.getCitizenData().getWorkBuilding() instanceof BuildingFarmer farm) || !level.isLoaded(farm.getID())
            || !(level.getBlockEntity(farm.getID()) instanceof TileEntityRack rack) || !mayContinueTask(level,worker,farm)){return false;}
        var intent=rack.getPersistentData().getCompound(RELOCATION);
        if(intent.hasUUID("worker") && intent.getUUID("worker").equals(worker.getCitizenData().getUUID())){return true;}
        if(rack.getPersistentData().contains(PLACED) && rack.getPersistentData().contains(SITE)
            && !rack.getPersistentData().getBoolean(CONFIGURED)){return true;}
        var module=farm.getModule(BuildingExtensionsModule.class);
        if(module==null || module.assignManually() || !module.getOwnedExtensions().isEmpty() || rack.getPersistentData().contains(PLACED)){return false;}
        var bag=worker.getCitizenData().getInventory();
        for(int slot=0;slot<bag.getSlots();slot++){if(bag.getStackInSlot(slot).is(ModBlocks.blockScarecrow.asItem())){return true;}}
        return false;
    }

    static String review(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack hallRack,AbstractEntityCitizen worker){
        var action=commission(colony,level,hall,hallRack,worker);
        if(!mayProcure(colony,level,hall,worker)){HutRecipeProcurement.retireFieldWork(worker);}
        if(action!=null){recent.put(colony,action);}
        return action;
    }

    static String status(IColony colony,ServerLevel level){
        var hall=colony.getServerBuildingManager().getTownHall();
        if(hall==null || !level.isLoaded(hall.getID()) || !AutopilotConfig.live(colony,AutopilotConfig.FOUNDING_PAID_FIELD)){return null;}
        var farm=colony.getServerBuildingManager().getBuildings().values().stream().filter(BuildingFarmer.class::isInstance)
            .map(BuildingFarmer.class::cast).filter(b->b.getBuildingLevel()>0 && !b.getAllAssignedCitizen().isEmpty() && level.isLoaded(b.getID()))
            .findFirst().orElse(null);
        if(farm==null){recent.remove(colony);return null;}
        if(!FoodCommissioning.configuredFields(level,farm).isEmpty()){
            return recent.containsKey(colony)?"Farm field · "+recent.get(colony):null;
        }
        int bread=EmergencySupplies.count(hall,s->s.is(Items.BREAD));
        int wheat=EmergencySupplies.count(hall,s->s.is(Items.WHEAT));
        int hides=EmergencySupplies.count(hall,s->s.is(Items.LEATHER));
        return "Farm field · staffed Farm awaiting a configured field · Town Hall holds "+bread+" bread, "+wheat+" wheat, "+hides+" leather"
            +(bread==0 && wheat<3 ? " · Access · "+FoundingAccess.exitStatus(colony):"")
            +(recent.containsKey(colony)?" · Last review · "+recent.get(colony):"");
    }

    private static String commission(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack hallRack,AbstractEntityCitizen worker){
        if(!mayWork(colony,level,hall,worker)){return null;}
        var farm=(BuildingFarmer)worker.getCitizenData().getWorkBuilding();
        var farmRack=(TileEntityRack)level.getBlockEntity(farm.getID());
        var module=farm.getModule(BuildingExtensionsModule.class);
        if(module==null || module.assignManually()){return null;}
        var memory=farmRack.getPersistentData();
        var bag=worker.getCitizenData().getInventory();
        if(memory.contains(RELOCATION)){return relocate(colony,level,farm,farmRack,worker,module);}
        if(memory.contains(PLACED)){
            var pos=BlockPos.of(memory.getLong(PLACED));
            if(!level.isLoaded(pos) || !level.getBlockState(pos).is(ModBlocks.blockScarecrow)){return "paid field was removed or unloaded";}
            var registration=colony.getServerBuildingManager().getBuildingExtensions(ext->ext instanceof FarmField && ext.getPosition().equals(pos))
                .stream().map(FarmField.class::cast).findFirst().orElse(null);
            if(registration==null){return "waiting for native registration of the placed scarecrow";}
            if(registration.isTaken() && (!memory.contains(SITE) || memory.getBoolean(CONFIGURED))){
                if(!farm.getID().equals(registration.getBuildingId())){return "the paid field has another native assignment";}
                var site=recordedSite(memory,pos);
                if(GrowthDirector.validFoundingFieldSite(level,farm,site,pos,true)){recent.remove(colony);return null;}
                if(!mayRelocate(colony,level,farm,module,registration,site)){return null;}
                var replacement=GrowthDirector.foundingFieldSite(level,farm,pos);
                if(replacement==null){return "looking for naturally irrigated ground for the recorded paid field";}
                if(!permittedSite(colony,level,farm,replacement,pos)){return "the replacement field site is unavailable";}
                var intent=new CompoundTag();intent.putUUID("worker",worker.getCitizenData().getUUID());
                intent.putLong("farm",farm.getID().asLong());intent.putLong("from",pos.asLong());intent.put("site",replacement.save());
                memory.put(RELOCATION,intent);farmRack.setChanged();
                return relocate(colony,level,farm,farmRack,worker,module);
            }
            var site=FoundingFieldSite.Site.read(memory.getCompound(SITE));
            if(site==null || !site.soil().above().equals(pos) || !GrowthDirector.validFoundingFieldSite(level,farm,site,pos,true)
                || !permittedFootprint(colony,level,site)){return "waiting for a permitted, naturally irrigated paid field";}
            for(int slot=0;slot<bag.getSlots();slot++){
                var seed=bag.getStackInSlot(slot);
                if(!seed.is(Items.WHEAT_SEEDS)){continue;}
                if(!FoundingFood.approachFieldTask(level,worker,pos,farm)){return "walking to configure the paid field";}
                if(!(level.getBlockEntity(pos) instanceof TileEntityScarecrow tile)){return "waiting for the native scarecrow tile";}
                if(registration.isTaken() && !farm.getID().equals(registration.getBuildingId())
                    || !registration.getSeed().isEmpty() && !ItemStack.isSameItemSameComponents(registration.getSeed(),seed)){
                    return "the paid field's native assignment or seed changed";
                }
                for(var direction:Direction.Plane.HORIZONTAL){
                    int radius=registration.getRadius(direction);
                    int tileRadius=tile.getFieldSize()[direction.get2DDataValue()];
                    if(radius!=5 && radius!=site.radius(direction) || tileRadius!=5 && tileRadius!=site.radius(direction)){
                        return "the paid field's size was changed manually";
                    }
                }
                for(var direction:Direction.Plane.HORIZONTAL){
                    tile.setFieldSize(direction,site.radius(direction));registration.setRadius(direction,site.radius(direction));
                }
                // setSeed configures the native crop filter. The actual seed stays in the Farmer's inventory for planting.
                if(registration.getSeed().isEmpty()){registration.setSeed(seed.copyWithCount(1));}
                if(!NativeFarmTeams.suitableFieldFootprint(farm,level,registration)){return "waiting for a valid native field footprint";}
                if(registration.isTaken() || module.assignExtension(registration)){
                    memory.putBoolean(CONFIGURED,true);farmRack.setChanged();tile.setChanged();module.markDirty();
                    return "assigned the naturally irrigated paid wheat field to its Farmer";
                }
                return "native Farm declined the paid field";
            }
            return null;
        }
        if(!module.getOwnedExtensions().isEmpty()){return null;}
        var kit=new ItemStack(ModBlocks.blockScarecrow);
        for(int slot=0;slot<bag.getSlots();slot++){
            var stack=bag.getStackInSlot(slot);
            if(!ItemStack.isSameItemSameComponents(stack,kit)){continue;}
            var site=GrowthDirector.foundingFieldSite(level,farm,null);
            return site==null?"looking for naturally irrigated ground for the paid field":place(colony,level,farm,farmRack,worker,site,null);
        }
        boolean mealsReady=EmergencySupplies.count(hall,s->s.is(Items.BREAD))>=Math.max(2,colony.getCitizenManager().getCurrentCitizenCount());
        if(mealsReady || EmergencySupplies.count(hall,s->ItemStack.isSameItemSameComponents(s,kit))>0){
            var step=HutRecipeProcurement.foundingMealCraft(colony,level,hall,worker,kit);
            if(step!=null){return step.replace("founding food","the native Farm field");}
        }
        if(HutRecipeProcurement.fieldNeedsLocalLeather(colony,level,hall,kit)){
            var hide=FoundingLivestock.collect(colony,level,hall,hallRack,worker);
            if(hide!=null){return hide;}
        }
        return mealsReady?HutRecipeProcurement.reviewField(colony,level,worker):null;
    }

    private static FoundingFieldSite.Site recordedSite(CompoundTag memory,BlockPos pos){
        return memory.contains(SITE)?FoundingFieldSite.Site.read(memory.getCompound(SITE))
            :new FoundingFieldSite.Site(pos.below(),5,5,5,5);
    }

    /** The native placement hook registers before assignment; only our still-present paid block may exclude itself. */
    static boolean recordedUnassignedField(IBuilding farm,FarmField field){
        if(field.isTaken() || !(farm instanceof BuildingFarmer) || !(farm.getColony().getWorld() instanceof ServerLevel level)
            || !level.isLoaded(farm.getID()) || !level.isLoaded(field.getPosition())
            || !(level.getBlockEntity(farm.getID()) instanceof TileEntityRack rack)
            || !(level.getBlockEntity(field.getPosition()) instanceof TileEntityScarecrow tile)){return false;}
        var module=farm.getModule(BuildingExtensionsModule.class);
        var memory=rack.getPersistentData();var origin=tile.getPersistentData().getCompound(ORIGIN);
        var site=FoundingFieldSite.Site.read(memory.getCompound(SITE));
        return module!=null && !module.assignManually() && module.getOwnedExtensions().isEmpty()
            && memory.contains(PLACED) && memory.getLong(PLACED)==field.getPosition().asLong() && !memory.getBoolean(CONFIGURED)
            && site!=null && site.soil().above().equals(field.getPosition())
            && origin.contains("colony") && origin.getInt("colony")==farm.getColony().getID()
            && origin.contains("farm") && origin.getLong("farm")==farm.getID().asLong();
    }

    private static boolean permittedFootprint(IColony colony,ServerLevel level,FoundingFieldSite.Site site){
        if(site==null){return false;}
        var owner=HutPlacement.owner(colony,level);var area=site.footprint();
        if(ProtectedZones.footprintsFor(colony).stream().anyMatch(z->z.intersects(area.minX(),area.minZ(),area.maxX(),area.maxZ()))){return false;}
        for(int x=area.minX();x<=area.maxX();x++){for(int z=area.minZ();z<=area.maxZ();z++){
            var soil=new BlockPos(x,site.soil().getY(),z);
            if(!level.isLoaded(soil) || !DistrictPlanning.claimedAnchor(colony,level,soil)
                || !level.mayInteract(owner,soil) || !level.mayInteract(owner,soil.above())){return false;}
        }}
        return level.isLoaded(site.soil().above(2)) && level.mayInteract(owner,site.soil().above(2));
    }

    private static boolean permittedSite(IColony colony,ServerLevel level,BuildingFarmer farm,FoundingFieldSite.Site site,BlockPos old){
        return GrowthDirector.validFoundingFieldSite(level,farm,site,old,false) && permittedFootprint(colony,level,site);
    }

    private static boolean mayRelocate(IColony colony,ServerLevel level,BuildingFarmer farm,BuildingExtensionsModule module,FarmField field,FoundingFieldSite.Site site){
        if(site==null || !site.soil().above().equals(field.getPosition()) || module.assignManually()
            || module.getOwnedExtensions().size()!=1 || !module.getOwnedExtensions().contains(field)
            || !farm.getID().equals(field.getBuildingId()) || !permittedFootprint(colony,level,site)
            || !colony.getPermissions().hasPermission(HutPlacement.owner(colony,level),Action.BREAK_BLOCKS)
            || !ItemStack.isSameItemSameComponents(field.getSeed(),new ItemStack(Items.WHEAT_SEEDS))
            || !(level.getBlockEntity(field.getPosition()) instanceof TileEntityScarecrow tile)){return false;}
        var block=level.getBlockState(field.getPosition());
        if(!block.is(ModBlocks.blockScarecrow) || block.getValue(BlockScarecrow.HALF)!=DoubleBlockHalf.LOWER
            || block.getValue(BlockScarecrow.LANTERN)){return false;}
        var upper=level.getBlockState(field.getPosition().above());
        if(!upper.is(ModBlocks.blockScarecrow) || upper.getValue(BlockScarecrow.HALF)!=DoubleBlockHalf.UPPER){return false;}
        for(var direction:Direction.Plane.HORIZONTAL){
            if(field.getRadius(direction)!=site.radius(direction) || tile.getFieldSize()[direction.get2DDataValue()]!=site.radius(direction)){return false;}
        }
        var stats=farm.getModule(BuildingStatisticsModule.class);
        if(stats!=null && (ProductionMonitoring.totalOutput(stats)>0 || stats.getBuildingStatisticsManager().getStatTypes().stream()
            .anyMatch(key->key.startsWith(com.minecolonies.api.util.constant.StatisticsConstants.ITEM_OBTAINED+";")
                && stats.getBuildingStatisticsManager().getStatTotal(key)>0))){return false;}
        var area=site.footprint();
        for(int x=area.minX();x<=area.maxX();x++){for(int z=area.minZ();z<=area.maxZ();z++){for(int dy=-3;dy<=3;dy++){
            var at=new BlockPos(x,field.getPosition().getY()+dy,z);
            if(!level.isLoaded(at)){return false;}
            var state=level.getBlockState(at);
            if(state.getBlock() instanceof CropBlock || state.getBlock() instanceof StemBlock
                || state.getBlock() instanceof com.minecolonies.core.blocks.MinecoloniesCropBlock){return false;}
        }}}
        return true;
    }

    private static String relocate(IColony colony,ServerLevel level,BuildingFarmer farm,TileEntityRack rack,AbstractEntityCitizen worker,BuildingExtensionsModule module){
        var memory=rack.getPersistentData();var intent=memory.getCompound(RELOCATION);
        if(!intent.hasUUID("worker") || !intent.getUUID("worker").equals(worker.getCitizenData().getUUID())
            || !intent.contains("farm") || intent.getLong("farm")!=farm.getID().asLong() || module.assignManually()){
            return "waiting for the original Farmer's paid field relocation";
        }
        var from=BlockPos.of(intent.getLong("from"));var site=FoundingFieldSite.Site.read(intent.getCompound("site"));
        if(!permittedSite(colony,level,farm,site,from)){return "the paid relocation is waiting for its permitted irrigated destination";}
        if(intent.getBoolean("broken") && !module.getOwnedExtensions().isEmpty()){return "the native Farm acquired another field; paid relocation is held";}
        var bag=worker.getCitizenData().getInventory();var kit=new ItemStack(ModBlocks.blockScarecrow);
        if(intent.getBoolean("carried")){
            return place(colony,level,farm,rack,worker,site,from);
        }
        if(!intent.getBoolean("broken")){
            var field=colony.getServerBuildingManager().getBuildingExtensions(ext->ext instanceof FarmField && ext.getPosition().equals(from))
                .stream().map(FarmField.class::cast).findFirst().orElse(null);
            if(field==null || !mayRelocate(colony,level,farm,module,field,recordedSite(memory,from))){return "the recorded field changed; relocation is held";}
            if(!net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(bag,kit,true).isEmpty()){return "waiting for space to carry the paid scarecrow";}
            if(!FoundingFood.approachFieldTask(level,worker,from,farm)){return "Farmer walking to recover the recorded dry scarecrow";}
            var owner=HutPlacement.owner(colony,level);
            if(owner.isCreative() || owner.isSpectator()){return "paid field recovery requires native survival drops";}
            var area=new AABB(from).inflate(2);
            var before=level.getEntitiesOfClass(ItemEntity.class,area).stream().map(ItemEntity::getUUID).collect(java.util.stream.Collectors.toSet());
            var hand=owner.getMainHandItem();boolean broken;
            try{owner.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);broken=owner.gameMode.destroyBlock(from);}
            finally{owner.setItemInHand(InteractionHand.MAIN_HAND,hand);}
            if(!broken || level.getBlockState(from).is(ModBlocks.blockScarecrow)){return "native paid field removal was declined";}
            intent.putBoolean("broken",true);rack.setChanged();worker.swing(InteractionHand.MAIN_HAND);
            var drop=level.getEntitiesOfClass(ItemEntity.class,area).stream()
                .filter(e->!before.contains(e.getUUID()) && ItemStack.isSameItemSameComponents(e.getItem(),kit)).findFirst().orElse(null);
            if(drop==null){return "native field removal yielded no recoverable scarecrow item";}
            intent.putUUID("drop",drop.getUUID());rack.setChanged();
        }
        if(!intent.hasUUID("drop") || !(level.getEntity(intent.getUUID("drop")) instanceof ItemEntity drop)
            || !drop.isAlive() || !ItemStack.isSameItemSameComponents(drop.getItem(),kit)){return "waiting for the actual native scarecrow drop";}
        if(!HutRecipeProcurement.inReach(level,worker,drop.blockPosition())){
            FoundingFood.approachFieldTask(level,worker,drop.blockPosition(),farm);return "Farmer approaching the paid scarecrow drop";
        }
        if(!permittedFootprint(colony,level,recordedSite(memory,from))){return "the paid scarecrow pickup is protected";}
        var remainder=net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(bag,drop.getItem().copyWithCount(1),false);
        if(!remainder.isEmpty()){return "waiting for space to carry the paid scarecrow";}
        var rest=drop.getItem().copyWithCount(drop.getItem().getCount()-1);
        if(rest.isEmpty()){drop.discard();}else{drop.setItem(rest);}
        intent.putBoolean("carried",true);intent.remove("drop");rack.setChanged();HutRecipeProcurement.stockChanged(colony);
        return "Farmer recovered the real paid scarecrow for an irrigated field";
    }

    private static String place(IColony colony,ServerLevel level,BuildingFarmer farm,TileEntityRack rack,AbstractEntityCitizen worker,FoundingFieldSite.Site site,BlockPos oldField){
        if(!permittedSite(colony,level,farm,site,oldField)){return "the paid field site changed or is protected";}
        var soil=site.soil();var pos=soil.above();
        if(!FoundingFood.approachFieldTask(level,worker,pos,farm)){return "Farmer carrying the paid scarecrow to naturally irrigated soil";}
        var bag=worker.getCitizenData().getInventory();var kit=new ItemStack(ModBlocks.blockScarecrow);
        for(int slot=0;slot<bag.getSlots();slot++){
            var stack=bag.getStackInSlot(slot);if(!ItemStack.isSameItemSameComponents(stack,kit)){continue;}
            var owner=HutPlacement.owner(colony,level);var previous=owner.getMainHandItem();var offered=stack.copyWithCount(1);
            bag.setStackInSlot(slot,stack.copyWithCount(stack.getCount()-1));
            try{
                owner.setItemInHand(InteractionHand.MAIN_HAND,offered);
                owner.gameMode.useItemOn(owner,level,offered,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(soil).add(0,.49,0),Direction.UP,soil,false));
            }finally{
                owner.setItemInHand(InteractionHand.MAIN_HAND,previous);
                if(level.getBlockState(pos).is(ModBlocks.blockScarecrow)){
                    var memory=rack.getPersistentData();memory.putLong(PLACED,pos.asLong());memory.put(SITE,site.save());
                    if(level.getBlockEntity(pos) instanceof TileEntityScarecrow tile){
                        var origin=new CompoundTag();origin.putInt("colony",colony.getID());origin.putLong("farm",farm.getID().asLong());
                        tile.getPersistentData().put(ORIGIN,origin);tile.setChanged();
                    }
                    memory.remove(RELOCATION);memory.remove(CONFIGURED);rack.setChanged();HutRecipeProcurement.stockChanged(colony);
                }else{bag.setStackInSlot(slot,stack);}
            }
            return level.getBlockState(pos).is(ModBlocks.blockScarecrow)?"placed the paid native scarecrow beside existing water":"native field placement was declined";
        }
        return "waiting for the Farmer's actual paid scarecrow item";
    }
}
