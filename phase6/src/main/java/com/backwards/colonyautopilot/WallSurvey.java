// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.List;

/** Maps confirmed claim edges. An unloaded neighbor cannot establish a border. */
final class WallSurvey
{
    private static final int RADIUS = 8;
    private static final int MAX_LINES = 24;
    enum Claim { OWN, OUTSIDE, UNKNOWN }
    interface Claims { Claim at(int x, int z); }

    private WallSurvey() {}

    static void addPreview(List<ColonyDashboard.Marker> layers, IColony colony, ServerLevel level)
    {
        String preset = AutopilotConfig.get(colony, AutopilotConfig.WALL_LAYOUT);
        if ("open_settlement".equals(preset)) { return; }
        var hall = colony.getServerBuildingManager().getTownHall();
        BlockPos center = hall == null ? colony.getCenter() : hall.getID();
        ChunkPos origin = new ChunkPos(center);
        int inset = "fortified_capital".equals(preset) ? 3 : 6;
        Claims claims = (x, z) -> {
            BlockPos at = new BlockPos(x * 16 + 8, center.getY(), z * 16 + 8);
            if (!level.isLoaded(at)) { return Claim.UNKNOWN; }
            return IColonyManager.getInstance().getColonyByPosFromWorld(level, at) == colony ? Claim.OWN : Claim.OUTSIDE;
        };
        int distance = selectedDistance(colony,level);
        if (distance > 0 && hall != null) { appendRing(layers,center,distance,claims); }
        else if (distance == 0) { append(layers, origin, center.getY(), inset, claims); }
    }

    static int selectedDistance(IColony colony,ServerLevel level)
    {
        int configured=AutopilotConfig.get(colony,AutopilotConfig.FIRST_WALL_DISTANCE);
        if(configured!=0 || !AutopilotConfig.get(colony,AutopilotConfig.BUILD_FIRST_WALL)){return configured;}
        var hall=colony.getServerBuildingManager().getTownHall();
        if(hall==null || !level.isLoaded(hall.getID()) || hall.getTileEntity()==null){return 0;}
        return hall.getTileEntity().getPersistentData().getInt("colonyautopilot:first_wall_radius");
    }

    static int establishDistance(IColony colony,ServerLevel level,BlockPos origin)
    {
        int selected=selectedDistance(colony,level);
        if(selected!=0){return selected;}
        var lines=new java.util.ArrayList<ColonyDashboard.Marker>();
        int inset="fortified_capital".equals(AutopilotConfig.get(colony,AutopilotConfig.WALL_LAYOUT))?3:6;
        append(lines,new ChunkPos(origin),origin.getY(),inset,(x,z)->{
            var pos=new BlockPos(x*16+8,origin.getY(),z*16+8);
            if(!level.isLoaded(pos)){return Claim.UNKNOWN;}
            return IColonyManager.getInstance().getColonyByPosFromWorld(level,pos)==colony?Claim.OWN:Claim.OUTSIDE;
        });
        int[] distances=new int[4];
        for(var line:lines){
            var a=line.position(); var b=line.end();
            if(a.getZ()==b.getZ() && a.getX()<=origin.getX() && b.getX()>=origin.getX()){
                storeNearest(distances,a.getZ()<origin.getZ()?0:2,Math.abs(a.getZ()-origin.getZ()));
            }
            if(a.getX()==b.getX() && a.getZ()<=origin.getZ() && b.getZ()>=origin.getZ()){
                storeNearest(distances,a.getX()>origin.getX()?1:3,Math.abs(a.getX()-origin.getX()));
            }
        }
        int distance=java.util.Arrays.stream(distances).min().orElse(0);
        if(distance<16){return 0;}
        var tile=level.getBlockEntity(origin);
        if(tile==null){return 0;}
        tile.getPersistentData().putInt("colonyautopilot:first_wall_radius",distance);
        tile.setChanged();
        return distance;
    }

    private static void storeNearest(int[] values,int side,int distance)
    {
        if(values[side]==0 || distance<values[side]){values[side]=distance;}
    }

    static void appendRing(List<ColonyDashboard.Marker> layers, BlockPos hall, int distance, Claims claims)
    {
        if (distance < 1 || distance > 512) { return; }
        int limit = Math.min(ColonyDashboard.MARKER_LIMIT, layers.size() + MAX_LINES);
        for (boolean horizontal : List.of(true,false)) {
            int mid = horizontal ? hall.getX() : hall.getZ();
            for (int side : new int[]{-1,1}) {
                int fixed = (horizontal ? hall.getZ() : hall.getX()) + side * distance;
                int first = mid-distance;
                int stop = mid+distance+1;
                int start = first;
                boolean open = false;
                for (int i = first; i <= stop && layers.size() < limit;) {
                    boolean own = i < stop && (horizontal ? claims.at(i>>4,fixed>>4) : claims.at(fixed>>4,i>>4)) == Claim.OWN;
                    if (own && !open) { start=i; }
                    if (!own && open) {
                        BlockPos a = horizontal ? new BlockPos(start,hall.getY(),fixed) : new BlockPos(fixed,hall.getY(),start);
                        BlockPos b = horizontal ? new BlockPos(i-1,hall.getY(),fixed) : new BlockPos(fixed,hall.getY(),i-1);
                        layers.add(new ColonyDashboard.Marker("wall_preview",a,b,"First wall",
                          distance+" blocks from Town Hall · loaded colony land · terrain and gateways pending survey"));
                    }
                    open=own;
                    if (i==stop) { break; }
                    i=Math.min(stop,((i>>4)+1)*16);
                }
            }
        }
    }

    static void append(List<ColonyDashboard.Marker> layers, ChunkPos origin, int y, int inset, Claims claims)
    {
        int width = RADIUS * 2 + 3;
        Claim[][] cells = new Claim[width][width];
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < width; z++) {
                cells[x][z] = claims.at(origin.x + x - RADIUS - 1, origin.z + z - RADIUS - 1);
            }
        }
        int limit = Math.min(ColonyDashboard.MARKER_LIMIT, layers.size() + MAX_LINES);
        for (boolean horizontal : List.of(true, false)) {
            for (int side : new int[]{-1, 1}) {
                for (int row = 1; row < width - 1 && layers.size() < limit; row++) {
                    int start = -1;
                    for (int col = 1; col < width && layers.size() < limit; col++) {
                        int x = horizontal ? col : row;
                        int z = horizontal ? row : col;
                        boolean edge = col < width - 1 && cells[x][z] == Claim.OWN
                          && cells[x + (horizontal ? 0 : side)][z + (horizontal ? side : 0)] == Claim.OUTSIDE;
                        if (edge && start < 0) { start = col; }
                        if (edge || start < 0) { continue; }
                        int line = 16 * ((horizontal ? origin.z : origin.x) + row - RADIUS - 1) + (side < 0 ? inset : 15 - inset);
                        int first = 16 * ((horizontal ? origin.x : origin.z) + start - RADIUS - 1);
                        int last = first + (col - start) * 16 - 1;
                        BlockPos a = horizontal ? new BlockPos(first,y,line) : new BlockPos(line,y,first);
                        BlockPos b = horizontal ? new BlockPos(last,y,line) : new BlockPos(line,y,last);
                        layers.add(new ColonyDashboard.Marker("wall_preview",a,b,"Possible outer wall",
                          "Loaded claim edge · " + inset + " blocks inward · survey only; gates, terrain and blueprint fit await review."));
                        start = -1;
                    }
                }
            }
        }
    }
}
