package fixture;

import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameRules;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Run only against a copy of a previous Town Hall acceptance world. */
@GameTestHolder("colonyautopilot_settlement_resume")
@PrefixGameTestTemplate(false)
public final class SettlementResumeGameTest {
    private static long savedTime=-1;

    static void restoreSavedClock(net.neoforged.neoforge.event.server.ServerStartedEvent event){
        if(!"colonyautopilot_settlement_resume".equals(System.getProperty("neoforge.enabledGameTestNamespaces"))){return;}
        var snapshot=java.nio.file.Path.of("founding-resume-level.dat");
        try{
            var data=net.minecraft.nbt.NbtIo.readCompressed(snapshot,net.minecraft.nbt.NbtAccounter.create(32L*1024*1024)).getCompound("Data");
            NaturalWorldBootstrap.requireMatchingSavedWorld(data);
            if(!data.contains("Time") || !data.contains("DayTime")){throw new IllegalStateException("Disposable copy is missing its saved clock");}
            savedTime=data.getLong("Time");
            var world=event.getServer().getWorldData().overworldData();
            world.setGameTime(savedTime);
            world.setDayTime(data.getLong("DayTime"));
            com.mojang.logging.LogUtils.getLogger().info("Restored original disposable colony clock at tick {}",savedTime);
        }catch(java.io.IOException e){throw new IllegalStateException("Cannot read the disposable colony's original clock",e);}
    }

