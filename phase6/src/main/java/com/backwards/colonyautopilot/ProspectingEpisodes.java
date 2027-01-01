// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/** Finite surface geometry and the durable accounting of paid exploration. No world or ore lookup. */
final class ProspectingEpisodes {
    static final int RANGE=96;
    static final int MAX_CELLS=169;
    static final int SPACING=16;
    static final int CUTS_PER_EPISODE=144;
    static final String ACTIVE="active",RETURNING="returning",RETURN_HOLD="return_hold",SETTLED="settled",SURVEY="survey";
    private static final int SCHEMA=2;
    private static final List<Direction> LEGACY=List.of(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST);
    // Snapshot episode fields only. Global history, cursors and admitted cells
    // must never be recursively copied into a completed episode.
    private static final List<String> EPISODE_FIELDS=List.of("episode","entrance","heading","segment","cuts","lastCut","lastCutAt",
        "worker","lastOwner","lastWorkerCell","leaseUntil","lastReviewedAt","replan","stalled","lastHold","directions",
        "maxCutsPerEpisode","maxHeadings","maxSegmentsPerHeading","maxDepth","legacy","legacyMaxCutsGlobal","legacyReturnUnknown",
        "phase","startedAt","returnReason","returnStand","returnObservedAt","returnedBy","ownerSettledAt","ownerOutcome",
        "admissionObservedAt","admissionBy",
        "returnHoldCell","returnHoldProof","returnRetryAt");

    record Cell(int x,int z){
        long key(){return (x&0xffffffffL)|((long)z<<32);}
        static Cell of(long key){return new Cell((int)key,(int)(key>>32));}
        static Cell at(BlockPos pos){return new Cell(pos.getX()>>4,pos.getZ()>>4);}
        BlockPos center(){return new BlockPos((x<<4)+8,0,(z<<4)+8);}
    }

    private ProspectingEpisodes(){}

    static List<Cell> cells(BlockPos anchor){
        var cells=new ArrayList<Cell>();
        for(int x=(anchor.getX()-RANGE)>>4;x<=(anchor.getX()+RANGE)>>4;x++){
            for(int z=(anchor.getZ()-RANGE)>>4;z<=(anchor.getZ()+RANGE)>>4;z++){cells.add(new Cell(x,z));}
        }
        cells.sort(Comparator.comparingLong((Cell cell)->horizontalDistance(cell.center(),anchor))
            .thenComparingInt(Cell::x).thenComparingInt(Cell::z));
        return List.copyOf(cells);
    }

    static List<BlockPos> columns(Cell cell){
        var columns=new ArrayList<BlockPos>();var center=cell.center();
        for(int x=cell.x()<<4;x<(cell.x()<<4)+16;x++){
            for(int z=cell.z()<<4;z<(cell.z()<<4)+16;z++){columns.add(new BlockPos(x,0,z));}
        }
        columns.sort(Comparator.comparingLong((BlockPos pos)->horizontalDistance(pos,center)).thenComparing(BlockPos::compareTo));
        return List.copyOf(columns);
    }

    static Direction direction(CompoundTag data){
        int index=data.getInt("heading");
        if(index<0 || index>=4){return null;}
        if(!data.contains("directions")){
            return data.getInt("schema")==SCHEMA && !data.getBoolean("legacy")?null:LEGACY.get(index);
        }
        var directions=data.getIntArray("directions");
        return validDirections(directions)?Direction.from3DDataValue(directions[index]):null;
    }

    static int[] outward(BlockPos anchor,BlockPos entrance){
        long dx=(long)entrance.getX()-anchor.getX(),dz=(long)entrance.getZ()-anchor.getZ();
        var first=LEGACY.stream().max(Comparator.comparingLong((Direction side)->dx*side.getStepX()+dz*side.getStepZ())
            .thenComparingInt(side->-LEGACY.indexOf(side))).orElseThrow();
        return new int[]{first.get3DDataValue(),first.getClockWise().get3DDataValue(),first.getCounterClockWise().get3DDataValue(),first.getOpposite().get3DDataValue()};
    }

