// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.workerbuildings.ITownHall;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import java.util.Comparator;
import net.minecraft.world.level.levelgen.Heightmap;

final class FoundingProspecting {
   static final String RECEIPT = "colonyautopilot:founding_iron_prospect";
   static final int MAX_CUTS = 144;
   static final int MAX_HEADINGS = 4;
   static final int MAX_SEGMENTS = 48;
   static final int MAX_DEPTH = 32;
   private static final int RANGE = 96;
   private static final int SURFACE_CHECKS = 32;
   private static final long SURVEY_RETRY = 1200L;
   private static final long LEASE = 4800L;
   private static final long REVIEW_GAP = 200L;
   private static final String BATCH = "colonyautopilot:founding_prospecting_batch";
   private static final int BATCH_CUTS = 3;
   private static final int BATCH_ITEMS = 3;

    private FoundingProspecting() {}

    static String review(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen offered) {
        var data=rack.getPersistentData().getCompound(RECEIPT);
        var invalid=ProspectingEpisodes.initialize(data,hall.getID());save(rack,data);
        if(invalid!=null){return "bounded founding prospecting holds: "+invalid;}
        var returning=returnIfNeeded(colony,level,hall,rack,offered);
        if(returning!=null){return returning;}
        if(!HutRecipeProcurement.prospectingDemandCurrent(colony,level,hall,rack)){
            releaseUnpaid(rack);
            return "founding adult needs reachable exposed iron ore; bounded underground work requires a current native construction bill";
        }
        var worker=owner(colony,level,hall,rack,data,offered);
        if(worker==null){return "waiting for one eligible founding prospector; existing paid cargo keeps its owner";}
        if(exhausted(data)){
            prepareReturn(data);save(rack,data);
            var action=returnIfNeeded(colony,level,hall,rack,worker);
            return action==null?"bounded founding prospecting is waiting to settle its previous owned journey":action;
        }
        if(FoundingTimber.carrying(worker)){
            var continuing=continueCargo(colony,level,hall,rack,worker);
            if(continuing!=null){return continuing;}
            return FoundingTimber.gather(colony,level,hall,rack,worker,FoundingTimber.Raw.IRON);
        }
        if(!data.contains("entrance") || ProspectingEpisodes.SETTLED.equals(data.getString("phase"))){
            var start=entrance(colony,level,hall,data);
            if(start==null){save(rack,data);return data.getString("surveyHold");}
            if(!ProspectingEpisodes.admit(data,start,level.getGameTime())){
                return "bounded founding prospecting cannot admit this surface cell without settling and retaining its prior episode";
            }
        }
        claim(level,rack,data,worker);
        var start=BlockPos.of(data.getLong("entrance"));
        if(data.getBoolean("replan")){
            var hold=workReturnHold(colony,level,hall,rack,data,start);
            if(hold!=null){return hold;}
            if(!walk(level,colony,hall,rack,worker,start)){
                return "returning along the proved stair before trying the next fixed prospecting heading";
            }
            data.putInt("heading",data.getInt("heading")+1);
            data.putInt("segment",0);
            data.remove("replan");
            data.putLong("leaseUntil",level.getGameTime()+LEASE);
            if(data.getInt("heading")>=MAX_HEADINGS){
                ProspectingEpisodes.beginReturn(data,"this episode completed its finite geometric headings");
            }
            save(rack,data);
            return "returned to the prospecting entrance; the next geometric heading will be reviewed separately";
        }
        var stand=stand(data,data.getInt("segment"));
        if(stand==null){
            return "waiting for the existing prospecting standing cell to have a proved walking return";
        }
        var hold=workReturnHold(colony,level,hall,rack,data,stand);
        if(hold!=null){return hold;}
        if(!walk(level,colony,hall,rack,worker,stand)){
            return "founding adult is walking along the proved prospecting stair";
        }
        // Consider material only after a real eye ray reaches an adjacent face.
        // No coordinates behind the wall are searched or ranked by ore content.
        for(var at:visibleFaces(stand)){
            if(!FoundingQuarryAccess.inMiningReach(level,worker,at)){continue;}
            if(!level.getBlockState(at).is(BlockTags.IRON_ORES)){continue;}
            if(!WorkstationWalk.entityActive(level,at) || !permitted(colony,level,hall,at) || !terrain(level,at)){continue;}
            var proof=FoundingQuarryAccess.afterRemovalActive(level,hall,worker,at);
            if(proof!=null){return cut(colony,level,hall,rack,worker,data,new Cut(at,stand,level.getBlockState(at),proof));}
        }
        var clearance=clearance(colony,level,hall,worker,data,stand);
        if(clearance.cut()!=null){return cut(colony,level,hall,rack,worker,data,clearance.cut());}
        if(clearance.hold()!=null){return clearance.inactive()?holdWorkActivity(rack,data,clearance.hold()):
            clearance.replan()?replan(rack,data,clearance.hold()):clearance.hold();}
        var next=stand(data,data.getInt("segment")+1);
        if(FoundingQuarryAccess.fromActiveStand(colony,level,hall,next)==null){
            if(!WorkstationWalk.entityActive(level,next) || FoundingQuarryAccess.fromStand(colony,level,hall,next)!=null){
                return holdWorkActivity(rack,data,"waiting for active terrain along the next prospecting standing cell's return");
            }
            return replan(rack,data,"the opened heading has no supported next standing cell");
        }
        data.putInt("segment",data.getInt("segment")+1);
        save(rack,data);
        walk(level,colony,hall,rack,worker,next);
        return "advancing one real walking step along the paid prospecting stair";
    }

