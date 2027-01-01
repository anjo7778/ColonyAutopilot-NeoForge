package com.backwards.colonyautopilot;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

class WallSurveyTest
{
    @Test void firstRingUsesExactTownHallPositionAndOmitsUnloadedLand()
    {
        var lines=new ArrayList<ColonyDashboard.Marker>();
        var hall=new net.minecraft.core.BlockPos(-7,81,23);
        WallSurvey.appendRing(lines,hall,37,(x,z)->x==0?WallSurvey.Claim.UNKNOWN:WallSurvey.Claim.OWN);
        assertFalse(lines.isEmpty());
        for(var line:lines){
            assertEquals(37,Math.max(Math.abs(line.position().getX()+7),Math.abs(line.position().getZ()-23)));
            assertEquals(37,Math.max(Math.abs(line.end().getX()+7),Math.abs(line.end().getZ()-23)));
            assertTrue(line.end().getX()<0 || line.position().getX()>=16);
        }
    }

    @Test void eachSideUsesRegisteredSectionsForTheSelectedDistance()
    {
        for(int distance:new int[]{16,31,32,48,127,512}){
            var route=FirstWall.route(net.minecraft.core.BlockPos.ZERO,distance);
            assertEquals(4,route.stream().filter(p->p.path().contains("/gates/")).count());
            assertEquals(4,route.stream().filter(p->p.path().contains("/corners/")).count());
            for(int i=0;i<4;i++){
                int side=i;
                assertEquals(2*distance-7,route.stream().filter(p->p.turns()==side && !p.path().contains("/corners/"))
                    .mapToInt(FirstWall.Piece::width).sum());
            }
        }
    }
    @Test void adjacentClaimedChunksShareOneOutsideEdgeAndHaveNoInternalWall()
    {
        var lines = new ArrayList<ColonyDashboard.Marker>();
        WallSurvey.append(lines, new ChunkPos(-1, 0), 70, 3,
          (x,z) -> (x == -1 || x == 0) && z == 0 ? WallSurvey.Claim.OWN : WallSurvey.Claim.OUTSIDE);
        assertEquals(4, lines.size());
        assertTrue(lines.stream().anyMatch(m -> m.position().getX() == -16 && m.end().getX() == 15
          && m.position().getZ() == 3 && m.end().getZ() == 3));
    }

    @Test void gateStraightAndCornerFootprintsCoverEveryBlockOfTheFirstPerimeter()
    {
        for(int radius:new int[]{16,32,39,48,128,512}){
            var footprints=new java.util.HashSet<Long>();
            for(var piece:FirstWall.route(net.minecraft.core.BlockPos.ZERO,radius)){
                int width=piece.turns()%2==0?piece.width():piece.depth();
                int depth=piece.turns()%2==0?piece.depth():piece.width();
                for(int dx=0;dx<width;dx++){
                    for(int dz=0;dz<depth;dz++){
                        footprints.add(ChunkPos.asLong(piece.x()-width/2+dx,piece.z()-depth/2+dz));
                    }
                }
            }
            for(int coordinate=-radius;coordinate<=radius;coordinate++){
                assertTrue(footprints.contains(ChunkPos.asLong(coordinate,-radius)));
                assertTrue(footprints.contains(ChunkPos.asLong(coordinate,radius)));
                assertTrue(footprints.contains(ChunkPos.asLong(-radius,coordinate)));
                assertTrue(footprints.contains(ChunkPos.asLong(radius,coordinate)));
            }
        }
    }

    @Test void unloadedNeighborsNeverCreateAnEdge()
    {
        var lines = new ArrayList<ColonyDashboard.Marker>();
        WallSurvey.append(lines, new ChunkPos(0, 0), 70, 6,
          (x,z) -> x == 0 && z == 0 ? WallSurvey.Claim.OWN : WallSurvey.Claim.UNKNOWN);
        assertTrue(lines.isEmpty());
    }
}
