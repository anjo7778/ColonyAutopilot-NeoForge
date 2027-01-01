package fixture;

import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

final class NativeFixtureReady {
   private NativeFixtureReady() {
   }

   static void run(final GameTestHelper test, final BlockPos center, final Runnable setup) {
      final ServerLevel level = test.getLevel();
      ArrayList<ChunkPos> tickets = new ArrayList<>();

      for (int x = center.getX() - 32 >> 4; x <= center.getX() + 32 >> 4; x++) {
         for (int z = center.getZ() - 32 >> 4; z <= center.getZ() + 32 >> 4; z++) {
            ChunkPos chunk = new ChunkPos(x, z);
            if (!level.getForcedChunks().contains(chunk.toLong())) {
               level.setChunkForced(x, z, true);
               tickets.add(chunk);
            }
         }
      }

      AtomicBoolean closed = new AtomicBoolean();

      class Await {
         int polls;

         void ready() {
            if (level.isPositionEntityTicking(center.offset(-16, 0, -16))
               && level.isPositionEntityTicking(center.offset(16, 0, -16))
               && level.isPositionEntityTicking(center.offset(-16, 0, 16))
               && level.isPositionEntityTicking(center.offset(16, 0, 16))) {
               setup.run();
            } else {
               test.assertTrue(this.polls++ < 4000, "Native fixture chunks did not become entity ticking before setup");
               test.runAfterDelay(1L, this::ready);
            }
         }
      }

      final Runnable release = () -> {
         if (closed.compareAndSet(false, true)) {
            tickets.forEach(chunkx -> level.setChunkForced(chunkx.x, chunkx.z, false));
         }
      };
      test.testInfo.addListener(new GameTestListener() {
         public void testStructureLoaded(GameTestInfo info) {
         }

         public void testPassed(GameTestInfo info, GameTestRunner runner) {
            release.run();
         }

         public void testFailed(GameTestInfo info, GameTestRunner runner) {
            release.run();
         }

         public void testAddedForRerun(GameTestInfo before, GameTestInfo after, GameTestRunner runner) {
            release.run();
         }
      });
      test.runAfterDelay(1L, new Await()::ready);
   }
}