    private static Clearance clearance(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen worker,
        CompoundTag data,BlockPos stand){
        if(data.getInt("segment")>=MAX_SEGMENTS){return new Clearance(null,"this heading reached its finite segment bound",true);}
        var next=stand(data,data.getInt("segment")+1);
        if(next==null || next.distSqr(hall.getID())>RANGE*RANGE || !permitted(colony,level,hall,next)){
            return new Clearance(null,"the next standing cell is outside the permitted loaded prospecting area",true);
        }
        if(!WorkstationWalk.entityActive(level,next)){
            return new Clearance(null,"waiting for the next prospecting cell to become entity-active",false,true);
        }
        // A descending step needs three cells of clearance. Headroom is paid
        // first, while each cut separately preserves the worker's actual stand.
        for(int height=next.getY()<stand.getY()?2:1;height>=0;height--){
            var at=next.above(height);
            if(!level.isLoaded(at)){return new Clearance(null,"waiting for the next prospecting cell to load",false);}
            if(!WorkstationWalk.entityActive(level,at)){
                return new Clearance(null,"waiting for active terrain before a new prospecting clearance cut",false,true);
            }
            if(HousingCommutes.headroom(level,at)){continue;}
            if(!FoundingQuarryAccess.inMiningReach(level,worker,at)){
                return new Clearance(null,"waiting for a physically visible in-reach prospecting face",false);
            }
            if(!permitted(colony,level,hall,at) || !terrain(level,at)){
                return new Clearance(null,"the fixed heading meets protected, unsupported or hazardous terrain",true);
            }
            var proof=FoundingQuarryAccess.afterRemovalActive(level,hall,worker,at);
            if(proof==null){return new Clearance(null,"leaving the prospecting block intact until the worker's active walking return is proved",false,
                FoundingQuarryAccess.afterRemoval(level,hall,worker,at)!=null);}
            if(height==0){
                proof=FoundingQuarryAccess.afterRemovalToActiveStand(colony,level,hall,worker,at,next);
                if(proof==null){
                    if(FoundingQuarryAccess.afterRemovalToStand(colony,level,hall,worker,at,next)!=null){
                        return new Clearance(null,"waiting for active terrain along the next descending stand's return",false,true);
                    }
                    return new Clearance(null,"the next descending stand has no proved walking return",true);
                }
            }
            return new Clearance(new Cut(at,stand,level.getBlockState(at),proof),null,false);
        }
        return new Clearance(null,null,false);
    }

    private static String cut(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen worker,
        CompoundTag data,Cut cut){
        var previousBatch=worker.getPersistentData().getCompound(BATCH).copy();
        boolean carried=FoundingTimber.carrying(worker);
        var action=FoundingTimber.prospect(colony,level,hall,rack,worker,cut);
        if(action.startsWith("founding adult gathered") && level.getBlockState(cut.block())!=cut.expected() && level.isEmptyBlock(cut.block())){
            // Publish RETURNING on the final paid cut before the next fresh
            // worker snapshot can mistake its owner for an uncommitted adult.
            ProspectingEpisodes.paidCut(data,cut.block(),level.getGameTime());
            data.putLong("leaseUntil",level.getGameTime()+LEASE);
            save(rack,data);
            recordBatch(level,hall,worker,data,cut,carried?previousBatch:new CompoundTag());
        }
        return action;
    }

    static String continueCargo(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen worker){
        if(!batchCurrent(colony,level,hall,rack,worker)){closeBatch(worker);return null;}
        var data=rack.getPersistentData().getCompound(RECEIPT);
        var stand=stand(data,data.getInt("segment"));
        // Useful iron keeps priority. Never mix it into a carried spoil batch
        // or inspect a face that the actor cannot physically see and reach.
        for(var at:visibleFaces(stand)){
            if(FoundingQuarryAccess.inMiningReach(level,worker,at) && level.getBlockState(at).is(BlockTags.IRON_ORES)){
                closeBatch(worker);return null;
            }
        }
        var next=clearance(colony,level,hall,worker,data,stand);
        if(next.cut()==null || !spoilTerrain(next.cut().expected())){closeBatch(worker);return null;}
        var action=cut(colony,level,hall,rack,worker,data,next.cut());
        if(action.startsWith("founding adult gathered")){return action;}
        closeBatch(worker);return null;
    }

    static void closeBatch(AbstractEntityCitizen worker){worker.getPersistentData().remove(BATCH);}

