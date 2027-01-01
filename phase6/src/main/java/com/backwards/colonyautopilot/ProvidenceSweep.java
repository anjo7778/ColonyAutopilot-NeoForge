// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.google.common.collect.MapMaker;
import com.google.common.reflect.TypeToken;
import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.ICivilianData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.IVisitorData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.managers.interfaces.ICitizenManager;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.requestsystem.location.ILocation;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Food;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.MinimumStack;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.colony.requestsystem.resolver.IRequestResolver;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenAddedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenAddedModEvent.CitizenAddedSource;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.ItemStackUtils;
import com.minecolonies.api.util.WorldUtil;
import com.minecolonies.api.util.constant.CitizenConstants;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.AbstractBuildingGuards;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.TavernBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.core.colony.buildings.workerbuildings.PostBox;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.colony.requestable.SmeltableOre;
import com.minecolonies.core.colony.requestsystem.requesters.IBuildingBasedRequester;
import com.minecolonies.core.colony.requestsystem.resolvers.core.AbstractCraftingProductionResolver;
import com.minecolonies.core.colony.requestsystem.resolvers.core.AbstractCraftingRequestResolver;
import com.minecolonies.core.datalistener.model.Disease;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.ItemLike;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.ModConfigSpec.BooleanValue;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent.Post;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import com.minecolonies.api.items.ModItems;
import com.minecolonies.api.util.constant.translation.RequestSystemTranslationConstants;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public class ProvidenceSweep {
   private static final int PERIOD_TICKS = 200;
   static final int CHAIN_HOPS = 32;
   static final Set<RequestState> CLOSED = EnumSet.of(
      RequestState.COMPLETED, RequestState.OVERRULED, RequestState.CANCELLED, RequestState.RECEIVED, RequestState.FINALIZING, RequestState.FAILED
   );
   private final WorkshopDirector workshops;
   private int tickCounter = 21;
   private final ColonyRota rota = new ColonyRota();
   private final Map<ColonyId, Map<IToken<?>, Long>> firstSeen = new HashMap<>();
   private final Map<ColonyId, Set<IToken<?>>> unconjurable = new HashMap<>();
   private final Map<ColonyId, Map<IToken<?>, ProvidenceSweep.KindOff>> kindOff = new HashMap<>();
   private final Set<ColonyId> pantryClosed = new HashSet<>();
   private final Map<ColonyId, Long> lastThreatBrace = new HashMap<>();
   private static final Map<ICitizenData, Long> ARRIVALS = new MapMaker().weakKeys().makeMap();
   private final Map<ColonyId, Map<Integer, Long>> pantryLastFed = new HashMap<>();
   private final Map<ColonyId, Map<Integer, Long>> cureWaitLogged = new HashMap<>();
   private final Map<ColonyId, Set<IToken<?>>> leftOpen = new HashMap<>();
   private final Set<IToken<?>> reachedAbove = new HashSet<>();
   public static final String POSTBOX_LOCKED = "The Postbox is locked in Progression Mode: only the colony spends ColonyBucks.";
   public static final String MENU_LOCKED = "The menu is the colony's in Progression Mode: it keeps its own staples.";
   public static final String RESEARCH_COST_LOCKED = "The university's research is the colony's to buy in Progression Mode: only the colony spends ColonyBucks.";
   private static final String TWEAKS_CUSTOMIZABLE = "steve_gall.minecolonies_tweaks.api.common.requestsystem.CustomizableRequestable";
   private static final String TWEAKS_RESEARCH_COST = "steve_gall.minecolonies_tweaks.core.common.research.ResearchCost";
   private static final String TWEAKS_RESEARCH_COST_RESOLVER = "steve_gall.minecolonies_tweaks.core.common.research.ResearchCostResolver";
   private static final long FEED_COOLDOWN_TICKS = 2000L;
   private static final int FEED_BITE_LIMIT = 8;
   private static final double SATURATION_CAP = saturationCap();
   private static final int ESCALATION_BRACE_MARGIN = 5;
   private static final int COMBAT_POTION_KEEP = 4;
   private static List<ItemStack> combatPotions;
   private static final int SCROLL_TP_KEEP = 4;
   private static final int SCROLL_GUARD_HELP_KEEP = 2;
   private static final double RESTAURANT_SAFETY_NET = 2.0;
   private static final List<Item> MENU_STAPLES = List.of(
      Items.BREAD,
      Items.BAKED_POTATO,
      Items.COOKED_COD,
      Items.COOKED_SALMON,
      Items.COOKED_BEEF,
      Items.COOKED_PORKCHOP,
      Items.COOKED_MUTTON,
      Items.COOKED_CHICKEN,
      Items.COOKED_RABBIT
   );
   private static final Item MENU_BULK_STAPLE = Items.BREAD;
   private static final int NURSED_PER_SWEEP = 4;
   private static final long WITHER_CURE_CREDITS = 1L;
   private static final long RESCUE_AGE_TICKS = 1200L;
   private static final int RESCUES_PER_SWEEP = 8;
   private static final Set<Item> FARM_PRODUCE = Set.of(
      Items.WHEAT, Items.WHEAT_SEEDS, Items.BEETROOT_SEEDS, Items.SUGAR_CANE, Items.CACTUS, Items.PUMPKIN, Items.MELON_SLICE, Items.EGG, Items.SUGAR
   );
   private static final int PRODUCE_BITE = 8;
   private static final int ITEM_BUNDLE = 64;
   private static List<Item> gearByDurability;

    ProvidenceSweep(final WorkshopDirector workshops)
    {
        this.workshops = workshops;
    }

   private static double saturationCap() {
      try {
         return CitizenConstants.class.getField("FULL_SATURATION").getDouble(null);
      } catch (ReflectiveOperationException e) {
         return 20.0;
      }
   }

   @SubscribeEvent
   public void onServerStarted(ServerStartedEvent event) {
      this.firstSeen.clear();
      this.unconjurable.clear();
      this.kindOff.clear();
      this.leftOpen.clear();
      this.pantryClosed.clear();
      this.pantryLastFed.clear();
      this.cureWaitLogged.clear();
      this.lastThreatBrace.clear();
      ARRIVALS.clear();
   }

   @SubscribeEvent
   public void onServerTick(Post event) {
      if (!AutopilotConfig.masterOn()) {
         Treasury.clearWaitingRequests();
      } else {
         if (++this.tickCounter >= 200) {
            this.tickCounter = 0;
            Set<ColonyId> live = this.rota.fill(event.getServer());
            ColonyAutopilot.retainColonies(
               live, this.firstSeen, this.unconjurable, this.kindOff, this.leftOpen, this.pantryLastFed, this.cureWaitLogged, this.lastThreatBrace
            );
            this.pantryClosed.retainAll(live);
            Treasury.retain(live);
         }

         for (IColony colony : this.rota.take(event.getServer())) {
            boolean progression = AutopilotConfig.progressionMode(colony);
            boolean realistic = AutopilotConfig.realisticProgression(colony);
            if (progression || realistic) {
               try {
                  ensureRestaurantMenus(colony);
               } catch (Exception e) {
                  ColonyAutopilot.LOGGER.warn("Menu upkeep failed for colony {}", colony.getName(), e);
               }
            }

            if (progression) {
               try {
                  if (!realistic) {
                     lockPostboxes(colony);
                  }
               } catch (Exception e) {
                  ColonyAutopilot.LOGGER.warn("Postbox lock failed for colony {}", colony.getName(), e);
               }

               try {
                  if (!colony.getRaiderManager().isRaided()) {
                     Treasury.raidEnded(colony);
                  }
               } catch (Exception e) {
                  ColonyAutopilot.LOGGER.warn("Raid pay notice failed for colony {}", colony.getName(), e);
               }
            }

            if (!AutopilotConfig.get(colony, AutopilotConfig.PROVIDENCE_ENABLED)) {
               Treasury.resetWaitingRequests(colony);
               Treasury.setWaitingCures(colony, false, 0);
            } else if (realistic) {
               Treasury.resetWaitingRequests(colony);
               Treasury.setWaitingCures(colony, false, 0);
            } else {
               try {
                  Treasury.pruneWaitingRequests(colony);
                  this.sweep(colony);
                  if (!progression && AutopilotConfig.get(colony, AutopilotConfig.PROVIDENCE_RESTAURANT_MENUS)) {
                     ensureRestaurantMenus(colony);
                  }

                  if (AutopilotConfig.get(colony, AutopilotConfig.PANTRY_ENABLED)) {
                     this.feedHungryCitizens(colony);
                  }

                  if (AutopilotConfig.get(colony, AutopilotConfig.INFIRMARY_ENABLED)) {
                     this.nurseSickCitizens(colony);
                  } else {
                     Treasury.setWaitingCures(colony, false, 0);
                  }

                  if (AutopilotConfig.get(colony, AutopilotConfig.RECRUIT_VISITORS)) {
                     this.recruitVisitor(colony);
                  }

                  if (AutopilotConfig.get(colony, AutopilotConfig.KEEP_VISITORS_COMING)) {
                     this.keepVisitorsComing(colony);
                  }

                  boolean bracing = this.threatForecast(colony);
                  if (bracing) {
                     this.braceForThreat(colony);
                  }

                  this.stockWarehouseGoods(colony, bracing);
               } catch (Exception e) {
                  ColonyAutopilot.LOGGER.warn("Providence sweep failed for colony {}", colony.getName(), e);
               }
            }
         }
      }
   }

   private void keepVisitorsComing(IColony colony) {
      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutTavern && building.getBuildingLevel() > 0) {
            TavernBuildingModule tavern = (TavernBuildingModule)building.getModule(TavernBuildingModule.class);
            if (tavern != null) {
               tavern.setNoVisitorTime(0);
            }
         }
      }
   }

   private boolean threatForecast(IColony colony) {
      if (!AutopilotConfig.live(colony, AutopilotConfig.ANTICIPATE_THREATS)) {
         return false;
      } else if (colony.getRaiderManager().willRaidTonight()) {
         return true;
      } else if (!(colony.getWorld() instanceof ServerLevel level)) {
         return false;
      } else {
         OptionalInt gap = SporeCompat.nearestEscalationGap(level.getServer());
         return gap.isPresent() && gap.getAsInt() <= 5;
      }
   }

   private void braceForThreat(IColony colony) {
      if (colony.getWorld() instanceof ServerLevel level && WorldUtil.isDayTime(level)) {
         long day = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT) ? level.getDayTime() / 24000L : level.getGameTime() / 24000L;
         ColonyId key = ColonyAutopilot.colonyKey(colony);
         if (this.lastThreatBrace.getOrDefault(key, Long.MIN_VALUE) != day) {
            this.lastThreatBrace.put(key, day);
            GrowthDirector.grantAnticipationConversion(colony, level.getGameTime() / 24000L);
            Milestones.say(colony, "colonyautopilot.milestone.threatBrace");
            ColonyAutopilot.LOGGER
               .info(
                  "[{}] a fight is forecast for tonight — the village braces: the warehouse keeps double its combat potions and scrolls where an Alchemist or Enchanter can supply them, and the militia may rebalance once more",
                  colony.getName()
               );
         }
      }
   }

    private static java.util.List<ItemStack> combatPotions()
    {
        if (combatPotions == null)
        {
            combatPotions = java.util.List.of(
              PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HARMING),
              PotionContents.createItemStack(Items.POTION, Potions.HEALING),
              PotionContents.createItemStack(Items.POTION, Potions.REGENERATION),
              PotionContents.createItemStack(Items.POTION, Potions.STRENGTH));
        }
        return combatPotions;
    }

   private void stockWarehouseGoods(IColony colony, boolean brace) {
      boolean potions = AutopilotConfig.live(colony, AutopilotConfig.COMBAT_POTIONS);
      boolean scrolls = AutopilotConfig.live(colony, AutopilotConfig.ENCHANTER_SCROLLS);
      if ((potions || scrolls) && colony.getWorld() instanceof ServerLevel level) {
         IBuilding var22 = null;
         boolean alchemist = false;
         int enchanterLevel = 0;

         for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            if (building.getBuildingLevel() > 0) {
               if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutWareHouse) {
                  var22 = building;
               } else if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutAlchemist) {
                  alchemist = true;
               } else if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutEnchanter) {
                  enchanterLevel = Math.max(enchanterLevel, building.getBuildingLevel());
               }
            }
         }

         boolean doPotions = potions && alchemist;
         boolean doScrolls = scrolls && enchanterLevel > 0;
         if ((doPotions || doScrolls) && var22 instanceof AbstractBuilding home) {
            IItemHandler racks = home.getItemHandlerCap();
            if (racks != null) {
               List<ItemStack> potionTemplates = doPotions ? combatPotions() : List.of();
               int[] potionHave = new int[potionTemplates.size()];
               int potionKeep = brace ? 8 : 4;
               Item[] scrollItems = new Item[]{com.minecolonies.api.items.ModItems.scrollColonyTP, com.minecolonies.api.items.ModItems.scrollGuardHelp};
               int[] scrollKeep = new int[]{brace ? 8 : 4, enchanterLevel >= 3 ? (brace ? 4 : 2) : 0};
               int[] scrollHave = new int[scrollItems.length];

               for (int slot = 0; slot < racks.getSlots(); slot++) {
                  ItemStack stack = racks.getStackInSlot(slot);
                  if (!stack.isEmpty()) {
                     for (int i = 0; i < potionTemplates.size(); i++) {
                        if (ItemStack.isSameItemSameComponents(stack, potionTemplates.get(i))) {
                           potionHave[i] += stack.getCount();
                           break;
                        }
                     }

                     if (doScrolls) {
                        for (int i = 0; i < scrollItems.length; i++) {
                           if (stack.is(scrollItems[i])) {
                              scrollHave[i] += stack.getCount();
                              break;
                           }
                        }
                     }
                  }
               }

               for (int i = 0; i < potionTemplates.size(); i++) {
                  if (potionHave[i] < potionKeep) {
                     ItemStack top = potionTemplates.get(i).copy();
                     top.setCount(potionKeep - potionHave[i]);
                     if (Treasury.canAfford(colony, level, Treasury.cost(top))) {
                        int placed = top.getCount() - InventoryUtils.addItemStackToItemHandlerWithResult(racks, top).getCount();
                        Treasury.charge(colony, level, Treasury.cost(top.copyWithCount(placed)), Treasury.Line.GEAR);
                     }
                  }
               }

               if (doScrolls) {
                  for (int i = 0; i < scrollItems.length; i++) {
                     if (scrollHave[i] < scrollKeep[i]) {
                        ItemStack top = new ItemStack(scrollItems[i], scrollKeep[i] - scrollHave[i]);
                        if (Treasury.canAfford(colony, level, Treasury.cost(top))) {
                           int placed = top.getCount() - InventoryUtils.addItemStackToItemHandlerWithResult(racks, top).getCount();
                           Treasury.charge(colony, level, Treasury.cost(top.copyWithCount(placed)), Treasury.Line.GEAR);
                        }
                     }
                  }
               }
            }
         }
      }
   }

   private void recruitVisitor(IColony colony) {
      if (!AutopilotConfig.realisticProgression(colony) && colony.getWorld() instanceof ServerLevel level) {
         ICitizenManager citizenManager = colony.getCitizenManager();
         int citizens = citizenManager.getCurrentCitizenCount();
         int room = Math.min(citizenManager.getMaxCitizens(), citizenManager.getPotentialMaxCitizens()) - citizens;
         if (room > 0) {
            if (AutopilotConfig.get(colony, AutopilotConfig.PROVIDENCE_RECRUITS)) {
               int burstAt = AutopilotConfig.get(colony, AutopilotConfig.RECRUIT_BURST_BELOW_CAP);
               if (burstAt > 0 && room >= burstAt && !hasWillingVisitor(colony)) {
                  summonVisitor(colony);
               }

               for (ICivilianData civilian : new ArrayList<>(colony.getVisitorManager().getCivilianDataMap().values())) {
                  if (civilian instanceof IVisitorData visitor && !visitor.hasCustomTexture()) {
                     ItemStack cost = visitor.getRecruitCost();
                     if (cost != null && !cost.isEmpty()) {
                        colony.getVisitorManager().removeCivilian(visitor);
                        visitor.setHomeBuilding(null);
                        visitor.setJob(null);
                        ICitizenData newCitizen = citizenManager.createAndRegisterCivilianData();
                        newCitizen.deserializeNBT(level.registryAccess(), (CompoundTag)visitor.serializeNBT(level.registryAccess()));
                        newCitizen.setParents("", "");
                        newCitizen.setLastPosition(visitor.getLastPosition());
                        newCitizen.updateEntityIfNecessary();
                        visitor.getEntity().ifPresent(entity -> entity.remove(RemovalReason.DISCARDED));
                        IMinecoloniesAPI.getInstance().getEventBus().post(new CitizenAddedModEvent(newCitizen, CitizenAddedSource.HIRED));
                        ARRIVALS.put(newCitizen, level.getGameTime());
                        ColonyAutopilot.LOGGER
                           .info(
                              "[{}] welcomed the traveler {} as a citizen (recruit cost provided: {}x {})",
                              new Object[]{colony.getName(), newCitizen.getName(), cost.getCount(), cost.getHoverName().getString()}
                           );
                        Milestones.say(colony, "colonyautopilot.milestone.recruit", newCitizen.getName());
                        return;
                     }
                  }
               }
            }
         }
      }
   }

    private static boolean hasWillingVisitor(final IColony colony)
    {
        for (final ICivilianData civilian : colony.getVisitorManager().getCivilianDataMap().values())
        {
            if (civilian instanceof IVisitorData visitor && !visitor.hasCustomTexture()
                  && visitor.getRecruitCost() != null && !visitor.getRecruitCost().isEmpty())
            {
                return true;
            }
        }
        return false;
    }

   private static void summonVisitor(IColony colony) {
      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutTavern && building.getBuildingLevel() > 0) {
            TavernBuildingModule tavern = (TavernBuildingModule)building.getModule(TavernBuildingModule.class);
            if (tavern != null && tavern.getExternalCitizens().size() < 3 * building.getBuildingLevel() && tavern.spawnVisitor() != null) {
               return;
            }
         }
      }
   }

    public static boolean diedOnArrival(final ICitizenData citizen)
    {

        final Long arrived = ARRIVALS.remove(citizen);
        return arrived != null && AutopilotConfig.SPEC.isLoaded() && AutopilotConfig.live(citizen.getColony(), AutopilotConfig.QUIET_ARRIVAL_DEATHS)
                 && citizen.getColony().getWorld().getGameTime() - arrived < 24000L;
    }

   public static void reclaimIssuedKit(ICitizenData citizen, IBuilding post) {
      if (AutopilotConfig.SPEC.isLoaded() && AutopilotConfig.masterOn() && citizen.getInventory() instanceof IItemHandlerModifiable inventory) {
         boolean paid = AutopilotConfig.progressionMode(citizen.getColony());
         if (!paid || post != null) {
            boolean issued = false;

            for (int slot = 0; slot < inventory.getSlots(); slot++) {
               if (((CustomData)inventory.getStackInSlot(slot).getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)).contains("colonyautopilot:issued")) {
                  takeIssued(citizen, inventory, slot, paid ? post : null);
                  issued = true;
               }
            }

            for (int slot = 0; issued && slot < inventory.getSlots(); slot++) {
               ResourceLocation item = BuiltInRegistries.ITEM.getKey(inventory.getStackInSlot(slot).getItem());
               if (item.getNamespace().equals("tacz") && item.getPath().equals("ammo")) {
                  takeIssued(citizen, inventory, slot, paid ? post : null);
               }
            }
         }
      }
   }

   private static void takeIssued(ICitizenData citizen, IItemHandlerModifiable inventory, int slot, IBuilding post) {
      ItemStack taken = inventory.getStackInSlot(slot);
      inventory.setStackInSlot(slot, ItemStack.EMPTY);
      if (post != null) {
         IItemHandler racks = post.getItemHandlerCap();
         ItemStack left = racks == null ? taken : InventoryUtils.addItemStackToItemHandlerWithResult(racks, taken);
         if (!left.isEmpty() && citizen.getColony().getWorld() instanceof ServerLevel level) {
            BlockPos at = citizen.getEntity().<BlockPos>map(Entity::blockPosition).orElse(post.getPosition());
            Containers.dropItemStack(level, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, left);
         }
      }
   }

   private void feedHungryCitizens(IColony colony) {
      if (colony.getWorld() != null) {
         boolean served = hasServingRestaurant(colony);
         double hungerLine = served ? 2.0 : 6.0;
         if (served) {
            if (this.pantryClosed.add(ColonyAutopilot.colonyKey(colony))) {
               ColonyAutopilot.LOGGER.info("[{}] the pantry has closed — the restaurant feeds the village now", colony.getName());
            }

            if (!anyoneStarving(colony, hungerLine)) {
               return;
            }
         } else if (this.pantryClosed.remove(ColonyAutopilot.colonyKey(colony))) {
            ColonyAutopilot.LOGGER.info("[{}] the pantry has reopened — the restaurant cannot serve right now", colony.getName());
         }

         long now = colony.getWorld().getGameTime();
         Map<Integer, Long> fedAt = this.pantryLastFed.computeIfAbsent(ColonyAutopilot.colonyKey(colony), k -> new HashMap<>());
         Set<Integer> livingIds = new HashSet<>();

         for (ICitizenData resident : colony.getCitizenManager().getCitizens()) {
            livingIds.add(resident.getId());
         }

         fedAt.keySet().retainAll(livingIds);
         int fed = 0;

         for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            if (!(citizen.getSaturation() > hungerLine)) {
               Long last = fedAt.get(citizen.getId());
               if (last == null || now - last >= 2000L) {
                  AbstractEntityCitizen entity = (AbstractEntityCitizen)citizen.getEntity().orElse(null);
                  if (entity == null) {
                     if (InventoryUtils.getItemCountInItemHandler(citizen.getInventory(), ItemStackUtils.ISFOOD) == 0
                        && InventoryUtils.addItemStackToItemHandlerWithResult(citizen.getInventory(), new ItemStack(Items.BREAD, 2)).getCount() < 2) {
                        fedAt.put(citizen.getId(), now);
                        ColonyAutopilot.LOGGER.debug("[{}] pantry gave bread to hungry {}", colony.getName(), citizen.getName());
                        if (++fed >= 2) {
                           return;
                        }
                     }
                  } else {
                     boolean ownFood = true;
                     int bites = 0;
                     double fillTo = served ? SATURATION_CAP : 10.0;

                     while (true) {
                        if (citizen.getSaturation() < fillTo && bites < 8) {
                           int slot = InventoryUtils.findFirstSlotInItemHandlerWith(citizen.getInventory(), ItemStackUtils.ISFOOD);
                           if (bites == 0) {
                              ownFood = slot >= 0;
                           }

                           ItemStack meal = slot >= 0 ? citizen.getInventory().getStackInSlot(slot) : new ItemStack(Items.BREAD);
                           double before = citizen.getSaturation();
                           ItemStackUtils.consumeFood(meal, entity, null);
                           bites++;
                           if (!(citizen.getSaturation() <= before)) {
                              continue;
                           }
                        }

                        if (bites > 0) {
                           fedAt.put(citizen.getId(), now);
                           ColonyAutopilot.LOGGER
                              .debug(
                                 "[{}] pantry fed hungry {} — {} bite{} of {}",
                                 new Object[]{
                                    colony.getName(), citizen.getName(), bites, bites == 1 ? "" : "s", ownFood ? "their own provisions" : "pantry bread"
                                 }
                              );
                           if (++fed >= 2) {
                              return;
                           }
                        }
                        break;
                     }
                  }
               }
            }
         }
      }
   }

    private static boolean anyoneStarving(final IColony colony, final double line)
    {
        for (final ICitizenData citizen : colony.getCitizenManager().getCitizens())
        {
            if (citizen.getSaturation() <= line)
            {
                return true;
            }
        }
        return false;
    }

   private static boolean hasServingRestaurant(IColony colony) {
      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutCook
            && building.getBuildingLevel() > 0
            && !building.getAllAssignedCitizen().isEmpty()) {
            RestaurantMenuModule menu = (RestaurantMenuModule)building.getModule(BuildingModules.RESTAURANT_MENU);
            if (menu != null && !menu.getMenu().isEmpty() && building.getTileEntity() != null) {
               IItemHandler larder = building.getItemHandlerCap();
               if (larder != null) {
                  for (int slot = 0; slot < larder.getSlots(); slot++) {
                     ItemStack stack = larder.getStackInSlot(slot);
                     if (!stack.isEmpty() && ItemStackUtils.ISFOOD.test(stack)) {
                        return true;
                     }
                  }
               }
            }
         }
      }

      return false;
   }

   private static int nutrition(Item item) {
      FoodProperties food = item.getFoodProperties(new ItemStack(item), null);
      return food == null ? 0 : food.nutrition();
   }

    private static int menuNutritionFloor(final IColony colony)
    {
        int highestHome = 0;
        for (final ICitizenData citizen : colony.getCitizenManager().getCitizens())
        {
            final IBuilding home = citizen.getHomeBuilding();
            if (home != null)
            {
                highestHome = Math.max(highestHome, home.getBuildingLevelEquivalent());
            }
        }
        return highestHome >= 3 ? highestHome + 1 : 0;
    }

   private static void ensureRestaurantMenus(IColony colony) {
      if (AutopilotConfig.realisticProgression(colony)) {
         initializeEmptyNativeMenus(colony);
      } else {
         int floor = menuNutritionFloor(colony);
         List<Item> staples = new ArrayList<>(MENU_STAPLES);
         staples.sort(Comparator.comparingInt(item -> item == MENU_BULK_STAPLE ? 0 : (nutrition(item) >= floor ? 1 : 2)));
         boolean locked = AutopilotConfig.progressionMode(colony);
         Set<ItemStorage> stapleDishes = new HashSet<>();
         MENU_STAPLES.forEach(staple -> stapleDishes.add(new ItemStorage(new ItemStack(staple))));

         for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            boolean cook = building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutCook;
            boolean nether = building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutNetherWorker;
            if ((cook || nether) && building.getBuildingLevel() > 0) {
               RestaurantMenuModule menu = (RestaurantMenuModule)building.getModule(cook ? BuildingModules.RESTAURANT_MENU : BuildingModules.NETHERMINER_MENU);
               if (menu != null) {
                  int cap = building.getBuildingLevel() * 5;
                  if (locked) {
                     List<ItemStorage> foreign = new ArrayList<>();

                     for (ItemStorage dish : menu.getMenu()) {
                        if (!stapleDishes.contains(dish)) {
                           foreign.add(dish);
                        }
                     }

                     foreign.forEach(dishx -> menu.removeMenuItem(dishx.getItemStack()));
                     if (!foreign.isEmpty()) {
                        ColonyAutopilot.LOGGER
                           .info(
                              "[{}] took {} dish(es) that are not the colony's staples off {} menu — in Progression Mode the menu is the colony's",
                              new Object[]{colony.getName(), foreign.size(), cook ? "the restaurant's" : "the nether mine's"}
                           );
                     }
                  }

                  int before = menu.getMenu().size();

                  for (Item staple : cook ? staples : MENU_STAPLES) {
                     if (menu.getMenu().size() >= cap) {
                        break;
                     }

                     ItemStack dish = new ItemStack(staple);
                     if (!menu.getMenu().contains(new ItemStorage(dish))) {
                        menu.addMenuItem(dish);
                     }
                  }

                  int added = menu.getMenu().size() - before;
                  if (added > 0) {
                     ColonyAutopilot.LOGGER
                        .info(
                           cook
                              ? "[{}] put {} dishes on the restaurant's menu — the cook can serve now"
                              : "[{}] stocked {} trip rations on the nether mine's menu — expeditions travel fed",
                           colony.getName(),
                           added
                        );
                  }

                  int traded = 0;

                  for (Item refused : MENU_STAPLES) {
                     if (!cook || menu.getMenu().size() > cap) {
                        break;
                     }

                     if (refused != MENU_BULK_STAPLE && nutrition(refused) < floor && menu.getMenu().contains(new ItemStorage(new ItemStack(refused)))) {
                        Item better = null;

                        for (Item candidate : MENU_STAPLES) {
                           if (nutrition(candidate) >= floor
                              && FoodUtils.EDIBLE.test(new ItemStack(candidate))
                              && !menu.getMenu().contains(new ItemStorage(new ItemStack(candidate)))) {
                              better = candidate;
                              break;
                           }
                        }

                        if (better == null) {
                           break;
                        }

                        menu.removeMenuItem(new ItemStack(refused));
                        menu.addMenuItem(new ItemStack(better));
                        if (!menu.getMenu().contains(new ItemStorage(new ItemStack(better)))) {
                           menu.addMenuItem(new ItemStack(refused));
                           break;
                        }

                        traded++;
                     }
                  }

                  if (traded > 0) {
                     ColonyAutopilot.LOGGER
                        .info(
                           "[{}] traded {} dish(es) on a menu for ones its highest homes can eat (nutrition {} or more)",
                           new Object[]{colony.getName(), traded, floor}
                        );
                  }
               }
            }
         }
      }
   }

   private static void initializeEmptyNativeMenus(IColony colony) {
      if (AutopilotConfig.masterOn()
         && AutopilotConfig.get(colony, AutopilotConfig.PROVIDENCE_RESTAURANT_MENUS)
         && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
         && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
         && colony.getWorld() instanceof ServerLevel level
         && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.MANAGE_HUTS)) {
         int floor = menuNutritionFloor(colony);
         List<Item> sourcedStaples = null;

         for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            boolean cook = building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutCook;
            boolean nether = building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutNetherWorker;
            BlockPos pos = building.getID();
            if ((cook || nether)
               && building.getBuildingLevel() > 0
               && level.isLoaded(pos)
               && !UpgradeDirector.tornDown(building)
               && !DashboardSiteSettings.protectedBuilding(colony, pos)
               && !ProtectedZones.footprintsFor(colony).stream().anyMatch(zone -> zone.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()))) {
               RestaurantMenuModule menu = (RestaurantMenuModule)building.getModule(cook ? BuildingModules.RESTAURANT_MENU : BuildingModules.NETHERMINER_MENU);
               if (menu != null && menu.getMenu().isEmpty()) {
                  if (cook && sourcedStaples == null) {
                     sourcedStaples = nativeFarmMenuStaples(colony, level);
                  }

                  for (Item staple : cook ? sourcedStaples : MENU_STAPLES) {
                     ItemStack dish = new ItemStack(staple);
                     if (nativeMenuDishAllowed(building, dish, cook, floor)) {
                        menu.addMenuItem(dish);
                        if (!menu.getMenu().isEmpty()) {
                           break;
                        }
                     }
                  }

                  if (cook && !menu.getMenu().isEmpty()) {
                     Set<Item> available = nativeStoredMenuStaples(colony, level, building);

                     for (Item staple : MENU_STAPLES) {
                        ItemStack dish = new ItemStack(staple);
                        if (available.contains(staple) && !menu.getMenu().contains(new ItemStorage(dish)) && nativeMenuDishAllowed(building, dish, true, floor)
                           )
                         {
                           menu.addMenuItem(dish);
                           if (menu.getMenu().contains(new ItemStorage(dish))) {
                              break;
                           }
                        }
                     }
                  }
               }
            }
         }
      }
   }

   private static boolean nativeMenuDishAllowed(IBuilding building, ItemStack dish, boolean cook, int floor) {
      return FoodUtils.EDIBLE.test(dish)
         && FoodUtils.canEatLevel(dish, Math.max(0, building.getBuildingLevel() - 1))
         && building.canEat(dish)
         && (!cook || nutrition(dish.getItem()) >= floor);
   }

   private static Set<Item> nativeStoredMenuStaples(IColony colony, ServerLevel level, IBuilding restaurant) {
      Set<Item> available = new HashSet<>();
      if (!colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)) {
         return available;
      }

      List<SiteSelector.Footprint> zones = ProtectedZones.footprintsFor(colony);
      Predicate<BlockPos> accessible = pos -> level.isLoaded(pos)
         && DistrictPlanning.claimedAnchor(colony, level, pos)
         && zones.stream().noneMatch(zone -> zone.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
      int inspectedSlots = 0;

      for (IBuilding storage : colony.getServerBuildingManager().getBuildings().values().stream().limit(512L).toList()) {
         if ((storage == restaurant || storage.getBuildingType().getBuildingBlock() == ModBlocks.blockHutWareHouse)
            && storage.getColony() == colony
            && storage.getBuildingLevel() > 0
            && !UpgradeDirector.tornDown(storage)
            && !DashboardSiteSettings.protectedBuilding(colony, storage.getID())
            && accessible.test(storage.getID())
            && storage.getContainers().size() <= 256
            && !storage.getContainers().stream().anyMatch(pos -> !accessible.test(pos))) {
            IItemHandler inventory = storage.getItemHandlerCap();
            if (inventory != null) {
               for (int slot = 0; slot < Math.min(inventory.getSlots(), 512); slot++) {
                  if (inspectedSlots++ >= 4096) {
                     return available;
                  }

                  ItemStack stack = inventory.getStackInSlot(slot);
                  if (!stack.isEmpty() && MENU_STAPLES.contains(stack.getItem()) && ItemStack.isSameItemSameComponents(stack, new ItemStack(stack.getItem()))) {
                     ItemStack observed = inventory.extractItem(slot, 1, true);
                     if (!observed.isEmpty() && ItemStack.isSameItemSameComponents(observed, stack)) {
                        available.add(stack.getItem());
                     }
                  }
               }
            }
         }
      }

      return available;
   }

   private static List<Item> nativeFarmMenuStaples(IColony colony, ServerLevel level) {
      Set<Item> supported = new HashSet<>();

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values().stream().limit(512L).toList()) {
         if (building instanceof BuildingFarmer farm
            && farm.getBuildingLevel() >= 1
            && level.isLoaded(farm.getID())
            && !UpgradeDirector.tornDown(farm)
            && !DashboardSiteSettings.protectedBuilding(colony, farm.getID())
            && !farm.getAllAssignedCitizen()
               .stream()
               .noneMatch(worker -> worker.getWorkBuilding() == farm && worker.getJob() instanceof JobFarmer && SpecialistReadiness.activeWorker(level, worker))
            )
          {
            for (FarmField field : FoodCommissioning.configuredFields(level, farm)) {
               ItemStack seed = field.getSeed();
               if (seed.is(Items.WHEAT_SEEDS)) {
                  supported.add(Items.BREAD);
               }

               ItemStack meal = IMinecoloniesAPI.getInstance().getFurnaceRecipes().getSmeltingResult(seed);
               if (!meal.isEmpty() && MENU_STAPLES.contains(meal.getItem())) {
                  supported.add(meal.getItem());
               }
            }
         }
      }

      ArrayList<Item> result = new ArrayList<>(MENU_STAPLES);
      result.sort(Comparator.comparingInt(item -> supported.contains(item) ? 0 : 1));
      return result;
   }

   private void nurseSickCitizens(IColony colony) {
      if (colony.getWorld() instanceof ServerLevel level) {
         long var15 = level.getGameTime() / 24000L;
         Map logged = this.cureWaitLogged.computeIfAbsent(ColonyAutopilot.colonyKey(colony), k -> new HashMap<>());
         int waiting = 0;

         for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            AbstractEntityCitizen entity = (AbstractEntityCitizen)citizen.getEntity().orElse(null);
            if (entity != null && entity.hasEffect(MobEffects.WITHER)) {
               if (!Treasury.charge(colony, level, 1L, Treasury.Line.CURES)) {
                  waiting++;
                  if (!Long.valueOf(var15).equals(logged.put(citizen.getId(), var15))) {
                     ColonyAutopilot.LOGGER
                        .info(
                           "[{}] the cure of {} for the Wither waits for funds ({} credits, {} needed: 1 Milk Bucket) — withering until the treasury can pay",
                           new Object[]{colony.getName(), citizen.getName(), Treasury.credits(colony), 1L}
                        );
                  }
               } else {
                  logged.remove(citizen.getId());
                  entity.removeEffect(MobEffects.WITHER);
                  ColonyAutopilot.LOGGER
                     .info(
                        "[{}] the village nursed {} through the Wither (the cure it would have taken: 1 Milk Bucket){}",
                        new Object[]{colony.getName(), citizen.getName(), AutopilotConfig.progressionMode(colony) ? " — the treasury paid 1 credit" : ""}
                     );
               }
            }
         }

         ICitizenData healer = null;
         List<ICitizenData> sick = new ArrayList<>();

         for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            if (!citizen.getEntity().isEmpty() && citizen.getCitizenDiseaseHandler().isSick()) {
               if (healer == null
                  && citizen.getWorkBuilding() != null
                  && citizen.getWorkBuilding().getBuildingType().getBuildingBlock() == ModBlocks.blockHutHospital) {
                  healer = citizen;
               } else {
                  sick.add(citizen);
               }
            }
         }

         if (healer != null) {
            sick.add(0, healer);
         }

         int nursed = 0;

         for (ICitizenData patient : sick) {
            Disease disease = patient.getCitizenDiseaseHandler().getDisease();
            long price = disease == null ? 0L : Treasury.cureCost(disease);
            if (!Treasury.charge(colony, level, price, Treasury.Line.CURES)) {
               waiting++;
               if (!Long.valueOf(var15).equals(logged.put(patient.getId(), var15))) {
                  ColonyAutopilot.LOGGER
                     .info(
                        "[{}] the cure of {} for the {} waits for funds ({} credits, {} needed: {}) — sick until the treasury can pay",
                        new Object[]{
                           colony.getName(),
                           patient.getName(),
                           disease.name().getString(),
                           Treasury.credits(colony),
                           price,
                           disease.getCureString().getString()
                        }
                     );
               }
            } else {
               logged.remove(patient.getId());
               patient.getCitizenDiseaseHandler().cure();
               ColonyAutopilot.LOGGER
                  .info(
                     "[{}] the village nursed {} through the {} (the cure it would have taken: {}){}",
                     new Object[]{
                        colony.getName(),
                        patient.getName(),
                        disease == null ? "illness" : disease.name().getString(),
                        disease == null ? "rest" : disease.getCureString().getString(),
                        price > 0L && AutopilotConfig.progressionMode(colony) ? " — the treasury paid " + price + " credits" : ""
                     }
                  );
               if (++nursed >= 4) {
                  break;
               }
            }
         }

         Treasury.setWaitingCures(colony, false, waiting);
      }
   }

   private void sweep(IColony colony) {
      this.reachedAbove.clear();
      if (colony.getWorld() != null) {
         IRequestManager manager = colony.getRequestManager();
         List<IToken<?>> stranded = new ArrayList<>(manager.getPlayerResolver().getAllAssignedRequests());
         stranded.addAll(manager.getRetryingRequestResolver().getAllAssignedRequests());
         Set<IToken<?>> strandedSet = new HashSet<>(stranded);
         List<IToken<?>> parked = new ArrayList<>();

         for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            for (Collection<IToken<?>> open : building.getOpenRequestsByRequestableType().values()) {
               for (IToken<?> token : open) {
                  if (!strandedSet.contains(token)) {
                     parked.add(token);
                  }
               }
            }
         }

         Map<IToken<?>, Long> seenForColony = this.firstSeen.computeIfAbsent(ColonyAutopilot.colonyKey(colony), k -> new HashMap<>());
         strandedSet.addAll(parked);
         seenForColony.keySet().retainAll(strandedSet);
         Set<IToken<?>> hopeless = this.unconjurable.get(ColonyAutopilot.colonyKey(colony));
         if (hopeless != null) {
            hopeless.retainAll(strandedSet);
         }

         Map<IToken<?>, ProvidenceSweep.KindOff> switchedOff = this.kindOff.get(ColonyAutopilot.colonyKey(colony));
         if (switchedOff != null) {
            switchedOff.keySet().retainAll(strandedSet);
         }

         Set<IToken<?>> logged = this.leftOpen.get(ColonyAutopilot.colonyKey(colony));
         if (logged != null) {
            logged.retainAll(strandedSet);
         }

         if (strandedSet.isEmpty()) {
            return;
         }

         long now = colony.getWorld().getGameTime();
         long delayTicks = AutopilotConfig.get(colony, AutopilotConfig.PROVIDENCE_DELAY_SECONDS) * 20L;
         int smithTier = Quartermaster.smithTier(colony);
         int rescues = 0;

         for (IToken<?> token : strandedSet) {
            if (rescues >= 8) {
               break;
            }

            Long seen = seenForColony.putIfAbsent(token, now);
            if (seen != null && now - seen >= 1200L) {
               IRequest<?> request = manager.getRequestForToken(token);
               if (request != null && request.getRequest() instanceof IDeliverable deliverable) {
                  AbstractBuilding home;
                  if (request.getRequester() instanceof IBuildingBasedRequester requester
                     && requester.getBuilding(manager, token).orElse(null) instanceof AbstractBuilding building) {
                     home = building;
                  } else {
                     home = buildingAt(colony, request.getRequester().getLocation());
                  }

                  if (home != null) {
                     ItemStack inReach = findInReach(home, token, deliverable);
                     if (!inReach.isEmpty()) {
                        MinimumStockModule stock = (MinimumStockModule)home.getModule(MinimumStockModule.class);
                        if ((stock == null || !stock.isStocked(inReach)) && !ItemStackUtils.ISFOOD.test(inReach)) {
                           try {
                              manager.overruleRequest(token, inReach);
                           } catch (IllegalArgumentException e) {
                              continue;
                           }

                           seenForColony.remove(token);
                           rescues++;
                           ColonyAutopilot.LOGGER
                              .debug(
                                 "[{}] a request for {} sat already answered in the {}'s own stores — paperwork closed, work resumes",
                                 new Object[]{colony.getName(), inReach.getHoverName().getString(), home.getBuildingDisplayName()}
                              );
                        }
                     }
                  }
               }
            }
         }

         Map<IToken<?>, IRequest<?>> resolved = new HashMap<>();

         for (IToken<?> token : strandedSet) {
            IRequest<?> request = manager.getRequestForToken(token);
            if (request != null) {
               resolved.put(token, request);
            }
         }

         List<ItemStack> warehouseStock = null;
         boolean couriers = hasCouriers(colony);

         for (IToken<?> token : strandedSet) {
            IRequest<?> request = resolved.get(token);
            if (request != null && request.getRequest() instanceof IDeliverable deliverable) {
               AbstractBuilding home;
               if (request.getRequester() instanceof IBuildingBasedRequester requester
                  && requester.getBuilding(manager, token).orElse(null) instanceof AbstractBuilding building) {
                  home = building;
               } else {
                  home = buildingAt(colony, request.getRequester().getLocation());
               }

               if (home instanceof AbstractBuildingGuards) {
                  if (warehouseStock == null) {
                     warehouseStock = warehouseStacks(colony);
                  }

                  if ((!craftingOn(manager, token) || deliverable instanceof Tool) && (!couriers || !inFlight(request) && !holds(warehouseStock, deliverable))) {
                     this.provide(colony, manager, token, seenForColony, now, smithTier);
                  }
               }
            }
         }

         boolean smeltery = false;

         for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutSmeltery && building.getBuildingLevel() > 0) {
               smeltery = true;
               break;
            }
         }

         for (IToken<?> token : strandedSet) {
            IRequest<?> request = resolved.get(token);
            if (request != null && request.getRequest() instanceof Tool tool) {
               if (smithTier > 0 && smeltery) {
                  Long seen = seenForColony.putIfAbsent(token, now);
                  if (seen == null || now - seen < delayTicks) {
                     continue;
                  }
               }

               if (warehouseStock == null) {
                  warehouseStock = warehouseStacks(colony);
               }

               if (!couriers || !inFlight(request) && !holds(warehouseStock, tool)) {
                  this.provide(colony, manager, token, seenForColony, now, smithTier);
               }
            }
         }

         int provided = 0;

         for (IToken<?> token : stranded) {
            Long seen = seenForColony.putIfAbsent(token, now);
            if (seen != null && now - seen >= delayTicks && this.provide(colony, manager, token, seenForColony, now, smithTier)) {
               if (++provided >= AutopilotConfig.get(colony, AutopilotConfig.PROVIDENCE_ITEMS_PER_SWEEP)) {
                  return;
               }
            }
         }

         Iterator var55 = parked.iterator();

         while (true) {
            IToken<?> token;
            IRequestResolver<?> resolver;
            while (true) {
               if (!var55.hasNext()) {
                  return;
               }

               token = (IToken<?>)var55.next();
               Long seen = seenForColony.putIfAbsent(token, now);
               if (seen != null && now - seen >= delayTicks * 2L) {
                  try {
                     resolver = manager.getResolverForRequest(token);
                     break;
                  } catch (IllegalArgumentException e) {
                  }
               }
            }

            IRequest<?> request = manager.getRequestForToken(token);
            if (resolver instanceof AbstractCraftingRequestResolver) {
               if ((request == null || !(request.getRequest() instanceof Tool)) && !this.reachedAbove.contains(token)) {
                  Treasury.forgetWaitingRequest(colony, token);
               }
            } else if (request != null && request.getRequest() instanceof IDeliverable deliverable) {
               if (warehouseStock == null) {
                  warehouseStock = warehouseStacks(colony);
               }

               if (!couriers || (!AutopilotConfig.progressionMode(colony) || !inFlight(request)) && !holds(warehouseStock, deliverable)) {
                  AbstractBuilding requester;
                  if (request.getRequester() instanceof IBuildingBasedRequester based
                     && based.getBuilding(manager, token).orElse(null) instanceof AbstractBuilding rb) {
                     requester = rb;
                  } else {
                     requester = buildingAt(colony, request.getRequester().getLocation());
                  }

                  if ((!(requester instanceof BuildingBuilder) || !buildingHolds(requester, deliverable))
                     && this.provide(colony, manager, token, seenForColony, now, smithTier)) {
                     if (++provided >= AutopilotConfig.get(colony, AutopilotConfig.PROVIDENCE_ITEMS_PER_SWEEP)) {
                        return;
                     }
                  }
               }
            }
         }
      }
   }

   private static Treasury.Line ledgerLine(ProvidenceSweep.Category category, ItemStack stack) {
      ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
      if (id.getNamespace().equals("tacz") && id.getPath().equals("ammo")) {
         return Treasury.Line.ROUNDS;
      }

      return switch (category) {
         case TOOLS -> Treasury.Line.TOOLS;
         case ARMOUR_WEAPONS, GUARD_GEAR -> Treasury.Line.GEAR;
         case BUILD_MATERIALS -> Treasury.Line.CONSTRUCTION;
         default -> Treasury.Line.SUPPLY;
      };
   }

   static ProvidenceSweep.Category categoryOf(IBuilding home, IDeliverable deliverable, ItemStack sample) {
      if (home instanceof AbstractBuildingGuards) {
         return ProvidenceSweep.Category.GUARD_GEAR;
      } else if (deliverable instanceof Food) {
         return ProvidenceSweep.Category.FOOD;
      } else if (deliverable instanceof Tool) {
         return ProvidenceSweep.Category.TOOLS;
      } else {
         Item item = sample != null && !sample.isEmpty() ? sample.getItem() : null;
         if (item instanceof ArmorItem
            || item instanceof SwordItem
            || item instanceof BowItem
            || item instanceof CrossbowItem
            || item instanceof ShieldItem
            || item instanceof TridentItem) {
            return ProvidenceSweep.Category.ARMOUR_WEAPONS;
         } else if (item != null && ItemStackUtils.ISFOOD.test(sample)) {
            return ProvidenceSweep.Category.FOOD;
         } else {
            return home instanceof BuildingBuilder ? ProvidenceSweep.Category.BUILD_MATERIALS : ProvidenceSweep.Category.OTHER;
         }
      }
   }

   private boolean provide(IColony colony, IRequestManager manager, IToken<?> token, Map<IToken<?>, Long> seenForColony, long now, int smithTier) {
      IRequest<?> request = manager.getRequestForToken(token);
      if (!(request != null && request.getRequest() instanceof IDeliverable deliverable)) {
         seenForColony.remove(token);
         return false;
      }

      if (CLOSED.contains(request.getState())) {
         seenForColony.remove(token);
         return false;
      }

      if (LogisticsPriority.emergencyResponse(manager, request)) {
         return this.leaveOpen(colony, token, request, "an emergency supply request uses native Warehouse or workshop stock");
      }

      boolean viaWorker = false;
      AbstractBuilding home;
      if (request.getRequester() instanceof IBuildingBasedRequester requester
         && requester.getBuilding(manager, token).orElse(null) instanceof AbstractBuilding building) {
         home = building;
         viaWorker = true;
      } else {
         home = buildingAt(colony, request.getRequester().getLocation());
         if (home == null || home.getTileEntity() == null) {
            ColonyAutopilot.LOGGER
               .info(
                  "[{}] providence cannot physically place request {} ({} at {}) — leaving it open",
                  new Object[]{
                     colony.getName(),
                     token,
                     request.getRequester().getClass().getSimpleName(),
                     request.getRequester().getLocation().getInDimensionLocation().toShortString()
                  }
               );
            seenForColony.put(token, now);
            return false;
         }
      }

      Set<IToken<?>> hopeless = this.unconjurable.computeIfAbsent(ColonyAutopilot.colonyKey(colony), k -> new HashSet<>());
      if (hopeless.contains(token)) {
         return false;
      }

      Predicate<Item> pickable = null;
      if (AutopilotConfig.progressionMode(colony)) {
         String players = playersOwn(colony, manager, request);
         if (players != null) {
            return this.leaveOpen(colony, token, request, players);
         }

         if (deliverable instanceof SmeltableOre
            || deliverable instanceof StackList list && "com.minecolonies.coremod.request.smeltableore".equals(list.getDescription())) {
            return this.leaveOpen(colony, token, request, "the smelter's ore waits for the colony's own miner");
         }

         Predicate<Item> own = deliverable instanceof StackList list ? colonysOwnList(list) : null;
         if (own != null && ((StackList)deliverable).getStacks().stream().noneMatch(listed -> own.test(listed.getItem()))) {
            return this.leaveOpen(colony, token, request, "a list a player set, and the colony conjures only from its own list");
         }

         pickable = own != null ? own : item -> true;
      }

      Treasury.Refusal refusal = AutopilotConfig.progressionMode(colony) ? Treasury.refusal(colony, token) : null;
      if (refusal != null && !refusal.category().allowed(colony)) {
         Treasury.forgetWaitingRequest(colony, token);
         return false;
      }

      if (refusal != null && refusal.credits() >= Treasury.spendable(colony)) {
         return false;
      }

      Map<IToken<?>, ProvidenceSweep.KindOff> switchedOff = this.kindOff.get(ColonyAutopilot.colonyKey(colony));
      ProvidenceSweep.KindOff off = switchedOff == null ? null : switchedOff.get(token);
      if (off != null) {
         if (off.progression() == AutopilotConfig.progressionMode(colony) && !off.category().allowed(colony)) {
            Treasury.forgetWaitingRequest(colony, token);
            return false;
         }

         switchedOff.remove(token);
      }

      ItemStack stack = conjureStackFor(colony, request, deliverable, smithTier, pickable);
      if (stack.isEmpty()) {
         if (deliverable instanceof Tool tool && ToolProgression.waitingForMetal(colony, tool)) {
            return this.leaveOpen(colony, token, request, ToolProgression.readiness(colony).reason());
         } else {
            ColonyAutopilot.LOGGER.debug("[{}] providence found nothing conjurable for request {}", colony.getName(), token);
            hopeless.add(token);
            Treasury.forgetWaitingRequest(colony, token);
            return false;
         }
      } else {
         if (AutopilotConfig.progressionMode(colony)) {
            if (Treasury.holdsItems(stack)) {
               return this.leaveOpen(colony, token, request, "it holds items, and a filled container is never conjured in Progression Mode");
            }

            if (Treasury.neverConjured(stack)) {
               return this.leaveOpen(
                  colony, token, request, "spawners, vaults, trial keys, spawn eggs and Mystical Agriculture's seeds are never conjured in Progression Mode"
               );
            }

            if (Exchange.familyValue(stack.getItem()) > 0L && servedInstead(colony, manager, request, stack, smithTier) instanceof IRequest<?> above) {
               this.reachedAbove.add(above.getId());
               if (this.provide(colony, manager, above.getId(), seenForColony, now, smithTier)) {
                  ColonyAutopilot.LOGGER
                     .debug(
                        "[{}] the providence serves the request {} ({}) itself rather than buy {} for it — {}",
                        new Object[]{
                           colony.getName(),
                           above.getId(),
                           above.getShortDisplayString().getString(),
                           stack.getHoverName().getString(),
                           ItemStackUtils.ISFOOD.test((ItemStack)above.getDisplayStacks().get(0))
                              ? "the colony's food is free"
                              : "it costs less than what it is made of"
                        }
                     );
                  return true;
               }

               return this.leaveOpen(
                  colony,
                  token,
                  request,
                  "the request it is made for is not served now (its kind switched off, no room, or waiting for funds), and the colony never buys the exchange's goods where serving that request costs less"
               );
            }
         }

         ProvidenceSweep.Category category = categoryOf(home, deliverable, stack);
         if ((category == ProvidenceSweep.Category.BUILD_MATERIALS || category == ProvidenceSweep.Category.TOOLS)
            && home instanceof BuildingBuilder hut
            && FoundingSupplies.holdsLegacy(hut)) {
            return this.leaveOpen(colony, token, request, "this native work order has a finite founding entitlement");
         } else if (!category.allowed(colony)) {
            Treasury.forgetWaitingRequest(colony, token);
            this.kindOff
               .computeIfAbsent(ColonyAutopilot.colonyKey(colony), k -> new HashMap<>())
               .put(token, new ProvidenceSweep.KindOff(category, AutopilotConfig.progressionMode(colony)));
            return false;
         } else if (!(colony.getWorld() instanceof ServerLevel level)) {
            return false;
         } else {
            boolean metered = category != ProvidenceSweep.Category.FOOD && !ItemStackUtils.ISFOOD.test(stack) || Exchange.familyValue(stack.getItem()) > 0L;
            if (metered && !Treasury.canAfford(colony, level, Treasury.cost(stack))) {
               Treasury.noteWaitingRequest(colony, token, category, stack);
               long spendable = Math.max(0L, Treasury.spendable(colony));
               long reserved = Treasury.reservedCredits(colony);
               ColonyAutopilot.LOGGER
                  .debug(
                     "[{}] the providence holds {}x {} for funds ({})",
                     new Object[]{
                        colony.getName(),
                        stack.getCount(),
                        stack.getHoverName().getString(),
                        reserved > 0L
                           ? spendable
                              + " credits spendable, "
                              + reserved
                              + " held for research '"
                              + Treasury.reservedFor(colony)
                              + "'; "
                              + Treasury.cost(stack)
                              + " needed"
                           : spendable + " credits, " + Treasury.cost(stack) + " needed"
                     }
                  );
               return false;
            }

            Treasury.forgetWaitingRequest(colony, token);

            String asker;
            String where;
            try {
               asker = request.getRequester().getRequesterDisplayName(manager, request).getString();
               where = request.getRequester().getLocation().getInDimensionLocation().toShortString();
            } catch (RuntimeException e) {
               asker = "?";
               where = "?";
            }

            if (!(deliverable instanceof Tool)) {
               this.workshops.teachCrafterFor(colony, stack);
            }

            ItemStack remainder = stack.copy();
            if (viaWorker) {
               Optional<ICitizenData> citizen = home.getCitizenForRequest(token);
               if (citizen.isPresent()) {
                  remainder = InventoryUtils.addItemStackToItemHandlerWithResult(citizen.get().getInventory(), remainder);
               }
            }

            if (!remainder.isEmpty() && home.getTileEntity() != null) {
               remainder = InventoryUtils.addItemStackToItemHandlerWithResult(home.getItemHandlerCap(), remainder);
            }

            if (remainder.getCount() >= stack.getCount()) {
               return false;
            }

            int placed = stack.getCount() - remainder.getCount();
            if (metered) {
               Treasury.charge(colony, level, Treasury.cost(stack.copyWithCount(placed)), ledgerLine(category, stack));
            }

            try {
               manager.overruleRequest(token, stack.copyWithCount(placed));
            } catch (IllegalArgumentException var26) {
            }

            seenForColony.remove(token);
            ColonyAutopilot.LOGGER
               .debug(
                  "[{}] providence delivered {}x {}{} to {} at {} (request {})",
                  new Object[]{
                     colony.getName(),
                     placed,
                     stack.getHoverName().getString(),
                     placed < stack.getCount() ? " (racks full for the rest)" : "",
                     asker,
                     where,
                     token
                  }
               );
            return true;
         }
      }
   }

   private static IRequest<?> servedInstead(IColony colony, IRequestManager manager, IRequest<?> request, ItemStack stack, int smithTier) {
      long price = Treasury.cost(stack);
      IRequest<?> at = request.getParent() == null ? null : manager.getRequestForToken(request.getParent());

      for (int hop = 0; at != null && hop < 32; hop++) {
         if (at.getRequest() instanceof IDeliverable deliverable && !at.getDisplayStacks().isEmpty()) {
            if (ItemStackUtils.ISFOOD.test((ItemStack)at.getDisplayStacks().get(0))) {
               return at;
            }

            Predicate<Item> own = deliverable instanceof StackList list ? colonysOwnList(list) : null;
            ItemStack instead = conjureStackFor(colony, at, deliverable, smithTier, own != null ? own : item -> true);
            if (!instead.isEmpty() && Treasury.cost(instead) < price) {
               return at;
            }
         }

         at = at.getParent() == null ? null : manager.getRequestForToken(at.getParent());
      }

      return null;
   }

   private boolean leaveOpen(IColony colony, IToken<?> token, IRequest<?> request, String why) {
      Treasury.forgetWaitingRequest(colony, token);
      if (this.leftOpen.computeIfAbsent(ColonyAutopilot.colonyKey(colony), k -> new HashSet<>()).add(token)) {
         ColonyAutopilot.LOGGER
            .debug(
               "[{}] the providence leaves {} (request {}) to the colony's own economy — {}",
               new Object[]{colony.getName(), request.getShortDisplayString().getString(), token, why}
            );
      }

      return false;
   }

   private static Predicate<Item> colonysOwnList(StackList list) {
      String kind = list.getDescription();
      if ("com.minecolonies.coremod.request.burnable".equals(kind)) {
         return item -> item == Items.COAL || item == Items.CHARCOAL;
      }

      boolean compost = "com.minecolonies.coremod.request.compostable".equals(kind);
      if (!compost && !"com.minecolonies.coremod.request.flowers".equals(kind)) {
         return null;
      }

      Set<ItemStorage> seeded = compost
         ? IColonyManager.getInstance().getCompatibilityManager().getCompostInputs()
         : IColonyManager.getInstance().getCompatibilityManager().getImmutableFlowers();
      return item -> BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("minecraft")
         && new ItemStack(item).getFoodProperties(null) == null
         && seeded.contains(new ItemStorage(new ItemStack(item)));
   }

   private static String playersOwn(IColony colony, IRequestManager manager, IRequest<?> request) {
      if (!(colony.getWorld() instanceof ServerLevel level)) {
         return null;
      } else {
         ColonyGrounds var11 = ColonyGrounds.get(level);
         IRequest at = request;

         for (int hop = 0; at != null && hop < 32; hop++) {
            if (tweaksResearchCost(at)) {
               return "a research's cost a player ordered at the university, and only the colony spends ColonyBucks";
            }

            IBuilding asker = (IBuilding)(at.getRequester() instanceof IBuildingBasedRequester based
                  && based.getBuilding(manager, at.getId()).orElse(null) instanceof IBuilding building
               ? building
               : buildingAt(colony, at.getRequester().getLocation()));
            if (asker instanceof PostBox) {
               return "the Postbox is locked in Progression Mode";
            }

            if (asker != null && at.getRequest() instanceof MinimumStack line) {
               if (asker.getModule(MinimumStockModule.class) instanceof MinimumStockModule stock && stock.isStocked(line.getStack())) {
                  if (!autopilotsLine(var11, colony.getID(), asker, stock, line.getStack())) {
                     return "a stock line the autopilot did not set, and only the colony spends ColonyBucks";
                  }
               } else if (!onMenu(asker, line.getStack())) {
                  return "a stock line removed after it asked, and only the colony spends ColonyBucks";
               }
            }

            if (asker instanceof BuildingFarmer
               && at.getRequest() instanceof Stack seed
               && !(at.getRequester() instanceof AbstractCraftingProductionResolver)
               && !FarmFields.sows(seed.getStack().getItem())) {
               return "a seed the autopilot does not sow, and only the colony spends ColonyBucks";
            }

            at = at.getParent() == null ? null : manager.getRequestForToken(at.getParent());
         }

         return null;
      }
   }

   private static boolean onMenu(IBuilding building, ItemStack item) {
      if (building.getModule(RestaurantMenuModule.class) instanceof RestaurantMenuModule menu) {
         boolean cooks = building.getModule(BuildingModules.RESTAURANT_MENU) != null;

         for (ItemStorage dish : menu.getMenu()) {
            if (dish.getItem() == item.getItem()) {
               return true;
            }

            if (cooks
               && IMinecoloniesAPI.getInstance().getFurnaceRecipes().getFirstSmeltingRecipeByResult(dish) instanceof IRecipeStorage recipe
               && !recipe.getInput().isEmpty()
               && ((ItemStorage)recipe.getInput().get(0)).getItem() == item.getItem()) {
               return true;
            }
         }

         return false;
      } else {
         return false;
      }
   }

    private static boolean orphanLine(final IBuilding building, final ItemStack item)
    {
        return !(building.getModule(MinimumStockModule.class) instanceof MinimumStockModule stock && stock.isStocked(item)) && !onMenu(building, item);
    }

   private static boolean autopilotsLine(ColonyGrounds grounds, int colonyId, IBuilding building, MinimumStockModule stock, ItemStack item) {
      int recorded = grounds.stockLine(colonyId, building.getPosition(), item.getItem());
      if (recorded <= 0) {
         return recorded == 0;
      }

      int[] kept = new int[]{0};
      stock.alterItemsToBeKept((matches, amount, tight) -> {
         if (matches.test(item)) {
            kept[0] = amount;
         }
      });
      return kept[0] == recorded * item.getMaxStackSize();
   }

   static boolean tweaksResearchCost(IRequest<?> request) {
      if ("steve_gall.minecolonies_tweaks.core.common.research.ResearchCostResolver".equals(request.getRequester().getClass().getName())) {
         return true;
      }

      Object requestable = request.getRequest();
      if (!"steve_gall.minecolonies_tweaks.api.common.requestsystem.CustomizableRequestable".equals(requestable.getClass().getName())) {
         return false;
      }

      try {
         Object object = requestable.getClass().getMethod("getObject").invoke(requestable);
         return object != null && "steve_gall.minecolonies_tweaks.core.common.research.ResearchCost".equals(object.getClass().getName());
      } catch (ReflectiveOperationException | RuntimeException e) {
         return false;
      }
   }

    public static boolean postboxLocked(final IColony colony)
    {
        return colony != null && AutopilotConfig.SPEC.isLoaded() && AutopilotConfig.masterOn() && AutopilotConfig.progressionMode(colony)
          && !AutopilotConfig.realisticProgression(colony);
    }

    private static void lockPostboxes(final IColony colony)
    {
        final IRequestManager manager = colony.getRequestManager();
        final List<IToken<?>> orders = new ArrayList<>();
        final List<IToken<?>> costs = new ArrayList<>();
        final List<IToken<?>> orphans = new ArrayList<>();
        for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values())
        {
            for (final IToken<?> token : building.getOpenRequestsByRequestableType().getOrDefault(TypeToken.of(MinimumStack.class), List.of()))
            {
                if (manager.getRequestForToken(token) instanceof IRequest<?> request && request.getRequest() instanceof MinimumStack line
                      && orphanLine(building, line.getStack()))
                {
                    orphans.add(token);
                }
            }

            if (building instanceof PostBox)
            {
                building.getOpenRequestsByRequestableType().values().forEach(orders::addAll);
            }
            else if (building instanceof BuildingUniversity)
            {
                for (final Collection<IToken<?>> open : building.getOpenRequestsByRequestableType().values())
                {
                    for (final IToken<?> token : open)
                    {
                        if (manager.getRequestForToken(token) instanceof IRequest<?> request && tweaksResearchCost(request))
                        {
                            costs.add(token);
                        }
                    }
                }
            }
        }
        final int cancelled = cancelOpen(manager, orders);
        if (cancelled > 0)
        {
            ColonyAutopilot.LOGGER.info("[{}] the Postbox is locked in Progression Mode — {} open order(s) cancelled", colony.getName(), cancelled);
        }
        final int costsCancelled = cancelOpen(manager, costs);
        if (costsCancelled > 0)
        {
            ColonyAutopilot.LOGGER.info("[{}] a research's cost is the colony's to buy in Progression Mode — {} research-cost order(s) at the university cancelled",
              colony.getName(), costsCancelled);
        }
        final int orphansCancelled = cancelOpen(manager, orphans);
        if (orphansCancelled > 0)
        {
            ColonyAutopilot.LOGGER.info("[{}] {} request(s) left open by a removed stock line or menu dish cancelled — nothing asks for them any more",
              colony.getName(), orphansCancelled);
        }
    }

    private static int cancelOpen(final IRequestManager manager, final List<IToken<?>> tokens)
    {
        int cancelled = 0;
        for (final IToken<?> token : tokens)
        {
            final IRequest<?> request = manager.getRequestForToken(token);
            if (request != null && !CLOSED.contains(request.getState()))
            {
                manager.updateRequestState(token, RequestState.CANCELLED);
                cancelled++;
            }
        }
        return cancelled;
    }

    static void addStockLine(final IBuilding building, final MinimumStockModule stock, final ItemStack stack, final int stacks)
    {
        stock.addMinimumStock(stack, stacks);
        recordStockLine(building, stock, stack, stacks);
    }

    static void recordStockLine(final IBuilding building, final MinimumStockModule stock, final ItemStack stack, final int stacks)
    {
        if (stock.isStocked(stack) && building.getColony() != null && building.getColony().getWorld() instanceof ServerLevel level)
        {
            ColonyGrounds.get(level).setStockLine(building.getColony().getID(), building.getPosition(), stack.getItem(), stacks);
        }
    }

    static void removeStockLine(final IBuilding building, final MinimumStockModule stock, final ItemStack stack)
    {
        stock.removeMinimumStock(stack);
        if (building.getColony() != null && building.getColony().getWorld() instanceof ServerLevel level)
        {
            ColonyGrounds.get(level).setStockLine(building.getColony().getID(), building.getPosition(), stack.getItem(), 0);
        }
    }

    private static ItemStack findInReach(final AbstractBuilding home, final IToken<?> token, final IDeliverable deliverable)
    {
        return findInReach(home, token, deliverable, 0);
    }

   static ItemStack findInReach(AbstractBuilding home, IToken<?> token, IDeliverable deliverable, int constructionQuantity) {
      List<IItemHandler> reach = new ArrayList<>();
      home.getCitizenForRequest(token).ifPresent(citizen -> {
         if (citizen.getInventory() != null) {
            reach.add(citizen.getInventory());
         }
      });
      if (home.getItemHandlerCap() != null) {
         reach.add(home.getItemHandlerCap());
      }

      ItemStack first = ItemStack.EMPTY;
      int held = 0;

      for (IItemHandler handler : reach) {
         for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stack = handler.getStackInSlot(slot);
            if (!stack.isEmpty() && deliverable.matches(stack)) {
               if (first.isEmpty()) {
                  first = stack;
               }

               if (constructionQuantity == 0 || ItemStack.isSameItemSameComponents(first, stack)) {
                  held += stack.getCount();
               }
            }
         }
      }

      if (!first.isEmpty() && held >= Math.max(1, Math.max(constructionQuantity, deliverable.getMinimumCount()))) {
         ItemStack copy = first.copy();
         copy.setCount(constructionQuantity > 0 ? constructionQuantity : Math.min(deliverable.getCount(), first.getCount()));
         return copy;
      } else {
         return ItemStack.EMPTY;
      }
   }

   private static AbstractBuilding buildingAt(IColony colony, ILocation location) {
      if (location != null && colony.getDimension().equals(location.getDimension())) {
         return colony.getServerBuildingManager().getBuilding(location.getInDimensionLocation()) instanceof AbstractBuilding building ? building : null;
      } else {
         return null;
      }
   }

   static List<ItemStack> warehouseStacks(IColony colony) {
      List<ItemStack> stock = new ArrayList<>();

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutWareHouse
            && building.getBuildingLevel() > 0
            && building.getTileEntity() != null) {
            IItemHandler racks = building.getItemHandlerCap();
            if (racks != null) {
               for (int slot = 0; slot < racks.getSlots(); slot++) {
                  ItemStack stack = racks.getStackInSlot(slot);
                  if (!stack.isEmpty()) {
                     stock.add(stack);
                  }
               }
            }
         }
      }

      return stock;
   }

    private static boolean holds(final List<ItemStack> warehouseStock, final IDeliverable deliverable)
    {
        for (final ItemStack stack : warehouseStock)
        {
            if (deliverable.matches(stack))
            {
                return true;
            }
        }
        return false;
    }

    private static boolean inFlight(final IRequest<?> request)
    {
        return (request.getState() == RequestState.FOLLOWUP_IN_PROGRESS || request.getState() == RequestState.RESOLVED)
                 && request.hasChildren();
    }

   static List<ItemStack> courierStacks(IColony colony) {
      List<ItemStack> carried = new ArrayList<>();

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutWareHouse && building.getBuildingLevel() > 0) {
            for (ICitizenData courier : ((CourierAssignmentModule)building.getModule(BuildingModules.WAREHOUSE_COURIERS)).getAssignedCitizen()) {
               IItemHandler pockets = courier.getInventory();

               for (int slot = 0; pockets != null && slot < pockets.getSlots(); slot++) {
                  ItemStack stack = pockets.getStackInSlot(slot);
                  if (!stack.isEmpty()) {
                     carried.add(stack);
                  }
               }
            }
         }
      }

      return carried;
   }

   static boolean hasCouriers(IColony colony) {
      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutWareHouse
            && building.getBuildingLevel() > 0
            && !((CourierAssignmentModule)building.getModule(BuildingModules.WAREHOUSE_COURIERS)).getAssignedCitizen().isEmpty()) {
            return true;
         }
      }

      return false;
   }

    private static boolean craftingOn(final IRequestManager manager, final IToken<?> token)
    {
        try
        {
            return manager.getResolverForRequest(token) instanceof AbstractCraftingRequestResolver;
        }
        catch (final IllegalArgumentException e)
        {
            return false;
        }
    }

    private static boolean buildingHolds(final IBuilding building, final IDeliverable deliverable)
    {
        final IItemHandler racks = building.getItemHandlerCap();
        if (racks == null)
        {
            return false;
        }
        for (int slot = 0; slot < racks.getSlots(); slot++)
        {
            final ItemStack stack = racks.getStackInSlot(slot);
            if (!stack.isEmpty() && deliverable.matches(stack))
            {
                return true;
            }
        }
        return false;
    }

   private static ItemStack conjureStackFor(IColony colony, IRequest<?> request, IDeliverable deliverable, int smithTier, Predicate<Item> permitted) {
      Predicate<Item> pickable = deliverable instanceof Tool
         ? item -> (permitted == null || permitted.test(item)) && ToolProgression.allows(colony, new ItemStack(item))
         : permitted;
      int tierCap = smithTier == 2 ? 1561 : (smithTier == 1 ? 500 : 150);
      int armorCap = smithTier == 2 ? 528 : (smithTier == 1 ? 250 : 150);
      ItemStack match = ItemStack.EMPTY;
      if (pickable != null && deliverable instanceof StackList list) {
         long cheapest = Long.MAX_VALUE;

         for (ItemStack listed : list.getStacks()) {
            ItemStack candidate = new ItemStack(listed.getItem());
            if (pickable.test(candidate.getItem()) && deliverable.matches(candidate) && !Treasury.isCurrency(candidate)) {
               long cost = Treasury.cost(candidate);
               if (cost < cheapest || cost == cheapest && BuiltInRegistries.ITEM.getId(candidate.getItem()) < BuiltInRegistries.ITEM.getId(match.getItem())) {
                  match = candidate;
                  cheapest = cost;
               }
            }
         }
      }

      if (match.isEmpty()) {
         for (Item item : BuiltInRegistries.ITEM) {
            ItemStack candidate = new ItemStack(item);
            if ((pickable == null || pickable.test(item)) && deliverable.matches(candidate) && !Treasury.isCurrency(candidate)) {
               match = candidate;
               break;
            }
         }
      }

      if (match.isEmpty()) {
         for (ItemStack display : request.getDisplayStacks()) {
            if ((pickable == null || pickable.test(display.getItem())) && deliverable.matches(display)) {
               match = display.copy();
               break;
            }
         }

         if (match.isEmpty()) {
            return ItemStack.EMPTY;
         }
      }

      if (BuiltInRegistries.ITEM.getKey(match.getItem()).getNamespace().equals("domum_ornamentum")) {
         ItemStack textured = ItemStack.EMPTY;

         for (ItemStack display : request.getDisplayStacks()) {
            if (deliverable.matches(display)) {
               textured = display.copy();
               break;
            }
         }

         if (textured.isEmpty()) {
            return ItemStack.EMPTY;
         }

         match = textured;
      }

      if (match.getMaxDamage() > 0) {
         ItemStack gear = ItemStack.EMPTY;

         for (Item item : gearLadder()) {
            ItemStack candidate = new ItemStack(item);
            int cap = item instanceof ArmorItem ? armorCap : tierCap;
            if (candidate.getMaxDamage() <= cap && (pickable == null || pickable.test(item)) && deliverable.matches(candidate)) {
               gear = candidate;
               break;
            }
         }

         if (gear.isEmpty()) {
            List<Item> ladder = gearLadder();

            for (int i = ladder.size() - 1; i >= 0; i--) {
               ItemStack candidate = new ItemStack((ItemLike)ladder.get(i));
               if ((pickable == null || pickable.test(candidate.getItem())) && deliverable.matches(candidate)) {
                  gear = candidate;
                  break;
               }
            }
         }

         if (gear.isEmpty()) {
            return ItemStack.EMPTY;
         }

         match = gear;
      } else if (deliverable instanceof Tool && !BuiltInRegistries.ITEM.getKey(match.getItem()).getNamespace().equals("minecraft")) {
         if (BuiltInRegistries.ITEM.getKey(match.getItem()).getNamespace().equals("tacz") && ModList.get().isLoaded("tacz")) {
            ItemStack rifle = GunEnchants.standardIssue();
            return deliverable.matches(rifle) ? rifle : ItemStack.EMPTY;
         }

         return ItemStack.EMPTY;
      }

      if (!Treasury.isCurrency(match) && !Treasury.carriesCurrency(match)) {
         int pace = ItemStackUtils.ISFOOD.test(match) ? match.getMaxStackSize() : (FARM_PRODUCE.contains(match.getItem()) ? 8 : 64);
         match.setCount(Math.min(deliverable.getCount(), Math.min(pace, match.getMaxStackSize())));
         return match;
      } else {
         return ItemStack.EMPTY;
      }
   }

   private static List<Item> gearLadder() {
      if (gearByDurability == null) {
         Map<Item, Integer> durability = new HashMap<>();

         for (Item item : BuiltInRegistries.ITEM) {
            int maxDamage = new ItemStack(item).getMaxDamage();
            if (maxDamage > 0
               && BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("minecraft")
               && !BuiltInRegistries.ITEM.getKey(item).getPath().startsWith("netherite_")) {
               durability.put(item, maxDamage);
            }
         }

         List<Item> ladder = new ArrayList<>(durability.keySet());
         ladder.sort(
            Comparator.<Item>comparingInt(durability::get)
               .reversed()
               .thenComparing(Comparator.<Item>comparingInt(itemx -> itemx instanceof ArmorItem armor ? armor.getDefense() : 0).reversed())
               .thenComparing(
                  Comparator.<Item>comparingInt(itemx -> itemx instanceof ArmorItem ? ItemStackUtils.getArmorLevel(new ItemStack(itemx)) : 0).reversed()
               )
               .thenComparing(itemx -> BuiltInRegistries.ITEM.getKey(itemx).toString())
         );
         gearByDurability = ladder;
      }

      return gearByDurability;
   }

   enum Category {
      FOOD(AutopilotConfig.PROVIDENCE_FOOD),
      TOOLS(AutopilotConfig.PROVIDENCE_TOOLS),
      ARMOUR_WEAPONS(AutopilotConfig.PROVIDENCE_ARMOUR_WEAPONS),
      BUILD_MATERIALS(AutopilotConfig.PROVIDENCE_BUILD_MATERIALS),
      GUARD_GEAR(AutopilotConfig.PROVIDENCE_GUARD_GEAR),
      OTHER(null);

      private final BooleanValue gate;

        Category(final net.neoforged.neoforge.common.ModConfigSpec.BooleanValue gate)
        {
            this.gate = gate;
        }

      boolean allowed(IColony colony) {
         return this.gate == null || AutopilotConfig.get(colony, this.gate);
      }
   }

   private record KindOff(ProvidenceSweep.Category category, boolean progression) {
   }
}
