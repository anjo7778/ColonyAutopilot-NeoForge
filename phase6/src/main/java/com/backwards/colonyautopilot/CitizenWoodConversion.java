package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

final class CitizenWoodConversion {
    private CitizenWoodConversion() {}

    static boolean wood(ItemStack item) {
        return item.is(ItemTags.LOGS) || item.is(ItemTags.PLANKS) || item.is(ItemTags.WOODEN_SLABS)
            || item.is(ItemTags.WOODEN_STAIRS) || item.is(ItemTags.WOODEN_FENCES) || item.is(ItemTags.WOODEN_DOORS)
            || item.is(ItemTags.WOODEN_TRAPDOORS) || item.is(ItemTags.WOODEN_BUTTONS) || item.is(ItemTags.WOODEN_PRESSURE_PLATES);
    }

    private static net.minecraft.world.item.crafting.RecipeManager manager;
    private static final Map<net.minecraft.world.item.Item,List<RecipeHolder<StonecutterRecipe>>> byOutput=new java.util.HashMap<>();
    private static final Map<net.minecraft.world.item.Item,Map<net.minecraft.world.item.Item,List<RecipeHolder<StonecutterRecipe>>>> paths=new java.util.HashMap<>();

    static void clear() {
        manager=null;
        byOutput.clear();
        paths.clear();
    }

    private static void index(ServerLevel level) {
        if(manager==level.getRecipeManager()){return;}
        clear();
        manager=level.getRecipeManager();
        for(var holder:manager.getAllRecipesFor(RecipeType.STONECUTTING)){
            var result=holder.value().getResultItem(level.registryAccess());
            if(!result.isEmpty() && !holder.value().getIngredients().isEmpty() && (wood(result) || packWood(holder))){
                byOutput.computeIfAbsent(result.getItem(),ignored->new java.util.ArrayList<>()).add(holder);
                for(var sample:holder.value().getIngredients().getFirst().getItems()){
                    if(sample.isEmpty() || sample.is(result.getItem())){continue;}
                    paths.computeIfAbsent(sample.getItem(),ignored->new java.util.LinkedHashMap<>())
                        .computeIfAbsent(result.getItem(),ignored->new java.util.ArrayList<>()).add(holder);
                }
            }
        }
        byOutput.values().forEach(list->list.sort(java.util.Comparator.comparing(RecipeHolder::id)));
    }

    private static boolean packWood(RecipeHolder<?> recipe) {
        return recipe.id().getNamespace().equals("kubejs") && recipe.id().getPath().startsWith("universal_wood_v14/");
    }

    private static ItemStack apply(ServerLevel level,HutRecipeProcurement.Trial trial,ItemStack unit,RecipeHolder<StonecutterRecipe> holder) {
        var input=new SingleRecipeInput(unit);
        var recipe=holder.value();
        if(!recipe.matches(input,level) || !(wood(unit) || packWood(holder))){return ItemStack.EMPTY;}
        var result=recipe.assemble(input,level.registryAccess());
        if(result.isEmpty() || result.is(unit.getItem()) || !trial.take(unit) || !trial.insert(result)
            || !recipe.getRemainingItems(input).stream().allMatch(trial::insert)){return ItemStack.EMPTY;}
        return result;
    }

    static String convert(ServerLevel level, IItemHandlerModifiable stock, ItemStack wanted, Predicate<ItemStack> spare) {
        return conversion(level,stock,wanted,spare,item->true,true);
    }

    /**
     * Check a paid Hall conversion against the actual rack's slot rules without
     * changing any stock. The Carpenter still uses its separate one-slot carry
     * preview; that bound must not reject a Hall recipe with leftover boards.
     */
    static boolean payableFromFoundingStock(ServerLevel level, IItemHandlerModifiable stock, ItemStack input,
        ItemStack wanted, Predicate<ItemStack> spare) {
        if(input.isEmpty() || wanted.isEmpty() || !spare.test(input)){return false;}
        return conversion(level,stock,wanted,spare,
            item->ItemStack.isSameItemSameComponents(item,input),false)!=null;
    }