    private static boolean batchCurrent(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen worker){
        if(!worker.getPersistentData().contains(BATCH)){return false;}
        var batch=worker.getPersistentData().getCompound(BATCH);
        var data=rack.getPersistentData().getCompound(RECEIPT);
        var cargo=FoundingTimber.prospectingCargo(worker);
        long age=level.getGameTime()-batch.getLong("startedAt");
        int first=batch.getInt("firstCut"),last=batch.getInt("lastCut");
        if(!batch.hasUUID("entity") || !batch.getUUID("entity").equals(worker.getUUID())
            || batch.getInt("worker")!=worker.getCitizenData().getId() || batch.getLong("hall")!=hall.getID().asLong()
            || first<=0 || last<first || last-first+1>=BATCH_CUTS || last!=data.getInt("lifetimeCuts")
            || age<0 || age>REVIEW_GAP || cargo.isEmpty() || cargo.getCount()>=BATCH_ITEMS
            || !ItemStack.isSameItemSameComponents(cargo,ItemStack.parseOptional(level.registryAccess(),batch.getCompound("item")))
            || !ProspectingEpisodes.ACTIVE.equals(data.getString("phase")) || data.getBoolean("replan")
            || batch.getInt("episode")!=data.getInt("episode") || batch.getInt("heading")!=data.getInt("heading")
            || batch.getInt("segment")!=data.getInt("segment") || !current(level,worker,hall.getID())
            || !eligibleForUnpaidWork(colony,level,hall,worker) || otherErrand(level,worker)
            || FoundingFood.urgentMealDue(colony,level,hall)){return false;}
        var stand=stand(data,data.getInt("segment"));
        return stand!=null && batch.getLong("stand")==stand.asLong() && worker.onGround()
            && worker.position().distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(stand))<.4;
    }

    static boolean acceptsBatchDrops(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,
        AbstractEntityCitizen worker,Cut cut,ItemStack drops){
        if(!FoundingTimber.carrying(worker)){return true;}
        if(!spoilTerrain(cut.expected()) || !batchCurrent(colony,level,hall,rack,worker)){return false;}
        var cargo=FoundingTimber.prospectingCargo(worker);
        int total=cargo.getCount()+drops.getCount();
        return !drops.isEmpty() && ItemStack.isSameItemSameComponents(cargo,drops)
            && total<=BATCH_ITEMS && total<=drops.getMaxStackSize()
            && ItemHandlerHelper.insertItemStacked(rack.getInventory(),cargo.copyWithCount(total),true).isEmpty();
    }

    private static void recordBatch(ServerLevel level,IBuilding hall,AbstractEntityCitizen worker,CompoundTag data,Cut cut,CompoundTag previous){
        var cargo=FoundingTimber.prospectingCargo(worker);
        if(!ProspectingEpisodes.ACTIVE.equals(data.getString("phase")) || !spoilTerrain(cut.expected())
            || cargo.isEmpty() || cargo.getCount()>BATCH_ITEMS || !spoilItem(cargo)){closeBatch(worker);return;}
        var batch=new CompoundTag();batch.putUUID("entity",worker.getUUID());batch.putInt("worker",worker.getCitizenData().getId());
        batch.putLong("hall",hall.getID().asLong());batch.putLong("stand",cut.stand().asLong());
        batch.putInt("episode",data.getInt("episode"));batch.putInt("heading",data.getInt("heading"));batch.putInt("segment",data.getInt("segment"));
        batch.putInt("firstCut",previous.isEmpty()?data.getInt("lifetimeCuts"):previous.getInt("firstCut"));
        batch.putInt("lastCut",data.getInt("lifetimeCuts"));batch.putLong("startedAt",previous.isEmpty()?level.getGameTime():previous.getLong("startedAt"));
        batch.put("item",cargo.copyWithCount(1).save(level.registryAccess()));worker.getPersistentData().put(BATCH,batch);
    }

    private static boolean spoilTerrain(BlockState state){
        return state.is(Blocks.STONE) || state.is(Blocks.DIORITE) || state.is(Blocks.GRANITE) || state.is(Blocks.ANDESITE)
            || state.is(Blocks.DEEPSLATE) || state.is(Blocks.TUFF) || state.is(Blocks.DIRT) || state.is(Blocks.GRASS_BLOCK);
    }

    private static boolean spoilItem(ItemStack stack){
        return stack.is(Items.COBBLESTONE) || stack.is(Items.COBBLED_DEEPSLATE) || stack.is(Items.STONE) || stack.is(Items.DEEPSLATE)
            || stack.is(Items.DIORITE) || stack.is(Items.GRANITE) || stack.is(Items.ANDESITE) || stack.is(Items.TUFF)
            || stack.is(Items.DIRT) || stack.is(Items.GRASS_BLOCK);
    }

    static AbstractEntityCitizen smeltingWorker(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen offered){
        if(!HutRecipeProcurement.prospectingDemandCurrent(colony,level,hall,rack)){
            releaseUnpaid(rack);return offered;
        }
        return owner(colony,level,hall,rack,rack.getPersistentData().getCompound(RECEIPT),offered);
    }

    static AbstractEntityCitizen leasedWorker(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack){
        var data=rack.getPersistentData().getCompound(RECEIPT);
        boolean pending=ProspectingEpisodes.RETURNING.equals(data.getString("phase")) || ProspectingEpisodes.RETURN_HOLD.equals(data.getString("phase"));
        if(!data.contains("worker") && !(pending && data.contains("lastOwner"))){return null;}
        var person=colony.getCitizenManager().getCivilian(data.getInt(data.contains("worker")?"worker":"lastOwner"));
        var actor=person==null?null:person.getEntity().orElse(null);
        if(actor==null || !actor.isAlive() || actor.level()!=level){return null;}
        return FoundingTimber.carrying(actor) || current(level,actor,hall.getID())?actor:null;
    }

    static boolean pendingReturn(TileEntityRack rack){
        var data=rack.getPersistentData().getCompound(RECEIPT);
        return ProspectingEpisodes.RETURNING.equals(data.getString("phase"))
            || ProspectingEpisodes.RETURN_HOLD.equals(data.getString("phase")) || exhausted(data);
    }

    static boolean returnOwner(TileEntityRack rack,AbstractEntityCitizen actor){
        if(!pendingReturn(rack) || actor==null || actor.getCitizenData()==null){return false;}
        var data=rack.getPersistentData().getCompound(RECEIPT);
        return data.getInt(data.contains("worker")?"worker":"lastOwner")==actor.getCitizenData().getId();
    }

    static String returningCargo(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen actor){
        if(!rack.getPersistentData().contains(RECEIPT)){return null;}
        var data=rack.getPersistentData().getCompound(RECEIPT);
        int owner=data.contains("worker")?data.getInt("worker"):data.getInt("lastOwner");
        if(owner!=actor.getCitizenData().getId() || ProspectingEpisodes.SETTLED.equals(data.getString("phase"))
            || (data.getString("phase").isEmpty() || ProspectingEpisodes.ACTIVE.equals(data.getString("phase"))) && !exhausted(data)){return null;}
        return returnIfNeeded(colony,level,hall,rack,actor);
    }

    static String returnIfNeeded(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen offered){
        if(!rack.getPersistentData().contains(RECEIPT)){return null;}
        var data=rack.getPersistentData().getCompound(RECEIPT);
        var invalid=ProspectingEpisodes.initialize(data,hall.getID());save(rack,data);
        if(invalid!=null){return "bounded founding prospecting holds: "+invalid;}
        if(exhausted(data)){prepareReturn(data);save(rack,data);}
        boolean returning=ProspectingEpisodes.RETURNING.equals(data.getString("phase"));
        boolean held=ProspectingEpisodes.RETURN_HOLD.equals(data.getString("phase"));
        if(!returning && !held){observeSettlement(colony,level,hall,rack,data);return null;}
        int owner=data.contains("worker")?data.getInt("worker"):data.getInt("lastOwner");
        var person=colony.getCitizenManager().getCivilian(owner);
        var actor=person==null?null:person.getEntity().orElse(null);
        boolean legacyUnknown=data.getBoolean("legacyReturnUnknown");
        if(legacyUnknown && owner==0){
            // Old code could erase the unladen worker after exhaustion. That
            // absence proves no historical return: require a new observed Hall
            // arrival and native authority over every still-registered carrier.
            if(offered==null){return null;}
            if(!noUnresolvedCargo(colony,level)){
                return "bounded founding prospecting retains its legacy return-unknown receipt until all native Hall cargo is accounted for";
            }
            actor=offered;person=actor.getCitizenData();
        }else if(person==null){
            data.putString("ownerOutcome","the recorded owner is no longer registered; its past return and dropped cargo are not inferred");save(rack,data);
            return "bounded founding prospecting awaits reconciliation of its unregistered return owner; paid history is retained";
        }
        if(actor==null || actor.level()!=level){return "bounded founding prospecting is waiting for its exact return owner to load";}
        closeBatch(actor);
        if(!actor.isAlive()){
            data.putString("ownerOutcome","the recorded owner is no longer alive; actual dropped cargo remains authoritative");save(rack,data);
            return "bounded founding prospecting retains the deceased owner's unresolved journey and actual dropped cargo";
        }
        if(!eligible(colony,level,hall,actor) || otherErrand(level,actor) && !FoundingTimber.carrying(actor)){
            return "waiting for the founding prospector's native rest, food or existing task before its no-cut return";
        }
        if(FoundingTimber.carrying(actor) && actor.getPersistentData().contains("colonyautopilot:raw_storage_transfer")){
            // This branch of the existing delivery method returns immediately
            // after its accepted storage transfer; it cannot enter acquisition.
            return FoundingTimber.review(colony,level,hall,rack,actor);
        }
        long now=level.getGameTime();var feet=WorkstationWalk.standingCell(level,actor);
        if(held && data.getLong("returnRetryAt")>now && data.getLong("returnRetryAt")-now<=REVIEW_GAP
            && data.contains("returnHoldCell") && data.getLong("returnHoldCell")==feet.asLong()
            && feet.distSqr(hall.getID())>25){
            return returnHold();
        }
        var proof=FoundingQuarryAccess.fromStand(colony,level,hall,feet);
        if(proof==null || !proof.valid(colony,level)){
            holdReturn(rack,data,feet,0,now);return returnHold();
        }
        int path=proof.steps().hashCode();
        if(FoundingTimber.carrying(actor)){
            if(FoundingTimber.cargo(actor).isEmpty()){
                // Use the existing stale-marker reconciliation without letting
                // generic gather fall through to a new mining operation.
                FoundingTimber.releaseCargo(actor,Integer.MAX_VALUE);
                data.putString("ownerOutcome","the saved cargo marker had no matching physical inventory");save(rack,data);
            }else if(HutRecipeProcurement.inReach(level,actor,hall.getID())){
                // Only actual Hall interaction reach makes generic delivery
                // unable to enter its cached quarry-escape cutting branch.
                return FoundingTimber.review(colony,level,hall,rack,actor);
            }
        }
        var goal=proof.steps().getLast();
        if(!FoundingTimber.carrying(actor) && atReturnGoal(level,actor,proof) && HutRecipeProcurement.inReach(level,actor,hall.getID())){
            if(legacyUnknown && !noUnresolvedCargo(colony,level)){
                return "bounded founding prospecting retains its legacy return-unknown receipt while another native carrier remains unresolved";
            }
            data.putLong("returnStand",goal.asLong());
            if(legacyUnknown){
                data.putLong("admissionObservedAt",now);data.putInt("admissionBy",person.getId());
                data.putString("ownerOutcome","legacy return unknown; no unresolved native Hall cargo and a new actor was physically observed at Hall access");
            }else{data.putLong("returnObservedAt",now);data.putInt("returnedBy",person.getId());}
            data.putString("phase",ProspectingEpisodes.SETTLED);
            data.remove("worker");data.remove("leaseUntil");data.remove("lastReviewedAt");save(rack,data);
            return "settled the paid prospecting episode at actual Town Hall access; a different surface site requires a separate review";
        }
        // Actual delivery/arrival above outranks a stale same-voxel hold: a
        // citizen can cross the real interaction tolerance within that cell.
        if(held && !data.contains("returnHoldCell")){
            holdReturn(rack,data,feet,path,now);return returnHold();
        }
        if(held && data.contains("returnHoldCell") && data.getLong("returnHoldCell")==feet.asLong()
            && data.getInt("returnHoldProof")==path){
            data.putLong("returnRetryAt",now+REVIEW_GAP);save(rack,data);return returnHold();
        }
        long expires=data.getLong("leaseUntil"),reviewed=data.getLong("lastReviewedAt");
        boolean observedExpiry=data.contains("leaseUntil") && data.contains("lastReviewedAt") && reviewed<=now
            && now-reviewed<=REVIEW_GAP && reviewed>=expires-REVIEW_GAP && reviewed<=expires+REVIEW_GAP;
        if(returning && expires<now && observedExpiry){holdReturn(rack,data,feet,path,now);return returnHold();}
        if(held || expires<now || !data.contains("leaseUntil")){data.remove("lastWorkerCell");}
        data.putString("phase",ProspectingEpisodes.RETURNING);data.putLong("lastReviewedAt",now);
        data.putLong("returnStand",goal.asLong());claim(level,rack,data,actor);
        // Proof endpoints can be legitimate Hall access inside its footprint.
        // Mining's permitted() is deliberately not reused to authorize walking.
        if(atReturnGoal(level,actor,proof) && !HutRecipeProcurement.inReach(level,actor,hall.getID())){
            FoundingFood.walkToProspectingHall(level,actor,hall.getID());
        }else{FoundingFood.walkToProspectingStand(level,actor,goal,hall.getID());}
        return "returning the exact prospecting owner along the proved route without further cuts or replacement-tool work";
    }

    private static void observeSettlement(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,CompoundTag data){
        if(!data.contains("worker")){return;}
        var person=colony.getCitizenManager().getCivilian(data.getInt("worker"));
        var actor=person==null?null:person.getEntity().orElse(null);
        if(actor==null || actor.level()!=level || !actor.isAlive() || FoundingTimber.carrying(actor)
            || actor.blockPosition().distSqr(hall.getID())>25){return;}
        var proof=FoundingQuarryAccess.fromStand(colony,level,hall,WorkstationWalk.standingCell(level,actor));
        if(proof!=null && atReturnGoal(level,actor,proof) && HutRecipeProcurement.inReach(level,actor,hall.getID())){
            data.putInt("lastOwner",person.getId());data.putLong("ownerSettledAt",level.getGameTime());save(rack,data);
        }
    }

    private static boolean atReturnGoal(ServerLevel level,AbstractEntityCitizen actor,FoundingQuarryAccess.Proof proof){
        var goal=proof.steps().getLast();
        return actor.onGround() && actor.position().distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(goal))<.4
            && HutRecipeProcurement.visibleFromStand(level,goal,proof.hall());
    }

    private static boolean noUnresolvedCargo(IColony colony,ServerLevel level){
        for(var person:colony.getCitizenManager().getCitizens()){
            var actor=person.getEntity().orElse(null);
            if(actor==null || actor.level()!=level || !actor.isAlive() || FoundingTimber.carrying(actor)){return false;}
        }
        return true;
    }

    private static void prepareReturn(CompoundTag data){
        ProspectingEpisodes.beginReturn(data,data.getBoolean("stalled")?"the previous walking retreat stalled"
            :"this episode reached its finite paid-cut or heading bound");
        if(data.getBoolean("stalled")){data.putString("phase",ProspectingEpisodes.RETURN_HOLD);}
    }

    private static void holdReturn(TileEntityRack rack,CompoundTag data,BlockPos feet,int proof,long now){
        if(data.contains("worker")){data.putInt("lastOwner",data.getInt("worker"));}
        data.putString("phase",ProspectingEpisodes.RETURN_HOLD);data.putLong("returnHoldCell",feet.asLong());
        data.putInt("returnHoldProof",proof);data.putLong("returnRetryAt",now+REVIEW_GAP);
        data.remove("worker");data.remove("leaseUntil");data.remove("lastReviewedAt");save(rack,data);
    }

    private static String returnHold(){
        return "bounded founding prospecting holds its walking retreat until actual return geometry or position changes; no new cuts or site are authorized";
    }

    static void releaseUnpaid(TileEntityRack rack){
        var data=rack.getPersistentData().getCompound(RECEIPT);
        // An accepted no-cut return is independent of whether the input just
        // reached the Hall. Its actual settlement must be observed first.
        if(ProspectingEpisodes.RETURNING.equals(data.getString("phase"))){return;}
        if(rack.getLevel() instanceof ServerLevel level){
            var colony=com.minecolonies.api.colony.IColonyManager.getInstance().getColonyByPosFromWorld(level,rack.getBlockPos());
            var person=colony==null?null:colony.getCitizenManager().getCivilian(data.getInt("worker"));
            if(person!=null && (person.getEntity().isEmpty() || person.getEntity().filter(FoundingTimber::carrying).isPresent())){return;}
        }
        data.remove("worker");data.remove("leaseUntil");data.remove("lastReviewedAt");save(rack,data);
    }

    static boolean validCut(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen worker,Cut cut){
        var feet=WorkstationWalk.standingCell(level,worker);
        // The existing exact walk can finish just across a cell boundary. If
        // that is the next crown, mining its support really lowers the actor by
        // one cell. Prove that actual landing, as ordinary quarry mining does.
        var after=feet.below().equals(cut.block())?cut.block():feet;
        if(!current(level,worker,hall.getID()) || !eligibleForUnpaidWork(colony,level,hall,worker)
            || !WorkstationWalk.entityActive(level,cut.stand()) || !WorkstationWalk.entityActive(level,cut.block())
            || FoundingTimber.carrying(worker) && (!spoilTerrain(cut.expected()) || !batchCurrent(colony,level,hall,rack,worker))
            || worker.position().distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(cut.stand()))>=.4 || !worker.onGround()
            || level.getBlockState(cut.block())!=cut.expected() || !permitted(colony,level,hall,cut.block())
            || !terrain(level,cut.block()) || !FoundingQuarryAccess.inMiningReach(level,worker,cut.block())
            || !cut.proof().hall().equals(hall.getID()) || !cut.proof().removed().equals(List.of(cut.block()))
            || !cut.proof().steps().getFirst().equals(after) || !cut.proof().validActive(colony,level)){return false;}
        var data=rack.getPersistentData().getCompound(RECEIPT);
        if(!ProspectingEpisodes.ACTIVE.equals(data.getString("phase")) || ProspectingEpisodes.invalid(data,hall.getID())!=null
            || !HutRecipeProcurement.prospectingDemandCurrent(colony,level,hall,rack)
            || data.getBoolean("replan") || data.getInt("cuts")>=MAX_CUTS || data.getInt("heading")>=MAX_HEADINGS
            || !cut.stand().equals(stand(data,data.getInt("segment")))){return false;}
        var tool=FoundingTimber.ironMiningTool(worker);
        if(tool.isEmpty() || cut.expected().requiresCorrectToolForDrops() && !tool.isCorrectToolForDrops(cut.expected())){return false;}
        if(visibleFaces(cut.stand()).contains(cut.block()) && cut.expected().is(BlockTags.IRON_ORES)){return true;}
        if(data.getInt("segment")>=MAX_SEGMENTS){return false;}
        var next=stand(data,data.getInt("segment")+1);
        int max=next.getY()<cut.stand().getY()?2:1;
        for(int height=max;height>=0;height--){
            var at=next.above(height);
            if(HousingCommutes.headroom(level,at)){continue;}
            return at.equals(cut.block()) && (height!=0
                || FoundingQuarryAccess.afterRemovalToActiveStand(colony,level,hall,worker,at,next)!=null);
        }
        return false;
    }

    static boolean current(ServerLevel level,AbstractEntityCitizen worker,BlockPos home){
        var person=worker.getCitizenData();
        var colony=person==null?null:person.getColony();
        var hall=colony==null?null:colony.getServerBuildingManager().getTownHall();
        if(hall==null || !hall.getID().equals(home) || !level.isLoaded(home)
            || !(level.getBlockEntity(home) instanceof TileEntityRack rack)){return false;}
        var data=rack.getPersistentData().getCompound(RECEIPT);
        long now=level.getGameTime(),expires=data.getLong("leaseUntil");
        boolean returning=ProspectingEpisodes.RETURNING.equals(data.getString("phase"));
        if((!returning && (exhausted(data) || ProspectingEpisodes.SETTLED.equals(data.getString("phase"))
            || ProspectingEpisodes.RETURN_HOLD.equals(data.getString("phase"))))
            || data.getInt("worker")!=person.getId() || expires<now || expires-now>LEASE){return false;}
        return eligible(colony,level,hall,worker)
            && (returning || HutRecipeProcurement.prospectingDemandCurrent(colony,level,hall,rack));
    }

   static long unpaidArrivalLease(ServerLevel level, AbstractEntityCitizen worker, BlockPos home, BlockPos target) {
      if (target != null
         && current(level, worker, home)
         && !FoundingTimber.carrying(worker)
         && !HutRecipeProcurement.onDelivery(worker)
         && WorkstationWalk.activeDryFooting(level, worker)
         && WorkstationWalk.entityActive(level, target)
         && !(worker.position().distanceToSqr(Vec3.atBottomCenterOf(target)) >= 0.4)) {
         IColony colony = worker.getCitizenData().getColony();
         ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
         if (!(level.getBlockEntity(home) instanceof TileEntityRack rack)) {
            return 0L;
         } else {
            CompoundTag var9 = rack.getPersistentData().getCompound("colonyautopilot:founding_iron_prospect");
            if ("active".equals(var9.getString("phase")) && var9.contains("entrance")) {
               BlockPos expected = var9.getBoolean("replan") ? BlockPos.of(var9.getLong("entrance")) : stand(var9, var9.getInt("segment"));
               return target.equals(expected) && permitted(colony, level, hall, target) ? var9.getLong("leaseUntil") : 0L;
            } else {
               return 0L;
            }
         }
      } else {
         return 0L;
      }
   }

    private static AbstractEntityCitizen owner(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,
        CompoundTag data,AbstractEntityCitizen offered){
        long now=level.getGameTime();
        var person=colony.getCitizenManager().getCivilian(data.getInt("worker"));
        var prior=person==null?null:person.getEntity().orElse(null);
        if(prior!=null && prior.isAlive() && prior.level()==level){
            if(FoundingTimber.carrying(prior)){
                return eligible(colony,level,hall,prior)?prior:null;
            }
            if(current(level,prior,hall.getID()) && eligibleForUnpaidWork(colony,level,hall,prior) && !otherErrand(level,prior)){
                data.putLong("lastReviewedAt",now);save(rack,data);return prior;
            }
            long expires=data.getLong("leaseUntil"),reviewed=data.getLong("lastReviewedAt");
            boolean observedExpiry=data.contains("leaseUntil") && data.contains("lastReviewedAt")
                && reviewed<=now && now-reviewed<=REVIEW_GAP
                && reviewed>=expires-REVIEW_GAP && reviewed<=expires+REVIEW_GAP;
            if(expires<now && observedExpiry && eligibleForUnpaidWork(colony,level,hall,prior) && !otherErrand(level,prior)){
                // One nonprogressing leg may retreat to the entrance. If that
                // retreat also cannot move, release the worker with an honest
                // finite hold instead of renewing an idle lease forever.
                if(data.getBoolean("replan")){data.putBoolean("stalled",true);}
                else{data.putBoolean("replan",true);data.putString("lastHold","the previous heading made no physical progress within its lease");}
            }
        }
        // Native rest, paid cargo, urgent food or disabled growth can leave a
        // long review gap. Reacquire the same paid geometry without spending
        // a heading; only a continuously observed active timeout retires it.
        data.remove("worker");data.remove("leaseUntil");data.remove("lastReviewedAt");
        boolean available=eligibleForUnpaidWork(colony,level,hall,offered) && !otherErrand(level,offered);
        if(available){data.putLong("lastReviewedAt",now);}
        save(rack,data);
        return available?offered:null;
    }

   private static boolean otherErrand(ServerLevel level, AbstractEntityCitizen worker) {
      return HutRecipeProcurement.onDelivery(worker)
         || FoundingFood.ownsMealMovement(worker)
         || FoundingGrain.holdsNewWork(level, worker)
         || FoundingFood.hasWoolErrand(worker, level.getGameTime())
         || FoundingFood.hasHerdErrand(worker, level.getGameTime())
         || FoundingFood.hasSupplyErrand(worker, level.getGameTime())
         || FoundingFood.hasHarvestErrand(worker, level.getGameTime());
   }

    private static boolean eligibleForUnpaidWork(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen worker){
        return eligible(colony,level,hall,worker) && WorkstationWalk.entityActive(level,worker.blockPosition());
    }

    private static boolean eligible(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen worker){
        var person=worker==null?null:worker.getCitizenData();
        return person!=null && person.getColony()==colony && worker.level()==level && worker.isAlive()
            && !person.isChild() && !person.isPaused() && !person.isAsleep() && !FoundingFood.nativeResting(worker)
            && person.getSaturation()>=8 && worker.getHealth()>=worker.getMaxHealth()*.8F
            && worker.getTarget()==null && !worker.isPassenger() && FoundingFood.canPrepareFoundingFood(level,person)
            && !WorkforceDirector.protectedEmployment(colony,person) && !CareerDirector.training(person)
            && ProviderMilitary.changeHold(person,com.backwards.colonyautopilot.api.MilitaryApi.CitizenOperation.ECONOMIC_WORK,null,hall.getID())==null
            && !EmergencyDirector.active(colony,EmergencyDirector.Kind.DEFENSE) && !EmergencyDirector.active(colony,EmergencyDirector.Kind.MEDICAL)
            && AutopilotConfig.hutProcurement(colony) && AutopilotConfig.live(colony,AutopilotConfig.GROWTH_ENABLED)
            && GovernorSettings.mode(colony)==GovernorSettings.Mode.AUTO && GovernorSettings.permits(colony,StrategicPolicy.Category.SPENDING)
            && !DashboardSiteSettings.protectedBuilding(colony,hall.getID())
            && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(),Action.BREAK_BLOCKS)
            && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(),Action.PICKUP_ITEM)
            && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(),Action.OPEN_CONTAINER);
    }

    private static void claim(ServerLevel level,TileEntityRack rack,CompoundTag data,AbstractEntityCitizen worker){
        var feet=WorkstationWalk.standingCell(level,worker);
        if(data.getInt("worker")!=worker.getCitizenData().getId() || !data.contains("lastWorkerCell")
            || data.getLong("lastWorkerCell")!=feet.asLong()){
            data.putLong("leaseUntil",level.getGameTime()+LEASE);
        }
        data.putInt("worker",worker.getCitizenData().getId());
        data.putInt("lastOwner",worker.getCitizenData().getId());
        data.putLong("lastWorkerCell",feet.asLong());
        save(rack,data);
    }

    private static boolean exhausted(CompoundTag data){
        return (data.getString("phase").isEmpty() || ProspectingEpisodes.ACTIVE.equals(data.getString("phase")))
            && (data.getInt("cuts")>=MAX_CUTS || data.getInt("heading")>=MAX_HEADINGS || data.getBoolean("stalled"));
    }

    private static boolean walk(ServerLevel level,IColony colony,IBuilding hall,TileEntityRack rack,AbstractEntityCitizen worker,BlockPos stand){
        // All three unpaid callers have just proved an active Hall return. The
        // goal separately checks its actual outbound route and cached cells.
        if(!WorkstationWalk.entityActive(level,worker.blockPosition()) || !WorkstationWalk.entityActive(level,stand)
            || !permitted(colony,level,hall,stand)){return false;}
        if(worker.onGround() && worker.position().distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(stand))<.4){return true;}
        if(!level.getEntitiesOfClass(AbstractEntityCitizen.class,new net.minecraft.world.phys.AABB(stand).expandTowards(0,1,0),
            other->other!=worker && other.isAlive()).isEmpty()){return false;}
        FoundingFood.walkToProspectingWorkStand(level,worker,stand,hall.getID());
        return false;
    }

    private static String workReturnHold(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,
        CompoundTag data,BlockPos stand){
        if(FoundingQuarryAccess.fromActiveStand(colony,level,hall,stand)!=null){return null;}
        if(!WorkstationWalk.entityActive(level,stand) || FoundingQuarryAccess.fromStand(colony,level,hall,stand)!=null){
            return holdWorkActivity(rack,data,"waiting for active terrain along the prospecting standing cell's walking return");
        }
        return "waiting for the existing prospecting standing cell to have a proved walking return";
    }

    private static String holdWorkActivity(TileEntityRack rack,CompoundTag data,String reason){
        // An inaccessible activity interval is not continuous observed work.
        // Keep its paid geometry without retiring a heading when the lease ages.
        data.remove("lastReviewedAt");save(rack,data);return reason;
    }

    private static BlockPos entrance(IColony colony,ServerLevel level,IBuilding hall,CompoundTag data){
        long now=level.getGameTime();var home=hall.getID();
        if(data.getLongArray("admittedCells").length>=ProspectingEpisodes.MAX_CELLS){
            data.putString("surveyHold","bounded founding prospecting used every cell in its finite local survey; other regions remain unexamined");return null;
        }
        if(data.getLong("surveyRetryAt")>now && data.getLong("surveyRetryAt")-now<=SURVEY_RETRY){return null;}
        var cells=ProspectingEpisodes.cells(home);
        int cell=data.getInt("surveyCell"),column=data.getInt("surveyColumn"),checked=0;
        if(cell<0 || cell>=cells.size() || column<0 || column>=256){cell=0;column=0;}
        while(cell<cells.size() && checked<SURFACE_CHECKS){
            var tile=cells.get(cell);boolean used=false;
            for(long admitted:data.getLongArray("admittedCells")){if(admitted==tile.key()){used=true;break;}}
            if(used || !level.hasChunk(tile.x(),tile.z())){cell++;column=0;checked++;continue;}
            var positions=ProspectingEpisodes.columns(tile);
            var flat=positions.get(column++);checked++;
            if(column>=positions.size()){cell++;column=0;}
            data.putInt("surveyCell",cell);data.putInt("surveyColumn",column);
            int top=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,flat.getX(),flat.getZ());
            var at=new BlockPos(flat.getX(),top,flat.getZ());
            if(!WorkstationWalk.entityActive(level,at) || at.distSqr(home)<36 || !ProspectingEpisodes.available(data,at) || !WorkstationWalk.standable(level,at)
                || !permitted(colony,level,hall,at) || !permitted(colony,level,hall,at.below()) || !terrain(level,at.below())){continue;}
            // At most one bounded route search per survey review. A null proof
            // defers this column until a later sweep; it proves no depletion.
            if(FoundingQuarryAccess.fromActiveStand(colony,level,hall,at)!=null){return at;}
            if(cell>=cells.size()){
                data.putInt("surveyCell",0);data.putInt("surveyColumn",0);data.putLong("surveyRetryAt",now+SURVEY_RETRY);
            }
            data.putString("surveyHold","bounded founding prospecting is surveying other loaded surface columns; this return proof is incomplete");return null;
        }
        if(cell>=cells.size()){
            cell=0;column=0;data.putLong("surveyRetryAt",now+SURVEY_RETRY);
            data.putString("surveyHold","bounded founding prospecting found no new spaced, loaded, permitted surface site with a proved return in this local sweep; unexamined underground remains");
        }else{data.putString("surveyHold","bounded founding prospecting is checking the next permitted surface columns for a distinct paid episode");}
        data.putInt("surveyCell",cell);data.putInt("surveyColumn",column);
        return null;
    }

    static java.util.Set<BlockPos> paidStairSupports(IBuilding hall,TileEntityRack rack){
        if(!hall.getID().equals(rack.getBlockPos())){return java.util.Set.of();}
        return FoundingProspectingSupports.opened(rack.getPersistentData().getCompound(RECEIPT),hall.getID());
    }

    static BlockPos stand(CompoundTag data,int segment){
        int heading=data.getInt("heading");
        if(!data.contains("entrance") || heading<0 || heading>=MAX_HEADINGS || segment<0 || segment>MAX_SEGMENTS){return null;}
        var direction=ProspectingEpisodes.direction(data);
        return direction==null?null:BlockPos.of(data.getLong("entrance")).relative(direction,segment).below(Math.min(segment,MAX_DEPTH));
    }

    private static List<BlockPos> visibleFaces(BlockPos stand){
        var faces=new ArrayList<BlockPos>();
        for(var side:Direction.Plane.HORIZONTAL){faces.add(stand.relative(side));faces.add(stand.above().relative(side));}
        faces.add(stand.above(2));
        return faces;
    }

    private static boolean terrain(ServerLevel level,BlockPos at){
        if(!level.isLoaded(at) || level.getBlockEntity(at)!=null){return false;}
        var block=level.getBlockState(at);
        if(!(block.is(Blocks.STONE) || block.is(Blocks.DIORITE) || block.is(Blocks.GRANITE) || block.is(Blocks.ANDESITE)
            || block.is(Blocks.DEEPSLATE) || block.is(Blocks.TUFF) || block.is(Blocks.DIRT) || block.is(Blocks.GRASS_BLOCK)
            || block.is(BlockTags.COAL_ORES) || block.is(BlockTags.IRON_ORES))){return false;}
        for(var side:Direction.values()){
            var neighbor=at.relative(side);
            if(!level.isLoaded(neighbor) || !level.getFluidState(neighbor).isEmpty()){return false;}
        }
        return !(level.getBlockState(at.above()).getBlock() instanceof FallingBlock);
    }

    private static boolean permitted(IColony colony,ServerLevel level,IBuilding hall,BlockPos at){
        if(!level.isLoaded(at) || level.isOutsideBuildHeight(at) || at.distSqr(hall.getID())>RANGE*RANGE
            || !DistrictPlanning.claimedAnchor(colony,level,at) || !level.mayInteract(HutPlacement.owner(colony,level),at)
            || colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(building->building.isInBuilding(at))
            || ProtectedZones.footprintsFor(colony).stream().anyMatch(plot->plot.intersects(at.getX(),at.getZ(),at.getX(),at.getZ()))
            || DashboardSiteSettings.pinnedRoadFootprints(colony).stream().anyMatch(plot->plot.intersects(at.getX(),at.getZ(),at.getX(),at.getZ()))){return false;}
        return ColonyGrounds.get(level).roads(colony.getID()).values().stream().flatMap(List::stream)
            .noneMatch(pos->pos.getX()==at.getX() && pos.getZ()==at.getZ());
    }

    private static String replan(TileEntityRack rack,CompoundTag data,String reason){
        data.putBoolean("replan",true);data.putString("lastHold",reason);save(rack,data);
        return reason+"; a different fixed heading requires walking back to the same entrance";
    }

    private static void save(TileEntityRack rack,CompoundTag data){rack.getPersistentData().put(RECEIPT,data);rack.setChanged();}

   private record Clearance(FoundingProspecting.Cut cut, String hold, boolean replan, boolean inactive) {
        Clearance(Cut cut,String hold,boolean replan){this(cut,hold,replan,false);}
   }

   record Cut(BlockPos block, BlockPos stand, BlockState expected, FoundingQuarryAccess.Proof proof) {
   }
}
