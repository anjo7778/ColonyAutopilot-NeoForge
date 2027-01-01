package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.datalistener.DiseasesListener;
import com.minecolonies.core.datalistener.model.Disease;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_illness_watch")
@PrefixGameTestTemplate(false)
public final class NativeIllnessJobWatchGameTest {
   @GameTest(template = "colony", batch = "illness_watch_retains_job", timeoutTicks = 6000)
   public static void nativeSicknessPreservesTheMinersJobRemedyRequestAndRealInventory(GameTestHelper test) {
      open(
         test,
         0,
         scene -> {
            sick(scene);
            scene.miner().getInventory().setStackInSlot(0, new ItemStack(Items.CARROT));
            IToken<?> request = scene.mine().createRequest(new StackList(List.of(new ItemStack(Items.POTATO)), "Declared native patient remedy", 1), false);
            IJob<?> job = scene.miner().getJob();
            CompoundTag requests = ((CompoundTag)scene.colony().getRequestManager().serializeNBT(test.getLevel().registryAccess())).copy();
            List<Tag> inventory = inventory(scene);
            Vec3 origin = ((AbstractEntityCitizen)scene.miner().getEntity().orElseThrow()).position();

            for (int day : List.of(0, 3, 6, 9, 12)) {
               tend(scene, day);
               test.assertTrue(
                  scene.miner().getJob() == job
                     && scene.miner().getWorkBuilding() == scene.mine()
                     && scene.mine().getAllAssignedCitizen().contains(scene.miner()),
                  "The watchdog dismissed a native patient or changed their actual job on declared day " + day
               );
               test.assertTrue(
                  scene.miner().getCitizenDiseaseHandler().isSick()
                     && scene.colony().getRequestManager().getRequestForToken(request) != null
                     && requests.equals(scene.colony().getRequestManager().serializeNBT(test.getLevel().registryAccess()))
                     && inventory.equals(inventory(scene))
                     && ((AbstractEntityCitizen)scene.miner().getEntity().orElseThrow()).position().equals(origin),
                  "Illness deferral must preserve native disease, the exact remedy request, real stock and location"
               );
            }

            LogUtils.getLogger()
               .info("[ILLNESS WATCH] PASS native Miner remains assigned through declared days 0/3/6/9/12; remedy request, inventory and location unchanged");
         }
      );
   }

   @GameTest(template = "colony", batch = "illness_watch_recovery", timeoutTicks = 6000)
   public static void recoveryRestartsTheHealthyWatchAndStillDetectsARealUnproductiveJob(GameTestHelper test) {
      open(
         test,
         1,
         scene -> {
            IJob<?> originalJob = scene.miner().getJob();
            tend(scene, 0);
            tend(scene, 3);
            test.assertTrue(scene.miner().getJob() == originalJob, "The first healthy strike must retain the worker");
            sick(scene);
            tend(scene, 4);
            tend(scene, 8);
            test.assertTrue(
               scene.miner().getJob() == originalJob && scene.miner().getWorkBuilding() == scene.mine(),
               "A prior healthy strike must not dismiss a worker while their real disease prevents work"
            );
            scene.miner().getCitizenDiseaseHandler().cure();
            test.assertTrue(!scene.miner().getCitizenDiseaseHandler().isSick(), "This focused recovery phase must use the actual cleared native disease state");
            tend(scene, 10);
            test.assertTrue(scene.miner().getJob() == originalJob, "Two healthy days after the final illness observation cannot trigger a dismissal");
            tend(scene, 11);
            test.assertTrue(scene.miner().getJob() == originalJob, "The first complete healthy stall interval must receive only the normal first strike");
            tend(scene, 14);
            test.assertTrue(
               scene.miner().getWorkBuilding() == null && scene.miner().getJob() == null && !scene.mine().getAllAssignedCitizen().contains(scene.miner()),
               "A genuinely unproductive healthy job must still reach the existing second-strike reassignment"
            );
            LogUtils.getLogger()
               .info("[ILLNESS WATCH] PASS prior strike cleared by native sickness; full healthy grace followed by unchanged second-strike reassignment");
         }
      );
   }