    private static String conversion(ServerLevel level,IItemHandlerModifiable stock,ItemStack wanted,
        Predicate<ItemStack> spare,Predicate<ItemStack> source,boolean commit) {
        index(level);
        var recipes=byOutput.getOrDefault(wanted.getItem(),List.of());
        if(recipes.isEmpty()){return null;}
        var before=new HutRecipeProcurement.Trial(stock,null);
        for(boolean viaIntermediate:new boolean[]{false,true}){
            var seen=new java.util.HashSet<com.minecolonies.api.crafting.ItemStorage>();
            for(var available:before.slots){
                if(available.isEmpty() || available.is(wanted.getItem()) || !spare.test(available) || !source.test(available) || !seen.add(ColonyEconomy.key(available))){continue;}
                var unit=available.copyWithCount(1);
                for(var last:recipes){
                    if(!viaIntermediate){
                        var trial=new HutRecipeProcurement.Trial(before);
                        var output=apply(level,trial,unit,last);
                        if(ItemStack.isSameItemSameComponents(output,wanted) && (!commit || before.commit(stock,new HutRecipeProcurement.Step(output,trial.slots)))){
                            return last.id()+" · "+output.getCount()+" × "+output.getHoverName().getString();
                        }
                        continue;
                    }
                    for(var middle:last.value().getIngredients().getFirst().getItems()){
                        if(middle.is(unit.getItem()) || middle.is(wanted.getItem())){continue;}
                        for(var first:paths.getOrDefault(unit.getItem(),Map.of()).getOrDefault(middle.getItem(),List.of())){
                            if(!first.value().matches(new SingleRecipeInput(unit),level)){continue;}
                            var trial=new HutRecipeProcurement.Trial(before);
                            var intermediate=apply(level,trial,unit,first);
                            if(intermediate.isEmpty()){continue;}
                            var output=apply(level,trial,intermediate.copyWithCount(1),last);
                            if(ItemStack.isSameItemSameComponents(output,wanted) && (!commit || before.commit(stock,new HutRecipeProcurement.Step(output,trial.slots)))){
                                return first.id()+" → "+last.id()+" · "+output.getCount()+" × "+output.getHoverName().getString();
                            }
                        }
                    }
                }
            }
        }
        return null;
    }
    static boolean acceptsFoundingInput(ServerLevel level,ItemStack from,ItemStack to) {
        index(level);
        return hasRoute(from,to);
    }

    static int foundingOutputPerInput(ServerLevel level,ItemStack from,ItemStack to) {
        if(!acceptsFoundingInput(level,from,to)){return 0;}
        // Validate the real registered route and its output/remainders against a
        // detached one-item inventory. Procurement never converts the source rack.
        var trial=new net.neoforged.neoforge.items.ItemStackHandler(8);
        trial.setStackInSlot(0,from.copyWithCount(1));
        if(convert(level,trial,to,s->true)==null){return 0;}
        int made=0;
        for(int slot=0;slot<trial.getSlots();slot++){
            var stack=trial.getStackInSlot(slot);
            if(ItemStack.isSameItemSameComponents(stack,to)){made+=stack.getCount();}
        }
        return made;
    }

    private static boolean hasRoute(ItemStack from,ItemStack to) {
        var routes = paths.get(from.getItem());
        return routes != null && (routes.containsKey(to.getItem()) || routes.keySet().stream()
            .anyMatch(middle -> paths.getOrDefault(middle,Map.of()).containsKey(to.getItem())));
    }

    private static final String FOUNDING_CUTTER = "colonyautopilot:founding_stonecutter";

    /** A real, spare conversion input justifies one missing station, never a speculative wood route. */
    static ItemStack foundingStationInput(ServerLevel level,TileEntityRack rack,List<ItemStack> bill){
        var memory=rack.getPersistentData();
        if(memory.contains(FOUNDING_CUTTER)){
            var station=BlockPos.of(memory.getLong(FOUNDING_CUTTER));
            if(!level.isLoaded(station) || level.getBlockState(station).is(Blocks.STONECUTTER)){return ItemStack.EMPTY;}
        }
        index(level);
        var available=new HutRecipeProcurement.Trial(rack.getInventory(),null);
        var reserve=new java.util.HashMap<com.minecolonies.api.crafting.ItemStorage,Integer>();
        for(var demand:bill){reserve.merge(ColonyEconomy.key(demand),demand.getCount(),Math::max);}
        Predicate<ItemStack> spare=item->available.count(item)>reserve.getOrDefault(ColonyEconomy.key(item),0);
        for(var demand:bill){
            if(!byOutput.containsKey(demand.getItem()) || available.count(demand)>=demand.getCount()){continue;}
            for(var item:available.slots){
                if(!item.isEmpty() && spare.test(item) && hasRoute(item,demand)
                    && payableFromFoundingStock(level,rack.getInventory(),item,demand,spare)){return item.copyWithCount(1);}
            }
        }
        return ItemStack.EMPTY;
    }