    @GameTest(template="colony",timeoutTicks=2880500)
    public static void existingFoundingColonyResumesItsActiveConstruction(GameTestHelper test){
        if(Boolean.getBoolean("colonyautopilot.fixture.naturalReadinessReplay")){
            NaturalTerrainFoundingGameTest.resumeReadiness(test,savedTime);
            return;
        }
        if(NaturalWorldBootstrap.economyIsolated()){
            NaturalRegistryObservation.assertAndRecord(test);
        }
        var level=test.getLevel();
        final boolean readinessDayForty=Boolean.getBoolean("colonyautopilot.fixture.readinessDayForty");
        test.assertTrue(savedTime>=0 && level.getGameTime()>=savedTime,"The replay must retain the source world's clock for jobs and delivery timeouts");
        var colony=IColonyManager.getInstance().getAllColonies().stream()
            .filter(c->c.getWorld()==level && c.getName().equals("Founding acceptance"))
            .map(Colony.class::cast).findFirst().orElseThrow(()->new IllegalStateException("Missing saved founding colony"));
        var hall=colony.getServerBuildingManager().getTownHall();
        test.assertTrue(hall!=null && colony.getServerBuildingManager().getBuildings().values().stream()
            .anyMatch(b->b instanceof BuildingBuilder),"Copy must contain the original Hall and registered Builder");
        // A completed project can leave the saved queue empty while procurement funds
        // the next hut. Continue observing the real planner in either state; the full
        // research and specialist-production acceptance below remains unchanged.
        var pos=hall.getID();
        // GameTest teardown clears forced chunks. The copied colony can be far from the new test structure.
        for(int x=(pos.getX()-48)>>4;x<=(pos.getX()+48)>>4;x++){
            for(int z=(pos.getZ()-48)>>4;z<=(pos.getZ()+48)>>4;z++){level.setChunkForced(x,z,true);}
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(colony.getPermissions().getOwner(),colony.getPermissions().getOwnerName()));
        owner.setPos(pos.getX()+0.5,pos.getY(),pos.getZ()+0.5);
        owner.setInvulnerable(true);
        level.addNewPlayer(owner);
        level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(3,level.getServer());
        boolean strictMovement=Boolean.getBoolean("colonyautopilot.fixture.foundingNoTeleport");
        final var growth=readinessDayForty?new NaturalGrowthObservation(test,colony,savedTime):null;
        var movement=FoundingMovementAudit.start(test,colony,strictMovement);
        if(strictMovement){
            // Keep the periodic checkpoint in the audit's single scheduling chain.
            movement.onObservedTick(observed->{
                if(growth!=null){growth.observe();}
                if(level.getGameTime()%200==0){diagnosticCheckpoint(test,colony,observed,false);}
            });
        }
        test.succeedWhen(()->{
            colony.getPackageManager().getCloseSubscribers().add(owner);
            test.assertTrue(level.getGameTime()%200==0,"Waiting for the next settlement observation");
            test.assertTrue(level.isPositionEntityTicking(pos),"Reloaded Town Hall chunk must tick citizens");
            if(growth!=null){growth.observe();}
            if(Boolean.getBoolean("colonyautopilot.fixture.supplyAudit") && level.getGameTime()%400==0){
                supplyDiagnostic(level,colony,hall);
            }
            if(level.getGameTime()%24000==0){
                if(readinessDayForty){EarlyReadinessFoundingGameTest.progressDayForty(test,colony,savedTime);growth.report();}
                var citizens=colony.getCitizenManager().getCitizens().stream().limit(8).flatMap(c->c.getEntity().stream())
                    .map(e->"#"+e.getCitizenData().getId()+" "+Math.round(e.getCitizenData().getSaturation())+" at "+e.blockPosition().toShortString()
                        +" job "+(e.getCitizenData().getJob() instanceof com.minecolonies.core.colony.jobs.JobMiner miner && miner.getWorkerAI()!=null
                            ? miner.getWorkerAI().getState():e.getCitizenData().getJob() instanceof com.minecolonies.core.colony.jobs.JobLumberjack forester && forester.getWorkerAI()!=null
                            ? forester.getWorkerAI().getState():e.getCitizenData().getJob() instanceof com.minecolonies.core.colony.jobs.JobBuilder builder && builder.getWorkerAI()!=null
                            ? builder.getWorkerAI().getState():e.getCitizenData().getJob() instanceof com.minecolonies.core.colony.jobs.JobFarmer farmer && farmer.getWorkerAI()!=null
                            ? farmer.getWorkerAI().getState():e.getCitizenData().getJob()==null?"unassigned":e.getCitizenData().getJob().getClass().getSimpleName())
                        +" navigation="+e.getNavigation().getTargetPos()+" done="+e.getNavigation().isDone()
                        +" running "+e.goalSelector.getAvailableGoals().stream().filter(goal->goal.isRunning()).map(g->g.getGoal().getClass().getSimpleName().equals("ForageTrip")?g.getGoal().toString():g.getGoal().getClass().getSimpleName()).toList()).toList();
                var tile=level.getBlockEntity(pos);
                var meal=tile==null?"unloaded":tile.getPersistentData().getString("colonyautopilot:forage_status");
                var supplies=com.backwards.colonyautopilot.GrowthDirector.planningStatus(colony).stream()
                    .filter(line->line.startsWith("First Builder supplies") || line.startsWith("Worker #") || line.startsWith("Farm field") || line.startsWith("Hut item")).limit(8).toList();
                var shortages=colony.getServerBuildingManager().getBuildings().values().stream()
                    .filter(BuildingBuilder.class::isInstance).map(BuildingBuilder.class::cast)
                    .flatMap(builder->builder.getNeededResources().values().stream())
                    .filter(line->line.getAmount()>line.getAvailable()+line.getAmountInDelivery())
                    .map(line->line.getItemStack().getHoverName().getString()+" "+line.getAvailable()+"/"+line.getAmount()
                        +" ("+line.getAmountInDelivery()+" in delivery)").sorted().limit(16).toList();
                var stock=colony.getServerBuildingManager().getBuildings().values().stream().filter(BuildingBuilder.class::isInstance)
                    .map(BuildingBuilder.class::cast).map(builder->{
                        if(!(level.getBlockEntity(builder.getID()) instanceof com.minecolonies.core.tileentities.TileEntityRack rack)){return "unloaded";}
                        var keep=new java.util.ArrayList<com.minecolonies.api.crafting.ItemStorage>();
                        int present=0,exportable=0;
                        for(int i=0;i<rack.getInventory().getSlots();i++){
                            var stack=rack.getInventory().getStackInSlot(i);
                            if(stack.is(net.minecraft.world.item.Items.COBBLESTONE)){
                                present+=stack.getCount();
                                exportable+=com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman.workerRequiresItem(builder,stack,keep);
                            }
                        }
                        return present+" cobblestone in Builder anchor, "+exportable+" available under courier rules";
                    }).toList();
                com.mojang.logging.LogUtils.getLogger().info("Disposable founding day {}: {}; {}; {}; builder shortages {}; {}",
                    level.getGameTime()/24000,meal,citizens,supplies,shortages,stock);
                com.mojang.logging.LogUtils.getLogger().info("Disposable planning: {}",
                    com.backwards.colonyautopilot.GrowthDirector.planningStatus(colony).stream()
                        .filter(line->line.contains("goal") || line.contains("Goal") || line.contains("blocked")
                            || line.contains("Tavern") || line.contains("specialist") || line.contains("research"))
                        .limit(20).toList());
                com.mojang.logging.LogUtils.getLogger().info("Native pending supplies: {}",
                    colony.getServerBuildingManager().getBuildings().values().stream().flatMap(building->
                        building.getOpenRequestsByRequestableType().values().stream().flatMap(java.util.Collection::stream)
                            .distinct().map(colony.getRequestManager()::getRequestForToken).filter(java.util.Objects::nonNull)
                            .map(request->building.getBuildingType().getBuildingBlock()+" "+request.getState()+" "+request.getRequest().getClass().getSimpleName()
                                +" "+request.getDisplayStacks().stream().limit(4).map(stack->stack.getCount()+"x"+net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem())).toList()))
                        .limit(20).toList());
                com.mojang.logging.LogUtils.getLogger().info("Native research in progress: {}",
                    colony.getResearchManager().getResearchTree().getResearchInProgress().stream()
                        .map(study->study.getId()+" progress="+study.getProgress()).toList());
                var herd=level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class,new net.minecraft.world.phys.AABB(pos).inflate(48,12,48));
                var carriers=colony.getCitizenManager().getCitizens().stream().map(c->{
                    var bag=c.getInventory();
                    int wheat=0,leather=0;
                    for(int i=0;i<bag.getSlots();i++){
                        var stack=bag.getStackInSlot(i);
                        if(stack.is(net.minecraft.world.item.Items.WHEAT)){wheat+=stack.getCount();}
                        if(stack.is(net.minecraft.world.item.Items.LEATHER)){leather+=stack.getCount();}
                    }
                    return "#"+c.getId()+" wheat="+wheat+" leather="+leather;
                }).toList();
                com.mojang.logging.LogUtils.getLogger().info("Founding progression: huts {}; cattle {}; citizens {}",
                    colony.getServerBuildingManager().getBuildings().values().stream().map(b->b.getBuildingType().getBuildingBlock()+"="+b.getBuildingLevel()).sorted().toList(),
                    herd.stream().map(c->c.blockPosition().subtract(pos).toShortString()+" age="+c.getAge()+" love="+c.getInLoveTime()+" raised="+
                        c.getPersistentData().contains("colonyautopilot:founding_calf")+" goals="+
                        c.goalSelector.getAvailableGoals().stream().filter(g->g.isRunning()).map(g->g.getGoal().getClass().getSimpleName()).toList()
                        +" navigating="+!c.getNavigation().isDone()).toList(),carriers);
                var hallStock=hall.getItemHandlerCap();
                com.mojang.logging.LogUtils.getLogger().info("Native farming: Hall storage bread={} wheat={}; native land tilled={} crops harvested={}; {}",
                    inventoryCount(hallStock,net.minecraft.world.item.Items.BREAD),inventoryCount(hallStock,net.minecraft.world.item.Items.WHEAT),
                    colony.getStatisticsManager().getStatTotal(com.minecolonies.api.util.constant.StatisticsConstants.LAND_TILLED),
                    colony.getStatisticsManager().getStatTotal(com.minecolonies.api.util.constant.StatisticsConstants.CROPS_HARVESTED),
                    colony.getServerBuildingManager().getBuildings().values().stream()
                        .filter(com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer.class::isInstance)
                        .map(com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer.class::cast)
                        .limit(8).map(farm->farmDiagnostic(level,farm)).toList());
            }
            if(readinessDayForty){
                EarlyReadinessFoundingGameTest.checkDayForty(test,colony,savedTime,false);
                growth.requireAdditionalAdult();
                growth.report();
            }
            else {TownHallFoundingGameTest.settlementReady(test,colony,false);}
            movement.finish();
        });
        int days=Integer.getInteger("colonyautopilot.fixture.replayDays",20);
        test.assertTrue(days>=1 && days<=120,"The disposable replay must run for 1 to 120 days");
        final long remaining=readinessDayForty?960000L-level.getGameTime():24000L*days;
        test.assertTrue(remaining>0,"A day-40 replay must begin before absolute world tick 960000");
        final long budget=readinessDayForty?remaining:24000L*days;
        com.mojang.logging.LogUtils.getLogger().info("SETTLEMENT_REPLAY sourceTime={} observationStart={} budget={} readinessDayForty={} absoluteDeadline={}",
            savedTime,level.getGameTime(),budget,readinessDayForty,readinessDayForty?960000L:level.getGameTime()+budget);
        test.runAfterDelay(budget,()->{
            movement.finish();
            if(readinessDayForty){
                growth.report();
                EarlyReadinessFoundingGameTest.checkDayForty(test,colony,savedTime,true);
                growth.requireAdditionalAdult();
                test.succeed();
            }
            else {TownHallFoundingGameTest.settlementReady(test,colony,true);}
        });
        if(!strictMovement){test.runAfterDelay(200,()->diagnosticCheckpoint(test,colony,movement,true));}
    }

    /** Opt-in observation only: never invoke a planner, gathering action, crafting action or movement command. */
    static void supplyDiagnostic(net.minecraft.server.level.ServerLevel level,Colony colony,
                                         com.minecolonies.api.colony.buildings.IBuilding hall){
        try{
            var procurement=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
            var colonyType=com.minecolonies.api.colony.IColony.class;
            var levelType=net.minecraft.server.level.ServerLevel.class;
            var positionType=net.minecraft.core.BlockPos.class;
            var workers=auditMethod(procurement,"workers",colonyType,levelType,com.backwards.colonyautopilot.api.AddonApi.Region.class);
            var available=(java.util.List<?>)workers.invoke(null,colony,level,null);
            var zones=auditMethod(Class.forName("com.backwards.colonyautopilot.ProtectedZones"),"savedBoxes",levelType,int.class)
                .invoke(null,level,colony.getID());
            var allowed=auditMethod(procurement,"allowed",colonyType,levelType,positionType,
                com.backwards.colonyautopilot.api.AddonApi.Region.class,java.util.List.class);
            var shield=auditMethod(Class.forName("com.backwards.colonyautopilot.DashboardSiteSettings"),"protectedBuilding",colonyType,positionType);
            var timber=Class.forName("com.backwards.colonyautopilot.FoundingTimber");
            var harvestStand=auditMethod(timber,"hasHarvestStand",levelType,positionType);
            var economy=auditField(procurement,"economy").get(null);
            Object outcome="economy not initialized";
            if(economy!=null){
                var key=auditMethod(com.backwards.colonyautopilot.ColonyAutopilot.class,"colonyKey",colonyType).invoke(null,colony);
                outcome=((java.util.Map<?,?>)auditField(economy.getClass(),"foundingActivity").get(economy)).get(key);
            }
            var hallTile=level.isLoaded(hall.getID())?level.getBlockEntity(hall.getID()):null;
            var hallStock=hallTile instanceof com.minecolonies.core.tileentities.TileEntityRack rack? rack.getInventory():null;
            var hallData=hallTile==null?new net.minecraft.nbt.CompoundTag():hallTile.getPersistentData();
            com.mojang.logging.LogUtils.getLogger().info("[SUPPLY AUDIT] tick={} dayTime={} latest outcome={} Hall={} bill cursor={} forage turn={} next food={} last food={}",
                level.getGameTime(),level.getDayTime(),outcome,auditWoodAndMeals(hallStock),hallData.getInt("colonyautopilot:bill_cursor"),
                hallData.getBoolean("colonyautopilot:founding_supplies_turn"),hallData.getLong("colonyautopilot:next_forage"),
                hallData.getString("colonyautopilot:forage_status"));
            for(var building:colony.getServerBuildingManager().getBuildings().values().stream()
                .filter(BuildingBuilder.class::isInstance).map(BuildingBuilder.class::cast).limit(4).toList()){
                var bill=building.getNeededResources().values().stream().limit(16).map(line->{
                    var wanted=line.getItemStack();
                    int held=building.getAllAssignedCitizen().stream().mapToInt(c->inventoryCount(c.getInventory(),wanted.getItem())).sum();
                    return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(wanted.getItem())+" amount="+line.getAmount()
                        +" available="+line.getAvailable()+" inDelivery="+line.getAmountInDelivery()+" workerHeld="+held;
                }).toList();
                for(var citizen:building.getAllAssignedCitizen().stream().limit(4).toList()){
                    var actor=citizen.getEntity().orElse(null);
                    if(actor==null){continue;}
                    Object jobState=citizen.getJob() instanceof com.minecolonies.core.colony.jobs.JobBuilder job && job.getWorkerAI()!=null
                        ?job.getWorkerAI().getState():"none";
                    var goals=new java.util.ArrayList<String>();
                    for(var wrapped:actor.goalSelector.getAvailableGoals()){
                        var goal=wrapped.getGoal();
                        if(!goal.getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")){continue;}
                        var target=(net.minecraft.core.BlockPos)auditField(goal.getClass(),"bush").get(goal);
                        var raw=auditField(goal.getClass(),"raw").get(goal);
                        Object stand=raw==null || target==null?"not raw":!level.isLoaded(target)?"unloaded":harvestStand.invoke(null,level,target);
                        goals.add(goal+" running="+wrapped.isRunning()+" nativeHarvestStand="+stand
                            +" targetState="+(target==null?"none":level.isLoaded(target)?level.getBlockState(target):"unloaded")
                            +" store="+auditField(goal.getClass(),"hallPos").get(goal)+" wanted="+auditField(goal.getClass(),"wanted").get(goal));
                    }
                    var routes=(java.util.Map<?,?>)auditField(Class.forName("com.backwards.colonyautopilot.WorkstationWalk"),"routes").get(null);
                    var route=routes.get(actor);
                    String walking="none";
                    if(route!=null){
                        var steps=(java.util.ArrayDeque<?>)auditField(route.getClass(),"steps").get(route);
                        walking="target="+auditField(route.getClass(),"target").get(route)+" remainingSteps="+steps.size()+" next="+steps.peekFirst()
                            +" expires="+auditField(route.getClass(),"expires").get(route);
                    }
                    var rawTrip=actor.getPersistentData().getCompound("colonyautopilot:founding_trip");
                    com.mojang.logging.LogUtils.getLogger().info("[SUPPLY AUDIT] Builder #{} at={} nativeCitizenAI={} nativeJob={} candidateWorker={} ownBillStateGate={} saturation={} paused={} asleep={} health={}/{} navigation={} done={} route={} goals={} carried={} rawTrip={} lastFoodTurn={} bill={}",
                        citizen.getId(),actor.position(),actor instanceof com.minecolonies.core.entity.citizen.EntityCitizen nativeCitizen?nativeCitizen.getCitizenAI().getState():"unknown",
                        jobState,available.contains(actor),building.hasWorkOrder() && citizen.getSaturation()>=10
                            && jobState==com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.NEEDS_ITEM,
                        citizen.getSaturation(),citizen.isPaused(),citizen.isAsleep(),actor.getHealth(),actor.getMaxHealth(),
                        actor.getNavigation().getTargetPos(),actor.getNavigation().isDone(),walking,goals,auditWoodAndMeals(citizen.getInventory()),
                        rawTrip,actor.getPersistentData().getLong("colonyautopilot:last_forage_turn"),bill);
                }
            }
            for(var citizen:colony.getCitizenManager().getCitizens().stream()
                .filter(c->c.getJob() instanceof com.minecolonies.core.colony.jobs.JobMiner).limit(4).toList()){
                var actor=citizen.getEntity().orElse(null);
                if(actor==null){continue;}
                var goals=new java.util.ArrayList<String>();
                for(var wrapped:actor.goalSelector.getAvailableGoals()){
                    var goal=wrapped.getGoal();
                    if(!goal.getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")){continue;}
                    var request=(com.minecolonies.api.colony.requestsystem.request.IRequest<?>)auditField(goal.getClass(),"ownTool").get(goal);
                    goals.add(goal+" running="+wrapped.isRunning()+" ownTool="+(request==null?"none":request.getId()+" "+request.getState())
                        +" exact="+auditField(goal.getClass(),"exact").get(goal));
                }
                com.mojang.logging.LogUtils.getLogger().info("[SUPPLY AUDIT] Miner #{} pos={} sat={} asleep={} nativeAI={} job={} candidate={} goals={} Hall cobble={} sticks={} stonePick={} carried cobble={} stonePick={}",
                    citizen.getId(),actor.position(),citizen.getSaturation(),citizen.isAsleep(),
                    actor instanceof com.minecolonies.core.entity.citizen.EntityCitizen nativeCitizen?nativeCitizen.getCitizenAI().getState():"unknown",
                    ((com.minecolonies.core.colony.jobs.JobMiner)citizen.getJob()).getWorkerAI().getState(),available.contains(actor),goals,
                    inventoryCount(hallStock,net.minecraft.world.item.Items.COBBLESTONE),inventoryCount(hallStock,net.minecraft.world.item.Items.STICK),
                    inventoryCount(hallStock,net.minecraft.world.item.Items.STONE_PICKAXE),inventoryCount(citizen.getInventory(),net.minecraft.world.item.Items.COBBLESTONE),
                    inventoryCount(citizen.getInventory(),net.minecraft.world.item.Items.STONE_PICKAXE));
            }
            if(level.getGameTime()%2400==0){
                com.mojang.logging.LogUtils.getLogger().info("[SUPPLY AUDIT] Food movement owners={}",colony.getCitizenManager().getCitizens().stream().limit(16)
                    .flatMap(person->person.getEntity().stream()).map(actor->"#"+actor.getCitizenData().getId()+" sat="+actor.getCitizenData().getSaturation()
                        +" pos="+actor.position()+" asleep="+actor.getCitizenData().isAsleep()+" nativeAI="+
                        (actor instanceof com.minecolonies.core.entity.citizen.EntityCitizen citizen?citizen.getCitizenAI().getState():"unknown")
                        +" ownsMeal="+com.backwards.colonyautopilot.FoundingFood.ownsMealMovement(actor)+" target="+actor.getNavigation().getTargetPos()
                        +" goals="+actor.goalSelector.getAvailableGoals().stream().filter(g->g.isRunning()).map(g->g.getGoal().toString()).toList()
                        +" lastFoodTurn="+actor.getPersistentData().getLong("colonyautopilot:last_forage_turn")
                        +" inventory="+java.util.stream.IntStream.range(0,Math.min(32,actor.getCitizenData().getInventory().getSlots()))
                            .filter(slot->!actor.getCitizenData().getInventory().getStackInSlot(slot).isEmpty())
                            .mapToObj(slot->slot+":"+actor.getCitizenData().getInventory().getStackInSlot(slot)).toList()).toList());
                var woolClass=Class.forName("com.backwards.colonyautopilot.FoundingWool");
                var blocksShearing=auditMethod(woolClass,"blocksShearing",colonyType,com.minecolonies.api.colony.buildings.IBuilding.class,positionType);
                var claimed=auditMethod(Class.forName("com.backwards.colonyautopilot.DistrictPlanning"),"claimedAnchor",colonyType,levelType,positionType);
                var footprintMethod=auditMethod(Class.forName("com.backwards.colonyautopilot.ProtectedZones"),"footprintsFor",colonyType);
                var footprints=(java.util.List<?>)footprintMethod.invoke(null,colony);
                var sheep=new java.util.ArrayList<String>();
                for(var animal:level.getEntitiesOfClass(net.minecraft.world.entity.animal.Sheep.class,new net.minecraft.world.phys.AABB(hall.getID()).inflate(48,12,48))){
                    var at=animal.blockPosition();
                    var blocks=new java.util.ArrayList<String>();
                    for(var hut:colony.getServerBuildingManager().getBuildings().values()){
                        if((boolean)blocksShearing.invoke(null,colony,hut,at)){blocks.add(hut.getBuildingType().getBuildingBlock()+" "+hut.getID().toShortString());}
                    }
                    sheep.add(at.toShortString()+" color="+animal.getColor()+" ready="+animal.readyForShearing()+" named="+animal.hasCustomName()+" leashed="+animal.isLeashed()
                        +" claimed="+claimed.invoke(null,colony,level,at)+" blockingBuildings="+blocks);
                }
                com.mojang.logging.LogUtils.getLogger().info("[SUPPLY AUDIT] Wool sources={} protectedFootprints={} Hall wool={} shears={} candidateWorkers={}",sheep,footprints,
                    inventoryCount(hallStock,net.minecraft.world.item.Items.WHITE_WOOL),inventoryCount(hallStock,net.minecraft.world.item.Items.SHEARS),available);
            }
            for(var supplier:colony.getServerBuildingManager().getBuildings().values().stream()
                .filter(com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack.class::isInstance).limit(4).toList()){
                var kept=new java.util.ArrayList<com.minecolonies.api.crafting.ItemStorage>();
                var locations=java.util.stream.Stream.concat(java.util.stream.Stream.of(supplier.getID()),supplier.getContainers().stream().sorted())
                    .distinct().limit(12).toList();
                var sources=new java.util.ArrayList<String>();
                for(var at:locations){
                    if(!level.isLoaded(at)){sources.add(at.toShortString()+" unloaded");continue;}
                    if(!(level.getBlockEntity(at) instanceof com.minecolonies.core.tileentities.TileEntityRack rack)){sources.add(at.toShortString()+" no native rack");continue;}
                    var inv=rack.getInventory();
                    var logs=new java.util.ArrayList<String>();
                    for(int slot=0;slot<Math.min(inv.getSlots(),4096);slot++){
                        var stack=inv.getStackInSlot(slot);
                        if(stack.isEmpty()){continue;}
                        // The native method mutates only this diagnostic's fresh retained-item list.
                        int exportable=com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman.workerRequiresItem(supplier,stack.copy(),kept);
                        if(!stack.is(net.minecraft.tags.ItemTags.LOGS)){continue;}
                        var sample=inv.extractItem(slot,1,true);
                        var input=net.minecraft.world.item.crafting.CraftingInput.of(1,1,java.util.List.of(stack.copyWithCount(1)));
                        var recipe=level.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING,input,level);
                        var boards=recipe.map(r->r.value().assemble(input,level.registryAccess())).orElse(net.minecraft.world.item.ItemStack.EMPTY);
                        logs.add("slot="+slot+" "+stack+" nativeExportable="+exportable+" simulatedExtraction="+sample
                            +" registeredPlanks="+boards+" recipe="+recipe.map(r->r.id().toString()).orElse("none"));
                    }
                    sources.add(at.toShortString()+" allowed="+allowed.invoke(null,colony,level,at,null,zones)+" logs="+logs);
                }
                com.mojang.logging.LogUtils.getLogger().info("[SUPPLY AUDIT] Forester={} level={} deconstructed={} shield={} sourceAllowed={} registeredContainers={} sources={}",
                    supplier.getID().toShortString(),supplier.getBuildingLevel(),supplier.isDeconstructed(),shield.invoke(null,colony,supplier.getID()),
                    allowed.invoke(null,colony,level,supplier.getID(),null,zones),supplier.getContainers(),sources);
            }
        }catch(ReflectiveOperationException failure){
            com.mojang.logging.LogUtils.getLogger().warn("[SUPPLY AUDIT] Read-only diagnostic failed; simulation and acceptance are unchanged",failure);
        }
    }

    private static java.lang.reflect.Method auditMethod(Class<?> owner,String name,Class<?>... arguments) throws NoSuchMethodException{
        var method=owner.getDeclaredMethod(name,arguments);method.setAccessible(true);return method;
    }

    private static java.lang.reflect.Field auditField(Class<?> owner,String name) throws NoSuchFieldException{
        var field=owner.getDeclaredField(name);field.setAccessible(true);return field;
    }

    private static String auditWoodAndMeals(net.neoforged.neoforge.items.IItemHandler inventory){
        return "spruceLogs="+inventoryCount(inventory,net.minecraft.world.item.Items.SPRUCE_LOG)
            +" sprucePlanks="+inventoryCount(inventory,net.minecraft.world.item.Items.SPRUCE_PLANKS)
            +" spruceStairs="+inventoryCount(inventory,net.minecraft.world.item.Items.SPRUCE_STAIRS)
            +" oakLogs="+inventoryCount(inventory,net.minecraft.world.item.Items.OAK_LOG)
            +" oakPlanks="+inventoryCount(inventory,net.minecraft.world.item.Items.OAK_PLANKS)
            +" bread="+inventoryCount(inventory,net.minecraft.world.item.Items.BREAD)
            +" wheat="+inventoryCount(inventory,net.minecraft.world.item.Items.WHEAT);
    }

    /** Observation only; called at the existing once-per-game-day diagnostic boundary. */
    private static String farmDiagnostic(net.minecraft.server.level.ServerLevel level,
                                         com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer farm){
        var statistics=farm.getModule(com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule.class);
        int wheat=statistics==null?0:statistics.getBuildingStatisticsManager().getStatTotal(
            com.minecolonies.api.util.constant.StatisticsConstants.ITEM_OBTAINED+";"+net.minecraft.world.item.Items.WHEAT.getDescriptionId());
        var module=farm.getModule(com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule.class);
        var fields=module==null?java.util.List.<String>of():module.getOwnedExtensions().stream()
            .filter(com.minecolonies.core.colony.buildingextensions.FarmField.class::isInstance)
            .map(com.minecolonies.core.colony.buildingextensions.FarmField.class::cast)
            .limit(16).map(field->fieldDiagnostic(level,field)).toList();
        return "Farm "+farm.getID().toShortString()+" level="+farm.getBuildingLevel()+" native wheat output="+wheat+" fields="+fields;
    }

    private static String fieldDiagnostic(net.minecraft.server.level.ServerLevel level,
                                          com.minecolonies.core.colony.buildingextensions.FarmField field){
        int north=field.getRadius(net.minecraft.core.Direction.NORTH),east=field.getRadius(net.minecraft.core.Direction.EAST);
        int south=field.getRadius(net.minecraft.core.Direction.SOUTH),west=field.getRadius(net.minecraft.core.Direction.WEST);
        int crops=0,wheat=0,matureWheat=0,farmland=0,moistFarmland=0,unloadedColumns=0;
        // Bound a read-only survey by native maximum radii and the local terrain
        // height range. It never requests missing chunks or changes crop state.
        int max=com.minecolonies.core.colony.buildingextensions.FarmField.MAX_RANGE;
        for(int x=-Math.clamp(west,0,max);x<=Math.clamp(east,0,max);x++){
            for(int z=-Math.clamp(north,0,max);z<=Math.clamp(south,0,max);z++){
                if(x==0 && z==0){continue;}
                var base=field.getPosition().below().offset(x,0,z);
                if(!level.isLoaded(base)){unloadedColumns++;continue;}
                for(int dy=-3;dy<=3;dy++){
                    var soil=base.above(dy);
                    var ground=level.getBlockState(soil);
                    if(ground.is(net.minecraft.world.level.block.Blocks.FARMLAND)){
                        farmland++;
                        if(ground.getValue(net.minecraft.world.level.block.FarmBlock.MOISTURE)>0){moistFarmland++;}
                    }
                    var crop=level.getBlockState(soil.above());
                    if(crop.getBlock() instanceof net.minecraft.world.level.block.CropBlock plant){
                        crops++;
                        if(crop.is(net.minecraft.world.level.block.Blocks.WHEAT)){wheat++;if(plant.isMaxAge(crop)){matureWheat++;}}
                    }
                }
            }
        }
        return field.getPosition().toShortString()+" stage="+field.getFieldStage()+" radii[N,E,S,W]="
            +java.util.List.of(north,east,south,west)+" owner="+field.getBuildingId()
            +" crops="+crops+" wheat="+wheat+" mature wheat="+matureWheat+" farmland="+farmland+" moist farmland="+moistFarmland
            +" unloaded columns="+unloadedColumns+" (footprint +/-3 soil Y)";
    }

    private static int inventoryCount(net.neoforged.neoforge.items.IItemHandler inventory,net.minecraft.world.item.Item item){
        if(inventory==null){return 0;}
        int count=0;
        for(int slot=0;slot<Math.min(inventory.getSlots(),4096);slot++){
            var stack=inventory.getStackInSlot(slot);if(stack.is(item)){count+=stack.getCount();}
        }
        return count;
    }

    private static void diagnosticCheckpoint(GameTestHelper test,Colony colony,FoundingMovementAudit movement,boolean scheduleNext){
        // Development-only: stop an already diagnosed replay with its normal save
        // and an explicit failing acceptance result, rather than kill the server.
        if(java.nio.file.Files.exists(java.nio.file.Path.of("request-diagnostic-checkpoint"))){
            movement.finish();
            TownHallFoundingGameTest.settlementReady(test,colony,true);
            test.fail("Diagnostic checkpoint requested; the acceptance run was interrupted");
            return;
        }
        if(scheduleNext){test.runAfterDelay(200,()->diagnosticCheckpoint(test,colony,movement,true));}
    }
}
