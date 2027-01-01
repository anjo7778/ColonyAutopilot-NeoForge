package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.NativeDiningRations;
import com.backwards.colonyautopilot.ProviderMilitary;
import com.backwards.colonyautopilot.api.MilitaryApi.Availability;
import com.backwards.colonyautopilot.api.MilitaryApi.CitizenOperation;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.permissions.Rank;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.ai.statemachine.basestatemachine.BasicStateMachine;
import com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.ITickingTransition;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.NoPrivateCrafterWorkerModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkCook;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_dining_episode_guards")
@PrefixGameTestTemplate(false)
public final class NativeDiningEpisodeGuardGameTest {
   @GameTest(template = "colony", batch = "native_dining_episode_guards", timeoutTicks = 6000)
   public static void onlyConservedNativePaymentRetainsScarcityAndCurrentAuthorityStillGoverns(GameTestHelper test) {
      open(test, 0);
   }

   @GameTest(template = "colony", batch = "native_dining_episode_clock", timeoutTicks = 30000)
   public static void realElapsedDayExpiresTheOriginalEpisodeWithoutReadOrPaymentRenewal(GameTestHelper test) {
      open(test, 1);
   }

   private static void open(GameTestHelper test, int mode) {
      if (StructurePacks.getStructurePack("Caledonia") == null) {
         test.runAfterDelay(5L, () -> open(test, mode));
      } else {
         BlockPos center = test.absolutePos(new BlockPos(900000 + mode * 512, 80, 900000));
         NativeFixtureReady.run(test, center, () -> setup(test, center, mode));
      }
   }

