// GPL-3.0. Finite native farming/route controls; not empty-Hall or crop-growth acceptance.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.FoundingFood;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_bank_search")
@PrefixGameTestTemplate(false)
public final class FoundingBankSearchGameTest {
    private static final String PLOTS="colonyautopilot:founding_wheat_plots";
    private static final String HINT="colonyautopilot:founding_bank_hint";
    private static final String DEFERRED="colonyautopilot:founding_bank_deferred";
    private static final String ROUTE="colonyautopilot:founding_grain_route";

    @GameTest(template="colony",batch="founding_bank_paid_first_hoe",timeoutTicks=4200)
    public static void aFarVisibleBankPaysTheFirstHoeAndSeedAfterARealDryWalk(GameTestHelper test)throws Exception {start(test,0);}

    @GameTest(template="colony",batch="founding_bank_pocket_and_resume",timeoutTicks=6500)
    public static void oneWayBankDoesNotStarveALaterBankAndPausedHintsResumeWithoutPaymentLoss(GameTestHelper test)throws Exception {start(test,1);}

    @GameTest(template="colony",batch="founding_bank_registered_return",timeoutTicks=4200)
    public static void anAlreadyArrivedFarPlotWorkerStillReturnsItsActualWheatByTheDryRoute(GameTestHelper test)throws Exception {start(test,2);}

    @GameTest(template="colony",batch="founding_bank_registered_approach",timeoutTicks=4200)
    public static void aRegisteredFarPlotBindsItsActualReturnStandBeforePaidHarvest(GameTestHelper test)throws Exception {start(test,3);}

    @GameTest(template="colony",batch="founding_bank_vegetation",timeoutTicks=4200)
    public static void aSeededFounderClearsRealShortGrassBeforePayingForTheSameBankPlot(GameTestHelper test)throws Exception {start(test,4);}

    @GameTest(template="colony",batch="founding_bank_diagonal_water",timeoutTicks=4200)
    public static void diagonalWaterAtTheNativeBoundaryFundsARealPaidBankPlot(GameTestHelper test)throws Exception {start(test,5);}

    @GameTest(template="colony",batch="founding_bank_raised_water",timeoutTicks=4200)
    public static void realWaterOneBlockAboveTheSoilFundsARealPaidBankPlot(GameTestHelper test)throws Exception {start(test,6);}

    @GameTest(template="colony",batch="founding_bank_distant_water",timeoutTicks=4200)
    public static void waterOutsideTheNativeHorizontalReachCannotSpendTheBankInputs(GameTestHelper test)throws Exception {start(test,7);}

    @GameTest(template="colony",batch="founding_bank_below_water",timeoutTicks=4200)
    public static void waterBelowTheSoilCannotSpendTheBankInputs(GameTestHelper test)throws Exception {start(test,8);}

