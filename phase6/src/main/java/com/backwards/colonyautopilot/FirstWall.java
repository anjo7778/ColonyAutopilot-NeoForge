package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import java.util.ArrayList;
import java.util.List;

/** Caledonia straight pieces and plugs are authored along local X. Each side reserves a gate in its centre. */
final class FirstWall {
    record Piece(String path, int x, int z, int turns, int width, int depth) {}
    private FirstWall() {}

    static List<Piece> route(BlockPos hall, int distance) {
        if (distance < 16 || distance > 512) { return List.of(); }
        var result = new ArrayList<Piece>();
        int straight = distance - 13;
        int[] lengths = new int[straight+1];
        int[] jobs = new int[straight+1];
        for (int span=1; span<=straight; span++) {
            jobs[span]=Integer.MAX_VALUE;
            for (int width : new int[]{19,13,5,1}) {
                if (span>=width && jobs[span-width]+1<jobs[span]) {
                    jobs[span]=jobs[span-width]+1;
                    lengths[span]=width;
                }
            }
        }
        for (int side=0; side<4; side++) {
            add(result,hall,"gates/single1",0,-distance,side,19,7);
            add(result,hall,"corners/corner_a",-distance,-distance,side,6,6);
            for (int sign : new int[]{-1,1}) {
                int offset=10;
                for (int remaining=straight; remaining>0; remaining-=lengths[remaining]) {
                    int width=lengths[remaining];
                    String name=width==19?"long":width==13?"medium":width==5?"short":"plug_b";
                    add(result,hall,"walls/"+name,sign*(offset+width/2),-distance,side,width,7);
                    offset+=width;
                }
            }
        }
        return List.copyOf(result);
    }

    private static void add(List<Piece> pieces,BlockPos hall,String name,int x,int z,int turns,int width,int depth) {
        for (int i=0;i<turns;i++) { int old=x; x=-z; z=old; }
        // The placement anchor uses floor(size/2). Mirror even-width corners
        // toward the hall so both ends meet the last block of each straight.
        int centerX=hall.getX()+x+(width%2==0 && x<0?1:0);
        int centerZ=hall.getZ()+z+(depth%2==0 && z<0?1:0);
        pieces.add(new Piece("walls/"+name+".blueprint",centerX,centerZ,turns,width,depth));
    }
}
