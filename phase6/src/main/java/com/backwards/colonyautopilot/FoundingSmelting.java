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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** One paid vanilla furnace for tool and construction prerequisites before the first working Mine. */
final class FoundingSmelting {
    private static final String FURNACE="colonyautopilot:founding_furnace";
    private static final String OWNER="colonyautopilot:founding_furnace_hall";
    private FoundingSmelting(){}

    static String kitchenBatch(IColony colony, ServerLevel level, IBuilding hut, TileEntityRack rack, AbstractEntityCitizen actor) {
        if (!installed(level, hut, rack)) { return null; }
        var at = BlockPos.of(rack.getPersistentData().getLong(FURNACE));
        if (!(level.getBlockEntity(at) instanceof FurnaceBlockEntity oven) || !hut.isInBuilding(at)
              || !HutRecipeProcurement.allowed(colony, level, at, null, ProtectedZones.footprintsFor(colony))
              || !level.mayInteract(HutPlacement.owner(colony, level), at)) { return null; }
        var inventory = rack.getInventory();
        if (!oven.getItem(0).isEmpty()) { return null; }
        var output = oven.getItem(2);
        if (!output.isEmpty()) {
            if (!output.is(Items.CHARCOAL) || !SupplyAcquisitions.plain(output)
                  || !ItemHandlerHelper.insertItemStacked(inventory, output.copy(), true).isEmpty()) { return null; }
            if (!nearBoth(level,actor,rack.getBlockPos(),at)) { return "walking to collect furnace charcoal"; }
            var paid = oven.removeItem(2, output.getCount());
            var rest = ItemHandlerHelper.insertItemStacked(inventory, paid, false);
            if (!rest.isEmpty()) { oven.setItem(2,rest); }
        } else {
            if (!oven.getItem(1).isEmpty()) { return null; }
            int logs = -1, fuel = -1;
            for (int i=0; i<inventory.getSlots(); i++) {
                var item = inventory.getStackInSlot(i);
                if (!SupplyAcquisitions.plain(item)) { continue; }
                if (item.is(Items.CHARCOAL)) { fuel = i; }
                if (item.is(net.minecraft.tags.ItemTags.LOGS) && item.getCount() >= 2
                      && smeltsInto(level,item,Items.CHARCOAL) && (logs < 0 || inventory.getStackInSlot(logs).getCount() < item.getCount())) { logs = i; }
            }
            if (logs < 0) { return null; }
            if (fuel < 0) { fuel = logs; }
            var burn = inventory.extractItem(fuel, 1, true);
            var raw = inventory.getStackInSlot(logs);
            var recipe = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING,new SingleRecipeInput(raw.copyWithCount(1)),level);
            if (recipe.isEmpty() || recipe.get().value().getCookingTime() < 1 || burn.isEmpty()) { return null; }
            int usable = Math.min(raw.getCount(), StockPolicyPickup.exportable(hut,raw));
            if (fuel != logs && StockPolicyPickup.exportable(hut,burn) < 1) { return null; }
            int count = ConstructionStock.charcoalLoad(usable, logs == fuel, burn.getBurnTime(RecipeType.SMELTING),
                recipe.get().value().getCookingTime());
            if (count <= 0 || inventory.extractItem(logs, count, true).getCount() != count) { return null; }
            if (!nearBoth(level,actor,rack.getBlockPos(),at)) { return "walking to fire charcoal for the kitchen"; }
            oven.setItem(1, inventory.extractItem(fuel, 1, false));
            oven.setItem(0, inventory.extractItem(logs, count, false));
        }
        oven.setChanged();
        rack.setChanged();
        HutRecipeProcurement.stockChanged(colony);
        actor.swing(InteractionHand.MAIN_HAND);
        return "tended the paid charcoal furnace";
    }

    static boolean hasBatch(ServerLevel level,IBuilding hall,TileEntityRack rack){
        if(!rack.getPersistentData().contains(FURNACE)){return false;}
        var at=BlockPos.of(rack.getPersistentData().getLong(FURNACE));
        return level.isLoaded(at) && level.getBlockEntity(at) instanceof FurnaceBlockEntity furnace
            && furnace.getPersistentData().contains(OWNER) && furnace.getPersistentData().getLong(OWNER)==hall.getID().asLong()
            && (!furnace.getItem(0).isEmpty() || !furnace.getItem(2).isEmpty());
    }

    static boolean installed(ServerLevel level,IBuilding hall,TileEntityRack rack){
        if(!rack.getPersistentData().contains(FURNACE)){return false;}
        var at=BlockPos.of(rack.getPersistentData().getLong(FURNACE));
        return level.isLoaded(at) && level.getBlockEntity(at) instanceof FurnaceBlockEntity furnace
            && furnace.getPersistentData().contains(OWNER) && furnace.getPersistentData().getLong(OWNER)==hall.getID().asLong();
    }

    /** Existing paid inputs can be processed by another adult while a return journey is held. */
    static boolean paidIronWork(ServerLevel level,IBuilding hall,TileEntityRack rack){
        if(hasBatch(level,hall,rack)){return true;}
        for(int slot=0;slot<rack.getInventory().getSlots();slot++){
            if(smeltsInto(level,rack.getInventory().getStackInSlot(slot),Items.IRON_INGOT)){return true;}
        }
        return false;
    }

    static String review(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen helper){
        return review(colony,level,hall,rack,helper,false);
    }

    static String review(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen helper,boolean charcoal){
        return fire(colony,level,hall,rack,helper,charcoal?Items.CHARCOAL:Items.IRON_INGOT);
    }

    static String fire(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen helper,net.minecraft.world.item.Item product){
        final String storageTransfer="colonyautopilot:smelting_storage_transfer";
        if(helper.getPersistentData().contains(storageTransfer)){
            var transfer=helper.getPersistentData().getCompound(storageTransfer);
            var action=HutRecipeProcurement.relieveSeedOverflow(colony,level,helper,null,transfer);
            if(!transfer.contains("overflowSeeds")){helper.getPersistentData().remove(storageTransfer);}
            return action;
        }
        boolean paidOnly=product==Items.IRON_INGOT && FoundingProspecting.pendingReturn(rack)
            && !FoundingProspecting.returnOwner(rack,helper);
        if(product==Items.IRON_INGOT && !(paidOnly && paidIronWork(level,hall,rack))){
            var returning=FoundingProspecting.returnIfNeeded(colony,level,hall,rack,helper);
            if(returning!=null){return returning;}
        }
        boolean charcoal=product==Items.CHARCOAL;
        boolean glass=product==Items.GLASS;
        boolean stone=product==Items.STONE;
        var input=glass?Items.SAND:stone?Items.COBBLESTONE:Items.RAW_IRON;
        if(!charcoal && inputs(level,product).isEmpty()){
            return "no installed founding furnace recipe for "+new ItemStack(product).getHoverName().getString();
        }
        var home=hall.getID();
        var data=rack.getPersistentData();
        var pos=BlockPos.of(data.getLong(FURNACE));
        if(data.contains(FURNACE) && !level.isLoaded(pos)){return "waiting for the founding furnace to load";}
        FurnaceBlockEntity furnace=null;
        var owner=HutPlacement.owner(colony,level);
        if(data.contains(FURNACE) && level.getBlockEntity(pos) instanceof FurnaceBlockEntity existing
            && existing.getPersistentData().contains(OWNER) && existing.getPersistentData().getLong(OWNER)==home.asLong()){
            if(!level.mayInteract(owner,pos) || !DistrictPlanning.claimedAnchor(colony,level,pos)
                || ProtectedZones.footprintsFor(colony).stream().anyMatch(z->z.intersects(pos.getX(),pos.getZ(),pos.getX(),pos.getZ()))){return "founding furnace access is protected";}
            furnace=existing;
        }
        if(furnace!=null && (furnace.getItem(2).is(Items.IRON_INGOT) || furnace.getItem(2).is(Items.CHARCOAL) || furnace.getItem(2).is(Items.GLASS) || furnace.getItem(2).is(Items.STONE))){
            if(!nearBoth(level,helper,home,pos)){return "walking to retrieve the founding furnace output";}
            var sample=furnace.getItem(2).copyWithCount(1);
            if(!ItemHandlerHelper.insertItemStacked(rack.getInventory(),sample,true).isEmpty()){
                var compact=HutRecipeProcurement.compactDeliveryRack(level,helper,rack);
                if(compact!=null){return compact;}
                var transfer=new net.minecraft.nbt.CompoundTag();
                var relief=HutRecipeProcurement.relieveSeedOverflow(colony,level,helper,rack,transfer);
                if(transfer.contains("overflowSeeds")){helper.getPersistentData().put(storageTransfer,transfer);}
                return relief==null?"Town Hall needs room for "+sample.getHoverName().getString():relief;
            }
            var ingot=furnace.removeItem(2,1);
            var excess=ItemHandlerHelper.insertItemStacked(rack.getInventory(),ingot,false);
            if(!excess.isEmpty()){Block.popResource(level,pos,excess);}
            furnace.setChanged();rack.setChanged();HutRecipeProcurement.stockChanged(colony);
            return "stored "+sample.getHoverName().getString()+" from the founding furnace";
        }
        boolean firing=furnace!=null && !furnace.getItem(0).isEmpty();
        var inv=rack.getInventory();
        int rawSlot=-1,fuelSlot=-1,furnaceSlot=-1;
        for(int i=0;i<inv.getSlots();i++){
            var s=inv.getStackInSlot(i);
            if(charcoal?s.is(net.minecraft.tags.ItemTags.LOGS) && smeltsInto(level,s,Items.CHARCOAL):smeltsInto(level,s,product)){rawSlot=i;}
            if(s.getBurnTime(RecipeType.SMELTING)>0 && (s.is(Items.COAL) || s.is(Items.CHARCOAL)
                || fuelSlot<0 && s.is(net.minecraft.tags.ItemTags.PLANKS))){fuelSlot=i;}
            if(s.is(Items.FURNACE)){furnaceSlot=i;}
        }
        if(fuelSlot<0){
            for(int i=0;i<inv.getSlots();i++){
                var s=inv.getStackInSlot(i);
                if(s.is(net.minecraft.tags.ItemTags.LOGS) && s.getBurnTime(RecipeType.SMELTING)>0
                    && (i!=rawSlot || s.getCount()>1)){fuelSlot=i;break;}
            }
        }
        if(!firing && rawSlot<0){
            if(paidOnly){return "bounded founding smelting is waiting for an already paid iron input while the existing prospector returns";}
            if(stone){return FoundingTimber.gather(colony,level,hall,rack,helper,FoundingTimber.Raw.STONE);}
            if(glass){return FoundingTimber.gather(colony,level,hall,rack,helper,FoundingTimber.Raw.SAND);}
            if(charcoal){return FoundingTimber.gather(colony,level,hall,rack,helper,FoundingTimber.Raw.TIMBER);}
            helper=FoundingProspecting.smeltingWorker(colony,level,hall,rack,helper);
            if(helper==null){return "waiting for the founding prospector's native rest or existing paid cargo";}
            if(FoundingTimber.carrying(helper)){
                return FoundingTimber.gather(colony,level,hall,rack,helper,FoundingTimber.Raw.IRON);
            }
            if(FoundingTimber.ironMiningTool(helper).isEmpty()){
                var tool=HutRecipeProcurement.foundingMealCraft(colony,level,hall,helper,new ItemStack(Items.STONE_PICKAXE));
                if(tool!=null){return tool;}
                if(FoundingTimber.pickaxe(helper).isEmpty()){
                    var starter=HutRecipeProcurement.foundingMealCraft(colony,level,hall,helper,new ItemStack(Items.WOODEN_PICKAXE));
                    if(starter!=null){return starter;}
                    return FoundingTimber.gather(colony,level,hall,rack,helper,FoundingTimber.Raw.TIMBER);
                }
                // A wooden pick does not imply that stone is the unpaid part
                // of its replacement. Read the registered tool recipe: three
                // paid cobble cannot replace the missing timber for its sticks.
                var missing=HutRecipeProcurement.foundingRecipeMaterial(level,rack,new ItemStack(Items.STONE_PICKAXE));
                return missing==null?"waiting for the registered stone pickaxe ingredients"
                    :FoundingTimber.gather(colony,level,hall,rack,helper,missing);
            }
            if(rack.getPersistentData().getCompound(FoundingProspecting.RECEIPT).contains("entrance")
                && FoundingProspecting.current(level,helper,hall.getID())){
                return FoundingProspecting.review(colony,level,hall,rack,helper);
            }
            var exposed=FoundingTimber.gather(colony,level,hall,rack,helper,FoundingTimber.Raw.IRON);
            return exposed.startsWith("founding adult needs reachable exposed iron ore")
                ?FoundingProspecting.review(colony,level,hall,rack,helper):exposed;
        }
        if(furnace==null){
            if(furnaceSlot<0){
                var crafted=HutRecipeProcurement.foundingMealCraft(colony,level,hall,helper,new ItemStack(Items.FURNACE),false,!paidOnly);
                if(crafted!=null){return crafted;}
                if(paidOnly){return "bounded founding smelting needs a funded furnace for its existing paid input";}
                var missing=HutRecipeProcurement.foundingRecipeMaterial(level,rack,new ItemStack(Items.FURNACE));
                return missing==null?"waiting for the registered furnace ingredients"
                    :FoundingTimber.gather(colony,level,hall,rack,helper,missing);
            }
            return install(colony,level,hall,rack,helper,furnaceSlot,Blocks.FURNACE,FURNACE);
        }
        if(firing && !smeltsInto(level,furnace.getItem(0),Items.IRON_INGOT) && !smeltsInto(level,furnace.getItem(0),Items.CHARCOAL)
            && !smeltsInto(level,furnace.getItem(0),Items.GLASS) && !smeltsInto(level,furnace.getItem(0),Items.STONE)
            || !furnace.getItem(2).isEmpty()){return "founding furnace contains other items";}
        if(firing && (level.getBlockState(pos).getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT) || !furnace.getItem(1).isEmpty())){return "waiting for actual furnace smelting";}
        if(fuelSlot<0 && furnace.getItem(1).isEmpty() && !level.getBlockState(pos).getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT)){
            if(paidOnly){return "bounded founding smelting needs existing paid fuel while the prospector's return is unresolved";}
            var coal=FoundingTimber.gather(colony,level,hall,rack,helper,FoundingTimber.Raw.COAL);
            return coal.startsWith("founding adult needs reachable ")
                ?FoundingTimber.gather(colony,level,hall,rack,helper,FoundingTimber.Raw.TIMBER):coal;
        }
        if(!nearBoth(level,helper,home,pos)){return "walking to fuel the founding furnace";}
        if(furnace.getItem(1).isEmpty() && fuelSlot>=0 && !level.getBlockState(pos).getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT)){furnace.setItem(1,inv.extractItem(fuelSlot,1,false));}
        if(!firing){furnace.setItem(0,inv.extractItem(rawSlot,1,false));}
        furnace.setChanged();rack.setChanged();HutRecipeProcurement.stockChanged(colony);
        helper.swing(InteractionHand.MAIN_HAND);
        return "loaded the founding furnace with "+furnace.getItem(0).getHoverName().getString()+" and fuel";
    }

    static String install(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen helper,
                          int slot,Block block,String key){
        var home=hall.getID();
        var owner=HutPlacement.owner(colony,level);
        var inv=rack.getInventory();
        String name=block.getName().getString();
        if(!colony.getPermissions().hasPermission(owner,Action.PLACE_BLOCKS)){return "founding "+name+" placement lacks permission";}
        var anchor = hall instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder ? rack.getBlockPos() : home;
        var sites=Direction.Plane.HORIZONTAL.stream().map(anchor::relative)
            .filter(pos -> anchor.equals(home) || hall.isInBuilding(pos) && level.isLoaded(pos)
               && level.isEmptyBlock(pos.above()) && !level.getBlockState(pos.below()).is(net.minecraft.tags.BlockTags.DOORS))
            .sorted(java.util.Comparator.comparing((BlockPos pos)->!HutRecipeProcurement.inReach(level,helper,pos.below()))
                .thenComparingDouble(pos->helper.distanceToSqr(Vec3.atCenterOf(pos)))).toList();
        for(var at:sites){
            if(!level.isLoaded(at) || !level.mayInteract(owner,at) || !DistrictPlanning.claimedAnchor(colony,level,at)
                || !level.isEmptyBlock(at) || !level.getBlockState(at.below()).isFaceSturdy(level,at.below(),Direction.UP)
                || !level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,new AABB(at)).isEmpty()
                || ProtectedZones.footprintsFor(colony).stream().anyMatch(z->z.intersects(at.getX(),at.getZ(),at.getX(),at.getZ()))
                || colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(b->b!=hall && b.isInBuilding(at))){continue;}
            if(!nearBoth(level,helper,anchor,at.below())){return "walking to install the paid founding "+name;}
            if(!inv.extractItem(slot,1,true).is(block.asItem())){return "founding station stock changed";}
            var paid=inv.extractItem(slot,1,false);
            if(paid.isEmpty()){return "founding "+name+" stock changed";}
            var previous=owner.getMainHandItem();
            try{
                owner.setItemInHand(InteractionHand.MAIN_HAND,paid);
                var hit=new BlockHitResult(Vec3.atBottomCenterOf(at),Direction.UP,at.below(),false);
                var result=owner.gameMode.useItemOn(owner,level,paid,InteractionHand.MAIN_HAND,hit);
                if(result.consumesAction() && level.getBlockState(at).is(block)){
                    if(level.getBlockEntity(at) instanceof FurnaceBlockEntity placed){
                        placed.getPersistentData().putLong(OWNER,home.asLong());placed.setChanged();
                    }
                    rack.getPersistentData().putLong(key,at.asLong());rack.setChanged();HutRecipeProcurement.stockChanged(colony);
                    return "installed a paid founding "+name;
                }
                return "founding "+name+" placement was refused";
            }finally{
                owner.setItemInHand(InteractionHand.MAIN_HAND,previous);
                if(!level.getBlockState(at).is(block) && !paid.isEmpty()){
                    var rest=ItemHandlerHelper.insertItemStacked(inv,paid,false);
                    if(!rest.isEmpty()){Block.popResource(level,home,rest);}
                }
                rack.setChanged();
            }
        }
        return "no clear permitted space beside the Town Hall for its founding "+name;
    }

    static java.util.List<ItemStack> inputs(ServerLevel level,net.minecraft.world.item.Item output){
        var inputs=new java.util.LinkedHashMap<net.minecraft.world.item.Item,ItemStack>();
        for(var recipe:level.getRecipeManager().getAllRecipesFor(RecipeType.SMELTING)){
            if(!recipe.value().getResultItem(level.registryAccess()).is(output)){continue;}
            for(var ingredient:recipe.value().getIngredients()){
                if(!ingredient.isSimple()){continue;}
                for(var item:ingredient.getItems()){
                    if(!item.isEmpty() && smeltsInto(level,item,output)){inputs.putIfAbsent(item.getItem(),item.copyWithCount(1));}
                    if(inputs.size()>=64){return java.util.List.copyOf(inputs.values());}
                }
            }
        }
        return java.util.List.copyOf(inputs.values());
    }

    static boolean smeltsInto(ServerLevel level,ItemStack material,net.minecraft.world.item.Item output){
        var input=new SingleRecipeInput(material.copyWithCount(1));
        return level.getRecipeManager().getRecipeFor(RecipeType.SMELTING,input,level)
            .filter(r->r.value().assemble(input,level.registryAccess()).is(output)).isPresent();
    }

    private static boolean nearBoth(ServerLevel level,AbstractEntityCitizen helper,BlockPos hall,BlockPos station){
        return FoundingFood.approachFoundingTask(level,helper,hall) && FoundingFood.approachFoundingTask(level,helper,station);
    }
}
