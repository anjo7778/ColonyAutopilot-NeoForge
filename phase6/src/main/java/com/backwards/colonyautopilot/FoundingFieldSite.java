// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.util.constant.StatisticsConstants;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

/** Read-only, incremental survey for a paid native field beside existing water. */
final class FoundingFieldSite {
    private static final int RADIUS=5, MIN_CROPS=16, ANCHORS_PER_REVIEW=128;
    private static final List<BlockPos> OFFSETS=offsets();
    private static final Map<IBuilding,Search> SEARCHES=new WeakHashMap<>();
    private FoundingFieldSite(){}

    record Site(BlockPos soil,int north,int east,int south,int west) {
        int radius(Direction direction){return switch(direction){
            case NORTH -> north; case EAST -> east; case SOUTH -> south; case WEST -> west;
            default -> 0;
        };}
        SiteSelector.Footprint footprint(){return new SiteSelector.Footprint(soil.getX()-west,soil.getZ()-north,soil.getX()+east,soil.getZ()+south);}
        CompoundTag save(){
            var data=new CompoundTag();data.putLong("soil",soil.asLong());
            data.putIntArray("radii",new int[]{north,east,south,west});return data;
        }
        static Site read(CompoundTag data){
            var radii=data.getIntArray("radii");
            if(!data.contains("soil") || radii.length!=4 || java.util.Arrays.stream(radii).anyMatch(r->r<0 || r>RADIUS)){return null;}
            return new Site(BlockPos.of(data.getLong("soil")),radii[0],radii[1],radii[2],radii[3]);
        }
    }

    private static final class Search {
        BlockPos excluded;
        List<SiteSelector.Footprint> obstacles;
        Set<Long> roads;
        int cursor;
        long retry;
        Site found;
        Search(BlockPos excluded,List<SiteSelector.Footprint> obstacles,Set<Long> roads){
            this.excluded=excluded;this.obstacles=List.copyOf(obstacles);this.roads=Set.copyOf(roads);
        }
    }

    static Site find(ServerLevel level,IBuilding farm,BlockPos excluded,List<SiteSelector.Footprint> obstacles,Set<Long> roads){
        var search=SEARCHES.get(farm);
        if(search==null || !Objects.equals(search.excluded,excluded) || !search.obstacles.equals(obstacles) || !search.roads.equals(roads)){
            search=new Search(excluded,obstacles,roads);SEARCHES.put(farm,search);
        }
        var probe=new Probe(level,farm.getColony(),obstacles,roads);
        if(search.found!=null){
            if(probe.valid(search.found,false)){return search.found;}
            search.found=null;search.cursor=0;search.retry=0;
        }
        long now=level.getGameTime();
        if(search.retry>now && search.retry-now<=1200){return null;}
        if(search.cursor>=OFFSETS.size()){search.cursor=0;}
        for(int examined=0;examined<ANCHORS_PER_REVIEW && search.cursor<OFFSETS.size() && TickBudget.optional();examined++){
            TickBudget.spend(8);
            var offset=OFFSETS.get(search.cursor++);
            var at=farm.getID().offset(offset);
            if(!level.hasChunk(at.getX()>>4,at.getZ()>>4)){continue;}
            var soil=new BlockPos(at.getX(),SiteSelector.groundHeight(level,at.getX(),at.getZ())-1,at.getZ());
            if(Math.abs(soil.getY()-farm.getID().getY())>12 || !probe.anchor(soil,false) || !probe.hydrated(soil)){continue;}
            var site=probe.rectangle(soil);
            if(site!=null){search.found=site;return site;}
        }
        if(search.cursor>=OFFSETS.size()){search.retry=now+1200;}
        return null;
    }

    static boolean valid(ServerLevel level,IColony colony,Site site,List<SiteSelector.Footprint> obstacles,Set<Long> roads,boolean installed){
        return site!=null && new Probe(level,colony,obstacles,roads).valid(site,installed);
    }

    static boolean hydrated(ServerLevel level,BlockPos soil){
        return new Probe(level,null,List.of(),Set.of()).hydrated(soil);
    }

    /** Share loaded water reads only within one synchronous candidate survey. */
    static java.util.function.Predicate<BlockPos> hydrationProbe(ServerLevel level){
        return new Probe(level,null,List.of(),Set.of())::hydrated;
    }

    static boolean nativeWheatHarvest(BuildingFarmer farm){
        var module=farm.getModule(BuildingStatisticsModule.class);
        return module!=null && module.getBuildingStatisticsManager().getStatTotal(
            StatisticsConstants.ITEM_OBTAINED+";"+Items.WHEAT.getDescriptionId())>0;
    }

    /** A configured plot alone cannot replace a source of meals in shared storage. */
    static boolean foodReady(ServerLevel level,BuildingFarmer farm){
        if(!nativeWheatHarvest(farm) || FoodCommissioning.configuredFields(level,farm).isEmpty()){return false;}
        var colony=farm.getColony();var hall=colony.getServerBuildingManager().getTownHall();
        if(hall==null || !level.isLoaded(hall.getID()) || DashboardSiteSettings.protectedBuilding(colony,hall.getID())
            || ProtectedZones.footprintsFor(colony).stream().anyMatch(z->z.intersects(hall.getID().getX(),hall.getID().getZ(),hall.getID().getX(),hall.getID().getZ()))){return false;}
        var owner=HutPlacement.owner(colony,level);
        return colony.getPermissions().hasPermission(owner,Action.OPEN_CONTAINER)
            && colony.getPermissions().hasPermission(owner,Action.RIGHTCLICK_BLOCK) && level.mayInteract(owner,hall.getID())
            && EmergencySupplies.count(hall,s->s.is(Items.BREAD))>=Math.max(2,colony.getCitizenManager().getCurrentCitizenCount());
    }

