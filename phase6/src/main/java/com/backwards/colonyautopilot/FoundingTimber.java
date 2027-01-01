package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.workerbuildings.ITownHall;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.compatibility.ICompatibilityManager;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.tileentities.TileEntityRack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent.BreakEvent;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.level.BlockEvent;

final class FoundingTimber {
   private static final String CARGO = "colonyautopilot:founding_log";
   private static final String CARGO_COUNT = "colonyautopilot:founding_cargo_count";
   private static final String DRY_CARGO_HALL = "colonyautopilot:founding_dry_cargo_hall";
   private static final String STUMPS = "colonyautopilot:founding_tree_stumps";
   private static final String REPLANTING = "colonyautopilot:founding_planting_trip";
   private static final String NEXT_TRUNK = "colonyautopilot:founding_next_trunk";
   private static final String UNFINISHED = "colonyautopilot:unfinished_tree_trunks";
   private static final String TRIP = "colonyautopilot:founding_trip";
   private static final String DETOURS = "colonyautopilot:founding_detours";
   private static final String APPROACH = "colonyautopilot:founding_approach";

    private FoundingTimber() {}

    static boolean carrying(AbstractEntityCitizen worker){return worker.getPersistentData().contains(CARGO);}

    static void markCollectedSupply(AbstractEntityCitizen worker,ItemStack collected){
        FoundingProspecting.closeBatch(worker);
        worker.getPersistentData().putString(CARGO,BuiltInRegistries.ITEM.getKey(collected.getItem()).toString());
        worker.getPersistentData().putInt(CARGO_COUNT,collected.getCount());
        worker.getPersistentData().remove(DRY_CARGO_HALL);
    }

   static boolean dryGathering(FoundingTimber.Raw raw) {
      return raw == FoundingTimber.Raw.STONE
         || raw == FoundingTimber.Raw.COAL
         || raw == FoundingTimber.Raw.DIORITE
         || raw == FoundingTimber.Raw.IRON
         || raw == FoundingTimber.Raw.SURFACE_SOIL;
   }

   static boolean dryCargo(AbstractEntityCitizen worker, BlockPos target) {
      ICitizenData person = worker.getCitizenData();
      IColony colony = person == null ? null : person.getColony();
      ITownHall hall = colony == null ? null : (ITownHall)colony.getServerBuildingManager().getTownHall();
      CompoundTag data = worker.getPersistentData();
      return target != null
         && (hall != null && target.equals(hall.getID()) || HutRecipeProcurement.preOrderPaidReturn(worker, target))
         && data.contains("colonyautopilot:founding_dry_cargo_hall")
         && data.getLong("colonyautopilot:founding_dry_cargo_hall") == target.asLong()
         && carrying(worker)
         && !cargo(worker).isEmpty();
   }

    static boolean dryCargoReturnPending(AbstractEntityCitizen worker){return worker.getPersistentData().contains(DRY_CARGO_HALL);}

   // A sapling can grow with a founder inside its low canopy. Only open
   // headroom for a real, same-height exit. Never move the citizen or the trunk.
   private record CanopyExit(BlockPos feet, BlockPos next, long until) {}
   private static final java.util.Map<AbstractEntityCitizen, CanopyExit> EXITS = new java.util.WeakHashMap<>();

