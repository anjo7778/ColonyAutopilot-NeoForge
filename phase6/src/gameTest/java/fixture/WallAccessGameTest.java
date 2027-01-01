// GPL-3.0. Paid native construction and movement on a flat Caledonia test site.
package fixture;

import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

@GameTestHolder("colonyautopilot_wall_access")
@PrefixGameTestTemplate(false)
public final class WallAccessGameTest
{
    @GameTest(template="colony",timeoutTicks=665000)
    public static void fundedNativeRingConnectsAndCitizenWalksAllFourGatesBothWays(final GameTestHelper test)
    {
        FirstWallGameTest.run(test,true,16,new Access(test));
    }

    /** One real citizen follows the native navigator; the fixture never moves it after initial spawn. */
    private static final class Access implements Predicate<FirstWallGameTest.FinishedWall>
    {
        private final GameTestHelper test;
        private CrossingGoal crossing;
        private boolean started;

        private Access(final GameTestHelper test) { this.test=test; }

        @Override public boolean test(final FirstWallGameTest.FinishedWall wall)
        {
            if(!started)
            {
                started=true;
                test.runAfterDelay(1,()->{
                    assertConnected(wall);
                    final var citizen=wall.colony().getCitizenManager().createAndRegisterCivilianData();
                    citizen.setSaturation(20);
                    final var spawn=wall.center().north(24);
                    wall.colony().getCitizenManager().spawnOrCreateCivilian(citizen,test.getLevel(),List.of(spawn),true);
                    final var actor=citizen.getEntity().orElseThrow();
                    crossing=new CrossingGoal(actor,wall.center());
                    actor.goalSelector.addGoal(-1,crossing);
                });
            }
            if(crossing==null) { return false; }
            if(crossing.failure!=null)
            {
                test.runAfterDelay(1,()->test.fail(crossing.failure));
                return false;
            }
            if(!crossing.finished()) { return false; }
            test.assertTrue(crossing.crossings==8,"Each of the four gates must be crossed in both directions");
            com.mojang.logging.LogUtils.getLogger().info("WALL_ACCESS PASS native sections=16 connected=true gate crossings={} walked distance={}",
                crossing.crossings,crossing.walked);
            return true;
        }

        private void assertConnected(final FirstWallGameTest.FinishedWall wall)
        {
            test.assertTrue(wall.sections().size()==16,"Expected all sixteen completed native work orders");
            test.assertTrue(wall.sections().stream().filter(s->s.path().contains("/gates/")).count()==4
                && wall.sections().stream().filter(s->s.path().contains("/corners/")).count()==4,
                "The ring must include all four gates and corners");
            final List<Set<BlockPos>> masonry=new ArrayList<>();
            for(final var section:wall.sections())
            {
                final Set<BlockPos> occupied=new HashSet<>();
                for(final var pos:BlockPos.betweenClosed(section.start(),section.end()))
                {
                    // Exclude the supplied flat ground and foundation. Connections
                    // must consist of the actual built wall above walking height.
                    if(pos.getY()<=wall.center().getY()) { continue; }
                    if(!test.getLevel().getBlockState(pos).getCollisionShape(test.getLevel(),pos).isEmpty())
                    {
                        occupied.add(pos.immutable());
                    }
                }
                test.assertTrue(!occupied.isEmpty(),"No physical above-ground wall at "+section.start());
                masonry.add(occupied);
            }
            final List<Set<Integer>> links=new ArrayList<>();
            for(int i=0;i<masonry.size();i++) { links.add(new HashSet<>()); }
            for(int first=0;first<masonry.size();first++)
            {
                for(int second=first+1;second<masonry.size();second++)
                {
                    if(touch(masonry.get(first),masonry.get(second)))
                    {
                        links.get(first).add(second);
                        links.get(second).add(first);
                    }
                }
                test.assertTrue(links.get(first).size()>=2,
                    "A native wall section has an open seam: "+wall.sections().get(first)+" links="+links.get(first));
            }
            final Set<Integer> connected=new HashSet<>();
            final ArrayDeque<Integer> pending=new ArrayDeque<>();
            pending.add(0);
            while(!pending.isEmpty())
            {
                final int next=pending.removeFirst();
                if(connected.add(next)) { pending.addAll(links.get(next)); }
            }
            test.assertTrue(connected.size()==16,"Built wall masonry contains disconnected groups");
            com.mojang.logging.LogUtils.getLogger().info("WALL_ACCESS topology sections={} edges={} physically connected={}",
                masonry.size(),links.stream().mapToInt(Set::size).sum()/2,connected.size());
        }

