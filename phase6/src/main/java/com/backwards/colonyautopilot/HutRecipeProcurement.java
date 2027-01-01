// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi;
import com.backwards.colonyautopilot.api.MilitaryApi;
import com.backwards.colonyautopilot.mixin.RackOwnerAccessor;
import com.google.common.collect.UnmodifiableIterator;
import com.google.common.reflect.TypeToken;
import com.ldtteam.domumornamentum.block.IMateriallyTexturedBlock;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizen;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.ISchematicProvider;
import com.minecolonies.api.colony.buildings.workerbuildings.ITownHall;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.colony.managers.interfaces.IStatisticsManager;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.permissions.IPermissions;
import com.minecolonies.api.colony.permissions.Rank;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup;
import com.minecolonies.api.colony.requestsystem.resolver.IRequestResolver;
import com.minecolonies.api.colony.requestsystem.resolver.player.IPlayerRequestResolver;
import com.minecolonies.api.colony.requestsystem.resolver.retrying.IRetryingRequestResolver;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.colony.workorders.IWorkOrder;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.equipment.registry.EquipmentTypeEntry;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.api.research.util.ResearchConstants;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.api.util.ItemStackUtils;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.AbstractSchematicProvider;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.utils.BuildingBuilderResource;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBlacksmith;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCowboy;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFlorist;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingGuardTower;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingRabbitHutch;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingShepherd;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery;
import com.minecolonies.core.colony.jobs.JobBuilder;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.colony.jobs.guard.JobHuscarl;
import com.minecolonies.core.colony.jobs.guard.JobKnight;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.entity.ai.workers.builder.EntityAIStructureBuilder;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.minecolonies.core.util.BuildingUtils;
import com.minecolonies.core.util.WorkerUtil;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.Map.Entry;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import com.backwards.colonyautopilot.api.AddonApi.Region;

final class HutRecipeProcurement {
   private static final int REVIEW_TICKS = 40;
   private static final int MAX_RACKS = 12;
   private static final int MAX_RACK_SLOTS = 128;
   private static final int MAX_RECIPE_TRIALS = 56;
   private static final int MAX_INTERMEDIATE_DEPTH = 4;
   private static final int MAX_STEPS = 12;
   private static final int KIT_APPROACH_TICKS = 400;
   private static final int MAX_KIT_APPROACHES = 64;
   private static final int MAX_KIT_STOCK_SLOTS = 4096;
   private static final String PREFIX = "Autopilot hut ingredients / ";
   private static final String PROSPECTING_DEMAND = "colonyautopilot:founding_iron_demand";
   private static final String SUPPLY_CURSOR = "colonyautopilot:supply_cursor";
   private static final String SUPPLY_REVISION = "colonyautopilot:supply_cursor_revision";
   private static final String PRE_ORDER_RAW = "colonyautopilot:pre_order_raw";
   private static final String PRE_ORDER_RAW_OWNER = "colonyautopilot:pre_order_raw_owner";
   private static final String PRE_ORDER_RAW_CITIZEN = "colonyautopilot:pre_order_raw_citizen";
   private static final String PRE_ORDER_SOIL_COLUMNS = "colonyautopilot:pre_order_soil_columns";
   private static final int MAX_PRE_ORDER_SOIL_COLUMNS = 1024;
   private static final TypeToken<StackList> STACK_LIST = TypeToken.of(StackList.class);
   private static final TypeToken<Stack> STACK = TypeToken.of(Stack.class);
   private static final Map<IColony, HutRecipeProcurement.Attempt> ATTEMPTS = new WeakHashMap<>();
   private static final Map<IColony, UUID> FOUNDERS = new WeakHashMap<>();
   private static final Map<AbstractEntityCitizen, HutRecipeProcurement.FieldWork> FIELD_WORKERS = new WeakHashMap<>();
   private static final Map<IColony, HutRecipeProcurement.RawReceiver> RAW_RECEIVERS = new WeakHashMap<>();
   private static final Map<IColony, HutRecipeProcurement.WorkshopHold> WORKSHOP_HOLDS = new WeakHashMap<>();
   private static final Map<IColony, Long> WORKSHOP_SURVEYS = new WeakHashMap<>();
   private static final List<HutRecipeProcurement.KitApproach> KIT_APPROACHES = new ArrayList<>();
   private static ColonyEconomy economy;
   static final String PARCEL = "colonyautopilot:first_builder_parcel";
   private static final String FOUNDING_TABLE = "colonyautopilot:founding_table";
   static final String NATIVE_DELIVERY_OWNERS = "colonyautopilot:founding_native_delivery_owners";

   static HutRecipeProcurement.WorkshopHold materialWorkshopDemand(IColony colony, long now) {
      HutRecipeProcurement.WorkshopHold demand = WORKSHOP_HOLDS.get(colony);
      if (demand != null && now >= demand.checked() && now - demand.checked() < 2400L) {
         return demand;
      }

      if (colony.getWorld() instanceof ServerLevel level && withoutWarehouse(colony)) {
         long next = WORKSHOP_SURVEYS.getOrDefault(colony, 0L);
         if (now < next && next - now <= 200L) {
            return null;
         }

         WORKSHOP_SURVEYS.put(colony, now + 200L);
         int checked = 0;

         for (IBuilding building : colony.getServerBuildingManager().getBuildings().values().stream().limit(32L).toList()) {
            if (!building.isDeconstructed() && level.isLoaded(building.getID()) && !DashboardSiteSettings.protectedBuilding(colony, building.getID())) {
               for (IToken<?> token : building.getOpenRequestsByRequestableType().getOrDefault(STACK, List.of()).stream().limit(16L).toList()) {
                  if (++checked > 128) {
                     return null;
                  }

                  IRequest<?> request = colony.getRequestManager().getRequestForToken(token);
                  if (request != null
                     && ColonyLogistics.isOpen(request.getState())
                     && request.getRequest() instanceof Stack wanted
                     && foundingMaterialHold(colony, level, wanted.getStack(), wanted.getCount()) != null) {
                     return WORKSHOP_HOLDS.get(colony);
                  }
               }
            }
         }

         return null;
      } else {
         return null;
      }
   }

   private static void clearMaterialHold(IColony colony, ItemStack sample) {
      HutRecipeProcurement.WorkshopHold prior = WORKSHOP_HOLDS.get(colony);
      if (prior != null && ItemStack.isSameItemSameComponents(prior.item(), sample)) {
         WORKSHOP_HOLDS.remove(colony);
      }
   }

   static String foundingMaterialHold(IColony colony, ServerLevel level, ItemStack sample, int needed) {
      if (economy != null && sample.getItem() instanceof BlockItem item && item.getBlock() instanceof IMateriallyTexturedBlock) {
         List<Block> alternatives = economy.foundingMaterialWorkshops(colony, level, sample);
         if (alternatives.isEmpty()) {
            return null;
         }

         int stock = 0;
         HashSet<BlockPos> counted = new HashSet<>();
         List<SiteSelector.Footprint> zones = ProtectedZones.footprintsFor(colony);

         for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            if (!building.isDeconstructed() && !DashboardSiteSettings.protectedBuilding(colony, building.getID())) {
               if (alternatives.contains(type(building)) && building.getBuildingLevel() > 0) {
                  clearMaterialHold(colony, sample);
                  return null;
               }

               Stream<BlockPos> containers = Stream.concat(Stream.of(building.getID()), building.getContainers().stream());

               for (BlockPos pos : containers.limit(12L).toList()) {
                  if (counted.add(pos)
                     && level.isLoaded(pos)
                     && allowed(colony, level, pos, null, zones)
                     && level.getBlockEntity(pos) instanceof TileEntityRack rack) {
                     for (int slot = 0; slot < rack.getInventory().getSlots(); slot++) {
                        ItemStack held = rack.getInventory().getStackInSlot(slot);
                        if (ItemStack.isSameItemSameComponents(held, sample)) {
                           stock += held.getCount();
                        }
                     }

                     if (stock >= needed) {
                        clearMaterialHold(colony, sample);
                        return null;
                     }
                  }
               }
            }
         }

         String reason = needed - stock + " more " + sample.getHoverName().getString() + " from a compatible workshop";
         WORKSHOP_HOLDS.put(colony, new HutRecipeProcurement.WorkshopHold(sample.copyWithCount(1), level.getGameTime(), reason, alternatives));
         return reason;
      } else {
         return null;
      }
   }

    private HutRecipeProcurement() {}

   static void useEconomy(ColonyEconomy planner) {
      economy = planner;
      clearKitApproaches();
   }

   static void clearKitApproaches() {
      KIT_APPROACHES.clear();
   }

   private static boolean expiredKitApproach(HutRecipeProcurement.KitApproach approach) {
      ServerLevel level = approach.level().get();
      return level == null || level.getGameTime() < approach.issued() || level.getGameTime() - approach.issued() > 400L;
   }

   private static void acceptedKitApproach(
      IColony colony,
      ServerLevel level,
      ItemStack wanted,
      AddonApi.Region region,
      HutRecipeProcurement.Station station,
      AbstractEntityCitizen actor,
      HutRecipeProcurement.Trial before,
      HutRecipeProcurement.Trial planned
   ) {
      GrowthDirector.KitGoal goal = GrowthDirector.kitGoal(colony, level, wanted, region);
      if (goal != null
         && before != null
         && planned != null
         && !planned.steps.isEmpty()
         && planned.steps.size() <= 12
         && before.slots.length <= 128
         && !planned.steps.stream().anyMatch(step -> step.bill() == null)) {
         ICitizenData person = actor.getCitizenData();
         HutRecipeProcurement.KitApproach approach = new HutRecipeProcurement.KitApproach(
            new WeakReference<>(colony),
            new WeakReference<>(level),
            new WeakReference<>(actor),
            new WeakReference<>(person),
            new WeakReference<>(person.getJob()),
            new WeakReference<>(person.getWorkBuilding()),
            person.getJob() == null && person.getWorkBuilding() == null,
            new WeakReference<>(station.owner()),
            new WeakReference<>(station.rack()),
            new WeakReference<>(before.policy),
            station.table(),
            station.stand(),
            goal,
            HutRecipeProcurement.Trial.copies(before.slots),
            List.copyOf(planned.steps),
            level.getGameTime()
         );
         if (currentKitApproach(approach)) {
            KIT_APPROACHES.removeIf(
               old -> expiredKitApproach(old)
                  || old.colony().get() == null
                  || old.actor().get() == null
                  || old.colony().get() == colony
                  || old.actor().get() == actor
            );
            if (KIT_APPROACHES.size() < 64) {
               KIT_APPROACHES.add(approach);
            }
         }
      }
   }

   private static boolean currentKitApproach(HutRecipeProcurement.KitApproach approach) {
      IColony colony = approach.colony().get();
      ServerLevel level = approach.level().get();
      AbstractEntityCitizen actor = approach.actor().get();
      ICitizenData person = approach.person().get();
      IBuilding owner = approach.owner().get();
      TileEntityRack rack = approach.rack().get();
      IItemHandlerModifiable inventory = approach.inventory().get();
      if (!expiredKitApproach(approach)
         && colony != null
         && level != null
         && actor != null
         && person != null
         && owner != null
         && rack != null
         && inventory != null
         && economy != null
         && level.getServer().isSameThread()
         && colony.getWorld() == level
         && actor.level() == level
         && IColonyManager.getInstance().getColonyByWorld(colony.getID(), level) == colony
         && person.getColony() == colony
         && actor.getCitizenData() == person
         && person.getEntity().orElse(null) == actor
         && colony.getCitizenManager().getCivilian(person.getId()) == person
         && person.getUUID().equals(actor.getUUID())
         && person.getJob() == approach.job().get()
         && person.getWorkBuilding() == approach.workplace().get()
         && (!approach.jobless() || person.getJob() == null && person.getWorkBuilding() == null)
         && (approach.jobless() || approach.job().get() != null && approach.workplace().get() != null)
         && actor.getCitizenJobHandler().getColonyJob() == person.getJob()
         && !actor.isRemoved()
         && !person.getCitizenDiseaseHandler().isSick()
         && Double.isFinite(person.getSaturation())
         && AutopilotConfig.hutProcurement(colony)
         && AutopilotConfig.productionPlanning(colony)
         && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
         && AutopilotConfig.live(colony, AutopilotConfig.EXPANSION_ENABLED)
         && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
         && GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)
         && GovernorSettings.delegated(colony, StrategicPolicy.Category.PLACEMENT)
         && !EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
         && !EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)
         && !onDelivery(actor)
         && !FoundingTimber.carrying(actor)
         && !CitizenWoodConversion.carrying(actor)
         && !CarpenterPrerequisite.carrying(actor)
         && workerUnavailableReason(colony, level, approach.goal().region(), null, person) == null
         && serves(actor, owner)
         && owner.getColony() == colony
         && !UpgradeDirector.tornDown(owner)
         && !(owner instanceof BuildingBuilder builder && builder.getManualMode())
         && level.isLoaded(owner.getID())
         && level.isLoaded(approach.stand())
         && WorkstationWalk.entityActive(level, actor.blockPosition())
         && WorkstationWalk.entityActive(level, approach.table())
         && WorkstationWalk.entityActive(level, rack.getBlockPos())
         && WorkstationWalk.entityActive(level, approach.stand())
         && HousingCommutes.standable(level, approach.stand())
         && rack.getInventory() == inventory
         && inventory.getSlots() == approach.expected().length
         && inventory.getSlots() <= 128) {
         ColonySettings.Key production = ColonySettings.key("production.enabled");
         if (ColonySettings.isOverridden(colony, production) && Boolean.FALSE.equals(ColonySettings.effective(colony, production))) {
            return false;
         }

         IPermissions permissions = colony.getPermissions();
         Rank rank = permissions.getRankOwner();
         IJob<?> job = person.getJob();
         if (permissions.hasPermission(rank, Action.OPEN_CONTAINER)
            && permissions.hasPermission(rank, Action.RIGHTCLICK_BLOCK)
            && ProviderMilitary.changeHold(
                  person, MilitaryApi.CitizenOperation.ECONOMIC_WORK, job == null ? null : job.getJobRegistryEntry().getKey(), owner.getID()
               )
               == null
            && GrowthDirector.currentKitGoal(colony, level, approach.goal())) {
            List<SiteSelector.Footprint> protectedPlots = ProtectedZones.footprintsFor(colony);
            if (allowed(colony, level, owner.getID(), approach.goal().region(), protectedPlots)
               && allowed(colony, level, approach.stand(), approach.goal().region(), protectedPlots)
               && (
                  rack.getBlockPos().equals(owner.getID())
                     ? owner.getTileEntity() == rack
                     : ((RackOwnerAccessor)rack).colonyautopilot$buildingPosition().equals(owner.getID())
               )
               && validStation(colony, level, new HutRecipeProcurement.Station(owner, rack, approach.table(), approach.stand()), approach.goal().region())) {
               for (int slot = 0; slot < inventory.getSlots(); slot++) {
                  if (!ItemStack.matches(approach.expected()[slot], inventory.getStackInSlot(slot))) {
                     return false;
                  }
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
   }

   static void finishKitApproaches(MinecraftServer server) {
      if (server.isSameThread()) {
         for (HutRecipeProcurement.KitApproach approach : List.copyOf(KIT_APPROACHES)) {
            ServerLevel level = approach.level().get();
            if (!expiredKitApproach(approach) && level != null && level.getServer() == server) {
               if (!TickBudget.optional()) {
                  return;
               }

               TickBudget.spend(2 + approach.expected().length / 16);

               try {
                  if (!currentKitApproach(approach)) {
                     KIT_APPROACHES.remove(approach);
                  } else {
                     AbstractEntityCitizen actor = approach.actor().get();
                     TileEntityRack rack = approach.rack().get();
                     if (inReach(level, actor, approach.table()) && inReach(level, actor, rack.getBlockPos())) {
                        KIT_APPROACHES.remove(approach);
                        IColony colony = approach.colony().get();
                        IItemHandlerModifiable inventory = approach.inventory().get();
                        if (!kitStillMissing(colony, level, approach.goal())) {
                           return;
                        }

                        Map<ItemStorage, Integer> budget = type(approach.owner().get()) == ModBlocks.blockHutWareHouse
                           ? economy.availableHutCraftStock(colony, approach.goal().region())
                           : null;
                        HutRecipeProcurement.Trial before = new HutRecipeProcurement.Trial(inventory, budget);
                        if (replayKitBills(level, before, approach.steps()) && currentKitApproach(approach)) {
                           HutRecipeProcurement.Step step = approach.steps().getFirst();
                           if (!before.commit(inventory, step)) {
                              return;
                           }

                           rack.setChanged();
                           WorkerUtil.faceBlock(approach.table(), actor);
                           actor.swing(InteractionHand.MAIN_HAND);
                           economy.hutSupplyChanged(colony);
                           if (approach.steps().size() > 1
                              && KIT_APPROACHES.size() < 64
                              && KIT_APPROACHES.stream().noneMatch(other -> other.colony().get() == colony || other.actor().get() == actor)) {
                              KIT_APPROACHES.add(
                                 new HutRecipeProcurement.KitApproach(
                                    approach.colony(),
                                    approach.level(),
                                    approach.actor(),
                                    approach.person(),
                                    approach.job(),
                                    approach.workplace(),
                                    approach.jobless(),
                                    approach.owner(),
                                    approach.rack(),
                                    approach.inventory(),
                                    approach.table(),
                                    approach.stand(),
                                    approach.goal(),
                                    HutRecipeProcurement.Trial.copies(step.after()),
                                    List.copyOf(approach.steps().subList(1, approach.steps().size())),
                                    approach.issued()
                                 )
                              );
                           }

                           return;
                        }

                        return;
                     }
                  }
               } catch (RuntimeException failure) {
                  KIT_APPROACHES.remove(approach);
                  ColonyAutopilot.LOGGER.warn("Paid hut-table arrival cancelled after its live validation failed", failure);
               }
            } else {
               KIT_APPROACHES.remove(approach);
            }
         }
      }
   }

   private static boolean kitStillMissing(IColony colony, ServerLevel level, GrowthDirector.KitGoal goal) {
      ItemStack wanted = new ItemStack(goal.state().getBlock());
      HashSet<BlockPos> counted = new HashSet<>();
      int inspected = 0;

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (HutPlacement.authorizedStorage(colony, level, building, goal.region())) {
            List<BlockPos> containers = HutPlacement.storagePoints(building).limit(129L).toList();
            if (containers.size() > 128) {
               return false;
            }

            for (BlockPos at : containers) {
               if (counted.add(at)) {
                  if (counted.size() > 128 || !level.isLoaded(at)) {
                     return false;
                  }

                  IItemHandler inventory = HutPlacement.inventory(colony, level, building, at, goal.region());
                  if (inventory != null) {
                     inspected += inventory.getSlots();
                     if (inspected > 4096) {
                        return false;
                     }

                     for (int slot = 0; slot < inventory.getSlots(); slot++) {
                        if (ItemStack.isSameItemSameComponents(wanted, inventory.getStackInSlot(slot))) {
                           return false;
                        }
                     }
                  }
               }
            }

            if (containers.isEmpty() && goal.region() == null) {
               IItemHandler inventory = building.getItemHandlerCap();
               if (inventory == null || (inspected += inventory.getSlots()) > 4096) {
                  return false;
               }

               for (int slot = 0; slot < inventory.getSlots(); slot++) {
                  if (ItemStack.isSameItemSameComponents(wanted, inventory.getStackInSlot(slot))) {
                     return false;
                  }
               }
            }
         }
      }

      TickBudget.spend(1 + inspected / 32);
      return true;
   }

   private static boolean replayKitBills(ServerLevel level, HutRecipeProcurement.Trial before, List<HutRecipeProcurement.Step> steps) {
      HutRecipeProcurement.Trial trial = new HutRecipeProcurement.Trial(before);

      for (HutRecipeProcurement.Step step : steps) {
         HutRecipeProcurement.NativeTableBill bill = step.bill();
         if (TickBudget.optional()
            && bill != null
            && bill.grid() >= 1
            && bill.grid() <= 3
            && bill.inputs().size() == bill.grid() * bill.grid()
            && bill.recipe().get() instanceof CraftingRecipe recipe
            && !recipe.isSpecial()
            && !level.getRecipeManager().byKey(bill.id()).map(holder -> holder.value() != recipe).orElse(true)) {
            TickBudget.spend(2);
            List<ItemStack> inputs = bill.inputs().stream().<ItemStack>map(ItemStack::copy).toList();
            CraftingInput input = CraftingInput.of(bill.grid(), bill.grid(), inputs);
            if (recipe.matches(input, level) && ItemStack.matches(recipe.assemble(input, level.registryAccess()), step.result())) {
               NonNullList<ItemStack> remainders = recipe.getRemainingItems(input);

               for (ItemStack item : inputs) {
                  if (!item.isEmpty() && !trial.take(item)) {
                     return false;
                  }
               }

               if (!trial.insert(step.result())) {
                  return false;
               }

               for (ItemStack remainder : remainders) {
                  if (!remainder.isEmpty() && !trial.insert(remainder)) {
                     return false;
                  }
               }

               if (trial.slots.length != step.after().length) {
                  return false;
               }

               for (int slot = 0; slot < trial.slots.length; slot++) {
                  if (!ItemStack.matches(trial.slots[slot], step.after()[slot])) {
                     return false;
                  }
               }
               continue;
            }

            return false;
         }

         return false;
      }

      return !steps.isEmpty();
   }

   static boolean ingredientRequestDescription(String description) {
      if (!description.startsWith("Autopilot hut ingredients / ")) {
         return false;
      }

      String item = description.substring("Autopilot hut ingredients / ".length());
      ResourceLocation id = ResourceLocation.tryParse(item);
      return id != null && id.toString().equals(item);
   }

   static boolean fieldNeedsLocalLeather(IColony colony, ServerLevel level, IBuilding hall, ItemStack kit) {
      if (economy != null && EmergencySupplies.count(hall, s -> s.is(Items.LEATHER)) <= 0 && !staffedSupplier(colony, level, BuildingCowboy.class)) {
         List<RegistryRecipes.Template> recipes = economy.hutTableRecipes(level, kit);
         return !recipes.isEmpty()
            && recipes.stream()
               .allMatch(recipe -> recipe.slots().stream().anyMatch(options -> !options.isEmpty() && options.stream().allMatch(item -> item.is(Items.LEATHER))));
      } else {
         return false;
      }
   }

    static boolean warehouseKitFree(final IColony colony, final ItemStack kit, final Region region)
    {
        return economy != null && economy.addonStock(colony, kit, region, null) > 0;
    }

    static void stockChanged(final IColony colony)
    {
        if (economy != null) { economy.hutSupplyChanged(colony); }
    }

    static boolean staffedSupplier(IColony colony,ServerLevel level,Class<? extends IBuilding> profession){
        return colony.getServerBuildingManager().getBuildings().values().stream().filter(profession::isInstance)
            .anyMatch(b->b.getBuildingLevel()>0 && !b.isDeconstructed() && level.isLoaded(b.getID())
                && b.getAllAssignedCitizen().stream().anyMatch(c->SpecialistReadiness.canGather(level,b,c)) && hasProduced(b));
    }

   private static boolean hasProduced(IBuilding building) {
      BuildingStatisticsModule module = (BuildingStatisticsModule)building.getModule(BuildingStatisticsModule.class);
      if (module == null) {
         return false;
      } else {
         IStatisticsManager stats = module.getBuildingStatisticsManager();
         if (building instanceof BuildingLumberjack) {
            return stats.getStatTotal("trees_cut") > 0;
         } else if (building instanceof BuildingMiner) {
            return stats.getStatTotal("blocks_mined") > 0;
         } else {
            return building instanceof BuildingSmeltery
               ? stats.getStatTotal("items_smelted_detail;minecraft:iron_ingot") > 0
               : craftedTools(stats) > 0;
         }
      }
   }

    // StatsUtil writes the displayed name on this MineColonies release.
    // Retain compatibility with earlier registry-key counters.
    private static int craftedTools(IStatisticsManager stats) {
        int total = 0;
        for (var item : List.of(Items.WOODEN_AXE, Items.WOODEN_PICKAXE, Items.WOODEN_SHOVEL, Items.WOODEN_HOE,
              Items.STONE_AXE, Items.STONE_PICKAXE, Items.STONE_SHOVEL, Items.STONE_HOE,
              Items.IRON_AXE, Items.IRON_PICKAXE, Items.IRON_SHOVEL, Items.IRON_HOE,
              Items.DIAMOND_AXE, Items.DIAMOND_PICKAXE, Items.DIAMOND_SHOVEL, Items.DIAMOND_HOE)) {
            String prefix = "items_crafted_detail;";
            long count = Math.max(stats.getStatTotal(prefix + new ItemStack(item).getHoverName().getString()),
                  stats.getStatTotal(prefix + BuiltInRegistries.ITEM.getKey(item)));
            total += (int) Math.clamp(count, 0L, 2L);
            if (total >= 2) { return 2; }
        }
        return total;
    }

    static boolean foundingSupplyNeeded(IColony colony,ServerLevel level){
        return !staffedSupplier(colony,level,com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack.class)
            || !staffedSupplier(colony,level,com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner.class);
    }

    static boolean withoutWarehouse(IColony colony){
        return colony.getServerBuildingManager().getBuildings().values().stream()
            .noneMatch(b->b.getBuildingLevel()>0 && !b.isDeconstructed() && type(b)==ModBlocks.blockHutWareHouse);
    }

   /** Count only finished, paid tools made at the shared founding table.
    * Personal worker requests and Builder requests draw on the same capacity. */
   private static void recordFoundingTool(TileEntityRack rack, ItemStack made) {
      if (ToolProgression.workingTool(made)) {
         CompoundTag history = rack.getPersistentData();
         final String key = "colonyautopilot:founding_tools_crafted";
         history.putInt(key, Math.min(2, history.getInt(key) + 1));
      }
   }

   static boolean needsPermanentToolmaker(IColony colony, ServerLevel level) {
      ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
      if (!(hall != null && level.isLoaded(hall.getID()) && level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack)) {
         return false;
      }

      int paid = rack.getPersistentData().getInt("colonyautopilot:founding_tools_crafted");
      if (paid < 2) {
         for (var hut : colony.getServerBuildingManager().getBuildings().values()) {
            if (!(hut instanceof BuildingSawmill) || !hut.isBuilt() || hut.isDeconstructed() || !level.isLoaded(hut.getID())) { continue; }
            var stats = hut.getModule(BuildingStatisticsModule.class);
            if (stats != null) { paid += craftedTools(stats.getBuildingStatisticsManager()); }
            if (paid >= 2) { break; }
         }
         if (paid < 2) { return false; }
      }

      boolean timber = false;
      boolean stone = false;

      for (IBuilding hut : colony.getServerBuildingManager().getBuildings().values()) {
         if (hut.getBuildingLevel() >= 1 && !hut.isDeconstructed() && level.isLoaded(hut.getID()) && !hut.getAllAssignedCitizen().isEmpty()) {
            if (hut instanceof BuildingLumberjack) {
               timber |= hasProduced(hut);
            }

            if (hut instanceof BuildingMiner) {
               stone |= hasProduced(hut);
            }

            if (timber && stone) {
               return true;
            }
         }
      }

      return false;
   }

    // Make at most one extra paid wood recipe per review while the carrier is at the table.
    // Never hold up a smaller load when a second batch cannot be funded from spare inputs.
    private static boolean extendFoundingBatch(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack source,
          AbstractEntityCitizen helper, List<ItemStack> needs, Trial trial, ItemStack need) {
        int held = trial.freeCount(need);
        if (held <= 0 || held >= Math.min(16, need.getCount()) || !TickBudget.optional()) { return false; }
        var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(need.getItem());
        if (!id.getNamespace().equals("minecraft") || ConstructionStock.logFor(id.getPath()) == null
              || id.getPath().endsWith("_log")) { return false; }
        Station table = station(colony, level, hall, source, null, ProtectedZones.footprintsFor(colony));
        if (table == null || !inReach(level, helper, table.table()) || !inReach(level, helper, hall.getID())) { return false; }
        Trial budget = new Trial(trial);
        for (var part : needs) {
            if (!ItemStack.isSameItemSameComponents(need, part)) {
                budget.reserved.merge(key(part), Math.min(part.getCount(), budget.freeCount(part)), Integer::sum);
            }
        }
        var planned = new Search(level).ensure(budget, need.copyWithCount(held + 1), new HashSet<>(), 0);
        if (planned == null || planned.steps.isEmpty() || planned.steps.size() > 4) { return false; }
        var next = planned.steps.getFirst();
        if (!next.result().is(ItemTags.PLANKS) && !next.result().is(Items.STICK)
              && !ItemStack.isSameItemSameComponents(need, next.result())) { return false; }
        if (!trial.commit(source.getInventory(), next)) { return false; }
        source.setChanged();
        helper.swing(InteractionHand.MAIN_HAND);
        stockChanged(colony);
        return true;
    }

    static boolean foundingToolsNeeded(IColony colony,ServerLevel level){
        return colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(b ->
            (b instanceof BuildingBuilder builder && builder.hasWorkOrder() && builder.getWorkOrder().getTargetLevel() == 1
                || b instanceof BuildingFarmer || b instanceof BuildingLumberjack || b instanceof BuildingMiner)
            && !b.getOpenRequestsByRequestableType().getOrDefault(TypeToken.of(Tool.class),List.of()).isEmpty())
            && !staffedSupplier(colony,level,com.minecolonies.core.colony.buildings.workerbuildings.BuildingBlacksmith.class);
    }

   static boolean onDelivery(AbstractEntityCitizen actor) {
      return actor.getPersistentData().contains("colonyautopilot:first_builder_parcel");
   }

   static boolean hasParcel(IColony colony) {
      return colony.getCitizenManager()
         .getCitizens()
         .stream()
         .limit(512L)
         .flatMap(c -> c.getEntity().stream())
         .anyMatch(c -> c.getPersistentData().contains("colonyautopilot:first_builder_parcel"));
   }

   static boolean hasPreOrderRawWork(IColony colony) {
      TileEntityRack rack = preOrderOwnerRack(colony);
      return rack != null && rack.getPersistentData().contains("colonyautopilot:pre_order_raw_owner")
         || colony.getCitizenManager()
            .getCitizens()
            .stream()
            .limit(512L)
            .flatMap(c -> c.getEntity().stream())
            .anyMatch(actor -> actor.getPersistentData().contains("colonyautopilot:pre_order_raw"));
   }

   private static TileEntityRack preOrderOwnerRack(IColony colony) {
      ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
      return hall != null
            && colony.getWorld() instanceof ServerLevel level
            && level.isLoaded(hall.getID())
            && level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack
         ? rack
         : null;
   }

   private static ConstructionPreflight.RawMaterialProject preOrderProject(AbstractEntityCitizen actor) {
      CompoundTag receipt = actor.getPersistentData().getCompound("colonyautopilot:pre_order_raw");
      ResourceLocation hut = ResourceLocation.tryParse(receipt.getString("hut"));
      return hut == null
         ? null
         : new ConstructionPreflight.RawMaterialProject(
            BlockPos.of(receipt.getLong("project")),
            receipt.getInt("level"),
            (Block)BuiltInRegistries.BLOCK.get(hut),
            receipt.getString("design"),
            receipt.contains("crew") ? BlockPos.of(receipt.getLong("crew")) : null,
            1
         );
   }

   private static BlockPos preOrderRack(AbstractEntityCitizen actor) {
      CompoundTag receipt = actor.getPersistentData().getCompound("colonyautopilot:pre_order_raw");
      return BlockPos.of(receipt.getLong(receipt.contains("rack") ? "rack" : "destination"));
   }

   private static boolean preOrderStorage(IColony colony, ServerLevel level, IBuilding building, BlockPos rack) {
      return building != null
         && (type(building) == ModBlocks.blockHutWareHouse || building instanceof BuildingBuilder)
         && building.getBuildingLevel() > 0
         && !UpgradeDirector.tornDown(building)
         && level.isLoaded(building.getID())
         && level.isLoaded(rack)
         && level.getBlockEntity(rack) instanceof TileEntityRack
         && (
            rack.equals(building.getID()) && building.getTileEntity() == level.getBlockEntity(rack)
               || HutPlacement.ownsStorage(building, rack)
                  && building.isInBuilding(rack)
                  && ((RackOwnerAccessor)level.getBlockEntity(rack)).colonyautopilot$buildingPosition().equals(building.getID())
         )
         && !DashboardSiteSettings.protectedBuilding(colony, building.getID())
         && allowed(colony, level, rack, null, ProtectedZones.footprintsFor(colony))
         && allowed(colony, level, building.getID(), null, ProtectedZones.footprintsFor(colony))
         && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
         && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK);
   }

   static IBuilding preOrderReceivingBuilding(IColony colony, ServerLevel level, AbstractEntityCitizen actor, BlockPos rack) {
      CompoundTag receipt = actor.getPersistentData().getCompound("colonyautopilot:pre_order_raw");
      IBuilding building = (IBuilding)colony.getServerBuildingManager().getBuilding(BlockPos.of(receipt.getLong("destination")));
      if (actor.getPersistentData().contains("colonyautopilot:pre_order_raw")
         && preOrderRack(actor).equals(rack)
         && preOrderStorage(colony, level, building, rack)) {
         String expected = receipt.contains("receiverType")
            ? receipt.getString("receiverType")
            : BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutWareHouse).toString();
         return BuiltInRegistries.BLOCK.getKey(type(building)).toString().equals(expected) ? building : null;
      } else {
         return null;
      }
   }

   private static boolean preOrderWorkerAvailable(AbstractEntityCitizen actor) {
      ICitizenData person = actor.getCitizenData();
      IBuilding workplace = person.getWorkBuilding();
      return person.getJob() == null && workplace == null || availableNativeBuilder(person, workplace);
   }

   private static boolean preOrderWorkerUnchanged(AbstractEntityCitizen actor) {
      if (!preOrderWorkerAvailable(actor)) {
         return false;
      }

      CompoundTag receipt = actor.getPersistentData().getCompound("colonyautopilot:pre_order_raw");
      IBuilding workplace = actor.getCitizenData().getWorkBuilding();
      return receipt.contains("workplace")
         ? workplace != null && workplace.getID().asLong() == receipt.getLong("workplace")
         : workplace == null && actor.getCitizenData().getJob() == null;
   }

   static boolean preOrderSoilCurrent(ServerLevel level, AbstractEntityCitizen actor, BlockPos destination) {
      ICitizenData person = actor.getCitizenData();
      IColony colony = person == null ? null : person.getColony();
      if (colony != null
         && economy != null
         && preOrderWorkerUnchanged(actor)
         && actor.getPersistentData().contains("colonyautopilot:pre_order_raw")
         && !FoundingTimber.carrying(actor)
         && !onDelivery(actor)
         && !actor.getPersistentData().getCompound("colonyautopilot:pre_order_raw").getBoolean("paid")
         && workerUnavailableReason(colony, level, null, actor, person) == null) {
         TileEntityRack owner = preOrderOwnerRack(colony);
         if (owner != null
            && owner.getPersistentData().hasUUID("colonyautopilot:pre_order_raw_owner")
            && owner.getPersistentData().getUUID("colonyautopilot:pre_order_raw_owner").equals(actor.getUUID())
            && !DashboardSiteSettings.protectedBuilding(colony, owner.getBlockPos())
            && allowed(colony, level, owner.getBlockPos(), null, ProtectedZones.footprintsFor(colony))) {
            IBuilding receiver = preOrderReceivingBuilding(colony, level, actor, destination);
            if (receiver != null
               && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.BREAK_BLOCKS)
               && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.MANAGE_HUTS)
               && deliveryRoom(((TileEntityRack)level.getBlockEntity(destination)).getInventory(), new ItemStack(Items.DIRT)) >= 1
               && deliveryRoom(person.getInventory(), new ItemStack(Items.DIRT)) >= 1) {
               ConstructionPreflight.RawMaterialProject project = economy.currentRawMaterialProject(colony, preOrderProject(actor));
               return project != null && !(receiver instanceof BuildingBuilder builder && (builder.hasWorkOrder() || !receiver.getID().equals(project.crew())));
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

   static boolean preOrderPaidReturn(AbstractEntityCitizen actor, BlockPos destination) {
      if (destination != null && actor.getPersistentData().contains("colonyautopilot:pre_order_raw")) {
         CompoundTag receipt = actor.getPersistentData().getCompound("colonyautopilot:pre_order_raw");
         return receipt.getBoolean("paid")
            && preOrderRack(actor).equals(destination)
            && actor.level() instanceof ServerLevel level
            && actor.getCitizenData() != null
            && preOrderReceivingBuilding(actor.getCitizenData().getColony(), level, actor, destination) != null
            && FoundingTimber.carrying(actor)
            && ItemStack.isSameItemSameComponents(FoundingTimber.cargo(actor), new ItemStack(Items.DIRT));
      } else {
         return false;
      }
   }

   static boolean preOrderCargoMatches(AbstractEntityCitizen actor, ItemStack stack) {
      return !actor.getPersistentData().contains("colonyautopilot:pre_order_raw") || ItemStack.isSameItemSameComponents(stack, new ItemStack(Items.DIRT));
   }

   static boolean preOrderSoilSourceAllowed(IColony colony, ServerLevel level, BlockPos at) {
      TileEntityRack rack = preOrderOwnerRack(colony);
      if (rack != null && economy != null && economy.rawMaterialSourceAllowed(colony, at)) {
         ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
         if (hall != null && !FoundingProspecting.paidStairSupports(hall, rack).contains(at)) {
            long[] columns = rack.getPersistentData().getLongArray("colonyautopilot:pre_order_soil_columns");
            long column = ChunkPos.asLong(at.getX(), at.getZ());
            return columns.length < 1024 && !Arrays.stream(columns).anyMatch(used -> used == column)
               ? colony.getServerBuildingManager()
                  .getBuildings()
                  .values()
                  .stream()
                  .noneMatch(building -> SiteSelector.boxOf(building).intersects(at.getX() - 1, at.getZ() - 1, at.getX() + 1, at.getZ() + 1))
               : false;
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   static void preOrderSoilCut(IColony colony, AbstractEntityCitizen actor, BlockPos at) {
      TileEntityRack rack = preOrderOwnerRack(colony);
      if (rack != null) {
         long[] previous = rack.getPersistentData().getLongArray("colonyautopilot:pre_order_soil_columns");
         long[] columns = Arrays.copyOf(previous, previous.length + 1);
         columns[previous.length] = ChunkPos.asLong(at.getX(), at.getZ());
         rack.getPersistentData().putLongArray("colonyautopilot:pre_order_soil_columns", columns);
         rack.setChanged();
         actor.getPersistentData().getCompound("colonyautopilot:pre_order_raw").putBoolean("paid", true);
      }
   }

   private static void releasePreOrderRaw(IColony colony, AbstractEntityCitizen actor) {
      actor.getPersistentData().remove("colonyautopilot:pre_order_raw");
      TileEntityRack rack = preOrderOwnerRack(colony);
      if (rack != null
         && rack.getPersistentData().hasUUID("colonyautopilot:pre_order_raw_owner")
         && rack.getPersistentData().getUUID("colonyautopilot:pre_order_raw_owner").equals(actor.getUUID())) {
         rack.getPersistentData().remove("colonyautopilot:pre_order_raw_owner");
         rack.setChanged();
         rack.getPersistentData().remove("colonyautopilot:pre_order_raw_citizen");
      }
   }

   private static final String STUDY_OUTPUT = "colonyautopilot:paid_study_anvil";
   private static final String STUDY_BENCH = "colonyautopilot:anvil_order_started";

   /** One synchronous review of a selected study. A real native Delivery
    * returns the result to the Warehouse before normal research procurement. */
   static String prepareResearchAnvil(IColony colony, ServerLevel level) {
      var item = new ItemStack(Items.ANVIL);
      if (!TickBudget.optional() || economy == null || !level.getServer().isSameThread()
            || !AutopilotConfig.hutProcurement(colony) || !AutopilotConfig.productionPlanning(colony)
            || !AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED) || !AdaptiveDevelopment.enabled(colony)
            || !AutopilotConfig.live(colony, AutopilotConfig.DISCOVER_RECIPES)
            || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
            || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
            || economy.preparedNativeWorkshopReady(colony, item) || economy.readyPolicyStock(colony, item) != 0
            || !ResearchSupplyRequests.hasWarehouseCourier(colony)) { return null; }

      var buildings = colony.getServerBuildingManager().getBuildings().values();
      if (buildings.size() > 512) { return null; }
      var warehouses = buildings.stream().filter(b -> type(b) == ModBlocks.blockHutWareHouse).toList();
      if (warehouses.size() != 1) { return null; }
      var benches = stations(colony, level, null).stream()
         .filter(station -> station.owner() instanceof BuildingBuilder builder && !builder.hasWorkOrder()
            && !builder.getManualMode() && preOrderStorage(colony, level, builder, station.rack().getBlockPos()))
         .toList();
      Station best = null;
      int score = -1;
      long now = level.getGameTime();
      // Native delivery selects a rack at the destination hut. Follow the
      // Builder's order, then rank all usable racks in that same workplace.
      var assigned = benches.stream().filter(bench -> bench.rack().getPersistentData().contains(STUDY_BENCH)
            && ResearchPolicy.deliveryWindow(bench.rack().getPersistentData().getLong(STUDY_BENCH), now))
            .map(Station::owner).findFirst().orElse(null);
      for (var bench : benches) {
         var rack = bench.rack();
         var trial = new Trial(rack.getInventory(), null);
         if (trial.count(item) > 0) {
            for (var station : benches) {
               if (station.owner() == bench.owner() && station.rack().getPersistentData().contains(STUDY_BENCH)) {
                  station.rack().getPersistentData().remove(STUDY_BENCH);
                  station.rack().setChanged();
               }
            }
            if (!rack.getPersistentData().getBoolean(STUDY_OUTPUT)
                  || !StockPolicyPickup.canRouteStudyCost(colony, bench.owner(), item)) { return "waiting for the existing anvil"; }
            int sent = StockPolicyPickup.collectDeposited(colony, warehouses.getFirst(), bench.owner().getID(), item, 1);
            if (sent > 0) { rack.getPersistentData().remove(STUDY_OUTPUT); rack.setChanged(); }
            return sent > 0 ? "requested native collection of the paid anvil" : "waiting for the paid anvil pickup";
         }
         if (rack.getPersistentData().contains(STUDY_OUTPUT)) { rack.getPersistentData().remove(STUDY_OUTPUT); rack.setChanged(); }
         if (assigned != null && assigned != bench.owner()) { continue; }
         if (!StockPolicyPickup.canRouteStudyCost(colony, bench.owner(), item)) { continue; }
         var available = workers(colony, level, null).stream()
            .anyMatch(worker -> preOrderWorkerAvailable(worker) && serves(worker, bench.owner()));
         int held = 9 * trial.count(new ItemStack(Items.IRON_BLOCK)) + trial.count(new ItemStack(Items.IRON_INGOT));
         if (available && held > score) { best = bench; score = held; }
      }
      if (best == null) { return null; }
      String result = procure(colony, level, item, null, null, new PreparedTableRun(colony, best));
      if (assigned == null && result != null && result.startsWith("requested ")) {
         best.rack().getPersistentData().putLong(STUDY_BENCH, now);
         best.rack().setChanged();
      }
      return result;
   }

   private static boolean currentPreparedTableStation(
      IColony colony, ServerLevel level, HutRecipeProcurement.Station station, HutRecipeProcurement.PreparedTableRun preparation, AbstractEntityCitizen worker
   ) {
      if (!(station.owner() instanceof BuildingBuilder builder) || builder.hasWorkOrder() || builder.getManualMode()
         || (preparation.study != null
            ? !station.equals(preparation.study) || !StockPolicyPickup.canRouteStudyCost(colony, builder, new ItemStack(Items.ANVIL))
            : economy.currentPreparedTable(colony, preparation.debt) == null || !builder.getID().equals(preparation.debt.project().crew()))
         || colony.getServerBuildingManager().getBuilding(station.owner().getID()) != station.owner()
         || !preOrderStorage(colony, level, station.owner(), station.rack().getBlockPos())
         || level.getBlockEntity(station.rack().getBlockPos()) != station.rack()
         || !level.isLoaded(station.table())
         || !level.getBlockState(station.table()).is(Blocks.CRAFTING_TABLE)
         || !station.owner().isInBuilding(station.table())
         || !allowed(colony, level, station.table(), null, ProtectedZones.footprintsFor(colony))) {
         return false;
      } else {
         return worker == null
            ? workers(colony, level, null).stream().anyMatch(candidate -> preOrderWorkerAvailable(candidate) && serves(candidate, station.owner()))
            : preOrderWorkerAvailable(worker)
               && serves(worker, station.owner())
               && workerUnavailableReason(colony, level, null, null, worker.getCitizenData()) == null;
      }
   }

   private static HutRecipeProcurement.RawProgress prepareFirstUniversityTable(IColony colony, ServerLevel level) {
      if (!TickBudget.optional()) {
         return null;
      }

      ColonyEconomy.PreparedTable debt = economy.firstUniversityTable(colony);
      if (debt == null) {
         return null;
      }

      HutRecipeProcurement.PreparedTableRun preparation = new HutRecipeProcurement.PreparedTableRun(colony, debt);
      String status = procure(colony, level, debt.wanted(), null, null, preparation);
      return new HutRecipeProcurement.RawProgress("workplace materials · " + status, preparation.acted);
   }

   private static int preparedStationCoverage(
      IColony colony, ServerLevel level, HutRecipeProcurement.Station station, HutRecipeProcurement.PreparedTableRun preparation, ItemStack wanted
   ) {
      HutRecipeProcurement.Trial actual = new HutRecipeProcurement.Trial(station.rack().getInventory(), null);
      int best = 0;

      for (RegistryRecipes.Template recipe : economy.hutTableRecipes(level, wanted)
         .stream()
         .filter(template -> preparation.mayCraft(colony, template))
         .limit(8L)
         .toList()) {
         if (!TickBudget.optional()) {
            break;
         }

         TickBudget.spend(1);

         for (List<ItemStack> variant : RegistryRecipes.variants(recipe, item -> true, actual::freeCount).stream().limit(4L).toList()) {
            HashMap<ItemStorage, Integer> bill = new HashMap<>();

            for (ItemStack input : variant) {
               if (!input.isEmpty()) {
                  bill.merge(key(input), input.getCount(), Integer::sum);
               }
            }

            int total = bill.values().stream().mapToInt(Integer::intValue).sum();
            int held = bill.entrySet()
               .stream()
               .mapToInt(input -> Math.min(input.getValue(), Math.max(0, actual.freeCount(input.getKey().getItemStack()))))
               .sum();
            if (total > 0) {
               best = Math.max(best, held * 1024 / total);
            }
         }
      }

      return best;
   }

   private static HutRecipeProcurement.RawProgress resumePreOrderRaw(IColony colony, ServerLevel level) {
      TileEntityRack owner = preOrderOwnerRack(colony);
      AbstractEntityCitizen actor = colony.getCitizenManager()
         .getCitizens()
         .stream()
         .limit(512L)
         .flatMap(c -> c.getEntity().stream())
         .filter(candidate -> candidate.getPersistentData().contains("colonyautopilot:pre_order_raw"))
         .findFirst()
         .orElse(null);
      if (actor == null) {
         if (owner != null
            && owner.getPersistentData().contains("colonyautopilot:pre_order_raw_citizen")
            && colony.getCitizenManager().getCivilian(owner.getPersistentData().getInt("colonyautopilot:pre_order_raw_citizen")) == null) {
            owner.getPersistentData().remove("colonyautopilot:pre_order_raw_owner");
            owner.getPersistentData().remove("colonyautopilot:pre_order_raw_citizen");
            owner.setChanged();
         }

         return owner != null && owner.getPersistentData().contains("colonyautopilot:pre_order_raw_owner")
            ? new HutRecipeProcurement.RawProgress("waiting for the existing pre-order material carrier to load", false)
            : null;
      } else {
         if (FoundingTimber.carrying(actor) && FoundingTimber.cargo(actor).isEmpty()) {
            FoundingTimber.releaseCargo(actor, Integer.MAX_VALUE);
            releasePreOrderRaw(colony, actor);
            return new HutRecipeProcurement.RawProgress(
               "pre-order material cargo is missing from inventory; released the empty receipt without crediting a delivery", false
            );
         }

         if (FoundingTimber.carrying(actor)) {
            BlockPos target = preOrderRack(actor);
            IBuilding destination = preOrderReceivingBuilding(colony, level, actor, target);
            if (destination != null
               && preOrderPaidReturn(actor, target)
               && workerUnavailableReason(colony, level, null, actor, actor.getCitizenData(), true) == null) {
               String result = FoundingTimber.gather(
                  colony, level, destination, (TileEntityRack)level.getBlockEntity(target), actor, FoundingTimber.Raw.SURFACE_SOIL
               );
               boolean delivered = !FoundingTimber.carrying(actor);
               if (delivered) {
                  releasePreOrderRaw(colony, actor);
               }

               return new HutRecipeProcurement.RawProgress(rawReceiverStatus(destination, target, result), delivered);
            } else {
               return new HutRecipeProcurement.RawProgress("waiting to finish the paid pre-order material return", false);
            }
         } else {
            CompoundTag receipt = actor.getPersistentData().getCompound("colonyautopilot:pre_order_raw");
            if (receipt.getBoolean("paid")) {
               releasePreOrderRaw(colony, actor);
               return new HutRecipeProcurement.RawProgress(
                  "pre-order material cargo is no longer in the carrier inventory; released the empty receipt without crediting a delivery", false
               );
            }

            if (!receipt.contains("rack")) {
               releasePreOrderRaw(colony, actor);
               return new HutRecipeProcurement.RawProgress("released an unpaid anchor-only attempt to review a reachable counted rack", false);
            }

            BlockPos target = preOrderRack(actor);
            IBuilding destination = preOrderReceivingBuilding(colony, level, actor, target);
            if (destination == null
               || economy.currentRawMaterialProject(colony, preOrderProject(actor)) == null
               || destination instanceof BuildingBuilder builder && builder.hasWorkOrder()
               || !preOrderWorkerUnchanged(actor)) {
               releasePreOrderRaw(colony, actor);
               return new HutRecipeProcurement.RawProgress("withdrew an unpaid pre-order material task after its project or worker changed", false);
            }

            if (!preOrderSoilCurrent(level, actor, target)) {
               return new HutRecipeProcurement.RawProgress("waiting for the authorized pre-order material worker and storage", false);
            }

            if (FoundingFood.hasHarvestErrand(actor, level.getGameTime())) {
               return new HutRecipeProcurement.RawProgress("pre-order material worker is walking to the reviewed surface source", false);
            }

            String result = FoundingTimber.gather(
               colony, level, destination, (TileEntityRack)level.getBlockEntity(target), actor, FoundingTimber.Raw.SURFACE_SOIL
            );
            return new HutRecipeProcurement.RawProgress(rawReceiverStatus(destination, target, result), FoundingTimber.carrying(actor));
         }
      }
   }

   private static String rawReceiverStatus(IBuilding building, BlockPos rack, String action) {
      return "pre-order soil to "
         + (building instanceof BuildingBuilder ? "Builder" : "Warehouse")
         + " rack at "
         + rack.toShortString()
         + " · "
         + action.replace("Town Hall", "receiving rack");
   }

   private static boolean rawReceiverUsable(
      IColony colony,
      ServerLevel level,
      AbstractEntityCitizen actor,
      ConstructionPreflight.RawMaterialProject project,
      HutRecipeProcurement.RawReceiver receiver
   ) {
      IBuilding owner = (IBuilding)colony.getServerBuildingManager().getBuilding(receiver.owner());
      return receiver.crew().equals(project.crew())
         && receiver.design().equals(project.design())
         && preOrderStorage(colony, level, owner, receiver.rack())
         && !(owner instanceof BuildingBuilder builder && (builder.hasWorkOrder() || !owner.getID().equals(project.crew())))
         && deliveryRoom(((TileEntityRack)level.getBlockEntity(receiver.rack())).getInventory(), new ItemStack(Items.DIRT)) >= 1
         && WorkstationWalk.activeDryFooting(level, actor)
         && FoundingQuarryAccess.fromActiveStand(colony, level, receiver.rack(), WorkstationWalk.standingCell(level, actor)) != null;
   }

   private static HutRecipeProcurement.RawReceiver rawReceiver(
      IColony colony, ServerLevel level, AbstractEntityCitizen actor, ConstructionPreflight.RawMaterialProject project
   ) {
      HutRecipeProcurement.RawReceiver cached = RAW_RECEIVERS.get(colony);
      if (cached != null && cached.expires() > level.getGameTime() && rawReceiverUsable(colony, level, actor, project, cached)) {
         return cached;
      }

      RAW_RECEIVERS.remove(colony);
      ArrayList<IBuilding> owners = new ArrayList<>(
         colony.getServerBuildingManager()
            .getBuildings()
            .values()
            .stream()
            .filter(building -> type(building) == ModBlocks.blockHutWareHouse)
            .sorted(Comparator.comparingDouble(building -> actor.blockPosition().distSqr(building.getID())))
            .limit(2L)
            .toList()
      );
      IBuilding crew = (IBuilding)colony.getServerBuildingManager().getBuilding(project.crew());
      if (crew instanceof BuildingBuilder) {
         owners.add(crew);
      }

      int warehousesChecked = 0;

      for (IBuilding owner : owners) {
         LinkedHashSet<BlockPos> positions = new LinkedHashSet<>();
         positions.add(owner.getID());
         positions.addAll(owner.getContainers().stream().limit(128L).toList());
         int limit = owner instanceof BuildingBuilder ? 4 : Math.max(0, 2 - warehousesChecked);

         for (BlockPos at : positions.stream().sorted(Comparator.comparingDouble(pos -> actor.blockPosition().distSqr(pos))).limit(limit).toList()) {
            if (!(owner instanceof BuildingBuilder)) {
               warehousesChecked++;
            }

            HutRecipeProcurement.RawReceiver candidate = new HutRecipeProcurement.RawReceiver(
               owner.getID(), at.immutable(), project.crew(), project.design(), level.getGameTime() + 2400L
            );
            if (rawReceiverUsable(colony, level, actor, project, candidate)) {
               RAW_RECEIVERS.put(colony, candidate);
               return candidate;
            }
         }
      }

      return null;
   }

   private static String preparePreOrderRaw(IColony colony, ServerLevel level, List<AbstractEntityCitizen> available) {
      if (hasPreOrderRawWork(colony)) {
         return null;
      }

      ConstructionPreflight.RawMaterialProject project = economy.rawMaterialProject(colony);
      TileEntityRack owner = preOrderOwnerRack(colony);
      if (project != null && owner != null) {
         AbstractEntityCitizen actor = available.stream()
            .filter(
               worker -> preOrderWorkerAvailable(worker)
                  && !FoundingTimber.carrying(worker)
                  && !onDelivery(worker)
                  && !FoundingFood.hasSupplyErrand(worker, level.getGameTime())
            )
            .min(
               Comparator.<AbstractEntityCitizen, Boolean>comparing(worker -> worker.getCitizenData().getJob() != null)
                  .thenComparingInt(worker -> worker.getCitizenData().getId())
            )
            .orElse(null);
         if (actor == null) {
            return "waiting for an available adult or idle Builder to collect the exact pre-order soil deficit";
         }

         HutRecipeProcurement.RawReceiver receiver = rawReceiver(colony, level, actor, project);
         if (receiver == null) {
            return "waiting for a reachable counted Warehouse or eligible Builder rack with room for paid soil";
         }

         IBuilding destination = (IBuilding)colony.getServerBuildingManager().getBuilding(receiver.owner());
         CompoundTag receipt = new CompoundTag();
         receipt.putLong("project", project.position().asLong());
         receipt.putString("hut", BuiltInRegistries.BLOCK.getKey(project.hut()).toString());
         receipt.putInt("level", project.level());
         receipt.putString("design", project.design());
         receipt.putLong("destination", destination.getID().asLong());
         receipt.putLong("rack", receiver.rack().asLong());
         receipt.putLong("crew", project.crew().asLong());
         receipt.putString("receiverType", BuiltInRegistries.BLOCK.getKey(type(destination)).toString());
         if (actor.getCitizenData().getWorkBuilding() != null) {
            receipt.putLong("workplace", actor.getCitizenData().getWorkBuilding().getID().asLong());
         }

         actor.getPersistentData().put("colonyautopilot:pre_order_raw", receipt);
         owner.getPersistentData().putUUID("colonyautopilot:pre_order_raw_owner", actor.getUUID());
         owner.getPersistentData().putInt("colonyautopilot:pre_order_raw_citizen", actor.getCitizenData().getId());
         owner.setChanged();
         if (!preOrderSoilCurrent(level, actor, receiver.rack())) {
            releasePreOrderRaw(colony, actor);
            return "waiting for permission to collect pre-order soil";
         } else {
            return rawReceiverStatus(
               destination,
               receiver.rack(),
               FoundingTimber.gather(colony, level, destination, (TileEntityRack)level.getBlockEntity(receiver.rack()), actor, FoundingTimber.Raw.SURFACE_SOIL)
            );
         }
      } else {
         return null;
      }
   }

   static void finishParcelArrival(ServerLevel level, AbstractEntityCitizen actor, BlockPos reached) {
      CompoundTag data = actor.getPersistentData();
      if (data.contains("colonyautopilot:first_builder_parcel")) {
         IColony colony = actor.getCitizenData().getColony();
         ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
         if (hall != null
            && (
               hall.getID().equals(reached)
                  || data.getCompound("colonyautopilot:first_builder_parcel").getLong("destination") == reached.asLong()
                  || (
                        data.getCompound("colonyautopilot:first_builder_parcel").contains("nativeReturn")
                           || data.getCompound("colonyautopilot:first_builder_parcel").contains("nativeCapacity")
                     )
                     && data.getCompound("colonyautopilot:first_builder_parcel").getLong("nativeSource") == reached.asLong()
                  || data.getCompound("colonyautopilot:first_builder_parcel").contains("nativeReceiverCapacity")
                     && data.getCompound("colonyautopilot:first_builder_parcel").getLong("capacityOrigin") == reached.asLong()
            )
            && !DashboardSiteSettings.protectedBuilding(colony, hall.getID())
            && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)) {
            resumeParcel(colony, level, actor, hall);
         }
      }
   }

   private static String resumeParcel(IColony colony, ServerLevel level, AbstractEntityCitizen helper, IBuilding hall) {
      String military = ProviderMilitary.changeHold(helper.getCitizenData(), MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, null);
      if (military != null) {
         return military;
      }

      CompoundTag data = helper.getPersistentData();
      CompoundTag parcel = data.getCompound("colonyautopilot:first_builder_parcel");
      if (!parcel.contains("blockingTool")
         || blockingToolHallPermitted(colony, level, hall)
            && !helper.getCitizenData().isPaused()
            && !WorkforceDirector.protectedEmployment(colony, helper.getCitizenData())
            && !CareerDirector.training(helper.getCitizenData())) {
         if (!parcel.contains("nativeCapacity") && !parcel.contains("nativeReceiverCapacity")) {
            if (parcel.contains("nativeReturn")) {
               return FoundingDeliveryRecovery.resume(colony, level, helper, parcel);
            }

            if (parcel.contains("overflowSeeds")) {
               return relieveSeedOverflow(colony, level, helper, null, parcel);
            }

            if (parcel.getBoolean("storageOnly")) {
               data.remove("colonyautopilot:first_builder_parcel");
               return "completed the Builder's surplus storage transfer";
            }

            BlockPos address = BlockPos.of(parcel.getLong("destination"));
            if (!level.isLoaded(address)) {
               return "waiting for the delivery destination to load";
            }

            if (parcel.contains("nativeDelivery") && !level.isLoaded(BlockPos.of(parcel.getLong("nativeSource")))) {
               return "waiting for the native delivery source to load";
            }

            IBuilding destination = (IBuilding)colony.getServerBuildingManager().getBuilding(address);
            boolean current = destination instanceof BuildingBuilder builder
               && builder.hasWorkOrder()
               && (!parcel.contains("order") || parcel.getInt("order") == builder.getWorkOrder().getID())
               && !DashboardSiteSettings.protectedBuilding(colony, address)
               && !DashboardSiteSettings.protectedBuilding(colony, builder.getWorkOrder().getLocation())
               && allowed(colony, level, address, null, ProtectedZones.footprintsFor(colony));
            boolean specialist = parcel.contains("worker");
            if (specialist) {
               ICitizenData worker = colony.getCitizenManager().getCivilian(parcel.getInt("worker"));
               ItemStack stack = ItemStack.parseOptional(level.registryAccess(), parcel.getCompound("stack"));
               current = worker != null
                  && worker.getJob() != null
                  && !worker.isPaused()
                  && !WorkforceDirector.protectedEmployment(colony, worker)
                  && destination != null
                  && worker.getWorkBuilding() == destination
                  && destination.getBuildingLevel() > 0
                  && !DashboardSiteSettings.protectedBuilding(colony, address)
                  && allowed(colony, level, address, null, ProtectedZones.footprintsFor(colony))
                  && (
                     parcel.contains("supplyRequest")
                        ? destination.getOpenRequestsByRequestableType()
                           .getOrDefault(TypeToken.of(Stack.class), List.of())
                           .stream()
                           .filter(token -> token.getIdentifier().toString().equals(parcel.getString("supplyRequest")))
                           .<IRequest>map(colony.getRequestManager()::getRequestForToken)
                           .anyMatch(
                              req -> req != null
                                 && ColonyLogistics.isOpen(req.getState())
                                 && req.getRequest() instanceof Stack wanted
                                 && wanted.matches(stack)
                                 && unassignedToCourier(colony, req.getId())
                           )
                        : destination.getOpenRequestsOfType(worker.getId(), TypeToken.of(Tool.class))
                           .stream()
                           .anyMatch(req -> ((Tool)req.getRequest()).matches(stack) && ToolIncidents.blocking(worker, (IRequest<?>)req))
                  );
            }

            ItemStack item = ItemStack.parseOptional(level.registryAccess(), parcel.getCompound("stack"));
            if (parcel.contains("blockingTool")) {
               current &= destination instanceof BuildingBuilder builder && blockingToolParcelCurrent(colony, level, hall, builder, helper, parcel, item);
            }

            IRequest<?> nativeDelivery = parcel.contains("nativeDelivery") ? nativeParcelRequest(colony, level, helper, parcel) : null;
            if (parcel.contains("nativeDelivery")) {
               current &= nativeDelivery != null && unassignedToCourier(colony, nativeDelivery.getId());
            }

            if (current
               && !specialist
               && item.isDamageableItem()
               && destination instanceof BuildingBuilder builder
               && builder.getNeededResources().values().stream().noneMatch(line -> ItemStack.isSameItemSameComponents(line.getItemStack(), item))) {
               current = builder.getAllAssignedCitizen()
                  .stream()
                  .anyMatch(
                     worker -> worker.getJob() != null
                        && builder.getOpenRequestsOfType(worker.getId(), TypeToken.of(Tool.class))
                           .stream()
                           .anyMatch(
                              req -> ((Tool)req.getRequest()).matches(item)
                                 && ToolIncidents.blocking(worker, (IRequest<?>)req)
                                 && !ToolIncidents.hasTool(worker, (Tool)req.getRequest())
                           )
                  );
            }

            if (!current
               || parcel.contains("nativeDelivery")
               || !(destination instanceof BuildingBuilder)
               || helper.getCitizenData().getWorkBuilding() != destination
               || specialist && parcel.getInt("worker") != helper.getCitizenData().getId()) {
               IBuilding target = current ? destination : hall;
               if (!current && nativeDelivery != null) {
                  target = (IBuilding)colony.getServerBuildingManager().getBuilding(BlockPos.of(parcel.getLong("nativeSource")));
                  if (target == null
                     || target.isDeconstructed()
                     || DashboardSiteSettings.protectedBuilding(colony, target.getID())
                     || !allowed(colony, level, target.getID(), null, ProtectedZones.footprintsFor(colony))) {
                     return "waiting for permitted return of the reserved native output";
                  }
               }

               BlockPos at = target.getID();
               if (level.getBlockEntity(at) instanceof TileEntityRack anchor) {
                  TileEntityRack var33 = anchor;
                  Object inventory = anchor.getInventory();
                  AbstractEntityCitizen recipient = null;
                  int requiredRoom = parcel.contains("nativeDelivery") ? item.getCount() : 1;
                  if (deliveryRoom((IItemHandler)inventory, item) < requiredRoom) {
                     String compacted = compactDeliveryRack(level, helper, anchor);
                     if (compacted != null) {
                        return compacted;
                     }

                     for (BlockPos rackPos : target.getContainers().stream().limit(128L).toList()) {
                        if (level.isLoaded(rackPos)
                           && level.getBlockEntity(rackPos) instanceof TileEntityRack rack
                           && allowed(colony, level, rackPos, null, ProtectedZones.footprintsFor(colony))
                           && deliveryRoom(rack.getInventory(), item) >= requiredRoom) {
                           at = rackPos;
                           var33 = rack;
                           inventory = rack.getInventory();
                           break;
                        }
                     }

                     if (current && deliveryRoom((IItemHandler)inventory, item) < requiredRoom) {
                        for (ICitizenData worker : target.getAllAssignedCitizen()) {
                           if (!worker.isPaused()
                              && worker.getJob() != null
                              && worker.getWorkBuilding() == target
                              && !WorkforceDirector.protectedEmployment(colony, worker)
                              && (!specialist || worker.getId() == parcel.getInt("worker"))
                              && (!parcel.contains("blockingTool") || worker.getId() == parcel.getInt("toolWorker"))) {
                              AbstractEntityCitizen entity = (AbstractEntityCitizen)worker.getEntity().orElse(null);
                              if (entity != null
                                 && entity != helper
                                 && entity.level() == level
                                 && entity.isAlive()
                                 && !entity.isSleeping()
                                 && allowed(colony, level, entity.blockPosition(), null, ProtectedZones.footprintsFor(colony))) {
                                 if (deliveryRoom(worker.getInventory(), item) >= requiredRoom) {
                                    boolean requested = target.getOpenRequestsOfType(worker.getId(), TypeToken.of(Tool.class))
                                       .stream()
                                       .anyMatch(req -> ((Tool)req.getRequest()).matches(item) && ToolIncidents.blocking(worker, (IRequest<?>)req));
                                    if (requested
                                       || target instanceof BuildingBuilder builder
                                          && builder.getNeededResources()
                                             .values()
                                             .stream()
                                             .anyMatch(
                                                line -> ItemStack.isSameItemSameComponents(line.getItemStack(), item)
                                                   && line.getAmount() > line.getAvailable() + line.getAmountInDelivery()
                                             )) {
                                       recipient = entity;
                                       at = entity.blockPosition();
                                       inventory = worker.getInventory();
                                       break;
                                    }
                                 } else {
                                    HutRecipeProcurement.Compaction compact = compaction(worker.getInventory());
                                    if (compact != null) {
                                       if (!(helper.distanceToSqr(entity) > 9.0) && helper.hasLineOfSight(entity)) {
                                          compact.apply(worker.getInventory());
                                          return "consolidated the recipient's matching carried supplies";
                                       }

                                       FoundingFood.walkToTask(level, helper, entity.blockPosition());
                                       return "walking to help the recipient consolidate carried supplies";
                                    }
                                 }
                              }
                           }
                        }
                     }

                     if (deliveryRoom((IItemHandler)inventory, item) < requiredRoom) {
                        if (parcel.contains("nativeDelivery")) {
                           return "waiting for room for the whole native delivery";
                        }

                        String relief = relieveSeedOverflow(colony, level, helper, anchor, parcel);
                        return relief != null ? relief : "waiting for room in the delivery rack or an available recipient";
                     }
                  }

                  if (recipient != null) {
                     if (helper.distanceToSqr(recipient) > 9.0 || !helper.hasLineOfSight(recipient)) {
                        FoundingFood.walkToTask(level, helper, at);
                        return "walking to hand supplies to the worker";
                     }
                  } else if (!FoundingFood.approachFoundingTask(level, helper, at)) {
                     if (level.getBlockEntity(hall.getID()) instanceof TileEntityRack source) {
                        String exit = FoundingTimber.tryQuarryExit(colony, level, hall, source, helper, at);
                        if (exit != null) {
                           return exit;
                        }
                     }

                     return current
                        ? (specialist ? "carrying a requested tool to the specialist" : "carrying supplies to the Builder")
                        : (nativeDelivery != null ? "returning reserved output to its native source" : "returning cancelled supplies to the Town Hall");
                  }

                  if (parcel.contains("nativeDelivery")) {
                     return insertNativeParcel(colony, level, helper, parcel, item, (IItemHandler)inventory, var33, at, current, nativeDelivery);
                  }

                  InventoryCitizen carrier = helper.getCitizenData().getInventory();

                  for (int i = 0; i < carrier.getSlots(); i++) {
                     ItemStack actual = carrier.extractItem(i, item.getCount(), true);
                     if (!actual.isEmpty() && ItemStack.isSameItemSameComponents(actual, item)) {
                        int fits = deliveryRoom((IItemHandler)inventory, actual);
                        if (fits <= 0) {
                           return "waiting for room in the delivery rack";
                        }

                        ItemStack paid = carrier.extractItem(i, fits, false);
                        ItemStack excess = ItemHandlerHelper.insertItemStacked((IItemHandler)inventory, paid, false);
                        if (!excess.isEmpty()) {
                           Block.popResource(level, at, excess);
                        }

                        item.shrink(paid.getCount());
                        if (item.isEmpty()) {
                           data.remove("colonyautopilot:first_builder_parcel");
                        } else {
                           parcel.put("stack", item.save(level.registryAccess()));
                        }

                        var33.setChanged();
                        stockChanged(colony);
                        return "delivered "
                           + ingredientName(paid)
                           + (current ? (specialist ? " to the specialist" : " to the Builder") : " back to the Town Hall");
                     }
                  }

                  data.remove("colonyautopilot:first_builder_parcel");
                  return "the founding delivery is no longer in the citizen inventory";
               } else {
                  return "waiting for the delivery rack";
               }
            } else {
               data.remove("colonyautopilot:first_builder_parcel");
               InventoryCitizen bag = helper.getCitizenData().getInventory();

               for (int slot = 0; slot < bag.getSlots(); slot++) {
                  if (ItemStack.isSameItemSameComponents(bag.getStackInSlot(slot), item)) {
                     return "the Builder carries their own paid supplies";
                  }
               }

               return "the Builder no longer carries the recorded parcel; reviewing native demand";
            }
         } else {
            return FoundingDeliveryRecovery.resumeCapacity(colony, level, helper, parcel);
         }
      } else {
         return "waiting for permitted return or delivery of the paid Builder tool";
      }
   }

   private static String insertNativeParcel(
      IColony colony,
      ServerLevel level,
      AbstractEntityCitizen helper,
      CompoundTag parcel,
      ItemStack item,
      IItemHandler receiving,
      TileEntityRack tile,
      BlockPos at,
      boolean current,
      IRequest<?> request
   ) {
      InventoryCitizen carrier = helper.getCitizenData().getInventory();
      int held = IntStream.range(0, carrier.getSlots())
         .<ItemStack>mapToObj(carrier::getStackInSlot)
         .filter(stack -> ItemStack.isSameItemSameComponents(stack, item))
         .mapToInt(ItemStack::getCount)
         .sum();
      if (held < item.getCount()) {
         return "waiting for the recorded native parcel to be whole";
      }

      if (deliveryRoom(receiving, item) < item.getCount()) {
         return "waiting for room for the whole native delivery";
      }

      int remaining = item.getCount();

      for (int slot = 0; slot < carrier.getSlots() && remaining > 0; slot++) {
         if (ItemStack.isSameItemSameComponents(carrier.getStackInSlot(slot), item)) {
            remaining -= carrier.extractItem(slot, remaining, false).getCount();
         }
      }

      ItemStack paid = item.copyWithCount(item.getCount() - remaining);
      if (remaining != 0) {
         ItemStack rejected = ItemHandlerHelper.insertItemStacked(carrier, paid, false);
         if (!rejected.isEmpty()) {
            Block.popResource(level, helper.blockPosition(), rejected);
         }

         return "waiting for an accepting native parcel inventory";
      } else {
         ItemStack excess = ItemHandlerHelper.insertItemStacked(receiving, paid.copy(), false);
         if (excess.isEmpty()) {
            if (current && request != null && request.getRequest() instanceof Delivery delivery && ItemStack.matches(delivery.getStack(), paid)) {
               colony.getRequestManager().updateRequestState(request.getId(), RequestState.RESOLVED);
               FoundingDeliveryRecovery.completed(level, parcel);
            }

            clearNativeDeliveryOwner(level, helper, parcel);
            helper.getPersistentData().remove("colonyautopilot:first_builder_parcel");
            tile.setChanged();
            stockChanged(colony);
            return "delivered "
               + ingredientName(paid)
               + (current ? " to the Builder" : (request != null ? " back to its native source" : " back to the Town Hall"));
         } else {
            int inserted = paid.getCount() - excess.getCount();
            int restored = excess.getCount();

            for (int slot = 0; slot < receiving.getSlots() && inserted > 0; slot++) {
               if (ItemStack.isSameItemSameComponents(receiving.getStackInSlot(slot), item)) {
                  int recovered = receiving.extractItem(slot, inserted, false).getCount();
                  inserted -= recovered;
                  restored += recovered;
               }
            }

            ItemStack rejected = ItemHandlerHelper.insertItemStacked(carrier, paid.copyWithCount(restored), false);
            if (!rejected.isEmpty()) {
               Block.popResource(level, helper.blockPosition(), rejected);
            }

            tile.setChanged();
            return "waiting for an accepting native destination";
         }
      }
   }

   static String relieveSeedOverflow(IColony colony, ServerLevel level, AbstractEntityCitizen helper, TileEntityRack source, CompoundTag parcel) {
      ItemStack material = parcel.contains("overflowItem")
         ? ItemStack.parseOptional(level.registryAccess(), parcel.getCompound("overflowItem"))
         : new ItemStack(Items.WHEAT_SEEDS);
      if (material.is(Items.WHEAT_SEEDS)
         || material.is(Items.DIRT)
         || material.is(Items.COBBLESTONE)
         || parcel.getBoolean("storageOnly") && material.getItem() instanceof BlockItem) {
         List<SiteSelector.Footprint> zones = ProtectedZones.footprintsFor(colony);
         if (!colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)) {
            return "surplus storage transfer waits for container permission";
         }

         boolean carrying = parcel.contains("overflowSeeds");
         int count = carrying ? Math.clamp(parcel.getInt("overflowSeeds"), 0, 64) : 64;
         if (!carrying) {
            if (source == null) {
               return null;
            }

            count = 0;
            ArrayList<ItemStack> candidates = new ArrayList<>();
            candidates.add(new ItemStack(Items.WHEAT_SEEDS));
            candidates.add(new ItemStack(Items.DIRT));
            candidates.add(new ItemStack(Items.COBBLESTONE));
            if (parcel.getBoolean("storageOnly") && colony.getServerBuildingManager().getBuilding(source.getBlockPos()) instanceof BuildingBuilder) {
               for (int slot = 0; slot < source.getInventory().getSlots(); slot++) {
                  ItemStack stack = source.getInventory().getStackInSlot(slot);
                  if (stack.getItem() instanceof BlockItem && candidates.stream().noneMatch(candidate -> ItemStack.isSameItemSameComponents(candidate, stack))) {
                     candidates.add(stack.copyWithCount(1));
                  }
               }
            }

            for (ItemStack sample : candidates) {
               int reserve = sample.is(Items.WHEAT_SEEDS) ? 128 : (!sample.is(Items.DIRT) && !sample.is(Items.COBBLESTONE) ? 0 : 64);
               if (colony.getServerBuildingManager().getBuilding(source.getBlockPos()) instanceof BuildingBuilder builder) {
                  for (BuildingBuilderResource line : builder.getNeededResources().values()) {
                     if (ItemStack.isSameItemSameComponents(sample, line.getItemStack())) {
                        reserve = Math.max(reserve, line.getAmount());
                     }
                  }
               }

               int stock = IntStream.range(0, source.getInventory().getSlots())
                  .<ItemStack>mapToObj(source.getInventory()::getStackInSlot)
                  .filter(s -> ItemStack.isSameItemSameComponents(s, sample))
                  .mapToInt(ItemStack::getCount)
                  .sum();
               if (stock > reserve) {
                  material = sample;
                  count = Math.min(64, stock - reserve);
                  break;
               }
            }

            if (count == 0) {
               return null;
            }

            count -= ItemHandlerHelper.insertItemStacked(helper.getCitizenData().getInventory(), material.copyWithCount(count), true).getCount();
            if (count <= 0) {
               return null;
            }
         }

         TileEntityRack target = surplusStorageTarget(colony, level, source, parcel, material, count);
         if (target == null) {
            return carrying ? "carried surplus supplies wait for permitted colony storage" : null;
         }

         if (!carrying) {
            if (!allowed(colony, level, source.getBlockPos(), null, zones)) {
               return null;
            }

            if (!FoundingFood.approachFoundingTask(level, helper, source.getBlockPos())) {
               return "walking to free surplus storage";
            }

            for (int slot = 0; slot < source.getInventory().getSlots(); slot++) {
               ItemStack offered = source.getInventory().extractItem(slot, count, true);
               if (ItemStack.isSameItemSameComponents(offered, material)) {
                  ItemStack paid = source.getInventory().extractItem(slot, offered.getCount(), false);
                  ItemStack rest = ItemHandlerHelper.insertItemStacked(helper.getCitizenData().getInventory(), paid, false);
                  if (!rest.isEmpty()) {
                     source.getInventory().insertItem(slot, rest, false);
                  }

                  int taken = paid.getCount() - rest.getCount();
                  if (taken <= 0) {
                     return null;
                  }

                  parcel.putInt("overflowSeeds", taken);
                  parcel.putLong("overflowOrigin", source.getBlockPos().asLong());
                  parcel.put("overflowItem", material.copyWithCount(1).save(level.registryAccess()));
                  source.setChanged();
                  stockChanged(colony);
                  return "collected surplus " + ingredientName(material) + " for existing colony storage";
               }
            }

            return null;
         } else {
            if (!FoundingFood.approachFoundingTask(level, helper, target.getBlockPos())) {
               return "carrying surplus supplies to existing colony storage";
            }

            InventoryCitizen bag = helper.getCitizenData().getInventory();
            int delivered = 0;

            for (int slot = 0; slot < bag.getSlots() && delivered < count; slot++) {
               if (ItemStack.isSameItemSameComponents(bag.getStackInSlot(slot), material)) {
                  ItemStack paid = bag.extractItem(slot, count - delivered, false);
                  ItemStack rest = ItemHandlerHelper.insertItemStacked(target.getInventory(), paid, false);
                  if (!rest.isEmpty()) {
                     bag.insertItem(slot, rest, false);
                  }

                  delivered += paid.getCount() - rest.getCount();
               }
            }

            parcel.remove("overflowSeeds");
            parcel.remove("overflowOrigin");
            parcel.remove("overflowItem");
            target.setChanged();
            stockChanged(colony);
            return "stored " + delivered + " surplus " + ingredientName(material) + "; resuming the original delivery";
         }
      } else {
         return "carried storage transfer has an unsupported saved item";
      }
   }

   private static TileEntityRack surplusStorageTarget(
      IColony colony, ServerLevel level, TileEntityRack source, CompoundTag parcel, ItemStack material, int count
   ) {
      List<SiteSelector.Footprint> zones = ProtectedZones.footprintsFor(colony);
      boolean carrying = parcel.contains("overflowSeeds");

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values().stream().limit(64L).toList()) {
         BlockPos pos = building.getID();
         if (building.getBuildingLevel() >= 1
            && !building.isDeconstructed()
            && level.isLoaded(pos)
            && (source == null || !pos.equals(source.getBlockPos()))
            && (!carrying || pos.asLong() != parcel.getLong("overflowOrigin"))
            && !DashboardSiteSettings.protectedBuilding(colony, pos)
            && allowed(colony, level, pos, null, zones)
            && level.getBlockEntity(pos) instanceof TileEntityRack rack) {
            int stocked = 0;

            for (int slot = 0; slot < rack.getInventory().getSlots(); slot++) {
               ItemStack stack = rack.getInventory().getStackInSlot(slot);
               if (ItemStack.isSameItemSameComponents(stack, material)) {
                  stocked += stack.getCount();
               }
            }

            long empty = IntStream.range(0, rack.getInventory().getSlots()).filter(i -> rack.getInventory().getStackInSlot(i).isEmpty()).count();
            int materialLimit = Math.max(2, rack.getInventory().getSlots() / 4) * material.getMaxStackSize();
            if (stocked + count <= materialLimit && empty >= 3L && deliveryRoom(rack.getInventory(), material.copyWithCount(count)) >= count) {
               return rack;
            }
         }
      }

      return null;
   }

   static String relieveBuilderStorage(IColony colony, ServerLevel level, BuildingBuilder builder, AbstractEntityCitizen helper) {
      if (!builder.getManualMode()
         && builder.hasWorkOrder()
         && !onDelivery(helper)
         && !builder.getAllAssignedCitizen()
            .stream()
            .noneMatch(
               c -> c.getJob() instanceof JobBuilder job
                  && job.getWorkerAI() != null
                  && ((EntityAIStructureBuilder)job.getWorkerAI()).getState() == AIWorkerState.INVENTORY_FULL
            )
         && level.getBlockEntity(builder.getID()) instanceof TileEntityRack rack
         && !IntStream.range(0, rack.getInventory().getSlots()).anyMatch(i -> rack.getInventory().getStackInSlot(i).isEmpty())) {
         if (helper.getCitizenData().getWorkBuilding() == builder) {
            String own = relieveOwnBuilderInventory(colony, level, builder, helper);
            if (own != null) {
               return own;
            }
         }

         String compact = compactDeliveryRack(level, helper, rack);
         if (compact != null) {
            return compact;
         }

         CompoundTag parcel = new CompoundTag();
         parcel.putBoolean("storageOnly", true);
         parcel.putLong("destination", builder.getID().asLong());
         String result = relieveSeedOverflow(colony, level, helper, rack, parcel);
         if (parcel.contains("overflowSeeds")) {
            helper.getPersistentData().put("colonyautopilot:first_builder_parcel", parcel);
         }

         return result;
      } else {
         return null;
      }
   }

   private static String relieveOwnBuilderInventory(IColony colony, ServerLevel level, BuildingBuilder builder, AbstractEntityCitizen worker) {
      InventoryCitizen bag = worker.getCitizenData().getInventory();
      if (bag.hasSpace()) {
         return null;
      }

      HutRecipeProcurement.Compaction compact = compaction(bag);
      if (compact != null) {
         compact.apply(bag);
         return "consolidated the Builder's matching carried supplies";
      }

      if (!colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)) {
         return null;
      }

      ArrayList<ItemStorage> retained = new ArrayList<>();

      for (int slot = 0; slot < bag.getSlots(); slot++) {
         ItemStack stack = bag.getStackInSlot(slot);
         int surplus = EntityAIWorkDeliveryman.workerRequiresItem(builder, stack, retained);
         if (!stack.isEmpty()
            && (stack.is(Items.WHEAT_SEEDS) || stack.getItem() instanceof BlockItem)
            && !builder.getNeededResources()
               .values()
               .stream()
               .anyMatch(line -> line.getAmount() > 0 && ItemStack.isSameItemSameComponents(line.getItemStack(), stack))) {
            int reserve = stack.is(Items.WHEAT_SEEDS) ? 128 : (!stack.is(Items.DIRT) && !stack.is(Items.COBBLESTONE) ? 0 : 64);
            int carried = IntStream.range(0, bag.getSlots())
               .<ItemStack>mapToObj(bag::getStackInSlot)
               .filter(item -> ItemStack.isSameItemSameComponents(item, stack))
               .mapToInt(ItemStack::getCount)
               .sum();
            int count = Math.min(64, Math.min(surplus, carried - reserve));
            if (count >= stack.getCount()) {
               count = stack.getCount();
               CompoundTag parcel = new CompoundTag();
               parcel.putBoolean("storageOnly", true);
               parcel.putLong("destination", builder.getID().asLong());
               parcel.putLong("overflowOrigin", builder.getID().asLong());
               parcel.putInt("overflowSeeds", count);
               parcel.put("overflowItem", stack.copyWithCount(1).save(level.registryAccess()));
               if (surplusStorageTarget(colony, level, null, parcel, stack, count) != null) {
                  worker.getPersistentData().put("colonyautopilot:first_builder_parcel", parcel);
                  return relieveSeedOverflow(colony, level, worker, null, parcel);
               }
            }
         }
      }

      return null;
   }

   static String compactDeliveryRack(ServerLevel level, AbstractEntityCitizen helper, TileEntityRack rack) {
      IItemHandlerModifiable inventory = rack.getInventory();
      HutRecipeProcurement.Compaction plan = compaction(inventory);
      if (plan == null) {
         return null;
      }

      if (!FoundingFood.approachFoundingTask(level, helper, rack.getBlockPos())) {
         return "walking to consolidate the full delivery rack";
      }

      plan.apply(inventory);
      rack.setChanged();
      return "consolidated matching stacks in the delivery rack";
   }

   private static HutRecipeProcurement.Compaction compaction(IItemHandler inventory) {
      int slots = Math.min(128, inventory.getSlots());

      for (int target = 0; target < slots; target++) {
         ItemStack existing = inventory.getStackInSlot(target);
         if (!existing.isEmpty() && existing.getCount() < Math.min(existing.getMaxStackSize(), inventory.getSlotLimit(target))) {
            for (int source = target + 1; source < slots; source++) {
               ItemStack offered = inventory.extractItem(source, 64, true);
               if (!offered.isEmpty() && ItemStack.isSameItemSameComponents(existing, offered)) {
                  int count = offered.getCount() - inventory.insertItem(target, offered, true).getCount();
                  if (count > 0) {
                     return new HutRecipeProcurement.Compaction(source, target, count);
                  }
               }
            }
         }
      }

      return null;
   }

    static int deliveryRoom(net.neoforged.neoforge.items.IItemHandler inventory,ItemStack stack){
        return stack.getCount()-net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(inventory,stack,true).getCount();
    }

   // A level-one kitchen can exhaust its coal before a specialist workshop
   // exists. Only consider a paid backup for a real, staffed kitchen that
   // accepts charcoal. Leave the native fuel list and menu untouched.
   static boolean kitchenFuelNeeded(IColony colony, ServerLevel level) {
      if (!AutopilotConfig.masterOn() || !AutopilotConfig.hutProcurement(colony)
            || !AutopilotConfig.productionPlanning(colony) || !AdaptiveDevelopment.enabled(colony)
            || !AutopilotConfig.live(colony, AutopilotConfig.FORECAST_TOOLS_AND_FUEL)
            || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
            || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
            || !ResearchSupplyRequests.hasWarehouseCourier(colony)) { return false; }
      var buildings = colony.getServerBuildingManager().getBuildings().values();
      if (buildings.size() > 128 || FiniteStockPolicy.reconcile(ColonyGrounds.get(level).stockPolicies(colony.getID()).values())
            .containsKey("minecraft:charcoal")) { return false; }
      var warehouses = buildings.stream().filter(b -> type(b) == ModBlocks.blockHutWareHouse).toList();
      if (warehouses.size() != 1 || !level.isLoaded(warehouses.getFirst().getID())
            || DashboardSiteSettings.protectedBuilding(colony, warehouses.getFirst().getID())
            || EmergencySupplies.count(warehouses.getFirst(), stack -> stack.is(Items.COAL) || stack.is(Items.CHARCOAL)) > 10) { return false; }
      for (var kitchen : buildings) {
         if (type(kitchen) != ModBlocks.blockHutCook || !kitchen.isBuilt() || kitchen.isDeconstructed()
               || kitchen.getAllAssignedCitizen().isEmpty() || !level.isLoaded(kitchen.getID())
               || DashboardSiteSettings.protectedBuilding(colony, kitchen.getID())) { continue; }
         var ovens = kitchen.getModule(BuildingModules.FURNACE);
         var fuels = kitchen.getModule(BuildingModules.ITEMLIST_FUEL);
         if (ovens == null || fuels == null || ovens.getFurnaces().size() > 16 || ovens.getFurnaces().isEmpty()
               || !ovens.isAllowedFuel(new ItemStack(Items.CHARCOAL))
               || fuels.getList().stream().noneMatch(item -> item.getItemStack().is(Items.CHARCOAL))) { continue; }
         int units = EmergencySupplies.count(kitchen, item -> item.is(Items.COAL) || item.is(Items.CHARCOAL));
         int charcoalTicks = new ItemStack(Items.CHARCOAL).getBurnTime(net.minecraft.world.item.crafting.RecipeType.SMELTING);
         if (charcoalTicks <= 0) { continue; }
         long ovenTicks = 0;
         boolean loaded = true;
         for (var at : ovens.getFurnaces()) {
            if (!level.isLoaded(at) || !(level.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.FurnaceBlockEntity oven)) {
               loaded = false;
               break;
            }
            var fuel = oven.getItem(1);
            if (!fuel.isEmpty()) {
               ovenTicks += (long)Math.max(0, fuel.getBurnTime(net.minecraft.world.item.crafting.RecipeType.SMELTING)) * fuel.getCount();
            }
         }
         if (loaded) {
            units += Math.clamp(ovenTicks / charcoalTicks, 0, 1_000_000);
            boolean adaptive = economy != null && GovernorSettings.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.ADAPT_RESERVES);
            int extra = adaptive ? economy.queuedKitchenFuel(colony, kitchen.getID()) : 0;
            if (units < SupplyOutlook.fuelTarget(colony.getCitizenManager().getCurrentCitizenCount(), extra, adaptive)) { return true; }
         }
      }
      return false;
   }

   // One expiring observation per loaded colony. No references to citizens,
   // jobs, inventories or order tokens are retained here.
   private static final Map<IColony, KitchenRecovery> KITCHENS = new java.util.WeakHashMap<>();

   static String kitchenStatus(IColony colony) {
      var state = KITCHENS.get(colony);
      return state != null && colony.getWorld() instanceof ServerLevel level && state.recent(level.getGameTime())
            ? state.report() : "";
   }

   private static String kitchenFuel(IColony colony, ServerLevel level, List<AbstractEntityCitizen> available) {
      if (!kitchenFuelNeeded(colony, level)) { KITCHENS.remove(colony); return null; }
      if (!TickBudget.optional()) { return null; }
      var product = new ItemStack(Items.CHARCOAL);
      if (economy.preparedNativeWorkshopReady(colony, product)) {
         KITCHENS.put(colony, KitchenRecovery.waiting(level.getGameTime(),
               "native charcoal workshop available · check its supply and Courier route"));
         return null;
      }
      var warehouse = colony.getServerBuildingManager().getBuildings().values().stream()
         .filter(b -> type(b) == ModBlocks.blockHutWareHouse).findFirst().orElseThrow();
      var benches = stations(colony, level, null).stream()
         .filter(bench -> bench.owner() instanceof BuildingBuilder hut && hut.isBuilt() && !hut.hasWorkOrder()
            && !hut.getManualMode() && hut.getPickUpPriority() > 0 && hut.isInBuilding(bench.table())
            && preOrderStorage(colony, level, hut, bench.rack().getBlockPos())
            && available.stream().anyMatch(w -> availableNativeBuilder(w.getCitizenData(), hut)
               && !w.getCitizenData().getCitizenDiseaseHandler().isSick())
            && validStation(colony, level, bench, null))
         .sorted(Comparator.comparing((Station b) -> !FoundingSmelting.installed(level,b.owner(),b.rack()))
            .thenComparing(b -> b.owner().getID(), Comparator.reverseOrder())).toList();
      if (benches.isEmpty()) {
         KITCHENS.put(colony, KitchenRecovery.waiting(level.getGameTime(),
               "awaiting an idle automatic Builder with an accessible bench, rack and enabled pickup"));
         return null;
      }
      var bench = benches.getFirst();
      var hut = bench.owner();
      var actor = available.stream().filter(w -> availableNativeBuilder(w.getCitizenData(), hut)
         && !w.getCitizenData().getCitizenDiseaseHandler().isSick()).findFirst().orElse(null);
      if (actor == null) { return null; }
      var rack = bench.rack();
      if (!validStation(colony,level,bench,null)) { return null; }
      var inv = rack.getInventory();
      int charcoal = 0, wood = 0, stone = 0, furnace = -1;
      for (int i=0; i<inv.getSlots(); i++) {
         var item = inv.getStackInSlot(i);
         if (!SupplyAcquisitions.plain(item)) { continue; }
         if (item.is(Items.CHARCOAL)) { charcoal += item.getCount(); }
         if (item.is(Items.FURNACE)) { furnace = i; }
         if (item.is(Items.COBBLESTONE)) { stone += item.getCount(); }
         // The furnace must be able to take a single compatible stack.
         if (item.is(ItemTags.LOGS) && FoundingSmelting.smeltsInto(level, item, Items.CHARCOAL)) {
            wood = Math.max(wood, item.getCount());
         }
      }
      var recovery = KitchenRecovery.observe(KITCHENS.get(colony), rack.getBlockPos().asLong(), level.getGameTime(), wood, charcoal);
      KITCHENS.put(colony, recovery);
      if (!FoundingSmelting.installed(level, hut, rack)) {
         if (furnace >= 0) {
            if (StockPolicyPickup.exportable(hut,new ItemStack(Items.FURNACE)) < 1) { return null; }
            return FoundingSmelting.install(colony, level, hut, rack, actor, furnace, Blocks.FURNACE, "colonyautopilot:founding_furnace");
         }
         if (stone >= 8) {
            if (StockPolicyPickup.exportable(hut,new ItemStack(Items.COBBLESTONE)) < 8) { return null; }
            var trial = new Trial(inv, null);
            var plan = new Search(level).ensure(trial, new ItemStack(Items.FURNACE), new HashSet<>(), 0);
            if (plan == null || plan.steps.size() != 1 || !plan.steps.getFirst().result().is(Items.FURNACE)) { return null; }
            if (!inReach(level, actor, bench.table()) || !inReach(level, actor, rack.getBlockPos())) {
               var stand = workingStand(level, actor, bench);
               if (stand == null) { return null; }
               FoundingFood.walkToStand(level, actor, stand);
               return "walking to the charcoal furnace workbench";
            }
            if (!trial.commit(inv, plan.steps.getFirst())) { return null; }
            rack.setChanged();
            stockChanged(colony);
            actor.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            return "crafted a paid charcoal furnace";
         }
         return requestKitchenInput(colony, hut, new ItemStack(Items.COBBLESTONE, 8-stone), new ItemStack(Items.FURNACE));
      }
      if (FoundingSmelting.hasBatch(level, hut, rack)) {
         return FoundingSmelting.kitchenBatch(colony,level,hut,rack,actor);
      }
      if (recovery.shipment() > 0) {
         int sent = StockPolicyPickup.collectDeposited(colony, warehouse, hut.getID(), product, recovery.shipment());
         if (sent > 0) { return "sent " + sent + " paid charcoal for native kitchen supply"; }
         // A pending pickup owns its cargo. A partial load should not
         // prevent a separately funded wood request.
         if (charcoal >= 8) { return "waiting for warehouse space or a charcoal pickup"; }
      }
      if (wood < 2) {
         var free = economy.availableHutCraftStock(colony, null);
         var logs = free.entrySet().stream().filter(e -> recovery.woodOrder(e.getValue()) > 0 && e.getKey().getItemStack().is(ItemTags.LOGS)
               && SupplyAcquisitions.plain(e.getKey().getItemStack())
               && FoundingSmelting.smeltsInto(level, e.getKey().getItemStack(), Items.CHARCOAL))
            .max(java.util.Map.Entry.comparingByValue());
         if (logs.isEmpty()) { return "waiting for unreserved smeltable logs"; }
         var entry = logs.get();
         return requestKitchenInput(colony, hut, entry.getKey().getItemStack().copyWithCount(recovery.woodOrder(entry.getValue())), product);
      }
      return FoundingSmelting.kitchenBatch(colony,level,hut,rack,actor);
   }

   static String supplyFirstBuilder(IColony colony, ServerLevel level) {
      if (economy == null) {
         return null;
      }

      HutRecipeProcurement.RawProgress preOrderReturn = resumePreOrderRaw(colony, level);
      if (preOrderReturn != null && preOrderReturn.transaction()) {
         return preOrderReturn.status();
      }

      if (AutopilotConfig.hutProcurement(colony)
         && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
         && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
         && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO) {
         Collection<IBuilding> buildings = colony.getServerBuildingManager().getBuildings().values();
         ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
         if (hall != null
            && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
            && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK)
            && !DashboardSiteSettings.protectedBuilding(colony, hall.getID())
            && level.isLoaded(hall.getID())
            && allowed(colony, level, hall.getID(), null, ProtectedZones.footprintsFor(colony))
            && level.getBlockEntity(hall.getID()) instanceof TileEntityRack source) {
            ArrayList<AbstractEntityCitizen> availableWorkers = new ArrayList<>(workers(colony, level, null));
            availableWorkers.removeIf(worker -> worker.getPersistentData().contains("colonyautopilot:pre_order_raw"));
            String dryCargoReturn = null;
            boolean dryCargoReviewed = false;
            String harvestedGrainReturn = null;
            boolean harvestedGrainReviewed = false;
            Optional delivering = availableWorkers.stream().filter(w -> w.getPersistentData().contains("colonyautopilot:first_builder_parcel")).findFirst();
            boolean forester = staffedSupplier(colony, level, BuildingLumberjack.class);
            boolean miner = staffedSupplier(colony, level, BuildingMiner.class);
            boolean localHauling = withoutWarehouse(colony);
            if (localHauling && FoundingTimber.escapeCanopy(colony, level)) {
               return "founder cleared natural leaves blocking the way to food";
            }
            if (!cooldownActive(source, "colonyautopilot:reserve_meal_review", level.getGameTime(), 240)
                  && FoundingFood.reserveMealDue(colony, level, hall)) {
               source.getPersistentData().putLong("colonyautopilot:reserve_meal_review", level.getGameTime() + 240L);
               String rescue = FoundingFood.serveReserve(colony, level, hall);
               if (rescue != null) { return rescue; }
            }
            boolean constructionFirst = false;
            if (localHauling
               && !cooldownActive(source, "colonyautopilot:next_forage", level.getGameTime(), 80)
               && !cooldownActive(source, "colonyautopilot:next_specialist_tools", level.getGameTime(), 80)) {
               CompoundTag state = source.getPersistentData();
               boolean suppliesFirst = !state.getBoolean("colonyautopilot:founding_supplies_turn");
               state.putBoolean("colonyautopilot:founding_supplies_turn", suppliesFirst);
               source.setChanged();
               if (suppliesFirst) {
                  state.putLong("colonyautopilot:next_specialist_tools", level.getGameTime() + 80L);
                  if (delivering.isPresent()) {
                     return resumeParcel(colony, level, (AbstractEntityCitizen)delivering.get(), hall);
                  }

                  dryCargoReturn = resumeDryFoundingCargo(colony, level, hall, source);
                  dryCargoReviewed = true;
                  Optional<AbstractEntityCitizen> cargo = availableWorkers.stream().filter(w -> FoundingTimber.carrying(w)).findFirst();
                  if (cargo.isPresent()) {
                     return finishFoundingCargo(colony, level, hall, source, cargo.get());
                  }

                  harvestedGrainReturn = FoundingGrain.resumeHarvested(colony, level, hall);
                  harvestedGrainReviewed = true;
                  String supply = foundingSpecialistTool(
                     colony, level, hall, source, availableWorkers.stream().filter(worker -> !FoundingProspecting.returnOwner(source, worker)).toList()
                  );
                  if (supply != null) {
                     return supply;
                  }

                  boolean liveBill = hasFoundingConstructionTurn(colony, level, hall, source, availableWorkers);
                  boolean urgentMeal = liveBill && FoundingFood.urgentMealDue(colony, level, hall);
                  boolean emergency = EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
                     || EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL);
                  constructionFirst = FoundingTurnFairness.constructionFirst(true, true, liveBill, urgentMeal, emergency);
               }
            }

            if (!constructionFirst
               && (!forester || !miner || localHauling && (hall.getBuildingLevel() == 0 || FoundingFood.earlyField(colony, level, hall)))
               && !cooldownActive(source, "colonyautopilot:next_forage", level.getGameTime(), 80)) {
               source.getPersistentData().putLong("colonyautopilot:next_forage", level.getGameTime() + 80L);
               String meal = FoundingFood.review(colony, level, hall);
               if (meal != null) {
                  return meal;
               }
            }

            if (delivering.isPresent()) {
               return resumeParcel(colony, level, (AbstractEntityCitizen)delivering.get(), hall);
            }

            if (!dryCargoReviewed) {
               dryCargoReturn = resumeDryFoundingCargo(colony, level, hall, source);
            }

            Optional<AbstractEntityCitizen> loaded = availableWorkers.stream().filter(w -> !serves(w, hall) && FoundingTimber.carrying(w)).findFirst();
            if (loaded.isPresent()) {
               return finishFoundingCargo(colony, level, hall, source, loaded.get());
            }

            if (!harvestedGrainReviewed) {
               harvestedGrainReturn = FoundingGrain.resumeHarvested(colony, level, hall);
            }

            String prospecting = resumeFoundingProspecting(colony, level, hall, source);
            String continuation = prospecting != null
               ? prospecting
               : (
                  dryCargoReturn != null
                     ? dryCargoReturn
                     : (harvestedGrainReturn != null ? harvestedGrainReturn : (preOrderReturn == null ? null : preOrderReturn.status()))
               );
            AbstractEntityCitizen continuedProspector = prospecting == null ? null : FoundingProspecting.leasedWorker(colony, level, hall, source);
            availableWorkers.removeIf(
               worker -> worker == continuedProspector
                  || FoundingProspecting.returnOwner(source, worker)
                  || FoundingFood.hasProspectingErrand(worker, level.getGameTime())
            );
            String rawPreparation = preparePreOrderRaw(colony, level, availableWorkers);
            if (rawPreparation != null && hasPreOrderRawWork(colony)) {
               return rawPreparation;
            }

            if (continuation == null) {
               continuation = rawPreparation;
            }

            if (localHauling && !cooldownActive(source, "colonyautopilot:next_paid_field", level.getGameTime(), 160)) {
               source.getPersistentData().putLong("colonyautopilot:next_paid_field", level.getGameTime() + 160L);
               Optional<AbstractEntityCitizen> farmer = availableWorkers.stream()
                  .filter(w -> w.getCitizenData().getWorkBuilding() instanceof BuildingFarmer && !FoundingTimber.carrying(w) && !onDelivery(w))
                  .findFirst();
               if (farmer.isPresent()) {
                  String field = FoundingFarmField.review(colony, level, hall, source, farmer.get());
                  if (field != null) {
                     return field;
                  }
               }
            }

            if (!cooldownActive(source, "colonyautopilot:next_specialist_tools", level.getGameTime(), 80)) {
               source.getPersistentData().putLong("colonyautopilot:next_specialist_tools", level.getGameTime() + 80L);
               String toolDelivery = foundingSpecialistTool(colony, level, hall, source, availableWorkers);
               if (toolDelivery != null) {
                  return toolDelivery;
               }
            }

            if (localHauling) {
               String preparation = prepareFoundingMaterialProject(colony, level, hall, source, availableWorkers);
               if (preparation != null) {
                  return preparation;
               }
            }

            if (!cooldownActive(source, "colonyautopilot:next_kiln", level.getGameTime(), 100)) {
               source.getPersistentData().putLong("colonyautopilot:next_kiln", level.getGameTime() + 100L);
               String heat = kitchenFuel(colony, level, availableWorkers);
               var state = KITCHENS.get(colony);
               if (state != null && state.seen() == level.getGameTime()) { KITCHENS.put(colony, state.describe(heat)); }
               if (heat != null) {
                  ColonyAutopilot.LOGGER.debug("Kitchen fuel: {}", heat);
                  if (!heat.startsWith("waiting")) { return heat; }
               }
            }

            HutRecipeProcurement.RawProgress tablePreparation = prepareFirstUniversityTable(colony, level);
            if (tablePreparation != null && tablePreparation.transaction()) {
               return tablePreparation.status();
            }

            if (continuation == null && tablePreparation != null) {
               continuation = tablePreparation.status();
            }

            boolean cutterOrder = localHauling
               && buildings.stream()
                  .filter(BuildingBuilder.class::isInstance)
                  .map(BuildingBuilder.class::cast)
                  .anyMatch(builder -> FoundingArchitectCraft.eligibleBuilderOrder(colony, level, builder));
            if (forester && miner && staffedSupplier(colony, level, BuildingBlacksmith.class) && !cutterOrder) {
               return continuation;
            }

            BuildingBuilder hut = firstFoundingSupplyBuilder(colony, level, localHauling);
            if (hut != null
               && !DashboardSiteSettings.protectedBuilding(colony, hut.getID())
               && allowed(colony, level, hut.getID(), null, ProtectedZones.footprintsFor(colony))
               && level.isLoaded(hut.getID())
               && level.getBlockEntity(hut.getID()) instanceof TileEntityRack) {
               String receipt = acknowledgeDeliveredBill(colony, hut);
               if (receipt != null) {
                  return receipt;
               }

               if (withoutWarehouse(colony)) {
                  AbstractEntityCitizen storageWorker = availableWorkers.stream()
                     .filter(
                        worker -> worker.getCitizenData().getWorkBuilding() == hut
                           && worker.getCitizenData().getSaturation() >= 10.0
                           && !onDelivery(worker)
                           && !FoundingTimber.carrying(worker)
                           && !FoundingFood.hasSupplyErrand(worker, level.getGameTime())
                           && worker.getCitizenData().getJob() instanceof JobBuilder job
                           && job.getWorkerAI() != null
                           && ((EntityAIStructureBuilder)job.getWorkerAI()).getState() == AIWorkerState.INVENTORY_FULL
                     )
                     .findFirst()
                     .orElse(null);
                  if (storageWorker != null) {
                     String storage = relieveBuilderStorage(colony, level, hut, storageWorker);
                     if (storage != null) {
                        return storage;
                     }
                  }
               }

               AbstractEntityCitizen helper = constructionCarrier(colony, level, hall, hut, availableWorkers);
               if (helper == null) {
                  if (continuation != null) {
                     return continuation;
                  }

                  String hold = founderHold(colony);
                  String forage = FoundingFood.lastAttempt(level, hall);
                  return forage.isEmpty() ? hold : hold + "; last forage: " + forage;
               } else {
                  InventoryCitizen carrier = helper.getCitizenData().getInventory();
                  CompoundTag data = helper.getPersistentData();
                  if (!FoundingTimber.carrying(helper)
                     && !FoundingFood.hasHerdErrand(helper, level.getGameTime())
                     && !FoundingFood.hasHarvestErrand(helper, level.getGameTime())
                     && !FoundingFood.hasSupplyErrand(helper, level.getGameTime())) {
                     String storage = relieveBuilderStorage(colony, level, hut, helper);
                     if (storage != null) {
                        return storage;
                     }
                  }

                  if (FoundingTimber.carrying(helper)) {
                     ItemStack cargo = FoundingTimber.cargo(helper);

                     for (BuildingBuilderResource line : hut.getNeededResources().values()) {
                        if (!cargo.isEmpty() && ItemStack.isSameItemSameComponents(cargo, line.getItemStack())) {
                           int held = EmergencySupplies.count(hut, s -> ItemStack.isSameItemSameComponents(s, cargo));
                           int missing = line.getAmount() - Math.max(held, line.getAvailable()) - line.getAmountInDelivery();
                           if (missing >= 1) {
                              FoundingTimber.Raw raw = cargo.is(Items.COAL)
                                 ? FoundingTimber.Raw.COAL
                                 : (
                                    cargo.is(Items.DIORITE)
                                       ? FoundingTimber.Raw.DIORITE
                                       : (
                                          cargo.is(Items.DIRT)
                                             ? FoundingTimber.Raw.SOIL
                                             : (cargo.is(Items.COBBLESTONE) ? FoundingTimber.Raw.STONE : FoundingTimber.Raw.TIMBER)
                                       )
                                 );
                              if (cargo.getCount() < Math.min(16, missing)) {
                                 String result = FoundingTimber.gather(colony, level, hall, source, helper, raw, cargo, true);
                                 if (result.startsWith("founding adult gathered")) {
                                    return result;
                                 }
                              }

                              CompoundTag parcel = new CompoundTag();
                              parcel.putLong("destination", hut.getID().asLong());
                              parcel.putInt("order", hut.getWorkOrder().getID());
                              parcel.put("stack", cargo.copyWithCount(Math.min(missing, cargo.getCount())).save(level.registryAccess()));
                              data.put("colonyautopilot:first_builder_parcel", parcel);
                              FoundingTimber.releaseCargo(helper, Math.min(missing, cargo.getCount()));
                              return "taking harvested " + cargo.getHoverName().getString() + " directly to the Builder";
                           }
                           break;
                        }
                     }

                     // A bill for boards or stairs may have no direct log line.
                     // Reuse the same one-cut, live-bill check as the supply turn.
                     if (cargo.is(ItemTags.LOGS) && continueTrunk(colony, level, hall, source, helper)) {
                        return "founding adult gathered another reachable log for the active Builder";
                     }
                     return FoundingTimber.review(colony, level, hall, source, helper);
                  } else {
                     String nativeOutput = FoundingDeliveryRecovery.review(colony, level, hall, hut, helper);
                     if (nativeOutput != null) {
                        return nativeOutput;
                     }

                     String blockingTool = supplyBlockingBuilderTool(colony, level, hall, source, hut, helper);
                     if (blockingTool != null) {
                        return blockingTool;
                     }

                     ArrayList<ItemStack> needs = new ArrayList<>();
                     ArrayList<ItemStack> rawToolNeeds = new ArrayList<>();
                     ArrayList<Tool> nativeTools = new ArrayList<>();
                     boolean essentialTools = withoutWarehouse(colony)
                        && hut.getWorkOrder().getWorkOrderType() == WorkOrderType.BUILD
                        && hut.getWorkOrder().getTargetLevel() == 1;
                     Iterator inv = hut.getOpenRequestsByRequestableType()
                        .getOrDefault(TypeToken.of(Tool.class), List.of())
                        .stream()
                        .limit(16L)
                        .toList()
                        .iterator();

                     while (true) {
                        Tool selectedTool;
                        while (true) {
                           if (!inv.hasNext()) {
                              if (!forester || !miner || localHauling) {
                                 for (BuildingBuilderResource line : hut.getNeededResources().values()) {
                                    ItemStack item = line.getItemStack();
                                    int local = EmergencySupplies.count(hut, s -> ItemStack.isSameItemSameComponents(s, item));
                                    int need = line.getAmount() - Math.max(local, line.getAvailable()) - line.getAmountInDelivery();
                                    if (need > 0) {
                                       needs.add(item.copyWithCount(Math.min(need, item.getMaxStackSize())));
                                    }
                                 }
                              }

                              IItemHandlerModifiable invx = source.getInventory();
                              Map<ItemStorage, Integer> operating = foundingOperatingReserve(colony, level, hall, source, hut, helper, needs);
                              rememberWoodProspectingDemand(colony, level, hall, source, hut, needs);
                              HashMap<ItemStorage, Integer> available = new HashMap<>();

                              for (int slot = 0; slot < invx.getSlots(); slot++) {
                                 ItemStack item = invx.getStackInSlot(slot);
                                 if (!item.isEmpty()) {
                                    available.merge(key(item), item.getCount(), Integer::sum);
                                 }
                              }

                              operating.forEach((item, count) -> available.computeIfPresent(item, (ignored, held) -> Math.max(0, held - count)));
                              HutRecipeProcurement.Trial trial = new HutRecipeProcurement.Trial(invx, available);
                              ArrayList<ItemStack> rawNeeds = new ArrayList<>(needs);
                              rawNeeds.addAll(rawToolNeeds);
                              ArrayList<ItemStack> rawToolInputs = new ArrayList<>();

                              for (ItemStack wanted : rawToolNeeds) {
                                 HutRecipeProcurement.Search search = new HutRecipeProcurement.Search(level);
                                 search.ensure(trial, wanted, new HashSet<>(), 0);
                                 search.missing.values().stream().filter(item -> !ToolProgression.workingTool(item)).forEach(rawToolInputs::add);
                              }

                              boolean needsCobble = rawNeeds.stream()
                                 .anyMatch(
                                    s -> s.is(Items.COBBLESTONE)
                                       || economy.hutTableRecipes(level, s)
                                          .stream()
                                          .limit(8L)
                                          .flatMap(recipe -> recipe.slots().stream())
                                          .anyMatch(choices -> choices.stream().anyMatch(choice -> choice.is(Items.COBBLESTONE)))
                                 );
                              boolean charcoalRecipe = needs.stream()
                                 .anyMatch(
                                    s -> economy.hutTableRecipes(level, s)
                                       .stream()
                                       .limit(16L)
                                       .anyMatch(
                                          recipe -> recipe.slots().stream().anyMatch(choices -> choices.stream().anyMatch(item -> item.is(Items.CHARCOAL)))
                                       )
                                 );
                              boolean needsCoal = charcoalRecipe
                                 && trial.count(new ItemStack(Items.COAL)) == 0
                                 && trial.count(new ItemStack(Items.CHARCOAL)) == 0;
                              boolean needsDiorite = needs.stream()
                                 .anyMatch(
                                    s -> s.is(Items.DIORITE)
                                       || s.is(Items.POLISHED_DIORITE)
                                          && economy.hutTableRecipes(level, s)
                                             .stream()
                                             .anyMatch(
                                                recipe -> recipe.slots()
                                                   .stream()
                                                   .anyMatch(choices -> choices.stream().anyMatch(choice -> choice.is(Items.DIORITE)))
                                             )
                                 );
                              boolean needsMiningTool = !miner && FoundingTimber.pickaxe(helper).isEmpty() && (needsCoal || needsCobble || needsDiorite);
                              boolean needsAxe = !forester
                                 && FoundingTimber.tool(helper, ItemTags.AXES).isEmpty()
                                 && needs.stream().anyMatch(s -> s.is(ItemTags.LOGS));
                              TagKey<Item> toolTag = needsMiningTool ? ItemTags.PICKAXES : ItemTags.AXES;
                              if (needsMiningTool || needsAxe) {
                                 for (int slot = 0; slot < invx.getSlots(); slot++) {
                                    ItemStack pick = invx.extractItem(slot, 1, true);
                                    if (pick.is(toolTag)
                                       && ToolProgression.allows(colony, pick)
                                       && ItemHandlerHelper.insertItemStacked(carrier, pick, true).isEmpty()
                                       && !needs.stream().anyMatch(need -> ItemStack.isSameItemSameComponents(need, pick))
                                       && !nativeTools.stream().anyMatch(tool -> tool.matches(pick))) {
                                       if (!FoundingFood.approachFoundingTask(level, helper, hall.getID())) {
                                          return "walking to collect " + ingredientName(pick);
                                       }

                                       ItemStack paid = invx.extractItem(slot, 1, false);
                                       ItemStack excess = ItemHandlerHelper.insertItemStacked(carrier, paid, false);
                                       if (!excess.isEmpty()) {
                                          Block.popResource(level, hall.getID(), excess);
                                       }

                                       source.setChanged();
                                       stockChanged(colony);
                                       return "collected " + ingredientName(pick) + " for founding supplies";
                                    }
                                 }
                              }

                              for (ItemStack need : needs) {
                                 for (int slot = 0; slot < invx.getSlots(); slot++) {
                                    ItemStack item = invx.extractItem(slot, Math.min(need.getCount(), available.getOrDefault(key(need), 0)), true);
                                    if (!item.isEmpty() && ItemStack.isSameItemSameComponents(need, item)) {
                                       if (!FoundingFood.approachFoundingTask(level, helper, hall.getID())) {
                                          return "walking to the funded construction supply";
                                       }

                                       if (ItemHandlerHelper.insertItemStacked(carrier, item, true).isEmpty()) {
                                          if (localHauling && essentialTools && helper.getCitizenData().getSaturation() >= 10
                                                && !FoundingFood.hasSupplyErrand(helper, level.getGameTime())
                                                && !staffedSupplier(colony, level, BuildingSawmill.class)
                                                && extendFoundingBatch(colony, level, hall, source, helper, needs, trial, need)) {
                                             return "preparing a larger paid load of " + ingredientName(need) + " for the Builder";
                                          }
                                          ItemStack paid = invx.extractItem(slot, item.getCount(), false);
                                          ItemStack excess = ItemHandlerHelper.insertItemStacked(carrier, paid, false);
                                          if (!excess.isEmpty()) {
                                             Block.popResource(level, hall.getID(), excess);
                                          }

                                          if (paid.getCount() > excess.getCount()) {
                                             CompoundTag parcel = new CompoundTag();
                                             parcel.putLong("destination", hut.getID().asLong());
                                             parcel.putInt("order", hut.getWorkOrder().getID());
                                             parcel.put("stack", paid.copyWithCount(paid.getCount() - excess.getCount()).save(level.registryAccess()));
                                             data.put("colonyautopilot:first_builder_parcel", parcel);
                                          }

                                          source.setChanged();
                                          stockChanged(colony);
                                          return "collected " + ingredientName(item) + " for the Builder";
                                       }
                                    }
                                 }
                              }

                              if (needs.isEmpty() && rawToolNeeds.isEmpty()) {
                                 return null;
                              }

                              HutRecipeProcurement.Step step = null;
                              if (needsMiningTool || needsAxe) {
                                 ItemStack tool = new ItemStack(needsMiningTool ? Items.WOODEN_PICKAXE : Items.WOODEN_AXE);
                                 if (nativeTools.stream().noneMatch(wanted -> wanted.matches(tool))) {
                                    HutRecipeProcurement.Trial plan = new HutRecipeProcurement.Search(level).ensure(trial, tool, new HashSet<>(), 0);
                                    if (plan != null && !plan.steps.isEmpty()) {
                                       step = plan.steps.getFirst();
                                    }
                                 }
                              }

                              LinkedHashMap<Item, ItemStack> unpaidInputs = new LinkedHashMap<>();
                              ArrayList<FoundingWool.Demand> woolDemands = new ArrayList<>();
                              int first = needs.isEmpty() ? 0 : Math.floorMod(source.getPersistentData().getInt("colonyautopilot:bill_cursor"), needs.size());

                              for (int offset = 0; offset < Math.min(8, needs.size()) && step == null; offset++) {
                                 ItemStack need = needs.get((first + offset) % needs.size());
                                 if (!need.is(Items.HAY_BLOCK) || FoundingFood.provision(colony, level, hall).mayMakeHay(
                                       trial.count(new ItemStack(Items.BREAD)), trial.count(new ItemStack(Items.WHEAT)))) {
                                    HutRecipeProcurement.Search search = new HutRecipeProcurement.Search(level);
                                    HutRecipeProcurement.Trial planned = search.ensure(trial, need.copyWithCount(1), new HashSet<>(), 0);
                                    if (planned != null && !planned.steps.isEmpty()) {
                                       step = planned.steps.getFirst();
                                    } else {
                                       for (ItemStack input : search.missing.values()) {
                                          unpaidInputs.merge(input.getItem(), input, (a, b) -> (ItemStack)(a.getCount() >= b.getCount() ? a : b));
                                          if (input.is(Items.WHITE_WOOL)) {
                                             woolDemands.add(new FoundingWool.Demand(need, trial.count(input) + input.getCount()));
                                          }
                                       }
                                    }

                                    if (step == null) {
                                       step = fundedHutIngredient(level, trial, need.copyWithCount(1));
                                    }
                                 }
                              }

                              if (!needs.isEmpty()) {
                                 source.getPersistentData().putInt("colonyautopilot:bill_cursor", (first + 1) % needs.size());
                              }

                              boolean intermediateTimber = needsTimber(unpaidInputs.values());
                              if (step == null && intermediateTimber) {
                                 step = handPlanks(level, trial);
                              }

                              LinkedHashSet<Item> wantedBoards = new LinkedHashSet<>();
                              if (step == null) {
                                 for (int offset = 0; offset < Math.min(8, needs.size()); offset++) {
                                    ItemStack need = needs.get((first + offset) % needs.size());
                                    if (need.is(ItemTags.PLANKS)) {
                                       wantedBoards.add(need.getItem());
                                    }

                                    for (RegistryRecipes.Template recipe : economy.hutTableRecipes(level, need).stream().limit(8L).toList()) {
                                       for (List<ItemStack> choices : recipe.slots()) {
                                          for (ItemStack choice : choices) {
                                             if (choice.is(ItemTags.PLANKS) && trial.count(choice) < 8) {
                                                wantedBoards.add(choice.getItem());
                                             }
                                          }
                                       }
                                    }
                                 }

                                 if (!wantedBoards.isEmpty()) {
                                    step = handPlanks(level, trial, planks -> wantedBoards.contains(planks.getItem()));
                                 }

                                 if (step == null
                                    && localHauling
                                    && !wantedBoards.isEmpty()
                                    && AutopilotConfig.get(colony, AutopilotConfig.CITIZEN_WOOD_CONVERSION)) {
                                    step = handPlanks(
                                       level,
                                       trial,
                                       planks -> trial.count(planks) == 0
                                          && wantedBoards.stream()
                                             .anyMatch(item -> CitizenWoodConversion.acceptsFoundingInput(level, planks, new ItemStack(item)))
                                    );
                                 }
                              }

                              if (localHauling && FoundingFood.hasSupplyErrand(helper, level.getGameTime())) {
                                 ArrayList<ItemStack> materials = new ArrayList<>(needs);
                                 materials.addAll(unpaidInputs.values());
                                 materials.addAll(rawToolInputs);
                                 String pickup = collectSpecialistOutput(
                                    colony, level, helper, materials, wantedBoards, needsCobble, needsCoal, needsDiorite, hut
                                 );
                                 if (pickup != null) {
                                    return pickup;
                                 }
                              }

                              if (step != null) {
                                 HutRecipeProcurement.Station station = station(colony, level, hall, source, null, ProtectedZones.footprintsFor(colony));
                                 if (station == null) {
                                    return establishFirstTable(colony, level);
                                 }

                                 if (!inReach(level, helper, station.table()) || !inReach(level, helper, hall.getID())) {
                                    BlockPos stand = workingStand(level, helper, station);
                                    if (stand == null) {
                                       return "waiting for a reachable founding worktable approach";
                                    }

                                    FoundingFood.walkToStand(level, helper, stand);
                                    return "walking to the founding worktable";
                                 }

                                 if (trial.commit(invx, step)) {
                                    ItemStack made = step.result();
                                    if (made.is(ItemTags.AXES) || made.is(ItemTags.PICKAXES) || made.is(ItemTags.SHOVELS) || made.is(ItemTags.HOES)) {
                                       CompoundTag history = source.getPersistentData();
                                       history.putInt(
                                          "colonyautopilot:founding_tools_crafted", Math.min(2, history.getInt("colonyautopilot:founding_tools_crafted") + 1)
                                       );
                                    }

                                    source.setChanged();
                                    helper.swing(InteractionHand.MAIN_HAND);
                                    stockChanged(colony);
                                    return "crafted " + ingredientName(made) + " for the Builder";
                                 }
                              }

                              if (localHauling && !staffedSupplier(colony, level, BuildingSawmill.class)) {
                                 String cut = CitizenWoodConversion.foundingBill(
                                    colony, level, hall, source, helper, cuttingBill(level, needs), prospecting != null
                                 );
                                 if (cut != null) {
                                    return cut;
                                 }
                              }

                              if (localHauling && FoundingArchitectCraft.eligibleBuilderOrder(colony, level, hut)) {
                                 ArrayList<ItemStack> cutterSupplies = new ArrayList<>(needs);
                                 cutterSupplies.addAll(foundingCutterInputs(level, source, needs));
                                 String pickup = collectSpecialistOutput(colony, level, helper, cutterSupplies, Set.of(), false, false, false, hut);
                                 if (pickup != null) {
                                    return pickup;
                                 }

                                 for (ItemStack wanted : needs.stream().limit(32L).toList()) {
                                    String cut = FoundingArchitectCraft.review(colony, level, hall, source, helper, hut, wanted, wanted.getCount());
                                    if (cut != null) {
                                       return cut;
                                    }
                                 }
                              }

                              String hold = "waiting for a legitimate source of "
                                 + ingredientName(needs.isEmpty() ? rawToolNeeds.getFirst() : needs.getFirst());
                              if (!unpaidInputs.isEmpty()) {
                                 hold = hold
                                    + "; recipe inputs: "
                                    + unpaidInputs.values().stream().limit(6L).map(HutRecipeProcurement::ingredientName).collect(Collectors.joining(", "));
                              }

                              LinkedHashSet<FoundingTimber.Raw> options = new LinkedHashSet<>();
                              boolean needsTool = needsMiningTool
                                 || needsAxe
                                 || rawNeeds.stream()
                                    .anyMatch(s -> s.is(ItemTags.HOES) || s.is(ItemTags.SHOVELS) || s.is(ItemTags.PICKAXES) || s.is(ItemTags.AXES));
                              if (needsTool) {
                                 options.add(FoundingTimber.Raw.TIMBER);
                              }

                              if (intermediateTimber) {
                                 options.add(FoundingTimber.Raw.TIMBER);
                              }

                              if (unpaidInputs.containsKey(Items.FLINT)) {
                                 options.add(FoundingTimber.Raw.FLINT);
                              }

                              if (needsCoal && !needsMiningTool) {
                                 options.add(FoundingTimber.Raw.COAL);
                              }

                              needsDiorite |= unpaidInputs.containsKey(Items.DIORITE);
                              needsCobble |= unpaidInputs.containsKey(Items.COBBLESTONE);
                              if (needsDiorite && !FoundingTimber.pickaxe(helper).isEmpty()) {
                                 options.add(FoundingTimber.Raw.DIORITE);
                              }

                              if (needsCobble && !needsMiningTool) {
                                 options.add(FoundingTimber.Raw.STONE);
                              }

                              ArrayList<ItemStack> rawRequirements = new ArrayList<>(rawNeeds);
                              rawRequirements.addAll(unpaidInputs.values());
                              rawRequirements.addAll(rawToolInputs);

                              for (ItemStack item : rawRequirements) {
                                 if (item.is(ItemTags.HOES) || item.is(ItemTags.SHOVELS) || item.is(ItemTags.PICKAXES) || item.is(ItemTags.AXES)) {
                                    options.add(FoundingTimber.Raw.TIMBER);
                                 }

                                 if (item.is(Items.COBBLESTONE) && !FoundingTimber.pickaxe(helper).isEmpty()) {
                                    options.add(FoundingTimber.Raw.STONE);
                                 }

                                 if (item.is(Items.DIRT)) {
                                    options.add(FoundingTimber.Raw.SOIL);
                                 }

                                 if (item.is(Items.SAND)) {
                                    options.add(FoundingTimber.Raw.SAND);
                                 }

                                 if (item.is(Items.GRAVEL)) {
                                    options.add(FoundingTimber.Raw.GRAVEL);
                                 }

                                 if (!wantedBoards.isEmpty() || CitizenWoodConversion.wood(item)) {
                                    options.add(FoundingTimber.Raw.TIMBER);
                                 }
                              }

                              if (foundingSmelterNeeded(colony, level) && trial.count(new ItemStack(Items.IRON_INGOT)) == 0) {
                                 int nuggets = trial.count(new ItemStack(Items.IRON_NUGGET));
                                 long ironBills = needs.stream()
                                    .filter(
                                       item -> item.is(Items.IRON_INGOT)
                                          || item.is(Items.IRON_NUGGET) && item.getCount() > nuggets
                                          || economy.hutTableRecipes(level, item)
                                             .stream()
                                             .anyMatch(
                                                recipe -> recipe.slots()
                                                      .stream()
                                                      .filter(slot -> !slot.isEmpty() && slot.stream().allMatch(s -> s.is(Items.IRON_NUGGET)))
                                                      .count()
                                                   > nuggets
                                             )
                                    )
                                    .count();
                                 if (ironBills > 0L && localHauling) {
                                    ArrayList<ItemStack> ironSupplies = new ArrayList<>(FoundingSmelting.inputs(level, Items.IRON_INGOT));
                                    ironSupplies.add(new ItemStack(Items.IRON_INGOT));
                                    String pickup = collectSpecialistOutput(colony, level, helper, ironSupplies, Set.of(), false, false, false);
                                    if (pickup != null) {
                                       return pickup;
                                    }
                                 }

                                 boolean paidIron = ironBills > 0L
                                    && FoundingSmelting.paidIronWork(level, hall, source)
                                    && !FoundingProspecting.returnOwner(source, helper);
                                 if (ironBills > 0L && prospecting != null && !paidIron) {
                                    if (ironBills == needs.size()) {
                                       return prospecting;
                                    }
                                 } else if (ironBills > 0L) {
                                    if (prospecting == null) {
                                       rememberProspectingDemand(level, hall, source, hut, needs);
                                    }

                                    String iron = FoundingSmelting.review(colony, level, hall, source, helper);
                                    if (ironBills == needs.size()
                                       || !iron.startsWith("founding adult needs reachable ") && !iron.startsWith("bounded founding ")) {
                                       return iron;
                                    }
                                 }
                              }

                              List<FoundingTimber.Raw> sources = List.copyOf(options);
                              boolean unpaidWool = unpaidInputs.containsKey(Items.WHITE_WOOL)
                                 || needs.stream()
                                    .anyMatch(
                                       product -> economy.hutTableRecipes(level, product)
                                          .stream()
                                          .limit(16L)
                                          .anyMatch(
                                             recipe -> recipe.slots()
                                                   .stream()
                                                   .filter(choices -> !choices.isEmpty() && choices.stream().allMatch(item -> item.is(Items.WHITE_WOOL)))
                                                   .count()
                                                > trial.count(new ItemStack(Items.WHITE_WOOL))
                                          )
                                    );
                              if (localHauling
                                 && !cooldownActive(source, "colonyautopilot:next_bill_wool", level.getGameTime(), 160)
                                 && (
                                    unpaidWool
                                       || trial.count(new ItemStack(Items.WHITE_WOOL)) < 3
                                          && needs.stream()
                                             .anyMatch(
                                                item -> item.is(Items.WHITE_WOOL)
                                                   || item.is(ItemTags.BEDS)
                                                      && economy.hutTableRecipes(level, new ItemStack(Items.WHITE_BED))
                                                         .stream()
                                                         .anyMatch(
                                                            recipe -> recipe.slots()
                                                               .stream()
                                                               .anyMatch(slot -> slot.stream().anyMatch(s -> s.is(Items.WHITE_WOOL)))
                                                         )
                                             )
                                 )
                                 && !staffedSupplier(colony, level, BuildingShepherd.class)) {
                                 for (ItemStack product : needs) {
                                    int direct = economy.hutTableRecipes(level, product)
                                       .stream()
                                       .limit(16L)
                                       .mapToInt(
                                          recipe -> (int)recipe.slots()
                                             .stream()
                                             .filter(choices -> !choices.isEmpty() && choices.stream().allMatch(item -> item.is(Items.WHITE_WOOL)))
                                             .count()
                                       )
                                       .max()
                                       .orElse(0);
                                    if (product.is(Items.WHITE_WOOL)) {
                                       direct = Math.max(direct, 1);
                                    }

                                    if (product.is(ItemTags.BEDS)
                                       && economy.hutTableRecipes(level, new ItemStack(Items.WHITE_BED))
                                          .stream()
                                          .anyMatch(
                                             recipe -> recipe.slots().stream().anyMatch(slot -> slot.stream().anyMatch(item -> item.is(Items.WHITE_WOOL)))
                                          )) {
                                       direct = Math.max(direct, 3);
                                    }

                                    if (direct > 0) {
                                       woolDemands.add(new FoundingWool.Demand(product, direct));
                                    }
                                 }

                                 source.getPersistentData().putLong("colonyautopilot:next_bill_wool", level.getGameTime() + 160L);
                                 AbstractEntityCitizen shearer = FoundingWool.equippedWorker(colony, level, hall, availableWorkers, helper);
                                 String wool = FoundingWool.collectForBill(colony, level, hall, shearer, hut, woolDemands);
                                 if (wool != null && !wool.startsWith("founding adult needs reachable ")) {
                                    return wool;
                                 }
                              }

                              if (localHauling && !staffedSupplier(colony, level, BuildingFlorist.class)) {
                                 for (ItemStack product : needs) {
                                    if (product.getItem() instanceof BlockItem item
                                       && item.getBlock() instanceof BedBlock bed
                                       && bed.getColor() != DyeColor.WHITE) {
                                       ItemStack dye = new ItemStack(DyeItem.byColor(bed.getColor()));
                                       if (trial.count(dye) < 3) {
                                          List<ItemStack> flowers = foundingDyeFlowers(level, dye);
                                          String colored = FoundingDyes.review(colony, level, hall, source, helper, flowers);
                                          if (colored != null) {
                                             if (!FoundingDyes.waiting(colored)) {
                                                return colored;
                                             }

                                             hold = colored;
                                          }
                                       }
                                    }
                                 }
                              }

                              if (localHauling) {
                                 ArrayList<ItemStack> materials = new ArrayList<>(needs);
                                 materials.addAll(unpaidInputs.values());
                                 materials.addAll(rawToolInputs);
                                 String pickup = collectSpecialistOutput(
                                    colony, level, helper, materials, wantedBoards, needsCobble, needsCoal, needsDiorite, hut
                                 );
                                 if (pickup != null) {
                                    return pickup;
                                 }

                                 if (miner && needsCoal) {
                                    String fuel = FoundingSmelting.review(colony, level, hall, source, helper, true);
                                    if (!fuel.startsWith("founding adult needs reachable ")) {
                                       return fuel;
                                    }
                                 }
                              }

                              LinkedHashSet<Item> exactTimber = new LinkedHashSet<>();

                              for (ItemStack need : needs) {
                                 if (need.is(ItemTags.LOGS) || need.is(ItemTags.PLANKS)) {
                                    exactTimber.add(need.getItem());
                                 }

                                 for (RegistryRecipes.Template recipe : economy.hutTableRecipes(level, need).stream().limit(8L).toList()) {
                                    for (List<ItemStack> choices : recipe.slots()) {
                                       if (!choices.isEmpty()
                                          && choices.getFirst().is(ItemTags.PLANKS)
                                          && choices.stream().allMatch(s -> s.is(choices.getFirst().getItem()))) {
                                          exactTimber.add(choices.getFirst().getItem());
                                       }
                                    }
                                 }
                              }

                              List<ItemStack> exactLogs = exactTimber.stream().<ItemStack>map(ItemStack::new).toList();
                              if (localHauling && forester && !exactLogs.isEmpty()) {
                                 CompoundTag memory = source.getPersistentData();
                                 String tag = "colonyautopilot:unfilled_timber_order";
                                 long now = level.getGameTime();
                                 if (!memory.contains(tag) || memory.getInt(tag) != hut.getWorkOrder().getID() || memory.getLong(tag + "_since") > now) {
                                    memory.putInt(tag, hut.getWorkOrder().getID());
                                    memory.putLong(tag + "_since", now);
                                    source.setChanged();
                                 } else if (now - memory.getLong(tag + "_since") >= 24000L) {
                                    int index = Math.floorMod(memory.getInt(tag + "_cursor"), exactLogs.size());
                                    String cut = FoundingTimber.gather(colony, level, hall, source, helper, FoundingTimber.Raw.TIMBER, exactLogs.get(index));
                                    if (!cut.startsWith("founding adult needs reachable ")) {
                                       return cut;
                                    }

                                    memory.putInt(tag + "_cursor", (index + 1) % exactLogs.size());
                                    source.setChanged();
                                 }
                              }

                              if (localHauling && !cooldownActive(source, "colonyautopilot:next_bill_leather", level.getGameTime(), 100)) {
                                 ItemStack leather = new ItemStack(Items.LEATHER);
                                 int hidesNeeded = 0;

                                 for (ItemStack product : needs) {
                                    if (product.is(leather.getItem())) {
                                       hidesNeeded = Math.max(hidesNeeded, product.getCount());
                                    } else {
                                       int minimum = Integer.MAX_VALUE;

                                       for (RegistryRecipes.Template recipe : economy.hutTableRecipes(level, product).stream().limit(8L).toList()) {
                                          int hides = (int)recipe.slots()
                                             .stream()
                                             .filter(choices -> !choices.isEmpty() && choices.stream().allMatch(option -> option.is(leather.getItem())))
                                             .count();
                                          minimum = Math.min(minimum, hides);
                                       }

                                       if (minimum != Integer.MAX_VALUE) {
                                          hidesNeeded = Math.max(hidesNeeded, minimum);
                                       }
                                    }
                                 }

                                 if (hidesNeeded > trial.count(leather)) {
                                    source.getPersistentData().putLong("colonyautopilot:next_bill_leather", level.getGameTime() + 100L);
                                    String pickup = collectSpecialistOutput(
                                       colony, level, helper, List.of(leather.copyWithCount(hidesNeeded)), Set.of(), false, false, false
                                    );
                                    if (pickup != null) {
                                       return pickup;
                                    }

                                    AbstractEntityCitizen herder = availableWorkers.stream()
                                       .filter(
                                          actor -> !onDelivery(actor)
                                             && !FoundingTimber.carrying(actor)
                                             && actor.getCitizenData().getSaturation() >= 8.0
                                             && mayFinishFoundingPickup(colony, level, hall, actor)
                                       )
                                       .filter(actor -> {
                                          InventoryCitizen bag = actor.getCitizenData().getInventory();

                                          for (int i = 0; i < bag.getSlots(); i++) {
                                             if (bag.getStackInSlot(i).is(Items.WHEAT)) {
                                                return true;
                                             }
                                          }

                                          return false;
                                       })
                                       .findFirst()
                                       .orElse(helper);
                                    String action = FoundingLivestock.collect(colony, level, hall, source, herder);
                                    if (action != null) {
                                       return action;
                                    }
                                 }
                              }

                              int start = sources.isEmpty()
                                 ? 0
                                 : Math.floorMod(source.getPersistentData().getInt("colonyautopilot:supply_cursor"), sources.size());

                              for (int i = 0; i < sources.size(); i++) {
                                 FoundingTimber.Raw raw = sources.get((start + i) % sources.size());
                                 if ((raw != FoundingTimber.Raw.TIMBER || !forester)
                                    && (raw != FoundingTimber.Raw.COAL && raw != FoundingTimber.Raw.STONE || !miner)) {
                                    if (raw == FoundingTimber.Raw.TIMBER && !needsTool) {
                                       LinkedHashSet<Item> timberNeeds = new LinkedHashSet<>();
                                       needs.stream().filter(s -> s.is(ItemTags.LOGS) || s.is(ItemTags.PLANKS)).forEach(s -> timberNeeds.add(s.getItem()));
                                       timberNeeds.addAll(wantedBoards);
                                       List<Item> species = List.copyOf(timberNeeds);
                                       int speciesStart = species.isEmpty()
                                          ? 0
                                          : Math.floorMod(source.getPersistentData().getInt("colonyautopilot:timber_demand_cursor"), species.size());

                                       for (int t = 0; t < Math.min(4, species.size()); t++) {
                                          ItemStack log = new ItemStack((ItemLike)species.get((speciesStart + t) % species.size()));
                                          hold = FoundingTimber.gather(colony, level, hall, source, helper, raw, log);
                                          if (!hold.startsWith("founding adult needs reachable ")) {
                                             trackSupplyGather(colony, level, hall, source, hut, helper, raw, log, sources.size(), start + i, hold);
                                             return hold;
                                          }
                                       }

                                       if (!species.isEmpty()) {
                                          source.getPersistentData()
                                             .putInt("colonyautopilot:timber_demand_cursor", (speciesStart + Math.min(4, species.size())) % species.size());
                                          source.setChanged();
                                          continue;
                                       }
                                    }

                                    AbstractEntityCitizen gatherer = raw == FoundingTimber.Raw.FLINT
                                       ? FoundingGravel.carrier(colony, level, hall, availableWorkers, helper)
                                       : helper;
                                    hold = FoundingTimber.gather(colony, level, hall, source, gatherer, raw);
                                    if (raw == FoundingTimber.Raw.COAL && hold.startsWith("founding adult needs reachable ") && needsCoal) {
                                       return FoundingSmelting.review(colony, level, hall, source, helper, true);
                                    }

                                    if (!hold.startsWith("founding adult needs reachable ")) {
                                       trackSupplyGather(colony, level, hall, source, hut, gatherer, raw, ItemStack.EMPTY, sources.size(), start + i, hold);
                                       return hold;
                                    }
                                 }
                              }

                              if (localHauling
                                 && needs.stream()
                                    .anyMatch(
                                       item -> item.is(Items.GLASS)
                                          || item.is(Items.GLASS_PANE)
                                             && economy.hutTableRecipes(level, item)
                                                .stream()
                                                .anyMatch(recipe -> recipe.slots().stream().anyMatch(slot -> slot.stream().anyMatch(s -> s.is(Items.GLASS))))
                                    )) {
                                 String glass = FoundingSmelting.fire(colony, level, hall, source, helper, Items.GLASS);
                                 if (!glass.startsWith("founding adult needs reachable ")) {
                                    return glass;
                                 }

                                 hold = glass;
                              }

                              for (ItemStack need : needs) {
                                 if (need.getItem() instanceof BlockItem block && block.getBlock() instanceof IMateriallyTexturedBlock) {
                                    long now = level.getGameTime();
                                    HutRecipeProcurement.WorkshopHold previous = WORKSHOP_HOLDS.get(colony);
                                    if (previous == null
                                       || !ItemStack.isSameItemSameComponents(previous.item(), need)
                                       || now < previous.checked()
                                       || now - previous.checked() >= 1200L) {
                                       previous = new HutRecipeProcurement.WorkshopHold(
                                          need.copyWithCount(1),
                                          now,
                                          economy.foundingWorkshop(colony, need),
                                          economy.foundingMaterialWorkshops(colony, level, need)
                                       );
                                       WORKSHOP_HOLDS.put(colony, previous);
                                    }

                                    hold = hold + "; " + previous.reason();
                                    break;
                                 }
                              }

                              return hold + "; outstanding: " + String.join(", ", needs.stream().limit(5L).map(HutRecipeProcurement::ingredientName).toList());
                           }

                           IToken<?> token = (IToken<?>)inv.next();
                           IRequest<?> request = colony.getRequestManager().getRequestForToken(token);
                           if (request != null
                              && ColonyLogistics.isOpen(request.getState())
                              && request.getRequest() instanceof Tool tool
                              && !hut.getAllAssignedCitizen()
                                 .stream()
                                 .noneMatch(
                                    worker -> worker.getJob() != null
                                       && hut.getOpenRequestsOfType(worker.getId(), TypeToken.of(Tool.class))
                                          .stream()
                                          .anyMatch(
                                             req -> req.getId().equals(token)
                                                && ToolIncidents.blocking(worker, (IRequest<?>)req)
                                                && !ToolIncidents.hasTool(worker, tool)
                                          )
                                 )) {
                              if (!essentialTools) {
                                 selectedTool = tool;
                                 break;
                              }

                              nativeTools.add(tool);
                              ICitizenData worker = (ICitizenData)hut.getCitizenForRequest(token).orElse(null);
                              if (worker != null
                                 && blockingBuilderToolCurrent(
                                    colony,
                                    level,
                                    hall,
                                    source,
                                    hut,
                                    new HutRecipeProcurement.BlockingBuilderTool(
                                       worker, worker.getJob(), (AbstractEntityCitizen)worker.getEntity().orElse(null), request, hut.getWorkOrder()
                                    )
                                 )) {
                                 selectedTool = tool;
                                 break;
                              }
                           }
                        }

                        Tool tool = selectedTool;
                        if (EmergencySupplies.count(hut, s -> !s.isEmpty() && tool.matches(s)) <= 0) {
                           ArrayList<ItemStack> requested = essentialTools ? rawToolNeeds : needs;
                           IItemHandlerModifiable available = source.getInventory();
                           Optional<ItemStack> supplied = IntStream.range(0, available.getSlots())
                              .<ItemStack>mapToObj(available::getStackInSlot)
                              .filter(s -> !s.isEmpty() && tool.matches(s) && ToolProgression.allows(colony, s))
                              .findFirst();
                           if (supplied.isPresent()) {
                              requested.add(supplied.get().copyWithCount(1));
                           } else {
                              for (Item item : List.of(
                                 Items.WOODEN_SHOVEL,
                                 Items.WOODEN_PICKAXE,
                                 Items.WOODEN_AXE,
                                 Items.WOODEN_HOE,
                                 Items.STONE_SHOVEL,
                                 Items.STONE_PICKAXE,
                                 Items.STONE_AXE,
                                 Items.STONE_HOE
                              )) {
                                 ItemStack sample = new ItemStack(item);
                                 if (tool.matches(sample) && ToolProgression.allows(colony, sample)) {
                                    requested.add(sample);
                                    break;
                                 }
                              }
                           }
                        }
                     }
                  }
               }
            } else {
               return continuation;
            }
         } else {
            return null;
         }
      } else {
         return preOrderReturn == null ? null : preOrderReturn.status();
      }
   }

   private static void trackSupplyGather(
      final IColony colony,
      final ServerLevel level,
      final IBuilding hall,
      final TileEntityRack rack,
      final BuildingBuilder builder,
      final AbstractEntityCitizen actor,
      FoundingTimber.Raw raw,
      ItemStack wanted,
      final int count,
      final int chosen,
      String outcome
   ) {
      if (outcome.startsWith("founding adult gathered") || outcome.contains("checking another approach")) {
         advanceSupply(rack, count, chosen, outcome);
      } else if (outcome.startsWith("founding adult is walking ") && builder.hasWorkOrder()) {
         final IBuilderWorkOrder order = builder.getWorkOrder();
         if (colony.getWorkManager().getWorkOrder(order.getID()) == order && builder.getID().equals(order.getClaimedBy())) {
            final ICitizenData person = actor.getCitizenData();
            final UUID identity = actor.getUUID();
            final IBuilding workplace = person.getWorkBuilding();
            final IJob<?> job = person.getJob();
            final int citizen = person.getId();
            final int orderId = order.getID();
            final int targetLevel = order.getTargetLevel();
            final BlockPos project = order.getLocation().immutable();
            final WorkOrderType orderType = order.getWorkOrderType();
            final int cursor = rack.getPersistentData().getInt("colonyautopilot:supply_cursor");
            final long revision = rack.getPersistentData().getLong("colonyautopilot:supply_cursor_revision");
            FoundingFood.afterSupplyGather(
               level,
               actor,
               hall.getID(),
               raw,
               wanted,
               new Consumer<String>() {
                  private boolean completed;

                  public void accept(String result) {
                     if (!this.completed) {
                        this.completed = true;
                        if (result.startsWith("founding adult gathered")
                           && actor.level() == level
                           && actor.isAlive()
                           && identity.equals(actor.getUUID())
                           && actor.getCitizenData() == person
                           && person.getColony() == colony
                           && colony.getCitizenManager().getCivilian(citizen) == person
                           && person.getEntity().orElse(null) == actor
                           && person.getWorkBuilding() == workplace
                           && person.getJob() == job
                           && !WorkforceDirector.protectedEmployment(colony, person)
                           && !CareerDirector.training(person)
                           && ProviderMilitary.changeHold(person, MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, hall.getID()) == null
                           && colony.getServerBuildingManager().getTownHall() == hall
                           && !hall.isDeconstructed()
                           && level.isLoaded(hall.getID())
                           && level.getBlockEntity(hall.getID()) == rack
                           && colony.getServerBuildingManager().getBuilding(builder.getID()) == builder
                           && !builder.isDeconstructed()
                           && !builder.getManualMode()
                           && builder.getWorkOrder() == order
                           && colony.getWorkManager().getWorkOrder(orderId) == order
                           && order.getID() == orderId
                           && builder.getID().equals(order.getClaimedBy())
                           && project.equals(order.getLocation())
                           && order.getTargetLevel() == targetLevel
                           && order.getWorkOrderType() == orderType
                           && AutopilotConfig.hutProcurement(colony)
                           && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
                           && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
                           && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
                           && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
                           && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK)
                           && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.BREAK_BLOCKS)
                           && !DashboardSiteSettings.protectedBuilding(colony, hall.getID())
                           && !DashboardSiteSettings.protectedBuilding(colony, builder.getID())
                           && !DashboardSiteSettings.protectedBuilding(colony, project)
                           && rack.getPersistentData().getInt("colonyautopilot:supply_cursor") == cursor
                           && rack.getPersistentData().getLong("colonyautopilot:supply_cursor_revision") == revision) {
                           HutRecipeProcurement.advanceSupply(rack, count, chosen, result);
                        }
                     }
                  }
               }
            );
         }
      }
   }

   private static void advanceSupply(TileEntityRack rack, int count, int chosen, String outcome) {
      if (outcome.startsWith("founding adult gathered") || outcome.contains("checking another approach")) {
         rack.getPersistentData().putInt("colonyautopilot:supply_cursor", (chosen + 1) % count);
         rack.getPersistentData()
            .putLong("colonyautopilot:supply_cursor_revision", rack.getPersistentData().getLong("colonyautopilot:supply_cursor_revision") + 1L);
         rack.setChanged();
      }
   }

    static String review(final IColony colony, final ServerLevel level, final Block hut)
    {
        return review(colony, level, hut, null);
    }

    static String review(final IColony colony, final ServerLevel level, final Block hut, final Region region)
    {
        return review(colony, level, hut, region, null);
    }

   static String reviewField(IColony colony, ServerLevel level, AbstractEntityCitizen worker) {
      ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
      boolean continuing = fieldWorker(colony, level, hall, worker);
      if (FoundingFarmField.mayProcure(colony, level, hall, worker)
         && !onDelivery(worker)
         && workers(colony, level, null, continuing ? worker : null).contains(worker)) {
         FIELD_WORKERS.put(worker, new HutRecipeProcurement.FieldWork(new WeakReference<>(colony), worker.getCitizenData().getWorkBuilding().getID()));
         return review(colony, level, ModBlocks.blockScarecrow, null, worker);
      } else {
         FIELD_WORKERS.remove(worker);
         return null;
      }
   }

   private static String review(IColony colony, ServerLevel level, Block hut, AddonApi.Region region, AbstractEntityCitizen fieldWorker) {
      long now = level.getGameTime();
      HutRecipeProcurement.Attempt previous = ATTEMPTS.get(colony);
      if (previous != null && now >= previous.at() && now - previous.at() < 40L) {
         return previous.hut() == hut && Objects.equals(previous.region(), region)
            ? previous.reason()
            : "waiting for the colony's current hut procurement review";
      } else if (economy != null && TickBudget.optional()) {
         String result = procure(colony, level, new ItemStack(hut), region, fieldWorker);
         ATTEMPTS.put(colony, new HutRecipeProcurement.Attempt(hut, region, now, result));
         return result;
      } else {
         return "waiting for the scoped hut procurement budget";
      }
   }

    private static String procure(final IColony colony, final ServerLevel level, final ItemStack wanted, final Region region)
    {
        return procure(colony, level, wanted, region, null);
    }

   private static String procure(IColony colony, ServerLevel level, ItemStack wanted, AddonApi.Region region, AbstractEntityCitizen fieldWorker) {
      return procure(colony, level, wanted, region, fieldWorker, null);
   }

   private static String procure(
      IColony colony,
      ServerLevel level,
      ItemStack wanted,
      AddonApi.Region region,
      AbstractEntityCitizen fieldWorker,
      HutRecipeProcurement.PreparedTableRun preparation
   ) {
      String name = wanted.getHoverName().getString();
      IPermissions permissions = colony.getPermissions();
      Rank owner = permissions.getRankOwner();
      if (permissions.hasPermission(owner, Action.OPEN_CONTAINER) && permissions.hasPermission(owner, Action.RIGHTCLICK_BLOCK)) {
         if (economy.hutTableRecipes(level, wanted).isEmpty()) {
            return "no supported crafting table recipe for " + name;
         }

         ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
         boolean firstBuilder = region == null
            && wanted.is(ModBlocks.blockHutBuilder.asItem())
            && colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(BuildingBuilder.class::isInstance);
         List<HutRecipeProcurement.Station> stations;
         if ((firstBuilder || fieldWorker != null)
            && hall != null
            && !UpgradeDirector.tornDown(hall)
            && !DashboardSiteSettings.protectedBuilding(colony, hall.getID())
            && level.isLoaded(hall.getID())
            && level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack
            && rack.getInventory().getSlots() <= 128
            && allowed(colony, level, hall.getID(), region, ProtectedZones.footprintsFor(colony))) {
            HutRecipeProcurement.Station founding = station(colony, level, hall, rack, region, ProtectedZones.footprintsFor(colony));
            stations = founding == null ? (fieldWorker == null ? stations(colony, level, region) : List.of()) : List.of(founding);
         } else {
            stations = fieldWorker == null ? stations(colony, level, region) : List.of();
         }

         if (preparation != null) {
            int found = stations.size();
            stations = stations.stream().filter(stationx -> currentPreparedTableStation(colony, level, stationx, preparation, null)).toList();
            if (found > 0 && stations.isEmpty()) {
               var crew = preparation.study == null ? preparation.debt.project().crew() : preparation.study.owner().getID();
               String where = crew == null ? "an assigned crew" : "the assigned Builder at " + crew.toShortString();
               return "found " + found + " crafting station(s) for " + ingredientName(wanted)
                  + " · waiting for " + where + " to have a current bill, authorized table and available worker";
            }
            HashMap<HutRecipeProcurement.Station, Integer> covered = new HashMap<>();

            for (HutRecipeProcurement.Station station : stations) {
               covered.put(station, preparedStationCoverage(colony, level, station, preparation, wanted));
            }

            stations = stations.stream()
               .sorted(Comparator.<HutRecipeProcurement.Station>comparingInt(stationx -> covered.getOrDefault(stationx, 0)).reversed())
               .toList();
         }

         if (stations.isEmpty()) {
            if (!TickBudget.optional()) {
               return "waiting for the next funded workshop review";
            } else if (firstBuilder) {
               return establishFirstTable(colony, level);
            } else if (region == null && hall != null && withoutWarehouse(colony)) {
               AbstractEntityCitizen helper = fieldWorker == null ? foundingSupplyWorker(colony, level, hall, workers(colony, level, null)) : fieldWorker;
               return helper != null
                  ? establishFirstTable(colony, level, helper)
                  : "hut procurement needs an available founding adult or idle Builder to restore the paid worktable";
            } else {
               return "hut procurement needs a loaded crafting table by a registered colony rack";
            }
         } else {
            Map<ItemStorage, Integer> hutSourcePreference = preparation == null && fieldWorker == null && region == null
               ? economy.availableHutCraftStock(colony, null)
               : Map.of();
            Map<ItemStorage, Integer> warehouseFree = null;
            List<AbstractEntityCitizen> workers = fieldWorker == null ? workers(colony, level, region) : List.of(fieldWorker);
            AbstractEntityCitizen hallWorker = fieldWorker != null
               ? fieldWorker
               : (region == null && hall != null && withoutWarehouse(colony) ? foundingSupplyWorker(colony, level, hall, workers) : null);
            LinkedHashMap<HutRecipeProcurement.Station, List<AbstractEntityCitizen>> serving = new LinkedHashMap<>();
            LinkedHashMap<HutRecipeProcurement.Station, List<ItemStack>> missing = new LinkedHashMap<>();
            HashMap<HutRecipeProcurement.Station, HutRecipeProcurement.Trial> fundedBefore = new HashMap<>();
            HashMap<HutRecipeProcurement.Station, HutRecipeProcurement.Trial> fundedPlans = new HashMap<>();
            boolean funded = false;

            for (HutRecipeProcurement.Station station : stations) {
               boolean warehouse = type(station.owner()) == ModBlocks.blockHutWareHouse;
               if (warehouse && warehouseFree == null) {
                  warehouseFree = economy.availableHutCraftStock(colony, region);
               }

               IItemHandlerModifiable inventory = station.rack().getInventory();
               HutRecipeProcurement.Trial trial = new HutRecipeProcurement.Trial(inventory, warehouse ? warehouseFree : null);
               if (preparation == null && trial.count(wanted) > 0) {
                  return "a paid " + name + " kit is in colony storage";
               }

               List<AbstractEntityCitizen> stationWorkers = workers.stream()
                  .filter(entity -> serves(entity, station.owner()) || station.owner() == hall && entity == hallWorker)
                  .filter(entity -> preparation == null || preOrderWorkerAvailable(entity))
                  .toList();
               if (!stationWorkers.isEmpty()) {
                  serving.put(station, stationWorkers);
                  HutRecipeProcurement.Search search = preparation == null
                     ? new HutRecipeProcurement.Search(level, 3, recipe -> true, itemx -> hutSourcePreference.getOrDefault(key(itemx), 0))
                     : new HutRecipeProcurement.Search(
                        level, 3, recipe -> preparation.mayCraft(colony, recipe), itemx -> preparation.sourceStock.getOrDefault(key(itemx), 0)
                     );
                  ItemStack target = preparation == null ? wanted : wanted.copyWithCount(trial.count(wanted) + 1);
                  HutRecipeProcurement.Trial planned = search.ensure(trial, target, new HashSet<>(), 0);
                  if (planned != null && !planned.steps.isEmpty()) {
                     funded = true;
                     fundedBefore.put(station, trial);
                     fundedPlans.put(station, planned);
                     AbstractEntityCitizen worker = stationWorkers.stream()
                        .filter(entity -> serves(entity, station.owner()) || station.owner() == hall && entity == hallWorker)
                        .filter(entity -> inReach(level, entity, station.table()) && inReach(level, entity, station.rack().getBlockPos()))
                        .findFirst()
                        .orElse(null);
                     if (worker != null
                        && (
                           preparation == null
                              ? validStation(colony, level, station, region)
                              : currentPreparedTableStation(colony, level, station, preparation, worker)
                        )) {
                        HutRecipeProcurement.Step step = planned.steps.getFirst();
                        if (!trial.commit(inventory, step)) {
                           return "the hut supply rack changed while checking its bill";
                        }

                        if (preparation != null && preparation.study != null && step.result().is(Items.ANVIL)) {
                           station.rack().getPersistentData().putBoolean(STUDY_OUTPUT, true);
                        }
                        station.rack().setChanged();
                        WorkerUtil.faceBlock(station.table(), worker);
                        worker.swing(InteractionHand.MAIN_HAND);
                        economy.hutSupplyChanged(colony);
                        if (preparation != null) {
                           preparation.acted = true;
                        }

                        return worker.getCitizenData().getName()
                           + " crafted "
                           + step.result().getCount()
                           + " "
                           + step.result().getHoverName().getString()
                           + " at the colony crafting table";
                     }
                  } else if (region == null && type(station.owner()) == ModBlocks.blockHutTownHall && withoutWarehouse(colony)) {
                     missing.put(station, foundingKitShortages(level, trial, wanted, search));
                  } else {
                     missing.put(station, search.missing.values().stream().limit(8L).toList());
                  }
               }
            }

            if (funded) {
               for (Entry<HutRecipeProcurement.Station, List<AbstractEntityCitizen>> entry : serving.entrySet()) {
                  HutRecipeProcurement.Station station = entry.getKey();
                  if (!missing.containsKey(station)) {
                     boolean foundingTable = region == null && station.owner() == hall && (hall.getBuildingLevel() == 0 || withoutWarehouse(colony));
                     AbstractEntityCitizen worker = entry.getValue()
                        .stream()
                        .filter(
                           entity -> (serves(entity, station.owner()) || station.owner() == hall && entity == hallWorker)
                              && (entity.getNavigation().isDone() || foundingTable && (entity.getCitizenData().getJob() == null || entity == hallWorker))
                              && !FoundingTimber.carrying(entity)
                              && (entity.blockPosition().distSqr(station.stand()) < 1024.0
                                 || preparation != null && entity.getCitizenData().getWorkBuilding() == station.owner()
                                    && entity.blockPosition().distSqr(station.stand()) <= 96 * 96)
                        )
                        .min(Comparator.comparingDouble(entity -> entity.blockPosition().distSqr(station.stand())))
                        .orElse(null);
                     if (worker != null && (preparation == null || currentPreparedTableStation(colony, level, station, preparation, worker))) {
                        if (foundingTable && (worker.getCitizenData().getJob() == null || worker == hallWorker)) {
                           BlockPos stand = workingStand(level, worker, station);
                           if (stand == null) {
                              continue;
                           }

                           FoundingFood.walkToStand(level, worker, stand);
                        } else {
                           BlockPos goal = station.stand();
                           if (preparation != null) {
                              // A builder can finish an order on the far edge of
                              // the settlement. Find a usable route back to the
                              // bench without redirecting a running native path.
                              var zones = ProtectedZones.footprintsFor(colony);
                              var candidates = BlockPos.betweenClosedStream(station.table().offset(-3, -2, -3),
                                 station.table().offset(3, 1, 3)).filter(p -> allowed(colony, level, p, null, zones))
                                 .map(BlockPos::immutable).toList();
                              var reachable = NativeWorkstationApproach.select(level, worker, station.table(),
                                 station.rack().getBlockPos(), candidates);
                              if (reachable != null) { goal = reachable; }
                              else if (worker.blockPosition().distSqr(goal) >= 1024.0) { continue; }
                           }
                           Vec3 stand = Vec3.atBottomCenterOf(goal);
                           boolean accepted = worker.getNavigation().moveTo(stand.x, stand.y, stand.z, 1.0);
                           if (preparation != null && !accepted) { continue; }
                           if (accepted && preparation == null && fieldWorker == null) {
                              acceptedKitApproach(colony, level, wanted, region, station, worker, fundedBefore.get(station), fundedPlans.get(station));
                           }
                        }

                        if (preparation != null) {
                           preparation.acted = true;
                        }
                        break;
                     }
                  }
               }

               return "paid ingredients are ready for " + name + " and waiting for an available citizen at the table";
            } else {
               if (serving.isEmpty()) {
                  return "hut procurement needs an available adult or idle Builder at an authorized crafting table";
               }

               if (preparation == null && region == null && (foundingSupplyNeeded(colony, level) || withoutWarehouse(colony))) {
                  boolean gatherWood = !staffedSupplier(colony, level, BuildingLumberjack.class);
                  boolean gatherStone = !staffedSupplier(colony, level, BuildingMiner.class);

                  for (HutRecipeProcurement.Station station : serving.keySet()) {
                     if (type(station.owner()) == ModBlocks.blockHutTownHall) {
                        AbstractEntityCitizen worker = hallWorker == null ? founder(colony, station.owner(), workers) : hallWorker;
                        if (worker == null) {
                           return "waiting for a founding adult at the Town Hall";
                        }

                        IItemHandlerModifiable inventory = station.rack().getInventory();
                        HutRecipeProcurement.Trial trial = new HutRecipeProcurement.Trial(inventory, null);
                        HutRecipeProcurement.Step step = handPlanks(level, trial);
                        if (step == null) {
                           step = fundedHutIngredient(level, trial, wanted);
                        }

                        if (FoundingTimber.carrying(worker)) {
                           return FoundingTimber.review(colony, level, station.owner(), station.rack(), worker);
                        }

                        ItemStack pick = new ItemStack(Items.WOODEN_PICKAXE);
                        ItemStack cobble = new ItemStack(Items.COBBLESTONE);
                        List<ItemStack> shortages = missing.getOrDefault(station, List.of());
                        if (step == null) {
                           for (ItemStack shortage : shortages.stream().limit(4L).toList()) {
                              if (trial.count(shortage) < shortage.getCount()) {
                                 HutRecipeProcurement.Trial part = new HutRecipeProcurement.Search(level).ensure(trial, shortage, new HashSet<>(), 0);
                                 if (part != null && !part.steps.isEmpty()) {
                                    step = part.steps.getFirst();
                                    break;
                                 }
                              }
                           }
                        }

                        // An established Mine can be waiting for tools while its
                        // Warehouse still holds ample cobblestone for a kit.
                        // Dispatch the real ingredient before looking for a
                        // new surface deposit. No new claim when stock is held.
                        if (step == null && !hutSourcePreference.isEmpty() && station.owner().getBuildingLevel() > 0
                              && ResearchSupplyRequests.hasWarehouseCourier(colony)) {
                           var stocked = shortages.stream()
                              .filter(s -> hutSourcePreference.getOrDefault(key(s), 0) >= s.getCount())
                              .filter(s -> ResearchSupplyRequests.freeRackSpace(colony, station.owner(), s, s.getCount()) > 0)
                              .toList();
                           if (!stocked.isEmpty()) {
                              String delivery = requestIngredients(colony, station.owner(), stocked, wanted);
                              if (delivery.startsWith("requested ") || delivery.startsWith("waiting for the existing native")) {
                                 return delivery;
                              }
                           }
                        }

                        if (step == null && shortages.stream().anyMatch(s -> s.is(Items.SUGAR_CANE))) {
                           String cane = FoundingTimber.gather(colony, level, station.owner(), station.rack(), worker, FoundingTimber.Raw.CANE);
                           if (!cane.startsWith("founding adult needs reachable ")) {
                              return cane;
                           }
                        }

                        boolean coalNeeded = trial.count(new ItemStack(Items.COAL)) == 0
                           && trial.count(new ItemStack(Items.CHARCOAL)) == 0
                           && shortages.stream()
                              .anyMatch(
                                 stack -> stack.is(Items.COAL)
                                    || stack.is(Items.CHARCOAL)
                                    || stack.is(Items.TORCH)
                                       && economy.hutTableRecipes(level, stack)
                                          .stream()
                                          .flatMap(recipe -> recipe.slots().stream())
                                          .anyMatch(choices -> choices.stream().anyMatch(choice -> choice.is(Items.COAL)))
                              );
                        boolean stoneNeeded = shortages.stream().anyMatch(stack -> stack.is(cobble.getItem()) || stack.is(ItemTags.STONE_CRAFTING_MATERIALS));
                        if (step == null && withoutWarehouse(colony)) {
                           LinkedHashSet<Item> boards = new LinkedHashSet<>();
                           ArrayList<ItemStack> supplierNeeds = new ArrayList<>(shortages);

                           for (RegistryRecipes.Template recipe : economy.hutTableRecipes(level, wanted)) {
                              List<List<ItemStack>> plankSlots = recipe.slots()
                                 .stream()
                                 .filter(choices -> !choices.isEmpty() && choices.stream().allMatch(stack -> stack.is(ItemTags.PLANKS)))
                                 .toList();
                              if (!plankSlots.isEmpty()) {
                                 List<Item> inputs = plankSlots.stream().flatMap(Collection::stream).<Item>map(ItemStack::getItem).distinct().toList();
                                 if (plankSlots.stream()
                                    .allMatch(choices -> choices.stream().map(ItemStack::getItem).collect(Collectors.toSet()).containsAll(inputs))) {
                                    int remaining = plankSlots.size() - inputs.stream().mapToInt(itemx -> trial.count(new ItemStack(itemx))).sum();
                                    if (remaining > 0) {
                                       for (Item item : inputs) {
                                          boards.add(item);
                                          supplierNeeds.add(new ItemStack(item, remaining + trial.count(new ItemStack(item))));
                                       }
                                    }
                                 }
                              }
                           }

                           if (fieldWorker != null) {
                              addPrerequisiteBoardNeeds(level, trial, shortages, boards, supplierNeeds);
                           }

                           for (ItemStack shortage : shortages) {
                              if (shortage.is(ItemTags.PLANKS)) {
                                 boards.add(shortage.getItem());
                              }
                           }

                           String pickup = collectSpecialistOutput(colony, level, worker, supplierNeeds, boards, stoneNeeded, coalNeeded, false);
                           if (pickup != null) {
                              return pickup;
                           }

                           if (shortages.stream()
                                 .anyMatch(
                                    s -> s.is(Items.LEATHER)
                                       || s.is(Items.BOOK)
                                          && economy.hutTableRecipes(level, s)
                                             .stream()
                                             .anyMatch(
                                                recipe -> recipe.slots()
                                                   .stream()
                                                   .anyMatch(slot -> !slot.isEmpty() && slot.stream().allMatch(itemx -> itemx.is(Items.LEATHER)))
                                             )
                                 )
                              && trial.count(new ItemStack(Items.LEATHER)) == 0
                              && !staffedSupplier(colony, level, BuildingCowboy.class)) {
                              String hide = FoundingLivestock.collect(colony, level, station.owner(), station.rack(), worker);
                              if (hide != null) {
                                 return hide;
                              }
                           }

                           if (coalNeeded && !gatherStone) {
                              return FoundingSmelting.review(colony, level, station.owner(), station.rack(), worker, true);
                           }
                        }

                        boolean miningNeeded = gatherStone && (coalNeeded || stoneNeeded && trial.count(cobble) == 0);
                        if (step == null && miningNeeded && !FoundingTimber.pickaxe(worker).isEmpty()) {
                           return FoundingTimber.gather(
                              colony, level, station.owner(), station.rack(), worker, coalNeeded ? FoundingTimber.Raw.COAL : FoundingTimber.Raw.STONE
                           );
                        }

                        if (step == null && miningNeeded && trial.count(pick) == 0) {
                           HutRecipeProcurement.Search toolSearch = new HutRecipeProcurement.Search(level);
                           HutRecipeProcurement.Trial toolPlan = toolSearch.ensure(trial, pick, new HashSet<>(), 0);
                           if (toolPlan != null && !toolPlan.steps.isEmpty()) {
                              step = toolPlan.steps.getFirst();
                           } else if (gatherWood
                              && toolSearch.missing.values().stream().anyMatch(stack -> stack.is(ItemTags.LOGS) || stack.is(ItemTags.PLANKS))) {
                              return FoundingTimber.review(colony, level, station.owner(), station.rack(), worker);
                           }
                        }

                        if (gatherWood
                           && step == null
                           && !miningNeeded
                           && shortages.stream().anyMatch(stack -> stack.is(ItemTags.LOGS) || stack.is(ItemTags.PLANKS))) {
                           return FoundingTimber.review(colony, level, station.owner(), station.rack(), worker);
                        }

                        if ((step != null || miningNeeded && trial.count(pick) > 0)
                           && (!inReach(level, worker, station.table()) || !inReach(level, worker, station.rack().getBlockPos()))) {
                           BlockPos stand = workingStand(level, worker, station);
                           if (stand == null) {
                              return "waiting for a reachable founding worktable approach";
                           }

                           FoundingFood.walkToStand(level, worker, stand);
                           return "founding adult is returning to the crafting table";
                        }

                        if (step != null && validStation(colony, level, station, region) && trial.commit(inventory, step)) {
                           station.rack().setChanged();
                           worker.swing(InteractionHand.MAIN_HAND);
                           stockChanged(colony);
                           return "founding adult prepared " + ingredientName(step.result());
                        }

                        if (miningNeeded && validStation(colony, level, station, region)) {
                           InventoryCitizen carrier = worker.getCitizenData().getInventory();

                           for (int slot = 0; slot < inventory.getSlots(); slot++) {
                              if (ItemStack.matches(inventory.extractItem(slot, 1, true), pick)
                                 && ItemHandlerHelper.insertItemStacked(carrier, pick.copy(), true).isEmpty()) {
                                 ItemStack paid = inventory.extractItem(slot, 1, false);
                                 ItemStack excess = ItemHandlerHelper.insertItemStacked(carrier, paid, false);
                                 if (!excess.isEmpty()) {
                                    Block.popResource(level, station.stand(), excess);
                                 }

                                 station.rack().setChanged();
                                 stockChanged(colony);
                                 return "founding adult collected a paid pickaxe";
                              }
                           }
                        }
                     }
                  }
               }

               ItemStack localShortage = ItemStack.EMPTY;

               for (Entry<HutRecipeProcurement.Station, List<ItemStack>> row : missing.entrySet()) {
                  if (!row.getValue().isEmpty()) {
                     if (region == null && type(row.getKey().owner()) != ModBlocks.blockHutWareHouse) {
                        return preparation == null
                           ? requestIngredients(colony, row.getKey().owner(), row.getValue(), wanted)
                           : requestIngredients(
                              colony,
                              row.getKey().owner(),
                              preparation.load(colony, level, row.getKey(), row.getValue()),
                              wanted,
                              () -> currentPreparedTableStation(colony, level, row.getKey(), preparation, null),
                              () -> preparation.acted = true
                           );
                     }

                     if (localShortage.isEmpty()) {
                        localShortage = row.getValue().getFirst();
                     }
                  }
               }

               return localShortage.isEmpty()
                  ? "no bounded paid ingredient chain or free rack space for " + name
                  : "waiting for authorized local ingredients for " + name + " including " + ingredientName(localShortage);
            }
         }
      } else {
         return "hut procurement needs access to the colony's storage and crafting table";
      }
   }

   private static void addPrerequisiteBoardNeeds(
      ServerLevel level, HutRecipeProcurement.Trial trial, List<ItemStack> shortages, Set<Item> boards, List<ItemStack> needs
   ) {
      for (ItemStack shortage : shortages.stream().limit(8L).toList()) {
         if (!shortage.isEmpty()) {
            for (RegistryRecipes.Template recipe : economy.hutTableRecipes(level, shortage).stream().limit(8L).toList()) {
               if (!TickBudget.optional()) {
                  return;
               }

               TickBudget.spend(1);
               if (recipe.output().getCount() >= 1) {
                  List<List<ItemStack>> slots = recipe.slots()
                     .stream()
                     .filter(choices -> !choices.isEmpty() && choices.stream().allMatch(itemx -> itemx.is(ItemTags.PLANKS)))
                     .toList();
                  if (!slots.isEmpty()) {
                     List<Item> inputs = slots.stream().flatMap(Collection::stream).<Item>map(ItemStack::getItem).distinct().toList();
                     if (slots.stream().allMatch(choices -> choices.stream().map(ItemStack::getItem).collect(Collectors.toSet()).containsAll(inputs))) {
                        int batches = Math.ceilDiv(shortage.getCount(), recipe.output().getCount());
                        int remaining = slots.size() * batches - inputs.stream().mapToInt(itemx -> trial.count(new ItemStack(itemx))).sum();
                        if (remaining > 0) {
                           for (Item item : inputs) {
                              boards.add(item);
                              needs.add(new ItemStack(item, remaining + trial.count(new ItemStack(item))));
                           }
                        }
                     }
                  }
               }
            }
         }
      }
   }

   private static List<ItemStack> foundingKitShortages(
      ServerLevel level, HutRecipeProcurement.Trial trial, ItemStack wanted, HutRecipeProcurement.Search search
   ) {
      LinkedHashMap<ItemStorage, ItemStack> unpaid = new LinkedHashMap<>();
      economy.hutTableRecipes(level, wanted).stream().findFirst().ifPresent(recipe -> {
         for (List<ItemStack> choices : recipe.slots()) {
            if (choices.size() == 1 && !choices.getFirst().isEmpty()) {
               ItemStack exact = choices.getFirst();
               unpaid.merge(key(exact), exact.copyWithCount(1), (a, b) -> a.copyWithCount(a.getCount() + 1));
            }
         }
      });
      unpaid.replaceAll((key, stack) -> stack.copyWithCount(Math.max(0, stack.getCount() - trial.count(stack))));
      unpaid.values().removeIf(ItemStack::isEmpty);

      for (ItemStack direct : unpaid.values().stream().limit(2L).toList()) {
         HutRecipeProcurement.Search subsearch = new HutRecipeProcurement.Search(level);
         subsearch.ensure(trial, direct, new HashSet<>(), 0);
         subsearch.missing.forEach(unpaid::putIfAbsent);
      }

      search.missing.forEach(unpaid::putIfAbsent);
      return unpaid.values().stream().limit(8L).toList();
   }

   private static String requestIngredients(IColony colony, IBuilding destination, List<ItemStack> candidates, ItemStack wanted) {
      return requestIngredients(colony, destination, candidates, wanted, null, null);
   }

   private static String requestIngredients(
      IColony colony, IBuilding destination, List<ItemStack> candidates, ItemStack wanted, BooleanSupplier current, Runnable requested
   ) {
      return requestIngredients(colony, destination, candidates, wanted, current, requested, false);
   }

   private static String requestKitchenInput(IColony colony, IBuilding destination, ItemStack input, ItemStack product) {
      return requestIngredients(colony, destination, List.of(input), product, null, null, true);
   }

   // An unresolved token cannot safely be distinguished from a pending match.
   private static boolean deliveryPending(IColony colony, IBuilding destination, ItemStack ingredient) {
      var open = destination.getOpenRequestsByRequestableType();
      var manager = colony.getRequestManager();
      int examined = 0;
      for (var type : List.of(STACK_LIST, STACK)) {
         for (var token : open.getOrDefault(type, List.of())) {
            if (++examined > 512 || token == null) { return true; }
            var request = manager.getRequestForToken(token);
            if (request == null || !token.equals(request.getId())) { return true; }
            if (ProvidenceSweep.CLOSED.contains(request.getState())) { continue; }
            if (type.equals(STACK_LIST)) {
               if (!(request.getRequest() instanceof StackList list) || list.matches(ingredient)) { return true; }
            } else if (!(request.getRequest() instanceof Stack stack) || stack.matches(ingredient)) { return true; }
         }
      }
      return false;
   }

   private record LiveIngredient(IToken<?> token, BlockPos owner, HutOrderGraph.Edge edge) {}

   // Observe only. A label alone cannot prove ownership of a native root.
   // On an incomplete snapshot preserve the old one-request-at-a-time hold.
   private static List<LiveIngredient> liveIngredients(IColony colony) {
      var sites = colony.getServerBuildingManager().getBuildings().values();
      if (sites.size() > 512 || !(colony.getWorld() instanceof ServerLevel level)) { return null; }
      var manager = colony.getRequestManager();
      var live = new ArrayList<LiveIngredient>();
      int examined = 0;
      for (var site : sites) {
         if (!supplyBuilding(site)) { continue; }
         for (var token : site.getOpenRequestsByRequestableType().getOrDefault(STACK_LIST, List.of())) {
            if (++examined > 512 || token == null) { return null; }
            var root = manager.getRequestForToken(token);
            if (root == null || !token.equals(root.getId())) { return null; }
            if (ProvidenceSweep.CLOSED.contains(root.getState())) { continue; }
            if (!(root.getRequest() instanceof StackList prior)) { return null; }
            String description = prior.getDescription();
            if (description == null || !description.startsWith(PREFIX)) { continue; }
            if (live.size() >= HutOrderGraph.MAX_OPEN || !ingredientRequestDescription(description)
                  || prior.getStacks().size() != 1 || !SupplyAcquisitions.plain(prior.getStacks().getFirst())
                  || !level.isLoaded(site.getID()) || DashboardSiteSettings.protectedBuilding(colony, site.getID())
                  || site instanceof BuildingBuilder builder && builder.getManualMode()
                  || !ColonyLogistics.isOpen(root.getState()) || !site.isBuilt() || site.isDeconstructed()
                  || !site.getLocation().equals(root.getRequester().getLocation())
                  || !level.mayInteract(HutPlacement.owner(colony, level), site.getID())
                  || site.getOpenRequests(-1).size() > 512 || !ReservedWarehouseStock.isHutSupply(root, site)) { return null; }
            String product = description.substring(PREFIX.length());
            if (!BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(product))) { return null; }
            String input = BuiltInRegistries.ITEM.getKey(prior.getStacks().getFirst().getItem()).toString();
            live.add(new LiveIngredient(token, site.getID(), new HutOrderGraph.Edge(product, input)));
         }
      }
      return List.copyOf(live);
   }

   private static boolean upstreamAllowed(IColony colony, IBuilding destination) {
      return colony.getWorld() instanceof ServerLevel level && level.getServer().isSameThread()
            && colony.getServerBuildingManager().getBuilding(destination.getID()) == destination
            && destination.isBuilt() && !destination.isDeconstructed() && level.isLoaded(destination.getID())
            && supplyBuilding(destination) && level.mayInteract(HutPlacement.owner(colony, level), destination.getID())
            && !(destination instanceof BuildingBuilder builder && builder.getManualMode())
            && !DashboardSiteSettings.protectedBuilding(colony, destination.getID())
            && allowed(colony, level, destination.getID(), null, ProtectedZones.footprintsFor(colony))
            && AutopilotConfig.masterOn() && AutopilotConfig.hutProcurement(colony)
            && AutopilotConfig.productionPlanning(colony) && AdaptiveDevelopment.enabled(colony)
            && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
            && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
            && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
            && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK);
   }

   private static String requestIngredients(
      IColony colony, IBuilding destination, List<ItemStack> candidates, ItemStack wanted, BooleanSupplier current, Runnable requested,
      boolean kitchen
   ) {
      // permits() alone accepts the disabled Governor's legacy path. An
      // explicit spending veto still applies to each new physical request.
      if (!GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)
            || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO) {
         return "waiting for automatic hut spending authority";
      }
      if (ResearchSupplyRequests.hasWarehouseCourier(colony) && destination.getBuildingLevel() > 0) {
         var live = liveIngredients(colony);
         String hold = "waiting for the existing native hut ingredient delivery";
         if (live == null || candidates.isEmpty() || candidates.size() > 64) { return hold + " (incomplete review)"; }
         boolean nested = !live.isEmpty();
         if (nested && (!upstreamAllowed(colony, destination) || !SupplyAcquisitions.plain(wanted))) { return hold; }
         var edges = live.stream().map(LiveIngredient::edge).toList();
         String product = BuiltInRegistries.ITEM.getKey(wanted.getItem()).toString();
         String implied = kitchen && wanted.is(Items.FURNACE) ? "minecraft:charcoal" : null;
         String reason = null;
         String conflict = null;
         boolean refreshed = false;
         for (ItemStack ingredient : candidates) {
            if (nested && !SupplyAcquisitions.plain(ingredient)) { continue; }
            var proposed = new HutOrderGraph.Edge(product, BuiltInRegistries.ITEM.getKey(ingredient.getItem()).toString());
            var decision = HutOrderGraph.assess(edges, proposed, implied);
            if (decision != HutOrderGraph.Decision.ORDINARY && decision != HutOrderGraph.Decision.STOCK_ONLY) {
               if (decision == HutOrderGraph.Decision.CYCLE) { conflict = " · cycle through " + proposed.input() + " for " + product; }
               continue;
            }
            if (deliveryPending(colony, destination, ingredient)) {
               return "waiting for an existing native delivery of " + ingredientName(ingredient);
            }

            if (nested && !refreshed) {
               if (!economy.refreshHutCommitments(colony)) { return hold + " (incomplete reservations)"; }
               refreshed = true;
            }
            ColonyEconomy.ResearchSupply supply = economy.prepareResearch(colony, List.of(ingredient.copyWithCount(1)), ingredient.getCount(), nested);
            reason = supply.detail();
            ResearchSupplyRequests.RequestPlan plan = supply.request();
            if (supply.actionable() && plan.limit() > 0 && !plan.options().isEmpty()) {
               int receiving = ResearchSupplyRequests.freeRackSpace(colony, destination, ingredient, plan.limit());
               if (receiving <= 0) {
                  return "waiting for room in the ingredient destination racks";
               }

               if (current != null && !current.getAsBoolean()) {
                  return "the approved preflight material or its eligible crafting station changed";
               }

               if (!GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)
                     || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO) {
                  return "waiting for automatic hut spending authority";
               }
               if (nested && (!upstreamAllowed(colony, destination) || !live.equals(liveIngredients(colony))
                     || deliveryPending(colony, destination, ingredient)
                     || plan.options().size() != 1 || !ItemStack.isSameItemSameComponents(plan.options().getFirst(), ingredient)
                     || receiving < ingredient.getCount())) { return hold + " (changed or partially funded prerequisite)"; }

               destination.createRequest(
                  new StackList(
                     plan.options(),
                     true,
                     true,
                     false,
                     ItemStack.EMPTY,
                     "Autopilot hut ingredients / " + BuiltInRegistries.ITEM.getKey(wanted.getItem()),
                     receiving,
                     1,
                     plan.leaveBehind()
                  ),
                  true
               );
               stockChanged(colony);
               if (requested != null) {
                  requested.run();
               }

               return "requested " + ingredientName(ingredient.copyWithCount(receiving)) + " for the hut through MineColonies";
            }
         }

         if (reason == null && (nested || conflict != null)) { return hold + (conflict == null ? "" : conflict); }
         return "waiting for " + ingredientName(candidates.getFirst()) + (reason == null ? "" : " · " + reason);
      } else {
         return "hut ingredients need " + ingredientName(candidates.getFirst()) + " in an authorized rack or a working Warehouse and Courier";
      }
   }

   static String recoverFoodGrain(IColony colony, ServerLevel level, IBuilding hall, AbstractEntityCitizen worker) {
      ICitizenData person = worker.getCitizenData();
      IBuilding supplier = person.getWorkBuilding();
      boolean farm = supplier instanceof BuildingFarmer && person.getJob() instanceof JobFarmer;
      if ((farm || !(person.getSaturation() >= 8.0))
         && !onDelivery(worker)
         && withoutWarehouse(colony)
         && hall != null
         && level.isLoaded(hall.getID())
         && !DashboardSiteSettings.protectedBuilding(colony, hall.getID())) {
         List<SiteSelector.Footprint> zones = ProtectedZones.footprintsFor(colony);
         FakePlayer owner = HutPlacement.owner(colony, level);
         if (!allowed(colony, level, hall.getID(), null, zones)
            || !level.mayInteract(owner, hall.getID())
            || !colony.getPermissions().hasPermission(owner, Action.OPEN_CONTAINER)) {
            return null;
         }

         if (FoundingTimber.carrying(worker)) {
            return FoundingTimber.cargo(worker).is(Items.WHEAT) && level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack
               ? FoundingTimber.gather(colony, level, hall, rack, worker, FoundingTimber.Raw.TIMBER)
               : null;
         }

         if ((farm || supplier instanceof BuildingLumberjack)
            && supplier.getColony() == colony
            && supplier.getAllAssignedCitizen().contains(person)
            && !supplier.isDeconstructed()
            && supplier.getBuildingLevel() >= 1
            && level.isLoaded(supplier.getID())
            && !DashboardSiteSettings.protectedBuilding(colony, supplier.getID())
            && allowed(colony, level, supplier.getID(), null, zones)) {
            int bread = EmergencySupplies.count(hall, s -> s.is(Items.BREAD));
            int wheat = EmergencySupplies.count(hall, s -> s.is(Items.WHEAT));
            if (farm
               ? bread < Math.max(2, colony.getCitizenManager().getCurrentCitizenCount()) && wheat < 12
               : bread <= 0 && wheat < 3 && inReach(level, worker, supplier.getID())) {
               if (farm) {
                  String carried = recoverCarriedFoodGrain(colony, level, hall, supplier, worker, bread, wheat);
                  if (carried != null) {
                     return carried;
                  }
               }

               ArrayList<ItemStorage> retained = new ArrayList<>();
               Stream<BlockPos> storage = farm
                  ? Stream.concat(Stream.of(supplier.getID()), supplier.getContainers().stream().sorted()).distinct()
                  : Stream.of(supplier.getID());

               for (BlockPos pos : storage.limit(12L).toList()) {
                  if (level.isLoaded(pos)
                     && allowed(colony, level, pos, null, zones)
                     && level.mayInteract(owner, pos)
                     && !DashboardSiteSettings.protectedBuilding(colony, pos)
                     && level.getBlockEntity(pos) instanceof TileEntityRack rack) {
                     String action = collectFromRack(
                        colony, level, worker, List.of(new ItemStack(Items.WHEAT, 12)), Set.of(), false, false, false, supplier, rack, retained, null
                     );
                     if (action != null) {
                        if (action.startsWith("walking")) {
                           FoundingFood.markMealSupplyTrip(worker);
                        }

                        return action;
                     }
                  }
               }

               return null;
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

   private static String recoverCarriedFoodGrain(
      IColony colony, ServerLevel level, IBuilding hall, IBuilding farm, AbstractEntityCitizen worker, int bread, int wheat
   ) {
      if (bread <= 0
         && wheat < 3
         && !(worker.getCitizenData().getSaturation() >= 8.0)
         && AutopilotConfig.hutProcurement(colony)
         && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
         && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
         && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
         && !FoundingTimber.dryCargoReturnPending(worker)
         && !FoundingFood.ownsMovement(worker)
         && ProviderMilitary.changeHold(worker.getCitizenData(), MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, hall.getID()) == null
         && level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack) {
         InventoryCitizen var15 = worker.getCitizenData().getInventory();
         ArrayList retained = new ArrayList();
         ItemStack sample = ItemStack.EMPTY;
         int available = 0;

         for (int missing = 0; missing < var15.getSlots(); missing++) {
            ItemStack stack = var15.getStackInSlot(missing);
            if (!stack.isEmpty()) {
               int surplus = EntityAIWorkDeliveryman.workerRequiresItem(farm, stack, retained);
               if (stack.is(Items.WHEAT)) {
                  if (!sample.isEmpty() && !ItemStack.isSameItemSameComponents(sample, stack) || !nativeOutputRequests(farm, stack).isEmpty()) {
                     return null;
                  }

                  sample = stack.copyWithCount(1);
                  available += Math.max(0, Math.min(stack.getCount(), surplus));
               }
            }
         }

         int missing = 3 - wheat;
         if (!sample.isEmpty() && available >= missing) {
            ItemStack cargo = sample.copyWithCount(Math.min(12 - wheat, available));
            int fits = cargo.getCount() - ItemHandlerHelper.insertItemStacked(rack.getInventory(), cargo, true).getCount();
            if (fits < missing) {
               return null;
            }

            FoundingTimber.markCollectedSupply(worker, cargo.copyWithCount(fits));
            return FoundingTimber.gather(colony, level, hall, rack, worker, FoundingTimber.Raw.TIMBER);
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   static int exportableFoundingGrain(AbstractEntityCitizen worker, ItemStack sample) {
      ICitizenData person = worker.getCitizenData();
      IBuilding workplace = person.getWorkBuilding();
      if ((person.getJob() == null || workplace != null && workplace.getAllAssignedCitizen().contains(person))
         && (workplace == null || workplace.getColony() == person.getColony() && nativeOutputRequests(workplace, sample).isEmpty())) {
         ArrayList<ItemStorage> retained = new ArrayList<>();
         InventoryCitizen bag = person.getInventory();
         int available = 0;

         for (int slot = 0; slot < bag.getSlots(); slot++) {
            ItemStack stack = bag.getStackInSlot(slot);
            if (!stack.isEmpty()) {
               int surplus = workplace == null ? stack.getCount() : EntityAIWorkDeliveryman.workerRequiresItem(workplace, stack, retained);
               if (ItemStack.isSameItemSameComponents(stack, sample)) {
                  available += Math.max(0, Math.min(stack.getCount(), surplus));
               }
            }
         }

         return available;
      } else {
         return 0;
      }
   }

    private static String collectSpecialistOutput(IColony colony,ServerLevel level,AbstractEntityCitizen helper,List<ItemStack> needs,java.util.Set<Item> boards,boolean cobble,boolean coal,boolean diorite){
        return collectSpecialistOutput(colony,level,helper,needs,boards,cobble,coal,diorite,null);
    }

   static String collectSpecialistOutput(
      IColony colony,
      ServerLevel level,
      AbstractEntityCitizen helper,
      List<ItemStack> needs,
      Set<Item> boards,
      boolean cobble,
      boolean coal,
      boolean diorite,
      IBuilding requestingBuilder
   ) {
      if (!onDelivery(helper) && !FoundingTimber.carrying(helper)) {
         List<SiteSelector.Footprint> zones = ProtectedZones.footprintsFor(colony);

         for (IBuilding supplier : colony.getServerBuildingManager().getBuildings().values()) {
            boolean ownBuilder = supplier instanceof BuildingBuilder && (supplier == requestingBuilder || withoutWarehouse(colony));
            if ((
                  ownBuilder
                     || supplier instanceof BuildingLumberjack
                     || supplier instanceof BuildingMiner
                     || supplier instanceof BuildingCowboy
                     || supplier instanceof BuildingRabbitHutch
               )
               && supplier.getBuildingLevel() >= 1
               && !supplier.isDeconstructed()
               && level.isLoaded(supplier.getID())
               && !DashboardSiteSettings.protectedBuilding(colony, supplier.getID())
               && allowed(colony, level, supplier.getID(), null, zones)) {
               ArrayList<ItemStorage> retained = new ArrayList<>();
               Stream<BlockPos> storage = Stream.concat(Stream.of(supplier.getID()), supplier.getContainers().stream().sorted()).distinct();

               for (BlockPos pos : storage.limit(12L).toList()) {
                  if (level.isLoaded(pos) && allowed(colony, level, pos, null, zones) && level.getBlockEntity(pos) instanceof TileEntityRack rack) {
                     String result = collectFromRack(colony, level, helper, needs, boards, cobble, coal, diorite, supplier, rack, retained, requestingBuilder);
                     if (result != null) {
                        return result;
                     }
                  }
               }
            }
         }

         return null;
      } else {
         return null;
      }
   }

   private static String collectFromRack(
      IColony colony,
      ServerLevel level,
      AbstractEntityCitizen helper,
      List<ItemStack> needs,
      Set<Item> boards,
      boolean cobble,
      boolean coal,
      boolean diorite,
      IBuilding supplier,
      TileEntityRack rack,
      List<ItemStorage> retained,
      IBuilding requestingBuilder
   ) {
      IItemHandlerModifiable inv = rack.getInventory();
      InventoryCitizen bag = helper.getCitizenData().getInventory();

      for (int slot = 0; slot < inv.getSlots(); slot++) {
         ItemStack stored = inv.getStackInSlot(slot);
         if (!stored.isEmpty()) {
            List<IRequest<?>> promised = nativeOutputRequests(supplier, stored);
            if (!promised.isEmpty()) {
               String action = collectNativeOutput(colony, level, helper, needs, supplier, rack, requestingBuilder, promised);
               if (action != null) {
                  return action;
               }
            } else {
               int surplus = EntityAIWorkDeliveryman.workerRequiresItem(supplier, stored, retained);
               if (surplus > 0) {
                  ItemStack sample = inv.extractItem(slot, 1, true);
                  boolean builderStock = supplier instanceof BuildingBuilder;
                  if (supplier instanceof BuildingBuilder builder) {
                     int owed = builder.getNeededResources()
                        .values()
                        .stream()
                        .filter(line -> ItemStack.isSameItemSameComponents(line.getItemStack(), sample))
                        .mapToInt(line -> line.getAmount())
                        .sum();
                     if (owed > 0) {
                        int available = EmergencySupplies.count(builder, stackx -> ItemStack.isSameItemSameComponents(stackx, sample));
                        surplus = Math.min(surplus, available - owed);
                        if (surplus <= 0) {
                           continue;
                        }
                     }
                  }

                  boolean log = (builderStock || supplier instanceof BuildingLumberjack) && sample.is(ItemTags.LOGS);
                  boolean mined = (builderStock || supplier instanceof BuildingMiner)
                     && (
                        cobble && sample.is(Items.COBBLESTONE)
                           || coal && sample.is(Items.COAL)
                           || diorite && sample.is(Items.DIORITE)
                           || !builderStock
                              && (FoundingSmelting.smeltsInto(level, sample, Items.IRON_INGOT) || sample.is(Items.IRON_INGOT))
                              && needs.stream().anyMatch(n -> ItemStack.isSameItemSameComponents(n, sample))
                     );
                  boolean hide = supplier instanceof BuildingCowboy && sample.is(Items.LEATHER)
                     || supplier instanceof BuildingRabbitHutch && sample.is(Items.RABBIT_HIDE);
                  boolean grain = sample.is(Items.WHEAT)
                     && supplier == helper.getCitizenData().getWorkBuilding()
                     && needs.stream().anyMatch(n -> n.is(sample.getItem()));
                  if (log || mined || hide || grain) {
                     int count = builderStock
                        ? 0
                        : needs.stream().filter(n -> ItemStack.isSameItemSameComponents(n, sample)).mapToInt(ItemStack::getCount).max().orElse(0);
                     if (mined && (cobble && sample.is(Items.COBBLESTONE) || diorite && sample.is(Items.DIORITE))) {
                        count = Math.max(count, billIngredientCount(level, needs, sample));
                     }

                     if (count == 0 && mined) {
                        count = 1;
                     }

                     if (count == 0 && log && !boards.isEmpty()) {
                        CraftingInput input = CraftingInput.of(1, 1, List.of(sample));
                        Optional<RecipeHolder<CraftingRecipe>> recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
                        ItemStack output = recipe.<ItemStack>map(r -> ((CraftingRecipe)r.value()).assemble(input, level.registryAccess()))
                           .orElse(ItemStack.EMPTY);
                        if (recipe.isPresent() && !((CraftingRecipe)recipe.get().value()).isSpecial() && output.is(ItemTags.PLANKS)) {
                           ITownHall table = (ITownHall)colony.getServerBuildingManager().getTownHall();
                           boolean conversion = AutopilotConfig.get(colony, AutopilotConfig.CITIZEN_WOOD_CONVERSION)
                              && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
                              && !staffedSupplier(colony, level, BuildingSawmill.class);

                           for (Item board : boards) {
                              ItemStack target = new ItemStack(board);
                              boolean exact = ItemStack.isSameItemSameComponents(output, target);
                              int produced = exact ? 1 : (conversion ? CitizenWoodConversion.foundingOutputPerInput(level, output, target) : 0);
                              if (produced > 0) {
                                 int wanted = needs.stream()
                                    .filter(n -> ItemStack.isSameItemSameComponents(n, target))
                                    .mapToInt(ItemStack::getCount)
                                    .max()
                                    .orElse(1);
                                 wanted = Math.max(wanted, billIngredientCount(level, needs, target));
                                 if (table != null) {
                                    wanted = Math.max(0, wanted - EmergencySupplies.count(table, s -> ItemStack.isSameItemSameComponents(s, target)));
                                 }

                                 int planks = Math.ceilDiv(wanted, produced);
                                 if (!exact && table != null) {
                                    int reserved = needs.stream()
                                       .filter(n -> ItemStack.isSameItemSameComponents(n, output))
                                       .mapToInt(ItemStack::getCount)
                                       .max()
                                       .orElse(0);
                                    reserved = Math.max(reserved, billIngredientCount(level, needs, output));
                                    int spare = Math.max(0, EmergencySupplies.count(table, s -> ItemStack.isSameItemSameComponents(s, output)) - reserved);
                                    planks = Math.max(0, planks - spare);
                                 }

                                 count = Math.max(count, Math.ceilDiv(planks, output.getCount()));
                              }
                           }
                        }
                     }

                     if (log
                        && AutopilotConfig.get(colony, AutopilotConfig.CITIZEN_WOOD_CONVERSION)
                        && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
                        && !staffedSupplier(colony, level, BuildingSawmill.class)) {
                        for (ItemStack wanted : needs) {
                           if (wanted.is(ItemTags.LOGS) && !wanted.is(sample.getItem())) {
                              int produced = CitizenWoodConversion.foundingOutputPerInput(level, sample, wanted);
                              if (produced > 0) {
                                 ITownHall table = (ITownHall)colony.getServerBuildingManager().getTownHall();
                                 int owed = Math.max(
                                    0,
                                    wanted.getCount()
                                       - (table == null ? 0 : EmergencySupplies.count(table, s -> ItemStack.isSameItemSameComponents(s, wanted)))
                                 );
                                 count = Math.max(count, Math.ceilDiv(owed, produced));
                              }
                           }
                        }
                     }

                     ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
                     if (hall != null) {
                        count -= EmergencySupplies.count(hall, s -> ItemStack.isSameItemSameComponents(s, sample));
                     }

                     if (count > 0) {
                        ItemStack stack = inv.extractItem(slot, Math.min(surplus, Math.min(16, count)), true);
                        if (ItemHandlerHelper.insertItemStacked(bag, stack, true).isEmpty()) {
                           if (!FoundingFood.approachSupplyRack(level, helper, rack.getBlockPos())) {
                              return "walking to collect " + sample.getHoverName().getString() + " from " + supplier.getBuildingDisplayName();
                           }

                           ItemStack actual = inv.extractItem(slot, stack.getCount(), false);
                           if (!actual.isEmpty()) {
                              ItemStack excess = ItemHandlerHelper.insertItemStacked(bag, actual.copy(), false);
                              int moved = actual.getCount() - excess.getCount();
                              if (!excess.isEmpty()) {
                                 ItemStack rest = inv.insertItem(slot, excess, false);
                                 if (!rest.isEmpty()) {
                                    Block.popResource(level, rack.getBlockPos(), rest);
                                 }
                              }

                              if (moved != 0) {
                                 FoundingTimber.markCollectedSupply(helper, actual.copyWithCount(moved));
                                 rack.setChanged();
                                 stockChanged(colony);
                                 return "collected " + moved + " " + actual.getHoverName().getString() + " from " + supplier.getBuildingDisplayName();
                              }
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

   private static List<IRequest<?>> nativeOutputRequests(IBuilding supplier, ItemStack sample) {
      ArrayList<IRequest<?>> result = new ArrayList<>();
      if (!(supplier.getColony().getRequestManager() instanceof IStandardRequestManager manager)) {
         return result;
      } else {
         UnmodifiableIterator var10 = supplier.getResolvers().iterator();

         while (var10.hasNext()) {
            IRequestResolver<?> resolver = (IRequestResolver<?>)var10.next();

            for (IRequest<?> request : manager.getRequestHandler().getRequestsMadeByRequester(resolver)) {
               if (request.getRequest() instanceof Delivery delivery
                  && ColonyLogistics.isOpen(request.getState())
                  && request.hasParent()
                  && delivery.getStart().equals(supplier.getLocation())
                  && !delivery.getStack().isEmpty()
                  && ItemStack.isSameItemSameComponents(delivery.getStack(), sample)) {
                  IRequest<?> production = manager.getRequestForToken(request.getParent());
                  if (production != null
                     && production.getRequest() instanceof PublicCrafting
                     && production.getState() == RequestState.FOLLOWUP_IN_PROGRESS
                     && production.getChildren().contains(request.getId())
                     && production.getDeliveries()
                           .stream()
                           .filter(stack -> ItemStack.isSameItemSameComponents(stack, sample))
                           .mapToInt(ItemStack::getCount)
                           .sum()
                        >= delivery.getStack().getCount()) {
                     result.add(request);
                  }
               }
            }
         }

         return result;
      }
   }

   private static String collectNativeOutput(
      IColony colony,
      ServerLevel level,
      AbstractEntityCitizen helper,
      List<ItemStack> needs,
      IBuilding supplier,
      TileEntityRack rack,
      IBuilding requestingBuilder,
      List<IRequest<?>> promised
   ) {
      if (withoutWarehouse(colony)
         && requestingBuilder instanceof BuildingBuilder builder
         && builder.hasWorkOrder()
         && !DashboardSiteSettings.protectedBuilding(colony, builder.getID())
         && !DashboardSiteSettings.protectedBuilding(colony, builder.getWorkOrder().getLocation())
         && allowed(colony, level, builder.getID(), null, ProtectedZones.footprintsFor(colony))
         && level.getBlockEntity(supplier.getID()) instanceof TileEntityRack source) {
         for (IRequest<?> request : promised) {
            Delivery delivery = (Delivery)request.getRequest();
            ItemStack stack = delivery.getStack();
            String token = request.getId().getIdentifier().toString();
            if (request.getState() == RequestState.IN_PROGRESS
               && unassignedToCourier(colony, request.getId())
               && delivery.getTarget().equals(builder.getLocation())
               && stack.getCount() <= stack.getMaxStackSize()
               && !needs.stream().noneMatch(need -> ItemStack.isSameItemSameComponents(need, stack))
               && !source.getPersistentData().getCompound("colonyautopilot:founding_native_delivery_owners").contains(token)) {
               InventoryCitizen bag = helper.getCitizenData().getInventory();
               IItemHandlerModifiable inv = rack.getInventory();
               int available = IntStream.range(0, inv.getSlots())
                  .<ItemStack>mapToObj(inv::getStackInSlot)
                  .filter(held -> ItemStack.isSameItemSameComponents(held, stack))
                  .mapToInt(ItemStack::getCount)
                  .sum();
               if (available >= stack.getCount() && deliveryRoom(bag, stack) >= stack.getCount()) {
                  boolean room = Stream.concat(Stream.of(builder.getID()), builder.getContainers().stream())
                     .distinct()
                     .limit(12L)
                     .anyMatch(
                        at -> level.isLoaded(at)
                           && allowed(colony, level, at, null, ProtectedZones.footprintsFor(colony))
                           && level.getBlockEntity(at) instanceof TileEntityRack target
                           && deliveryRoom(target.getInventory(), stack) >= stack.getCount()
                     );
                  if (room) {
                     if (!FoundingFood.approachSupplyRack(level, helper, rack.getBlockPos())) {
                        return "walking to collect requested native output";
                     }

                     int left = stack.getCount();

                     for (int slot = 0; slot < inv.getSlots() && left > 0; slot++) {
                        if (ItemStack.isSameItemSameComponents(inv.getStackInSlot(slot), stack)) {
                           left -= inv.extractItem(slot, left, false).getCount();
                        }
                     }

                     ItemStack paid = stack.copyWithCount(stack.getCount() - left);
                     ItemStack excess = ItemHandlerHelper.insertItemStacked(bag, paid.copy(), false);
                     if (left == 0 && excess.isEmpty()) {
                        CompoundTag parcel = new CompoundTag();
                        parcel.putLong("destination", builder.getID().asLong());
                        parcel.putInt("order", builder.getWorkOrder().getID());
                        parcel.put("stack", paid.save(level.registryAccess()));
                        parcel.put("nativeStack", paid.save(level.registryAccess()));
                        parcel.putString("nativeDelivery", token);
                        parcel.putString("nativeProduction", request.getParent().getIdentifier().toString());
                        parcel.putLong("nativeSource", supplier.getID().asLong());
                        helper.getPersistentData().put("colonyautopilot:first_builder_parcel", parcel);
                        CompoundTag owners = source.getPersistentData().getCompound("colonyautopilot:founding_native_delivery_owners");
                        owners.putUUID(token, helper.getUUID());
                        source.getPersistentData().put("colonyautopilot:founding_native_delivery_owners", owners);
                        source.setChanged();
                        rack.setChanged();
                        stockChanged(colony);
                        return "collected " + ingredientName(paid) + " for its original native Delivery to the Builder";
                     }

                     int returned = paid.getCount() - excess.getCount();
                     int restored = excess.getCount();

                     for (int slot = 0; slot < bag.getSlots() && returned > 0; slot++) {
                        if (ItemStack.isSameItemSameComponents(bag.getStackInSlot(slot), stack)) {
                           int recovered = bag.extractItem(slot, returned, false).getCount();
                           returned -= recovered;
                           restored += recovered;
                        }
                     }

                     ItemStack remainder = ItemHandlerHelper.insertItemStacked(inv, paid.copyWithCount(restored), false);
                     if (!remainder.isEmpty()) {
                        Block.popResource(level, rack.getBlockPos(), remainder);
                     }

                     rack.setChanged();
                     return "the native output pickup waits for an accepting inventory";
                  }
               }
            }
         }

         return null;
      } else {
         return null;
      }
   }

   private static IRequest<?> nativeParcelRequest(IColony colony, ServerLevel level, AbstractEntityCitizen helper, CompoundTag parcel) {
      BlockPos sourcePos = BlockPos.of(parcel.getLong("nativeSource"));
      IBuilding supplier = (IBuilding)colony.getServerBuildingManager().getBuilding(sourcePos);
      ItemStack original = ItemStack.parseOptional(level.registryAccess(), parcel.getCompound("nativeStack"));
      ItemStack remaining = ItemStack.parseOptional(level.registryAccess(), parcel.getCompound("stack"));
      String token = parcel.getString("nativeDelivery");
      return supplier != null
            && !original.isEmpty()
            && ItemStack.isSameItemSameComponents(original, remaining)
            && parcel.getInt("nativeReceived") == 0
            && remaining.getCount() == original.getCount()
            && level.getBlockEntity(sourcePos) instanceof TileEntityRack source
            && source.getPersistentData().getCompound("colonyautopilot:founding_native_delivery_owners").hasUUID(token)
            && source.getPersistentData().getCompound("colonyautopilot:founding_native_delivery_owners").getUUID(token).equals(helper.getUUID())
         ? nativeOutputRequests(supplier, original)
            .stream()
            .filter(
               request -> request.getId().getIdentifier().toString().equals(token)
                  && request.getState() == RequestState.IN_PROGRESS
                  && request.getParent().getIdentifier().toString().equals(parcel.getString("nativeProduction"))
                  && request.getRequest() instanceof Delivery delivery
                  && ItemStack.matches(delivery.getStack(), original)
                  && delivery.getTarget().getInDimensionLocation().asLong() == parcel.getLong("destination")
                  && delivery.getTarget().getDimension().equals(level.dimension())
            )
            .findFirst()
            .orElse(null)
         : null;
   }

   private static void clearNativeDeliveryOwner(ServerLevel level, AbstractEntityCitizen helper, CompoundTag parcel) {
      if (parcel.contains("nativeDelivery") && level.getBlockEntity(BlockPos.of(parcel.getLong("nativeSource"))) instanceof TileEntityRack source) {
         CompoundTag var6 = source.getPersistentData().getCompound("colonyautopilot:founding_native_delivery_owners");
         String token = parcel.getString("nativeDelivery");
         if (var6.hasUUID(token) && var6.getUUID(token).equals(helper.getUUID())) {
            var6.remove(token);
            source.setChanged();
         }
      }
   }

    static boolean foundingSmelterNeeded(IColony colony,ServerLevel level){
        return !staffedSupplier(colony,level,com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery.class);
    }

   private static String supplyBlockingBuilderTool(
      IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, BuildingBuilder builder, AbstractEntityCitizen helper
   ) {
      if (withoutWarehouse(colony)
         && operatingOrderCurrent(colony, level, hall, rack, builder)
         && !onDelivery(helper)
         && !FoundingTimber.carrying(helper)
         && workerUnavailableReason(colony, level, null, null, helper.getCitizenData()) == null
         && mayFinishFoundingPickup(colony, level, hall, helper)) {
         IRequestManager manager = colony.getRequestManager();

         for (IToken<?> token : builder.getOpenRequestsByRequestableType().getOrDefault(TypeToken.of(Tool.class), List.of()).stream().limit(16L).toList()) {
            IRequest<?> request = manager.getRequestForToken(token);
            ICitizenData worker = (ICitizenData)builder.getCitizenForRequest(token).orElse(null);
            if (worker != null) {
               HutRecipeProcurement.BlockingBuilderTool trip = new HutRecipeProcurement.BlockingBuilderTool(
                  worker, worker.getJob(), (AbstractEntityCitizen)worker.getEntity().orElse(null), request, builder.getWorkOrder()
               );
               if (blockingBuilderToolCurrent(colony, level, hall, rack, builder, trip)) {
                  Tool tool = (Tool)request.getRequest();
                  Map<ItemStorage, Integer> available = blockingToolStock(colony, hall, rack, builder, request);
                  if (available != null) {
                     IItemHandlerModifiable inventory = rack.getInventory();
                     InventoryCitizen bag = helper.getCitizenData().getInventory();

                     for (int slot = 0; slot < inventory.getSlots(); slot++) {
                        ItemStack item = inventory.extractItem(slot, 1, true);
                        if (!item.isEmpty()
                           && usableRequestedTool(colony, tool, item)
                           && available.getOrDefault(key(item), 0) >= 1
                           && ItemHandlerHelper.insertItemStacked(bag, item, true).isEmpty()) {
                           if (!FoundingFood.approachFoundingTask(level, helper, hall.getID())) {
                              return "walking to collect the Builder's blocking tool";
                           }

                           if (blockingBuilderToolCurrent(colony, level, hall, rack, builder, trip)
                              && available.equals(blockingToolStock(colony, hall, rack, builder, request))
                              && mayFinishFoundingPickup(colony, level, hall, helper)) {
                              ItemStack paid = inventory.extractItem(slot, 1, false);
                              ItemStack excess = ItemHandlerHelper.insertItemStacked(bag, paid, false);
                              if (!excess.isEmpty()) {
                                 Block.popResource(level, hall.getID(), excess);
                              }

                              if (paid.getCount() > excess.getCount() && helper.getCitizenData() != worker) {
                                 CompoundTag parcel = new CompoundTag();
                                 parcel.putLong("destination", builder.getID().asLong());
                                 parcel.putInt("order", trip.order().getID());
                                 parcel.put("stack", paid.copyWithCount(1).save(level.registryAccess()));
                                 parcel.putString("blockingTool", token.getIdentifier().toString());
                                 parcel.putInt("toolWorker", worker.getId());
                                 parcel.putUUID("toolWorkerUuid", worker.getUUID());
                                 parcel.putString("toolJob", trip.job().getJobRegistryEntry().getKey().toString());
                                 parcel.putLong("toolProject", trip.order().getLocation().asLong());
                                 parcel.putLong("toolHall", hall.getID().asLong());
                                 parcel.putUUID("toolCarrier", helper.getUUID());
                                 IJob<?> carrierJob = helper.getCitizenData().getJob();
                                 IBuilding carrierPlace = helper.getCitizenData().getWorkBuilding();
                                 parcel.putString("toolCarrierJob", carrierJob == null ? "" : carrierJob.getJobRegistryEntry().getKey().toString());
                                 if (carrierPlace != null) {
                                    parcel.putLong("toolCarrierPlace", carrierPlace.getID().asLong());
                                 }

                                 helper.getPersistentData().put("colonyautopilot:first_builder_parcel", parcel);
                              }

                              rack.setChanged();
                              stockChanged(colony);
                              return "collected " + ingredientName(paid) + " for the Builder's blocking native request";
                           }

                           return null;
                        }
                     }

                     HutRecipeProcurement.Trial trial = new HutRecipeProcurement.Trial(inventory, available);
                     HutRecipeProcurement.Step step = null;

                     for (Item item : List.of(
                        Items.WOODEN_SHOVEL,
                        Items.WOODEN_PICKAXE,
                        Items.WOODEN_AXE,
                        Items.WOODEN_HOE,
                        Items.STONE_SHOVEL,
                        Items.STONE_PICKAXE,
                        Items.STONE_AXE,
                        Items.STONE_HOE
                     )) {
                        ItemStack wanted = new ItemStack(item);
                        if (usableRequestedTool(colony, tool, wanted)) {
                           HutRecipeProcurement.Trial plan = new HutRecipeProcurement.Search(level).ensure(trial, wanted, new HashSet<>(), 0);
                           if (plan != null && !plan.steps.isEmpty()) {
                              step = plan.steps.getFirst();
                              break;
                           }
                        }
                     }

                     if (step != null) {
                        HutRecipeProcurement.Station station = station(colony, level, hall, rack, null, ProtectedZones.footprintsFor(colony));
                        if (station == null) {
                           return null;
                        }

                        if (!inReach(level, helper, station.table()) || !inReach(level, helper, hall.getID())) {
                           BlockPos stand = workingStand(level, helper, station);
                           if (stand == null) {
                              return "waiting for a reachable worktable for the Builder's blocking tool";
                           }

                           FoundingFood.walkToStand(level, helper, stand);
                           return "walking to craft the Builder's blocking tool";
                        }

                        if (blockingBuilderToolCurrent(colony, level, hall, rack, builder, trip)
                           && available.equals(blockingToolStock(colony, hall, rack, builder, request))
                           && mayFinishFoundingPickup(colony, level, hall, helper)
                           && trial.commit(inventory, step)) {
                           ItemStack made = step.result();
                           recordFoundingTool(rack, made);

                           rack.setChanged();
                           helper.swing(InteractionHand.MAIN_HAND);
                           stockChanged(colony);
                           return "crafted " + ingredientName(made) + " for the Builder's blocking native request";
                        }
                     }
                  }
               }
            }
         }

         return null;
      } else {
         return null;
      }
   }

    private static boolean usableRequestedTool(IColony colony,Tool tool,ItemStack item){
        return !item.isEmpty() && tool.matches(item) && ToolProgression.allows(colony,item)
            && (!item.isDamageableItem() || item.getDamageValue()<item.getMaxDamage());
    }

   private static boolean blockingBuilderToolCurrent(
      IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, BuildingBuilder builder, HutRecipeProcurement.BlockingBuilderTool trip
   ) {
      ICitizenData worker = trip.worker();
      IRequest<?> request = trip.request();
      IRequestManager manager = colony.getRequestManager();
      return withoutWarehouse(colony)
            && operatingOrderCurrent(colony, level, hall, rack, builder)
            && builder.getWorkOrder() == trip.order()
            && worker.getJob() == trip.job()
            && trip.job() != null
            && worker.getWorkBuilding() == builder
            && builder.getAllAssignedCitizen().contains(worker)
            && !worker.isPaused()
            && !WorkforceDirector.protectedEmployment(colony, worker)
            && !CareerDirector.training(worker)
            && trip.entity() != null
            && worker.getEntity().orElse(null) == trip.entity()
            && trip.entity().isAlive()
            && trip.entity().level() == level
            && ProviderMilitary.changeHold(worker, MilitaryApi.CitizenOperation.ECONOMIC_WORK, trip.job().getJobRegistryEntry().getKey(), builder.getID())
               == null
            && request != null
            && request.getRequest() instanceof Tool tool
            && !tool.isArmor()
            && List.of(
                  (EquipmentTypeEntry)ModEquipmentTypes.axe.get(),
                  (EquipmentTypeEntry)ModEquipmentTypes.pickaxe.get(),
                  (EquipmentTypeEntry)ModEquipmentTypes.shovel.get(),
                  (EquipmentTypeEntry)ModEquipmentTypes.hoe.get()
               )
               .contains(tool.getEquipmentType())
            && manager.getRequestForToken(request.getId()) == request
            && ColonyLogistics.isOpen(request.getState())
            && ToolIncidents.blocking(worker, request)
            && !ToolIncidents.hasTool(worker, tool)
            && builder.getCitizenForRequest(request.getId()).orElse(null) == worker
            && !builder.getOpenRequestsOfType(worker.getId(), TypeToken.of(Tool.class)).stream().noneMatch(open -> open == request)
            && guardFallbackAssigned(colony, request)
            && request.getDeliveries().isEmpty()
            && EmergencySupplies.count(builder, item -> usableRequestedTool(colony, tool, item)) <= 0
         ? request.getChildren()
            .stream()
            .<IRequest>map(manager::getRequestForToken)
            .noneMatch(child -> child == null || !guardReservationReleased((IRequest<?>)child))
         : false;
   }

    @SuppressWarnings("unchecked")
    private static Map<ItemStorage,Integer> blockingToolStock(IColony colony,IBuilding hall,TileEntityRack rack,
        BuildingBuilder builder,IRequest<?> own){
        if(!(colony.getRequestManager() instanceof com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager manager)){return null;}
        var requests=manager.getRequestIdentitiesDataStore().getIdentities().values();
        var buildings=colony.getServerBuildingManager().getBuildings().values();
        if(requests.size()>512 || buildings.size()>128){return null;}
        var available=new HashMap<ItemStorage,Integer>();var inventory=rack.getInventory();
        for(int slot=0;slot<inventory.getSlots();slot++){
            var item=inventory.getStackInSlot(slot);if(!item.isEmpty()){available.merge(key(item),item.getCount(),Integer::sum);}
        }
        for(var building:buildings){
            var reservations=building.reservedStacksExcluding((IRequest<? extends IDeliverable>)own);
            if(reservations.size()>512){return null;}
            for(var entry:reservations.entrySet()){
                if(entry.getValue()<0){return null;}
                // Native reservation keys can use different ItemStorage match
                // flags; the actual component-exact stack owns these inputs.
                available.replaceAll((item,held)->ItemStack.isSameItemSameComponents(item.getItemStack(),entry.getKey().getItemStack())
                    ?Math.max(0,held-entry.getValue()):held);
            }
        }
        for(var request:requests){
            if(request==null){return null;}
            if(request==own || guardReservationReleased(request)){continue;}
            if(request.getDeliveries().size()>512){return null;}
            if(request.getRequest() instanceof Delivery delivery){
                if(delivery.getTarget().equals(builder.getLocation()) && ((Tool)own.getRequest()).matches(delivery.getStack())){return null;}
                if(delivery.getStart().equals(hall.getLocation())){available.put(key(delivery.getStack()),0);}
            }
            if(request.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup
                && request.getRequester().getLocation().equals(hall.getLocation())){return null;}
            for(var promised:request.getDeliveries()){if(!promised.isEmpty()){available.put(key(promised),0);}}
        }
        return available;
    }

    private static boolean blockingToolHallPermitted(IColony colony,ServerLevel level,IBuilding hall){
        return colony.getServerBuildingManager().getTownHall()==hall && !hall.isDeconstructed() && level.isLoaded(hall.getID())
            && level.getBlockEntity(hall.getID()) instanceof TileEntityRack
            && !DashboardSiteSettings.protectedBuilding(colony,hall.getID())
            && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(),Action.OPEN_CONTAINER)
            && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(),Action.RIGHTCLICK_BLOCK)
            && allowed(colony,level,hall.getID(),null,ProtectedZones.footprintsFor(colony));
    }

   private static boolean blockingToolParcelCurrent(
      IColony colony, ServerLevel level, IBuilding hall, BuildingBuilder builder, AbstractEntityCitizen helper, CompoundTag parcel, ItemStack item
   ) {
      if (blockingToolHallPermitted(colony, level, hall)
         && parcel.getLong("toolHall") == hall.getID().asLong()
         && parcel.hasUUID("toolCarrier")
         && parcel.getUUID("toolCarrier").equals(helper.getUUID())
         && builder.hasWorkOrder()
         && parcel.getInt("order") == builder.getWorkOrder().getID()
         && parcel.getLong("toolProject") == builder.getWorkOrder().getLocation().asLong()) {
         ICitizenData carrier = helper.getCitizenData();
         IJob<?> carrierJob = carrier.getJob();
         IBuilding place = carrier.getWorkBuilding();
         if (parcel.getString("toolCarrierJob").equals(carrierJob == null ? "" : carrierJob.getJobRegistryEntry().getKey().toString())
            && parcel.contains("toolCarrierPlace") == (place != null)
            && (place == null || parcel.getLong("toolCarrierPlace") == place.getID().asLong())) {
            ICitizenData worker = colony.getCitizenManager().getCivilian(parcel.getInt("toolWorker"));
            if (worker != null
               && worker.getJob() != null
               && parcel.hasUUID("toolWorkerUuid")
               && parcel.getUUID("toolWorkerUuid").equals(worker.getUUID())
               && parcel.getString("toolJob").equals(worker.getJob().getJobRegistryEntry().getKey().toString())) {
               for (IRequest<? extends Tool> request : builder.getOpenRequestsOfType(worker.getId(), TypeToken.of(Tool.class)).stream().limit(16L).toList()) {
                  if (request.getId().getIdentifier().toString().equals(parcel.getString("blockingTool"))
                     && usableRequestedTool(colony, (Tool)request.getRequest(), item)) {
                     HutRecipeProcurement.BlockingBuilderTool trip = new HutRecipeProcurement.BlockingBuilderTool(
                        worker, worker.getJob(), (AbstractEntityCitizen)worker.getEntity().orElse(null), request, builder.getWorkOrder()
                     );
                     return blockingBuilderToolCurrent(colony, level, hall, (TileEntityRack)level.getBlockEntity(hall.getID()), builder, trip);
                  }
               }

               return false;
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

   static Map<ItemStorage, Integer> foundingOperatingReserve(
      IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, BuildingBuilder builder, AbstractEntityCitizen helper, List<ItemStack> needs
   ) {
      if (operatingOrderCurrent(colony, level, hall, rack, builder) && withoutWarehouse(colony) && foundingSmelterNeeded(colony, level)) {
         List<ItemStack> bill = unpaidBuilderBill(builder);
         ItemStack input = woodStationInput(colony, level, rack, bill);
         boolean iron = bill.stream().anyMatch(product -> ironBillUnpaid(level, rack, product));
         if (input.isEmpty() && !iron) {
            return Map.of();
         }

         HutRecipeProcurement.OperatingInputs plan = new HutRecipeProcurement.OperatingInputs(level, rack.getInventory());
         if (!input.isEmpty()) {
            plan.require(input, false, new HashSet<>(), 0);
            plan.require(new ItemStack(Items.STONECUTTER), true, new HashSet<>(), 0);
         } else {
            plan.require(new ItemStack(Items.IRON_INGOT), true, new HashSet<>(), 0);
         }

         if (plan.cookingTicks > 0 && !FoundingSmelting.installed(level, hall, rack)) {
            plan.require(new ItemStack(Items.FURNACE), false, new HashSet<>(), 0);
         }

         if (plan.missing.values().stream().anyMatch(item -> FoundingSmelting.smeltsInto(level, item, Items.IRON_INGOT))
            && FoundingTimber.ironMiningTool(helper).isEmpty()) {
            plan.require(new ItemStack(Items.STONE_PICKAXE), false, new HashSet<>(), 0);
            if (FoundingTimber.pickaxe(helper).isEmpty() && plan.missing.values().stream().anyMatch(item -> item.is(Items.COBBLESTONE))) {
               plan.require(new ItemStack(Items.WOODEN_PICKAXE), false, new HashSet<>(), 0);
            }
         }

         plan.fuel();

         for (ItemStack need : needs) {
            if (need.is(ItemTags.PICKAXES) || need.is(ItemTags.AXES)) {
               plan.held.remove(key(need));
            }
         }

         return Map.copyOf(plan.held);
      } else {
         return Map.of();
      }
   }

   private static boolean operatingOrderCurrent(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, BuildingBuilder builder) {
      if (economy != null
         && AutopilotConfig.hutProcurement(colony)
         && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
         && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
         && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
         && colony.getServerBuildingManager().getTownHall() == hall
         && !hall.isDeconstructed()
         && level.isLoaded(hall.getID())
         && level.getBlockEntity(hall.getID()) == rack
         && !builder.isDeconstructed()
         && !builder.getManualMode()
         && builder.hasWorkOrder()
         && colony.getWorkManager().getWorkOrder(builder.getWorkOrder().getID()) == builder.getWorkOrder()
         && builder.getID().equals(builder.getWorkOrder().getClaimedBy())
         && builder.getWorkOrder().getWorkOrderType() == WorkOrderType.BUILD
         && builder.getWorkOrder().getTargetLevel() == 1
         && level.isLoaded(builder.getID())
         && level.getBlockEntity(builder.getID()) instanceof TileEntityRack
         && !DashboardSiteSettings.protectedBuilding(colony, hall.getID())
         && !DashboardSiteSettings.protectedBuilding(colony, builder.getID())
         && !DashboardSiteSettings.protectedBuilding(colony, builder.getWorkOrder().getLocation())) {
         FakePlayer owner = HutPlacement.owner(colony, level);
         List<SiteSelector.Footprint> plots = ProtectedZones.footprintsFor(colony);
         return colony.getPermissions().hasPermission(owner, Action.OPEN_CONTAINER)
            && colony.getPermissions().hasPermission(owner, Action.RIGHTCLICK_BLOCK)
            && colony.getPermissions().hasPermission(owner, Action.PLACE_BLOCKS)
            && colony.getPermissions().hasPermission(owner, Action.BREAK_BLOCKS)
            && allowed(colony, level, hall.getID(), null, plots)
            && allowed(colony, level, builder.getID(), null, plots);
      } else {
         return false;
      }
   }

   private static BuildingBuilder firstFoundingSupplyBuilder(IColony colony, ServerLevel level, boolean localHauling) {
      return colony.getServerBuildingManager()
         .getBuildings()
         .values()
         .stream()
         .filter(BuildingBuilder.class::isInstance)
         .map(BuildingBuilder.class::cast)
         .filter(
            b -> b.hasWorkOrder()
               && b.getWorkOrder() instanceof WorkOrderBuilding
               && !DashboardSiteSettings.protectedBuilding(colony, b.getWorkOrder().getLocation())
               && (
                  b.getWorkOrder().getWorkOrderType() == WorkOrderType.BUILD && b.getWorkOrder().getTargetLevel() == 1
                     || localHauling && FoundingArchitectCraft.eligibleBuilderOrder(colony, level, b)
               )
         )
         .min(Comparator.comparing(AbstractSchematicProvider::getID))
         .orElse(null);
   }

   private static boolean hasFoundingConstructionTurn(
      IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, List<AbstractEntityCitizen> available
   ) {
      BuildingBuilder builder = firstFoundingSupplyBuilder(colony, level, true);
      if (builder != null
         && operatingOrderCurrent(colony, level, hall, rack, builder)
         && constructionCarrier(colony, level, hall, builder, available, false) != null) {
         if (!unpaidBuilderBill(builder).isEmpty()) {
            return true;
         }

         IRequestManager manager = colony.getRequestManager();

         for (IToken<?> token : builder.getOpenRequestsByRequestableType().getOrDefault(TypeToken.of(Tool.class), List.of()).stream().limit(16L).toList()) {
            ICitizenData worker = (ICitizenData)builder.getCitizenForRequest(token).orElse(null);
            if (worker != null
               && blockingBuilderToolCurrent(
                  colony,
                  level,
                  hall,
                  rack,
                  builder,
                  new HutRecipeProcurement.BlockingBuilderTool(
                     worker, worker.getJob(), (AbstractEntityCitizen)worker.getEntity().orElse(null), manager.getRequestForToken(token), builder.getWorkOrder()
                  )
               )) {
               return true;
            }
         }

         return false;
      } else {
         return false;
      }
   }

   private static List<ItemStack> unpaidBuilderBill(BuildingBuilder builder) {
      ArrayList<ItemStack> needs = new ArrayList<>();

      for (BuildingBuilderResource line : builder.getNeededResources().values()) {
         ItemStack product = line.getItemStack();
         int local = EmergencySupplies.count(builder, item -> ItemStack.isSameItemSameComponents(item, product));
         int missing = line.getAmount() - Math.max(local, line.getAvailable()) - line.getAmountInDelivery();
         if (missing > 0) {
            needs.add(product.copyWithCount(Math.min(missing, product.getMaxStackSize())));
         }
      }

      return needs;
   }

   private static List<ItemStack> cuttingBill(ServerLevel level, List<ItemStack> needs) {
      ArrayList<ItemStack> result = new ArrayList<>(needs);

      for (ItemStack product : needs.stream().limit(32L).toList()) {
         for (RegistryRecipes.Template recipe : economy.hutTableRecipes(level, product).stream().limit(4L).toList()) {
            LinkedHashMap<Item, Integer> boards = new LinkedHashMap<>();

            for (List<ItemStack> slot : recipe.slots()) {
               if (!slot.isEmpty()) {
                  ItemStack option = slot.getFirst();
                  if (option.is(ItemTags.PLANKS) && slot.stream().allMatch(item -> item.is(option.getItem()))) {
                     boards.merge(option.getItem(), option.getCount(), Integer::sum);
                  }
               }
            }

            boards.forEach((item, count) -> result.add(new ItemStack(item, count)));
         }
      }

      return result;
   }

    private static ItemStack woodStationInput(IColony colony,ServerLevel level,TileEntityRack rack,List<ItemStack> needs){
        return AutopilotConfig.get(colony,AutopilotConfig.CITIZEN_WOOD_CONVERSION)
            && !staffedSupplier(colony,level,com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill.class)
                ?CitizenWoodConversion.foundingStationInput(level,rack,cuttingBill(level,needs)):ItemStack.EMPTY;
    }

   static FoundingTimber.Raw foundingRecipeMaterial(ServerLevel level, TileEntityRack rack, ItemStack wanted) {
      if (economy == null) {
         return null;
      } else {
         HutRecipeProcurement.OperatingInputs plan = new HutRecipeProcurement.OperatingInputs(level, rack.getInventory());
         plan.require(wanted, false, new HashSet<>(), 0);
         if (needsTimber(plan.missing.values())) {
            return FoundingTimber.Raw.TIMBER;
         } else {
            return plan.missing.values().stream().anyMatch(item -> item.is(Items.COBBLESTONE)) ? FoundingTimber.Raw.STONE : null;
         }
      }
   }

   private static void rememberWoodProspectingDemand(
      IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, BuildingBuilder builder, List<ItemStack> needs
   ) {
      if (operatingOrderCurrent(colony, level, hall, rack, builder)) {
         needs = unpaidBuilderBill(builder);
         if (!woodStationInput(colony, level, rack, needs).isEmpty() && EmergencySupplies.count(hall, item -> item.is(Items.STONECUTTER)) <= 0) {
            ListTag products = new ListTag();

            for (ItemStack product : needs.stream().limit(32L).toList()) {
               if (builder.getNeededResources().values().stream().anyMatch(line -> ItemStack.isSameItemSameComponents(line.getItemStack(), product))
                  && !woodStationInput(colony, level, rack, List.of(product)).isEmpty()) {
                  products.add(product.copyWithCount(1).save(level.registryAccess()));
               }
            }

            if (!products.isEmpty()) {
               CompoundTag demand = new CompoundTag();
               demand.putLong("hall", hall.getID().asLong());
               demand.putLong("builder", builder.getID().asLong());
               demand.putInt("order", builder.getWorkOrder().getID());
               demand.putLong("project", builder.getWorkOrder().getLocation().asLong());
               demand.putString("prerequisite", "wood_stonecutter");
               demand.put("products", products);
               rack.getPersistentData().put("colonyautopilot:founding_iron_demand", demand);
               rack.setChanged();
            }
         }
      }
   }

   private static void rememberProspectingDemand(ServerLevel level, IBuilding hall, TileEntityRack rack, BuildingBuilder builder, List<ItemStack> needs) {
      if (builder.hasWorkOrder()) {
         ListTag products = new ListTag();

         for (ItemStack product : needs.stream().limit(32L).toList()) {
            if (ironBillUnpaid(level, rack, product)
               && !builder.getNeededResources().values().stream().noneMatch(line -> ItemStack.isSameItemSameComponents(line.getItemStack(), product))) {
               products.add(product.copyWithCount(1).save(level.registryAccess()));
            }
         }

         if (!products.isEmpty()) {
            CompoundTag demand = new CompoundTag();
            demand.putLong("hall", hall.getID().asLong());
            demand.putLong("builder", builder.getID().asLong());
            demand.putInt("order", builder.getWorkOrder().getID());
            demand.putLong("project", builder.getWorkOrder().getLocation().asLong());
            demand.put("products", products);
            rack.getPersistentData().put("colonyautopilot:founding_iron_demand", demand);
            rack.setChanged();
         }
      }
   }

   static boolean prospectingDemandCurrent(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack) {
      if (economy != null
         && colony.getServerBuildingManager().getTownHall() == hall
         && !hall.isDeconstructed()
         && level.isLoaded(hall.getID())
         && level.getBlockEntity(hall.getID()) == rack
         && rack.getPersistentData().contains("colonyautopilot:founding_iron_demand")) {
         CompoundTag demand = rack.getPersistentData().getCompound("colonyautopilot:founding_iron_demand");
         if (demand.contains("hall")
            && demand.getLong("hall") == hall.getID().asLong()
            && demand.contains("builder")
            && demand.contains("order")
            && demand.contains("project")) {
            IBuilding building = (IBuilding)colony.getServerBuildingManager().getBuilding(BlockPos.of(demand.getLong("builder")));
            if (building instanceof BuildingBuilder builder
               && !builder.isDeconstructed()
               && !builder.getManualMode()
               && builder.hasWorkOrder()
               && builder.getWorkOrder().getID() == demand.getInt("order")
               && colony.getWorkManager().getWorkOrder(demand.getInt("order")) == builder.getWorkOrder()
               && builder.getID().equals(builder.getWorkOrder().getClaimedBy())
               && builder.getWorkOrder().getLocation().asLong() == demand.getLong("project")
               && level.isLoaded(builder.getID())
               && level.getBlockEntity(builder.getID()) instanceof TileEntityRack
               && !DashboardSiteSettings.protectedBuilding(colony, hall.getID())
               && !DashboardSiteSettings.protectedBuilding(colony, builder.getID())
               && !DashboardSiteSettings.protectedBuilding(colony, builder.getWorkOrder().getLocation())) {
               List<SiteSelector.Footprint> plots = ProtectedZones.footprintsFor(colony);
               FakePlayer owner = HutPlacement.owner(colony, level);
               if (colony.getPermissions().hasPermission(owner, Action.OPEN_CONTAINER)
                  && colony.getPermissions().hasPermission(owner, Action.RIGHTCLICK_BLOCK)
                  && allowed(colony, level, hall.getID(), null, plots)
                  && allowed(colony, level, builder.getID(), null, plots)
                  && EmergencySupplies.count(hall, item -> item.is(Items.IRON_INGOT) || FoundingSmelting.smeltsInto(level, item, Items.IRON_INGOT)) <= 0
                  && !FoundingSmelting.hasBatch(level, hall, rack)) {
                  ListTag products = demand.getList("products", 10);
                  if (!products.isEmpty() && products.size() <= 32) {
                     boolean woodStation = "wood_stonecutter".equals(demand.getString("prerequisite"));
                     if (!woodStation
                        || operatingOrderCurrent(colony, level, hall, rack, builder)
                           && withoutWarehouse(colony)
                           && foundingSmelterNeeded(colony, level)
                           && EmergencySupplies.count(hall, item -> item.is(Items.STONECUTTER)) <= 0) {
                        for (int index = 0; index < products.size(); index++) {
                           ItemStack product = ItemStack.parseOptional(level.registryAccess(), products.getCompound(index));
                           if (!product.isEmpty()) {
                              for (BuildingBuilderResource line : builder.getNeededResources().values()) {
                                 if (ItemStack.isSameItemSameComponents(line.getItemStack(), product)) {
                                    int local = EmergencySupplies.count(builder, item -> ItemStack.isSameItemSameComponents(item, product));
                                    int ready = EmergencySupplies.count(hall, item -> ItemStack.isSameItemSameComponents(item, product));
                                    int missing = line.getAmount() - Math.max(local, line.getAvailable()) - line.getAmountInDelivery() - ready;
                                    if (missing > 0
                                       && (
                                          woodStation
                                             ? !woodStationInput(
                                                   colony, level, rack, List.of(product.copyWithCount(Math.min(missing + ready, product.getMaxStackSize())))
                                                )
                                                .isEmpty()
                                             : ironBillUnpaid(level, rack, product.copyWithCount(Math.min(missing, product.getMaxStackSize())))
                                       )) {
                                       return true;
                                    }
                                 }
                              }
                           }
                        }

                        return false;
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
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   private static boolean ironBillUnpaid(ServerLevel level, TileEntityRack rack, ItemStack product) {
      HutRecipeProcurement.Trial stock = new HutRecipeProcurement.Trial(rack.getInventory(), null);
      if (stock.count(new ItemStack(Items.IRON_INGOT)) > 0) {
         return false;
      }

      int nuggets = stock.count(new ItemStack(Items.IRON_NUGGET));
      return product.is(Items.IRON_INGOT)
         || product.is(Items.IRON_NUGGET) && product.getCount() > nuggets
         || economy.hutTableRecipes(level, product)
            .stream()
            .limit(16L)
            .anyMatch(
               recipe -> recipe.slots().stream().filter(slot -> !slot.isEmpty() && slot.stream().allMatch(item -> item.is(Items.IRON_NUGGET))).count()
                  > nuggets
            );
   }

   private static String finishFoundingCargo(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, AbstractEntityCitizen worker) {
      String returning = FoundingProspecting.returningCargo(colony, level, hall, rack, worker);
      if (returning != null) {
         return returning;
      }

      String continuing = FoundingProspecting.continueCargo(colony, level, hall, rack, worker);
      if (continuing != null) { return continuing; }
      if (continueTrunk(colony, level, hall, rack, worker)) {
         return "founding adult gathered another reachable log for the active Builder";
      }
      return FoundingTimber.review(colony, level, hall, rack, worker);
   }

   // The early cargo-return turn precedes the ordinary Builder batching
   // loop. Take at most one more live block per turn from the same trunk,
   // never a second outbound trip. Fall through to delivery on any change.
   private static boolean continueTrunk(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, AbstractEntityCitizen worker) {
      var cargo = FoundingTimber.cargo(worker);
      String next = "colonyautopilot:founding_next_trunk";
      if (!cargo.is(ItemTags.LOGS) || cargo.getCount() >= 4 || !rack.getPersistentData().contains(next)
            || worker.getCitizenData().getSaturation() < 8 || !serves(worker, hall)
            || !withoutWarehouse(colony) || FoundingTimber.dryCargoReturnPending(worker)
            || worker.getPersistentData().contains("colonyautopilot:raw_storage_transfer")
            || EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
            || EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)
            || FoundingFood.urgentMealDue(colony, level, hall)) { return false; }
      var target = BlockPos.of(rack.getPersistentData().getLong(next));
      var name = BuiltInRegistries.ITEM.getKey(cargo.getItem());
      if (!name.getNamespace().equals("minecraft") || !name.getPath().equals(ConstructionStock.logFor(name.getPath()))
            || !level.isLoaded(target) || level.getBlockState(target).getBlock().asItem() != cargo.getItem()
            || !GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)
            || !(inReach(level,worker,target) || FoundingTimber.visibleLogFace(level, worker.getEyePosition(), target))
            || !ItemHandlerHelper.insertItemStacked(worker.getCitizenData().getInventory(), cargo.copyWithCount(1), true).isEmpty()
            || deliveryRoom(rack.getInventory(), cargo.copyWithCount(cargo.getCount() + 1)) <= cargo.getCount()) { return false; }
      var builder = firstFoundingSupplyBuilder(colony, level, true);
      if (builder == null || !level.isLoaded(builder.getID()) || DashboardSiteSettings.protectedBuilding(colony, builder.getID())
            || !allowed(colony, level, builder.getID(), null, ProtectedZones.footprintsFor(colony))) { return false; }
      int available = cargo.getCount() + EmergencySupplies.count(hall, s -> ItemStack.isSameItemSameComponents(s, cargo));
      boolean direct = builder.getNeededResources().values().stream().anyMatch(line ->
            ItemStack.isSameItemSameComponents(line.getItemStack(), cargo)
               && outstandingAtBuilder(builder, line) > available);
      if (!direct && !needsBoardLog(colony, level, hall, builder, cargo, available)) { return false; }
      FoundingTimber.gather(colony, level, hall, rack, worker, FoundingTimber.Raw.TIMBER, cargo, true, target);
      int count = FoundingTimber.cargo(worker).getCount();
      if (count <= cargo.getCount()) { return false; }
      ColonyAutopilot.LOGGER.debug("Founding trunk load {} at {} for {}", count, target, direct ? "logs" : "boards");
      return true;
   }

   private static int outstandingAtBuilder(BuildingBuilder builder, BuildingBuilderResource line) {
      int held = EmergencySupplies.count(builder, s -> ItemStack.isSameItemSameComponents(s, line.getItemStack()));
      return line.getAmount() - Math.max(held, line.getAvailable()) - line.getAmountInDelivery();
   }

   // A bill can have no logs left but still need dozens of stairs. Use
   // registered hand and table recipes to justify one more cut in reach.
   // All conversion and payment still occur later at the actual workbench.
   private static boolean needsBoardLog(IColony colony, ServerLevel level, IBuilding hall, BuildingBuilder builder,
         ItemStack log, int available) {
      if (!AutopilotConfig.live(colony, AutopilotConfig.DISCOVER_RECIPES)
            || staffedSupplier(colony, level, BuildingSawmill.class)) { return false; }
      var input = CraftingInput.of(1, 1, List.of(log.copyWithCount(1)));
      var holder = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).orElse(null);
      if (holder == null || holder.value().isSpecial()) { return false; }
      var boards = holder.value().assemble(input, level.registryAccess());
      if (boards.isEmpty() || !boards.is(ItemTags.PLANKS)) { return false; }
      var name = BuiltInRegistries.ITEM.getKey(log.getItem());
      int stock = EmergencySupplies.count(hall, item -> ItemStack.isSameItemSameComponents(item, boards));
      long funded = (long)available * boards.getCount();
      for (var line : builder.getNeededResources().values().stream().limit(64).toList()) {
         var item = line.getItemStack();
         var id = BuiltInRegistries.ITEM.getKey(item.getItem());
         if (!id.getNamespace().equals("minecraft") || !name.getPath().equals(ConstructionStock.logFor(id.getPath()))) { continue; }
         int need = outstandingAtBuilder(builder, line)
               - EmergencySupplies.count(hall, stack -> ItemStack.isSameItemSameComponents(stack, item));
         if (need <= 0) { continue; }
         if (ItemStack.isSameItemSameComponents(item, boards)) {
            if (need > funded) { return true; }
            continue;
         }
         if (!id.getPath().endsWith("_stairs") && !id.getPath().endsWith("_slab")) { continue; }
         for (var recipe : economy.hutTableRecipes(level, item).stream().limit(8).toList()) {
            if (!(recipe.recipe() instanceof CraftingRecipe) || recipe.recipe().isSpecial()) { continue; }
            for (var grid : RegistryRecipes.variants(recipe, s -> ItemStack.isSameItemSameComponents(s, boards), s -> stock)) {
               if (grid.stream().anyMatch(s -> !s.isEmpty() && !ItemStack.isSameItemSameComponents(s, boards))) { continue; }
               var made = recipe.tableResult(level, grid);
               if (made == null || !made.remainders().isEmpty() || !ItemStack.isSameItemSameComponents(made.output(), item)) { continue; }
               int cost = grid.stream().mapToInt(ItemStack::getCount).sum();
               if (ConstructionStock.ingredientLoad(need, made.output().getCount(), cost, stock,
                     Integer.MAX_VALUE, Integer.MAX_VALUE) > funded) { return true; }
            }
         }
      }
      return false;
   }

   // Give one paid surface cut its own turn before starting the trip back.
   // The ordinary gather path still checks the tool, claim, drops and route
   // after the proposed removal. Never search beyond the current reach.
   private static boolean continueQuarryLoad(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack,
         AbstractEntityCitizen worker) {
      if (!FoundingTimber.takeQuarryTurn(level, worker, hall.getID()) || !withoutWarehouse(colony)
            || !serves(worker, hall) || worker.getCitizenData().getSaturation() < 8
            || worker.getPersistentData().contains("colonyautopilot:raw_storage_transfer")
            || FoundingFood.urgentMealDue(colony, level, hall)) { return false; }
      var cargo = FoundingTimber.cargo(worker);
      if (!cargo.is(Items.COBBLESTONE) || !ItemStack.isSameItemSameComponents(cargo, new ItemStack(Items.COBBLESTONE))
            || !ItemHandlerHelper.insertItemStacked(worker.getCitizenData().getInventory(), cargo.copyWithCount(1), true).isEmpty()
            || deliveryRoom(rack.getInventory(), cargo.copyWithCount(cargo.getCount() + 1)) <= cargo.getCount()) { return false; }
      var builder = firstFoundingSupplyBuilder(colony, level, true);
      if (builder == null || !level.isLoaded(builder.getID()) || DashboardSiteSettings.protectedBuilding(colony, builder.getID())
            || !allowed(colony, level, builder.getID(), null, ProtectedZones.footprintsFor(colony))) { return false; }
      int available = cargo.getCount() + EmergencySupplies.count(hall, s -> ItemStack.isSameItemSameComponents(s, cargo));
      if (builder.getNeededResources().values().stream().noneMatch(line ->
            ItemStack.isSameItemSameComponents(line.getItemStack(), cargo)
               && outstandingAtBuilder(builder, line) > available)) { return false; }
      FoundingTimber.gather(colony, level, hall, rack, worker, FoundingTimber.Raw.STONE, cargo, true);
      int count = FoundingTimber.cargo(worker).getCount();
      if (count <= cargo.getCount()) { return false; }
      ColonyAutopilot.LOGGER.debug("Founding quarry load {} from {}", count, worker.blockPosition());
      return true;
   }

   private static String resumeDryFoundingCargo(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack) {
      if (!EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE) && !EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)) {
         List<ICitizenData> citizens = colony.getCitizenManager().getCitizens().stream().limit(512L).sorted(Comparator.comparingInt(ICitizen::getId)).toList();
         CompoundTag state = rack.getPersistentData();
         int first = Math.floorMod(state.getInt("colonyautopilot:dry_cargo_return_cursor"), Math.max(1, citizens.size()));

         for (int offset = 0; offset < citizens.size(); offset++) {
            int index = (first + offset) % citizens.size();
            ICitizenData person = citizens.get(index);
            AbstractEntityCitizen worker = (AbstractEntityCitizen)person.getEntity().orElse(null);
            if (worker != null
               && !worker.getPersistentData().contains("colonyautopilot:pre_order_raw")
               && FoundingTimber.dryCargoReturnPending(worker)
               && !FoundingFood.hasHarvestErrand(worker, level.getGameTime())
               && workerUnavailableReason(colony, level, null, null, person, true) == null) {
               state.putInt("colonyautopilot:dry_cargo_return_cursor", (index + 1) % citizens.size());
               rack.setChanged();
               if (continueQuarryLoad(colony, level, hall, rack, worker)) {
                  return "founding adult gathered more reachable stone for the active Builder";
               }
               return FoundingTimber.review(colony, level, hall, rack, worker);
            }
         }

         return null;
      } else {
         return null;
      }
   }

   private static String resumeFoundingProspecting(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack) {
      String returning = FoundingProspecting.returnIfNeeded(colony, level, hall, rack, null);
      if (returning != null) {
         return returning;
      }

      if (!prospectingDemandCurrent(colony, level, hall, rack)) {
         FoundingProspecting.releaseUnpaid(rack);
      }

      AbstractEntityCitizen worker = FoundingProspecting.leasedWorker(colony, level, hall, rack);
      if (worker == null) {
         return null;
      } else if (FoundingTimber.carrying(worker)) {
         return workerUnavailableReason(colony, level, null, null, worker.getCitizenData()) == null
            ? finishFoundingCargo(colony, level, hall, rack, worker)
            : null;
      } else {
         return FoundingProspecting.current(level, worker, hall.getID()) ? FoundingSmelting.review(colony, level, hall, rack, worker) : null;
      }
   }

   static List<ItemStack> foundingDyeFlowers(ServerLevel level, ItemStack dye) {
      return economy.hutTableRecipes(level, dye)
         .stream()
         .filter(recipe -> recipe.slots().stream().filter(slot -> slot.stream().anyMatch(s -> !s.isEmpty())).count() == 1L)
         .flatMap(recipe -> recipe.slots().stream())
         .flatMap(Collection::stream)
         .filter(stack -> stack.is(ItemTags.SMALL_FLOWERS))
         .collect(Collectors.toMap(stack -> stack.getItem(), stack -> (ItemStack)stack, (a, b) -> a, LinkedHashMap::new))
         .values()
         .stream()
         .limit(8L)
         .toList();
   }

   private static int billIngredientCount(ServerLevel level, List<ItemStack> needs, ItemStack ingredient) {
      int largest = 0;

      for (ItemStack need : needs) {
         for (RegistryRecipes.Template recipe : economy.hutTableRecipes(level, need).stream().limit(8L).toList()) {
            int slots = (int)recipe.slots()
               .stream()
               .filter(choices -> !choices.isEmpty() && choices.stream().allMatch(choice -> ItemStack.isSameItemSameComponents(choice, ingredient)))
               .count();
            int batches = Math.ceilDiv(need.getCount(), Math.max(1, recipe.output().getCount()));
            largest = Math.max(largest, slots * batches);
         }
      }

      return largest;
   }

   static String obtainFoundingShears(IColony colony, ServerLevel level, IBuilding hall, AbstractEntityCitizen helper) {
      String made = foundingMealCraft(colony, level, hall, helper, new ItemStack(Items.SHEARS));
      if (made == null && level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack) {
         ItemStack var9 = new ItemStack(Items.IRON_INGOT, 2);
         if (EmergencySupplies.count(hall, s -> FoundingSmelting.smeltsInto(level, s, Items.IRON_INGOT)) <= 0 && !FoundingSmelting.hasBatch(level, hall, rack)) {
            ArrayList<ItemStack> supplies = new ArrayList<>(FoundingSmelting.inputs(level, Items.IRON_INGOT).stream().map(s -> s.copyWithCount(2)).toList());
            supplies.add(var9);
            String stocked = collectSpecialistOutput(colony, level, helper, supplies, Set.of(), false, false, false);
            return stocked != null ? stocked : FoundingSmelting.review(colony, level, hall, rack, helper);
         } else {
            return FoundingSmelting.review(colony, level, hall, rack, helper);
         }
      } else {
         return made;
      }
   }

   private static String prepareFoundingMaterialProject(
      IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, List<AbstractEntityCitizen> available
   ) {
      ConstructionPreflight.Project project = economy.foundingMaterialProject(colony);
      if (project == null) {
         return null;
      }

      AbstractEntityCitizen actor = foundingSupplyWorker(colony, level, hall, available);
      if (actor == null) {
         return "waiting for an available founding adult to prepare the approved construction station";
      }

      if (!onDelivery(actor)
         && !FoundingTimber.carrying(actor)
         && !FoundingFood.hasHarvestErrand(actor, level.getGameTime())
         && !FoundingFood.hasHerdErrand(actor, level.getGameTime())
         && !FoundingFood.ownsMealMovement(actor)) {
         List<ItemStack> inputs = foundingCutterInputs(level, rack, project.needed());
         if (!inputs.isEmpty()) {
            String pickup = collectSpecialistOutput(colony, level, actor, inputs, Set.of(), false, false, false);
            if (pickup != null) {
               return pickup;
            }
         }

         return FoundingArchitectCraft.prepareProject(
            colony, level, hall, rack, actor, project, current -> economy.currentFoundingMaterialProject(colony, current)
         );
      } else {
         return null;
      }
   }

   private static List<ItemStack> foundingCutterInputs(ServerLevel level, TileEntityRack rack, List<ItemStack> products) {
      LinkedHashMap<ItemStorage, Integer> amounts = new LinkedHashMap<>();

      for (ItemStack product : products.stream().limit(128L).toList()) {
         LinkedHashMap<ItemStorage, Integer> batch = new LinkedHashMap<>();

         for (ItemStack input : FoundingArchitectCraft.requiredInputs(level, product)) {
            if (!input.isEmpty()) {
               batch.merge(ColonyEconomy.key(input), input.getCount(), Integer::sum);
            }
         }

         batch.forEach((itemx, count) -> amounts.merge(itemx, count, Math::max));
      }

      ArrayList<ItemStack> missing = new ArrayList<>();

      for (Entry<ItemStorage, Integer> entry : amounts.entrySet()) {
         ItemStack sample = entry.getKey().getItemStack();
         int held = 0;

         for (int slot = 0; slot < rack.getInventory().getSlots(); slot++) {
            ItemStack item = rack.getInventory().getStackInSlot(slot);
            if (ItemStack.isSameItemSameComponents(item, sample)) {
               held += item.getCount();
            }
         }

         if (held < entry.getValue()) {
            missing.add(sample.copyWithCount(entry.getValue() - held));
         }
      }

      return List.copyOf(missing);
   }

    private static AbstractEntityCitizen constructionCarrier(IColony colony,ServerLevel level,IBuilding hall,BuildingBuilder hut,List<AbstractEntityCitizen> workers){
        return constructionCarrier(colony,level,hall,hut,workers,true);
    }

   private static AbstractEntityCitizen constructionCarrier(
      IColony colony, ServerLevel level, IBuilding hall, BuildingBuilder hut, List<AbstractEntityCitizen> workers, boolean rememberFounder
   ) {
      AbstractEntityCitizen carrier = foundingSupplyWorker(colony, level, hall, workers, rememberFounder);
      return carrier == null && withoutWarehouse(colony)
         ? workers.stream()
            .filter(
               actor -> actor.getCitizenData().getWorkBuilding() == hut
                  && actor.getCitizenData().getSaturation() >= 10.0
                  && actor.getCitizenData().getJob() instanceof JobBuilder job
                  && job.getWorkerAI() != null
                  && ((EntityAIStructureBuilder)job.getWorkerAI()).getState() == AIWorkerState.NEEDS_ITEM
            )
            .findFirst()
            .orElse(null)
         : carrier;
   }

    private static AbstractEntityCitizen foundingSupplyWorker(IColony colony,ServerLevel level,IBuilding hall,List<AbstractEntityCitizen> availableWorkers){
        return foundingSupplyWorker(colony,level,hall,availableWorkers,true);
    }

   private static AbstractEntityCitizen foundingSupplyWorker(
      IColony colony, ServerLevel level, IBuilding hall, List<AbstractEntityCitizen> availableWorkers, boolean rememberFounder
   ) {
      AbstractEntityCitizen founder = founder(colony, hall, availableWorkers, rememberFounder);
      if (founder == null && withoutWarehouse(colony)) {
         Optional<AbstractEntityCitizen> idleBuilder = availableWorkers.stream()
            .filter(
               w -> w.getCitizenData().getSaturation() >= 10.0
                  && w.getCitizenData().getWorkBuilding() instanceof BuildingBuilder builder
                  && !builder.hasWorkOrder()
                  && !DashboardSiteSettings.protectedBuilding(colony, builder.getID())
            )
            .findFirst();
         if (idleBuilder.isPresent()) {
            return idleBuilder.get();
         }

         int meals = Math.clamp(colony.getCitizenManager().getCurrentCitizenCount(), 2, 8);
         int bread = EmergencySupplies.count(hall, s -> s.is(Items.BREAD));
         return bread >= meals
               && 3L * bread + EmergencySupplies.count(hall, s -> s.is(Items.WHEAT)) >= 6L * meals
               && !colony.getCitizenManager().getCitizens().stream().anyMatch(c -> !c.isChild() && c.getSaturation() < 8.0)
            ? availableWorkers.stream()
               .filter(
                  w -> w.getCitizenData().getSaturation() >= 16.0
                     && w.getCitizenData().getWorkBuilding() instanceof BuildingFarmer
                     && FoundingFood.canTendFoundingPlot(level, w.getCitizenData())
               )
               .findFirst()
               .orElse(null)
            : null;
      } else {
         return founder;
      }
   }

   static boolean mayFinishFoundingPickup(IColony colony, ServerLevel level, IBuilding hall, AbstractEntityCitizen actor) {
      if (ProviderMilitary.changeHold(actor.getCitizenData(), MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, hall.getID()) != null) {
         return false;
      } else if (actor.getCitizenData().getJob() == null) {
         return true;
      } else if (hall != colony.getServerBuildingManager().getTownHall() || !withoutWarehouse(colony)) {
         return false;
      } else if (fieldWorker(colony, level, hall, actor)) {
         return true;
      } else {
         return actor.getCitizenData().getWorkBuilding() instanceof BuildingBuilder builder
               && builder.hasWorkOrder()
               && !DashboardSiteSettings.protectedBuilding(colony, builder.getID())
               && !DashboardSiteSettings.protectedBuilding(colony, builder.getWorkOrder().getLocation())
            ? constructionCarrier(colony, level, hall, builder, List.of(actor)) == actor
            : foundingSupplyWorker(colony, level, hall, List.of(actor)) == actor;
      }
   }

   private static boolean fieldWorker(IColony colony, ServerLevel level, IBuilding hall, AbstractEntityCitizen actor) {
      HutRecipeProcurement.FieldWork task = FIELD_WORKERS.get(actor);
      if (task == null) {
         return false;
      }

      IBuilding assigned = actor.getCitizenData().getWorkBuilding();
      if (task.colony().get() == colony
         && assigned != null
         && task.farm().equals(assigned.getID())
         && FoundingFarmField.mayProcure(colony, level, hall, actor)
         && workers(colony, level, null, actor).contains(actor)) {
         return true;
      }

      FIELD_WORKERS.remove(actor);
      return false;
   }

    static void retireFieldWork(AbstractEntityCitizen actor){FIELD_WORKERS.remove(actor);}

   static HutRecipeProcurement.GuardToolTrip guardToolTrip(ServerLevel level, AbstractEntityCitizen actor, IRequest<?> request) {
      ICitizenData worker = actor.getCitizenData();
      HutRecipeProcurement.GuardToolTrip trip = new HutRecipeProcurement.GuardToolTrip(worker, worker.getJob(), worker.getWorkBuilding(), request);
      return guardToolTripCurrent(level, actor, trip) ? trip : null;
   }

   static boolean guardToolTripCurrent(ServerLevel level, AbstractEntityCitizen actor, HutRecipeProcurement.GuardToolTrip trip) {
      ICitizenData worker = actor.getCitizenData();
      if (worker != null && trip != null) {
         IColony colony = worker.getColony();
         if (colony == null) {
            return false;
         } else {
            IBuilding place = trip.workplace();
            IRequest<?> request = trip.request();
            if (worker == trip.worker()
               && worker.getJob() == trip.job()
               && worker.getWorkBuilding() == place
               && place instanceof BuildingGuardTower
               && place.getColony() == colony
               && colony.getServerBuildingManager().getBuilding(place.getID()) == place
               && place.getAllAssignedCitizen().contains(worker)
               && place.getBuildingLevel() >= 1
               && !place.isDeconstructed()
               && level.isLoaded(place.getID())
               && worker.getJob() != null
               && (worker.getJob().getClass() == JobKnight.class || worker.getJob().getClass() == JobHuscarl.class)
               && (
                  worker.getJob().getClass() != JobHuscarl.class
                     || !(colony.getResearchManager().getResearchEffects().getEffectStrength(ResearchConstants.HUSCARL) <= 0.0)
               )
               && ColonyPlanning.unlocked(colony, type(place), place.getBuildingLevel())
               && AutopilotConfig.masterOn()
               && AutopilotConfig.hutProcurement(colony)
               && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
               && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
               && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
               && GovernorSettings.permits(colony, StrategicPolicy.Category.DEFENSE)
               && withoutWarehouse(colony)
               && !EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
               && !EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)
               && !(worker.getSaturation() < 8.0)
               && workerUnavailableReason(colony, level, null, null, worker) == null
               && ProviderMilitary.changeHold(worker, MilitaryApi.CitizenOperation.ECONOMIC_WORK, worker.getJob().getJobRegistryEntry().getKey(), place.getID())
                  == null
               && !DashboardSiteSettings.protectedBuilding(colony, place.getID())
               && !onDelivery(actor)
               && !FoundingTimber.carrying(actor)
               && !FoundingFood.hasSupplyErrand(actor, level.getGameTime())
               && request != null
               && request.getRequest() instanceof Tool tool
               && !tool.isArmor()
               && tool.getEquipmentType()
                  == (
                     worker.getJob().getClass() == JobKnight.class
                        ? (EquipmentTypeEntry)ModEquipmentTypes.sword.get()
                        : (EquipmentTypeEntry)ModEquipmentTypes.axe.get()
                  )
               && ColonyLogistics.isOpen(request.getState())
               && ToolIncidents.blocking(worker, request)
               && !ToolIncidents.hasTool(worker, tool)) {
               ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
               IRequestManager manager = colony.getRequestManager();
               return hall != null
                     && level.isLoaded(hall.getID())
                     && !DashboardSiteSettings.protectedBuilding(colony, hall.getID())
                     && allowed(colony, level, hall.getID(), null, ProtectedZones.footprintsFor(colony))
                     && allowed(colony, level, place.getID(), null, ProtectedZones.footprintsFor(colony))
                     && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
                     && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK)
                     && manager.getRequestForToken(request.getId()) == request
                     && guardFallbackAssigned(colony, request)
                     && place.getCitizenForRequest(request.getId()).orElse(null) == worker
                     && !place.getOpenRequestsOfType(worker.getId(), TypeToken.of(Tool.class)).stream().noneMatch(open -> open == request)
                     && request.getDeliveries().isEmpty()
                  ? request.getChildren()
                     .stream()
                     .<IRequest>map(manager::getRequestForToken)
                     .noneMatch(child -> child != null && !guardReservationReleased((IRequest<?>)child))
                  : false;
            } else {
               return false;
            }
         }
      } else {
         return false;
      }
   }

   private static boolean guardFallbackAssigned(IColony colony, IRequest<?> request) {
      if (!(colony.getRequestManager() instanceof IStandardRequestManager manager)) {
         return false;
      } else {
         Map<IToken<?>, Collection<IToken<?>>> assignments = manager.getRequestResolverRequestAssignmentDataStore().getAssignments();
         if (assignments.size() > 256) {
            return false;
         }

         IPlayerRequestResolver player = manager.getPlayerResolver();
         IRetryingRequestResolver retry = manager.getRetryingRequestResolver();
         int inspected = 0;
         int owners = 0;

         for (Entry<IToken<?>, Collection<IToken<?>>> entry : assignments.entrySet()) {
            if ((inspected += entry.getValue().size()) > 512) {
               return false;
            }

            if (entry.getValue().contains(request.getId())) {
               if (!entry.getKey().equals(player.getId()) && !entry.getKey().equals(retry.getId())) {
                  return false;
               }

               if (++owners > 1) {
                  return false;
               }
            }
         }

         if (owners != 1) {
            return false;
         }

         try {
            IRequestResolver<?> assigned = manager.getResolverForRequest(request.getId());
            return assigned == player || assigned == retry;
         } catch (IllegalArgumentException unknown) {
            return false;
         }
      }
   }

    private static boolean guardReservationReleased(IRequest<?> request){
        // COMPLETED/OVERRULED/FINALIZING can still own output until receipt or cleanup.
        // A cancelled/failed persisted record also retains any unfinished paid cleanup.
        return request.getState()==RequestState.RECEIVED
            || (request.getState()==RequestState.CANCELLED || request.getState()==RequestState.FAILED)
                && request.getDeliveries().isEmpty() && !request.hasChildren();
    }

    private static boolean basicGuardWeapon(Tool tool,ItemStack stack){
        return (stack.is(Items.WOODEN_SWORD) || stack.is(Items.STONE_SWORD)
            || stack.is(Items.WOODEN_AXE) || stack.is(Items.STONE_AXE)) && tool.matches(stack);
    }

   private static boolean approvedGuardWeapon(ServerLevel level, ICitizenData worker, ItemStack stack) {
      if (!ProviderMilitary.authoritative(worker.getColony())) {
         return true;
      }

      MilitaryApi.EquipmentStandard standard = ProviderMilitary.equipmentStandard(worker).orElse(null);
      if (standard == null) {
         return false;
      }

      ResourceLocation item = BuiltInRegistries.ITEM.getKey(stack.getItem());
      return Stream.concat(standard.targets().stream(), standard.fallbacks().stream())
         .filter(target -> target.slot().equals("mainhand") && target.item().equals(item))
         .anyMatch(
            target -> target.enchantments()
               .entrySet()
               .stream()
               .allMatch(
                  required -> {
                     ResourceKey<Enchantment> key = ResourceKey.create(Registries.ENCHANTMENT, required.getKey());
                     return level.registryAccess()
                        .lookup(Registries.ENCHANTMENT)
                        .flatMap(registry -> registry.get(key))
                        .map(holder -> stack.getEnchantmentLevel(holder) >= (Integer)required.getValue())
                        .orElse(false);
                  }
               )
         );
   }

   private static boolean guardWeaponReserved(IColony colony, IBuilding hall, HutRecipeProcurement.GuardToolTrip trip) {
      if (!(colony.getRequestManager() instanceof IStandardRequestManager manager)) {
         return true;
      } else {
         Set<IRequest<?>> requests = manager.getRequestIdentitiesDataStore().getIdentities().values();
         if (requests.size() > 512) {
            return true;
         }

         Tool wanted = (Tool)trip.request().getRequest();

         for (IRequest<?> request : requests) {
            if (request == null) {
               return true;
            }

            if (request != trip.request() && !guardReservationReleased(request)) {
               if (request.getRequest() instanceof Delivery delivery
                     && wanted.matches(delivery.getStack())
                     && (delivery.getStart().equals(hall.getLocation()) || delivery.getTarget().equals(trip.workplace().getLocation()))
                  || request.getDeliveries().stream().anyMatch(wanted::matches)) {
                  return true;
               }

               if (request.getRequest() instanceof IDeliverable deliverable && deliverable.getCount() > 0) {
                  for (Item item : List.of(Items.WOODEN_SWORD, Items.STONE_SWORD, Items.WOODEN_AXE, Items.STONE_AXE)) {
                     ItemStack sample = new ItemStack(item);
                     if (wanted.matches(sample) && deliverable.matches(sample)) {
                        return true;
                     }
                  }
               }
            }
         }

         return false;
      }
   }

    private static String foundingSpecialistTool(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,List<AbstractEntityCitizen> adults){
        return foundingSpecialistTool(colony,level,hall,rack,adults,null);
    }

   private static String foundingSpecialistTool(
      IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, List<AbstractEntityCitizen> adults, HutRecipeProcurement.GuardToolTrip continuing
   ) {
      AbstractEntityCitizen runner = foundingSupplyWorker(colony, level, hall, adults);
      IRequestManager manager = colony.getRequestManager();

      for (ICitizenData worker : colony.getCitizenManager().getCitizens().stream().limit(64L).toList()) {
         if (continuing == null || continuing.worker() == worker) {
            IBuilding place = worker.getWorkBuilding();
            boolean guard = place instanceof BuildingGuardTower;
            if ((
                  place instanceof BuildingLumberjack
                     || place instanceof BuildingMiner
                     || place instanceof BuildingFarmer
                     || place instanceof BuildingBuilder
                     || guard
               )
               && level.isLoaded(place.getID())
               && place.getBuildingLevel() > 0
               && !worker.isPaused()
               && worker.getJob() != null
               && !DashboardSiteSettings.protectedBuilding(colony, place.getID())
               && !WorkforceDirector.protectedEmployment(colony, worker)) {
               AbstractBuilding hut = (AbstractBuilding)place;
               AbstractEntityCitizen helper = guard ? null : runner;
               if (helper != null && FoundingFood.hasSupplyErrand(helper, level.getGameTime())) {
                  helper = null;
               }

               if (helper == null && withoutWarehouse(colony) && worker.getSaturation() >= 8.0) {
                  helper = adults.stream().filter(actor -> actor.getCitizenData() == worker).findFirst().orElse(null);
               }

               if (helper != null && !FoundingTimber.carrying(helper) && !onDelivery(helper)) {
                  if (place instanceof BuildingMiner && withoutWarehouse(colony)) {
                     String supply = foundingMineLadders(colony, level, hall, rack, helper, hut, worker);
                     if (supply != null) {
                        return supply;
                     }
                  }

                  UnmodifiableIterator var31 = hut.getOpenRequestsOfType(worker.getId(), TypeToken.of(Tool.class)).iterator();

                  while (var31.hasNext()) {
                     IRequest<? extends Tool> req = (IRequest<? extends Tool>)var31.next();
                     if ((continuing == null || continuing.request() == req)
                        && ToolIncidents.blocking(worker, req)
                        && ColonyLogistics.isOpen(req.getState())
                        && (
                           manager.getPlayerResolver().getAllAssignedRequests().contains(req.getId())
                              || manager.getRetryingRequestResolver().getAllAssignedRequests().contains(req.getId())
                        )) {
                        Tool tool = (Tool)req.getRequest();
                        HutRecipeProcurement.GuardToolTrip guardTrip = guard ? (continuing == null ? guardToolTrip(level, helper, req) : continuing) : null;
                        if (!guard
                           || guardTrip != null
                              && hall == colony.getServerBuildingManager().getTownHall()
                              && level.getBlockEntity(hall.getID()) == rack
                              && guardToolTripCurrent(level, helper, guardTrip)
                              && !guardWeaponReserved(colony, hall, guardTrip)) {
                           ItemStack received = ProvidenceSweep.findInReach(hut, req.getId(), tool, 1);
                           if (!received.isEmpty() && (!guard || approvedGuardWeapon(level, worker, received))) {
                              manager.overruleRequest(req.getId(), received);
                              return "confirmed a delivered specialist tool";
                           }

                           IItemHandlerModifiable inv = rack.getInventory();

                           for (int slot = 0; slot < inv.getSlots(); slot++) {
                              ItemStack sample = inv.extractItem(slot, 1, true);
                              if (!sample.isEmpty()
                                 && tool.matches(sample)
                                 && ToolProgression.allows(colony, sample)
                                 && (!guard || basicGuardWeapon(tool, sample) && approvedGuardWeapon(level, worker, sample))) {
                                 if (!FoundingFood.approachFoundingTask(level, helper, hall.getID())) {
                                    if (helper.getCitizenData() == worker) {
                                       FoundingFood.allowOwnToolTrip(helper, hall, req);
                                    }

                                    return "walking to collect the specialist tool";
                                 }

                                 InventoryCitizen bag = helper.getCitizenData().getInventory();
                                 if (ItemHandlerHelper.insertItemStacked(bag, sample, true).isEmpty()
                                    && (!guard || guardToolTripCurrent(level, helper, guardTrip) && approvedGuardWeapon(level, worker, sample))) {
                                    ItemStack actual = inv.extractItem(slot, 1, false);
                                    if (actual.isEmpty()) {
                                       return null;
                                    }

                                    ItemStack excess = ItemHandlerHelper.insertItemStacked(bag, actual.copy(), false);
                                    if (!excess.isEmpty()) {
                                       ItemStack rest = inv.insertItem(slot, excess, false);
                                       if (!rest.isEmpty()) {
                                          Block.popResource(level, hall.getID(), rest);
                                       }

                                       return null;
                                    }

                                    if (helper.getCitizenData() == worker) {
                                       rack.setChanged();
                                       stockChanged(colony);
                                       manager.overruleRequest(req.getId(), actual.copy());
                                       return "collected the requested " + actual.getHoverName().getString() + " for own work";
                                    }

                                    CompoundTag parcel = new CompoundTag();
                                    parcel.putInt("worker", worker.getId());
                                    parcel.putLong("destination", hut.getID().asLong());
                                    parcel.put("stack", actual.save(level.registryAccess()));
                                    helper.getPersistentData().put("colonyautopilot:first_builder_parcel", parcel);
                                    rack.setChanged();
                                    stockChanged(colony);
                                    return "collected a paid " + actual.getHoverName().getString() + " for " + hut.getBuildingDisplayName();
                                 }
                              }
                           }

                           if (withoutWarehouse(colony) || !staffedSupplier(colony, level, BuildingBlacksmith.class)) {
                              if (!guard && !withoutWarehouse(colony) && !ToolIncidents.hasTool(worker, tool)) {
                                 String supply = requestToolBoards(colony, level, hall, rack, tool);
                                 if (supply != null) { return supply; }
                              }
                              for (Item item : guard
                                 ? List.of(Items.STONE_SWORD, Items.STONE_AXE, Items.WOODEN_SWORD, Items.WOODEN_AXE)
                                 : List.of(
                                    Items.STONE_AXE,
                                    Items.STONE_PICKAXE,
                                    Items.STONE_SHOVEL,
                                    Items.STONE_HOE,
                                    Items.WOODEN_AXE,
                                    Items.WOODEN_PICKAXE,
                                    Items.WOODEN_SHOVEL,
                                    Items.WOODEN_HOE
                                 )) {
                                 ItemStack wanted = new ItemStack(item);
                                 if (tool.matches(wanted) && (!guard || approvedGuardWeapon(level, worker, wanted))) {
                                    String action = foundingMealCraft(colony, level, hall, helper, wanted);
                                    if (action != null) {
                                       if (helper.getCitizenData() == worker && action.startsWith("walking")) {
                                          FoundingFood.allowOwnToolTrip(helper, hall, req);
                                       }

                                       return action.replace("founding food", "the specialist tool request");
                                    }
                                 }
                              }

                              LinkedHashSet<Item> boards = new LinkedHashSet<>();
                              ArrayList<ItemStack> ingredients = new ArrayList<>();

                              for (Item item : guard
                                 ? List.of(Items.WOODEN_SWORD, Items.WOODEN_AXE)
                                 : List.of(Items.WOODEN_AXE, Items.WOODEN_PICKAXE, Items.WOODEN_SHOVEL, Items.WOODEN_HOE)) {
                                 ItemStack wanted = new ItemStack(item);
                                 if (tool.matches(wanted) && (!guard || approvedGuardWeapon(level, worker, wanted))) {
                                    for (RegistryRecipes.Template recipe : economy.hutTableRecipes(level, wanted).stream().limit(8L).toList()) {
                                       for (List<ItemStack> slot : recipe.slots()) {
                                          for (ItemStack option : slot) {
                                             if (option.is(ItemTags.PLANKS) && boards.add(option.getItem())) {
                                                ingredients.add(option.copyWithCount(4));
                                             }
                                          }
                                       }
                                    }
                                 }
                              }

                              if (!boards.isEmpty()) {
                                 String result = collectSpecialistOutput(colony, level, helper, ingredients, boards, false, false, false);
                                 if (result != null) {
                                    if (helper.getCitizenData() == worker && result.startsWith("walking")) {
                                       FoundingFood.allowOwnToolTrip(helper, hall, req);
                                    }

                                    return result;
                                 }

                                 if (runner != null
                                    && place instanceof BuildingLumberjack
                                    && withoutWarehouse(colony)
                                    && tool.matches(new ItemStack(Items.WOODEN_AXE))
                                    && EmergencySupplies.count(hall, s -> s.is(ItemTags.LOGS) || s.is(ItemTags.PLANKS)) < 4) {
                                    String timber = FoundingTimber.review(colony, level, hall, rack, runner);
                                    if (!timber.startsWith("founding adult needs reachable ")) {
                                       return timber;
                                    }
                                 }
                              }

                              if (guard && ProviderMilitary.authoritative(colony)) {
                                 return "awaiting the military's approved weapon or fallback and its native crafting prerequisites";
                              }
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

    // A staffed warehouse ends founding hauling. Use its native courier and
    // existing stock floors to pay for the shared table and a simple tool.
    private static String requestToolBoards(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, Tool tool) {
        if (!ResearchSupplyRequests.hasWarehouseCourier(colony) || hall.getBuildingLevel() < 1
              || !GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)) { return null; }
        ItemStack wanted = ItemStack.EMPTY;
        for (var item : List.of(Items.WOODEN_HOE, Items.WOODEN_AXE, Items.WOODEN_PICKAXE, Items.WOODEN_SHOVEL)) {
            var candidate = new ItemStack(item);
            if (tool.matches(candidate) && ToolProgression.allows(colony, candidate)
                  && !economy.hutTableRecipes(level, candidate).isEmpty()) { wanted = candidate; break; }
        }
        if (wanted.isEmpty()) { return null; }
        final var inv = rack.getInventory();
        int boards = 0, sticks = 0;
        boolean table = station(colony, level, hall, rack, null, ProtectedZones.footprintsFor(colony)) != null;
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            var stack = inv.getStackInSlot(slot);
            if (stack.is(ItemTags.PLANKS)) boards += stack.getCount();
            if (stack.is(Items.STICK)) sticks += stack.getCount();
            if (stack.is(Items.CRAFTING_TABLE)) table = true;
        }
        int missing = (table ? 0 : 4) + (sticks >= 2 ? 0 : 2) + 3 - boards;
        if (missing <= 0 || EmergencySupplies.count(hall, stack -> stack.is(ItemTags.PLANKS)) > boards) { return null; }
        var choices = economy.availableHutCraftStock(colony, null).entrySet().stream()
            .filter(entry -> entry.getValue() >= missing && entry.getKey().getItemStack().is(ItemTags.PLANKS))
            .sorted(java.util.Map.Entry.<ItemStorage, Integer>comparingByValue().reversed())
            .limit(8).map(entry -> entry.getKey().getItemStack().copyWithCount(missing)).toList();
        if (choices.isEmpty()) { return null; }
        String result = requestIngredients(colony, hall, choices, wanted);
        return result != null && result.startsWith("requested ") ? result : null;
    }

    static void completeOwnToolTrip(ServerLevel level,AbstractEntityCitizen actor){
        completeOwnToolTrip(level,actor,null);
    }

   static void completeOwnToolTrip(ServerLevel level, AbstractEntityCitizen actor, HutRecipeProcurement.GuardToolTrip continuing) {
      if (continuing == null || guardToolTripCurrent(level, actor, continuing)) {
         IColony colony = actor.getCitizenData().getColony();
         ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
         if (hall != null
            && economy != null
            && withoutWarehouse(colony)
            && !DashboardSiteSettings.protectedBuilding(colony, hall.getID())
            && allowed(colony, level, hall.getID(), null, ProtectedZones.footprintsFor(colony))
            && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
            && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK)
            && level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack) {
            foundingSpecialistTool(colony, level, hall, rack, List.of(actor), continuing);
         }
      }
   }

   static boolean unassignedToCourier(IColony colony, IToken<?> token) {
      IRequestManager manager = colony.getRequestManager();
      return manager.getPlayerResolver().getAllAssignedRequests().contains(token)
         || manager.getRetryingRequestResolver().getAllAssignedRequests().contains(token);
   }

    private static String foundingMineLadders(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack source,
        AbstractEntityCitizen helper,com.minecolonies.core.colony.buildings.AbstractBuilding mine,ICitizenData miner){
        var manager=colony.getRequestManager();
        for(var token:mine.getOpenRequestsByRequestableType().getOrDefault(TypeToken.of(Stack.class),List.of())){
            var req=manager.getRequestForToken(token);
            if(req==null || !ColonyLogistics.isOpen(req.getState()) || !unassignedToCourier(colony,token)
                || !(req.getRequest() instanceof Stack wanted) || !wanted.canBeResolvedByBuilding()){continue;}
            var material=wanted.getStack().copyWithCount(1);
            if(material.isEmpty()){continue;}
            if(economy.hutTableRecipes(level,material).isEmpty()){
                // A decorated native shaft can require a real artisan before
                // the Mine reaches ore. Feed that dependency into the existing
                // workshop planner instead of silently ignoring the request.
                foundingMaterialHold(colony,level,material,wanted.getCount());
                continue;
            }
            int required=wanted.getCount();
            var received=ProvidenceSweep.findInReach(mine,token,wanted,required);
            if(received.isEmpty() && mine.getCitizenForRequest(token).isEmpty()){
                // Native shaft bills may be owned by the building, not a citizen.
                // Their assigned Miner's paid inventory is still usable stock.
                // Without this receipt, shortage==0 below leaves the native
                // request open forever after successful self-crafting/pickup.
                int held=0;
                for(var inventory:java.util.Arrays.asList(mine.getItemHandlerCap(),miner.getInventory())){
                    if(inventory==null){continue;}
                    for(int slot=0;slot<inventory.getSlots();slot++){
                        var stack=inventory.getStackInSlot(slot);
                        if(wanted.matches(stack) && ItemStack.isSameItemSameComponents(material,stack)){held+=stack.getCount();}
                    }
                }
                if(held>=required){received=material.copyWithCount(required);}
            }
            if(!received.isEmpty()){manager.overruleRequest(token,received);return "confirmed the Mine's delivered "+ingredientName(material);}
            int shortage=required-EmergencySupplies.count(mine,wanted::matches);
            if(shortage<=0){continue;}
            var tracking=source.getPersistentData();
            String requestId=token.getIdentifier().toString();
            if(requestId.equals(tracking.getString("colonyautopilot:mine_supply_request"))){
                var carrier=colony.getCitizenManager().getCivilian(tracking.getInt("colonyautopilot:mine_supply_carrier"));
                if(carrier!=null && carrier.getEntity().map(actor->requestId.equals(actor.getPersistentData()
                    .getCompound(PARCEL).getString("supplyRequest"))).orElse(true)){continue;}
            }
            for(int slot=0;slot<source.getInventory().getSlots();slot++){
                var sample=source.getInventory().extractItem(slot,shortage,true);
                if(sample.isEmpty() || !wanted.matches(sample)){continue;}
                var bag=helper.getCitizenData().getInventory();
                int fits=deliveryRoom(bag,sample);
                if(fits<=0){continue;}
                if(!FoundingFood.approachFoundingTask(level,helper,hall.getID())){
                    if(helper.getCitizenData()==miner && ToolIncidents.blocking(miner,req)){FoundingFood.allowOwnToolTrip(helper,hall,req);}
                    return "walking to collect "+ingredientName(material)+" for the Mine";
                }
                var paid=source.getInventory().extractItem(slot,fits,false);
                var excess=net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(bag,paid.copy(),false);
                paid.shrink(excess.getCount());
                if(!excess.isEmpty()){
                    var left=source.getInventory().insertItem(slot,excess,false);
                    if(!left.isEmpty()){Block.popResource(level,hall.getID(),left);}
                }
                if(paid.isEmpty()){return null;}
                if(helper.getCitizenData()==miner){
                    // These are already in the requesting worker's real inventory.
                    // Native AI may complete the request immediately; a courier
                    // parcel would then mistake completion for cancellation.
                    source.setChanged();stockChanged(colony);
                    return "Miner collected "+ingredientName(paid)+" for its own active request";
                }
                var parcel=new net.minecraft.nbt.CompoundTag();
                parcel.putInt("worker",miner.getId());
                parcel.putString("supplyRequest",requestId);
                parcel.putLong("destination",mine.getID().asLong());
                parcel.put("stack",paid.save(level.registryAccess()));
                helper.getPersistentData().put(PARCEL,parcel);
                tracking.putString("colonyautopilot:mine_supply_request",requestId);
                tracking.putInt("colonyautopilot:mine_supply_carrier",helper.getCitizenData().getId());
                source.setChanged();stockChanged(colony);
                return "collected "+ingredientName(paid)+" for the Mine's active request";
            }
            // Before couriers exist, the Miner can already be carrying the stone
            // its own shaft needs. Pay from that inventory at the real shared
            // table instead of waiting for the same stone to reach a warehouse.
            if(helper.getCitizenData()==miner){
                var station=station(colony,level,hall,source,null,ProtectedZones.footprintsFor(colony));
                if(station!=null){
                    var bag=miner.getInventory();
                    var trial=new Trial(bag,null);
                    var plan=new Search(level).ensure(trial,material.copyWithCount(trial.count(material)+1),new HashSet<>(),0);
                    if(plan!=null && !plan.steps.isEmpty()){
                        if(!inReach(level,helper,station.table()) || !inReach(level,helper,hall.getID())){
                            var stand=workingStand(level,helper,station);
                            if(stand==null){return "waiting for a reachable founding worktable approach for the Miner";}
                            FoundingFood.walkToStand(level,helper,stand);
                            if(ToolIncidents.blocking(miner,req)){FoundingFood.allowOwnToolTrip(helper,hall,req);}
                            return "Miner walking to the founding worktable with its own ingredients";
                        }
                        if(trial.commit(bag,plan.steps.getFirst())){
                            helper.swing(InteractionHand.MAIN_HAND);stockChanged(colony);
                            return "Miner crafted paid shaft supplies from its own inventory";
                        }
                    }
                }
            }
            var made=foundingMealCraft(colony,level,hall,helper,material,false);
            if(made!=null && made.startsWith("walking") && helper.getCitizenData()==miner && ToolIncidents.blocking(miner,req)){
                FoundingFood.allowOwnToolTrip(helper,hall,req);
            }
            if(made!=null){return made;}
            boolean stoneRecipe=economy.hutTableRecipes(level,material).stream().limit(16)
                .anyMatch(recipe->recipe.slots().stream().anyMatch(choices->!choices.isEmpty()
                    && choices.stream().allMatch(item->item.is(net.minecraft.world.item.Items.COBBLESTONE))));
            if(stoneRecipe){
                var pickup=collectSpecialistOutput(colony,level,helper,List.of(material.copyWithCount(shortage)),Set.of(),true,false,false);
                if(pickup!=null){
                    if(helper.getCitizenData()==miner && ToolIncidents.blocking(miner,req)){FoundingFood.allowOwnToolTrip(helper,hall,req);}
                    return pickup;
                }
            }
            boolean charcoalRecipe=economy.hutTableRecipes(level,material).stream().limit(16)
                .anyMatch(recipe->recipe.slots().stream().anyMatch(choices->choices.stream()
                    .anyMatch(item->item.is(net.minecraft.world.item.Items.CHARCOAL))));
            if(charcoalRecipe && EmergencySupplies.count(hall,item->item.is(net.minecraft.world.item.Items.COAL)
                || item.is(net.minecraft.world.item.Items.CHARCOAL))==0){
                // Shaft lighting can be needed before the Miner reaches coal.
                // Reuse paid, physical founding smelting; a blocked Builder may
                // run this supply errand while waiting on the Mine's iron.
                var fuelWorker=helper;
                if(helper.getCitizenData()==miner){
                    var available=workers(colony,level,null);
                    fuelWorker=colony.getServerBuildingManager().getBuildings().values().stream()
                        .filter(BuildingBuilder.class::isInstance).map(BuildingBuilder.class::cast)
                        .filter(building->building.hasWorkOrder() && !DashboardSiteSettings.protectedBuilding(colony,building.getID())
                            && !DashboardSiteSettings.protectedBuilding(colony,building.getWorkOrder().getLocation()))
                        .map(building->constructionCarrier(colony,level,hall,building,available))
                        .filter(java.util.Objects::nonNull).findFirst().orElse(null);
                }
                if(fuelWorker!=null){return FoundingSmelting.review(colony,level,hall,source,fuelWorker,true);}
            }
        }
        return null;
    }

    private static String ingredientName(final ItemStack item) { return item.getCount() + " " + item.getHoverName().getString(); }

    private static AbstractEntityCitizen founder(IColony colony,IBuilding hall,List<AbstractEntityCitizen> workers)
    {
        return founder(colony,hall,workers,true);
    }

   private static AbstractEntityCitizen founder(IColony colony, IBuilding hall, List<AbstractEntityCitizen> workers, boolean remember) {
      UUID previous = FOUNDERS.get(colony);
      AbstractEntityCitizen worker = workers.stream()
         .filter(actor -> serves(actor, hall))
         .min(
            Comparator.<AbstractEntityCitizen, Boolean>comparing(actor -> !FoundingTimber.carrying(actor))
               .thenComparing(actor -> !(actor.level() instanceof ServerLevel level && WorkstationWalk.entityActive(level, actor.blockPosition())))
               .thenComparing(actor -> !actor.getUUID().equals(previous))
               .thenComparingDouble(actor -> actor.blockPosition().distSqr(hall.getID()))
         )
         .orElse(null);
      if (worker != null && remember) {
         FOUNDERS.put(colony, worker.getUUID());
      }

      return worker;
   }

   private static String acknowledgeDeliveredBill(IColony colony, BuildingBuilder builder) {
      IRequestManager manager = colony.getRequestManager();

      for (IToken<?> token : builder.getOpenRequestsByRequestableType().values().stream().flatMap(Collection::stream).distinct().limit(64L).toList()) {
         if (manager.getPlayerResolver().getAllAssignedRequests().contains(token)
            || manager.getRetryingRequestResolver().getAllAssignedRequests().contains(token)) {
            IRequest<?> request = manager.getRequestForToken(token);
            if (request != null && ColonyLogistics.isOpen(request.getState())) {
               if (request.getRequest() instanceof Tool tool) {
                  ItemStack received = ProvidenceSweep.findInReach(builder, token, tool, 1);
                  if (!received.isEmpty()) {
                     manager.overruleRequest(token, received);
                     return "confirmed delivered " + ingredientName(received) + " for the Builder";
                  }
               } else if (request.getRequest() instanceof Stack wanted) {
                  if (builder.getCitizenForRequest(token).isPresent()) {
                     ItemStack partial = BuilderBillReceipt.acknowledge(colony, builder, token);
                     if (!partial.isEmpty()) {
                        return "confirmed delivered " + ingredientName(partial) + " for the Builder";
                     }
                  } else {
                     int remaining = builder.getNeededResources()
                        .values()
                        .stream()
                        .filter(line -> wanted.matches(line.getItemStack()))
                        .mapToInt(line -> line.getAmount())
                        .sum();
                     if (remaining > 0) {
                        int required = Math.max(wanted.getMinimumCount(), Math.min(remaining, wanted.getCount()));
                        ItemStack stock = ProvidenceSweep.findInReach(builder, token, wanted, required);
                        if (!stock.isEmpty()) {
                           manager.overruleRequest(token, stock);
                           return "confirmed delivered " + ingredientName(stock) + " for the Builder";
                        }
                     }
                  }
               }
            }
         }
      }

      return null;
   }

   private static String founderHold(IColony colony) {
      if (EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)) {
         return "founding work suspended during defense emergency";
      }

      if (EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)) {
         return "founding work suspended during medical emergency";
      }

      List<ICitizenData> free = colony.getCitizenManager()
         .getCitizens()
         .stream()
         .limit(512L)
         .filter(c -> !c.isChild() && c.getJob() == null && c.getWorkBuilding() == null)
         .toList();
      if (free.isEmpty()) {
         ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
         if (hall != null && colony.getWorld() instanceof ServerLevel level && level.isLoaded(hall.getID())) {
            long low = colony.getCitizenManager().getCitizens().stream().filter(c -> !c.isChild() && c.getSaturation() < 8.0).count();
            int bread = EmergencySupplies.count(hall, s -> s.is(Items.BREAD));
            int grain = EmergencySupplies.count(hall, s -> s.is(Items.WHEAT));
            return "waiting for an available founding adult (all assigned; "
               + low
               + " adults below 8 saturation; Hall holds "
               + bread
               + " bread and "
               + grain
               + " wheat)";
         }
      }

      if (colony.getWorld() instanceof ServerLevel level) {
         LinkedHashMap<String, Integer> reasons = new LinkedHashMap<>();

         for (ICitizenData citizen : free) {
            String reason = workerUnavailableReason(colony, level, null, null, citizen);
            reasons.merge(reason == null ? "ready" : reason, 1, Integer::sum);
         }

         return "waiting for an available founding adult ("
            + free.size()
            + " unassigned: "
            + String.join(", ", reasons.entrySet().stream().map(entry -> entry.getValue() + " " + entry.getKey()).toList())
            + ")";
      } else {
         return "waiting for an available founding adult (" + free.size() + " unassigned; colony world unavailable)";
      }
   }

    private static boolean cooldownActive(TileEntityRack rack,String key,long now,int interval){
        long deadline=rack.getPersistentData().getLong(key);
        return deadline>now && deadline-now<=interval;
    }

    private static String establishFirstTable(final IColony colony, final ServerLevel level)
    {
        return establishFirstTable(colony,level,null);
    }

   private static String establishFirstTable(IColony colony, ServerLevel level, AbstractEntityCitizen mealWorker) {
      ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
      if (hall != null
         && !DashboardSiteSettings.protectedBuilding(colony, hall.getID())
         && allowed(colony, level, hall.getID(), null, ProtectedZones.footprintsFor(colony))
         && level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack) {
         AbstractEntityCitizen worker = mealWorker == null ? founder(colony, hall, workers(colony, level, null)) : mealWorker;
         if (worker == null) {
            return "waiting for an available founding adult";
         }

         if (rack.getPersistentData().contains("colonyautopilot:founding_table")
            && level.getBlockState(BlockPos.of(rack.getPersistentData().getLong("colonyautopilot:founding_table"))).is(Blocks.CRAFTING_TABLE)) {
            return "waiting for a clear approach between the founding table and the Town Hall rack";
         }

         if (cooldownActive(rack, "colonyautopilot:table_replacement_after", level.getGameTime(), 1200)) {
            return "waiting for the Builder to clear the founding worktable site";
         }

         WorkOrderBuilding order = colony.getWorkManager()
            .getWorkOrdersOfType(WorkOrderBuilding.class)
            .stream()
            .filter(work -> work.getLocation().equals(hall.getID()))
            .findFirst()
            .orElse(null);
         CompoundTag memory = rack.getPersistentData();
         LinkedHashSet<Long> used = new LinkedHashSet<>();
         if (order != null && memory.getInt("colonyautopilot:table_order") == order.getID()) {
            for (long site : memory.getLongArray("colonyautopilot:table_sites")) {
               used.add(site);
            }
         }

         List<BlockPos> sites = BlockPos.withinManhattanStream(hall.getID(), 2, mealWorker == null ? 0 : 1, 2)
            .<BlockPos>map(BlockPos::immutable)
            .filter(posx -> posx.distSqr(hall.getID()) > 0.0 && posx.distSqr(hall.getID()) <= 4.0 && !used.contains(posx.asLong()))
            .toList();
         if (sites.isEmpty()) {
            return "waiting for a clear worktable site outside previously cleared construction positions";
         }

         IItemHandlerModifiable inventory = rack.getInventory();
         ItemStack table = new ItemStack(Blocks.CRAFTING_TABLE);
         HutRecipeProcurement.Trial trial = new HutRecipeProcurement.Trial(inventory, null);
         HutRecipeProcurement.Search search = new HutRecipeProcurement.Search(level, 2);
         HutRecipeProcurement.Trial planned = trial.count(table) == 0 ? search.ensure(trial, table, new HashSet<>(), 0) : null;
         HutRecipeProcurement.Step planks = trial.count(table) != 0 || planned != null && !planned.steps.isEmpty() ? null : handPlanks(level, trial);
         if (trial.count(table) == 0 && (planned == null || planned.steps.isEmpty()) && planks == null) {
            return FoundingTimber.review(colony, level, hall, rack, worker);
         }

         if (!FoundingFood.approachFoundingTask(level, worker, hall.getID())) {
            return "founding adult is walking to the Town Hall stock";
         }

         if (trial.count(table) == 0) {
            HutRecipeProcurement.Step step = planks != null ? planks : planned.steps.getFirst();
            if (!trial.commit(inventory, step)) {
               return "founding materials changed during hand crafting";
            }

            rack.setChanged();
            worker.swing(InteractionHand.MAIN_HAND);
            stockChanged(colony);
            return "founding adult hand-crafted " + ingredientName(step.result());
         } else {
            FakePlayer owner = HutPlacement.owner(colony, level);
            if (!colony.getPermissions().hasPermission(owner, Action.PLACE_BLOCKS)) {
               return "founding table placement lacks permission";
            }

            for (BlockPos pos : sites) {
               if (allowed(colony, level, pos, null, ProtectedZones.footprintsFor(colony))
                  && level.mayInteract(owner, pos)
                  && !colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(b -> b != hall && b.isInBuilding(pos))
                  && level.getBlockState(pos).isAir()
                  && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
                  && level.getEntitiesOfClass(LivingEntity.class, new AABB(pos)).isEmpty()
                  && !(worker.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > 16.0)) {
                  for (int slot = 0; slot < inventory.getSlots(); slot++) {
                     if (ItemStack.matches(table, inventory.extractItem(slot, 1, true))) {
                        ItemStack paid = inventory.extractItem(slot, 1, false);
                        if (!paid.isEmpty()) {
                           ItemStack hand = owner.getMainHandItem();

                           try {
                              owner.setItemInHand(InteractionHand.MAIN_HAND, paid);
                              BlockHitResult hit = new BlockHitResult(Vec3.atBottomCenterOf(pos), Direction.UP, pos.below(), false);
                              owner.gameMode.useItemOn(owner, level, paid, InteractionHand.MAIN_HAND, hit);
                              if (level.getBlockState(pos).is(Blocks.CRAFTING_TABLE)) {
                                 rack.getPersistentData().putLong("colonyautopilot:founding_table", pos.asLong());
                                 rack.getPersistentData().putLong("colonyautopilot:table_replacement_after", level.getGameTime() + 1200L);
                                 if (order != null) {
                                    used.add(pos.asLong());
                                    memory.putInt("colonyautopilot:table_order", order.getID());
                                    memory.putLongArray("colonyautopilot:table_sites", used.stream().mapToLong(Long::longValue).toArray());
                                 }

                                 worker.swing(InteractionHand.MAIN_HAND);
                                 return "founding adult placed the paid crafting table";
                              }

                              return "native placement declined the founding crafting table";
                           } finally {
                              owner.setItemInHand(InteractionHand.MAIN_HAND, hand);
                              if (!level.getBlockState(pos).is(Blocks.CRAFTING_TABLE) && !paid.isEmpty()) {
                                 ItemStack excess = inventory.insertItem(slot, paid, false);
                                 if (!excess.isEmpty()) {
                                    Block.popResource(level, hall.getID(), excess);
                                 }
                              }

                              rack.setChanged();
                              stockChanged(colony);
                           }
                        }
                     }
                  }
               }
            }

            return "waiting for a clear, supported founding table site beside the Town Hall";
         }
      } else {
         return "waiting for accessible Town Hall storage";
      }
   }

   private static HutRecipeProcurement.Step fundedHutIngredient(ServerLevel level, HutRecipeProcurement.Trial source, ItemStack hut) {
      HutRecipeProcurement.Step direct = fundedHutIngredient(level, source, hut, false);
      return direct != null ? direct : fundedHutIngredient(level, source, hut, true);
   }

   private static HutRecipeProcurement.Step fundedHutIngredient(ServerLevel level, HutRecipeProcurement.Trial source, ItemStack hut, boolean inspectChild) {
      HashSet<Item> examined = new HashSet<>();

      for (RegistryRecipes.Template recipe : economy.hutTableRecipes(level, hut)) {
         for (List<ItemStack> choices : recipe.slots()) {
            if (!choices.stream()
               .anyMatch(
                  choice -> choice.isEmpty()
                     || source.count(choice)
                        >= recipe.slots().stream().filter(slot -> slot.stream().anyMatch(s -> ItemStack.isSameItemSameComponents(s, choice))).count()
               )) {
               for (ItemStack item : choices) {
                  if (examined.add(item.getItem())) {
                     if (examined.size() > 64) {
                        return null;
                     }

                     if (!inspectChild) {
                        for (RegistryRecipes.Template ingredient : economy.hutTableRecipes(level, item)) {
                           for (List<ItemStack> variant : RegistryRecipes.variants(ingredient, stack -> source.count(stack) > 0, source::count)) {
                              HutRecipeProcurement.Trial trial = new HutRecipeProcurement.Trial(source);
                              boolean paid = true;

                              for (ItemStack input : variant) {
                                 if (!input.isEmpty() && !trial.take(input)) {
                                    paid = false;
                                    break;
                                 }
                              }

                              if (paid && trial.count(hut) >= source.count(hut)) {
                                 RegistryRecipes.CraftingResult result = ingredient.tableResult(level, variant);
                                 if (result != null
                                    && ItemStack.isSameItemSameComponents(result.output(), item)
                                    && trial.insert(result.output())
                                    && result.remainders().stream().allMatch(trial::insert)) {
                                    return new HutRecipeProcurement.Step(result.output().copy(), HutRecipeProcurement.Trial.copies(trial.slots));
                                 }
                              }
                           }
                        }
                     } else if (choices.size() == 1 && !item.is(hut.getItem()) && TickBudget.optional()) {
                        TickBudget.spend(1);
                        HutRecipeProcurement.Step step = fundedHutIngredient(level, source, item, false);
                        if (step != null) {
                           return step;
                        }
                     }
                  }
               }
            }
         }
      }

      return null;
   }

    static String foundingMealCraft(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen actor,ItemStack wanted){
        return foundingMealCraft(colony,level,hall,actor,wanted,true);
    }

    static String foundingMealCraft(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen actor,ItemStack wanted,boolean collectStock){
        return foundingMealCraft(colony,level,hall,actor,wanted,collectStock,true);
    }

   static String foundingMealCraft(
      IColony colony, ServerLevel level, IBuilding hall, AbstractEntityCitizen actor, ItemStack wanted, boolean collectStock, boolean establishStation
   ) {
      if (!(level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack)) {
         return null;
      } else {
         String var19 = "colonyautopilot:food_storage_transfer";
         if (wanted.is(Items.BREAD) && actor.getPersistentData().contains("colonyautopilot:food_storage_transfer")) {
            CompoundTag transfer = actor.getPersistentData().getCompound("colonyautopilot:food_storage_transfer");
            String progress = relieveSeedOverflow(colony, level, actor, null, transfer);
            if (!transfer.contains("overflowSeeds")) {
               actor.getPersistentData().remove("colonyautopilot:food_storage_transfer");
            }

            return progress;
         } else {
            IItemHandlerModifiable inv = rack.getInventory();
            InventoryCitizen bag = actor.getCitizenData().getInventory();

            for (int i = 0; collectStock && i < inv.getSlots(); i++) {
               ItemStack unit = inv.extractItem(i, 1, true);
               if (unit.is(wanted.getItem())) {
                  boolean full = !ItemHandlerHelper.insertItemStacked(bag, unit, true).isEmpty();
                  if (!full || unit.is(Items.BREAD) && actor.getCitizenData().getSaturation() < 16.0 && FoodUtils.getFoodValue(unit, actor) > 0.0) {
                     if (!FoundingFood.approachFoundingTask(level, actor, hall.getID())) {
                        if (wanted.is(Items.BREAD)) {
                           FoundingFood.walkForMeal(level, actor, hall.getID(), hall.getID(), false, false);
                        }

                        return "walking to collect " + ingredientName(wanted);
                     }

                     if (unit.is(Items.BREAD) && FoundingFood.yieldLoaf(colony, level, hall, actor)) {
                        return null;
                     }
                     ItemStack paid = inv.extractItem(i, 1, false);
                     if (!paid.isEmpty()) {
                        if (full) {
                           ItemStackUtils.consumeFood(paid, actor, null);
                           rack.setChanged();
                           stockChanged(colony);
                           return "ate one paid loaf at the Town Hall with a full inventory";
                        }

                        ItemStack rest = ItemHandlerHelper.insertItemStacked(bag, paid, false);
                        if (!rest.isEmpty()) {
                           Block.popResource(level, hall.getID(), rest);
                        }

                        rack.setChanged();
                        stockChanged(colony);
                        return "collected " + ingredientName(wanted);
                     }
                  }
               }
            }

            if (wanted.is(Items.BREAD) && EmergencySupplies.count(hall, v -> v.is(Items.WHEAT)) < 3) {
               return null;
            }

            HutRecipeProcurement.Station station = station(colony, level, hall, rack, null, ProtectedZones.footprintsFor(colony));
            if (station == null) {
               return establishStation ? establishFirstTable(colony, level, actor) : null;
            }

            HutRecipeProcurement.Trial trial = new HutRecipeProcurement.Trial(inv, null);
            ItemStack target = collectStock ? wanted : wanted.copyWithCount(trial.count(wanted) + 1);
            HutRecipeProcurement.Trial plan = new HutRecipeProcurement.Search(level).ensure(trial, target, new HashSet<>(), 0);
            HutRecipeProcurement.Step next = plan != null && !plan.steps.isEmpty() ? plan.steps.getFirst() : null;
            if (next == null) {
               next = fundedHutIngredient(level, trial, wanted);
            }

            if (next == null
               && (
                  wanted.is(ItemTags.HOES)
                     || wanted.is(ItemTags.AXES)
                     || wanted.is(ItemTags.SHOVELS)
                     || wanted.is(ItemTags.PICKAXES)
                     || wanted.is(Items.WOODEN_SWORD)
                     || wanted.is(Items.STONE_SWORD)
               )) {
               next = handPlanks(level, trial, planks -> trial.count(planks) < 5);
            }

            if (next == null) {
               if (wanted.is(Items.BREAD)) {
                  String compact = compactDeliveryRack(level, actor, rack);
                  if (compact != null) {
                     return compact;
                  }

                  CompoundTag transfer = new CompoundTag();
                  String relief = relieveSeedOverflow(colony, level, actor, rack, transfer);
                  if (transfer.contains("overflowSeeds")) {
                     actor.getPersistentData().put("colonyautopilot:food_storage_transfer", transfer);
                  }

                  if (relief != null) {
                     return relief;
                  }
               }

               return null;
            } else if (!inReach(level, actor, station.table()) || !inReach(level, actor, hall.getID())) {
               BlockPos stand = workingStand(level, actor, station);
               if (stand == null) {
                  return "waiting for a reachable founding worktable approach for " + ingredientName(wanted);
               }

               if (wanted.is(Items.BREAD)) {
                  FoundingFood.walkForMeal(level, actor, stand, hall.getID(), true, !collectStock);
               } else {
                  FoundingFood.walkToStand(level, actor, stand);
               }

               return "walking to the founding worktable for " + ingredientName(wanted);
            } else {
               if (!trial.commit(inv, next)) {
                  return null;
               }

               recordFoundingTool(rack, next.result());
               actor.swing(InteractionHand.MAIN_HAND);
               rack.setChanged();
               stockChanged(colony);
               if (!collectStock && next.result().is(Items.BREAD)) {
                  FoundingFood.continueBaking(level, actor, WorkstationWalk.standingCell(level, actor), hall);
               }

               return "worked on " + ingredientName(wanted) + " for founding food";
            }
         }
      }
   }

    private static Step handPlanks(ServerLevel level,Trial source)
    {
        return handPlanks(level,source,planks->source.count(planks)<8);
    }

   private static HutRecipeProcurement.Step handPlanks(ServerLevel level, HutRecipeProcurement.Trial source, Predicate<ItemStack> needed) {
      for (ItemStack stack : source.slots) {
         if (stack.is(ItemTags.LOGS)) {
            ItemStack log = stack.copyWithCount(1);
            CraftingInput input = CraftingInput.of(1, 1, List.of(log));
            Optional<RecipeHolder<CraftingRecipe>> found = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
            if (!found.isEmpty()) {
               CraftingRecipe recipe = (CraftingRecipe)found.get().value();
               ItemStack result = recipe.assemble(input, level.registryAccess());
               if (!recipe.isSpecial() && result.is(ItemTags.PLANKS) && needed.test(result)) {
                  HutRecipeProcurement.Trial after = new HutRecipeProcurement.Trial(source);
                  if (after.take(log) && after.insert(result)) {
                     boolean fits = true;

                     for (ItemStack remainder : recipe.getRemainingItems(input)) {
                        if (!remainder.isEmpty() && !after.insert(remainder)) {
                           fits = false;
                           break;
                        }
                     }

                     if (fits) {
                        return new HutRecipeProcurement.Step(result, HutRecipeProcurement.Trial.copies(after.slots));
                     }
                  }
               }
            }
         }
      }

      return null;
   }

   private static List<HutRecipeProcurement.Station> stations(IColony colony, ServerLevel level, AddonApi.Region region) {
      ArrayList<HutRecipeProcurement.Station> result = new ArrayList<>();
      List<SiteSelector.Footprint> protectedPlots = ProtectedZones.footprintsFor(colony);
      int checked = 0;

      for (IBuilding building : colony.getServerBuildingManager()
         .getBuildings()
         .values()
         .stream()
         .limit(512L)
         .filter(HutRecipeProcurement::supplyBuilding)
         .sorted(Comparator.comparingInt(HutRecipeProcurement::supplyPriority).thenComparing(ISchematicProvider::getID))
         .toList()) {
         if (allowed(colony, level, building.getID(), region, protectedPlots)
            && !UpgradeDirector.tornDown(building)
            && !DashboardSiteSettings.protectedBuilding(colony, building.getID())
            && (!(building instanceof BuildingBuilder builder) || !builder.hasWorkOrder())) {
            for (BlockPos at : HutPlacement.storagePoints(building).limit(12L).toList()) {
               if (checked++ >= 12 || !TickBudget.optional()) {
                  return result;
               }

               if (allowed(colony, level, at, region, protectedPlots)
                  && level.getBlockEntity(at) instanceof TileEntityRack rack
                  && rack.getInventory().getSlots() <= 128) {
                  HutRecipeProcurement.Station station = station(colony, level, building, rack, region, protectedPlots);
                  if (station != null) {
                     result.add(station);
                  }
               }
            }
         }
      }

      return result;
   }

   private static HutRecipeProcurement.Station station(
      IColony colony, ServerLevel level, IBuilding building, TileEntityRack rack, AddonApi.Region region, List<SiteSelector.Footprint> protectedPlots
   ) {
      BlockPos at = rack.getBlockPos();
      TickBudget.spend(5);

      for (BlockPos cursor : BlockPos.betweenClosed(at.offset(-3, -1, -3), at.offset(3, 1, 3))) {
         if (level.isLoaded(cursor)
            && level.getBlockState(cursor).is(Blocks.CRAFTING_TABLE)
            && (
               building.isInBuilding(cursor)
                  || type(building) == ModBlocks.blockHutTownHall
                     && (
                        building.getID().distSqr(cursor) == 1.0
                           || rack.getPersistentData().contains("colonyautopilot:founding_table")
                              && rack.getPersistentData().getLong("colonyautopilot:founding_table") == cursor.asLong()
                     )
            )
            && allowed(colony, level, cursor, region, protectedPlots)) {
            for (BlockPos stand : BlockPos.withinManhattan(cursor, 2, 1, 2)) {
               if (stand.distSqr(at) <= 12.0
                  && allowed(colony, level, stand, region, protectedPlots)
                  && HousingCommutes.standable(level, stand)
                  && visibleFromStand(level, stand, at)
                  && visibleFromStand(level, stand, cursor)) {
                  return new HutRecipeProcurement.Station(building, rack, cursor.immutable(), stand.immutable());
               }
            }
         }
      }

      return null;
   }

   private static BlockPos workingStand(ServerLevel level, AbstractEntityCitizen worker, HutRecipeProcurement.Station station) {
      if (type(station.owner()) != ModBlocks.blockHutTownHall) {
         return station.stand();
      }

      IColony colony = station.owner().getColony();
      List<SiteSelector.Footprint> protectedPlots = ProtectedZones.footprintsFor(colony);
      return WorkstationWalk.reachableTableStand(
         level, worker, station.table(), station.rack().getBlockPos(), station.stand(), at -> allowed(colony, level, at, null, protectedPlots)
      );
   }

   private static boolean validStation(IColony colony, ServerLevel level, HutRecipeProcurement.Station station, AddonApi.Region region) {
      List<SiteSelector.Footprint> protectedPlots = ProtectedZones.footprintsFor(colony);
      BlockPos rack = station.rack().getBlockPos();
      return colony.getServerBuildingManager().getBuilding(station.owner().getID()) == station.owner()
         && allowed(colony, level, rack, region, protectedPlots)
         && HutPlacement.ownsStorage(station.owner(), rack)
         && level.getBlockEntity(rack) == station.rack()
         && allowed(colony, level, station.table(), region, protectedPlots)
         && level.getBlockState(station.table()).is(Blocks.CRAFTING_TABLE)
         && !DashboardSiteSettings.protectedBuilding(colony, station.owner().getID())
         && !(station.owner() instanceof BuildingBuilder builder && builder.hasWorkOrder());
   }

    static boolean allowed(final IColony colony, final ServerLevel level, final BlockPos pos, final Region region,
      final List<SiteSelector.Footprint> protectedPlots)
    {
        return AddonRuntime.inside(region, pos) && DistrictPlanning.claimedAnchor(colony, level, pos)
          && protectedPlots.stream().noneMatch(plot -> plot.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
    }

    private static Block type(final IBuilding building) { return building.getBuildingType().getBuildingBlock(); }

    private static boolean supplyBuilding(final IBuilding building)
    {
        return type(building) == ModBlocks.blockHutTownHall || type(building) == ModBlocks.blockHutWareHouse || building instanceof BuildingBuilder;
    }

   private static int supplyPriority(IBuilding building) {
      if (type(building) == ModBlocks.blockHutTownHall) {
         return 0;
      } else {
         return building instanceof BuildingBuilder ? 1 : 2;
      }
   }

    private static List<AbstractEntityCitizen> workers(final IColony colony, final ServerLevel level, final Region region)
    {
        return workers(colony, level, region, null);
    }

   private static List<AbstractEntityCitizen> workers(IColony colony, ServerLevel level, AddonApi.Region region, AbstractEntityCitizen continuingFieldWorker) {
      return !EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE) && !EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)
         ? colony.getCitizenManager()
            .getCitizens()
            .stream()
            .limit(512L)
            .filter(data -> workerUnavailableReason(colony, level, region, continuingFieldWorker, data) == null)
            .flatMap(data -> data.getEntity().stream())
            .toList()
         : List.of();
   }

    private static String workerUnavailableReason(final IColony colony, final ServerLevel level, final Region region,
      final AbstractEntityCitizen continuingFieldWorker, final ICitizenData data)
    {
        return workerUnavailableReason(colony,level,region,continuingFieldWorker,data,false);
    }

   private static String workerUnavailableReason(
      IColony colony, ServerLevel level, AddonApi.Region region, AbstractEntityCitizen continuingFieldWorker, ICitizenData data, boolean continuingDryCargo
   ) {
      if (data.isChild()) {
         return "children";
      } else {
         String military = ProviderMilitary.changeHold(data, MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, null);
         if (military != null) {
            return military;
         } else if (data.isAsleep()) {
            return "asleep";
         } else if (data.isPaused()) {
            return "paused";
         } else if (data.getSaturation() < 6.0) {
            return "hungry";
         } else if (CareerDirector.training(data)) {
            return "training";
         } else if (WorkforceDirector.protectedEmployment(colony, data)) {
            return "with protected employment";
         } else {
            AbstractEntityCitizen actor = (AbstractEntityCitizen)data.getEntity().orElse(null);
            if (actor == null) {
               return "unloaded";
            } else if (!actor.isAlive()) {
               return "not alive";
            } else if (actor.getTarget() != null) {
               return "in combat";
            } else if (actor.isSleeping()) {
               return "sleeping";
            } else if (FoundingFood.nativeResting(actor)) {
               return "returning to rest or finding a bed";
            } else if (actor.isPassenger()) {
               return "riding";
            } else if (actor.getHealth() < actor.getMaxHealth() * 0.8F) {
               return "injured";
            } else if (actor.level() != level) {
               return "in another dimension";
            } else if (actor != continuingFieldWorker && actor.getPersistentData().contains("colonyautopilot:pre_order_raw")) {
               return "preparing the current construction material bill";
            } else if (!continuingDryCargo && FoundingTimber.dryCargoReturnPending(actor)) {
               return "returning paid mining cargo to the Town Hall";
            } else if (FoundingGrain.holdsNewWork(level, actor)) {
               return "returning harvested wheat to the Town Hall";
            } else if (actor != continuingFieldWorker && FoundingFood.hasHarvestErrand(actor, level.getGameTime())) {
               return "gathering supplies";
            } else if (FoundingFood.hasHerdErrand(actor, level.getGameTime())) {
               return "leading livestock";
            } else if (FoundingFood.hasWoolErrand(actor, level.getGameTime())) {
               return "gathering bedding";
            } else if (FoundingFood.hasProspectingErrand(actor, level.getGameTime())) {
               return "prospecting for the native construction bill";
            } else if (!AddonRuntime.inside(region, actor.blockPosition())) {
               return "outside the requested area";
            } else {
               return !DistrictPlanning.claimedAnchor(colony, level, actor.blockPosition()) ? "outside the colony claim" : null;
            }
         }
      }
   }

   private static boolean serves(AbstractEntityCitizen worker, IBuilding owner) {
      ICitizenData data = worker.getCitizenData();
      return data.getWorkBuilding() == null && data.getJob() == null || availableNativeBuilder(data, owner);
   }

   private static boolean availableNativeBuilder(ICitizenData person, IBuilding owner) {
      if (owner instanceof BuildingBuilder builder
         && person.getWorkBuilding() == builder
         && person.getJob() instanceof JobBuilder job
         && job.getCitizen() == person
         && job.getWorkBuilding() == builder
         && !builder.hasWorkOrder()
         && !builder.getManualMode()
         && builder.getColony() == person.getColony()
         && person.getColony().getServerBuildingManager().getBuilding(builder.getID()) == builder
         && !UpgradeDirector.tornDown(builder)
         && !DashboardSiteSettings.protectedBuilding(person.getColony(), builder.getID())) {
         AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElse(null);
         if (actor != null
            && !onDelivery(actor)
            && !FoundingTimber.carrying(actor)
            && !CitizenWoodConversion.carrying(actor)
            && !CarpenterPrerequisite.carrying(actor)) {
            WorkerBuildingModule workers = (WorkerBuildingModule)builder.getModule(BuildingModules.BUILDER_WORK);
            return workers != null
               && job.getWorkModule() == workers
               && workers.hasAssignedCitizen(person)
               && BuildingUtils.canAutoHire(builder, workers.getHiringMode(), workers.getJobEntry());
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   static boolean inReach(ServerLevel level, AbstractEntityCitizen actor, BlockPos target) {
      Vec3 center = Vec3.atCenterOf(target);
      return actor.getEyePosition().distanceToSqr(center) <= 13.0
         && level.clip(new ClipContext(actor.getEyePosition(), center, net.minecraft.world.level.ClipContext.Block.OUTLINE, Fluid.NONE, actor))
            .getBlockPos()
            .equals(target);
   }

   static boolean visibleFromStand(ServerLevel level, BlockPos stand, BlockPos block) {
      Vec3 eyes = Vec3.atBottomCenterOf(stand).add(0.0, 1.5, 0.0);
      return eyes.distanceToSqr(Vec3.atCenterOf(block)) <= 13.0
         && level.clip(new ClipContext(eyes, Vec3.atCenterOf(block), net.minecraft.world.level.ClipContext.Block.OUTLINE, Fluid.NONE, CollisionContext.empty()))
            .getBlockPos()
            .equals(block);
   }

    private static boolean needsTimber(java.util.Collection<ItemStack> missing){
        return missing.stream().anyMatch(item->item.is(net.minecraft.tags.ItemTags.LOGS)
            || item.is(net.minecraft.tags.ItemTags.PLANKS) || item.is(net.minecraft.world.item.Items.STICK));
    }

    private static ItemStorage key(final ItemStack item) { return ColonyEconomy.key(item); }

   private record Attempt(Block hut, AddonApi.Region region, long at, String reason) {
   }

   private record BlockingBuilderTool(ICitizenData worker, IJob<?> job, AbstractEntityCitizen entity, IRequest<?> request, IWorkOrder order) {
   }

   private record Compaction(int source, int target, int count) {
      void apply(IItemHandler inventory) {
         ItemStack moved = inventory.extractItem(this.source, this.count, false);
         ItemStack remainder = inventory.insertItem(this.target, moved, false);
         if (!remainder.isEmpty()) {
            inventory.insertItem(this.source, remainder, false);
         }
      }
   }

   private record FieldWork(WeakReference<IColony> colony, BlockPos farm) {
   }

   record GuardToolTrip(ICitizenData worker, IJob<?> job, IBuilding workplace, IRequest<?> request) {
   }

   private record KitApproach(
      WeakReference<IColony> colony,
      WeakReference<ServerLevel> level,
      WeakReference<AbstractEntityCitizen> actor,
      WeakReference<ICitizenData> person,
      WeakReference<IJob<?>> job,
      WeakReference<IBuilding> workplace,
      boolean jobless,
      WeakReference<IBuilding> owner,
      WeakReference<TileEntityRack> rack,
      WeakReference<IItemHandlerModifiable> inventory,
      BlockPos table,
      BlockPos stand,
      GrowthDirector.KitGoal goal,
      ItemStack[] expected,
      List<HutRecipeProcurement.Step> steps,
      long issued
   ) {
   }

   private record NativeTableBill(ResourceLocation id, WeakReference<Recipe<?>> recipe, int grid, List<ItemStack> inputs) {
   }

   private static final class OperatingInputs {
      final ServerLevel level;
      final HutRecipeProcurement.Trial stock;
      final Map<ItemStorage, Integer> held = new LinkedHashMap<>();
      final Map<ItemStorage, ItemStack> missing = new LinkedHashMap<>();
      int visits;
      int cookingTicks;

      OperatingInputs(ServerLevel level, IItemHandlerModifiable inventory) {
         this.level = level;
         this.stock = new HutRecipeProcurement.Trial(inventory, null);
      }

      void require(ItemStack wanted, boolean smelting, Set<Item> route, int depth) {
         if (!wanted.isEmpty()) {
            int paid = Math.min(wanted.getCount(), this.stock.count(wanted));
            if (paid > 0) {
               this.stock.take(wanted.copyWithCount(paid));
               this.held.merge(HutRecipeProcurement.key(wanted), paid, Integer::sum);
            }

            int unpaid = wanted.getCount() - paid;
            if (unpaid != 0) {
               if (FoundingSmelting.smeltsInto(this.level, wanted, Items.IRON_INGOT)) {
                  this.miss(wanted.copyWithCount(unpaid));
               } else if (depth <= 4 && ++this.visits <= 32 && route.add(wanted.getItem())) {
                  try {
                     if (smelting && (wanted.is(Items.IRON_INGOT) || wanted.is(Items.STONE))) {
                        List<ItemStack> inputs = FoundingSmelting.inputs(this.level, wanted.getItem());
                        ItemStack material = inputs.stream().max(Comparator.comparingInt(this.stock::count)).orElse(ItemStack.EMPTY);
                        if (!material.isEmpty()) {
                           Optional<RecipeHolder<SmeltingRecipe>> recipe = this.level
                              .getRecipeManager()
                              .getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(material), this.level);
                           if (recipe.isPresent()) {
                              int output = ((SmeltingRecipe)recipe.get().value()).getResultItem(this.level.registryAccess()).getCount();
                              int batches = Math.ceilDiv(unpaid, Math.max(1, output));
                              this.cookingTicks = this.cookingTicks + batches * Math.max(1, ((SmeltingRecipe)recipe.get().value()).getCookingTime());
                              this.require(material.copyWithCount(batches), false, route, depth + 1);
                              return;
                           }
                        }
                     }

                     List<ItemStack> best = null;
                     int bestOutput = 1;
                     int bestMissing = Integer.MAX_VALUE;
                     ToIntFunction<ItemStack> preference = new HutRecipeProcurement.Search(this.level).ingredientPreference(this.stock);

                     for (RegistryRecipes.Template recipe : HutRecipeProcurement.economy.hutTableRecipes(this.level, wanted).stream().limit(8L).toList()) {
                        RegistryRecipes.Template ordered = new RegistryRecipes.Template(
                           recipe.id(),
                           recipe.recipe(),
                           recipe.output(),
                           recipe.grid(),
                           recipe.slots()
                              .stream()
                              .map(
                                 choices -> choices.size() >= 2 && !choices.stream().noneMatch(itemx -> itemx.is(Items.COBBLESTONE))
                                    ? choices.stream().sorted(Comparator.comparingInt(itemx -> itemx.is(Items.COBBLESTONE) ? 0 : 1)).toList()
                                    : choices
                              )
                              .toList()
                        );

                        for (List<ItemStack> variant : RegistryRecipes.variants(ordered, itemx -> !route.contains(itemx.getItem()), preference)
                           .stream()
                           .limit(4L)
                           .toList()) {
                           RegistryRecipes.CraftingResult verified = recipe.tableResult(this.level, variant);
                           if (verified != null) {
                              LinkedHashMap<ItemStorage, ItemStack> bill = new LinkedHashMap<>();

                              for (ItemStack item : variant) {
                                 if (!item.isEmpty()) {
                                    bill.merge(HutRecipeProcurement.key(item), item.copy(), (a, b) -> a.copyWithCount(a.getCount() + b.getCount()));
                                 }
                              }

                              int batches = Math.ceilDiv(unpaid, verified.output().getCount());
                              int deficit = bill.values()
                                 .stream()
                                 .mapToInt(itemx -> Math.max(0, itemx.getCount() * batches - preference.applyAsInt(itemx)))
                                 .sum();
                              if (deficit < bestMissing) {
                                 bestMissing = deficit;
                                 best = List.copyOf(bill.values());
                                 bestOutput = verified.output().getCount();
                              }
                           }
                        }
                     }

                     if (best == null) {
                        this.miss(wanted.copyWithCount(unpaid));
                        return;
                     }

                     int batches = Math.ceilDiv(unpaid, bestOutput);

                     for (ItemStack item : best) {
                        this.require(item.copyWithCount(item.getCount() * batches), smelting, route, depth + 1);
                     }
                  } finally {
                     route.remove(wanted.getItem());
                  }
               } else {
                  this.miss(wanted.copyWithCount(unpaid));
               }
            }
         }
      }

      void fuel() {
         if (this.cookingTicks > 0) {
            ItemStack fuel = Arrays.stream(this.stock.slots)
               .filter(
                  item -> !item.isEmpty()
                     && this.stock.count(item) > 0
                     && item.getBurnTime(RecipeType.SMELTING) > 0
                     && (item.is(Items.COAL) || item.is(Items.CHARCOAL) || item.is(ItemTags.PLANKS) || item.is(ItemTags.LOGS))
               )
               .max(Comparator.comparingInt(item -> item.getBurnTime(RecipeType.SMELTING)))
               .orElse(new ItemStack(Items.OAK_PLANKS));
            int burn = fuel.getBurnTime(RecipeType.SMELTING);
            if (burn > 0) {
               this.require(fuel.copyWithCount(Math.ceilDiv(this.cookingTicks, burn)), false, new HashSet<>(), 0);
            }
         }
      }

      void miss(ItemStack item) {
         this.missing.merge(HutRecipeProcurement.key(item), item, (a, b) -> a.copyWithCount(a.getCount() + b.getCount()));
      }
   }

   private static final class PreparedTableRun {
      final ColonyEconomy.PreparedTable debt;
      final Station study;
      final Map<ItemStorage, Integer> sourceStock;
      final Map<Item, Boolean> manualRecipes = new HashMap<>();
      boolean acted;

      PreparedTableRun(IColony colony, ColonyEconomy.PreparedTable debt) {
         this.debt = debt;
         this.study = null;
         this.sourceStock = HutRecipeProcurement.economy.availableHutCraftStock(colony, null);
      }

      PreparedTableRun(IColony colony, Station study) {
         this.debt = null;
         this.study = study;
         this.sourceStock = HutRecipeProcurement.economy.availableHutCraftStock(colony, null);
      }

      // Group only direct inputs of one approved bill. Alternative and
      // nested shortages retain the one-step search.
      List<ItemStack> load(IColony colony, ServerLevel level, Station station, List<ItemStack> missing) {
         if (study != null || missing.isEmpty()) { return missing; }
         var ingredient = missing.getFirst();
         int free = sourceStock.getOrDefault(key(ingredient), 0);
         if (free <= ingredient.getCount()) { return missing; }
         var current = economy.currentPreparedTable(colony, debt);
         if (current == null || current.wanted().getCount() < 2) { return missing; }
         var stock = new Trial(station.rack().getInventory(), null);
         for (var recipe : economy.hutTableRecipes(level, current.wanted()).stream().limit(8).toList()) {
            if (!mayCraft(colony, recipe)) { continue; }
            // An unambiguous mixed recipe (e.g. coarse dirt) can request
            // one stack per material. Each request is still revalidated by
            // the native courier, and each craft spends one real grid.
            if (recipe.slots().stream().allMatch(slot -> slot.size() <= 1)) {
               for (var grid : RegistryRecipes.variants(recipe, s -> true, stock::freeCount)) {
                  var result = recipe.tableResult(level, grid);
                  if (result == null || !result.remainders().isEmpty()
                        || !ItemStack.isSameItemSameComponents(result.output(), current.wanted())) { continue; }
                  var inputs = new HashMap<ItemStorage, Integer>();
                  grid.stream().filter(s -> !s.isEmpty()).forEach(s -> inputs.merge(key(s), s.getCount(), Integer::sum));
                  if (inputs.size() < 2 || missing.stream().anyMatch(s -> !inputs.containsKey(key(s)))) { continue; }
                  if (inputs.entrySet().stream().anyMatch(e ->
                        stock.freeCount(e.getKey().getItemStack()) + sourceStock.getOrDefault(e.getKey(), 0) < e.getValue())) { continue; }
                  return missing.stream().map(s -> {
                     int amount = ConstructionStock.ingredientLoad(current.wanted().getCount(), result.output().getCount(),
                        inputs.get(key(s)), stock.freeCount(s), sourceStock.getOrDefault(key(s), 0), s.getMaxStackSize());
                     return amount > s.getCount() ? s.copyWithCount(amount) : s;
                  }).toList();
               }
            }
            if (missing.size() != 1) { continue; }
            for (var grid : RegistryRecipes.variants(recipe, s -> ItemStack.isSameItemSameComponents(s, ingredient), stock::freeCount)) {
               if (grid.stream().anyMatch(s -> !s.isEmpty() && !ItemStack.isSameItemSameComponents(s, ingredient))) { continue; }
               var result = recipe.tableResult(level, grid);
               if (result == null || !result.remainders().isEmpty()) { continue; }
               int input = grid.stream().mapToInt(ItemStack::getCount).sum();
               int count = ConstructionStock.ingredientLoad(current.wanted().getCount(), result.output().getCount(),
                  input, stock.freeCount(ingredient), free, ingredient.getMaxStackSize());
               if (count > ingredient.getCount()) { return List.of(ingredient.copyWithCount(count)); }
            }
         }
         return missing;
      }

      boolean mayCraft(IColony colony, RegistryRecipes.Template recipe) {
         return ColonyEconomy.ordinaryPreparedTableRecipe(recipe)
            && (study == null || recipe.output().is(Items.ANVIL) || recipe.output().is(Items.IRON_BLOCK))
            && this.manualRecipes
               .computeIfAbsent(recipe.output().getItem(), ignored -> HutRecipeProcurement.economy.preparedHandCraft(colony, recipe.output()));
      }
   }

   private record RawProgress(String status, boolean transaction) {
   }

   private record RawReceiver(BlockPos owner, BlockPos rack, BlockPos crew, String design, long expires) {
   }

   private static final class Search {
      final ServerLevel level;
      final Map<ItemStorage, ItemStack> missing = new LinkedHashMap<>();
      final Map<ItemStorage, ItemStack> plankOutputs = new HashMap<>();
      int trials;
      final int gridLimit;
      final Predicate<RegistryRecipes.Template> permittedRecipe;
      final ToIntFunction<ItemStack> sourcePreference;

        Search(final ServerLevel level) { this(level,3); }

      Search(ServerLevel level, int gridLimit) {
         this(level, gridLimit, recipe -> true, item -> 0);
      }

      Search(ServerLevel level, int gridLimit, Predicate<RegistryRecipes.Template> permittedRecipe, ToIntFunction<ItemStack> sourcePreference) {
         this.level = level;
         this.gridLimit = gridLimit;
         this.permittedRecipe = permittedRecipe;
         this.sourcePreference = sourcePreference;
      }

      private ToIntFunction<ItemStack> ingredientPreference(HutRecipeProcurement.Trial base) {
         HashMap<ItemStorage, Integer> boards = new HashMap<>();
         HashSet<ItemStorage> seen = new HashSet<>();

         for (ItemStack log : base.slots) {
            if (log.is(ItemTags.LOGS) && seen.add(HutRecipeProcurement.key(log)) && base.freeCount(log) > 0) {
               ItemStack output = this.plankOutputs
                  .computeIfAbsent(
                     HutRecipeProcurement.key(log),
                     ignored -> {
                        CraftingInput input = CraftingInput.of(1, 1, List.of(log.copyWithCount(1)));
                        Optional<RecipeHolder<CraftingRecipe>> registered = this.level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, this.level);
                        return !registered.isEmpty() && !((CraftingRecipe)registered.get().value()).isSpecial()
                           ? ((CraftingRecipe)registered.get().value()).assemble(input, this.level.registryAccess())
                           : ItemStack.EMPTY;
                     }
                  );
               if (output.is(ItemTags.PLANKS)) {
                  boards.merge(HutRecipeProcurement.key(output), Math.min(256, output.getCount() * base.freeCount(log)), Integer::sum);
               }
            }
         }

         return item -> base.freeCount(item)
            + boards.getOrDefault(HutRecipeProcurement.key(item), 0)
            + Math.max(0, Math.min(256, this.sourcePreference.applyAsInt(item)));
      }

      HutRecipeProcurement.Trial ensure(HutRecipeProcurement.Trial base, ItemStack wanted, Set<Item> route, int depth) {
         if (base.freeCount(wanted) >= wanted.getCount()) {
            return base;
         }

         if (depth <= 4 && base.steps.size() < 12 && route.add(wanted.getItem())) {
            try {
               if (depth > 0 && this.sourcePreference.applyAsInt(wanted) > 0 && this.missing.size() < 16) {
                  this.missing
                     .merge(
                        HutRecipeProcurement.key(wanted),
                        wanted.copyWithCount(wanted.getCount() - base.freeCount(wanted)),
                        (previous, next) -> (ItemStack)(previous.getCount() >= next.getCount() ? previous : next)
                     );
                  return null;
               }

               List<RegistryRecipes.Template> templates = HutRecipeProcurement.economy
                  .hutTableRecipes(this.level, wanted)
                  .stream()
                  .filter(this.permittedRecipe)
                  .toList();

               for (RegistryRecipes.Template template : templates.stream().filter(recipe -> recipe.grid() <= this.gridLimit).limit(64L).toList()) {
                  if (!TickBudget.optional()) {
                     return null;
                  }

                  TickBudget.spend(1);

                  for (List<ItemStack> variant : RegistryRecipes.variants(template, item -> base.freeCount(item) > 0, base::freeCount)) {
                     HutRecipeProcurement.Trial trial;
                     for (trial = new HutRecipeProcurement.Trial(base);
                        trial != null && trial.freeCount(wanted) < wanted.getCount() && trial.steps.size() < 12;
                        trial = this.craft(trial, template, variant, route, depth)
                     ) {
                        HashMap<ItemStorage, Integer> bill = new HashMap<>();
                        variant.stream()
                           .filter(item -> !item.isEmpty())
                           .forEach(item -> bill.merge(HutRecipeProcurement.key(item), item.getCount(), Integer::sum));
                        boolean funded = true;

                        for (Entry<ItemStorage, Integer> entry : bill.entrySet()) {
                           if (trial.freeCount(entry.getKey().getItemStack()) < entry.getValue()) {
                              funded = false;
                              break;
                           }
                        }

                        if (!funded) {
                           break;
                        }
                     }

                     if (trial != null && trial.freeCount(wanted) >= wanted.getCount()) {
                        return trial;
                     }
                  }
               }

               if (templates.isEmpty() && depth > 0 && this.missing.size() < 16) {
                  this.missing.putIfAbsent(HutRecipeProcurement.key(wanted), wanted.copyWithCount(wanted.getCount() - base.freeCount(wanted)));
               }

               ToIntFunction<ItemStack> preference = this.ingredientPreference(base);

               for (RegistryRecipes.Template template : templates.stream().filter(recipe -> recipe.grid() <= this.gridLimit).limit(8L).toList()) {
                  for (List<ItemStack> variant : RegistryRecipes.variants(template, item -> item.getItem() != wanted.getItem(), preference)
                     .stream()
                     .limit(4L)
                     .toList()) {
                     if (++this.trials > 56 || !TickBudget.optional()) {
                        return null;
                     }

                     TickBudget.spend(2);
                     HutRecipeProcurement.Trial trial = new HutRecipeProcurement.Trial(base);

                     while (trial != null && trial.freeCount(wanted) < wanted.getCount() && trial.steps.size() < 12) {
                        trial = this.craft(trial, template, variant, route, depth);
                     }

                     if (trial != null && trial.freeCount(wanted) >= wanted.getCount()) {
                        return trial;
                     }
                  }
               }

               if (depth > 0 && this.missing.size() < 16) {
                  this.missing.putIfAbsent(HutRecipeProcurement.key(wanted), wanted.copyWithCount(wanted.getCount() - base.freeCount(wanted)));
               }

               return null;
            } finally {
               route.remove(wanted.getItem());
            }
         } else {
            return null;
         }
      }

      private HutRecipeProcurement.Trial craft(
         HutRecipeProcurement.Trial trial, RegistryRecipes.Template template, List<ItemStack> variant, Set<Item> route, int depth
      ) {
         LinkedHashMap<ItemStorage, ItemStack> bill = new LinkedHashMap<>();

         for (ItemStack ingredient : variant) {
            if (!ingredient.isEmpty()) {
               bill.merge(HutRecipeProcurement.key(ingredient), ingredient.copy(), (a, b) -> a.copyWithCount(a.getCount() + b.getCount()));
            }
         }

         ArrayList<ItemStack> unpaid = new ArrayList<>();

         for (Entry<ItemStorage, ItemStack> entry : bill.entrySet()) {
            ItemStack needed = entry.getValue();
            int held = Math.min(needed.getCount(), trial.freeCount(needed));
            trial.reserved.merge(entry.getKey(), held, Integer::sum);
            if (held < needed.getCount()) {
               unpaid.add(needed.copyWithCount(needed.getCount() - held));
            }
         }

         for (ItemStack missing : unpaid) {
            trial = this.ensure(trial, missing, route, depth + 1);
            if (trial == null) {
               return null;
            }

            trial.reserved.merge(HutRecipeProcurement.key(missing), missing.getCount(), Integer::sum);
         }

         if (trial.steps.size() >= 12) {
            return null;
         }

         RegistryRecipes.CraftingResult verified = template.tableResult(this.level, variant);
         if (verified == null) {
            return null;
         }

         for (ItemStack needed : bill.values()) {
            trial.reserved.merge(HutRecipeProcurement.key(needed), -needed.getCount(), Integer::sum);
            if (trial.freeCount(needed) < needed.getCount() || !trial.take(needed)) {
               return null;
            }
         }

         ItemStack output = verified.output();
         if (!trial.insert(output)) {
            return null;
         }

         for (ItemStack remainder : verified.remainders()) {
            if (!trial.insert(remainder)) {
               return null;
            }
         }

         trial.steps
            .add(
               new HutRecipeProcurement.Step(
                  output.copy(),
                  HutRecipeProcurement.Trial.copies(trial.slots),
                  new HutRecipeProcurement.NativeTableBill(
                     template.id(), new WeakReference<>(template.recipe()), template.grid(), variant.stream().<ItemStack>map(ItemStack::copy).toList()
                  )
               )
            );
         return trial;
      }
   }

   private record Station(IBuilding owner, TileEntityRack rack, BlockPos table, BlockPos stand) {
   }

   record Step(ItemStack result, ItemStack[] after, HutRecipeProcurement.NativeTableBill bill) {
      Step(ItemStack result, ItemStack[] after) {
         this(result, after, null);
      }
   }

   static final class Trial {
      final IItemHandlerModifiable policy;
      final ItemStack[] slots;
      final Map<ItemStorage, Integer> budget;
      final List<HutRecipeProcurement.Step> steps;
      final Map<ItemStorage, Integer> reserved = new HashMap<>();

      Trial(IItemHandlerModifiable inventory, Map<ItemStorage, Integer> available) {
         this.policy = inventory;
         this.slots = new ItemStack[inventory.getSlots()];

         for (int i = 0; i < this.slots.length; i++) {
            this.slots[i] = inventory.getStackInSlot(i).copy();
         }

         this.budget = available == null ? null : new HashMap<>(available);
         this.steps = new ArrayList<>();
      }

      Trial(HutRecipeProcurement.Trial previous) {
         this.policy = previous.policy;
         this.slots = copies(previous.slots);
         this.budget = previous.budget == null ? null : new HashMap<>(previous.budget);
         this.steps = new ArrayList<>(previous.steps);
         this.reserved.putAll(previous.reserved);
      }

        private static ItemStack[] copies(final ItemStack[] items) { return Arrays.stream(items).map(ItemStack::copy).toArray(ItemStack[]::new); }

      int count(ItemStack item) {
         int physical = Arrays.stream(this.slots).filter(stack -> ItemStack.isSameItemSameComponents(stack, item)).mapToInt(ItemStack::getCount).sum();
         return this.budget == null ? physical : Math.max(0, Math.min(physical, this.budget.getOrDefault(HutRecipeProcurement.key(item), 0)));
      }

      int freeCount(ItemStack item) {
         return this.count(item) - this.reserved.getOrDefault(HutRecipeProcurement.key(item), 0);
      }

      boolean take(ItemStack item) {
         if (this.count(item) < item.getCount()) {
            return false;
         }

         int needed = item.getCount();

         for (int i = 0; i < this.slots.length && needed > 0; i++) {
            ItemStack present = this.slots[i];
            if (ItemStack.isSameItemSameComponents(present, item)) {
               int used = Math.min(needed, present.getCount());
               present.shrink(used);
               if (present.isEmpty()) {
                  this.slots[i] = ItemStack.EMPTY;
               }

               needed -= used;
            }
         }

         if (this.budget != null) {
            this.budget.merge(HutRecipeProcurement.key(item), -item.getCount(), Integer::sum);
         }

         return true;
      }

      boolean insert(ItemStack item) {
         int remaining = item.getCount();

         for (int i = 0; i < this.slots.length && remaining > 0; i++) {
            ItemStack current = this.slots[i];
            if ((current.isEmpty() || ItemStack.isSameItemSameComponents(current, item)) && this.policy.isItemValid(i, item)) {
               int amount = Math.max(0, Math.min(remaining, Math.min(item.getMaxStackSize(), this.policy.getSlotLimit(i)) - current.getCount()));
               if (amount > 0) {
                  this.slots[i] = item.copyWithCount(current.getCount() + amount);
                  remaining -= amount;
               }
            }
         }

         if (this.budget != null) {
            this.budget.merge(HutRecipeProcurement.key(item), item.getCount() - remaining, Integer::sum);
         }

         return remaining == 0;
      }

      boolean commit(IItemHandlerModifiable rack, HutRecipeProcurement.Step step) {
         if (rack == this.policy && rack.getSlots() == this.slots.length) {
            for (int i = 0; i < this.slots.length; i++) {
               if (!ItemStack.matches(this.slots[i], rack.getStackInSlot(i))) {
                  return false;
               }
            }

            for (int i = 0; i < this.slots.length; i++) {
               if (!ItemStack.matches(this.slots[i], step.after()[i])) {
                  rack.setStackInSlot(i, step.after()[i].copy());
               }
            }

            return true;
         } else {
            return false;
         }
      }
   }

   record WorkshopHold(ItemStack item, long checked, String reason, List<Block> alternatives) {
   }
}
