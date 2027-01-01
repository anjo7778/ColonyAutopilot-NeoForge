// GPL-3.0. Test-only attribution of the native local seating animation.
package fixture;

import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.other.SittingEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.WeakHashMap;

/** Records a real native sitDown call without changing it or moving a citizen. */
public final class NativeSeatingObservation
{
    private record Mount(BlockPos block, Vec3 source, SittingEntity seat, Vec3 seatPosition,
                         Vec3 passengerPosition, long tick) {}
    private static final Map<AbstractEntityCitizen, Mount> mounts = new WeakHashMap<>();

    private NativeSeatingObservation() {}

    private record Exit(Vec3 before, Vec3 expected, Vec3 destination, long tick) {}
    private static final Map<AbstractEntityCitizen, Exit> exits = new WeakHashMap<>();

    // Observe the exact native landing site. MineColonies can choose an adjacent
    // free block when the space immediately above the seat is occupied.
    public static void landing(AbstractEntityCitizen actor, SittingEntity seat, Vec3 position) {
        exits.remove(actor);
        if (position != null && actor.level() == seat.level() && actor.position().distanceToSqr(seat.position()) <= 9.0
              && position.distanceToSqr(seat.position()) <= 9.0 && actor.position().distanceToSqr(position) <= 9.0) {
            exits.put(actor, new Exit(actor.position(), position, null, actor.level().getGameTime()));
        }
    }

    /** Only accept a real local chair exit through vanilla dismountVehicle during Overhaul leisure cancellation. */
    public static void leisureExit(AbstractEntityCitizen actor, Vec3 destination) {
        var exit = exits.remove(actor);
        if (exit != null && exit.tick() == actor.level().getGameTime() && exit.destination() == null
              && exit.before().distanceToSqr(actor.position()) < 1e-8 && exit.expected().distanceToSqr(destination) < 1e-8) {
            exits.put(actor, new Exit(exit.before(), exit.expected(), destination, exit.tick()));
        }
    }

    static boolean consumeExit(AbstractEntityCitizen actor, Vec3 previous, Vec3 velocity, long now) {
        var exit = exits.remove(actor);
        return exit != null && exit.destination() != null && now >= exit.tick() && now <= exit.tick() + 1
              && actor.getVehicle() == null && actor.position().distanceToSqr(exit.destination()) < 1e-8
              && FoundingMovementAudit.ordinaryStep(exit.before().subtract(previous), velocity.y);
    }

    public static void mounted(final BlockPos block, final Mob mob, final Vec3 source, final Entity priorVehicle)
    {
        if (priorVehicle == null && mob instanceof AbstractEntityCitizen citizen
            && citizen.getVehicle() instanceof SittingEntity seat && seat.hasPassenger(citizen))
        {
            mounts.put(citizen, new Mount(block.immutable(), source, seat, seat.position(),
                seat.getPassengerRidingPosition(citizen), citizen.level().getGameTime()));
        }
    }

    /**
     * Consume only the exact passenger placement following a locally reached native
     * sitDown call. The approach to that call still has the ordinary movement limit.
     * A direct setPos, remote seat, moved seat or reused receipt cannot qualify.
     */
    static boolean consumeMount(final AbstractEntityCitizen citizen, final Vec3 previous,
        final Vec3 previousVelocity, final long now)
    {
        final Mount mount = mounts.get(citizen);
        if (mount == null) { return false; }
        if (now < mount.tick() || now > mount.tick() + 2)
        {
            mounts.remove(citizen);
            return false;
        }
        if (citizen.getVehicle() != mount.seat() || !mount.seat().hasPassenger(citizen)
            || mount.seat().position().distanceToSqr(mount.seatPosition()) > 1.0e-8
            || citizen.position().distanceToSqr(mount.passengerPosition()) > 1.0e-8)
        {
            return false;
        }
        mounts.remove(citizen);
        // Native eating uses reach 2; native leisure seating uses reach 3,
        // both measured between block positions by EntityNavigationUtils.
        return BlockPos.containing(mount.source()).distSqr(mount.block()) <= 9.0
            && FoundingMovementAudit.ordinaryStep(mount.source().subtract(previous), previousVelocity.y);
    }
}