   static boolean escapeCanopy(IColony colony, ServerLevel level) {
      if (!AdaptiveDevelopment.enabled(colony) || EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
            || !colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.BREAK_BLOCKS)) { return false; }
      for (var person : colony.getCitizenManager().getCitizens().stream().limit(32).toList()) {
         if (person.isChild() || person.isPaused() || person.isAsleep() || person.getJob() != null
               || person.getWorkBuilding() != null || person.getSaturation() >= 8
               || WorkforceDirector.protectedEmployment(colony, person) || CareerDirector.training(person)) { continue; }
         var worker = person.getEntity().orElse(null);
         if (worker == null || worker.level() != level || !worker.isAlive() || worker.isPassenger()
               || worker.isSleeping() || worker.getTarget() != null || !worker.getNavigation().isDone()
               || !WorkstationWalk.entityActive(level, worker.blockPosition())) { continue; }
         if (clearHeadroom(colony, level, worker)) { return true; }
      }
      return false;
   }

   private static boolean clearHeadroom(IColony colony, ServerLevel level, AbstractEntityCitizen worker) {
      BlockPos feet = worker.blockPosition();
      BlockPos head = feet.above();
      var follow = EXITS.remove(worker);
      if (!feetClear(level, feet)) { return false; }
      boolean inside = naturalLeaf(level, head) && head.equals(BlockPos.containing(worker.getEyePosition()));
      if (!inside && (follow == null || !follow.feet().equals(feet) || follow.until() < level.getGameTime()
            || !level.getBlockState(head).isAir())) { return false; }
      var plots = ProtectedZones.footprintsFor(colony);
      if (!HutRecipeProcurement.allowed(colony, level, feet, null, plots)) { return false; }
      BlockPos next = null;
      boolean open = false;
      for (var direction : Direction.Plane.HORIZONTAL) {
         var side = feet.relative(direction);
         if (!feetClear(level, side)) { continue; }
         if (level.getBlockState(side.above()).isAir()) {
            if (!inside) { return false; }
            open = true;
            next = null;
            break;
         }
         if (!naturalLeaf(level, side.above()) || !inside && !side.above().equals(follow.next())) { continue; }
         var outside = side.relative(direction);
         if (feetClear(level, outside) && level.getBlockState(outside.above()).isAir()
               && clearable(colony, level, side.above(), plots)) { next = side.above(); }
      }
      if (!open && next == null) { return false; }
      var leaf = inside ? head : next;
      if (leaf == null || !clearable(colony, level, leaf, plots)
            || !inside && !HutRecipeProcurement.inReach(level, worker, leaf)) { return false; }
      var state = level.getBlockState(leaf);
      var owner = HutPlacement.owner(colony, level);
      if (NeoForge.EVENT_BUS.post(new BreakEvent(level, leaf, state, owner)).isCanceled()
            || !feet.equals(worker.blockPosition()) || level.getBlockState(leaf) != state
            || !clearable(colony, level, leaf, ProtectedZones.footprintsFor(colony))
            || !level.destroyBlock(leaf, true, worker)) { return false; }
      worker.swing(InteractionHand.MAIN_HAND);
      if (inside && next != null) { EXITS.put(worker, new CanopyExit(feet, next, level.getGameTime() + 400L)); }
      ColonyAutopilot.LOGGER.debug("Founding canopy exit citizen={} opened {}", worker.getCitizenData().getId(), leaf);
      return true;
   }

   private static boolean feetClear(ServerLevel level, BlockPos feet) {
      return WorkstationWalk.entityActive(level, feet) && level.getBlockState(feet).isAir()
            && level.getBlockState(feet.below()).is(BlockTags.DIRT)
            && level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP);
   }

   private static boolean naturalLeaf(ServerLevel level, BlockPos leaf) {
      var state = level.getBlockState(leaf);
      return state.getBlock() instanceof LeavesBlock && state.is(BlockTags.LEAVES)
            && !state.getOptionalValue(LeavesBlock.PERSISTENT).orElse(true)
            && state.getFluidState().isEmpty() && !state.hasBlockEntity();
   }

   private static boolean clearable(IColony colony, ServerLevel level, BlockPos leaf, List<SiteSelector.Footprint> plots) {
      var owner = HutPlacement.owner(colony, level);
      return naturalLeaf(level, leaf) && level.mayInteract(owner, leaf)
            && colony.getPermissions().hasPermission(owner, Action.BREAK_BLOCKS)
            && HutRecipeProcurement.allowed(colony, level, leaf, null, plots)
            && colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(b -> b.isInBuilding(leaf));
   }

   static ItemStack cargo(AbstractEntityCitizen worker) {
      String id = worker.getPersistentData().getString("colonyautopilot:founding_log");
      InventoryCitizen inventory = worker.getCitizenData().getInventory();

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         ItemStack item = inventory.getStackInSlot(slot);
         if (!item.isEmpty() && BuiltInRegistries.ITEM.getKey(item.getItem()).toString().equals(id) && HutRecipeProcurement.preOrderCargoMatches(worker, item)) {
            return item.copyWithCount(Math.min(item.getCount(), cargoCount(worker)));
         }
      }

      return ItemStack.EMPTY;
   }

    static ItemStack prospectingCargo(AbstractEntityCitizen worker){
        var data=worker.getPersistentData();
        int declared=data.getInt(CARGO_COUNT);
        if(!carrying(worker) || declared<=0){return ItemStack.EMPTY;}
        var inventory=worker.getCitizenData().getInventory();
        var sample=ItemStack.EMPTY;int total=0;
        for(int slot=0;slot<inventory.getSlots();slot++){
            var stack=inventory.getStackInSlot(slot);
            if(stack.isEmpty() || !BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(data.getString(CARGO))){continue;}
            if(sample.isEmpty()){sample=stack;}
            else if(!ItemStack.isSameItemSameComponents(sample,stack)){return ItemStack.EMPTY;}
            total+=stack.getCount();if(total>declared){return ItemStack.EMPTY;}
        }
        return total==declared && !sample.isEmpty()?sample.copyWithCount(total):ItemStack.EMPTY;
    }

    private static int cargoCount(AbstractEntityCitizen worker){
        return Math.max(1,worker.getPersistentData().getInt(CARGO_COUNT));
    }

    // Only a fresh surface-stone cut may extend a quarry load. Saves, relocation,
    // partial deliveries and failed attempts all revert to the usual dry return.
    private record QuarryLoad(long cut, BlockPos feet, BlockPos destination, int count) {}
    private static final java.util.Map<AbstractEntityCitizen, QuarryLoad> STONE_LOADS = new java.util.WeakHashMap<>();

    static boolean takeQuarryTurn(ServerLevel level, AbstractEntityCitizen worker, BlockPos hall) {
        var load = STONE_LOADS.remove(worker);
        if (load == null || !load.destination().equals(hall) || !load.feet().equals(worker.blockPosition())
              || !dryCargo(worker, hall) || load.count() != cargoCount(worker) || load.count() != cargo(worker).getCount()) { return false; }
        long age = level.getGameTime() - load.cut();
        return age > 0 && age <= 400 && load.count() < 8;
    }

    static void releaseCargo(AbstractEntityCitizen worker,int amount){
        STONE_LOADS.remove(worker);
        FoundingProspecting.closeBatch(worker);
        var state=worker.getPersistentData();
        int left=cargoCount(worker)-amount;
        if(left>0){state.putInt(CARGO_COUNT,left);}
        else{state.remove(CARGO);state.remove(CARGO_COUNT);state.remove(DRY_CARGO_HALL);}
    }

    static ItemStack pickaxe(AbstractEntityCitizen worker){
        return tool(worker,net.minecraft.tags.ItemTags.PICKAXES);
    }

    static ItemStack ironMiningTool(AbstractEntityCitizen worker){
        var bag=worker.getCitizenData().getInventory();
        for(int i=0;i<bag.getSlots();i++){
            var stack=bag.getStackInSlot(i);
            if(stack.is(net.minecraft.tags.ItemTags.PICKAXES) && stack.isCorrectToolForDrops(net.minecraft.world.level.block.Blocks.IRON_ORE.defaultBlockState())){return stack;}
        }
        return ItemStack.EMPTY;
    }

    static ItemStack tool(AbstractEntityCitizen worker,net.minecraft.tags.TagKey<net.minecraft.world.item.Item> kind){
        var inventory=worker.getCitizenData().getInventory();
        for(int slot=0;slot<inventory.getSlots();slot++){
            var item=inventory.getStackInSlot(slot);
            if(item.is(kind)){return item;}
        }
        return ItemStack.EMPTY;
    }

   private static boolean surfaceSoil(IColony colony, ServerLevel level, AbstractEntityCitizen actor, BlockPos at) {
      BlockState state = level.getBlockState(at);
      if ((state.is(Blocks.DIRT) || state.is(Blocks.GRASS_BLOCK))
         && WorkstationWalk.entityActive(level, at)
         && level.isEmptyBlock(at.above())
         && level.canSeeSky(at.above())
         && level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)
         && HutRecipeProcurement.allowed(colony, level, at, null, ProtectedZones.footprintsFor(colony))
         && HutRecipeProcurement.preOrderSoilSourceAllowed(colony, level, at)
         && level.mayInteract(HutPlacement.owner(colony, level), at)) {
         for (Direction face : Direction.values()) {
            BlockPos neighbor = at.relative(face);
            if (!level.isLoaded(neighbor) || !level.getFluidState(neighbor).isEmpty()) {
               return false;
            }
         }

         boolean west = surfaceNeighbor(level, at.west());
         boolean east = surfaceNeighbor(level, at.east());
         boolean north = surfaceNeighbor(level, at.north());
         boolean south = surfaceNeighbor(level, at.south());
         if (west && east || north && south) {
            AABB box = new AABB(at);
            return !level.getEntitiesOfClass(
                     LivingEntity.class, box.inflate(0.0, 1.0, 0.0), entity -> entity.isAlive() && entity.getBoundingBox().move(0.0, -0.1, 0.0).intersects(box)
                  )
                  .isEmpty()
               ? false
               : ColonyGrounds.get(level)
                  .roads(colony.getID())
                  .values()
                  .stream()
                  .flatMap(Collection::stream)
                  .noneMatch(step -> Math.abs(step.getX() - at.getX()) <= 1 && Math.abs(step.getZ() - at.getZ()) <= 1);
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   private static boolean surfaceNeighbor(ServerLevel level, BlockPos at) {
      if (level.isLoaded(at) && level.isEmptyBlock(at.above()) && level.isEmptyBlock(at.above(2)) && level.getFluidState(at).isEmpty()) {
         BlockState state = level.getBlockState(at);
         return (state.is(Blocks.DIRT) || state.is(Blocks.GRASS_BLOCK)) && state.isFaceSturdy(level, at, Direction.UP);
      } else {
         return false;
      }
   }

    static String review(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, AbstractEntityCitizen worker) {
        return gather(colony,level,hall,rack,worker,Raw.TIMBER);
    }

    static String gather(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, AbstractEntityCitizen worker,Raw raw) {
        return gather(colony,level,hall,rack,worker,raw,ItemStack.EMPTY);
    }

    static String gather(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, AbstractEntityCitizen worker,Raw raw,ItemStack specificLog) {
        return gather(colony,level,hall,rack,worker,raw,specificLog,false);
    }

    static String gather(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, AbstractEntityCitizen worker,Raw raw,ItemStack specificLog,boolean withinReach) {
        return gather(colony,level,hall,rack,worker,raw,specificLog,withinReach,null);
    }

    static String gather(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, AbstractEntityCitizen worker,Raw raw,ItemStack specificLog,boolean withinReach,BlockPos destination) {
        return gather(colony,level,hall,rack,worker,raw,specificLog,withinReach,destination,null);
    }

    private static String gather(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen worker,
        Raw raw,ItemStack specificLog,boolean withinReach,BlockPos destination,FoundingQuarryAccess.Cut escape) {
        return gather(colony,level,hall,rack,worker,raw,specificLog,withinReach,destination,escape,null);
    }

    static String prospect(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen worker,
        FoundingProspecting.Cut cut){
        return gather(colony,level,hall,rack,worker,Raw.PROSPECT,ItemStack.EMPTY,true,cut.block(),null,cut);
    }

   private static String gather(
      IColony colony,
      ServerLevel level,
      IBuilding hall,
      TileEntityRack rack,
      AbstractEntityCitizen worker,
      FoundingTimber.Raw raw,
      ItemStack specificLog,
      boolean withinReach,
      BlockPos destination,
      FoundingQuarryAccess.Cut escape,
      FoundingProspecting.Cut prospect
   ) {
      BlockPos storage = raw == FoundingTimber.Raw.SURFACE_SOIL ? rack.getBlockPos() : hall.getID();
      if (raw != FoundingTimber.Raw.PROSPECT || prospect != null && FoundingProspecting.validCut(colony, level, hall, rack, worker, prospect)) {
         boolean mineStone = raw == FoundingTimber.Raw.IRON
            || raw == FoundingTimber.Raw.STONE
            || raw == FoundingTimber.Raw.COAL
            || raw == FoundingTimber.Raw.DIORITE
            || raw == FoundingTimber.Raw.PROSPECT;
         boolean terrain = mineStone
            || raw == FoundingTimber.Raw.SOIL
            || raw == FoundingTimber.Raw.SURFACE_SOIL
            || raw == FoundingTimber.Raw.SAND
            || raw == FoundingTimber.Raw.GRAVEL
            || raw == FoundingTimber.Raw.FLINT;
         boolean independentTerrain = terrain && prospect == null && escape == null;
         boolean strictMining = dryGathering(raw) && escape == null;
         InventoryCitizen inventory = worker.getCitizenData().getInventory();
         CompoundTag data = worker.getPersistentData();
         String storageTransfer = "colonyautopilot:raw_storage_transfer";
         if (!withinReach && data.contains("colonyautopilot:raw_storage_transfer") && !dryCargoReturnPending(worker)) {
            FoundingProspecting.closeBatch(worker);
            CompoundTag transfer = data.getCompound("colonyautopilot:raw_storage_transfer");
            String action = HutRecipeProcurement.relieveSeedOverflow(colony, level, worker, null, transfer);
            if (!transfer.contains("overflowSeeds")) {
               data.remove("colonyautopilot:raw_storage_transfer");
            }

            return action;
         } else {
            if (raw == FoundingTimber.Raw.FLINT && !carrying(worker)) {
               for (int slot = 0; slot < inventory.getSlots(); slot++) {
                  ItemStack held = inventory.getStackInSlot(slot);
                  if (held.is(Items.FLINT)) {
                     FoundingGravel.finished(worker);
                     markCollectedSupply(worker, held.copyWithCount(1));
                     break;
                  }
               }
            }

            CompoundTag site = rack.getPersistentData();
            if (!withinReach && dryCargoReturnPending(worker) && !data.contains("colonyautopilot:founding_log")) {
               data.remove("colonyautopilot:founding_dry_cargo_hall");
               return "founding mining cargo marker is already exhausted; released its empty return intent";
            }

            if (!withinReach && data.contains("colonyautopilot:founding_log")) {
               FoundingProspecting.closeBatch(worker);
               if (data.contains("colonyautopilot:founding_dry_cargo_hall")) {
                  if (cargo(worker).isEmpty()) {
                     releaseCargo(worker, Integer.MAX_VALUE);
                     return "founding mining cargo is no longer in inventory; released its empty return intent";
                  }

                  if (!dryCargo(worker, storage)) {
                     return "waiting for the original Town Hall to receive paid mining cargo";
                  }

                  if (!WorkstationWalk.activeDryFooting(level, worker)
                     || !WorkstationWalk.entityActive(level, storage)
                     || !HutRecipeProcurement.inReach(level, worker, storage)) {
                     if (WorkstationWalk.prepareDryReturn(level, worker, hall, storage) == null) {
                        return "holding paid mining cargo until a dry walking return to the Town Hall is proved";
                     }

                     FoundingFood.walkToDryTask(level, worker, storage);
                     return "founding adult is carrying materials along a proved dry return to the Town Hall";
                  }
               } else if (!FoundingFood.approachFoundingTask(level, worker, storage)) {
                  String exit = tryQuarryExit(colony, level, hall, rack, worker, storage);
                  return exit != null ? exit : "founding adult is carrying materials to the Town Hall";
               }

               for (int slot = 0; slot < inventory.getSlots(); slot++) {
                  ItemStack unit = inventory.extractItem(slot, cargoCount(worker), true);
                  if (!unit.isEmpty()
                     && BuiltInRegistries.ITEM.getKey(unit.getItem()).toString().equals(data.getString("colonyautopilot:founding_log"))
                     && HutRecipeProcurement.preOrderCargoMatches(worker, unit)) {
                     int fits = unit.getCount() - ItemHandlerHelper.insertItemStacked(rack.getInventory(), unit, true).getCount();
                     if (fits <= 0) {
                        String compact = HutRecipeProcurement.compactDeliveryRack(level, worker, rack);
                        if (compact != null) {
                           return compact;
                        }

                        if (dryCargoReturnPending(worker)) {
                           return "Town Hall needs rack space for paid mining cargo; holding its strict return";
                        }

                        CompoundTag transfer = new CompoundTag();
                        String relief = HutRecipeProcurement.relieveSeedOverflow(colony, level, worker, rack, transfer);
                        if (transfer.contains("overflowSeeds")) {
                           data.put("colonyautopilot:raw_storage_transfer", transfer);
                        }

                        return relief == null ? "Town Hall needs rack space for founding supplies" : relief;
                     }

                     ItemStack paid = inventory.extractItem(slot, fits, false);
                     ItemStack excess = ItemHandlerHelper.insertItemStacked(rack.getInventory(), paid, false);
                     if (!excess.isEmpty()) {
                        Block.popResource(level, storage, excess);
                     }

                     rack.setChanged();
                     HutRecipeProcurement.stockChanged(colony);
                     releaseCargo(worker, paid.getCount());
                     FoundingGravel.queueRemainder(worker);
                     return "founding adult delivered " + unit.getHoverName().getString();
                  }
               }

               releaseCargo(worker, Integer.MAX_VALUE);
            }

            if (raw == FoundingTimber.Raw.SURFACE_SOIL && !HutRecipeProcurement.preOrderSoilCurrent(level, worker, storage)) {
               return "waiting for the exact current pre-order soil bill and authorized worker";
            }

            if (raw == FoundingTimber.Raw.TIMBER && !WorkstationWalk.entityActive(level, worker.blockPosition())) {
               return "waiting for an active founding adult before gathering timber";
            }

            FakePlayer owner = HutPlacement.owner(colony, level);
            if (!colony.getPermissions().hasPermission(owner, Action.BREAK_BLOCKS)) {
               return "founding timber harvest lacks permission";
            }

            if (raw == FoundingTimber.Raw.FLINT && !withinReach) {
               String gravel = FoundingGravel.review(colony, level, hall, rack, worker);
               if (gravel != null) {
                  return gravel;
               }
            }

            List<SiteSelector.Footprint> zones = ProtectedZones.footprintsFor(colony);
            if (raw == FoundingTimber.Raw.TIMBER && withinReach && destination != null && level.getBlockState(destination).is(BlockTags.LEAVES)) {
               return recoverCanopySeed(colony, level, hall, rack, worker, zones, destination);
            }

            ItemStack tool = raw != FoundingTimber.Raw.IRON && raw != FoundingTimber.Raw.PROSPECT
               ? (mineStone ? pickaxe(worker) : (raw == FoundingTimber.Raw.SURFACE_SOIL ? tool(worker, ItemTags.SHOVELS) : ItemStack.EMPTY))
               : ironMiningTool(worker);
            ItemStack axe = raw == FoundingTimber.Raw.TIMBER ? tool(worker, ItemTags.AXES) : ItemStack.EMPTY;
            if (mineStone && tool.isEmpty()) {
               return "waiting for a paid founding pickaxe";
            }

            boolean allowConversion = raw == FoundingTimber.Raw.TIMBER
               && !specificLog.isEmpty()
               && AutopilotConfig.get(colony, AutopilotConfig.CITIZEN_WOOD_CONVERSION);
            boolean boardRequest = specificLog.is(ItemTags.PLANKS);
            HashMap<Item, Boolean> compatible = new HashMap<>();
            Set<BlockPos> paidStair = independentTerrain ? FoundingProspecting.paidStairSupports(hall, rack) : Set.of();
            CompoundTag unfinished = site.getCompound("colonyautopilot:unfinished_tree_trunks");
            BlockPos best = prospect == null ? null : prospect.block();
            if (raw == FoundingTimber.Raw.TIMBER && !withinReach && data.contains("colonyautopilot:founding_planting_trip")) {
               String planting = replant(colony, level, rack, worker, false);
               if (planting != null && level.getGameTime() < data.getLong("colonyautopilot:founding_planting_trip")) {
                  return planting;
               }

               data.remove("colonyautopilot:founding_planting_trip");
            }

            BlockPos protectedCandidate = null;
            boolean continuingBest = false;
            double distance = Double.MAX_VALUE;
            BlockPos home = storage;
            long now = level.getGameTime();
            CompoundTag detours = data.getCompound("colonyautopilot:founding_detours");
            HashSet<Long> deferred = new HashSet<>();

            for (String key : Set.copyOf(detours.getAllKeys())) {
               if (detours.getLong(key) <= now) {
                  detours.remove(key);
               } else {
                  try {
                     deferred.add(Long.parseLong(key));
                  } catch (NumberFormatException invalid) {
                     detours.remove(key);
                  }
               }
            }

            HashSet<Long> roads = new HashSet<>();
            ColonyGrounds.get(level).roads(colony.getID()).values().forEach(route -> route.forEach(pos -> roads.add(ChunkPos.asLong(pos.getX(), pos.getZ()))));
            String surveyKey = "colonyautopilot:survey_" + raw.name().toLowerCase(Locale.ROOT);
            if ((raw == FoundingTimber.Raw.TIMBER || raw == FoundingTimber.Raw.FLOWER) && !specificLog.isEmpty()) {
               surveyKey = surveyKey + "_" + BuiltInRegistries.ITEM.getKey(specificLog.getItem());
            }

            int window = Math.floorMod(site.getInt(surveyKey), 9);
            int cell = (window + 4) % 9;
            int column = cell % 3 - 1;
            int row = cell / 3 - 1;
            BlockPos search = withinReach ? worker.blockPosition() : home.offset(column * 49, 0, row * 49);
            int radius = withinReach ? 3 : 24;

            for (int x = search.getX() - radius; prospect == null && x <= search.getX() + radius; x++) {
               for (int z = search.getZ() - radius; z <= search.getZ() + radius; z++) {
                  if (level.hasChunk(x >> 4, z >> 4)) {
                     int top = level.getHeight(
                           raw != FoundingTimber.Raw.CANE && raw != FoundingTimber.Raw.FLOWER ? Types.MOTION_BLOCKING_NO_LEAVES : Types.WORLD_SURFACE, x, z
                        )
                        - 1;
                     BlockPos crown = new BlockPos(x, top, z);
                     BlockPos base = crown;
                     if (!strictMining && raw != FoundingTimber.Raw.TIMBER || WorkstationWalk.entityActive(level, base)) {
                        if (raw == FoundingTimber.Raw.FLOWER) {
                           if (specificLog.isEmpty()
                              || level.getBlockState(base).getBlock().asItem() != specificLog.getItem()
                              || !level.getBlockState(base).is(BlockTags.SMALL_FLOWERS)) {
                              continue;
                           }
                        } else if (raw == FoundingTimber.Raw.CANE) {
                           if (!level.getBlockState(base).is(Blocks.SUGAR_CANE) || !level.getBlockState(base.below()).is(Blocks.SUGAR_CANE)) {
                              continue;
                           }
                        } else if (raw == FoundingTimber.Raw.SAND || raw == FoundingTimber.Raw.GRAVEL || raw == FoundingTimber.Raw.FLINT) {
                           if (!level.getBlockState(base).is(raw == FoundingTimber.Raw.SAND ? Blocks.SAND : Blocks.GRAVEL)
                              || base.getY() < home.getY() - 1
                              || base.distSqr(home) < 36.0
                              || !level.isEmptyBlock(base.above())
                              || !level.getBlockState(base.below()).isFaceSturdy(level, base.below(), Direction.UP)) {
                              continue;
                           }
                        } else if (raw == FoundingTimber.Raw.SURFACE_SOIL) {
                           if (base.distSqr(home) < 36.0 || !surfaceSoil(colony, level, worker, base)) {
                              continue;
                           }
                        } else if (raw == FoundingTimber.Raw.SOIL) {
                           BlockState ground = level.getBlockState(base);
                           if (base.getY() < home.getY()
                              || !ground.is(Blocks.DIRT) && !ground.is(Blocks.GRASS_BLOCK)
                              || !level.getBlockState(base.above()).isAir()
                              || base.distSqr(home) < 36.0
                              || !level.getBlockState(base.below()).isFaceSturdy(level, base.below(), Direction.UP)) {
                              continue;
                           }
                        } else if (mineStone) {
                           boolean target = raw == FoundingTimber.Raw.IRON
                              ? level.getBlockState(base).is(BlockTags.IRON_ORES)
                              : (
                                 raw == FoundingTimber.Raw.COAL
                                    ? level.getBlockState(base).is(BlockTags.COAL_ORES)
                                    : level.getBlockState(base).is(raw == FoundingTimber.Raw.DIORITE ? Blocks.DIORITE : Blocks.STONE)
                              );
                           if (!target
                              || !level.getBlockState(base.below()).isFaceSturdy(level, base.below(), Direction.UP)
                              || !tool.isCorrectToolForDrops(level.getBlockState(base))
                              || !level.getBlockState(base.above()).isAir()) {
                              continue;
                           }
                        } else {
                           if (!level.getBlockState(crown).is(BlockTags.LOGS)) {
                              continue;
                           }

                           while (base.getY() > top - 32 && level.getBlockState(base.below()).is(BlockTags.LOGS)) {
                              base = base.below();
                           }

                           BlockState original = level.getBlockState(base);
                           boolean recorded = unfinished.getString(Long.toString(base.asLong()))
                              .equals(BuiltInRegistries.ITEM.getKey(original.getBlock().asItem()).toString());
                           if (!ForesterGrove.isTree(level, colony, x, top, z)
                              && (
                                 !recorded
                                    || colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(building -> building.isInBuilding(crown))
                              )) {
                              continue;
                           }

                           if (boardRequest) {
                              if (!compatible.computeIfAbsent(
                                 original.getBlock().asItem(),
                                 item -> {
                                    CraftingInput input = CraftingInput.of(1, 1, List.of(new ItemStack(item)));
                                    return level.getRecipeManager()
                                       .getRecipeFor(RecipeType.CRAFTING, input, level)
                                       .map(r -> ((CraftingRecipe)r.value()).assemble(input, level.registryAccess()))
                                       .filter(
                                          board -> board.is(specificLog.getItem())
                                             || allowConversion && CitizenWoodConversion.acceptsFoundingInput(level, board, specificLog)
                                       )
                                       .isPresent();
                                 }
                              )) {
                                 continue;
                              }
                           } else if (!specificLog.isEmpty() && original.getBlock().asItem() != specificLog.getItem()) {
                              BlockState stripped = AxeItem.getAxeStrippingState(original);
                              if ((axe.isEmpty() || stripped == null || stripped.getBlock().asItem() != specificLog.getItem())
                                 && (
                                    !allowConversion
                                       || !compatible.computeIfAbsent(
                                          original.getBlock().asItem(),
                                          item -> CitizenWoodConversion.acceptsFoundingInput(level, new ItemStack(item), specificLog)
                                       )
                                 )) {
                                 continue;
                              }
                           }

                           boolean continuing = site.contains("colonyautopilot:founding_next_trunk")
                                 && site.getLong("colonyautopilot:founding_next_trunk") == base.asLong()
                              || unfinished.getString(Long.toString(base.asLong()))
                                 .equals(BuiltInRegistries.ITEM.getKey(original.getBlock().asItem()).toString());
                           if (!continuing && !level.getBlockState(base.below()).is(BlockTags.DIRT)
                              || !withinReach
                                 && !HutRecipeProcurement.inReach(level, worker, base)
                                 && !visibleLogFace(level, worker.getEyePosition(), base)
                                 && !hasHarvestStand(level, base)) {
                              continue;
                           }
                        }

                        BlockPos at = base;
                        if (withinReach && raw == Raw.STONE && carrying(worker)
                              && (!FoundingQuarryAccess.inMiningReach(level, worker, at)
                                 || !level.noCollision(new net.minecraft.world.phys.AABB(at.above()))
                                 || !level.getEntities(worker, new net.minecraft.world.phys.AABB(at.above())).isEmpty()
                                 || worker.blockPosition().below().equals(at))) { continue; }
                        if (!paidStair.contains(at)
                           && (destination == null || at.equals(destination))
                           && !deferred.contains(at.asLong())
                           && (
                              !withinReach
                                 || HutRecipeProcurement.inReach(level, worker, at)
                                 || raw == FoundingTimber.Raw.TIMBER && visibleLogFace(level, worker.getEyePosition(), at)
                                 || escape != null && escape.block().equals(at) && FoundingQuarryAccess.inMiningReach(level, worker, at)
                           )) {
                           if (zones.stream().anyMatch(zone -> zone.intersects(at.getX(), at.getZ(), at.getX(), at.getZ()))) {
                              if (raw == FoundingTimber.Raw.TIMBER && protectedCandidate == null) {
                                 protectedCandidate = at.immutable();
                              }
                           } else if (!roads.contains(ChunkPos.asLong(at.getX(), at.getZ()))
                              && DistrictPlanning.claimedAnchor(colony, level, at)
                              && level.mayInteract(owner, at)
                              && !colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(building -> building.isInBuilding(at))) {
                              double candidate = worker.blockPosition().distSqr(at);
                              boolean continuing = raw == FoundingTimber.Raw.TIMBER
                                 && (
                                    site.contains("colonyautopilot:founding_next_trunk") && site.getLong("colonyautopilot:founding_next_trunk") == at.asLong()
                                       || unfinished.contains(Long.toString(at.asLong()))
                                 );
                              if (continuing && !continuingBest || continuing == continuingBest && candidate < distance) {
                                 distance = candidate;
                                 best = at;
                                 continuingBest = continuing;
                              }
                           }
                        }
                     }
                  }
               }
            }
            String resource = switch (raw) {
               case TIMBER -> "timber";
               case STONE -> "surface stone";
               case SOIL -> "raised dirt above Town Hall ground level";
               case COAL -> "exposed coal ore";
               case DIORITE -> "exposed diorite";
               case IRON -> "exposed iron ore";
               case CANE -> "regrown sugar cane above a living stalk";
               case SAND -> "exposed sand";
               case GRAVEL -> "exposed gravel";
               case FLINT -> "flint from exposed gravel";
               case FLOWER -> "flowers for a registered dye recipe";
               case PROSPECT -> "prospecting terrain";
               case SURFACE_SOIL -> "unreserved surface soil for the exact construction bill";
            };
            if (best == null) {
               if (!withinReach) {
                  site.putInt(surveyKey, (window + 1) % 9);
                  rack.setChanged();
               }

               if (raw == FoundingTimber.Raw.TIMBER && !withinReach) {
                  String planted = replant(colony, level, rack, worker, false);
                  if (planted != null) {
                     return planted;
                  }

                  for (ICitizenData citizen : colony.getCitizenManager().getCitizens().stream().limit(32L).toList()) {
                     if (citizen.getJob() == null
                        && !citizen.isAsleep()
                        && !(citizen.getSaturation() < 6.0)
                        && SpecialistReadiness.activeWorker(level, citizen)
                        && !WorkforceDirector.protectedEmployment(colony, citizen)
                        && !CareerDirector.training(citizen)) {
                        AbstractEntityCitizen planter = (AbstractEntityCitizen)citizen.getEntity().orElse(null);
                        if (planter != null && planter != worker && planter.getTarget() == null && !planter.isPassenger() && !carrying(planter)) {
                           planted = replant(colony, level, rack, planter, false);
                           if (planted != null) {
                              return planted;
                           }
                        }
                     }
                  }
               }

               if (raw == FoundingTimber.Raw.TIMBER && !withinReach) {
                  String seed = collectStoredSapling(colony, level, hall, rack, worker);
                  if (seed != null) {
                     return seed;
                  }

                  String canopySeed = recoverCanopySeed(colony, level, hall, rack, worker, zones, null);
                  if (canopySeed != null) {
                     return canopySeed;
                  }
               }

               return "founding adult needs reachable "
                  + (specificLog.isEmpty() ? resource : specificLog.getHoverName().getString())
                  + " on unprotected colony land"
                  + (
                     protectedCandidate == null
                        ? ""
                        : "; matching tree at "
                           + protectedCandidate.toShortString()
                           + " lies in a protected zone; keep the project queued or change the zone in the Ledger"
                  );
            } else {
               boolean inGatheringReach = HutRecipeProcurement.inReach(level, worker, best)
                  || raw == FoundingTimber.Raw.TIMBER && visibleLogFace(level, worker.getEyePosition(), best)
                  || (escape != null || prospect != null) && FoundingQuarryAccess.inMiningReach(level, worker, best);
               if (strictMining && !inGatheringReach) {
                  BlockPos stand = WorkstationWalk.prepareDry(level, worker, best, false, false);
                  FoundingQuarryAccess.Proof proof = stand == null ? null : FoundingQuarryAccess.fromActiveStand(colony, level, storage, stand);
                  if (proof == null || !proof.validActive(colony, level)) {
                     WorkstationWalk.forgetDry(worker);
                     if (detours.size() >= 32) {
                        detours.getAllKeys().stream().min(Comparator.comparingLong(detours::getLong)).ifPresent(detours::remove);
                     }

                     detours.putLong(Long.toString(best.asLong()), now + 400L);
                     data.put("colonyautopilot:founding_detours", detours);
                     if (!withinReach) {
                        site.putInt(surveyKey, (window + 1) % 9);
                        rack.setChanged();
                     }

                     return "founding adult needs reachable " + resource + " with a proved dry walk and Town Hall return";
                  } else {
                     if (!continueGatheringTrip(level, worker, best)) {
                        WorkstationWalk.forgetDry(worker);
                        return "founding adult is checking another approach to " + resource;
                     }

                     if (!withinReach) {
                        FoundingFood.walkToSupply(level, worker, best, storage, raw, specificLog);
                     }

                     return "founding adult is walking along a proved dry route to " + resource + " at " + best.toShortString();
                  }
               } else if (inGatheringReach
                  || (raw == FoundingTimber.Raw.TIMBER ? WorkstationWalk.approach(level, worker, best, false, true) : approach(level, worker, best, true))) {
                  data.remove("colonyautopilot:founding_trip");
                  if (!worker.onGround()) {
                     return "founding adult is approaching stable footing to gather " + resource;
                  }

                  if (raw == FoundingTimber.Raw.TIMBER
                     && (!WorkstationWalk.entityActive(level, worker.blockPosition()) || !WorkstationWalk.entityActive(level, best))) {
                     return "waiting for active terrain before gathering timber";
                  }

                  if (!strictMining
                     || WorkstationWalk.activeDryFooting(level, worker)
                        && WorkstationWalk.entityActive(level, best)
                        && WorkstationWalk.entityActive(level, storage)) {
                     FoundingQuarryAccess.Proof returnProof = prospect != null
                        ? prospect.proof()
                        : (
                           terrain && escape == null
                              ? (
                                 strictMining
                                    ? FoundingQuarryAccess.afterRemovalActive(level, hall, storage, worker, best)
                                    : FoundingQuarryAccess.afterRemoval(level, hall, worker, best)
                              )
                              : (escape == null ? null : escape.proof())
                        );
                     if (!terrain
                        || returnProof != null
                           && (escape == null || FoundingQuarryAccess.validCut(colony, level, hall, worker, escape))
                           && (prospect == null || FoundingProspecting.validCut(colony, level, hall, rack, worker, prospect))) {
                        if (independentTerrain && FoundingProspecting.paidStairSupports(hall, rack).contains(best)) {
                           return "leaving the paid prospecting stair support intact for its active episode";
                        }

                        BlockState state = level.getBlockState(best);
                        if (state.requiresCorrectToolForDrops() && !tool.isCorrectToolForDrops(state)
                           || level.getBlockEntity(best) != null
                           || ((BreakEvent)NeoForge.EVENT_BUS.post(new BreakEvent(level, best, state, owner))).isCanceled()
                           || level.getBlockState(best) != state) {
                           return "founding timber is protected or requires a tool";
                        }

                        if (independentTerrain && FoundingProspecting.paidStairSupports(hall, rack).contains(best)) {
                           return "leaving the paid prospecting stair support intact for its active episode";
                        }

                        if (raw == FoundingTimber.Raw.TIMBER
                           && (!WorkstationWalk.entityActive(level, worker.blockPosition()) || !WorkstationWalk.entityActive(level, best))) {
                           return "waiting for active terrain before gathering timber";
                        }

                        if (returnProof != null
                           && (
                              (strictMining ? !returnProof.validActive(colony, level) : !returnProof.valid(colony, level))
                                 || strictMining
                                    && (
                                       !WorkstationWalk.activeDryFooting(level, worker)
                                          || !WorkstationWalk.entityActive(level, best)
                                          || !WorkstationWalk.entityActive(level, storage)
                                    )
                                 || prospect != null && !FoundingProspecting.validCut(colony, level, hall, rack, worker, prospect)
                           )) {
                           return "waiting for the changed quarry footing to have a safe walking return";
                        }

                        if (raw != FoundingTimber.Raw.TIMBER
                           || boardRequest
                           || specificLog.isEmpty()
                           || state.getBlock().asItem() == specificLog.getItem()
                           || allowConversion && CitizenWoodConversion.acceptsFoundingInput(level, new ItemStack(state.getBlock()), specificLog)) {
                           List<ItemStack> drops = Block.getDrops(state, level, best, null, worker, tool);
                           if (raw == FoundingTimber.Raw.SURFACE_SOIL
                              && (
                                 drops.size() != 1
                                    || drops.getFirst().getCount() != 1
                                    || !ItemStack.isSameItemSameComponents(drops.getFirst(), new ItemStack(Items.DIRT))
                                    || !HutRecipeProcurement.preOrderSoilCurrent(level, worker, storage)
                                    || !surfaceSoil(colony, level, worker, best)
                                    || !ItemHandlerHelper.insertItemStacked(inventory, drops.getFirst(), true).isEmpty()
                              )) {
                              return "leaving surface soil intact until its exact finite bill, drop, storage and protected terrain are confirmed";
                           }

                           if (prospect != null
                              && (
                                 drops.isEmpty()
                                    || drops.stream().anyMatch(dropx -> !ItemStack.isSameItemSameComponents(dropx, drops.getFirst()))
                                    || drops.stream().mapToInt(ItemStack::getCount).sum() > drops.getFirst().getMaxStackSize()
                              )) {
                              return "prospecting terrain has unsupported multi-item loot; leaving the block intact";
                           }

                           if (prospect != null
                              && !ItemHandlerHelper.insertItemStacked(
                                    inventory, drops.getFirst().copyWithCount(drops.stream().mapToInt(ItemStack::getCount).sum()), true
                                 )
                                 .isEmpty()) {
                              return "founding prospector needs real inventory room for every cut byproduct; leaving the block intact";
                           }

                           if (prospect != null
                              && !FoundingProspecting.acceptsBatchDrops(
                                 colony,
                                 level,
                                 hall,
                                 rack,
                                 worker,
                                 prospect,
                                 drops.getFirst().copyWithCount(drops.stream().mapToInt(ItemStack::getCount).sum())
                              )) {
                              return "returning existing prospecting spoil before a different or oversized cut, or while Town Hall storage is full";
                           }

                           Item wanted = switch (raw) {
                              case TIMBER -> state.getBlock().asItem();
                              case STONE -> Items.COBBLESTONE;
                              case SOIL, SURFACE_SOIL -> Items.DIRT;
                              case COAL -> Items.COAL;
                              case DIORITE -> Items.DIORITE;
                              case IRON -> Items.RAW_IRON;
                              case CANE -> Items.SUGAR_CANE;
                              case SAND -> Items.SAND;
                              case GRAVEL -> Items.GRAVEL;
                              case FLINT -> Items.FLINT;
                              case FLOWER -> specificLog.getItem();
                              case PROSPECT -> drops.getFirst().getItem();
                           };
                           if (level.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)
                              && !drops.stream()
                                 .noneMatch(
                                    s -> s.is(wanted)
                                       || (raw == FoundingTimber.Raw.GRAVEL || raw == FoundingTimber.Raw.FLINT) && (s.is(Items.FLINT) || s.is(Items.GRAVEL))
                                 )
                              && level.destroyBlock(best, false, worker)) {
                              if (raw == FoundingTimber.Raw.SURFACE_SOIL) {
                                 HutRecipeProcurement.preOrderSoilCut(colony, worker, best);
                              }

                              if (raw == FoundingTimber.Raw.TIMBER && level.getBlockState(best.below()).is(BlockTags.DIRT)) {
                                 LinkedHashSet<Long> stumps = Arrays.stream(site.getLongArray("colonyautopilot:founding_tree_stumps"))
                                    .boxed()
                                    .collect(Collectors.toCollection(LinkedHashSet::new));
                                 CompoundTag species = site.getCompound("colonyautopilot:founding_tree_stumps_species");
                                 FoundingTimber.Canopy foliage = canopy(level, best, state.getBlock());
                                 Item seed = foliage == null ? null : foliage.seed();
                                 if (seed != null) {
                                    species.putString(Long.toString(best.asLong()), BuiltInRegistries.ITEM.getKey(seed).toString());
                                 }

                                 stumps.add(best.asLong());
                                 if (stumps.size() > 64) {
                                    long oldest = stumps.iterator().next();
                                    stumps.remove(oldest);
                                    species.remove(Long.toString(oldest));
                                 }

                                 site.put("colonyautopilot:founding_tree_stumps_species", species);
                                 site.putLongArray("colonyautopilot:founding_tree_stumps", stumps.stream().mapToLong(Long::longValue).toArray());
                                 if (seed != null) {
                                    collectTreeSeed(colony, level, worker, best, foliage.leaves(), seed, zones);
                                 }

                                 replant(colony, level, rack, worker, true);
                              } else if (raw == Raw.TIMBER && unfinished.getString(Long.toString(best.asLong()))
                                    .equals(BuiltInRegistries.ITEM.getKey(state.getBlock().asItem()).toString())) {
                                 recoverRecordedSeed(colony,level,rack,worker,best,state.getBlock(),zones);
                              }

                              if (raw == FoundingTimber.Raw.TIMBER) {
                                 unfinished.remove(Long.toString(best.asLong()));
                                 BlockState upper = level.getBlockState(best.above());
                                 if (upper.is(BlockTags.LOGS)) {
                                    if (unfinished.size() >= 64) {
                                       unfinished.remove((String)unfinished.getAllKeys().iterator().next());
                                    }

                                    unfinished.putString(
                                       Long.toString(best.above().asLong()), BuiltInRegistries.ITEM.getKey(upper.getBlock().asItem()).toString()
                                    );
                                 }

                                 site.put("colonyautopilot:unfinished_tree_trunks", unfinished);
                                 rack.setChanged();
                              }

                              if (!mineStone && (raw != FoundingTimber.Raw.SURFACE_SOIL || tool.isEmpty())) {
                                 if (raw == FoundingTimber.Raw.TIMBER && level.getBlockState(best.above()).is(BlockTags.LOGS)) {
                                    site.putLong("colonyautopilot:founding_next_trunk", best.above().asLong());
                                    rack.setChanged();
                                 } else if (raw == FoundingTimber.Raw.TIMBER) {
                                    site.remove("colonyautopilot:founding_next_trunk");
                                    rack.setChanged();
                                 }
                              } else {
                                 tool.getItem().mineBlock(tool, level, state, best, worker);
                              }

                              for (ItemStack drop : drops) {
                                 ItemStack remainder = ItemHandlerHelper.insertItemStacked(inventory, drop.copy(), false);
                                 if (drop.is(wanted) && remainder.getCount() < drop.getCount()) {
                                    String identity = BuiltInRegistries.ITEM.getKey(drop.getItem()).toString();
                                    if (escape == null && prospect == null
                                       || !carrying(worker)
                                       || data.getString("colonyautopilot:founding_log").equals(identity)) {
                                       int already = carrying(worker) ? cargoCount(worker) : 0;
                                       data.putString("colonyautopilot:founding_log", identity);
                                       data.putInt(
                                          "colonyautopilot:founding_cargo_count",
                                          Math.min(drop.getMaxStackSize(), already + drop.getCount() - remainder.getCount())
                                       );
                                       if (raw == Raw.STONE && escape == null && prospect == null
                                             && drop.is(Items.COBBLESTONE) && !data.contains("colonyautopilot:pre_order_raw")) {
                                          STONE_LOADS.put(worker, new QuarryLoad(now, worker.blockPosition(), storage, cargoCount(worker)));
                                       }
                                       if (dryGathering(raw) && escape == null) {
                                          data.putLong("colonyautopilot:founding_dry_cargo_hall", storage.asLong());
                                       } else {
                                          data.remove("colonyautopilot:founding_dry_cargo_hall");
                                       }
                                    }
                                 }

                                 if (!remainder.isEmpty()) {
                                    Block.popResource(level, best, remainder);
                                 }
                              }

                              if (raw == FoundingTimber.Raw.FLINT && carrying(worker) && cargo(worker).is(Items.FLINT)) {
                                 FoundingGravel.finished(worker);
                              }

                              if (raw == FoundingTimber.Raw.TIMBER || mineStone) {
                                 site.putBoolean(
                                    raw == FoundingTimber.Raw.TIMBER ? "colonyautopilot:founders_harvested_wood" : "colonyautopilot:founders_mined_stone", true
                                 );
                                 rack.setChanged();
                              }

                              worker.swing(InteractionHand.MAIN_HAND);
                              return "founding adult gathered " + resource;
                           } else {
                              return "waiting for usable " + resource;
                           }
                        } else {
                           BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(best), Direction.UP, best, false);
                           UseOnContext context = new UseOnContext(level, owner, InteractionHand.MAIN_HAND, axe, hit);
                           BlockState changed = state.getToolModifiedState(context, ItemAbilities.AXE_STRIP, false);
                           if (changed != null && changed.getBlock().asItem() == specificLog.getItem() && level.setBlockAndUpdate(best, changed)) {
                              String recorded = Long.toString(best.asLong());
                              if (unfinished.getString(recorded).equals(BuiltInRegistries.ITEM.getKey(state.getBlock().asItem()).toString())) {
                                 unfinished.putString(recorded, BuiltInRegistries.ITEM.getKey(changed.getBlock().asItem()).toString());
                                 site.put("colonyautopilot:unfinished_tree_trunks", unfinished);
                                 rack.setChanged();
                              }

                              axe.hurtAndBreak(1, worker, EquipmentSlot.MAINHAND);
                              worker.swing(InteractionHand.MAIN_HAND);
                              return "founding adult stripped a standing log for the Builder";
                           } else {
                              return "waiting for a usable axe stripping action";
                           }
                        }
                     } else {
                        if (detours.size() >= 32) {
                           detours.getAllKeys().stream().min(Comparator.comparingLong(detours::getLong)).ifPresent(detours::remove);
                        }

                        detours.putLong(Long.toString(best.asLong()), now + 400L);
                        data.put("colonyautopilot:founding_detours", detours);
                        return "leaving the quarry step intact until a walking return to the Town Hall is proved";
                     }
                  } else {
                     return "waiting for active terrain and a walking return before gathering " + resource;
                  }
               } else {
                  if (!withinReach) {
                     FoundingFood.walkToSupply(level, worker, best, storage, raw, specificLog);
                  }

                  return !continueGatheringTrip(level, worker, best)
                     ? "founding adult is checking another approach to " + resource
                     : "founding adult is walking to " + resource + " at " + best.toShortString();
               }
            }
         }
      } else {
         return "waiting for an explicitly validated paid prospecting cut";
      }
   }

    static String tryQuarryExit(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen actor,BlockPos target){
        var review=FoundingQuarryAccess.review(colony,level,hall,actor,target);
        if(review==null){return null;}
        if(review.cut()==null){return review.hold();}
        var cut=review.cut();
        if(!FoundingQuarryAccess.validCut(colony,level,hall,actor,cut)){return "waiting to recheck the changed quarry exit before mining";}
        var action=gather(colony,level,hall,rack,actor,cut.raw(),ItemStack.EMPTY,true,cut.block(),cut);
        return action.startsWith("founding adult gathered")?"mined one real surface block to open a return for existing paid quarry cargo":action;
    }

    private static Canopy canopy(ServerLevel level,BlockPos root,Block log){
        var compatibility=com.minecolonies.api.colony.IColonyManager.getInstance().getCompatibilityManager();
        for(int height=1;height<=32;height++){
            var stem=root.above(height);
            if(!level.isLoaded(stem)){break;}
            var state=level.getBlockState(stem);
            if(!state.is(log) && !state.is(BlockTags.LEAVES)){break;}
            for(var side:net.minecraft.core.Direction.values()){
                if(side==net.minecraft.core.Direction.DOWN){continue;}
                var pos=stem.relative(side);
                if(!level.isLoaded(pos)){continue;}
                var leaf=level.getBlockState(pos);
                if(!leaf.is(BlockTags.LEAVES) || !leaf.hasProperty(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)
                    || leaf.getValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)){continue;}
                var seed=compatibility.getSaplingForLeaf(leaf.getBlock());
                if(seed!=null && seed.is(net.minecraft.tags.ItemTags.SAPLINGS)){return new Canopy(leaf.getBlock(),seed.getItem());}
            }
        }
        if(log==net.minecraft.world.level.block.Blocks.SPRUCE_LOG){return new Canopy(net.minecraft.world.level.block.Blocks.SPRUCE_LEAVES,net.minecraft.world.item.Items.SPRUCE_SAPLING);}
        if(log==net.minecraft.world.level.block.Blocks.BIRCH_LOG){return new Canopy(net.minecraft.world.level.block.Blocks.BIRCH_LEAVES,net.minecraft.world.item.Items.BIRCH_SAPLING);}
        return log==net.minecraft.world.level.block.Blocks.OAK_LOG?new Canopy(net.minecraft.world.level.block.Blocks.OAK_LEAVES,net.minecraft.world.item.Items.OAK_SAPLING):null;
    }

    // A later paid cut can expose a leaf that the first cut could not reach.
    // Require both the typed continuation and the original, still-empty stump.
    private static void recoverRecordedSeed(IColony colony, ServerLevel level, TileEntityRack rack,
        AbstractEntityCitizen worker, BlockPos cut, Block log, java.util.List<SiteSelector.Footprint> zones) {
        var memory = rack.getPersistentData();
        var stumps = memory.getLongArray(STUMPS);
        if (stumps.length == 0 || stumps.length > 64 || !TickBudget.optional()
            || !GovernorSettings.delegated(colony,StrategicPolicy.Category.SPENDING)) { return; }
        var owner = HutPlacement.owner(colony,level);
        if (!colony.getPermissions().hasPermission(owner,Action.BREAK_BLOCKS)
            || !colony.getPermissions().hasPermission(owner,Action.PLACE_BLOCKS)) { return; }
        var species = memory.getCompound(STUMPS + "_species");
        for (int below = 1; below <= 3; below++) {
            var root = cut.below(below);
            if (!WorkstationWalk.entityActive(level,root) || !level.isEmptyBlock(root)) { return; }
            if (!species.contains(Long.toString(root.asLong())) || Arrays.stream(stumps).noneMatch(p -> p == root.asLong())) { continue; }
            var foliage = canopy(level,cut,log);
            if (foliage == null || !level.getBlockState(root.below()).is(BlockTags.DIRT)
                || !species.getString(Long.toString(root.asLong())).equals(BuiltInRegistries.ITEM.getKey(foliage.seed()).toString())
                || !level.mayInteract(owner,root) || !DistrictPlanning.claimedAnchor(colony,level,root)
                || zones.stream().anyMatch(z -> z.intersects(root.getX(),root.getZ(),root.getX(),root.getZ()))
                || colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(b -> b.isInBuilding(root))) { return; }
            collectTreeSeed(colony,level,worker,root,foliage.leaves(),foliage.seed(),zones);
            if (replant(colony,level,rack,worker,true) != null) {
                ColonyAutopilot.LOGGER.debug("Replanted a harvested site after a recorded cut at {}", cut);
            }
            return;
        }
    }

    private static void collectTreeSeed(IColony colony, ServerLevel level, AbstractEntityCitizen worker, BlockPos root,
        Block leaves, net.minecraft.world.item.Item seed, java.util.List<SiteSelector.Footprint> zones) {
        if(!WorkstationWalk.entityActive(level,worker.blockPosition())){return;}
        var inventory=worker.getCitizenData().getInventory();
        for(int i=0;i<inventory.getSlots();i++){if(inventory.getStackInSlot(i).is(seed)){return;}}
        var owner=HutPlacement.owner(colony,level);
        for(var pos:BlockPos.betweenClosed(root.offset(-2,1,-2),root.offset(2,4,2))){
            if(!WorkstationWalk.entityActive(level,pos)){continue;}
            var state=level.getBlockState(pos);
            if(!state.is(leaves) || state.getValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)
                || !HutRecipeProcurement.inReach(level,worker,pos) || !level.mayInteract(owner,pos)
                || !DistrictPlanning.claimedAnchor(colony,level,pos)
                || zones.stream().anyMatch(z->z.intersects(pos.getX(),pos.getZ(),pos.getX(),pos.getZ()))
                || colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(b->b.isInBuilding(pos))){continue;}
            if(NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level,pos,state,owner)).isCanceled() || level.getBlockState(pos)!=state
                || !WorkstationWalk.entityActive(level,worker.blockPosition()) || !WorkstationWalk.entityActive(level,pos)){continue;}
            var drops=Block.getDrops(state,level,pos,null,worker,ItemStack.EMPTY);
            if(!level.destroyBlock(pos,false,worker)){return;}
            for(var drop:drops){
                var excess=ItemHandlerHelper.insertItemStacked(inventory,drop.copy(),false);
                if(!excess.isEmpty()){Block.popResource(level,pos,excess);}
            }
            return;
        }
    }

    private static String recoverCanopySeed(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,
        AbstractEntityCitizen worker,java.util.List<SiteSelector.Footprint> zones,BlockPos arrival){
        if(!WorkstationWalk.entityActive(level,worker.blockPosition())){return null;}
        var memory=rack.getPersistentData();
        var stumps=memory.getLongArray(STUMPS);
        if(stumps.length==0 || !level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOBLOCKDROPS)){return null;}
        var owner=HutPlacement.owner(colony,level);
        if(!colony.getPermissions().hasPermission(owner,Action.BREAK_BLOCKS) || !colony.getPermissions().hasPermission(owner,Action.PLACE_BLOCKS)){return null;}
        long now=level.getGameTime();
        String key="colonyautopilot:founding_canopy";
        BlockPos root;
        if(arrival==null){
            long wait=memory.getLong(key+"_next")-now;
            if(wait>0 && wait<=160){return null;}
            int cursor=Math.floorMod(memory.getInt(key+"_cursor"),stumps.length);
            root=BlockPos.of(stumps[cursor]);
            memory.putInt(key+"_cursor",(cursor+1)%stumps.length);
            memory.putLong(key+"_next",now+160);
            rack.setChanged();
        }else{
            root=java.util.Arrays.stream(stumps).mapToObj(BlockPos::of).filter(p->arrival.getY()>p.getY() && arrival.getY()<=p.getY()+4
                && Math.abs(p.getX()-arrival.getX())<=4 && Math.abs(p.getZ()-arrival.getZ())<=4)
                .min(java.util.Comparator.comparingDouble(p->p.distSqr(arrival))).orElse(null);
        }
        if(root==null || !WorkstationWalk.entityActive(level,root) || !level.isEmptyBlock(root) || !level.getBlockState(root.below()).is(BlockTags.DIRT)){return null;}
        var range=arrival==null?BlockPos.betweenClosed(root.offset(-4,1,-4),root.offset(4,4,4)):java.util.List.of(arrival);
        for(var leaf:range){
            if(!WorkstationWalk.entityActive(level,leaf)){continue;}
            var state=level.getBlockState(leaf);
            if(!state.is(BlockTags.LEAVES) || state.getOptionalValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT).orElse(true)
                || !level.mayInteract(owner,leaf) || !DistrictPlanning.claimedAnchor(colony,level,leaf)
                || zones.stream().anyMatch(zone->zone.intersects(leaf.getX(),leaf.getZ(),leaf.getX(),leaf.getZ()))
                || colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(b->b.isInBuilding(leaf))){continue;}
            if(!HutRecipeProcurement.inReach(level,worker,leaf)){
                if(arrival==null && hasHarvestStand(level,leaf)){
                    FoundingFood.walkToSupply(level,worker,leaf,hall.getID(),Raw.TIMBER,ItemStack.EMPTY);
                    return "walking to the harvested canopy for a sapling";
                }
                continue;
            }
            if(NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level,leaf,state,owner)).isCanceled() || level.getBlockState(leaf)!=state
                || !WorkstationWalk.entityActive(level,worker.blockPosition()) || !WorkstationWalk.entityActive(level,leaf)){return null;}
            var drops=Block.getDrops(state,level,leaf,null,worker,ItemStack.EMPTY);
            if(!level.destroyBlock(leaf,false,worker)){return null;}
            worker.swing(InteractionHand.MAIN_HAND);
            for(var drop:drops){
                var rest=ItemHandlerHelper.insertItemStacked(worker.getCitizenData().getInventory(),drop.copy(),false);
                if(drop.is(net.minecraft.tags.ItemTags.SAPLINGS) && rest.getCount()<drop.getCount()){
                    worker.getPersistentData().putLong(REPLANTING,now+2400);
                }
                if(!rest.isEmpty()){Block.popResource(level,leaf,rest);}
            }
            return "collected natural leaf drops at a harvested tree site";
        }
        return null;
    }

    static String collectStoredSapling(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack hallRack,AbstractEntityCitizen worker){
        var owner=HutPlacement.owner(colony,level);
        if(!colony.getPermissions().hasPermission(owner,Action.OPEN_CONTAINER) || !colony.getPermissions().hasPermission(owner,Action.PLACE_BLOCKS)){return null;}
        var memory=hallRack.getPersistentData();
        var seeds=memory.getCompound(STUMPS+"_species");
        var needed=new java.util.HashSet<String>();
        for(long key:memory.getLongArray(STUMPS)){
            var at=BlockPos.of(key);
            if(level.isLoaded(at) && level.isEmptyBlock(at) && level.getBlockState(at.below()).is(BlockTags.DIRT)){
                needed.add(seeds.getString(Long.toString(key)));
            }
        }
        if(needed.isEmpty()){return null;}
        var bag=worker.getCitizenData().getInventory();
        for(int i=0;i<bag.getSlots();i++){
            var carried=bag.getStackInSlot(i);
            if(carried.is(net.minecraft.tags.ItemTags.SAPLINGS) && (needed.contains("")
                || needed.contains(BuiltInRegistries.ITEM.getKey(carried.getItem()).toString()))){return null;}
        }
        var zones=ProtectedZones.footprintsFor(colony);
        for(var building:colony.getServerBuildingManager().getBuildings().values()){
            if(building!=hall && !(building instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)){continue;}
            var pos=building.getID();
            if(!level.isLoaded(pos) || DashboardSiteSettings.protectedBuilding(colony,pos) || !DistrictPlanning.claimedAnchor(colony,level,pos)
                || !level.mayInteract(owner,pos) || zones.stream().anyMatch(zone->zone.intersects(pos.getX(),pos.getZ(),pos.getX(),pos.getZ()))
                || !(level.getBlockEntity(pos) instanceof TileEntityRack source)){continue;}
            var retained=new java.util.ArrayList<com.minecolonies.api.crafting.ItemStorage>();
            var inv=source.getInventory();
            for(int slot=0;slot<inv.getSlots();slot++){
                var stock=inv.getStackInSlot(slot);
                if(!stock.is(net.minecraft.tags.ItemTags.SAPLINGS) || !needed.contains("")
                    && !needed.contains(BuiltInRegistries.ITEM.getKey(stock.getItem()).toString())){continue;}
                if(building instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder builder
                    && (builder.getNeededResources().values().stream().anyMatch(line->ItemStack.isSameItemSameComponents(line.getItemStack(),stock))
                        || com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman.workerRequiresItem(builder,stock,retained)<=0)){continue;}
                var one=inv.extractItem(slot,1,true);
                if(one.isEmpty() || !ItemHandlerHelper.insertItemStacked(bag,one,true).isEmpty()){continue;}
                if(!FoundingFood.approachFoundingTask(level,worker,pos)){return "walking to collect a stored sapling for a harvested tree site";}
                var paid=inv.extractItem(slot,1,false);
                if(paid.isEmpty()){continue;}
                var left=ItemHandlerHelper.insertItemStacked(bag,paid,false);
                if(!left.isEmpty()){var rest=inv.insertItem(slot,left,false);if(!rest.isEmpty()){Block.popResource(level,pos,rest);}return null;}
                worker.getPersistentData().putLong(REPLANTING,level.getGameTime()+2400);
                source.setChanged();HutRecipeProcurement.stockChanged(colony);
                return "collected one stored sapling to replant a harvested tree site";
            }
        }
        return null;
    }

    private static String replant(IColony colony,ServerLevel level,TileEntityRack rack,AbstractEntityCitizen worker,boolean nearbyOnly){
        var inventory=worker.getCitizenData().getInventory();
        var slots=new java.util.LinkedHashMap<String,Integer>();
        for(int i=0;i<inventory.getSlots();i++){
            var seed=inventory.getStackInSlot(i);
            if(seed.is(net.minecraft.tags.ItemTags.SAPLINGS)){slots.putIfAbsent(BuiltInRegistries.ITEM.getKey(seed.getItem()).toString(),i);}
        }
        if(slots.isEmpty()){return null;}
        var owner=HutPlacement.owner(colony,level);
        if(owner.getAbilities().instabuild || !colony.getPermissions().hasPermission(owner,Action.PLACE_BLOCKS)){return null;}
        var zones=ProtectedZones.footprintsFor(colony);
        var memory=rack.getPersistentData();
        var stumps=memory.getLongArray(STUMPS);
        var species=memory.getCompound(STUMPS+"_species");
        var stump=java.util.Arrays.stream(stumps).mapToObj(BlockPos::of).filter(at->level.isLoaded(at) && level.isEmptyBlock(at)
            && (!species.contains(Long.toString(at.asLong())) || slots.containsKey(species.getString(Long.toString(at.asLong()))))
            && (!nearbyOnly || HutRecipeProcurement.inReach(level,worker,at.below()))
            && level.getBlockState(at.below()).is(BlockTags.DIRT) && level.mayInteract(owner,at)
            && DistrictPlanning.claimedAnchor(colony,level,at)
            && zones.stream().noneMatch(z->z.intersects(at.getX(),at.getZ(),at.getX(),at.getZ()))
            && colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(b->b.isInBuilding(at)))
            .min(java.util.Comparator.comparingDouble(at->at.distSqr(worker.blockPosition()))).orElse(null);
        if(stump==null){return null;}
        BlockPos next=stump;
        // A young fir cannot grow through the old, suspended trunk directly above it.
        if(level.getHeight(Heightmap.Types.MOTION_BLOCKING,stump.getX(),stump.getZ())>stump.getY()){
            var roads=ColonyGrounds.get(level).roads(colony.getID()).values().stream().flatMap(java.util.Collection::stream)
                .map(p->net.minecraft.world.level.ChunkPos.asLong(p.getX(),p.getZ())).collect(java.util.stream.Collectors.toSet());
            next=java.util.stream.StreamSupport.stream(BlockPos.betweenClosed(stump.offset(-5,0,-5),stump.offset(5,0,5)).spliterator(),false)
                .map(BlockPos::immutable).filter(at->level.isLoaded(at) && level.isEmptyBlock(at)
                    && level.getHeight(Heightmap.Types.MOTION_BLOCKING,at.getX(),at.getZ())<=at.getY()
                    && level.getBlockState(at.below()).is(BlockTags.DIRT) && level.mayInteract(owner,at)
                    && DistrictPlanning.claimedAnchor(colony,level,at) && (!nearbyOnly || HutRecipeProcurement.inReach(level,worker,at.below()))
                    && zones.stream().noneMatch(z->z.intersects(at.getX(),at.getZ(),at.getX(),at.getZ()))
                    && colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(b->b.isInBuilding(at))
                    && !roads.contains(net.minecraft.world.level.ChunkPos.asLong(at.getX(),at.getZ())))
                .min(java.util.Comparator.comparingDouble(at->at.distSqr(stump))).orElse(null);
            if(next==null){return null;}
        }
        if(!FoundingFood.approachFoundingTask(level,worker,next.below())){return "walking to replant a harvested tree site";}
        int slot=slots.getOrDefault(species.getString(Long.toString(stump.asLong())),slots.values().iterator().next());
        var hand=owner.getMainHandItem();
        try{
            owner.setItemInHand(InteractionHand.MAIN_HAND,inventory.getStackInSlot(slot).copy());
            var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atBottomCenterOf(next),
                net.minecraft.core.Direction.UP,next.below(),false);
            owner.gameMode.useItemOn(owner,level,owner.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
            inventory.setStackInSlot(slot,owner.getMainHandItem().copy());
            if(!level.getBlockState(next).is(BlockTags.SAPLINGS)){return null;}
            species.remove(Long.toString(stump.asLong()));
            memory.putLongArray(STUMPS,java.util.Arrays.stream(stumps).filter(p->p!=stump.asLong()).toArray());
            rack.setChanged();
            worker.swing(InteractionHand.MAIN_HAND);
            return "replanted a real sapling at a harvested tree site";
        }finally{owner.setItemInHand(InteractionHand.MAIN_HAND,hand);}
    }

    static boolean visibleLogFace(ServerLevel level,net.minecraft.world.phys.Vec3 eyes,BlockPos target){
        if(!level.isLoaded(target) || !level.getBlockState(target).is(BlockTags.LOGS)){return false;}
        // A suspended trunk exposes its lower face, half a block closer than its centre.
        var face=net.minecraft.world.phys.Vec3.atBottomCenterOf(target).add(0,.001,0);
        if(eyes.distanceToSqr(face)>13){return false;}
        var hit=level.clip(new net.minecraft.world.level.ClipContext(eyes,face,net.minecraft.world.level.ClipContext.Block.OUTLINE,
            net.minecraft.world.level.ClipContext.Fluid.NONE,net.minecraft.world.phys.shapes.CollisionContext.empty()));
        return hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK && hit.getBlockPos().equals(target);
    }

    private static boolean hasHarvestStand(ServerLevel level,BlockPos target){
        for(var feet:BlockPos.betweenClosed(target.offset(-3,-5,-3),target.offset(3,1,3))){
            if(WorkstationWalk.standable(level,feet) && (HutRecipeProcurement.visibleFromStand(level,feet,target)
                || visibleLogFace(level,net.minecraft.world.phys.Vec3.atBottomCenterOf(feet).add(0,1.5,0),target))){return true;}
        }
        return false;
    }

    static void releaseGatheringTrip(AbstractEntityCitizen worker){worker.getPersistentData().remove(TRIP);}

    static boolean continueGatheringTrip(ServerLevel level,AbstractEntityCitizen worker,BlockPos target){
        if(!level.isLoaded(target) || level.getBlockState(target).isAir()){return false;}
        var data=worker.getPersistentData();
        var trip=data.getCompound(TRIP);
        long now=level.getGameTime();
        double remaining=worker.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(target));
        if(!trip.contains("target") || trip.getLong("target")!=target.asLong()
            || now<trip.getLong("progress") || remaining+1<trip.getDouble("distance")){
            trip.putLong("target",target.asLong());
            trip.putDouble("distance",remaining);
            trip.putLong("progress",now);
            data.put(TRIP,trip);
            return true;
        }
        if(now-trip.getLong("progress")<600){return true;}
        deferGathering(level,worker,target,4800);
        return false;
    }

    static void deferGathering(ServerLevel level, AbstractEntityCitizen worker, BlockPos target, int ticks){
        if(target==null || !level.isLoaded(target) || level.getBlockState(target).isAir()){return;}
        var data=worker.getPersistentData();
        var detours=data.getCompound(DETOURS);
        if(detours.size()>=8){
            detours.getAllKeys().stream().min(java.util.Comparator.comparingLong(detours::getLong)).ifPresent(detours::remove);
        }
        String key=Long.toString(target.asLong());
        detours.putLong(key,Math.max(detours.getLong(key), level.getGameTime()+ticks));
        data.put(DETOURS,detours);
        var trip=data.getCompound(TRIP);
        if(trip.contains("target") && trip.getLong("target")==target.asLong()){data.remove(TRIP);}
    }

    static boolean approach(ServerLevel level,AbstractEntityCitizen worker,BlockPos target){
        return approach(level,worker,target,false);
    }

    static boolean approach(ServerLevel level,AbstractEntityCitizen worker,BlockPos target,boolean gathering){
        if(HutRecipeProcurement.inReach(level,worker,target) || gathering && visibleLogFace(level,worker.getEyePosition(),target)){
            if(!gathering){worker.getPersistentData().remove(APPROACH);}
            return true;
        }
        BlockPos stand=null;
        double best=Double.MAX_VALUE;
        var approach=worker.getPersistentData().getCompound(APPROACH);
        var now=level.getGameTime();
        var avoided=new java.util.HashSet<Long>();
        if(!gathering && approach.contains("target") && approach.getLong("target")==target.asLong()
            && approach.getLong("progress")<=now){
            for(long pos:approach.getLongArray("avoid")){avoided.add(pos);}
            if(now-approach.getLong("progress")>=200 && approach.contains("stand")){
                avoided.add(approach.getLong("stand"));
            }
        }else{approach=new net.minecraft.nbt.CompoundTag();}
        for(var at:BlockPos.betweenClosed(target.offset(-3,-5,-3),target.offset(3,1,3))){
            if(avoided.contains(at.asLong())){continue;}
            if(!level.isLoaded(at) || !WorkstationWalk.standable(level,at)){continue;}
            double score=at.distSqr(worker.blockPosition())+4*Math.abs(at.getY()-worker.getBlockY());
            if(score<best && (HutRecipeProcurement.visibleFromStand(level,at,target)
                || gathering && visibleLogFace(level,net.minecraft.world.phys.Vec3.atBottomCenterOf(at).add(0,1.5,0),target))){
                best=score;
                stand=at.immutable();
            }
        }
        if(stand!=null){
            if(!gathering){
                double remaining=worker.distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(stand));
                if(!approach.contains("stand") || approach.getLong("stand")!=stand.asLong() || remaining+1<approach.getDouble("distance")){
                    approach.putLong("target",target.asLong());
                    approach.putLong("stand",stand.asLong());
                    approach.putLong("progress",now);
                    approach.putDouble("distance",remaining);
                    approach.putLongArray("avoid",avoided.stream().mapToLong(Long::longValue).toArray());
                    worker.getPersistentData().put(APPROACH,approach);
                }
            }
            worker.getNavigation().moveTo(stand.getX()+0.5,stand.getY(),stand.getZ()+0.5,1);
        }else if(!gathering){worker.getPersistentData().remove(APPROACH);}
        return false;
    }

   private record Canopy(Block leaves, Item seed) {
   }

   enum Raw {
      TIMBER,
      STONE,
      SOIL,
      COAL,
      DIORITE,
      IRON,
      CANE,
      SAND,
      GRAVEL,
      FLINT,
      FLOWER,
      PROSPECT,
      SURFACE_SOIL;
   }
}