    static String foundingBill(IColony colony, ServerLevel level, com.minecolonies.api.colony.buildings.IBuilding hall,
                               TileEntityRack rack, com.minecolonies.api.entity.citizen.AbstractEntityCitizen worker,
                               List<ItemStack> bill) {
        return foundingBill(colony,level,hall,rack,worker,bill,false);
    }

    /** The caller may have already resumed the exact first-iron owner in this review. */
    static String foundingBill(IColony colony, ServerLevel level, com.minecolonies.api.colony.buildings.IBuilding hall,
                               TileEntityRack rack, com.minecolonies.api.entity.citizen.AbstractEntityCitizen worker,
                               List<ItemStack> bill, boolean firstIronReviewed) {
        if (!AutopilotConfig.get(colony, AutopilotConfig.CITIZEN_WOOD_CONVERSION)
            || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)) { return null; }
        var inv = rack.getInventory();
        index(level);
        var reserve = new java.util.HashMap<com.minecolonies.api.crafting.ItemStorage,Integer>();
        for (var demand : bill) { reserve.merge(ColonyEconomy.key(demand), demand.getCount(), Math::max); }
        var available = new HutRecipeProcurement.Trial(inv,null);
        Predicate<ItemStack> spare = item -> available.count(item) > reserve.getOrDefault(ColonyEconomy.key(item),0);
        for (var demand : bill) {
            if (!byOutput.containsKey(demand.getItem()) || available.count(demand) >= demand.getCount()) { continue; }
            boolean payable = java.util.Arrays.stream(available.slots).anyMatch(item -> !item.isEmpty() && spare.test(item)
                && hasRoute(item,demand) && payableFromFoundingStock(level,inv,item,demand,spare));
            if (!payable) { continue; }
            var memory = rack.getPersistentData();
            var station = BlockPos.of(memory.getLong(FOUNDING_CUTTER));
            if (memory.contains(FOUNDING_CUTTER) && !level.isLoaded(station)) { return "waiting for the founding stonecutter to load"; }
            if (!memory.contains(FOUNDING_CUTTER) || !level.getBlockState(station).is(Blocks.STONECUTTER)) {
                for (int slot=0; slot<inv.getSlots(); slot++) {
                    if (inv.getStackInSlot(slot).is(Blocks.STONECUTTER.asItem())) {
                        return FoundingSmelting.install(colony,level,hall,rack,worker,slot,Blocks.STONECUTTER,FOUNDING_CUTTER);
                    }
                }
                var made = HutRecipeProcurement.foundingMealCraft(colony,level,hall,worker,new ItemStack(Blocks.STONECUTTER),false);
                if (made != null) { return made; }
                if (available.count(new ItemStack(net.minecraft.world.item.Items.IRON_INGOT)) < 1) {
                    // Resuming the leased prospector again would consume this
                    // independent helper's turn without giving it any work.
                    // Already paid ore/furnace output remains actionable here;
                    // paid cutters and registered alternative recipes ran above.
                    if(firstIronReviewed && !FoundingSmelting.paidIronWork(level,hall,rack)){return null;}
                    return FoundingSmelting.review(colony,level,hall,rack,worker);
                }
                if (available.count(new ItemStack(Blocks.STONE)) < 3) {
                    return FoundingSmelting.fire(colony,level,hall,rack,worker,Blocks.STONE.asItem());
                }
                return null;
            }
            if (!DistrictPlanning.claimedAnchor(colony,level,station) || !level.mayInteract(HutPlacement.owner(colony,level),station)
                || ProtectedZones.footprintsFor(colony).stream().anyMatch(zone->zone.intersects(station.getX(),station.getZ(),station.getX(),station.getZ()))) { return null; }
            if (!FoundingFood.approachFoundingTask(level,worker,hall.getID())
                || !FoundingFood.approachFoundingTask(level,worker,station)) { return "walking to the founding stonecutter"; }
            var result = convert(level,inv,demand,spare);
            if (result != null) {
                worker.swing(InteractionHand.MAIN_HAND);
                rack.setChanged();
                HutRecipeProcurement.stockChanged(colony);
                return "founding citizen used the stonecutter for " + result;
            }
        }
        return null;
    }

    private static final String TRIP="colonyautopilot:carpenter_trip";
    static boolean carrying(com.minecolonies.api.entity.citizen.AbstractEntityCitizen actor){
        return actor.getPersistentData().contains(TRIP);
    }
    private record RackApproach(BlockPos mill,BlockPos rack,long until){}
    private static final Map<com.minecolonies.api.entity.citizen.AbstractEntityCitizen,RackApproach> pickups=new java.util.WeakHashMap<>();
    private record Cutter(BlockPos at,long checked){}
    private static final Map<com.minecolonies.api.colony.buildings.IBuilding,Cutter> cutters=new java.util.WeakHashMap<>();

    private static BlockPos cutter(ServerLevel level,com.minecolonies.api.colony.buildings.IBuilding mill){
        var prior=cutters.get(mill);
        if(prior!=null && level.getGameTime()>=prior.checked() && level.getGameTime()-prior.checked()<1200
            && (prior.at()==null || level.getBlockState(prior.at()).is(Blocks.STONECUTTER))){return prior.at();}
        var home=mill.getID();
        for(var pos:BlockPos.withinManhattan(home,12,7,12)){
            if(level.isLoaded(pos) && level.getBlockState(pos).is(Blocks.STONECUTTER) && mill.isInBuilding(pos)){
                var at=pos.immutable();
                cutters.put(mill,new Cutter(at,level.getGameTime()));
                return at;
            }
        }
        cutters.put(mill,new Cutter(null,level.getGameTime()));
        return null;
    }

    // A one-slot trial accepts only conversions whose complete result fits in the reserved hand-carried slot.
    static ItemStack carriedResult(ServerLevel level,ItemStack input,ItemStack wanted){
        var trial=new net.neoforged.neoforge.items.ItemStackHandler(1);
        trial.setStackInSlot(0,input.copyWithCount(1));
        return convert(level,trial,wanted,s->true)==null?ItemStack.EMPTY:trial.getStackInSlot(0);
    }

    private static String fetch(IColony colony,ServerLevel level,com.minecolonies.api.colony.buildings.IBuilding mill,
        com.minecolonies.api.entity.citizen.AbstractEntityCitizen actor,BlockPos rack,BlockPos station,ItemStack wanted,Predicate<ItemStack> spare,BuildingBuilder builder){
        var stock=HutPlacement.inventory(colony,level,mill,rack,null);
        if(stock==null){return null;}
        var bag=actor.getCitizenData().getInventory();
        int pocket=-1;
        for(int i=0;i<bag.getSlots();i++){if(bag.getStackInSlot(i).isEmpty()){pocket=i;break;}}
        if(pocket<0){return null;}
        for(int i=0;i<stock.getSlots();i++){
            var unit=stock.extractItem(i,1,true);
            if(unit.isEmpty() || !spare.test(unit) || carriedResult(level,unit,wanted).isEmpty()
                || !bag.insertItem(pocket,unit,true).isEmpty()){continue;}
            if(!WorkstationWalk.approach(level,actor,rack)){
                pickups.put(actor,new RackApproach(mill.getID(),rack,level.getGameTime()+200));activateCarry(actor);
                return "Carpenter walking to collect wood at the registered rack";
            }
            var taken=stock.extractItem(i,1,false);
            if(taken.isEmpty()){return null;}
            bag.setStackInSlot(pocket,taken);
            var trip=new net.minecraft.nbt.CompoundTag();
            trip.putInt("slot",pocket);
            trip.putLong("mill",mill.getID().asLong());
            trip.putLong("rack",rack.asLong());
            trip.putLong("cutter",station.asLong());
            trip.putBoolean("sawmillWork",station.equals(mill.getID()));
            if(builder!=null && builder.hasWorkOrder()){
                trip.putLong("builder",builder.getID().asLong());trip.putInt("order",builder.getWorkOrder().getID());
            }
            trip.put("held",taken.save(level.registryAccess()));
            trip.put("wanted",wanted.copyWithCount(1).save(level.registryAccess()));
            actor.getPersistentData().put(TRIP,trip);
            pickups.remove(actor);
            activateCarry(actor);
            HutRecipeProcurement.stockChanged(colony);
            return "Carpenter collected paid wood for the Sawmill";
        }
        return null;
    }

    private static void activateCarry(com.minecolonies.api.entity.citizen.AbstractEntityCitizen actor){
        if(actor.goalSelector.getAvailableGoals().stream().noneMatch(g->g.getGoal() instanceof CarryGoal)){
            actor.goalSelector.addGoal(0,new CarryGoal(actor));
        }
    }

    private static final class CarryGoal extends net.minecraft.world.entity.ai.goal.Goal {
        private final com.minecolonies.api.entity.citizen.AbstractEntityCitizen worker;
        CarryGoal(com.minecolonies.api.entity.citizen.AbstractEntityCitizen worker){
            this.worker=worker;setFlags(java.util.EnumSet.of(Flag.MOVE));
        }
        @Override public boolean canUse(){
            var pickup=pickups.get(worker);
            if(!worker.getPersistentData().contains(TRIP) && (pickup==null || worker.level().getGameTime()>pickup.until())
                || worker.getTarget()!=null || worker.isPassenger()){return false;}
            var citizen=worker.getCitizenData();
            if(citizen==null || citizen.isAsleep() || !(worker.level() instanceof ServerLevel level)
                || !(citizen.getJob() instanceof com.minecolonies.core.colony.jobs.JobSawmill job)
                || job.hasTask() || !job.getAssignedTasksFromDataStore().isEmpty() || !SpecialistReadiness.activeWorker(level,citizen)){return false;}
            var colony=citizen.getColony();
            var mill=citizen.getWorkBuilding();
            return mill!=null && (pickup==null || pickup.mill().equals(mill.getID())) && !CarpenterPrerequisite.carrying(worker)
                && AutopilotConfig.get(colony,AutopilotConfig.CITIZEN_WOOD_CONVERSION)
                && GovernorSettings.mode(colony)==GovernorSettings.Mode.AUTO && GovernorSettings.permits(colony,StrategicPolicy.Category.SPENDING)
                && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(),Action.OPEN_CONTAINER)
                && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(),Action.RIGHTCLICK_BLOCK)
                && !DashboardSiteSettings.protectedBuilding(colony,mill.getID()) && !WorkforceDirector.protectedEmployment(colony,citizen);
        }
        @Override public boolean requiresUpdateEveryTick(){return true;}
        @Override public void tick(){
            if(canUse()){
                var citizen=worker.getCitizenData();
                if(worker.getPersistentData().contains(TRIP)){
                    finishTrip(citizen.getColony(),(ServerLevel)worker.level(),citizen.getWorkBuilding(),worker,null);
                }else{
                    var pickup=pickups.get(worker);
                    if(pickup!=null){WorkstationWalk.approach((ServerLevel)worker.level(),worker,pickup.rack());}
                }
            }
        }
        @Override public void stop(){worker.getNavigation().stop();}
    }

    private static String finishTrip(IColony colony,ServerLevel level,com.minecolonies.api.colony.buildings.IBuilding mill,
        com.minecolonies.api.entity.citizen.AbstractEntityCitizen actor,Map<com.minecolonies.api.crafting.ItemStorage,Integer> warehouse){
        var data=actor.getPersistentData();
        var trip=data.getCompound(TRIP);
        var bag=actor.getCitizenData().getInventory();
        int slot=trip.getInt("slot");
        var held=ItemStack.parseOptional(level.registryAccess(),trip.getCompound("held"));
        if(mill.getID().asLong()!=trip.getLong("mill") || slot<0 || slot>=bag.getSlots() || held.isEmpty()
            || !ItemStack.matches(held,bag.getStackInSlot(slot))){
            data.remove(TRIP);
            return "Carpenter cargo changed; checking stock again";
        }
        var station=BlockPos.of(trip.getLong("cutter"));
        boolean sawmillWork=trip.getBoolean("sawmillWork") && station.equals(mill.getID())
            && mill instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill;
        if(!trip.getBoolean("return") && level.isLoaded(station) && mill.isInBuilding(station)
            && (sawmillWork || level.getBlockState(station).is(Blocks.STONECUTTER))){
            if(!WorkstationWalk.approach(level,actor,station)){return sawmillWork?"Carpenter carrying paid wood to its Sawmill work area":"Carpenter carrying wood to the stonecutter";}
            if(sawmillWork && warehouse==null){return "Carpenter checking construction stock before converting wood";}
            if(sawmillWork && (!constructionStillNeeds(colony,level,mill,trip,warehouse)
                || !DistrictPlanning.claimedAnchor(colony,level,station) || !level.mayInteract(HutPlacement.owner(colony,level),station)
                || ProtectedZones.footprintsFor(colony).stream().anyMatch(z->z.intersects(station.getX(),station.getZ(),station.getX(),station.getZ())))){
                trip.putBoolean("return",true);return "Carpenter returning paid wood after its construction demand changed";
            }
            var result=carriedResult(level,held,ItemStack.parseOptional(level.registryAccess(),trip.getCompound("wanted")));
            if(!result.isEmpty()){
                bag.setStackInSlot(slot,result);
                trip.put("held",result.save(level.registryAccess()));
                actor.swing(InteractionHand.MAIN_HAND);
            }
            trip.putBoolean("return",true);
            return sawmillWork?"Carpenter returning its paid construction wood":"Carpenter returning from the stonecutter";
        }
        var rack=BlockPos.of(trip.getLong("rack"));
        var stock=HutPlacement.inventory(colony,level,mill,rack,null);
        if(stock==null){if(!sawmillWork){data.remove(TRIP);}return "Carpenter kept cargo because the registered rack is unavailable";}
        if(!WorkstationWalk.approach(level,actor,rack)){return "Carpenter carrying wood back to the rack";}
        var rest=net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(stock,held.copy(),false);
        bag.setStackInSlot(slot,rest);
        if(rest.isEmpty()){data.remove(TRIP);}else{trip.put("held",rest.save(level.registryAccess()));trip.putBoolean("return",true);}
        HutRecipeProcurement.stockChanged(colony);
        return rest.isEmpty()?"Carpenter returned wood to the registered rack":"Waiting for Sawmill rack space";
    }

    private static boolean constructionStillNeeds(IColony colony,ServerLevel level,com.minecolonies.api.colony.buildings.IBuilding mill,
        net.minecraft.nbt.CompoundTag trip,Map<com.minecolonies.api.crafting.ItemStorage,Integer> warehouse){
        if(!trip.contains("builder") || !trip.contains("order")){return false;}
        var at=BlockPos.of(trip.getLong("builder"));
        if(!level.isLoaded(at) || !(colony.getServerBuildingManager().getBuilding(at) instanceof BuildingBuilder builder)
            || !builder.hasWorkOrder() || builder.getWorkOrder().getID()!=trip.getInt("order")
            || DashboardSiteSettings.protectedBuilding(colony,at)){return false;}
        var wanted=ItemStack.parseOptional(level.registryAccess(),trip.getCompound("wanted"));
        Predicate<ItemStack> matches=stack->ItemStack.isSameItemSameComponents(stack,wanted);
        long stocked=(long)warehouse.getOrDefault(ColonyEconomy.key(wanted),0)+EmergencySupplies.count(builder,matches)+EmergencySupplies.count(mill,matches);
        return builder.getNeededResources().values().stream().anyMatch(line->matches.test(line.getItemStack())
            && line.getAmount()>Math.max(stocked,line.getAvailable())+line.getAmountInDelivery());
    }
    static String review(IColony colony,ServerLevel level,Map<com.minecolonies.api.crafting.ItemStorage,Integer> warehouse) {
        if(!AutopilotConfig.get(colony,AutopilotConfig.CITIZEN_WOOD_CONVERSION)
            || !GovernorSettings.permits(colony,StrategicPolicy.Category.SPENDING)
            || !colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(),Action.OPEN_CONTAINER)
            || !colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(),Action.RIGHTCLICK_BLOCK)){return null;}
        index(level);
        var mills=colony.getServerBuildingManager().getBuildings().values().stream()
            .filter(com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill.class::isInstance)
            .filter(m->m.getBuildingLevel()>0 && level.isLoaded(m.getID())).limit(16).toList();
        for(var mill:mills){
            for(var citizen:mill.getAllAssignedCitizen()){
                var actor=citizen.getEntity().orElse(null);
                if(actor==null || !actor.getPersistentData().contains(TRIP)){continue;}
                if(GovernorSettings.mode(colony)!=GovernorSettings.Mode.AUTO){return null;}
                // Keep this worker's paid receipt intact while independent
                // Carpenters remain eligible to serve their own demand.
                if(DashboardSiteSettings.protectedBuilding(colony,mill.getID())
                    || WorkforceDirector.protectedEmployment(colony,citizen) || !SpecialistReadiness.activeWorker(level,citizen)
                    || citizen.isAsleep() || actor.getTarget()!=null || !(citizen.getJob() instanceof com.minecolonies.core.colony.jobs.JobSawmill job)
                    || job.hasTask() || !job.getAssignedTasksFromDataStore().isEmpty()){continue;}
                activateCarry(actor);
                return finishTrip(colony,level,mill,actor,warehouse);
            }
        }
        var prerequisite=CarpenterPrerequisite.review(colony,level,mills,warehouse);
        if(prerequisite!=null){return prerequisite;}
        for(var building:colony.getServerBuildingManager().getBuildings().values()){
            if(!(building instanceof BuildingBuilder hut) || !hut.hasWorkOrder() || !level.isLoaded(hut.getID())
                || DashboardSiteSettings.protectedBuilding(colony,hut.getID())){continue;}
            var needs=hut.getNeededResources().values();
            var targets=needs.stream().filter(r->byOutput.containsKey(r.getItemStack().getItem()) && r.getAmount()>r.getAvailable()+r.getAmountInDelivery()
                && (long)warehouse.getOrDefault(ColonyEconomy.key(r.getItemStack()),0)
                    +EmergencySupplies.count(hut,stack->ItemStack.isSameItemSameComponents(stack,r.getItemStack()))
                    +r.getAmountInDelivery()<r.getAmount())
                .limit(8).toList();
            if(targets.isEmpty()){continue;}
            var workplaces=new java.util.ArrayList<com.minecolonies.api.colony.buildings.IBuilding>();
            workplaces.add(hut);
            if(ResearchSupplyRequests.hasWarehouseCourier(colony)){workplaces.addAll(mills);}
            for(var workplace:workplaces){
                if(DashboardSiteSettings.protectedBuilding(colony,workplace.getID())){continue;}
                if(workplace!=hut && workplace.getAllAssignedCitizen().stream().anyMatch(c->
                    c.getJob() instanceof com.minecolonies.core.colony.jobs.AbstractJobCrafter<?,?> job
                        && (job.hasTask() || !job.getAssignedTasksFromDataStore().isEmpty()))){continue;}
            for(var citizen:workplace.getAllAssignedCitizen()){
                var actor=citizen.getEntity().orElse(null);
                if(actor==null || carrying(actor) || CarpenterPrerequisite.carrying(actor) || !SpecialistReadiness.activeWorker(level,citizen) || citizen.isAsleep() || actor.getTarget()!=null
                    || workplace!=hut && !(citizen.getJob() instanceof com.minecolonies.core.colony.jobs.JobSawmill)
                    || WorkforceDirector.protectedEmployment(colony,citizen) || !workplace.isInBuilding(actor.blockPosition())){continue;}
                if(workplace instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill sawmill
                    && GovernorSettings.mode(colony)==GovernorSettings.Mode.AUTO){
                    var free=CarpenterPrerequisite.constructionFree(colony,level,sawmill,actor);
                    for(var rack:HutPlacement.storagePoints(workplace).limit(12).toList()){
                        for(var target:targets){
                            var wanted=target.getItemStack();
                            Predicate<ItemStack> matches=s->ItemStack.isSameItemSameComponents(s,wanted);
                            if((long)mills.stream().mapToInt(m->EmergencySupplies.count(m,matches)).sum()
                                +warehouse.getOrDefault(ColonyEconomy.key(wanted),0)+EmergencySupplies.count(hut,matches)
                                +target.getAmountInDelivery()>=target.getAmount()){continue;}
                            var action=fetch(colony,level,workplace,actor,rack,workplace.getID(),wanted,
                                input->free.getOrDefault(ColonyEconomy.key(input),0)>0,hut);
                            if(action!=null){return action;}
                        }
                    }
                    continue;
                }
                boolean reachedStation=false;
                for(var at:BlockPos.betweenClosed(actor.blockPosition().offset(-3,-2,-3),actor.blockPosition().offset(3,4,3))){
                    if(!level.isLoaded(at) || !level.getBlockState(at).is(Blocks.STONECUTTER) || !workplace.isInBuilding(at)
                        || !HutRecipeProcurement.inReach(level,actor,at)){continue;}
                    reachedStation=true;
                    for(var rackPos:HutPlacement.storagePoints(workplace).limit(12).toList()){
                        if(!level.isLoaded(rackPos) || !HutRecipeProcurement.inReach(level,actor,rackPos)
                            || !(level.getBlockEntity(rackPos) instanceof TileEntityRack rack)
                            || HutPlacement.inventory(colony,level,workplace,rackPos,null)==null){continue;}
                        for(var target:targets){
                            Predicate<ItemStack> matches=s->ItemStack.isSameItemSameComponents(s,target.getItemStack());
                            int buffered=mills.stream().mapToInt(m->EmergencySupplies.count(m,matches)).sum();
                            if((long)buffered+warehouse.getOrDefault(ColonyEconomy.key(target.getItemStack()),0)
                                +EmergencySupplies.count(hut,matches)+target.getAmountInDelivery()>=target.getAmount()){continue;}
                            String result=convert(level,rack.getInventory(),target.getItemStack(),input->
                                needs.stream().filter(r->ItemStack.isSameItemSameComponents(input,r.getItemStack()))
                                    .allMatch(r->EmergencySupplies.count(workplace,s->ItemStack.isSameItemSameComponents(s,input))>r.getAmount()));
                            if(result!=null){actor.swing(InteractionHand.MAIN_HAND);rack.setChanged();HutRecipeProcurement.stockChanged(colony);return result;}
                        }
                    }
                }
                if(workplace!=hut && GovernorSettings.mode(colony)==GovernorSettings.Mode.AUTO){
                    var station=cutter(level,workplace);
                    if(station!=null){
                        for(var rack:HutPlacement.storagePoints(workplace).limit(12).toList()){
                            for(var target:targets){
                                var wanted=target.getItemStack();
                                Predicate<ItemStack> matches=s->ItemStack.isSameItemSameComponents(s,wanted);
                                if((long)mills.stream().mapToInt(m->EmergencySupplies.count(m,matches)).sum()
                                    +warehouse.getOrDefault(ColonyEconomy.key(wanted),0)+EmergencySupplies.count(hut,matches)
                                    +target.getAmountInDelivery()>=target.getAmount()){continue;}
                                var action=fetch(colony,level,workplace,actor,rack,station,wanted,input->
                                    needs.stream().filter(r->ItemStack.isSameItemSameComponents(input,r.getItemStack()))
                                        .allMatch(r->EmergencySupplies.count(workplace,s->ItemStack.isSameItemSameComponents(s,input))>r.getAmount()),hut);
                                if(action!=null){return action;}
                            }
                        }
                        continue;
                    }
                }
                if(!reachedStation && GovernorSettings.mode(colony)==GovernorSettings.Mode.AUTO
                    && needs.stream().noneMatch(r->r.getItemStack().is(Blocks.STONECUTTER.asItem()))){
                    for(var pos:HutPlacement.storagePoints(workplace).limit(12).toList()){
                        if(!level.isLoaded(pos) || !HutRecipeProcurement.inReach(level,actor,pos)
                            || !(level.getBlockEntity(pos) instanceof TileEntityRack rack)
                            || HutPlacement.inventory(colony,level,workplace,pos,null)==null){continue;}
                        if(WoodWorkstation.install(colony,level,workplace,actor,rack)){
                            return "installed a paid stonecutter at "+pos.toShortString();
                        }
                        if(warehouse.getOrDefault(ColonyEconomy.key(new ItemStack(Blocks.STONECUTTER)),0)>0
                            && HutRecipeProcurement.warehouseKitFree(colony,new ItemStack(Blocks.STONECUTTER),null)
                            && WoodWorkstation.request(colony,level,workplace,rack)){
                            return "requested a stocked stonecutter through the colony's delivery system";
                        }
                    }
                }
                if(workplace!=hut && GovernorSettings.mode(colony)==GovernorSettings.Mode.AUTO && actor.getNavigation().isDone()){
                    for(var rackPos:HutPlacement.storagePoints(workplace).limit(4).toList()){
                        if(actor.blockPosition().distSqr(rackPos)>64){continue;}
                        var stock=HutPlacement.inventory(colony,level,workplace,rackPos,null);
                        if(stock==null || java.util.stream.IntStream.range(0,stock.getSlots()).mapToObj(stock::getStackInSlot)
                            .noneMatch(stack->!stack.isEmpty() && paths.containsKey(stack.getItem()))){continue;}
                        for(var cutter:BlockPos.betweenClosed(rackPos.offset(-2,-1,-2),rackPos.offset(2,1,2))){
                            if(!level.isLoaded(cutter) || !level.getBlockState(cutter).is(Blocks.STONECUTTER) || !workplace.isInBuilding(cutter)){continue;}
                            if(HutRecipeProcurement.inReach(level,actor,cutter) && HutRecipeProcurement.inReach(level,actor,rackPos)){continue;}
                            for(var stand:BlockPos.withinManhattan(rackPos,2,1,2)){
                                if(!workplace.isInBuilding(stand) || !HousingCommutes.standable(level,stand)
                                    || !HutRecipeProcurement.visibleFromStand(level,stand,rackPos) || !HutRecipeProcurement.visibleFromStand(level,stand,cutter)){continue;}
                                if(actor.getNavigation().moveTo(stand.getX()+.5,stand.getY(),stand.getZ()+.5,1)){
                                    return "Carpenter walking to the Sawmill rack and stonecutter";
                                }
                            }
                        }
                    }
                }
            }
            }
        }
        return null;
    }
}