    private static boolean planting(int kind){return kind<2 || kind>=4;}

    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        TileEntityRack rack,AbstractEntityCitizen actor,BlockPos bank,BlockPos pocket,Map<BlockPos,BlockState> water,int kind){}
    private static final class Progress {
        Vec3 previous;int ticks,pausedAt=-1,seedBeforePlant=-1;double walked;String action="initial";boolean paused,resumed,urgent,pocketDeferred,bankAdmitted,vegetationCleared;
        long endpointAt=-1,proofAt=-1,goalAt=-1;BlockPos admittedStand;int duplicateReviewChecks;
        net.minecraft.nbt.CompoundTag savedHint;
        Progress(AbstractEntityCitizen actor){previous=actor.position();}
    }

    private static void start(GameTestHelper test,int kind)throws Exception {start(test,kind,0);}

    private static void start(GameTestHelper test,int kind,int waited)throws Exception {
        var level=test.getLevel();var center=test.absolutePos(new BlockPos(62000+kind*512,80,10));
        int minX=(center.getX()-48)>>4,maxX=(center.getX()+48)>>4;
        int minZ=(center.getZ()-48)>>4,maxZ=(center.getZ()+48)>>4;
        // Native entity ticking awaits a radius-two FULL neighborhood. This
        // fixture-only preload adds no forced tickets outside the original
        // Hall +/-48 domain and changes no terrain or paid inputs.
        for(int x=minX-2;x<=maxX+2;x++)for(int z=minZ-2;z<=maxZ+2;z++){
            level.getChunk(x,z,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,true);
        }
        int active=0,total=(maxX-minX+1)*(maxZ-minZ+1);
        for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++){
            level.getChunk(x,z);level.setChunkForced(x,z,true);
            if(level.isPositionEntityTicking(new BlockPos(x*16+8,center.getY(),z*16+8))){active++;}
        }
        if(StructurePacks.getStructurePack("Caledonia")==null){
            test.runAfterDelay(5,()->{try{start(test,kind,waited);}catch(Exception failure){throw fail(failure);}});return;
        }
        com.mojang.logging.LogUtils.getLogger().info("[BANK FIXTURE ACTIVITY] kind={} waited={} activeChunks={}/{} fullHaloChunks=2 extraForcedChunks=0",kind,waited,active,total);
        if(active!=total){
            test.assertTrue(waited<100,"The original bank fixture domain must become entity ticking before citizen creation; active="+active+"/"+total);
            test.runAfterDelay(5,()->{try{start(test,kind,waited+5);}catch(Exception failure){throw fail(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"BankFixture"));
        owner.setPos(Vec3.atBottomCenterOf(center));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,center,owner,"Finite native bank control","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
        for(var at:BlockPos.betweenClosed(center.offset(-48,0,-48),center.offset(48,5,48))){level.setBlockAndUpdate(at,Blocks.AIR.defaultBlockState());}
        for(var setting:Map.of("growth.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
            "strategy.enabled","true","strategy.mode","auto","strategy.allowSpending","true","strategy.allowPlacement","false",
            "strategy.allowUpgrades","false","providence.enabled","false","research.autoResearch","false").entrySet()){
            setting(test,colony,setting.getKey(),setting.getValue());
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",0);
        var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
        var rack=(TileEntityRack)level.getBlockEntity(center);clear(rack.getInventory());
        // An existing declared table and one raw log fund the actual first hoe;
        // there are initially no hoes, sticks or planks anywhere in this scene.
        level.setBlockAndUpdate(center.east(),Blocks.CRAFTING_TABLE.defaultBlockState());
        rack.getPersistentData().putLong("colonyautopilot:founding_table",center.east().asLong());
        if(planting(kind)){rack.getInventory().setStackInSlot(0,new ItemStack(Items.OAK_LOG));}
        var water=new LinkedHashMap<BlockPos,BlockState>();
        // A tempting wet shortcut. Its rim excludes every ordinary native
        // hydration column, so it cannot introduce a different local bank.
        for(var at:BlockPos.betweenClosed(center.offset(13,-4,-10),center.offset(28,-1,10))){level.setBlockAndUpdate(at,Blocks.STONE.defaultBlockState());}
        for(var at:BlockPos.betweenClosed(center.offset(18,-3,-5),center.offset(23,-1,5))){
            level.setBlockAndUpdate(at,Blocks.WATER.defaultBlockState());water.put(at.immutable(),level.getBlockState(at));
        }
        // The only connected irrigated soil is beyond the old local square.
        for(var at:BlockPos.betweenClosed(center.offset(31,-1,-8),center.offset(48,-1,12))){level.setBlockAndUpdate(at,Blocks.STONE.defaultBlockState());}
        var bank=center.offset(43,-1,0);level.setBlockAndUpdate(bank,Blocks.GRASS_BLOCK.defaultBlockState());
        var bankWater=switch(kind){
            case 5 -> bank.offset(-4,0,4);
            case 6 -> bank.offset(-3,1,3);
            case 7 -> bank.offset(-5,0,5);
            case 8 -> bank.offset(-3,-1,3);
            default -> bank.east();
        };
        if(kind==6){
            level.setBlockAndUpdate(bankWater.below(),Blocks.STONE.defaultBlockState());
            for(var direction:net.minecraft.core.Direction.Plane.HORIZONTAL){level.setBlockAndUpdate(bankWater.relative(direction),Blocks.STONE.defaultBlockState());}
        }
        level.setBlockAndUpdate(bankWater,Blocks.WATER.defaultBlockState());water.put(bankWater,level.getBlockState(bankWater));
        if(kind>=5){
            var nativeWater=FarmBlock.class.getDeclaredMethod("isNearWater",net.minecraft.world.level.LevelReader.class,BlockPos.class);
            nativeWater.setAccessible(true);
            test.assertTrue((boolean)nativeWater.invoke(null,level,bank)==(kind<7),
                "The pinned native farmland hydration check must independently classify the declared water geometry");
        }
        if(kind==4){level.setBlockAndUpdate(bank.above(),Blocks.SHORT_GRASS.defaultBlockState());}
        test.assertTrue(!hall.isInBuilding(bank) && !hall.isInBuilding(bank.above())
            && IColonyManager.getInstance().getColonyByPosFromWorld(level,bank)==colony
            && Math.abs(bank.getX()-center.getX())>32,
            "The declared farther bank must be claimed and outside both the native Hall footprint and the old local square");
        BlockPos pocket=null;
        if(kind==1){
            for(var at:BlockPos.betweenClosed(center.offset(-3,-6,-23),center.offset(3,-1,-17))){level.setBlockAndUpdate(at,Blocks.STONE.defaultBlockState());}
            for(var at:BlockPos.betweenClosed(center.offset(-1,-4,-21),center.offset(1,2,-19))){level.setBlockAndUpdate(at,Blocks.AIR.defaultBlockState());}
            pocket=center.offset(0,-5,-20);level.setBlockAndUpdate(pocket,Blocks.GRASS_BLOCK.defaultBlockState());
            var trappedWater=pocket.east();level.setBlockAndUpdate(trappedWater,Blocks.WATER.defaultBlockState());water.put(trappedWater,level.getBlockState(trappedWater));
            test.assertTrue(!hall.isInBuilding(pocket) && !hall.isInBuilding(pocket.above())
                && IColonyManager.getInstance().getColonyByPosFromWorld(level,pocket)==colony,
                "The nearer pocket must be eligible claimed soil outside the Hall, so route refusal is the tested boundary");
            test.assertTrue(method("FoundingQuarryAccess","fromStand",IColony.class,ServerLevel.class,IBuilding.class,BlockPos.class)
                .invoke(null,colony,level,hall,pocket.above())==null,"The nearer wet pocket must actually have no dry Hall return");
        }
        test.assertTrue(method("FoundingQuarryAccess","fromStand",IColony.class,ServerLevel.class,IBuilding.class,BlockPos.class)
            .invoke(null,colony,level,hall,bank.above())!=null,"The outer bank must have a genuine unchanged dry Hall return");
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(center.south(2)),true);
        var actor=person.getEntity().orElseThrow();actor.setPersistenceRequired();actor.setPos(Vec3.atBottomCenterOf(center.south(2)));actor.setOnGround(true);
        for(var citizen:colony.getCitizenManager().getCitizens()){
            clear(citizen.getInventory());citizen.setPaused(citizen!=person);
            citizen.getEntity().ifPresent(entity->{((EntityCitizen)entity).getCitizenAI().setTickRate(0);entity.setPersistenceRequired();});
        }
        person.setSaturation(kind==1?4:20);
        if(planting(kind)){person.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT_SEEDS));}
        if(kind==1){person.getInventory().setStackInSlot(1,new ItemStack(Items.BREAD));}
        if(!planting(kind)){
            // Independent finite mature-crop input, not accelerated growth of
            // the first case's seed. Case2 starts already in reach; case3 must
            // select/prove its actual endpoint and walk from the Hall first.
            level.setBlockAndUpdate(bank,Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE,7));
            level.setBlockAndUpdate(bank.above(),Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE,7));
            rack.getPersistentData().putLongArray(PLOTS,new long[]{bank.asLong()});
            if(kind==2){actor.setPos(Vec3.atBottomCenterOf(bank.above()));actor.setOnGround(true);}
        }
        var scene=new Scene(test,level,colony,owner,hall,rack,actor,bank,pocket,Map.copyOf(water),kind);
        if(kind==3){logPlotPhases(scene,"created",null);}
        test.runAfterDelay(20,()->{
            try{
                // Native minimal-AI clock hold isolates this accepted goal. The
                // actor's goal selector, physics and MoveControl remain real.
                for(var citizen:colony.getCitizenManager().getCitizens()){
                    citizen.setPaused(citizen!=person);citizen.getEntity().ifPresent(entity->((EntityCitizen)entity).getCitizenAI().setTickRate(0));
                }
                if(kind==1 || kind==4){
                    colony.getPermissions().setPermission(colony.getPermissions().getRankOwner(),Action.BREAK_BLOCKS,false);
                    for(int review=0;review<12;review++){work(scene);}
                    test.assertTrue(total(scene,Items.OAK_LOG)==1 && total(scene,Items.WHEAT_SEEDS)==1 && total(scene,Items.WOODEN_HOE)==0
                        && level.getBlockState(bank).is(Blocks.GRASS_BLOCK),"Denied native break authority cannot fund a hoe or create a plot");
                    test.assertTrue(kind!=4 || level.getBlockState(bank.above()).is(Blocks.SHORT_GRASS),
                        "Denied native authority must leave the actual bank vegetation intact");
                    colony.getPermissions().setPermission(colony.getPermissions().getRankOwner(),Action.BREAK_BLOCKS,true);
                }
                if(kind==3){logPlotPhases(scene,"before-activation",null);}
                setting(test,colony,"growth.enabled","true");
                var progress=new Progress(actor);var audit=FoundingMovementAudit.start(test,colony,true,"bounded-founding-bank-"+kind);
                audit.onObservedTick(observed->observe(scene,progress,observed));
            }catch(Throwable failure){cleanup(scene);throw fail(failure);}
        });
    }

    private static void observe(Scene s,Progress p,FoundingMovementAudit audit){
        boolean done=false;
        try{
            s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
            // Food review is driven below for this subsystem control. Holding
            // its ordinary cadence prevents an unrelated meal before the
            // explicit urgent-food arbitration assertion in the second case.
            s.rack().getPersistentData().putLong("colonyautopilot:next_forage",s.level().getGameTime()+80);
            if(s.kind()==3 && p.ticks%20==0 && p.ticks<60){logPlotPhases(s,"before-owned-review",p.action);}
            var current=s.actor().position();p.walked+=current.distanceTo(p.previous);p.previous=current;
            s.test().assertTrue(s.actor().isAlive() && !s.actor().isInWater()
                && s.level().getFluidState(s.actor().blockPosition()).isEmpty(),"The actual native actor must never take the tempting wet shortcut");
            s.test().assertTrue(s.water().entrySet().stream().allMatch(entry->s.level().getBlockState(entry.getKey())==entry.getValue()),
                "Farming may use existing water but cannot create, move or erase irrigation");
            if(s.pocket()!=null){
                s.test().assertTrue(s.level().getBlockState(s.pocket()).is(Blocks.GRASS_BLOCK),
                    "The one-way pocket must remain until an actual dry return exists; no paid tool or seed may be used there");
                p.pocketDeferred|=s.actor().getPersistentData().getCompound(DEFERRED).getLong(Long.toString(s.pocket().asLong()))>s.level().getGameTime();
            }
            if(s.kind()==4){
                var hint=s.actor().getPersistentData().getCompound(HINT);
                p.bankAdmitted|=hint.contains("soil") && hint.getLong("soil")==s.bank().asLong();
                p.vegetationCleared|=s.level().isEmptyBlock(s.bank().above());
                if(s.level().getBlockState(s.bank()).is(Blocks.FARMLAND) && s.level().isEmptyBlock(s.bank().above())){
                    p.seedBeforePlant=total(s,Items.WHEAT_SEEDS);
                }
                if(p.ticks>=600){s.test().assertTrue(p.bankAdmitted,
                    "The seeded surface search must admit the real short-grass bank without a fabricated plot or removed vegetation");}
            }
            if(s.kind()==5 || s.kind()==6){
                var hint=s.actor().getPersistentData().getCompound(HINT);
                p.bankAdmitted|=hint.contains("soil") && hint.getLong("soil")==s.bank().asLong();
                if(p.ticks>=600){s.test().assertTrue(p.bankAdmitted,
                    "The seeded surface search must admit the actual native-hydrated bank before paying for its hoe and seed; kind="+s.kind());}
            }
            if(s.kind()==1 && !p.urgent && count(s.actor().getCitizenData().getInventory(),Items.WOODEN_HOE)==1
                && s.actor().getPersistentData().contains(HINT) && FoundingFood.ownsMovement(s.actor()) && bankJourney(s)){
                double hunger=s.actor().getCitizenData().getSaturation();
                p.action=(String)method("FoundingFood","review",IColony.class,ServerLevel.class,IBuilding.class)
                    .invoke(null,s.colony(),s.level(),s.hall());
                s.test().assertTrue(hunger<8 && s.actor().getCitizenData().getSaturation()>hunger
                    && total(s,Items.BREAD)==0 && total(s,Items.WHEAT_SEEDS)==1 && total(s,Items.WOODEN_HOE)==1,
                    "The existing urgent-food dispatcher must consume the one paid loaf despite the accepted grain errand: "+p.action);
                p.urgent=true;p.paused=true;p.pausedAt=p.ticks;p.savedHint=s.actor().getPersistentData().getCompound(HINT).copy();
                s.actor().getCitizenData().setPaused(true);setting(s.test(),s.colony(),"growth.enabled","false");
            }
            if(p.paused && !p.resumed){
                s.test().assertTrue(s.actor().getPersistentData().getCompound(HINT).equals(p.savedHint)
                    && total(s,Items.WHEAT_SEEDS)==1 && total(s,Items.WOODEN_HOE)==1,
                    "A real paused/disabled gap must preserve the accepted hint and its paid inventory without false no-progress failure");
                if(p.ticks-p.pausedAt>=501){
                    var bytes=new java.io.ByteArrayOutputStream();NbtIo.writeCompressed(p.savedHint,bytes);
                    var restored=NbtIo.readCompressed(new java.io.ByteArrayInputStream(bytes.toByteArray()),NbtAccounter.unlimitedHeap());
                    s.test().assertTrue(restored.equals(p.savedHint),"The retained hint must round-trip through actual native NBT serialization");
                    s.actor().getPersistentData().put(HINT,restored);
                    var cache=Class.forName("com.backwards.colonyautopilot.FoundingGrain").getDeclaredField("bankReturns");cache.setAccessible(true);
                    ((Map<?,?>)cache.get(null)).remove(s.actor());
                    s.actor().getCitizenData().setPaused(false);setting(s.test(),s.colony(),"growth.enabled","true");p.resumed=true;
                }
            }else if(p.ticks%20==0 && !FoundingFood.ownsMovement(s.actor())){p.action=work(s);}
            if(s.kind()==3){
                if(p.ticks%20==0 && p.ticks<60){logPlotPhases(s,"after-owned-review",p.action);}
                observePlotPhases(s,p);
            }
            if(s.kind()>=7){
                s.test().assertTrue(total(s,Items.OAK_LOG)==1 && total(s,Items.WHEAT_SEEDS)==1 && total(s,Items.WOODEN_HOE)==0
                    && s.level().getBlockState(s.bank()).is(Blocks.GRASS_BLOCK) && s.level().isEmptyBlock(s.bank().above())
                    && s.rack().getPersistentData().getLongArray(PLOTS).length==0
                    && !s.actor().getPersistentData().getCompound(HINT).contains("soil"),
                    "Water outside native horizontal or vertical hydration reach cannot admit a bank or spend a real log, hoe or seed");
                if(p.ticks>=800){
                    com.mojang.logging.LogUtils.getLogger().info("[FOUNDING BANK] PASS kind={} hydrationRefused=true rawLog=1 seed=1 hoe=0 plots=0 ticks={} waterUnchanged=true",s.kind(),p.ticks);
                    audit.finish();done=true;s.test().succeed();return;
                }
            }else if(planting(s.kind()) && s.level().getBlockState(s.bank()).is(Blocks.FARMLAND) && s.level().getBlockState(s.bank().above()).is(Blocks.WHEAT)){
                var bag=s.actor().getCitizenData().getInventory();ItemStack hoe=ItemStack.EMPTY;
                for(int i=0;i<bag.getSlots();i++){if(bag.getStackInSlot(i).is(Items.WOODEN_HOE)){hoe=bag.getStackInSlot(i);}}
                s.test().assertTrue(!hoe.isEmpty() && hoe.getDamageValue()==1 && total(s,Items.OAK_LOG)==0
                    && total(s,Items.OAK_PLANKS)==0 && total(s,Items.STICK)==2 && total(s,Items.WOODEN_HOE)==1
                    && (s.kind()==4?p.seedBeforePlant>=1 && total(s,Items.WHEAT_SEEDS)==p.seedBeforePlant-1:total(s,Items.WHEAT_SEEDS)==0)
                    && total(s,Items.WHEAT)==0 && p.walked>40
                    && java.util.Arrays.stream(s.rack().getPersistentData().getLongArray(PLOTS)).filter(value->value==s.bank().asLong()).count()==1,
                    "One raw log must pay the installed first-hoe recipes, one real hoe use and one native seed use after actual walking: "+p.action);
                s.test().assertTrue(s.kind()!=1 || p.pocketDeferred && p.urgent && p.resumed,
                    "The inaccessible pocket must actually be deferred before urgent-food/pause/NBT controls and resumed paid planting");
                s.test().assertTrue(s.kind()!=4 || p.bankAdmitted && p.vegetationCleared,
                    "The actual grass must be cleared before the same proved bank receives its paid hoe and seed use");
                s.test().assertTrue(s.kind()<5 || p.bankAdmitted,
                    "The actual native-hydrated bank must be admitted before the paid walking and planting journey completes");
                com.mojang.logging.LogUtils.getLogger().info("[FOUNDING BANK] PASS kind={} rawLogPaid=1 hoe=1 hoeWear=1 seedPaid=1 plots=1 nativeWalk={} ticks={} pausedResume={} noWaterShortcut=true",s.kind(),p.walked,p.ticks,p.resumed);
                audit.finish();done=true;s.test().succeed();return;
            }
            if(!planting(s.kind()) && count(s.rack().getInventory(),Items.WHEAT)==1){
                s.test().assertTrue(count(s.actor().getCitizenData().getInventory(),Items.WHEAT)==0 && p.walked>40
                    && inReach(s,s.hall().getID()) && !s.actor().getPersistentData().contains(ROUTE)
                    && total(s,Items.OAK_LOG)==0 && total(s,Items.WOODEN_HOE)==0,
                    "The registered plot worker must record its route association, harvest one native wheat, physically return and deposit exactly once");
                if(s.kind()==3){s.test().assertTrue(p.endpointAt>=0 && p.endpointAt<p.proofAt && p.proofAt<p.goalAt
                    && p.duplicateReviewChecks==2 && p.walked>80,
                    "Actual endpoint, active Hall return and exact approach must occupy separate native reviews before the paid round trip");}
                com.mojang.logging.LogUtils.getLogger().info("[FOUNDING BANK] PASS kind={} declaredMatureCrop=1 actualWheat=1 nativeWalk={} ticks={} noWaterShortcut=true endpointAt={} proofAt={} goalAt={} duplicateReviewChecks={}",
                    s.kind()==2?"registered-return":"registered-approach",p.walked,p.ticks,p.endpointAt,p.proofAt,p.goalAt,p.duplicateReviewChecks);
                audit.finish();done=true;s.test().succeed();return;
            }
            if(p.ticks%200==0){com.mojang.logging.LogUtils.getLogger().info("[FOUNDING BANK] kind={} tick={} pos={} action={} log={} planks={} sticks={} hoe={} seed={} wheatHall={} hint={} owned={}",
                s.kind(),p.ticks,current,p.action,total(s,Items.OAK_LOG),total(s,Items.OAK_PLANKS),total(s,Items.STICK),total(s,Items.WOODEN_HOE),total(s,Items.WHEAT_SEEDS),count(s.rack().getInventory(),Items.WHEAT),s.actor().getPersistentData().getCompound(HINT),FoundingFood.ownsMovement(s.actor()));}
            s.test().assertTrue(++p.ticks<(s.kind()==1?6000:3800),"The real bank search/paid native food path did not finish: "+p.action+" at="+current);
        }catch(Throwable failure){audit.finish();done=true;throw fail(failure);}
        finally{if(done){cleanup(s);}}
    }

    /** Observe advisory phases; the duplicate review may not spend a second search or advance a phase. */
    private static void observePlotPhases(Scene s,Progress p)throws Exception {
        var plan=grainCache("plotApproaches",s.actor());
        if(plan!=null && p.endpointAt<0){
            p.endpointAt=s.level().getGameTime();p.admittedStand=recordPosition(plan,"stand");
            s.test().assertTrue(recordPosition(plan,"soil").equals(s.bank()) && recordPosition(plan,"work").equals(s.bank().above())
                && matchingPlotReturn(s,p.admittedStand)==null && plotJourney(s)==null && total(s,Items.WHEAT)==0,
                "First review must select only an unpaid actual endpoint for this registered plot");
            work(s);
            s.test().assertTrue(matchingPlotReturn(s,p.admittedStand)==null && plotJourney(s)==null && total(s,Items.WHEAT)==0,
                "A second work call in the endpoint-selection tick cannot also search its Hall return");
            p.duplicateReviewChecks++;
        }
        var proof=matchingPlotReturn(s,p.admittedStand);
        if(p.endpointAt>=0 && proof!=null && p.proofAt<0){
            p.proofAt=s.level().getGameTime();
            s.test().assertTrue(p.proofAt>p.endpointAt && recordPosition(proof,"stand").equals(p.admittedStand)
                && plotJourney(s)==null && total(s,Items.WHEAT)==0,
                "The next bounded review must prove the same actual endpoint before any travel goal or payment");
            work(s);
            s.test().assertTrue(plotJourney(s)==null && total(s,Items.WHEAT)==0,
                "A second work call in the return-proof tick cannot also search an outbound route");
            p.duplicateReviewChecks++;
        }
        var journey=plotJourney(s);
        if(journey!=null && p.goalAt<0){
            p.goalAt=s.level().getGameTime();
            var exact=journey.getClass().getDeclaredMethod("exact");exact.setAccessible(true);
            s.test().assertTrue(p.goalAt>p.proofAt && (boolean)exact.invoke(journey)
                && recordPosition(journey,"target").equals(p.admittedStand) && recordPosition(journey,"soil").equals(s.bank())
                && total(s,Items.WHEAT)==0,
                "The fresh exact native goal must remain bound to the proved endpoint and its original registered soil");
        }
    }

    /** Native citizen keys can recur after a fixture colony is deleted. Keep
     * foreign advisory data untouched and observe only this actual plot proof. */
    private static Object matchingPlotReturn(Scene s,BlockPos stand)throws Exception{
        var proof=grainCache("bankReturns",s.actor());
        return proof!=null && stand!=null && recordPosition(proof,"hall").equals(s.hall().getID())
            && recordPosition(proof,"soil").equals(s.bank()) && recordPosition(proof,"stand").equals(stand)?proof:null;
    }

    private static void logPlotPhases(Scene s,String phase,String action)throws Exception{
        var plan=grainCache("plotApproaches",s.actor());var proof=grainCache("bankReturns",s.actor());
        var journey=plotJourney(s);
        com.mojang.logging.LogUtils.getLogger().info("[FOUNDING PLOT PHASE] time={} phase={} action={} plan={} soilMatches={} workMatches={} returnHall={} returnSoil={} returnStand={} journey={} wheat={} nextForage={} searchTick={}",
            s.level().getGameTime(),phase,action,plan,plan!=null && recordPosition(plan,"soil").equals(s.bank()),
            plan!=null && recordPosition(plan,"work").equals(s.bank().above()),proof==null?null:recordPosition(proof,"hall"),
            proof==null?null:recordPosition(proof,"soil"),proof==null?null:recordPosition(proof,"stand"),
            journey,total(s,Items.WHEAT),s.rack().getPersistentData().getLong("colonyautopilot:next_forage"),grainCache("proofSearches",s.actor()));
    }

    private static Object grainCache(String name,AbstractEntityCitizen actor)throws Exception{
        var field=Class.forName("com.backwards.colonyautopilot.FoundingGrain").getDeclaredField(name);field.setAccessible(true);
        return ((Map<?,?>)field.get(null)).get(actor);
    }
    private static BlockPos recordPosition(Object record,String name)throws Exception{
        var accessor=record.getClass().getDeclaredMethod(name);accessor.setAccessible(true);return (BlockPos)accessor.invoke(record);
    }
    private static Object plotJourney(Scene s)throws Exception{
        for(var entry:s.actor().goalSelector.getAvailableGoals()){
            var goal=entry.getGoal();if(!goal.getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")){continue;}
            var field=goal.getClass().getDeclaredField("grainJourney");field.setAccessible(true);var journey=field.get(goal);if(journey==null){continue;}
            var task=journey.getClass().getDeclaredMethod("task");task.setAccessible(true);
            if(task.invoke(journey).toString().equals("PLOT")){return journey;}
        }
        return null;
    }

    private static String work(Scene s)throws Exception{return (String)method("FoundingGrain","work",IColony.class,ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class).invoke(null,s.colony(),s.level(),s.hall(),s.actor());}
    private static boolean bankJourney(Scene s)throws Exception{
        for(var entry:s.actor().goalSelector.getAvailableGoals()){
            var goal=entry.getGoal();
            if(!goal.getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")){continue;}
            var field=goal.getClass().getDeclaredField("grainJourney");field.setAccessible(true);var journey=field.get(goal);
            if(journey==null){continue;}
            var task=journey.getClass().getDeclaredMethod("task");task.setAccessible(true);
            if(task.invoke(journey).toString().equals("BANK") && goal.canUse()){return true;}
        }
        return false;
    }
    private static boolean inReach(Scene s,BlockPos at)throws Exception{return (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class).invoke(null,s.level(),s.actor(),at);}
    private static int total(Scene s,Item item){return count(s.rack().getInventory(),item)+s.colony().getCitizenManager().getCitizens().stream().mapToInt(person->count(person.getInventory(),item)).sum();}
    private static int count(IItemHandler bag,Item item){int total=0;for(int i=0;i<bag.getSlots();i++){if(bag.getStackInSlot(i).is(item)){total+=bag.getStackInSlot(i).getCount();}}return total;}
    private static void clear(IItemHandlerModifiable bag){for(int i=0;i<bag.getSlots();i++){bag.setStackInSlot(i,ItemStack.EMPTY);}}
    private static Method method(String type,String name,Class<?>...args)throws Exception{var m=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);m.setAccessible(true);return m;}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid fixture setting "+key);}
    private static void cleanup(Scene s){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}
    private static RuntimeException fail(Throwable failure){com.mojang.logging.LogUtils.getLogger().error("[FOUNDING BANK] fixture failure",failure);return failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
}
