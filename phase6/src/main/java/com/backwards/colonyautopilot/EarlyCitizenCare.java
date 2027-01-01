package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.backwards.colonyautopilot.mixin.RackOwnerAccessor;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.UnmodifiableIterator;
import com.google.common.reflect.TypeToken;
import com.minecolonies.api.MinecoloniesAPIProxy;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.ModBuildings;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.requestsystem.data.IDataStore;
import com.minecolonies.api.colony.requestsystem.data.IDataStoreManager;
import com.minecolonies.api.colony.requestsystem.location.ILocation;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.MinimumStack;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.requestsystem.token.StandardToken;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.crafting.RecipeStorage;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CraftingWorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.modules.NoPrivateCrafterWorkerModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingHospital;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer.FarmerFieldsModule;
import com.minecolonies.core.colony.jobs.AbstractJobGuard;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.colony.requestsystem.data.StandardDataStoreManager;
import com.minecolonies.core.colony.requestsystem.data.StandardRequestSystemBuildingDataStore;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import com.minecolonies.core.datalistener.DiseasesListener;
import com.minecolonies.core.datalistener.model.Disease;
import com.minecolonies.core.entity.ai.minimal.EntityAISickTask.DiseaseState;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.entity.pathfinding.navigation.EntityNavigationUtils;
import com.minecolonies.core.entity.pathfinding.navigation.MinecoloniesAdvancedPathNavigate;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.minecolonies.core.util.BuildingUtils;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.Map.Entry;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.wrapper.CombinedInvWrapper;

public final class EarlyCitizenCare {
   private static final String PREFIX = "Colony Autopilot early care / ";
   private static final String RECEIPTS = "colonyautopilot:early_care_requests";
   private static final int MAX_CURES = 8;
   private static final int MAX_RACKS = 64;
   private static final int MAX_SLOTS = 4096;
   private static final int MAX_REQUESTS = 2048;
   private static final int MAX_RECEIPTS = 16;
   private static final int MAX_CARGO = 64;
   private static final int MAX_RESIDENT_CURES = 16;
   private static final int WALK_TICKS = 1200;
   private static final Field BUILDING_REQUEST_STORE = buildingRequestStoreField();
   private static ColonyEconomy economy;
   private static final Map<EntityCitizen, EarlyCitizenCare.Visit> VISITS = new WeakHashMap<>();
   private static final Map<StackList, EarlyCitizenCare.Context> CREATING = new IdentityHashMap<>();

   private EarlyCitizenCare() {
   }

   static void useEconomy(ColonyEconomy value) {
      economy = value;
   }

   private static boolean canEatWhileWaiting(Context care) {
      ICitizenData person = care.person();
      if (person.getSaturation() > 2.5 || person.justAte() || person.isWorking()
            || care.job() != null && !care.job().canAIBeInterrupted() || !care.cargo().isEmpty()
            || person.getInventory().getSlots() > 128) { return false; }
      var inventory = person.getInventory();
      // Let native AI choose and debit the meal only when every edible option
      // is separate from the treatment bill and no parcel is being carried.
      for (int i = 0; i < inventory.getSlots(); i++) {
         ItemStack item = inventory.getStackInSlot(i);
         if (!item.isEmpty() && care.cures().stream().anyMatch(cure -> Disease.hasCureItem(cure).test(item))) {
            return false;
         }
      }
      int slot = com.minecolonies.api.util.FoodUtils.getBestFoodForCitizen(inventory, person, null);
      if (slot < 0 || slot >= inventory.getSlots()) { return false; }
      ItemStack food = inventory.getStackInSlot(slot);
      return !food.isEmpty() && com.minecolonies.api.util.FoodUtils.canEat(food, person.getHomeBuilding(), person.getWorkBuilding());
   }

   public static IState goToWorkHut(EntityCitizen patient) {
      EarlyCitizenCare.Context context = context(patient);


      if (context == null) {
         release(patient);
         return null;
      }

      List<IRequest<?>> requests = requests(context);
      List<TileEntityRack> racks = racks(context);
      if (requests != null && racks != null) {
         List<ItemStorage> missing = context.cures().stream().filter(cure -> !has(context, cure)).toList();
         if (missing.isEmpty()) {
            release(patient);
            return DiseaseState.CHECK_FOR_CURE;
         }

         EarlyCitizenCare.Visit previous = VISITS.get(patient);
         if (previous == null
            || previous.hut() == context.hut()
               && previous.job() == context.job()
               && previous.disease() == context.disease()
               && context.level().getGameTime() <= previous.until()) {
            EarlyCitizenCare.Stock selected = null;

            label98:
            for (ItemStorage cure : missing) {
               ItemStack item = cure.getItemStack().copyWithCount(1);
               if (!competing(context, item, requests) && freeStock(context, racks, item, requests) >= 1) {
                  Iterator var10 = racks.stream()
                     .sorted(
                        Comparator.<TileEntityRack>comparingInt(candidate -> previous != null && previous.rack().equals(candidate.getBlockPos()) ? 0 : 1)
                           .thenComparingDouble(candidate -> patient.distanceToSqr(Vec3.atCenterOf(candidate.getBlockPos())))
                     )
                     .toList()
                     .iterator();

                  while (true) {
                     if (var10.hasNext()) {
                        TileEntityRack rack = (TileEntityRack)var10.next();
                        IItemHandlerModifiable inventory = rack.getInventory();

                        for (int slot = 0; slot < inventory.getSlots(); slot++) {
                           ItemStack available = inventory.extractItem(slot, 1, true);
                           if (available.getCount() == 1 && Disease.hasCureItem(cure).test(available) && ItemStack.isSameItemSameComponents(item, available)) {
                              selected = new EarlyCitizenCare.Stock(rack, slot, available.copy());
                              break;
                           }
                        }

                        if (selected == null) {
                           continue;
                        }
                     }

                     if (selected != null) {
                        break label98;
                     }
                     break;
                  }
               }
            }

            if (selected == null) {
               selected = emergencyRemedy(context, missing, previous);
            }


            if (selected == null) {
               release(patient);
               requestMissing(patient, context, racks, requests, missing);
               if (canEatWhileWaiting(context)) {
                  return com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState.EATING;
               }
               return null;
            }

            BlockPos target = selected.rack().getBlockPos();
            if (!same(context, context(patient))
               || !verifiedSource(context, selected)
               || ProviderMilitary.changeHold(context.person(), MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, target) != null) {
               release(patient);
               return null;
            }

            if (HutRecipeProcurement.inReach(context.level(), patient, target)) {
               if (take(patient, context, selected)) {
                  release(patient);
                  return DiseaseState.CHECK_FOR_CURE;
               } else {
                  release(patient);
                  return null;
               }
            } else if (patient.blockPosition().distSqr(target) > 4096.0) {
               release(patient);
               return null;
            } else {
               EntityNavigationUtils.walkToPos(patient, target, 1, true);
               Object path = patient.getNavigation() instanceof MinecoloniesAdvancedPathNavigate nav ? nav.getPathResult() : null;
               VISITS.put(
                  patient,
                  new EarlyCitizenCare.Visit(
                     context.hut(), context.job(), context.disease(), target, previous == null ? context.level().getGameTime() + 1200L : previous.until(), path
                  )
               );
               return DiseaseState.GO_TO_HUT;
            }
         } else {
            release(patient);
            return null;
         }
      } else {
         release(patient);
         return null;
      }
   }