    /** Import geometry as it actually existed; never fabricate a former return. */
    static String initialize(CompoundTag data,BlockPos hall){
        if(data.contains("schema")){return invalid(data,hall);}
        boolean legacy=data.contains("entrance");
        data.putInt("schema",SCHEMA);data.putLong("surveyAnchor",hall.asLong());
        data.putInt("episode",0);data.putInt("lifetimeCuts",data.getInt("cuts"));
        data.put("completedEpisodes",new ListTag());
        data.putLongArray("admittedCells",legacy?new long[]{Cell.at(BlockPos.of(data.getLong("entrance"))).key()}:new long[0]);
        if(legacy){
            data.putBoolean("legacy",true);
            if(data.contains("maxCutsGlobal")){data.putInt("legacyMaxCutsGlobal",data.getInt("maxCutsGlobal"));data.remove("maxCutsGlobal");}
            data.putInt("maxCutsPerEpisode",CUTS_PER_EPISODE);
            if(data.contains("worker")){data.putInt("lastOwner",data.getInt("worker"));}
            boolean exhausted=data.getInt("cuts")>=CUTS_PER_EPISODE || data.getInt("heading")>=4 || data.getBoolean("stalled");
            if(exhausted && !data.contains("worker")){data.putBoolean("legacyReturnUnknown",true);}
            data.putString("phase",exhausted?(data.getBoolean("stalled") && data.contains("worker")?RETURN_HOLD:RETURNING):ACTIVE);
        }else{data.putString("phase",SURVEY);}
        return invalid(data,hall);
    }

    static String invalid(CompoundTag data,BlockPos hall){
        if(data.getInt("schema")!=SCHEMA || !data.contains("surveyAnchor") || data.getLong("surveyAnchor")!=hall.asLong()){
            return "the saved prospecting survey anchor or schema does not match this Town Hall";
        }
        var admitted=data.getLongArray("admittedCells");var history=data.getList("completedEpisodes",Tag.TAG_COMPOUND);
        boolean active=data.contains("entrance");
        if(admitted.length>MAX_CELLS || history.size()>MAX_CELLS-1 || admitted.length!=history.size()+(active?1:0)
            || data.getInt("episode")!=history.size()){
            return "the saved prospecting episode ledger has inconsistent finite site counts";
        }
        if(!List.of(ACTIVE,RETURNING,RETURN_HOLD,SETTLED,SURVEY).contains(data.getString("phase"))
            || active==SURVEY.equals(data.getString("phase"))){return "the saved prospecting phase does not match its admitted entrance";}
        var domain=new HashSet<>(cells(hall));var used=new HashSet<Long>();var entrances=new ArrayList<BlockPos>();
        int paid=0;
        for(int index=0;index<admitted.length;index++){
            if(!domain.contains(Cell.of(admitted[index])) || !used.add(admitted[index])){
                return "the saved prospecting ledger repeats or exceeds its fixed surface cells";
            }
            var episode=index<history.size()?history.getCompound(index):data;
            int cuts=episode.getInt("cuts");
            if(!episode.contains("entrance") || cuts<0 || cuts>CUTS_PER_EPISODE || episode.getInt("episode")!=index
                || episode.getInt("heading")<0 || episode.getInt("heading")>4 || episode.getInt("segment")<0 || episode.getInt("segment")>48
                || !episode.contains("directions") && !episode.getBoolean("legacy")
                || episode.contains("directions") && !validDirections(episode.getIntArray("directions"))){
                return "the saved prospecting episode has invalid paid geometry or counters";
            }
            var entrance=BlockPos.of(episode.getLong("entrance"));
            if(Cell.at(entrance).key()!=admitted[index] || entrance.distSqr(hall)>RANGE*RANGE
                || Math.abs(entrance.getY()-hall.getY())>8 || entrances.stream().anyMatch(old->horizontalDistance(old,entrance)<SPACING*SPACING)){
                return "the saved prospecting entrance violates its cell, range or spacing bound";
            }
            entrances.add(entrance);paid+=cuts;
        }
        return paid==data.getInt("lifetimeCuts")?null:"the saved prospecting lifetime payment total does not match its episodes";
    }