    private static List<BlockPos> offsets(){
        var result=new ArrayList<BlockPos>();
        for(int x=-48;x<=48;x++){for(int z=-48;z<=48;z++){
            int d=x*x+z*z;if(d>=100 && d<=48*48){result.add(new BlockPos(x,0,z));}
        }}
        result.sort(Comparator.comparingInt(p->p.getX()*p.getX()+p.getZ()*p.getZ()));return List.copyOf(result);
    }

    private static final class Probe {
        final ServerLevel level;
        final IColony colony;
        final net.minecraft.server.level.ServerPlayer owner;
        final List<SiteSelector.Footprint> obstacles;
        final Set<Long> roads;
        final Map<Long,Boolean> water=new HashMap<>(),moist=new HashMap<>();
        Probe(ServerLevel level,IColony colony,List<SiteSelector.Footprint> obstacles,Set<Long> roads){
            this.level=level;this.colony=colony;this.obstacles=obstacles;this.roads=roads;
            this.owner=colony==null?null:HutPlacement.owner(colony,level);
        }
        boolean hydrated(BlockPos soil){return moist.computeIfAbsent(soil.asLong(),ignored->{
            for(int x=-4;x<=4;x++){for(int z=-4;z<=4;z++){for(int y=0;y<=1;y++){
                var p=soil.offset(x,y,z);
                if(water.computeIfAbsent(p.asLong(),key->level.isLoaded(p) && level.getFluidState(p).is(FluidTags.WATER))){return true;}
            }}}
            return false;
        });}
        boolean allowed(BlockPos p){
            return level.isLoaded(p) && DistrictPlanning.claimedAnchor(colony,level,p)
                && level.mayInteract(owner,p) && level.mayInteract(owner,p.above())
                && !roads.contains(BlockPos.asLong(p.getX(),0,p.getZ()))
                && obstacles.stream().noneMatch(o->o.intersects(p.getX(),p.getZ(),p.getX(),p.getZ()));
        }
        boolean anchor(BlockPos soil,boolean installed){
            if(!allowed(soil) || !level.isLoaded(soil.above(2))){return false;}
            var ground=level.getBlockState(soil);
            if(!ground.is(BlockTags.DIRT) && !ground.is(Blocks.FARMLAND)){return false;}
            return installed || level.getBlockState(soil.above()).isAir() && level.getBlockState(soil.above(2)).isAir();
        }
        // Keep water outside the working rectangle: native field passes also
        // walk through non-crop cells. Zero is reserved for the scarecrow base.
        int cell(BlockPos soil){
            if(!allowed(soil) || !level.isLoaded(soil.above(2))){return -1;}
            var ground=level.getBlockState(soil);var crop=level.getBlockState(soil.above());
            return (ground.is(BlockTags.DIRT) || ground.is(Blocks.FARMLAND))
                && (crop.isAir() || crop.is(Blocks.WHEAT)) && level.getBlockState(soil.above(2)).isAir() && hydrated(soil)?1:-1;
        }
        boolean valid(Site site,boolean installed){
            if(!anchor(site.soil(),installed)){return false;}
            int crops=0;
            for(int x=-site.west();x<=site.east();x++){for(int z=-site.north();z<=site.south();z++){
                if(x==0 && z==0){continue;}
                int cell=cell(site.soil().offset(x,0,z));if(cell<0){return false;}crops+=cell;
            }}
            return crops>=MIN_CROPS;
        }
        Site rectangle(BlockPos soil){
            int[][] cells=new int[11][11];
            for(int x=-RADIUS;x<=RADIUS;x++){for(int z=-RADIUS;z<=RADIUS;z++){
                cells[x+RADIUS][z+RADIUS]=x==0 && z==0?0:cell(soil.offset(x,0,z));
            }}
            Site best=null;int bestCrops=MIN_CROPS-1;
            // Only 36 horizontal spans. Each expands vertically until its first
            // invalid row; water checks are cached once per bounded review.
            for(int west=0;west<=RADIUS;west++){for(int east=0;east<=RADIUS;east++){
                int[] row=new int[11];boolean[] bad=new boolean[11];
                for(int z=0;z<11;z++){for(int x=RADIUS-west;x<=RADIUS+east;x++){
                    if(cells[x][z]<0){bad[z]=true;}else{row[z]+=cells[x][z];}
                }}
                if(bad[RADIUS]){continue;}
                int north=0,south=0,crops=row[RADIUS];
                while(north<RADIUS && !bad[RADIUS-north-1]){north++;crops+=row[RADIUS-north];}
                while(south<RADIUS && !bad[RADIUS+south+1]){south++;crops+=row[RADIUS+south];}
                if(crops>bestCrops){bestCrops=crops;best=new Site(soil,north,east,south,west);}
            }}
            return best;
        }
    }
}