   private static boolean supplyAuthority(IColony colony) {
      return AutopilotConfig.realisticProgression(colony)
         && AutopilotConfig.productionPlanning(colony)
         && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
         && AdaptiveDevelopment.enabled(colony)
         && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
         && GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING);
   }

   public static boolean reservesNativeRemedies(IColony colony) {
      return colony != null
            && colony.getWorld() instanceof ServerLevel level
            && level.getServer().isSameThread()
            && supplyAuthority(colony)
            && colony.getServerBuildingManager().getBuildings().size() <= 512
            && colony.getCitizenManager().getCitizens().size() <= 512
            && !colony.getCitizenManager().getCitizens().stream().noneMatch(person -> !person.isChild())
         ? colony.getServerBuildingManager()
            .getBuildings()
            .values()
            .stream()
            .noneMatch(building -> building instanceof BuildingHospital && building.getBuildingLevel() > 0 && !UpgradeDirector.tornDown(building))
         : false;
   }

   public static int nativeRemedyReserve(IColony colony, ItemStack item) {
      if (item != null && !item.isEmpty() && ItemStack.isSameItemSameComponents(item, new ItemStack(item.getItem())) && reservesNativeRemedies(colony)) {
         List<Disease> diseases = DiseasesListener.getDiseases();
         if (diseases.size() > 64) {
            return 0;
         }

         for (Disease disease : diseases) {
            if (supported(disease) && disease.cureItems().stream().anyMatch(cure -> ItemStack.isSameItemSameComponents(cure.getItemStack(), item))) {
               int covered = 0;
               ServerLevel level = (ServerLevel)colony.getWorld();

               for (ICitizenData person : colony.getCitizenManager().getCitizens()) {
                  if (coveredResident(colony, level, person)) {
                     if (++covered == 16) {
                        break;
                     }
                  }
               }

               return covered;
            }
         }

         return 0;
      } else {
         return 0;
      }
   }

   private static boolean coveredResident(IColony colony, ServerLevel level, ICitizenData person) {
      IBuilding hut = destination(person);
      if (person.isChild()
         || person.isPaused()
         || person.getColony() != colony
         || colony.getCitizenManager().getCivilian(person.getId()) != person
         || !(
            person.getEntity().orElse(null) instanceof EntityCitizen actor
               && actor.isAlive()
               && !actor.isRemoved()
               && actor.level() == level
               && actor.getCitizenData() == person
               && person.getUUID().equals(actor.getUUID())
               && allowed(colony, level, actor.blockPosition())
               && hut != null
               && hut.getColony() == colony
               && colony.getServerBuildingManager().getBuilding(hut.getID()) == hut
               && hut.getBuildingLevel() > 0
               && !UpgradeDirector.tornDown(hut)
               && !DashboardSiteSettings.protectedBuilding(colony, hut.getID())
               && allowed(colony, level, hut.getID())
               && !WorkforceDirector.protectedEmployment(colony, person)
               && !CareerDirector.training(person)
               && ProviderMilitary.changeHold(person, MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, hut.getID()) == null
               && !EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
         )) {
         return false;
      }

      if (person.getJob() != null) {
         return hut.getModules(WorkerBuildingModule.class)
            .stream()
            .anyMatch(
               module -> module.getAssignedCitizen().stream().anyMatch(worker -> worker == person)
                  && BuildingUtils.canAutoHire(hut, module.getHiringMode(), module.getJobEntry())
            );
      }

      LivingBuildingModule living = (LivingBuildingModule)hut.getModule(LivingBuildingModule.class);
      return living != null && living.getHiringMode() != HiringMode.MANUAL && living.getHiringMode() != HiringMode.LOCKED;
   }

   private static boolean supported(Disease disease) {
      if (disease != null
         && disease.id().getNamespace().equals("minecolonies")
         && DiseasesListener.getDisease(disease.id()) == disease
         && !disease.cureItems().isEmpty()
         && disease.cureItems().size() <= 8) {
         Set<Item> seen = new HashSet<>();

         for (ItemStorage cure : disease.cureItems()) {
            ItemStack item = cure.getItemStack();
            if (item.isEmpty()
               || cure.getAmount() != 1
               || !seen.add(item.getItem())
               || !ItemStack.isSameItemSameComponents(item, new ItemStack(item.getItem()))
               || !Disease.hasCureItem(cure).test(item)) {
               return false;
            }
         }

         return true;
      } else {
         return false;
      }
   }

   public static boolean needsWarehouseSupply(IColony colony, ItemStack item) {
      if (colony != null
         && item != null
         && !item.isEmpty()
         && colony.getWorld() instanceof ServerLevel level
         && level.getServer().isSameThread()
         && colony.getCitizenManager().getCitizens().size() <= 512) {
         for (ICitizenData person : colony.getCitizenManager().getCitizens()) {
            Disease disease = person.getCitizenDiseaseHandler().getDisease();
            if (disease != null
               && disease.cureItems().size() <= 8
               && !disease.cureItems().stream().noneMatch(curex -> ItemStack.isSameItemSameComponents(curex.getItemStack(), item))
               && person.getEntity().orElse(null) instanceof EntityCitizen patient) {
               EarlyCitizenCare.Context context = context(patient, false);
               if (context != null && context.colony() == colony) {
                  Optional<ItemStorage> cure = context.cures()
                     .stream()
                     .filter(line -> ItemStack.isSameItemSameComponents(line.getItemStack(), item))
                     .findFirst();
                  if (!cure.isEmpty() && !has(context, cure.get())) {
                     List<TileEntityRack> racks = racks(context);
                     List<IRequest<?>> requests = requests(context);
                     if (racks != null
                        && requests != null
                        && freeStock(context, racks, item, requests) == 0
                        && requests.stream().noneMatch(request -> !settled((IRequest<?>)request) && owned(context, (IRequest<?>)request, item))) {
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
   }

   private static EarlyCitizenCare.Context context(EntityCitizen patient) {
      return context(patient, true);
   }

   private static EarlyCitizenCare.Context context(EntityCitizen patient, boolean mutation) {
      if (patient.level() instanceof ServerLevel level
         && level.getServer().isSameThread()
         && patient.getCitizenAI() != null
         && (mutation ? patient.getCitizenAI().getState() == DiseaseState.GO_TO_HUT : patient.getCitizenAI().getState() instanceof DiseaseState)
         && patient.isAlive()
         && !patient.isRemoved()
         && !patient.isSleeping()
         && !patient.isPassenger()
         && patient.getTarget() == null
         && !patient.getCitizenSleepHandler().isAsleep()
         && WorkstationWalk.entityActive(level, patient.blockPosition())) {
         ICitizenData person = patient.getCitizenData();
         IColony colony = person == null ? null : person.getColony();
         IBuilding hut = person == null ? null : destination(person);
         IJob<?> job = person == null ? null : person.getJob();
         if (colony != null
            && colony.getWorld() == level
            && person.getEntity().orElse(null) == patient
            && colony.getCitizenManager().getCivilian(person.getId()) == person
            && person.getUUID().equals(patient.getUUID())
            && !person.isChild()
            && !person.isPaused()
            && !person.isAsleep()
            && hut != null
            && hut.getColony() == colony
            && colony.getServerBuildingManager().getBuilding(hut.getID()) == hut
            && hut.getBuildingLevel() > 0
            && !UpgradeDirector.tornDown(hut)
            && colony.getServerBuildingManager().getBuildings().size() <= 512
            && supplyAuthority(colony)
            && !WorkforceDirector.protectedEmployment(colony, person)
            && !CareerDirector.training(person)
            && ProviderMilitary.changeHold(person, MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, hut.getID()) == null
            && !EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
            && !HutRecipeProcurement.onDelivery(patient)
            && !FoundingTimber.carrying(patient)
            && allowed(colony, level, hut.getID())
            && allowed(colony, level, patient.blockPosition())
            && !DashboardSiteSettings.protectedBuilding(colony, hut.getID())
            && colony.getServerBuildingManager().getBestBuilding(patient, BuildingHospital.class) == null) {
            Disease disease = person.getCitizenDiseaseHandler().getDisease();
            if (supported(disease) && person.getCitizenDiseaseHandler().isSick()) {
               List<ItemStack> cargo = cargo(person);
               if (cargo == null) {
                  return null;
               }

               for (ItemStorage cure : disease.cureItems()) {
                  ItemStack item = cure.getItemStack();
                  ItemStack first = firstCure(person.getInventory(), cure);
                  if (!first.isEmpty() && !ItemStack.isSameItemSameComponents(first, item) && !canWithdraw(person.getInventory(), first, cargo)) {
                     return null;
                  }
               }

               return new EarlyCitizenCare.Context(level, colony, person, hut, job, disease, List.copyOf(disease.cureItems()), cargo);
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

   // Native tavern beds are permanent homes for assigned residents.
   // Visitors have no reciprocal living-module assignment.
   private static boolean residential(IBuilding hut) {
      return hut != null && (hut.getBuildingType() == ModBuildings.home.get()
         || hut.getBuildingType() == ModBuildings.tavern.get());
   }

   private static IBuilding destination(ICitizenData person) {
      IBuilding work = person.getWorkBuilding();
      IJob<?> job = person.getJob();
      if (work == null && job == null) {
         IBuilding home = person.getHomeBuilding();
         if (residential(home)) {
            LivingBuildingModule living = (LivingBuildingModule)home.getModule(LivingBuildingModule.class);
            return living != null
                  && living.getClass() == (home.getBuildingType() == ModBuildings.tavern.get()
                       ? com.minecolonies.core.colony.buildings.modules.TavernLivingBuildingModule.class : LivingBuildingModule.class)
                  && living.getBuilding() == home
                  && living.getAssignedCitizen().stream().anyMatch(resident -> resident == person)
               ? home
               : null;
         } else {
            return null;
         }
      } else {
         return work != null
               && job != null
               && !(job instanceof AbstractJobGuard)
               && job.getClass().getName().startsWith("com.minecolonies.core.colony.jobs.")
               && job.getJobRegistryEntry().getKey().getNamespace().equals("minecolonies")
               && !work.getAllAssignedCitizen().stream().noneMatch(worker -> worker == person)
            ? work
            : null;
      }
   }

   private static String assignment(EarlyCitizenCare.Context context) {
      return context.job() == null ? "residence" : context.job().getJobRegistryEntry().getKey().toString();
   }

   private static boolean same(EarlyCitizenCare.Context before, EarlyCitizenCare.Context current) {
      return current != null
         && before.person() == current.person()
         && before.hut() == current.hut()
         && before.job() == current.job()
         && before.disease() == current.disease();
   }

   private static boolean allowed(IColony colony, ServerLevel level, BlockPos position) {
      return WorkstationWalk.entityActive(level, position)
         && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
         && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK)
         && HutRecipeProcurement.allowed(colony, level, position, null, ProtectedZones.footprintsFor(colony));
   }

   private static boolean storage(EarlyCitizenCare.Context context, TileEntityRack rack) {
      IBuilding hut = context.hut();
      BlockPos at = rack.getBlockPos();
      return context.level().getBlockEntity(at) == rack
         && allowed(context.colony(), context.level(), at)
         && (
            at.equals(hut.getID()) && hut.getTileEntity() == rack
               || HutPlacement.ownsStorage(hut, at) && hut.isInBuilding(at) && ((RackOwnerAccessor)rack).colonyautopilot$buildingPosition().equals(hut.getID())
         );
   }

   private static List<TileEntityRack> racks(EarlyCitizenCare.Context context) {
      if (context.hut().getContainers().size() > 64) {
         return null;
      }

      List<BlockPos> positions = Stream.concat(Stream.of(context.hut().getID()), context.hut().getContainers().stream()).distinct().sorted().toList();
      if (positions.size() > 64) {
         return null;
      }

      ArrayList<TileEntityRack> result = new ArrayList<>();
      int slots = 0;

      for (BlockPos at : positions) {
         if (!context.level().isLoaded(at)) {
            return null;
         }

         if (context.level().getBlockEntity(at) instanceof TileEntityRack rack && storage(context, rack)) {
            slots += rack.getInventory().getSlots();
            if (slots > 4096) {
               return null;
            }

            result.add(rack);
         }
      }

      return result.isEmpty() ? null : List.copyOf(result);
   }

   private static List<IRequest<?>> requests(EarlyCitizenCare.Context context) {
      return context.colony().getRequestManager() instanceof IStandardRequestManager manager
            && manager.getRequestIdentitiesDataStore().getIdentities().size() <= 2048
         ? List.copyOf(manager.getRequestIdentitiesDataStore().getIdentities().values())
         : null;
   }

   public static IState protectNativeCure(EntityCitizen patient) {
      ICitizenData person = patient.getCitizenData();
      if (person != null && person.getJob() instanceof JobDeliveryman) {
         Disease disease = person.getCitizenDiseaseHandler().getDisease();
         if (disease == null) {
            return null;
         } else {
            List<ItemStack> cargo = cargo(person);
            if (cargo == null) {
               return DiseaseState.GO_TO_HUT;
            } else if (cargo.isEmpty()) {
               return null;
            } else {
               return nativeCurePreservesCargo(person.getInventory(), disease.cureItems(), cargo) ? null : DiseaseState.GO_TO_HUT;
            }
         }
      } else {
         return null;
      }
   }

   // A cancelled delivery can disappear entirely before its carrier recovers.
   // With no live order, treat every item as cargo. Only doses bought during
   // this same illness may be spent, and only while the whole bag still matches.
   private record Treatment(Set<IToken<?>> tokens, Disease disease, long expires,
         List<ItemStack> protectedStock, List<ItemStack> after) {}
   private static final Map<JobDeliveryman, Treatment> TREATMENTS = new WeakHashMap<>();

   private static boolean abandoned(ICitizenData person, JobDeliveryman job, List<IToken<?>> tokens) {
      if (tokens.isEmpty() || tokens.size() > 64 || !job.getTaskQueue().isEmpty()
            || person.getInventory().getSlots() > 128 || !person.getCitizenDiseaseHandler().isSick()) { return false; }
      Set<IToken<?>> seen = new HashSet<>();
      for (var token : tokens) {
         if (token == null || !seen.add(token)
               || person.getColony().getRequestManager().getRequestForToken(token) != null) { return false; }
      }
      return true;
   }

   private static List<ItemStack> snapshot(InventoryCitizen bag) {
      List<ItemStack> result = new ArrayList<>();
      for (int i = 0; i < bag.getSlots(); i++) {
         ItemStack item = bag.getStackInSlot(i);
         if (item.isEmpty()) { continue; }
         var match = result.stream().filter(stack -> ItemStack.isSameItemSameComponents(stack, item)).findFirst();
         if (match.isEmpty()) { result.add(item.copy()); }
         else { match.get().setCount(Math.addExact(match.get().getCount(), item.getCount())); }
      }
      return List.copyOf(result);
   }

   private static List<ItemStack> protectedStock(ICitizenData person, JobDeliveryman job, List<IToken<?>> tokens) {
      Treatment paid = TREATMENTS.get(job);
      var held = snapshot(person.getInventory());
      if (paid != null && paid.disease() == person.getCitizenDiseaseHandler().getDisease()
            && person.getColony().getWorld().getGameTime() <= paid.expires()
            && paid.tokens().equals(Set.copyOf(tokens)) && paid.after().size() == held.size()
            && paid.after().stream().allMatch(item -> held.stream().anyMatch(other -> ItemStack.matches(item, other)))) {
         return paid.protectedStock();
      }
      return held;
   }

   private static List<ItemStack> cargo(ICitizenData person) {
      if (!(person.getJob() instanceof JobDeliveryman job)) {
         return List.of();
      } else if (job instanceof CourierMealCustody.NativeJob access && person.getInventory().getSlots() <= 4096) {
         try {
            CourierMealCustody.NativeState state = access.colonyautopilot$mealCustody();
            if (state != null && state.ongoing() != null && state.legacyCount() == 0 && state.ongoing().size() <= 64) {
               if (abandoned(person, job, state.ongoing())) {
                  return protectedStock(person, job, state.ongoing());
               }
               List<IToken<?>> queue = job.getTaskQueue();
               if (queue.size() > 2048) {
                  return null;
               }

               ArrayList<ItemStack> result = new ArrayList<>();
               Set<IToken<?>> seen = new HashSet<>();

               for (IToken<?> token : state.ongoing()) {
                  if (token == null || !seen.add(token)) { return null; }
                  var request = person.getColony().getRequestManager().getRequestForToken(token);
                  ItemStack stack;
                  if (queue.contains(token)) {
                     if (request == null || request.getState() != RequestState.IN_PROGRESS
                           || !(request.getRequest() instanceof Delivery delivery)) { return null; }
                     stack = delivery.getStack();
                  } else {
                     // A sick carrier may lose its queue while still carrying the
                     // original deliveries. Keep every witnessed unit reserved.
                     stack = access.colonyautopilot$observedParcel(token);
                     if (!queue.isEmpty() || request != null && (!(request.getRequest() instanceof Delivery delivery)
                           || !ItemStack.matches(delivery.getStack(), stack))) { return null; }
                  }
                  if (stack.isEmpty()) { return null; }
                  var existing = result.stream().filter(item -> ItemStack.isSameItemSameComponents(item, stack)).findFirst();
                  if (existing.isPresent()) {
                     long total = (long)existing.get().getCount() + stack.getCount();
                     if (total > Integer.MAX_VALUE) { return null; }
                     existing.get().setCount((int)total);
                  } else {
                     result.add(stack.copy());
                  }
               }

               for (ItemStack parcel : result) {
                  if (exactCount(person.getInventory(), parcel) < parcel.getCount()) {
                     return null;
                  }
               }

               return List.copyOf(result);
            } else {
               return null;
            }
         } catch (RuntimeException unavailable) {
            return null;
         }
      } else {
         return null;
      }
   }

   private static long exactCount(IItemHandler bag, ItemStack item) {
      long count = 0L;

      for (int slot = 0; slot < bag.getSlots(); slot++) {
         ItemStack stack = bag.getStackInSlot(slot);
         if (ItemStack.isSameItemSameComponents(stack, item)) {
            count += stack.getCount();
         }
      }

      return count;
   }

   private static ItemStack firstCure(IItemHandler bag, ItemStorage cure) {
      if (bag.getSlots() > 4096) {
         return ItemStack.EMPTY;
      }

      for (int slot = 0; slot < bag.getSlots(); slot++) {
         ItemStack stack = bag.getStackInSlot(slot);
         if (!stack.isEmpty() && Disease.hasCureItem(cure).test(stack)) {
            return stack;
         }
      }

      return ItemStack.EMPTY;
   }

   private static boolean canWithdraw(IItemHandler bag, ItemStack first, List<ItemStack> cargo) {
      if (first.isEmpty()) {
         return false;
      }

      long reserved = cargo.stream().filter(item -> ItemStack.isSameItemSameComponents(item, first)).mapToLong(ItemStack::getCount).sum();
      return exactCount(bag, first) > reserved;
   }

   private static boolean has(EarlyCitizenCare.Context context, ItemStorage cure) {
      InventoryCitizen bag = context.person().getInventory();
      return canWithdraw(bag, firstCure(bag, cure), context.cargo());
   }

   private static boolean nativeCurePreservesCargo(IItemHandler bag, List<ItemStorage> cures, List<ItemStack> cargo) {
      if (bag.getSlots() <= 4096 && cures.size() <= 8) {
         ItemStack[] after = new ItemStack[bag.getSlots()];

         for (int slot = 0; slot < after.length; slot++) {
            after[slot] = bag.getStackInSlot(slot).copy();
         }

         for (ItemStorage cure : cures) {
            for (ItemStack stack : after) {
               if (!stack.isEmpty() && Disease.hasCureItem(cure).test(stack)) {
                  stack.shrink(1);
                  break;
               }
            }
         }

         for (ItemStack parcel : cargo) {
            long retained = 0L;

            for (ItemStack stack : after) {
               if (ItemStack.isSameItemSameComponents(stack, parcel)) {
                  retained += stack.getCount();
               }
            }

            if (retained < parcel.getCount()) {
               return false;
            }
         }

         return true;
      } else {
         return false;
      }
   }

   private static int freeStock(EarlyCitizenCare.Context context, List<TileEntityRack> racks, ItemStack item) {
      return freeStock(context, racks, item, requests(context));
   }

   private static int freeStock(EarlyCitizenCare.Context context, List<TileEntityRack> racks, ItemStack item, List<IRequest<?>> requests) {
      if (racks != null && requests != null) {
         Map<IToken<?>, Integer> seeds = completedFarmerSeeds(context, item, requests);
         if (seeds == null) {
            return -1;
         }

         Map<ItemStorage, Integer> reserved = context.hut().reservedStacksExcluding(null);
         if (reserved != null && reserved.size() <= 4096) {
            long free = 0L;

            for (TileEntityRack rack : racks) {
               IItemHandlerModifiable inventory = rack.getInventory();

               for (int slot = 0; slot < inventory.getSlots(); slot++) {
                  ItemStack stack = inventory.getStackInSlot(slot);
                  if (ItemStack.isSameItemSameComponents(stack, item)) {
                     free += stack.getCount();
                  }
               }
            }

            long paidSeeds = seeds.values().stream().mapToLong(Integer::longValue).sum();
            if (free < paidSeeds) {
               return -1;
            }

            free -= paidSeeds;
            ItemStorage key = new ItemStorage(item);

            for (Entry<ItemStorage, Integer> entry : reserved.entrySet()) {
               if (entry.getKey() == null || entry.getValue() == null || entry.getValue() < 0) {
                  return -1;
               }

               if (entry.getKey().equals(key)) {
                  free -= entry.getValue().intValue();
               }
            }

            return (int)Math.min(2147483647L, Math.max(0L, free));
         } else {
            return -1;
         }
      } else {
         return -1;
      }
   }

   private static boolean settled(IRequest<?> request) {
      return request.getState() == RequestState.RECEIVED
         || (request.getState() == RequestState.CANCELLED || request.getState() == RequestState.FAILED)
            && request.getDeliveries().isEmpty()
            && !request.hasChildren();
   }

   private static boolean at(EarlyCitizenCare.Context context, ILocation location, BlockPos position) {
      return location != null && location.getDimension().equals(context.level().dimension()) && location.getInDimensionLocation().equals(position);
   }

   private static String description(EarlyCitizenCare.Context context, ItemStack item) {
      return "Colony Autopilot early care / "
         + context.person().getUUID()
         + " / "
         + context.disease().id()
         + " / "
         + BuiltInRegistries.ITEM.getKey(item.getItem());
   }

   public static boolean isCareSupply(IRequestManager manager, IRequest<?> request) {
      IColony colony = manager.getColony();
      ILocation location = request.getRequester().getLocation();
      return colony != null
         && location != null
         && colony.getDimension().equals(location.getDimension())
         && isCareSupply(request, (IBuilding)colony.getServerBuildingManager().getBuilding(location.getInDimensionLocation()));
   }

   public static boolean isCareSupply(IRequest<?> request, IBuilding destination) {
      if (destination != null
         && !request.hasParent()
         && request.getRequest() instanceof StackList list
         && list.getCount() == 1
         && list.getMinimumCount() == 1
         && list.getStacks().size() == 1
         && list.getDescription().startsWith("Colony Autopilot early care / ")
         && destination.getColony().getWorld() instanceof ServerLevel level
         && level.getServer().isSameThread()
         && destination.getColony().getServerBuildingManager().getBuilding(destination.getID()) == destination
         && request.getRequester().getId().equals(destination.getRequester().getId())
         && !destination.getOpenRequests(-1).stream().noneMatch(owned -> owned == request)
         && destination.getOpenRequestsByRequestableType().getOrDefault(TypeToken.of(StackList.class), List.of()).contains(request.getId())) {
         ItemStack item = (ItemStack)list.getStacks().getFirst();
         EarlyCitizenCare.Context creating = CREATING.get(list);
         if (creating != null
            && creating.hut() == destination
            && description(creating, item).equals(list.getDescription())
            && creating.person().getEntity().orElse(null) instanceof EntityCitizen actor
            && same(creating, context(actor))) {
            return true;
         }

         LivingBuildingModule living = (LivingBuildingModule)destination.getModule(LivingBuildingModule.class);
         Collection<ICitizenData> occupants = residential(destination) && living != null
            ? living.getAssignedCitizen()
            : destination.getAllAssignedCitizen();
         if (occupants.size() > 512) {
            return false;
         }

         for (ICitizenData person : occupants) {
            Disease disease = person.getCitizenDiseaseHandler().getDisease();
            if (destination(person) == destination
               && person.getColony() == destination.getColony()
               && destination.getColony().getCitizenManager().getCivilian(person.getId()) == person
               && !person.isChild()
               && disease != null
               && DiseasesListener.getDisease(disease.id()) == disease
               && disease.cureItems().size() <= 8
               && person.getEntity().orElse(null) != null
               && ((AbstractEntityCitizen)person.getEntity().orElseThrow()).getCitizenData() == person
               && ((AbstractEntityCitizen)person.getEntity().orElseThrow()).getUUID().equals(person.getUUID())
               && !disease.cureItems().stream().noneMatch(cure -> cure.getAmount() == 1 && ItemStack.isSameItemSameComponents(cure.getItemStack(), item))) {
               EarlyCitizenCare.Context owner = new EarlyCitizenCare.Context(
                  level, destination.getColony(), person, destination, person.getJob(), disease, disease.cureItems(), List.of()
               );
               if (owned(owner, request, item)) {
                  return true;
               }
            }
         }

         return false;
      } else {
         return false;
      }
   }

   private static boolean owned(EarlyCitizenCare.Context context, IRequest<?> request, ItemStack item) {
      if (request.getRequest() instanceof StackList list
         && description(context, item).equals(list.getDescription())
         && list.getCount() == 1
         && list.getMinimumCount() == 1
         && list.getStacks().size() == 1
         && ItemStack.isSameItemSameComponents(item, (ItemStack)list.getStacks().getFirst())
         && at(context, request.getRequester().getLocation(), context.hut().getID())) {
         ListTag receipts = ((AbstractEntityCitizen)context.person().getEntity().orElseThrow())
            .getPersistentData()
            .getList("colonyautopilot:early_care_requests", 10);
         if (receipts.size() > 16) {
            return false;
         }

         for (Tag value : receipts) {
            CompoundTag entry = (CompoundTag)value;
            if (entry.hasUUID("token")
               && entry.getUUID("token").equals(request.getId().getIdentifier())
               && entry.hasUUID("patient")
               && entry.getUUID("patient").equals(context.person().getUUID())
               && entry.getString("disease").equals(context.disease().id().toString())
               && entry.getLong("hut") == context.hut().getID().asLong()
               && entry.getString("job").equals(assignment(context))
               && entry.getString("item").equals(BuiltInRegistries.ITEM.getKey(item.getItem()).toString())) {
               return true;
            }
         }

         return false;
      } else {
         return false;
      }
   }

   private static boolean ownTree(EarlyCitizenCare.Context context, IRequest<?> request, ItemStack item) {
      Set<IToken<?>> seen = new HashSet<>();
      IRequest<?> current = request;

      for (int depth = 0; current != null && depth < 16 && seen.add(current.getId()); depth++) {
         if (owned(context, current, item)) {
            return true;
         }

         if (current.getParent() == null) {
            return false;
         }

         current = context.colony().getRequestManager().getRequestForToken(current.getParent());
      }

      return false;
   }

   private static boolean workStorage(EarlyCitizenCare.Context context, ILocation location) {
      return location != null
         && location.getDimension().equals(context.level().dimension())
         && (location.getInDimensionLocation().equals(context.hut().getID()) || context.hut().getContainers().contains(location.getInDimensionLocation()));
   }

   private static boolean competing(EarlyCitizenCare.Context context, ItemStack item, List<IRequest<?>> requests) {
      Map<IToken<?>, Integer> seeds = completedFarmerSeeds(context, item, requests);
      if (seeds == null) {
         return true;
      }

      for (IRequest<?> request : requests) {
         if (!settled(request)) {
            boolean parcel = request.getRequest() instanceof Delivery delivery
               && ItemStack.isSameItemSameComponents(delivery.getStack(), item)
               && (workStorage(context, delivery.getStart()) || workStorage(context, delivery.getTarget()));
            boolean demand = request.getRequest() instanceof IDeliverable deliverable
               && deliverable.matches(item)
               && workStorage(context, request.getRequester().getLocation());
            boolean pickup = request.getRequest() instanceof Pickup && workStorage(context, request.getRequester().getLocation());
            if ((parcel || demand || pickup)
               && !ownTree(context, request, item)
               && !unfundedCookMenuDemand(context, request, item)
               && !unfundedSeedDemand(context, request, item)
               && !seeds.containsKey(request.getId())) {
               return true;
            }
         }
      }

      return false;
   }

   // Sick workers can lose their active field while their paid seed receipt
   // is still open. Never select a new field or guess between multiple plots.
   private static com.minecolonies.api.colony.buildingextensions.IBuildingExtension seedField(FarmerFieldsModule fields) {
      var current = fields.getCurrentExtension();
      if (current != null) { return current; }
      var plots = fields.getOwnedExtensions();
      return plots.size() == 1 ? plots.iterator().next() : null;
   }

   private static Map<IToken<?>, Integer> completedFarmerSeeds(EarlyCitizenCare.Context context, ItemStack item, List<IRequest<?>> requests) {
      if (context.hut().getClass() == BuildingFarmer.class && context.job() != null && context.job().getClass() == JobFarmer.class) {
         ArrayList<IRequest<?>> candidates = new ArrayList<>();

         for (IRequest<?> request : requests) {
            if (request.getState() == RequestState.COMPLETED
               && request.getRequest().getClass() == Stack.class
               && ((Stack)request.getRequest()).matches(item)
               && workStorage(context, request.getRequester().getLocation())) {
               if (candidates.size() == 64) {
                  return null;
               }

               candidates.add(request);
            }
         }

         if (candidates.isEmpty()) {
            return Map.of();
         }

         BuildingFarmer farm = (BuildingFarmer)context.hut();
         JobFarmer job = (JobFarmer)context.job();
         CraftingWorkerBuildingModule workers = (CraftingWorkerBuildingModule)farm.getModule(BuildingModules.FARMER_CRAFT);
         FarmerFieldsModule fields = (FarmerFieldsModule)farm.getModule(BuildingModules.FARMER_FIELDS);
         if (job.getCitizen() == context.person()
            && workers != null
            && workers.hasAssignedCitizen(context.person())
            && BuildingUtils.canAutoHire(farm, workers.getHiringMode(), workers.getJobEntry())
            && fields != null
            && !fields.assignManually()
            && seedField(fields) instanceof FarmField field
            && farm.getID().equals(field.getBuildingId())
            && context.colony().getServerBuildingManager().getMatchingBuildingExtension(field.getId()) == field
            && allowed(context.colony(), context.level(), field.getPosition())
            && ItemStack.isSameItemSameComponents(NativeFarmerDump.seed(field), item)
            && ItemStack.isSameItemSameComponents(item, new ItemStack(item.getItem()))
            && !farm.getModules(MinimumStockModule.class).stream().anyMatch(module -> module.isStocked(item))) {
            Map<IToken<?>, Integer> paid = new HashMap<>();
            Set<ItemStack> seenOutputs = Collections.newSetFromMap(new IdentityHashMap<>());

            for (IRequest<?> request : candidates) {
               Stack demand = (Stack)request.getRequest();
               if (!request.hasParent()
                  && !request.hasChildren()
                  && context.colony().getRequestManager().getRequestForToken(request.getId()) == request
                  && at(context, request.getRequester().getLocation(), farm.getID())
                  && request.getRequester().getId().equals(farm.getRequester().getId())
                  && demand.canBeResolvedByBuilding()
                  && demand.matchDamage()
                  && demand.matchNBT()
                  && demand.getResult().isEmpty()
                  && demand.getMinimumCount() == 1
                  && demand.getCount() == item.getMaxStackSize()
                  && demand.getCount() <= 64
                  && ItemStack.isSameItemSameComponents(demand.getStack(), item)) {
                  ImmutableList<ItemStack> deliveries = request.getDeliveries();
                  if (!deliveries.isEmpty() && deliveries.size() <= 64) {
                     long quantity = 0L;
                     UnmodifiableIterator var17 = deliveries.iterator();

                     while (var17.hasNext()) {
                        ItemStack output = (ItemStack)var17.next();
                        if (output.isEmpty() || output.getCount() < 1 || !seenOutputs.add(output) || !ItemStack.isSameItemSameComponents(output, item)) {
                           return null;
                        }

                        quantity += output.getCount();
                        if (quantity > demand.getCount()) {
                           return null;
                        }
                     }

                     if (quantity >= 1L && paid.put(request.getId(), (int)quantity) == null) {
                        continue;
                     }

                     return null;
                  }

                  return null;
               }

               return null;
            }

            return ownsCompletedSeeds(context, paid.keySet()) ? Map.copyOf(paid) : null;
         } else {
            return null;
         }
      } else {
         return Map.of();
      }
   }

   private static Field buildingRequestStoreField() {
      try {
         Field field = AbstractBuilding.class.getDeclaredField("rsDataStoreToken");
         return field.trySetAccessible() ? field : null;
      } catch (NoSuchFieldException | SecurityException unavailable) {
         return null;
      }
   }

   private static boolean ownsCompletedSeeds(EarlyCitizenCare.Context context, Set<IToken<?>> roots) {
      if (BUILDING_REQUEST_STORE == null) {
         return false;
      }

      try {
         if (BUILDING_REQUEST_STORE.get(context.hut()) instanceof IToken<?> token) {
            IDataStoreManager manager = context.colony().getRequestManager().getDataStoreManager();
            if (manager.getClass() != StandardDataStoreManager.class) {
               return false;
            }

            IDataStore existing = manager.get(token, () -> {
               throw new IllegalStateException("Missing native request store");
            });
            if (existing instanceof StandardRequestSystemBuildingDataStore data
               && existing.getClass() == StandardRequestSystemBuildingDataStore.class
               && data.getId() != null
               && token.equals(data.getId())) {
               Map<Integer, Collection<IToken<?>>> completed = data.getCompletedRequestsByCitizen();
               if (completed != null && completed.size() <= 2048) {
                  Set<IToken<?>> seen = new HashSet<>();
                  Set<IToken<?>> owned = new HashSet<>();

                  for (Entry<Integer, Collection<IToken<?>>> entry : completed.entrySet()) {
                     if (entry.getKey() == null || entry.getValue() == null || entry.getValue().size() > 2048 - seen.size()) {
                        return false;
                     }

                     for (IToken<?> id : entry.getValue()) {
                        if (id == null || !seen.add(id)) {
                           return false;
                        }

                        if (roots.contains(id)) {
                           if (entry.getKey() != context.person().getId()) {
                              return false;
                           }

                           owned.add(id);
                        }
                     }
                  }

                  Map<IToken<?>, Integer> openOwners = data.getCitizensByRequest();
                  return owned.containsAll(roots)
                     && openOwners != null
                     && openOwners.size() <= 2048
                     && roots.stream().noneMatch(openOwners::containsKey)
                     && !listedOrUnknown(data.getOpenRequestsByCitizen(), roots)
                     && !listedOrUnknown(data.getOpenRequestsByRequestableType(), roots);
               } else {
                  return false;
               }
            } else {
               return false;
            }
         } else {
            return false;
         }
      } catch (IllegalAccessException | IllegalArgumentException | IllegalStateException unavailable) {
         return false;
      }
   }

   private static boolean listedOrUnknown(Map<?, ? extends Collection<IToken<?>>> index, Set<IToken<?>> roots) {
      if (index != null && index.size() <= 2048) {
         int count = 0;

         for (Entry<?, ? extends Collection<IToken<?>>> entry : index.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null || entry.getValue().size() > 2048 - count) {
               return true;
            }

            count += entry.getValue().size();

            for (IToken<?> id : entry.getValue()) {
               if (id == null || roots.contains(id)) {
                  return true;
               }
            }
         }

         return false;
      } else {
         return true;
      }
   }

   // MineColonies normally uses any matching insertion to complete a waiting
   // order. A one-item medical delivery already belongs to another request.
   private static final ThreadLocal<JobDeliveryman> DEPOSIT = new ThreadLocal<>();

   public static ItemStack depositing(JobDeliveryman courier, java.util.function.Supplier<ItemStack> insert) {
      JobDeliveryman previous = DEPOSIT.get();
      DEPOSIT.set(courier);
      try { return insert.get(); }
      finally {
         if (previous == null) { DEPOSIT.remove(); } else { DEPOSIT.set(previous); }
      }
   }

   public static boolean medicalDeposit(IBuilding building, ItemStack stack) {
      JobDeliveryman courier = DEPOSIT.get();
      if (courier == null || !(building instanceof BuildingFarmer farm) || stack.getCount() != 1
            || courier.getCitizen().getColony() != farm.getColony() || farm.getAllAssignedCitizen().size() > 16) { return false; }
      IRequest<?> task = courier.getCurrentTask();
      if (task == null || task.getState() != RequestState.IN_PROGRESS || !(task.getRequest() instanceof Delivery delivery)
            || delivery.getStack().getCount() != 1 || !ItemStack.isSameItemSameComponents(stack, delivery.getStack())
            || farm.getColony().getRequestManager().getRequestForToken(task.getId()) != task) { return false; }
      if (!task.hasParent() || !farm.getID().equals(delivery.getTarget().getInDimensionLocation())
            || !farm.getColony().getDimension().equals(delivery.getTarget().getDimension())) { return false; }
      IRequest<?> parent = farm.getColony().getRequestManager().getRequestForToken(task.getParent());
      return parent != null && parent.getChildren().contains(task.getId()) && isCareSupply(parent, farm)
            && parent.getRequest() instanceof StackList order && order.matches(stack);
   }

   // The warehouse withholds a finite medical reserve from ordinary seed orders.
   // An empty, unfunded planting request cannot claim that reserve. A child route,
   // delivery or completed output still goes through the ordinary custody checks.
   private static boolean unfundedSeedDemand(Context context, IRequest<?> request, ItemStack item) {
      return request.getState() == RequestState.IN_PROGRESS && seedOrder(context, request, item);
   }

   private static boolean seedOrder(Context context, IRequest<?> request, ItemStack item) {
      if (!(context.hut() instanceof BuildingFarmer farm) || farm.getClass() != BuildingFarmer.class
            || !(context.job() instanceof JobFarmer farmer) || farmer.getClass() != JobFarmer.class
            || farmer.getCitizen() != context.person() || request.getRequest().getClass() != Stack.class
            || request.hasParent() || request.hasChildren()
            || !request.getDeliveries().isEmpty() || !at(context, request.getRequester().getLocation(), farm.getID())
            || !request.getRequester().getId().equals(farm.getRequester().getId())
            || context.colony().getRequestManager().getRequestForToken(request.getId()) != request
            || farm.getOpenRequests(context.person().getId()).stream().noneMatch(open -> open == request)) {
         return false;
      }
      Stack demand = (Stack) request.getRequest();
      if (!demand.canBeResolvedByBuilding() || !demand.matchDamage() || !demand.matchNBT()
            || !demand.getResult().isEmpty() || demand.getMinimumCount() != 1 || demand.getCount() != item.getMaxStackSize()
            || demand.getCount() > 64 || !ItemStack.isSameItemSameComponents(demand.getStack(), item)
            || !ItemStack.isSameItemSameComponents(item, new ItemStack(item.getItem()))
            || farm.getModules(MinimumStockModule.class).stream().anyMatch(module -> module.isStocked(item))) {
         return false;
      }
      var workers = farm.getModule(BuildingModules.FARMER_CRAFT);
      var fields = farm.getModule(BuildingModules.FARMER_FIELDS);
      if (workers == null || !workers.hasAssignedCitizen(context.person())
            || !BuildingUtils.canAutoHire(farm, workers.getHiringMode(), workers.getJobEntry())
            || fields == null || fields.assignManually() || fields.getOwnedExtensions().size() > 16) {
         return false;
      }
      return fields.getOwnedExtensions().stream().anyMatch(extension -> extension instanceof FarmField field
            && farm.getID().equals(field.getBuildingId())
            && context.colony().getServerBuildingManager().getMatchingBuildingExtension(field.getId()) == field
            && allowed(context.colony(), context.level(), field.getPosition())
            && ItemStack.isSameItemSameComponents(NativeFarmerDump.seed(field), item));
   }

   private static boolean unfundedCookMenuDemand(EarlyCitizenCare.Context context, IRequest<?> request, ItemStack item) {
      if (context.hut().getClass() == BuildingCook.class
         && context.job() != null
         && context.job().getClass() == JobCook.class
         && request.getRequest().getClass() == MinimumStack.class
         && !request.hasParent()
         && !request.hasChildren()
         && request.getDeliveries().isEmpty()
         && request.getState() == RequestState.IN_PROGRESS
         && context.colony().getRequestManager().getRequestForToken(request.getId()) == request
         && at(context, request.getRequester().getLocation(), context.hut().getID())
         && request.getRequester().getId().equals(context.hut().getRequester().getId())
         && !context.hut().getOpenRequests(-1).stream().noneMatch(owned -> owned == request)
         && context.hut().getOpenRequestsByRequestableType().getOrDefault(TypeToken.of(MinimumStack.class), List.of()).contains(request.getId())) {
         MinimumStack demand = (MinimumStack)request.getRequest();
         if (!demand.canBeResolvedByBuilding()
            && !demand.matchDamage()
            && demand.matchNBT()
            && demand.getResult().isEmpty()
            && demand.getMinimumCount() == 1
            && demand.getCount() >= 1
            && demand.getCount() <= Math.min(64, item.getMaxStackSize())
            && ItemStack.isSameItemSameComponents(demand.getStack(), item)
            && !context.hut().getModules(MinimumStockModule.class).stream().anyMatch(module -> module.isStocked(item))) {
            NoPrivateCrafterWorkerModule workers = (NoPrivateCrafterWorkerModule)context.hut().getModule(BuildingModules.COOK_WORK);
            RestaurantMenuModule menu = (RestaurantMenuModule)context.hut().getModule(BuildingModules.RESTAURANT_MENU);
            if (workers != null
               && workers.hasAssignedCitizen(context.person())
               && BuildingUtils.canAutoHire(context.hut(), workers.getHiringMode(), workers.getJobEntry())
               && menu != null
               && menu.getMenu().size() <= 64) {
               for (ItemStorage food : menu.getMenu()) {
                  if (MinecoloniesAPIProxy.getInstance().getFurnaceRecipes().getFirstSmeltingRecipeByResult(food) instanceof RecipeStorage nativeRecipe
                     && nativeRecipe.getInput().size() == 1
                     && ((ItemStorage)nativeRecipe.getInput().getFirst()).getAmount() == 1
                     && ItemStack.isSameItemSameComponents(((ItemStorage)nativeRecipe.getInput().getFirst()).getItemStack(), item)) {
                     return true;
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

   // A sick courier cannot deliver its own remedy. On an entirely sick
   // roster, allow an empty courier or verified native deliveries. The
   // cargo() check rejects unknown or legacy custody. The native cure and
   // withdrawal guards still require every paid parcel unit to remain.
   private static IBuilding emergencyWarehouse(Context care) {
      if (economy == null || !(care.job() instanceof JobDeliveryman)
            || care.colony().getCitizenManager().getCitizens().size() > 512) { return null; }
      // At critical hunger a courier can be stranded in disease AI
      // while a healthy colleague is busy. Allow only an empty carrier
      // or verified parcels, preserving the normal surplus checks.
      if (care.person().getSaturation() > 2.5) {
         for (var other : care.colony().getCitizenManager().getCitizens()) {
            if (other.getJob() instanceof JobDeliveryman && !other.getCitizenDiseaseHandler().isSick()) { return null; }
         }
      }
      var sites = ColonyEconomy.registeredWarehouses(care.colony());
      if (sites.size() != 1) { return null; }
      var warehouse = sites.getFirst();
      if (!allowed(care.colony(), care.level(), warehouse.getID())
            || DashboardSiteSettings.protectedBuilding(care.colony(), warehouse.getID())
            || warehouse.getContainers().size() > MAX_RACKS
            || warehouse.getModules(com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule.class)
                  .stream().noneMatch(module -> module.getAssignedCitizen().contains(care.person()))) { return null; }
      return warehouse;
   }

   private static boolean verifiedSource(Context care, Stock selected) {
      var warehouse = selected.warehouse();
      if (warehouse == null) { return storage(care, selected.rack()); }
      var at = selected.rack().getBlockPos();
      return emergencyWarehouse(care) == warehouse && warehouse.getContainers().contains(at)
            && allowed(care.colony(), care.level(), at) && care.level().getBlockEntity(at) == selected.rack()
            && HutPlacement.ownsStorage(warehouse, at) && warehouse.isInBuilding(at)
            && warehouse.getID().equals(((RackOwnerAccessor)selected.rack()).colonyautopilot$buildingPosition());
   }

   private static boolean spareRemedy(Context care, ItemStack item) {
      var supply = economy.spareRemedy(care.colony(), item);
      var plan = supply.request();
      return supply.actionable() && plan.limit() >= 1 && plan.options().size() == 1
            && ItemStack.isSameItemSameComponents(item, plan.options().getFirst());
   }

   private static Stock emergencyRemedy(Context care, List<ItemStorage> missing, Visit previous) {
      var warehouse = emergencyWarehouse(care);
      if (warehouse == null) { return null; }
      var positions = warehouse.getContainers().stream().distinct().sorted(Comparator.comparingDouble(
            at -> previous != null && previous.rack().equals(at) ? -1.0 : at.distSqr(care.person().getEntity().orElseThrow().blockPosition()))).toList();
      for (var cure : missing) {
         var item = cure.getItemStack().copyWithCount(1);
         // A medicine request may be in the sick courier's own queue. It
         // stays reserved. Only a separate, uncommitted dose can be taken.
         if (!spareRemedy(care, item)) { continue; }
         int scanned = 0;
         for (var at : positions) {
            if (!care.level().isLoaded(at) || !(care.level().getBlockEntity(at) instanceof TileEntityRack rack)) { continue; }
            var inventory = rack.getInventory();
            scanned += inventory.getSlots();
            if (scanned > MAX_SLOTS) { return null; }
            for (int slot = 0; slot < inventory.getSlots(); slot++) {
               if (ItemStack.matches(inventory.extractItem(slot, 1, true), item)) {
                  var selected = new Stock(rack, slot, item, warehouse);
                  if (verifiedSource(care, selected)) { return selected; }
               }
            }
         }
      }
      return null;
   }

   private static boolean take(EntityCitizen patient, EarlyCitizenCare.Context context, EarlyCitizenCare.Stock selected) {
      IItemHandlerModifiable source = selected.rack().getInventory();
      InventoryCitizen bag = context.person().getInventory();
      if (source.getSlots() + bag.getSlots() <= 4096 && ItemStack.matches(source.extractItem(selected.slot(), 1, true), selected.item())) {
         HutRecipeProcurement.Trial inserted = new HutRecipeProcurement.Trial(bag, null);
         if (!inserted.insert(selected.item())) {
            return false;
         }

         CombinedInvWrapper joined = new CombinedInvWrapper(new IItemHandlerModifiable[]{source, bag});
         HutRecipeProcurement.Trial before = new HutRecipeProcurement.Trial(joined, null);
         if (before.slots[selected.slot()].getCount() >= 1 && ItemStack.isSameItemSameComponents(before.slots[selected.slot()], selected.item())) {
            ItemStack[] after = Arrays.stream(before.slots).map(ItemStack::copy).toArray(ItemStack[]::new);
            after[selected.slot()].shrink(1);

            for (int slot = 0; slot < bag.getSlots(); slot++) {
               after[source.getSlots() + slot] = inserted.slots[slot].copy();
            }

            List<IRequest<?>> liveRequests = requests(context);
            EarlyCitizenCare.Context current = context(patient);
            if (!same(context, current)
               || !verifiedSource(context, selected)
               || liveRequests == null
               || !HutRecipeProcurement.inReach(context.level(), patient, selected.rack().getBlockPos())
               || (selected.warehouse() == null
                     ? competing(context, selected.item(), liveRequests) || freeStock(context, racks(context), selected.item(), liveRequests) < 1
                     : !spareRemedy(current, selected.item()) || freeStock(current, racks(current), selected.item(), liveRequests) != 0)
               || context.cures().stream().noneMatch(cure -> Disease.hasCureItem(cure).test(selected.item()) && !has(current, cure))
               || ProviderMilitary.changeHold(context.person(), MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, selected.rack().getBlockPos()) != null) {
               return false;
            }

            Set<IToken<?>> abandoned = null;
            if (context.job() instanceof JobDeliveryman carrier && carrier instanceof CourierMealCustody.NativeJob access) {
               var state = access.colonyautopilot$mealCustody();
               if (state.legacyCount() == 0 && abandoned(context.person(), carrier, state.ongoing())) {
                  abandoned = Set.copyOf(state.ongoing());
               }
            }
            if (!before.commit(joined, new HutRecipeProcurement.Step(selected.item(), after))) {
               return false;
            }

            if (abandoned != null) {
               TREATMENTS.put((JobDeliveryman)context.job(), new Treatment(abandoned, current.disease(),
                     current.level().getGameTime() + 24000L, current.cargo(), snapshot(bag)));
               ColonyAutopilot.LOGGER.debug("Courier care id={} paid {} separately with {} cancelled deliveries",
                     current.person().getId(), selected.item(), abandoned.size());
            }
            selected.rack().setChanged();
            if (economy != null) {
               economy.hutSupplyChanged(context.colony());
            }

            return true;
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   private static void requestMissing(
      EntityCitizen patient, EarlyCitizenCare.Context context, List<TileEntityRack> racks, List<IRequest<?>> requests, List<ItemStorage> missing
   ) {
      if (economy != null && ResearchSupplyRequests.hasWarehouseCourier(context.colony())) {
         ListTag saved = patient.getPersistentData().getList("colonyautopilot:early_care_requests", 10);
         if (saved.size() <= 16) {
            ListTag retained = new ListTag();

            for (Tag value : saved) {
               CompoundTag entry = (CompoundTag)value;
               if (!entry.hasUUID("token")) {
                  return;
               }

               IRequest<?> request = context.colony().getRequestManager().getRequestForToken(new StandardToken(entry.getUUID("token")));
               if (request != null && !settled(request)) {
                  retained.add(entry.copy());
               }
            }

            if (retained.size() < 16) {
               for (ItemStorage cure : missing) {
                  ItemStack item = cure.getItemStack().copyWithCount(1);
                  int free = freeStock(context, racks, item, requests);
                  if (free >= 0
                     && free <= 0
                     && !requests.stream().anyMatch(request -> !settled((IRequest<?>)request) && owned(context, (IRequest<?>)request, item))
                     && !competing(context, item, requests)) {
                     ColonyEconomy.ResearchSupply supply = economy.prepareCare(context.colony(), List.of(item), 1);
                     ResearchSupplyRequests.RequestPlan plan = supply.request();
                     if (supply.actionable()
                        && plan.limit() >= 1
                        && plan.options().size() == 1
                        && ItemStack.isSameItemSameComponents(item, plan.options().getFirst())
                        && !racks.stream().noneMatch(rack -> HutRecipeProcurement.deliveryRoom(rack.getInventory(), item) >= 1)
                        && same(context, context(patient))) {
                        List<TileEntityRack> currentRacks = racks(context);
                        List<IRequest<?>> currentRequests = requests(context);
                        if (currentRequests != null
                           && freeStock(context, currentRacks, item, currentRequests) == 0
                           && !competing(context, item, currentRequests)
                           && !currentRequests.stream().anyMatch(request -> !settled((IRequest<?>)request) && owned(context, (IRequest<?>)request, item))) {
                           StackList wanted = ResearchSupplyRequests.newRequest(List.of(item), description(context, item), 1, plan.leaveBehind());
                           CREATING.put(wanted, context);

                           IToken<?> token;
                           try {
                              token = context.hut().createRequest(wanted, true);
                           } finally {
                              CREATING.remove(wanted);
                           }

                           CompoundTag entry = new CompoundTag();
                           entry.putUUID("token", (UUID)token.getIdentifier());
                           entry.putUUID("patient", context.person().getUUID());
                           entry.putString("disease", context.disease().id().toString());
                           entry.putLong("hut", context.hut().getID().asLong());
                           entry.putString("job", assignment(context));
                           entry.putString("item", BuiltInRegistries.ITEM.getKey(item.getItem()).toString());
                           retained.add(entry);
                           patient.getPersistentData().put("colonyautopilot:early_care_requests", retained);
                           return;
                        }
                     }
                  }
               }
            }
         }
      }
   }

   private static void release(EntityCitizen patient) {
      EarlyCitizenCare.Visit visit = VISITS.remove(patient);
      if (visit != null
         && visit.path() != null
         && patient.getNavigation() instanceof MinecoloniesAdvancedPathNavigate nav
         && nav.getPathResult() == visit.path()) {
         nav.stop();
      }
   }

   private record Context(
      ServerLevel level, IColony colony, ICitizenData person, IBuilding hut, IJob<?> job, Disease disease, List<ItemStorage> cures, List<ItemStack> cargo
   ) {
   }

   private record Stock(TileEntityRack rack, int slot, ItemStack item, IBuilding warehouse) {
      Stock(TileEntityRack rack, int slot, ItemStack item) {
         this(rack, slot, item, null);
      }
   }

   private record Visit(IBuilding hut, Object job, Disease disease, BlockPos rack, long until, Object path) {
   }
}