    static boolean available(CompoundTag data,BlockPos entrance){
        if(data.getLongArray("admittedCells").length>=MAX_CELLS){return false;}
        var anchor=BlockPos.of(data.getLong("surveyAnchor"));
        if(entrance.distSqr(anchor)>RANGE*RANGE || Math.abs(entrance.getY()-anchor.getY())>8){return false;}
        long cell=Cell.at(entrance).key();
        for(long used:data.getLongArray("admittedCells")){if(used==cell){return false;}}
        if(data.contains("entrance") && horizontalDistance(BlockPos.of(data.getLong("entrance")),entrance)<SPACING*SPACING){return false;}
        for(var item:data.getList("completedEpisodes",Tag.TAG_COMPOUND)){
            if(horizontalDistance(BlockPos.of(((CompoundTag)item).getLong("entrance")),entrance)<SPACING*SPACING){return false;}
        }
        return true;
    }

    /** Append history and reset the active budget together, only at a new admitted site. */
    static boolean admit(CompoundTag data,BlockPos entrance,long now){
        if(!available(data,entrance) || data.contains("entrance") && !SETTLED.equals(data.getString("phase"))){return false;}
        var history=data.getList("completedEpisodes",Tag.TAG_COMPOUND);
        if(data.contains("entrance")){
            var completed=new CompoundTag();
            for(var field:EPISODE_FIELDS){if(data.contains(field)){completed.put(field,data.get(field).copy());}}
            if(completed.contains("legacyMaxCutsGlobal")){
                completed.putInt("maxCutsGlobal",completed.getInt("legacyMaxCutsGlobal"));completed.remove("legacyMaxCutsGlobal");
            }
            history.add(completed);
        }
        for(var field:EPISODE_FIELDS){data.remove(field);}
        data.put("completedEpisodes",history);data.putInt("episode",history.size());
        var admitted=data.getLongArray("admittedCells");var next=java.util.Arrays.copyOf(admitted,admitted.length+1);
        next[next.length-1]=Cell.at(entrance).key();data.putLongArray("admittedCells",next);
        data.putLong("entrance",entrance.asLong());data.putInt("heading",0);data.putInt("segment",0);data.putInt("cuts",0);
        data.putIntArray("directions",outward(BlockPos.of(data.getLong("surveyAnchor")),entrance));
        data.putInt("maxCutsPerEpisode",CUTS_PER_EPISODE);data.putInt("maxHeadings",4);
        data.putInt("maxSegmentsPerHeading",48);data.putInt("maxDepth",32);
        data.putString("phase",ACTIVE);data.putLong("startedAt",now);
        data.putInt("surveyCell",0);data.putInt("surveyColumn",0);data.remove("surveyRetryAt");
        return true;
    }

    static void paidCut(CompoundTag data,BlockPos block,long now){
        data.putInt("cuts",data.getInt("cuts")+1);data.putInt("lifetimeCuts",data.getInt("lifetimeCuts")+1);
        data.putLong("lastCut",block.asLong());data.putLong("lastCutAt",now);
        if(data.getInt("cuts")>=CUTS_PER_EPISODE){beginReturn(data,"this episode used its finite paid-cut budget");}
    }

    static void beginReturn(CompoundTag data,String reason){
        if(data.contains("worker")){data.putInt("lastOwner",data.getInt("worker"));}
        data.putString("phase",RETURNING);data.putString("returnReason",reason);
    }

    private static boolean validDirections(int[] directions){
        if(directions.length!=4){return false;}
        var seen=new HashSet<Integer>();
        for(int value:directions){
            if(LEGACY.stream().noneMatch(side->side.get3DDataValue()==value) || !seen.add(value)){return false;}
        }
        return true;
    }

    private static long horizontalDistance(BlockPos first,BlockPos second){
        long dx=(long)first.getX()-second.getX(),dz=(long)first.getZ()-second.getZ();return dx*dx+dz*dz;
    }
}
