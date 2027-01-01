package fixture;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.modules.AbstractAssignedCitizenModule;
import com.minecolonies.core.colony.buildings.modules.BedHandlingModule;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;

public final class NativeBedObservation {
   private static final Map<AbstractEntityCitizen, NativeBedObservation.Wake> wakes = new WeakHashMap<>();
   private static final Map<AbstractEntityCitizen, NativeBedObservation.Entry> entries = new WeakHashMap<>();
   private static final Map<AbstractEntityCitizen, NativeBedObservation.Episode> episodes = new WeakHashMap<>();

   private NativeBedObservation() {
   }

   public static void entered(AbstractEntityCitizen citizen, BlockPos bed, Vec3 source, boolean nativeEntry) {
      episodes.remove(citizen);
      entries.remove(citizen);
      ICitizenData person = citizen.getCitizenData();
      IBuilding home = person == null ? null : person.getHomeBuilding();
      if (nativeEntry
         && person != null
         && person.isAsleep()
         && home != null
         && bed.equals(person.getBedPos())
         && assignedHomeBed(citizen, home, bed)
         && !(BlockPos.containing(source).distSqr(bed) > 2.0)
         && home.isInBuilding(BlockPos.containing(source))
         && home.isInBuilding(citizen.blockPosition())) {
         Axis facing = ((Direction)citizen.level().getBlockState(bed).getValue(BedBlock.FACING)).getAxis();
         Vec3 expected = new Vec3(
            bed.getX() + (person.isChild() && facing == Axis.X ? 0.0 : 0.5),
            bed.getY() + 0.6875,
            bed.getZ() + (person.isChild() && facing == Axis.Z ? 0.0 : 0.5)
         );
         if (!(citizen.position().distanceToSqr(expected) > 1.0E-8)
            && !citizen.getSleepingPos().isEmpty()
            && ((BlockPos)citizen.getSleepingPos().get()).equals(bed)) {
            long now = citizen.level().getGameTime();
            entries.put(citizen, new NativeBedObservation.Entry(bed.immutable(), home, source, citizen.position(), now));
            episodes.put(
               citizen,
               new NativeBedObservation.Episode(bed.immutable(), home, source, citizen.position(), now, citizen.position(), citizen.getDeltaMovement(), now, 0)
            );
            LogUtils.getLogger()
               .info(
                  "NATIVE_BED_AI_ENTRY citizen={} entity={} tick={} bed={} source={} destination={} home={}",
                  new Object[]{person.getId(), citizen.getId(), now, bed, source, citizen.position(), home.getID()}
               );
         }
      }
   }

   private static boolean assignedHomeBed(AbstractEntityCitizen citizen, IBuilding home, BlockPos bed) {
      if (registeredHomeBed(citizen, home, bed) && citizen.level().getBlockState(bed).getValue(BedBlock.PART) == BedPart.HEAD) {
         AbstractAssignedCitizenModule residents = (AbstractAssignedCitizenModule)home.getFirstModuleOccurance(AbstractAssignedCitizenModule.class);
         if (residents == null) {
            return false;
         }

         int index = residents.getAssignedCitizen().indexOf(citizen.getCitizenData());
         List<BlockPos> beds = ((BedHandlingModule)home.getModule(BuildingModules.BED)).getRegisteredBlocks();
         return index >= 0 && index < beds.size() && bed.equals(beds.get(index));
      } else {
         return false;
      }
   }

   private static boolean registeredHomeBed(AbstractEntityCitizen citizen, IBuilding home, BlockPos bed) {
      return citizen.getCitizenData() != null
         && citizen.getCitizenData().getHomeBuilding() == home
         && !bed.equals(BlockPos.ZERO)
         && citizen.level().isLoaded(bed)
         && citizen.level().getBlockState(bed).is(BlockTags.BEDS)
         && ((BedHandlingModule)home.getModule(BuildingModules.BED)).getRegisteredBlocks().contains(bed);
   }