   private static void open(GameTestHelper test, int mode, NativeIllnessJobWatchGameTest.Check check) {
      if (StructurePacks.getStructurePack("Caledonia") == null) {
         test.runAfterDelay(5L, () -> open(test, mode, check));
      } else {
         BlockPos center = test.absolutePos(new BlockPos(400000 + mode * 256, 80, 400000));
         NativeFixtureReady.run(test, center, () -> begin(test, mode, center, check));
      }
   }

   private static void begin(GameTestHelper test, int mode, BlockPos center, NativeIllnessJobWatchGameTest.Check check) {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "IllnessWatch" + mode));
      owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Native illness watch", "Caledonia");
      test.assertTrue(colony != null, "The disposable colony must register");

      try {
         NativeCoordinatedSiteGameTests.prepareGround(test, colony, center);

         for (String key : List.of(
            "growth.expansion",
            "autoupgrade.enabled",
            "providence.enabled",
            "research.autoResearch",
            "workforce.enabled",
            "planning.hutProcurement",
            "housing.enabled"
         )) {
            test.assertTrue(
               ColonySettings.set(colony, ColonySettings.key(key), "false", "Focused illness watch", false) == null,
               "Could not isolate the declared scheduler fixture: " + key
            );
         }

         NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 1);
         IBuilding mine = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutMiner, center.east(8), "fundamentals/miner", 1);
         WorkerBuildingModule crew = (WorkerBuildingModule)mine.getModule(WorkerBuildingModule.class);
         NativeStrategicGovernorGameTests.staff(test, colony, mine, crew, mine.getID().south());
         ICitizenData miner = crew.getFirstCitizen();
         ((AbstractEntityCitizen)miner.getEntity().orElseThrow()).setNoAi(true);
         miner.setSaturation(35.0);
         test.assertTrue(mine.getModule(BuildingStatisticsModule.class) != null, "The actual Miner must have its native production statistics module");
         Class<?> type = Class.forName("com.backwards.colonyautopilot.JobWatch");
         Constructor<?> constructor = type.getDeclaredConstructor();
         constructor.setAccessible(true);
         Method tend = type.getDeclaredMethod("tend", IColony.class, IBuilding.class);
         tend.setAccessible(true);
         Field day = Colony.class.getDeclaredField("day");
         day.setAccessible(true);
         check.run(new NativeIllnessJobWatchGameTest.Scene(test, colony, mine, miner, constructor.newInstance(), tend, day));
         test.succeed();
      } catch (Exception error) {
         Throwable cause = error instanceof InvocationTargetException invoked && invoked.getCause() != null ? invoked.getCause() : error;
         LogUtils.getLogger().error("Native illness watchdog regression failed", cause);
         if (cause instanceof RuntimeException runtime) {
            throw runtime;
         }

         throw new IllegalStateException("Native illness watchdog regression failed: " + cause, cause);
      } finally {
         IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
      }
   }

   private static void tend(NativeIllnessJobWatchGameTest.Scene scene, int day) throws Exception {
      scene.day().setInt(scene.colony(), day);
      scene.tend().invoke(scene.watch(), scene.colony(), scene.mine());
   }

   private static void sick(NativeIllnessJobWatchGameTest.Scene scene) {
      Disease disease = DiseasesListener.getDisease(ResourceLocation.parse("minecolonies:influenza"));
      scene.test().assertTrue(disease != null, "Pinned native Influenza must be present");
      CompoundTag tag = new CompoundTag();
      CompoundTag state = new CompoundTag();
      state.putString("disease_id", disease.id().toString());
      tag.put("disease", state);
      scene.miner().getCitizenDiseaseHandler().read(tag);
      scene.test().assertTrue(scene.miner().getCitizenDiseaseHandler().isSick(), "The actual native illness must be active");
   }

   private static List<Tag> inventory(NativeIllnessJobWatchGameTest.Scene scene) {
      ArrayList<Tag> result = new ArrayList<>();

      for (int slot = 0; slot < scene.miner().getInventory().getSlots(); slot++) {
         result.add(scene.miner().getInventory().getStackInSlot(slot).saveOptional(scene.test().getLevel().registryAccess()));
      }

      return result;
   }

   @FunctionalInterface
   private interface Check {
      void run(NativeIllnessJobWatchGameTest.Scene var1) throws Exception;
   }

   private record Scene(GameTestHelper test, Colony colony, IBuilding mine, ICitizenData miner, Object watch, Method tend, Field day) {
   }
}