   private static void setup(GameTestHelper test, BlockPos center, int mode) {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "EpisodeGuard" + mode));
      owner.setPos(Vec3.atBottomCenterOf(center));
      owner.setInvulnerable(true);
      level.addNewPlayer(owner);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Native paid dining episode controls", "Caledonia");
      test.assertTrue(colony != null, "The independent native episode colony must register");
      AtomicBoolean closed = new AtomicBoolean();
      final Runnable close = () -> {
         if (closed.compareAndSet(false, true)) {
            try {
               IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            } finally {
               owner.discard();
            }
         }
      };
      test.testInfo.addListener(new GameTestListener() {
         public void testStructureLoaded(GameTestInfo info) {
         }

         public void testPassed(GameTestInfo info, GameTestRunner runner) {
            close.run();
         }

         public void testFailed(GameTestInfo info, GameTestRunner runner) {
            close.run();
         }

         public void testAddedForRerun(GameTestInfo before, GameTestInfo after, GameTestRunner runner) {
            close.run();
         }
      });

      try {
         NativeCoordinatedSiteGameTests.prepareGround(test, colony, center);

         for (BlockPos at : BlockPos.betweenClosed(center.offset(-18, 0, -18), center.offset(18, 4, 18))) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
         }

         for (String key : List.of(
            "growth.expansion",
            "autoupgrade.enabled",
            "providence.enabled",
            "providence.restaurantMenus",
            "research.autoResearch",
            "workshops.warehouseStock",
            "workshops.teachRecipes",
            "cooperation.enabled",
            "workforce.enabled",
            "planning.earlyUniversity",
            "planning.hutProcurement",
            "planning.emergencyManagement",
            "strategy.enabled",
            "housing.enabled"
         )) {
            setting(test, colony, key, "false");
         }

         for (String key : List.of("growth.enabled", "growth.needsDriven", "planning.realisticProgression", "production.enabled", "strategy.allowSpending")) {
            setting(test, colony, key, "true");
         }

         setting(test, colony, "strategy.mode", "auto");
         NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, center.north(12), "fundamentals/townhall", 1);
         BoolSetting moveIn = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (moveIn.getValue()) {
            moveIn.trigger();
         }

         NativeDiningEpisodeGuardGameTest.Kitchen primary = kitchen(test, colony, center);
         NativeDiningEpisodeGuardGameTest.Kitchen other = kitchen(test, colony, center.west(12));
         ArrayList<NativeDiningEpisodeGuardGameTest.Person> diners = new ArrayList<>();

         for (int index = 0; index < 4; index++) {
            IBuilding home = NativeStrategicGovernorGameTests.hut(
               test, colony, ModBlocks.blockHutHome, center.east(12).offset(0, 0, -9 + index * 6), "fundamentals/residence", 1
            );
            LivingBuildingModule living = (LivingBuildingModule)home.getModule(LivingBuildingModule.class);
            living.setHiringMode(HiringMode.AUTO);
            ICitizenData data = colony.getCitizenManager().createAndRegisterCivilianData();
            data.setIsChild(false);
            BlockPos at = index == 3 ? center.east(18) : center.south(2).offset(index - 1, 0, 0);
            colony.getCitizenManager().spawnOrCreateCivilian(data, level, List.of(at), true);
            test.assertTrue(data.getEntity().isPresent() && living.assignCitizen(data), "Each native diner must own its Residence");
            EntityCitizen actor = (EntityCitizen)data.getEntity().orElseThrow();
            actor.setPos(Vec3.atBottomCenterOf(at));
            actor.setOnGround(true);
            actor.setPersistenceRequired();
            actor.setInvulnerable(true);
            data.setPaused(true);
            data.setSaturation(35.0);
            data.setJustAte(true);
            data.setWorking(false);
            diners.add(new NativeDiningEpisodeGuardGameTest.Person(data, actor, home, actor.position()));
         }

         colony.getPackageManager().getCloseSubscribers().add(owner);
         NativeDiningEpisodeGuardGameTest.Scene scene = new NativeDiningEpisodeGuardGameTest.Scene(
            test, level, colony, owner, primary, other, List.copyOf(diners), close
         );
         ArrayList<EntityCitizen> actors = new ArrayList<>();
         actors.add(primary.actor());
         actors.add(other.actor());
         diners.forEach(person -> actors.add(person.actor()));
         afterControllers(scene, actors, 0, () -> {
            try {
               stage(scene, 0.0, 33);
               stock(scene, other.cook().getInventory(), meal().copyWithCount(33));
               test.assertTrue(FoodUtils.getFoodValue(meal(), diners.getFirst().actor()) == 5.0, "The actual native selected meal must have value five");
               if (mode == 0) {
                  boundaries(scene);
                  test.succeed();
               } else {
                  expiry(scene);
               }
            } catch (Throwable error) {
               close.run();
               throw failed(error);
            }
         });
      } catch (Throwable error) {
         close.run();
         throw failed(error);
      }
   }

   private static NativeDiningEpisodeGuardGameTest.Kitchen kitchen(GameTestHelper test, Colony colony, BlockPos at) {
      ServerLevel level = test.getLevel();
      BuildingCook building = (BuildingCook)NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutCook, at, "fundamentals/cook", 1);
      building.setCorners(at.offset(-3, -1, -3), at.offset(3, 3, 3));
      ((AbstractTileEntityColonyBuilding)level.getBlockEntity(at)).setSchematicCorners(at.offset(-3, -1, -3), at.offset(3, 3, 3));
      BlockPos oven = at.east(3);
      level.setBlockAndUpdate(oven, Blocks.FURNACE.defaultBlockState());
      ((FurnaceUserModule)building.getModule(BuildingModules.FURNACE)).onBlockPlacedInBuilding(level.getBlockState(oven), oven, level);
      NoPrivateCrafterWorkerModule workers = (NoPrivateCrafterWorkerModule)building.getModule(BuildingModules.COOK_WORK);
      workers.setHiringMode(HiringMode.AUTO);
      NativeStrategicGovernorGameTests.staff(test, colony, building, workers, at.south());
      ICitizenData cook = workers.getFirstCitizen();
      EntityCitizen actor = (EntityCitizen)cook.getEntity().orElseThrow();
      actor.setPos(Vec3.atBottomCenterOf(at.south()));
      actor.setOnGround(true);
      actor.setPersistenceRequired();
      actor.setInvulnerable(true);
      cook.setPaused(true);
      cook.setSaturation(35.0);
      cook.setJustAte(true);
      RestaurantMenuModule menu = (RestaurantMenuModule)building.getModule(BuildingModules.RESTAURANT_MENU);

      for (ItemStorage item : List.copyOf(menu.getMenu())) {
         menu.removeMenuItem(item.getItemStack());
      }

      menu.addMenuItem(meal());
      TileEntityRack rack = (TileEntityRack)level.getBlockEntity(at);
      clear(rack.getInventory());
      clear(cook.getInventory());
      return new NativeDiningEpisodeGuardGameTest.Kitchen(building, rack, cook, actor, actor.position());
   }

   private static void afterControllers(NativeDiningEpisodeGuardGameTest.Scene s, List<EntityCitizen> actors, int index, Runnable ready) {
      if (index == actors.size()) {
         ready.run();
      } else {
         NativeCookHungryContinuationGameTest.afterController(s.test(), actors.get(index), controller -> afterControllers(s, actors, index + 1, ready));
      }
   }

   private static void boundaries(NativeDiningEpisodeGuardGameTest.Scene s) throws Exception {
      query(s, s.primary(), s.diners().getFirst(), meal(), 18, 2, 2, "Fresh three-person critical shortage");
      NativeDiningEpisodeGuardGameTest.Custody before = snapshot(s);
      Object unpaid = begin(s, false);
      s.test().assertTrue(unpaid != null && amount(unpaid) == 2 && before.equals(snapshot(s)), "Staging the native quantity witness must be read-only");
      finish(unpaid);
      finish(unpaid);
      s.test().assertTrue(before.equals(snapshot(s)), "A zero-payment witness settles once without arming history or touching custody");
      noHistory(s, "Pure queries and a settled unpaid witness cannot retain shortage after all diners reach five");
      stage(s, 0.0, 33);
      Object lostOnly = begin(s, false);
      remove(s, s.primary().cook().getInventory(), 2);
      finish(lostOnly);
      noHistory(s, "Source-only loss without a matching recipient gain cannot arm history");
      stage(s, 0.0, 33);
      Object changedComponents = begin(s, false);
      remove(s, s.primary().cook().getInventory(), 2);
      ItemStack named = meal().copyWithCount(2);
      named.set(DataComponents.CUSTOM_NAME, Component.literal("Different declared components"));
      stock(s, s.diners().getFirst().data().getInventory(), named);
      finish(changedComponents);
      noHistory(s, "A component-distinct recipient gain cannot prove the selected-item payment");
      stage(s, 0.0, 33);
      fullBag(s.diners().getFirst());
      Object noSaturation = begin(s, true);
      remove(s, s.primary().cook().getInventory(), 2);
      finish(noSaturation);
      noHistory(s, "Direct source debit without native saturation gain cannot arm history");
      stage(s, 0.0, 33);
      fullBag(s.diners().getFirst());
      Object changedBag = begin(s, true);
      remove(s, s.primary().cook().getInventory(), 2);
      s.diners().getFirst().data().increaseSaturation(10.0);
      s.diners().getFirst().data().getInventory().setStackInSlot(0, new ItemStack(Items.STONE, 64));
      finish(changedBag);
      noHistory(s, "Direct payment with a changed unrelated bag slot remains ambiguous");
      stage(s, 0.0, 33);
      Object changedActor = begin(s, false);
      remove(s, s.primary().cook().getInventory(), 2);
      stock(s, s.diners().getFirst().data().getInventory(), meal().copyWithCount(2));
      s.diners().getFirst().data().setPaused(true);
      finish(changedActor);
      noHistory(s, "Withdrawn actual recipient authority prevents even a numerically conserved witness from arming");
      stage(s, 0.0, 33);
      nativePayment(s);
      NativeDiningEpisodeGuardGameTest.Receipt receipt = receipt(s);
      s.test()
         .assertTrue(receipt != null && receipt.ordinary() == 54L, "The first actual two-item native transfer must capture the original three-by-eighteen bill");
      stage(s, 5.0, 31);
      query(s, s.primary(), s.diners().getFirst(), meal(), 17, 1, 1, "A real paid episode retains one-item recovery after the critical cohort disappears");
      NativeDiningEpisodeGuardGameTest.Person target = s.diners().getFirst();
      target.data().setSaturation(10.0);
      target.data().setJustAte(true);
      query(
         s,
         s.primary(),
         target,
         meal(),
         15,
         1,
         0,
         "The actual stale average/justAte native target retains only a positive one-item portion or a zero direct budget"
      );
      target.data().setSaturation(5.0);
      target.data().setJustAte(false);
      target.data().setPaused(true);
      held(s, "A history receipt never bypasses paused recipient authority");
      target.data().setPaused(false);
      s.primary().cook().setPaused(true);
      held(s, "A history receipt never bypasses paused Cook authority");
      s.primary().cook().setPaused(false);
      NoPrivateCrafterWorkerModule workers = (NoPrivateCrafterWorkerModule)s.primary().building().getModule(BuildingModules.COOK_WORK);
      workers.setHiringMode(HiringMode.MANUAL);
      held(s, "Manual Cook employment remains binding during history");
      workers.setHiringMode(HiringMode.AUTO);
      LivingBuildingModule living = (LivingBuildingModule)target.home().getModule(LivingBuildingModule.class);
      living.setHiringMode(HiringMode.MANUAL);
      held(s, "Manual recipient Residence remains binding during history");
      living.setHiringMode(HiringMode.AUTO);

      for (String key : List.of("strategy.allowSpending", "production.enabled", "growth.enabled")) {
         setting(s.test(), s.colony(), key, "false");
         held(s, "Current saved authority " + key);
         setting(s.test(), s.colony(), key, "true");
      }

      Rank rank = s.colony().getPermissions().getRankOwner();
      s.colony().getPermissions().setPermission(rank, Action.OPEN_CONTAINER, false);
      held(s, "Current native container permission");
      s.colony().getPermissions().setPermission(rank, Action.OPEN_CONTAINER, true);
      Object policy = method(MilitaryConsumerGameTest.class, "select", GameTestHelper.class, IColony.class, ServerPlayer.class)
         .invoke(null, s.test(), s.colony(), s.owner());
      Method person = method(policy.getClass(), "person", ICitizenData.class, Availability.class, boolean.class);
      person.invoke(policy, target.data(), Availability.EXPEDITION_RESERVED, false);
      method(policy.getClass(), "changed").invoke(policy);
      s.test()
         .assertTrue(
            ProviderMilitary.changeHold(target.data(), CitizenOperation.ECONOMIC_WORK, null, s.primary().building().getID()) != null,
            "The selected provider must actually reserve the tested recipient"
         );
      held(s, "Actual provider reservations remain binding during history");
      person.invoke(policy, target.data(), Availability.LOCAL_DEFENDER, true);
      method(policy.getClass(), "changed").invoke(policy);
      stock(s, target.data().getInventory(), new ItemStack(Items.BREAD));
      held(s, "An actual personally edible meal still excludes its owner");
      clear(target.data().getInventory());
      target.actor().setPos(Vec3.atBottomCenterOf(s.primary().building().getID().south(9)));
      held(s, "The actual native recipient must still be physically inside this Restaurant");
      target.actor().setPos(target.position());
      target.actor().setPos(Vec3.atBottomCenterOf(s.other().building().getID().south(2)));
      query(s, s.other(), target, meal(), 17, 17, -1, "A separate current Restaurant does not inherit another Restaurant's paid episode");
      target.actor().setPos(target.position());
      EntityCitizen alias = (EntityCitizen)s.primary().actor().getType().create(s.level());
      s.test().assertTrue(alias != null, "The equal-native-ID control must instantiate a distinct unregistered actor");
      alias.setCitizenId(s.primary().cook().getId());
      alias.getCitizenColonyHandler().setColonyId(s.colony().getID());
      s.test().assertTrue(alias != s.primary().actor() && alias.equals(s.primary().actor()), "Pinned native equality must alias these distinct actors");
      NativeDiningEpisodeGuardGameTest.Custody identityBefore = snapshot(s);
      s.test()
         .assertTrue(
            NativeDiningRations.portion(s.primary().building(), alias, target.data(), meal(), 17) == 17
               && NativeDiningRations.directBudget(s.primary().building(), alias, target.data(), meal(), 10) == -1
               && identityBefore.equals(snapshot(s)),
            "An equal-ID unregistered serving actor cannot use the real Restaurant's history"
         );
      NativeDiningEpisodeGuardGameTest.Person fourth = s.diners().get(3);
      fourth.data().setPaused(false);
      fourth.data().setSaturation(5.0);
      fourth.actor().setPos(Vec3.atBottomCenterOf(s.primary().building().getID().south(3)));
      ready(s, 54);
      query(s, s.primary(), target, meal(), 17, 17, -1, "Restoring the captured54 bill bypasses history even when four noncritical diners would now request68");
      ready(s, 31);
      fourth.data().setPaused(true);
      fourth.actor().setPos(fourth.position());
      query(s, s.primary(), target, meal(), 17, 1, 1, "A plentiful read neither erases nor renews the fixed recent context");
      s.test()
         .assertTrue(
            receipt(s).identity() == receipt.identity() && receipt(s).issued() == receipt.issued(),
            "All pure history/authority/plentiful observations must retain the original receipt identity and fixed timestamp"
         );
      LogUtils.getLogger()
         .info(
            "[NATIVE DINING EPISODE GUARDS] PASS pure/no-debit/component/direct-bag/current-authority/stale-target/Restaurant-identity/original-bill controls"
         );
   }

   private static void expiry(NativeDiningEpisodeGuardGameTest.Scene s) throws Exception {
      nativePayment(s);
      NativeDiningEpisodeGuardGameTest.Receipt initial = receipt(s);
      s.test().assertTrue(initial != null && initial.issued() == s.level().getGameTime(), "The real native payment must issue at the current world tick");
      delayNativeActors(s);
      pause(s);
      // Only the receipt ages in this clock test. Do not leave the staged
      // crisis diners starving for the entire intervening day.
      for (EntityCitizen actor : allActors(s)) {
         actor.getCitizenData().setSaturation(35.0);
         // Isolate receipt expiry from a random infection during the idle day.
         // This is the clock fixture only. The growth runs have normal disease.
         var health = actor.getCitizenData().getCitizenDiseaseHandler();
         s.test().assertTrue(!health.isSick(), "Start the receipt clock with healthy actors");
         var saved = new net.minecraft.nbt.CompoundTag();
         health.write(saved);
         var state = saved.getCompound("disease");
         state.putInt("immunity", 26000);
         saved.put("disease", state);
         health.read(saved);
      }
      at(
         s,
         initial.issued() + 23999L,
         () -> {
            stage(s, 0.0, 33);
            nativePayment(s);
            s.test()
               .assertTrue(
                  receipt(s).identity() == initial.identity() && receipt(s).issued() == initial.issued(),
                  "An actual capped native payment just before expiry cannot renew the original episode"
               );
            stage(s, 5.0, 31);
            query(s, s.primary(), s.diners().getFirst(), meal(), 17, 1, 1, "A read before the fixed deadline remains capped");
            pause(s);
            at(
               s,
               initial.issued() + 24000L,
               () -> {
                  stage(s, 5.0, 31);
                  query(
                     s,
                     s.primary(),
                     s.diners().getFirst(),
                     meal(),
                     17,
                     1,
                     1,
                     "The fixed shortage context is valid through exactly24000 real elapsed world ticks"
                  );
                  pause(s);
                  at(
                     s,
                     initial.issued() + 24001L,
                     () -> {
                        stage(s, 5.0, 31);
                        query(
                           s,
                           s.primary(),
                           s.diners().getFirst(),
                           meal(),
                           17,
                           17,
                           -1,
                           "At24001 real elapsed world ticks, no current critical diner means ordinary native quantities return"
                        );
                        s.test()
                           .assertTrue(
                              receipt(s).identity() == initial.identity() && receipt(s).issued() == initial.issued(),
                              "Expiry is evaluated without mutating history from a read-only quantity query"
                           );
                        LogUtils.getLogger()
                           .info(
                              "[NATIVE DINING EPISODE GUARDS] PASS actual elapsed ticks23999/24000/24001, same original receipt, no payment/read renewal, no clock writes"
                           );
                        s.test().succeed();
                     }
                  );
               }
            );
         }
      );
   }

   private static void at(NativeDiningEpisodeGuardGameTest.Scene s, long tick, NativeDiningEpisodeGuardGameTest.Checked action) {
      long delay = tick - s.level().getGameTime();
      s.test().assertTrue(delay > 0L, "The fixed-clock probe must be scheduled strictly in the future");
      s.test().runAfterDelay(delay, () -> {
         try {
            s.test().assertTrue(s.level().getGameTime() == tick, "Use actual elapsed world ticks, without changing either clock");
            action.run();
         } catch (Throwable error) {
            s.close().run();
            throw failed(error);
         }
      });
   }

   private static void delayNativeActors(NativeDiningEpisodeGuardGameTest.Scene s) throws Exception {
      for (EntityCitizen actor : allActors(s)) {
         Set<ITickingTransition<?>> transitions = Collections.newSetFromMap(new IdentityHashMap<>());

         for (String name : List.of("transitionMap", "eventTransitionMap")) {
            Field field = BasicStateMachine.class.getDeclaredField(name);
            field.setAccessible(true);
            Map<?, ?> registered = (Map<?, ?>)field.get(actor.getCitizenAI());
            s.test().assertTrue(registered.size() <= 128, "Bound the declared native machine delay control");

            for (Object group : registered.values()) {
               for (Object transition : (List)group) {
                  s.test().assertTrue(transition instanceof ITickingTransition, "Delay only actual native ticking transitions");
                  transitions.add((ITickingTransition<?>)transition);
               }
            }
         }

         s.test()
            .assertTrue(
               !transitions.isEmpty() && transitions.size() <= 256 && NativeCookHungryContinuationGameTest.originalController(actor) != null,
               "Every delayed actor must retain its original initialized native controller"
            );
         int delay = Math.multiplyExact(30000, Math.max(1, actor.getCitizenAI().getTickRate()));

         for (ITickingTransition<?> transition : transitions) {
            transition.setTicksToUpdate(delay);
         }
      }
   }

   private static void noHistory(NativeDiningEpisodeGuardGameTest.Scene s, String reason) throws Exception {
      s.test().assertTrue(receipt(s) == null, reason + ": no paid episode may exist");
      stage(s, 5.0, 31);
      query(s, s.primary(), s.diners().getFirst(), meal(), 17, 17, -1, reason);
   }

   private static Object begin(NativeDiningEpisodeGuardGameTest.Scene s, boolean direct) throws Exception {
      return method(
            NativeDiningRations.class, "begin", BuildingCook.class, AbstractEntityCitizen.class, ICitizenData.class, ItemStack.class, int.class, boolean.class
         )
         .invoke(null, s.primary().building(), s.primary().actor(), s.diners().getFirst().data(), meal(), direct ? 10 : 18, direct);
   }

   private static int amount(Object serving) throws Exception {
      return (Integer)method(serving.getClass(), "amount").invoke(serving);
   }

   private static void finish(Object serving) throws Exception {
      if (serving != null) {
         method(NativeDiningRations.class, "finished", serving.getClass()).invoke(null, serving);
      }
   }

   private static void nativePayment(NativeDiningEpisodeGuardGameTest.Scene s) throws Exception {
      EntityAIWorkCook ai = ai(s.primary());
      Deque<AbstractEntityCitizen> queue = queue(s.primary());
      queue.clear();
      method(EntityAIWorkCook.class, "checkForImportantJobs").invoke(ai);
      s.test()
         .assertTrue(
            queue.size() == 3 && queue.stream().allMatch(actor -> s.diners().subList(0, 3).stream().anyMatch(person -> person.actor() == actor)),
            "The original native Cook must select exactly the three present foodless diners"
         );
      AbstractEntityCitizen recipient = queue.peekFirst();
      int before = count(s.primary().cook().getInventory());
      double saturation = recipient.getCitizenData().getSaturation();
      method(EntityAIWorkCook.class, "serveFoodToCitizen").invoke(ai);
      s.test()
         .assertTrue(
            count(s.primary().cook().getInventory()) == before - 2
               && count(recipient.getInventoryCitizen()) == 2
               && recipient.getCitizenData().getSaturation() == saturation
               && queue.size() == 2,
            "An original native handout must actually debit and deliver the two-item crisis ration without granting saturation"
         );
      s.test().assertTrue(receipt(s) != null, "Only after the real native payment may the Restaurant retain its shortage context");
   }

   private static void stage(NativeDiningEpisodeGuardGameTest.Scene s, double food, int ready) throws Exception {
      for (NativeDiningEpisodeGuardGameTest.Kitchen kitchen : List.of(s.primary(), s.other())) {
         kitchen.cook().setPaused(false);
         kitchen.cook().setSaturation(35.0);
         kitchen.cook().setJustAte(false);
         kitchen.actor().setPos(kitchen.position());
      }

      for (int index = 0; index < s.diners().size(); index++) {
         NativeDiningEpisodeGuardGameTest.Person person = s.diners().get(index);
         person.actor().setPos(person.position());
         person.actor().setOnGround(true);
         person.data().setPaused(index == 3);
         person.data().setWorking(false);
         person.data().setJustAte(false);
         person.data().setSaturation(food);
         clear(person.data().getInventory());
         s.test()
            .assertTrue(
               !person.data().isAsleep()
                  && !person.data().getCitizenDiseaseHandler().isSick()
                  && person.data().getEntity().orElse(null) == person.actor()
                  && person.actor().isAlive(),
               "The declared probe must retain exact healthy awake native actors, diner " + index
                  + " alive=" + person.actor().isAlive() + " asleep=" + person.data().isAsleep()
                  + " sick=" + person.data().getCitizenDiseaseHandler().isSick()
            );
      }

      ready(s, ready);
   }

   private static void ready(NativeDiningEpisodeGuardGameTest.Scene s, int count) {
      clear(s.primary().cook().getInventory());
      clear(s.primary().rack().getInventory());
      stock(s, s.primary().cook().getInventory(), meal().copyWithCount(count));
   }

   private static void pause(NativeDiningEpisodeGuardGameTest.Scene s) {
      for (EntityCitizen actor : allActors(s)) {
         actor.getCitizenData().setPaused(true);
      }
   }

   private static void fullBag(NativeDiningEpisodeGuardGameTest.Person person) {
      for (int slot = 0; slot < person.data().getInventory().getSlots(); slot++) {
         person.data().getInventory().setStackInSlot(slot, new ItemStack(Items.COBBLESTONE, 64));
      }
   }

   private static List<EntityCitizen> allActors(NativeDiningEpisodeGuardGameTest.Scene s) {
      ArrayList<EntityCitizen> actors = new ArrayList<>();
      actors.add(s.primary().actor());
      actors.add(s.other().actor());
      s.diners().forEach(person -> actors.add(person.actor()));
      return actors;
   }

   private static void held(NativeDiningEpisodeGuardGameTest.Scene s, String reason) throws Exception {
      query(s, s.primary(), s.diners().getFirst(), meal(), 17, 17, -1, reason);
   }

   private static void query(
      NativeDiningEpisodeGuardGameTest.Scene s,
      NativeDiningEpisodeGuardGameTest.Kitchen kitchen,
      NativeDiningEpisodeGuardGameTest.Person diner,
      ItemStack food,
      int nativeCount,
      int expected,
      int expectedDirect,
      String reason
   ) throws Exception {
      NativeDiningEpisodeGuardGameTest.Custody before = snapshot(s);
      int handout = NativeDiningRations.portion(kitchen.building(), kitchen.actor(), diner.data(), food, nativeCount);
      int self = NativeDiningRations.selfPortion(kitchen.building(), diner.actor(), food, nativeCount);
      int direct = NativeDiningRations.directBudget(kitchen.building(), kitchen.actor(), diner.data(), food, 10);
      s.test()
         .assertTrue(
            handout == expected && self == expected && direct == expectedDirect, reason + ": handout=" + handout + ", self=" + self + ", direct=" + direct
         );
      s.test().assertTrue(before.equals(snapshot(s)), reason + " must preserve stock, requests, queues, actors, jobs, states and history");
   }

   private static NativeDiningEpisodeGuardGameTest.Custody snapshot(NativeDiningEpisodeGuardGameTest.Scene s) throws Exception {
      ArrayList<NativeDiningEpisodeGuardGameTest.PersonState> people = new ArrayList<>();

      for (EntityCitizen actor : allActors(s)) {
         ICitizenData person = actor.getCitizenData();
         people.add(
            new NativeDiningEpisodeGuardGameTest.PersonState(
               actor.getUUID(),
               System.identityHashCode(actor),
               person.getJob(),
               person.getHomeBuilding(),
               person.getWorkBuilding(),
               actor.position(),
               person.getSaturation(),
               person.isWorking(),
               person.justAte(),
               person.isPaused(),
               inventory(s, person.getInventory())
            )
         );
      }

      return new NativeDiningEpisodeGuardGameTest.Custody(
         ((CompoundTag)s.colony().getRequestManager().serializeNBT(s.level().registryAccess())).copy(),
         List.copyOf(people),
         inventory(s, s.primary().rack().getInventory()),
         inventory(s, s.other().rack().getInventory()),
         queue(s.primary()).stream().<UUID>map(Entity::getUUID).toList(),
         queue(s.other()).stream().<UUID>map(Entity::getUUID).toList(),
         ai(s.primary()),
         ai(s.other()),
         episodes()
      );
   }

   private static NativeDiningEpisodeGuardGameTest.Receipt receipt(NativeDiningEpisodeGuardGameTest.Scene s) throws Exception {
      NativeDiningEpisodeGuardGameTest.Receipt found = null;

      for (Object episode : episodes()) {
         WeakReference<?> restaurant = (WeakReference<?>)method(episode.getClass(), "restaurant").invoke(episode);
         if (restaurant.get() == s.primary().building()) {
            s.test().assertTrue(found == null, "Only one selected-food episode may belong to this exact Restaurant");
            found = new NativeDiningEpisodeGuardGameTest.Receipt(
               episode, (Long)method(episode.getClass(), "issued").invoke(episode), (Long)method(episode.getClass(), "ordinary").invoke(episode)
            );
         }
      }

      return found;
   }

   private static List<Object> episodes() throws Exception {
      Field field = NativeDiningRations.class.getDeclaredField("EPISODES");
      field.setAccessible(true);
      ArrayList<Object> result = new ArrayList<>();
      result.addAll((List)field.get(null));
      return List.copyOf(result);
   }

   private static EntityAIWorkCook ai(NativeDiningEpisodeGuardGameTest.Kitchen kitchen) {
      return (EntityAIWorkCook)kitchen.cook().getJob().getWorkerAI();
   }

   private static Deque<AbstractEntityCitizen> queue(NativeDiningEpisodeGuardGameTest.Kitchen kitchen) throws Exception {
      Field field = EntityAIWorkCook.class.getDeclaredField("citizenToServe");
      field.setAccessible(true);
      return (Deque<AbstractEntityCitizen>)field.get(ai(kitchen));
   }

   private static List<Tag> inventory(NativeDiningEpisodeGuardGameTest.Scene s, IItemHandler inventory) {
      ArrayList<Tag> result = new ArrayList<>();

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         result.add(inventory.getStackInSlot(slot).saveOptional(s.level().registryAccess()).copy());
      }

      return List.copyOf(result);
   }

   private static int count(IItemHandler inventory) {
      int count = 0;

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         if (inventory.getStackInSlot(slot).is(Items.BAKED_POTATO)) {
            count += inventory.getStackInSlot(slot).getCount();
         }
      }

      return count;
   }

   private static void remove(NativeDiningEpisodeGuardGameTest.Scene s, IItemHandler inventory, int count) {
      int left = count;

      for (int slot = 0; slot < inventory.getSlots() && left > 0; slot++) {
         if (inventory.getStackInSlot(slot).is(Items.BAKED_POTATO)) {
            left -= inventory.extractItem(slot, left, false).getCount();
         }
      }

      s.test().assertTrue(left == 0, "The explicit rejected-witness stage must debit actual existing stock");
   }

   private static ItemStack meal() {
      return new ItemStack(Items.BAKED_POTATO);
   }

   private static void clear(IItemHandlerModifiable inventory) {
      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         inventory.setStackInSlot(slot, ItemStack.EMPTY);
      }
   }

   private static void stock(NativeDiningEpisodeGuardGameTest.Scene s, IItemHandler inventory, ItemStack item) {
      s.test().assertTrue(ItemHandlerHelper.insertItemStacked(inventory, item, false).isEmpty(), "All declared guard stock must fit actual native storage");
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(
         ColonySettings.set(colony, ColonySettings.key(key), value, "Native dining episode guard", false) == null,
         "The declared guard setting must exist: " + key
      );
   }

   private static Method method(Class<?> type, String name, Class<?>... parameters) throws NoSuchMethodException {
      for (Class<?> current = type; current != null; current = current.getSuperclass()) {
         try {
            Method result = current.getDeclaredMethod(name, parameters);
            result.setAccessible(true);
            return result;
         } catch (NoSuchMethodException var5) {
         }
      }

      throw new NoSuchMethodException(type.getName() + "." + name);
   }

   private static RuntimeException failed(Throwable error) {
      Throwable cause = error instanceof InvocationTargetException wrapped && wrapped.getCause() != null ? wrapped.getCause() : error;
      LogUtils.getLogger().error("Native dining episode guard failed", cause);
      return cause instanceof RuntimeException runtime ? runtime : new IllegalStateException("Native dining episode guard failed: " + cause, cause);
   }

   @FunctionalInterface
   private interface Checked {
      void run() throws Exception;
   }

   private record Custody(
      CompoundTag requests,
      List<NativeDiningEpisodeGuardGameTest.PersonState> people,
      List<Tag> firstRack,
      List<Tag> secondRack,
      List<UUID> firstQueue,
      List<UUID> secondQueue,
      Object firstAi,
      Object secondAi,
      List<Object> episodes
   ) {
   }

   private record Kitchen(BuildingCook building, TileEntityRack rack, ICitizenData cook, EntityCitizen actor, Vec3 position) {
   }

   private record Person(ICitizenData data, EntityCitizen actor, IBuilding home, Vec3 position) {
   }

   private record PersonState(
      UUID uuid,
      int actorIdentity,
      Object job,
      Object home,
      Object work,
      Vec3 position,
      double food,
      boolean working,
      boolean justAte,
      boolean paused,
      List<Tag> inventory
   ) {
   }

   private record Receipt(Object identity, long issued, long ordinary) {
   }

   private record Scene(
      GameTestHelper test,
      ServerLevel level,
      Colony colony,
      FakePlayer owner,
      NativeDiningEpisodeGuardGameTest.Kitchen primary,
      NativeDiningEpisodeGuardGameTest.Kitchen other,
      List<NativeDiningEpisodeGuardGameTest.Person> diners,
      Runnable close
   ) {
   }
}