   private static void observeEpisode(AbstractEntityCitizen citizen, Vec3 previous, Vec3 velocity, long now) {
      NativeBedObservation.Episode episode = episodes.get(citizen);
      if (episode != null) {
         ICitizenData person = citizen.getCitizenData();
         boolean linked = episode.observations() == 0
            ? now >= episode.entryTick()
               && now <= episode.entryTick() + 1L
               && FoundingMovementAudit.ordinaryStep(episode.entrySource().subtract(previous), velocity.y)
               && FoundingMovementAudit.ordinaryStep(citizen.position().subtract(episode.entryDestination()), velocity.y)
            : now == episode.tick() + 1L && previous.distanceToSqr(episode.position()) <= 1.0E-8;
         boolean valid = linked
            && person != null
            && person.isAsleep()
            && episode.bed().equals(person.getBedPos())
            && registeredHomeBed(citizen, episode.home(), episode.bed())
            && episode.home().isInBuilding(citizen.blockPosition())
            && (episode.observations() == 0 || FoundingMovementAudit.ordinaryStep(citizen.position().subtract(previous), velocity.y));
         if (valid) {
            episodes.put(citizen, episode.observed(citizen, now));
         } else {
            episodes.remove(citizen);
            LogUtils.getLogger()
               .info(
                  "NATIVE_BED_EPISODE_BROKEN citizen={} entity={} tick={} entryTick={} previousTick={} samples={} bed={} previous={} current={} asleep={} linked={}",
                  new Object[]{
                     person == null ? -1 : person.getId(),
                     citizen.getId(),
                     now,
                     episode.entryTick(),
                     episode.tick(),
                     episode.observations(),
                     episode.bed(),
                     previous,
                     citizen.position(),
                     person != null && person.isAsleep(),
                     linked
                  }
               );
         }
      }
   }

   static boolean consumeEntry(AbstractEntityCitizen citizen, Vec3 previous, Vec3 velocity, long now) {
      NativeBedObservation.Entry entry = entries.remove(citizen);
      ICitizenData person = citizen.getCitizenData();
      boolean accepted = entry != null
         && now >= entry.tick()
         && now <= entry.tick() + 1L
         && person != null
         && person.isAsleep()
         && entry.bed().equals(person.getBedPos())
         && assignedHomeBed(citizen, entry.home(), entry.bed())
         && citizen.getSleepingPos().filter(entry.bed()::equals).isPresent()
         && entry.home().isInBuilding(citizen.blockPosition())
         && FoundingMovementAudit.ordinaryStep(entry.source().subtract(previous), velocity.y)
         && FoundingMovementAudit.ordinaryStep(citizen.position().subtract(entry.destination()), velocity.y);
      if (entry != null && !accepted) {
         episodes.remove(citizen);
         LogUtils.getLogger()
            .warn(
               "NATIVE_BED_ENTRY_CHAIN_REJECTED citizen={} entity={} observationTick={} eventTick={} previous={} source={} destination={} current={}",
               new Object[]{
                  person == null ? -1 : person.getId(), citizen.getId(), now, entry.tick(), previous, entry.source(), entry.destination(), citizen.position()
               }
            );
      }

      return accepted;
   }

   private static boolean continuousDeparture(AbstractEntityCitizen citizen, BlockPos bed, Vec3 source, NativeBedObservation.Episode episode, long now) {
      return episode != null
         && episode.observations() > 0
         && episode.bed().equals(bed)
         && now >= episode.tick()
         && now <= episode.tick() + 1L
         && registeredHomeBed(citizen, episode.home(), bed)
         && episode.home().isInBuilding(BlockPos.containing(source))
         && episode.home().isInBuilding(citizen.blockPosition())
         && FoundingMovementAudit.ordinaryStep(source.subtract(episode.position()), episode.velocity().y);
   }