        private static boolean touch(final Set<BlockPos> first,final Set<BlockPos> second)
        {
            for(final var pos:first)
            {
                if(second.contains(pos)) { return true; }
                for(final var side:Direction.values())
                {
                    if(second.contains(pos.relative(side))) { return true; }
                }
            }
            return false;
        }
    }

    private record Leg(Direction side, int radius, boolean crosses) {}

    private static final class CrossingGoal extends Goal
    {
        private final AbstractEntityCitizen actor;
        private final BlockPos center;
        private final List<Leg> legs=new ArrayList<>();
        private Vec3 previous;
        private int index;
        private int ticks;
        private int crossings;
        private boolean passedGate;
        private double walked;
        private String failure;

        private CrossingGoal(final AbstractEntityCitizen actor,final BlockPos center)
        {
            this.actor=actor;
            this.center=center;
            previous=actor.position();
            for(final var side:List.of(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST))
            {
                if(side!=Direction.NORTH) { legs.add(new Leg(side,24,false)); }
                legs.add(new Leg(side,40,true));
                legs.add(new Leg(side,24,true));
            }
            setFlags(EnumSet.of(Flag.MOVE,Flag.JUMP));
        }

        @Override public boolean canUse() { return !finished() && failure==null; }
        @Override public boolean canContinueToUse() { return canUse(); }
        @Override public boolean isInterruptable() { return false; }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        private boolean finished() { return index==legs.size(); }

        @Override public void tick()
        {
            if(finished() || failure!=null) { return; }
            final Vec3 current=actor.position();
            final double moved=current.distanceTo(previous);
            if(moved>1.5)
            {
                failure="Citizen displaced "+moved+" blocks in one tick; access must be walked without teleportation";
                return;
            }
            walked+=moved;
            previous=current;
            if(++ticks>12000)
            {
                failure="Native citizen could not finish gate leg "+index+" at "+actor.blockPosition()
                    +" navigator="+actor.getNavigation().getTargetPos();
                return;
            }
            final var leg=legs.get(index);
            final double x=current.x-center.getX()-.5;
            final double z=current.z-center.getZ()-.5;
            final double radial=x*leg.side().getStepX()+z*leg.side().getStepZ();
            final double lateral=Math.abs(x*leg.side().getStepZ()-z*leg.side().getStepX());
            if(leg.crosses() && Math.abs(radial-32)<2 && lateral<3) { passedGate=true; }
            final var destination=center.relative(leg.side(),leg.radius());
            if(current.distanceTo(Vec3.atBottomCenterOf(destination))<1.2)
            {
                if(leg.crosses() && !passedGate)
                {
                    failure="Native navigation reached the other side without passing through the expected "+leg.side()+" gate";
                    return;
                }
                if(leg.crosses()) { crossings++; }
                com.mojang.logging.LogUtils.getLogger().info("WALL_ACCESS walked leg={} gate={} radius={} crossings={} position={}",
                    index,leg.side(),leg.radius(),crossings,current);
                index++;
                passedGate=false;
                actor.getNavigation().stop();
                return;
            }
            if(actor.getNavigation().isDone() || ticks%40==1)
            {
                actor.getNavigation().moveTo(destination.getX()+.5,destination.getY(),destination.getZ()+.5,1);
            }
        }
    }
}