   public static void woke(AbstractEntityCitizen citizen, BlockPos actualBed, Vec3 source, boolean wasSleepingInBed) {
      long now = citizen.level().getGameTime();
      NativeBedObservation.Episode episode = episodes.remove(citizen);
      boolean continuous = continuousDeparture(citizen, actualBed, source, episode, now);
      if (wasSleepingInBed
         && citizen.getCitizenData() != null
         && !citizen.getCitizenData().isAsleep()
         && (!(BlockPos.containing(source).distSqr(actualBed) > 2.0) || continuous)
         && !(citizen.blockPosition().distSqr(actualBed) > 16.0)) {
         if (continuous && BlockPos.containing(source).distSqr(actualBed) > 2.0) {
            LogUtils.getLogger()
               .info(
                  "NATIVE_BED_WAKE_EPISODE citizen={} entity={} tick={} entryTick={} samples={} bed={} source={} destination={} home={}",
                  new Object[]{
                     citizen.getCitizenData().getId(),
                     citizen.getId(),
                     now,
                     episode.entryTick(),
                     episode.observations(),
                     actualBed,
                     source,
                     citizen.position(),
                     episode.home().getID()
                  }
               );
         }

         wakes.put(citizen, new NativeBedObservation.Wake(source, citizen.position(), now));
      } else {
         LogUtils.getLogger()
            .warn(
               "NATIVE_BED_WAKE_REJECTED citizen={} entity={} tick={} bed={} source={} destination={} validSleepingBedBefore={} hasDataAfter={} asleepAfter={} sourceBedSquared={} destinationBedSquared={} episodeEntry={} episodeSamples={} episodeLastTick={} episodeLastPosition={} continuousDeparture={}",
               new Object[]{
                  citizen.getCitizenData() == null ? -1 : citizen.getCitizenData().getId(),
                  citizen.getId(),
                  now,
                  actualBed,
                  source,
                  citizen.position(),
                  wasSleepingInBed,
                  citizen.getCitizenData() != null,
                  citizen.getCitizenData() != null && citizen.getCitizenData().isAsleep(),
                  BlockPos.containing(source).distSqr(actualBed),
                  citizen.blockPosition().distSqr(actualBed),
                  episode == null ? -1L : episode.entryTick(),
                  episode == null ? 0 : episode.observations(),
                  episode == null ? -1L : episode.tick(),
                  episode == null ? null : episode.position(),
                  continuous
               }
            );
      }
   }

   static boolean consumeWake(AbstractEntityCitizen citizen, Vec3 previous, Vec3 velocity, long now) {
      NativeBedObservation.Wake wake = wakes.remove(citizen);
      boolean accepted = wake != null
         && now >= wake.tick()
         && now <= wake.tick() + 1L
         && FoundingMovementAudit.ordinaryStep(wake.source().subtract(previous), velocity.y)
         && FoundingMovementAudit.ordinaryStep(citizen.position().subtract(wake.destination()), velocity.y);
      if (wake != null && !accepted) {
         LogUtils.getLogger()
            .warn(
               "NATIVE_BED_WAKE_CHAIN_REJECTED citizen={} entity={} observationTick={} eventTick={} previous={} velocity={} source={} destination={} current={}",
               new Object[]{
                  citizen.getCitizenData() == null ? -1 : citizen.getCitizenData().getId(),
                  citizen.getId(),
                  now,
                  wake.tick(),
                  previous,
                  velocity,
                  wake.source(),
                  wake.destination(),
                  citizen.position()
               }
            );
      }

      observeEpisode(citizen, previous, velocity, now);
      return accepted;
   }

   private record Entry(BlockPos bed, IBuilding home, Vec3 source, Vec3 destination, long tick) {
   }

   private record Episode(
      BlockPos bed, IBuilding home, Vec3 entrySource, Vec3 entryDestination, long entryTick, Vec3 position, Vec3 velocity, long tick, int observations
   ) {
      NativeBedObservation.Episode observed(AbstractEntityCitizen citizen, long now) {
         return new NativeBedObservation.Episode(
            this.bed,
            this.home,
            this.entrySource,
            this.entryDestination,
            this.entryTick,
            citizen.position(),
            citizen.getDeltaMovement(),
            now,
            this.observations + 1
         );
      }
   }

   private record Wake(Vec3 source, Vec3 destination, long tick) {
   }
}
