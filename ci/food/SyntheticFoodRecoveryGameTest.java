// GPL-3.0. GameTest sources only. One new GameTestServer per case.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePackMeta;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import net.minecraft.world.level.biome.Biomes;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.util.constant.StatisticsConstants;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.*;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.fml.ModList;

@GameTestHolder("colonyautopilot_food_recovery")
@PrefixGameTestTemplate(false)
public final class SyntheticFoodRecoveryGameTest {
    private static final String PACK="autopilot_synthetic";
    private static final String DESIGN="agriculture/horticulture/autopilot_field_shelter1.blueprint";
    private static final int DAY=24000;
    private static final List<String> OFF=List.of("workforce.enabled","workforce.reassign",
        "housing.enabled","planning.emergencyManagement","trickle.enabled","providence.enabled");
    private static final List<String> ON=List.of("growth.enabled","growth.expansion","growth.needsDriven",
        "autoupgrade.enabled","planning.coordinatedSites","planning.researchAware","planning.placePrerequisites",
        "planning.workplaceFeasibility","planning.realisticProgression","planning.hutProcurement","planning.foundingPaidField",
        "strategy.enabled","strategy.allowPlacement","strategy.allowSpending","production.enabled");

    @GameTest(template="colony",batch="synthetic_shortage",timeoutTicks=504000)
    public static void recoverFromShortage(GameTestHelper test) {
        String mode=System.getenv("AUTOPILOT_FOOD_CASE");
        test.assertTrue("github-hosted".equals(System.getenv("HQ_HOST"))
            && "true".equals(System.getenv("GITHUB_ACTIONS"))
            && ("adults".equals(mode)||"child".equals(mode)), "Expected an isolated hosted job with a declared case");
        new Case(test,"child".equals(mode)).awaitPack();
    }

    private static final class Case {
        final GameTestHelper test;
        final ServerLevel level;
        final boolean child;
        final String biome=System.getenv("AUTOPILOT_FOOD_BIOME");
        final Map<String,java.util.concurrent.CompletableFuture<Blueprint>> services=new LinkedHashMap<>();
        final Map<String,Block> anchors=Map.of(
            "fundamentals/townhall1.blueprint",ModBlocks.blockHutTownHall,
            "fundamentals/builder1.blueprint",ModBlocks.blockHutBuilder,
            "education/university1.blueprint",ModBlocks.blockHutUniversity,
            "military/guardtower1.blueprint",ModBlocks.blockHutGuardTower,
            "craftsmanship/storage/deliveryman1.blueprint",ModBlocks.blockHutDeliveryman,
            "fundamentals/residence4.blueprint",ModBlocks.blockHutHome,
            "fundamentals/residence1.blueprint",ModBlocks.blockHutHome);
        final BlockPos center, pad;
        final List<ICitizenData> residents=new ArrayList<>();
        final Map<ICitizenData,IBuilding> original=new LinkedHashMap<>();
        final Set<BlockPos> protectedEdge=new HashSet<>();
        final Set<String> done=new LinkedHashSet<>();
        Colony colony;
        FakePlayer observer;
        IBuilding hall,builder;
        ICitizenData fifth,courier;
        TileEntityRack rack;
        java.util.concurrent.CompletableFuture<Blueprint> design;
        long start, elapsed, previousHarvest=-DAY, firstMeal=-1;
        int packPolls, paid, wheat, harvests, cycles, fedSamples, bread, seedStock, previousBread;
        String stage="pack";
        boolean finished;

        Case(GameTestHelper test,boolean child) {
            this.test=test;
            this.level=test.getLevel();
            this.child=child;
            center=test.absolutePos(new BlockPos(180,80,160));
            pad=center.offset(18,0,14);
        }

        void event(String milestone,String result) {
            LogUtils.getLogger().info("CAP_FOOD_JSON {}", "{\"case\":\""+(child?"child":"adults")
                +"\",\"biome\":\""+biome+"\",\"milestone\":\""+milestone+"\",\"result\":\""+result+"\",\"ticks\":"+elapsed
                +",\"paid\":"+paid+",\"wheat\":"+wheat+",\"harvests\":"+harvests+",\"cycles\":"+cycles
                +",\"bread\":"+bread+",\"seeds\":"+seedStock+",\"fedSamples\":"+fedSamples
                +",\"hungry\":"+residents.stream().filter(c->c.getSaturation()<6).count()
                +",\"hallBread\":"+(rack==null?0:count(rack.getInventory(),Items.BREAD))+"}");
        }
        void mark(String name) { if(done.add(name))event(name,"pass"); }
        void require(boolean condition,String reason) {
            if(!condition) throw new IllegalStateException(reason);
        }
        interface Action { void run() throws Exception; }
        void guarded(Action action) {
            if(finished)return;
            try { action.run(); }
            catch(Exception | AssertionError failure) {
                finished=true;
                event(stage,"fail");
                LogUtils.getLogger().error("Synthetic shortage stopped at {}", stage, failure);
                test.fail("Synthetic shortage failed at "+stage);
            }
        }
        void awaitPack() {
            guarded(()->{
                var mods=ModList.get();
                require(mods.isLoaded("colonyoverhaul") && mods.isLoaded("colonyautopilot")
                    && !mods.isLoaded("colonycompute"),"Unexpected public test configuration");
                require(Set.of("plains","desert","snowy_plains").contains(biome)
                    && (!child || biome.equals("plains")),"Unsupported case");
                if(StructurePacks.getStructurePack(PACK)==null) {
                    require(++packPolls<600,"Structure packs unavailable");
                    test.runAfterDelay(10L,this::awaitPack);
                    return;
                }
                if(design==null)design=StructurePacks.getBlueprintFuture(PACK,DESIGN,true,level.registryAccess());
                for(String path:anchors.keySet())
                    services.computeIfAbsent(path,key->StructurePacks.getBlueprintFuture(PACK,key,true,level.registryAccess()));
                if(!design.isDone() || services.values().stream().anyMatch(f->!f.isDone())) {
                    require(++packPolls<600,"Blueprint read timed out");
                    test.runAfterDelay(10L,this::awaitPack);
                    return;
                }
                var bp=design.join();
                require(bp!=null && bp.getSizeX()==7 && bp.getSizeY()==5 && bp.getSizeZ()==5
                    && new BlockPos(3,1,2).equals(bp.getPrimaryBlockOffset())
                    && DESIGN.equals(method("PlacementDesign","levelOnePath",StructurePackMeta.class,Blueprint.class,Block.class)
                        .invoke(null,StructurePacks.getStructurePack(PACK),bp,ModBlocks.blockHutFarmer)),
                    "Compact Farm failed native level, path or footprint checks");
                for(var entry:services.entrySet()){
                    var marker=entry.getValue().join();
                    var at=new BlockPos(1,1,1);
                    require(marker!=null && marker.getSizeX()==3 && marker.getSizeY()==4 && marker.getSizeZ()==3
                        && PACK.equals(marker.getPackName()) && at.equals(marker.getPrimaryBlockOffset())
                        && marker.getBlockState(at).is(anchors.get(entry.getKey())),"Invalid service marker");
                }
                mark("pack");
                stage="chunks";
                NativeFixtureReady.run(test,center,()->guarded(this::setup));
            });
        }
        void set(String key,String value) {
            var option=ColonySettings.key(key);
            if(!value.equalsIgnoreCase(String.valueOf(ColonySettings.effective(colony,option)))) {
                require(ColonySettings.set(colony,option,value,"Synthetic food GameTest",false)==null,
                        "Setting denied "+key);
            }
            require(value.equalsIgnoreCase(String.valueOf(ColonySettings.effective(colony,option))),"Setting mismatch "+key);
        }
        void policy() {
            for(String name:OFF)require(Boolean.FALSE.equals(ColonySettings.effective(colony,ColonySettings.key(name))),name);
            for(String name:ON)require(Boolean.TRUE.equals(ColonySettings.effective(colony,ColonySettings.key(name))),name);
            require(Boolean.TRUE.equals(ColonySettings.effective(colony,ColonySettings.key("planning.survivalMode"))),"Strict survival required");
            require("auto".equalsIgnoreCase(String.valueOf(ColonySettings.effective(colony,ColonySettings.key("strategy.mode")))),"Strategy changed");
            require(PACK.equals(colony.getStructurePack()),"Colony style changed");
            require(level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING)==3
                && level.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE)
                && level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT),"World clock or growth changed");
        }
        void checkBiome(){
            var expected=switch(biome){
                case "plains" -> Biomes.PLAINS;
                case "desert" -> Biomes.DESERT;
                case "snowy_plains" -> Biomes.SNOWY_PLAINS;
                default -> throw new IllegalArgumentException("Unknown biome");
            };
            for(var at:List.of(center,pad,center.offset(30,0,15),center.offset(32,-1,18)))
                require(level.isLoaded(at) && level.getBiome(at).is(expected),"Wrong effective biome");
        }
        void terrain() throws Exception {
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
            // Change only the synthetic climate at work height before any residents or stock exist.
            var source=level.getServer().createCommandSourceStack().withLevel(level).withPermission(2)
                .withSource(net.minecraft.commands.CommandSource.NULL);
            for(int x=-48;x<=48;x+=16)for(int z=-48;z<=48;z+=16){
                BlockPos min=center.offset(x,-4,z);
                BlockPos max=center.offset(Math.min(48,x+15),7,Math.min(48,z+15));
                String cmd="fillbiome "+min.getX()+" "+min.getY()+" "+min.getZ()+" "
                    +max.getX()+" "+max.getY()+" "+max.getZ()+" minecraft:"+biome;
                level.getServer().getCommands().getDispatcher().execute(cmd,source);
            }
            checkBiome();
            // A natural seven by five pad is enclosed by a walkable masonry border.
            // Masonry at all other aligned anchors forbids replacing a player surface.
            for(int x=-48;x<=48;x++)for(int z=-48;z<=48;z++){
                BlockPos floor=center.offset(x,-1,z);
                int dx=Math.abs(x-18), dz=Math.abs(z-14);
                boolean inside=dx<=3 && dz<=2;
                boolean edge=dx<=4 && dz<=3 && !inside;
                if(edge)protectedEdge.add(floor);
                for(int y=1;y<=8;y++)level.setBlock(floor.below(y),Blocks.DIRT.defaultBlockState(),Block.UPDATE_CLIENTS);
                if(edge || (!inside && x%4==0 && z%4==0))
                    level.setBlock(floor,Blocks.STONE_BRICKS.defaultBlockState(),Block.UPDATE_CLIENTS);
            }
            // Two water sources irrigate the continuous strip at x=29..31,
            // outside the hut exclusion radius. No crops or field are placed.
            for(int z:new int[]{12,18})level.setBlockAndUpdate(center.offset(32,-1,z),Blocks.WATER.defaultBlockState());
            for(var p:BlockPos.betweenClosed(pad.offset(-3,0,-2),pad.offset(3,0,2))) {
                require(level.getBlockState(p.below()).is(Blocks.GRASS_BLOCK),"Pad not natural");
                for(int h=0;h<4;h++)require(level.isEmptyBlock(p.above(h)),"Pad obstructed");
            }
            checkBorder();
            mark("terrain");
        }
        void checkBorder() {
            checkBiome();
            for(var p:protectedEdge)require(level.getBlockState(p).is(Blocks.STONE_BRICKS),"Masonry border damaged");
        }
        IBuilding existing(Block block,int x,int z,String path,int tier) {
            BlockPos at=center.offset(x,0,z);
            String name=path+tier+".blueprint";
            require(anchors.get(name)==block && level.isLoaded(at),"Unstaged service");
            level.setBlockAndUpdate(at.below(),Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(at,block.defaultBlockState());
            var tile=(AbstractTileEntityColonyBuilding)level.getBlockEntity(at);
            tile.setStructurePack(StructurePacks.getStructurePack(PACK));
            tile.setBlueprintPath(name);
            tile.setSchematicCorners(at.offset(-1,-1,-1),at.offset(1,2,1));
            var hut=colony.getServerBuildingManager().addNewBuilding(tile,level);
            require(hut!=null,"Missing service hut");
            hut.setBuildingLevel(tier);
            hut.onUpgradeComplete(null,tier);
            require(hut.getBuildingLevel()==tier && PACK.equals(hut.getStructurePack()),"Service marker fallback");
            return hut;
        }
        ICitizenData inhabit(IBuilding job,IBuilding home,BlockPos at,boolean minor) {
            require(!minor || job==null,"Child assignment forbidden");
            var c=colony.getCitizenManager().createAndRegisterCivilianData();
            c.setIsChild(minor);
            // Keep the founding cohort fixed for the staffing comparison. A random
            // parent pair otherwise adds a sixth resident during the recovery window.
            if(!minor)c.setGenderAndGenerateName(false);
            colony.getCitizenManager().spawnOrCreateCivilian(c,level,List.of(at),true);
            var actor=c.getEntity().orElseThrow();
            actor.setPos(at.getX()+.5,at.getY(),at.getZ()+.5);
            require(c.isChild()==minor,"Wrong native age");
            require(home.getModule(LivingBuildingModule.class).assignCitizen(c),"No residence slot");
            if(job!=null) {
                require(job.getModule(WorkerBuildingModule.class).assignCitizen(c) && c.getWorkBuilding()==job,"Workplace unavailable");
                original.put(c,job);
            }
            for(int i=0;i<c.getInventory().getSlots();i++) c.getInventory().setStackInSlot(i,ItemStack.EMPTY);
            c.setSaturation(0);
            c.setJustAte(false);
            residents.add(c);
            return c;
        }
        void supply(ItemStack stack) {
            require(!stack.isEmpty() && ItemHandlerHelper.insertItemStacked(rack.getInventory(),stack,false).isEmpty(),"Fixture stock did not fit");
        }
        static int count(IItemHandler inv,Item item) {
            int total=0;
            for(int i=0;i<inv.getSlots();i++){
                var stack=inv.getStackInSlot(i);
                if(stack.is(item))total+=stack.getCount();
            }
            return total;
        }
        void setup() throws Exception {
            stage="founding";
            observer=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"FoodFixture"));
            observer.setGameMode(GameType.SURVIVAL);
            observer.setPos(center.getX()+.5,center.getY(),center.getZ()+3.5);
            observer.setInvulnerable(true);
            level.addNewPlayer(observer);
            require(level.players().contains(observer),"Random ticks require an observer");
            level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(3,level.getServer());
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(true,level.getServer());
            level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(true,level.getServer());
            level.setDayTime(1000);
            colony=(Colony)IColonyManager.getInstance().createColony(level,center,observer,"Synthetic shortage",PACK);
            require(colony!=null,"Native founding failed");
            colony.getPackageManager().getCloseSubscribers().add(observer);
            stage="policy";
            for(String key:OFF)set(key,"false");
            for(String key:ON)set(key,"true");
            set("strategy.mode","auto");
            policy();
            mark("policy");
            stage="terrain";
            terrain();
            stage="household";
            hall=existing(ModBlocks.blockHutTownHall,0,0,"fundamentals/townhall",1);
            builder=existing(ModBlocks.blockHutBuilder,-10,0,"fundamentals/builder",1);
            var lab=existing(ModBlocks.blockHutUniversity,0,-12,"education/university",1);
            var guard=existing(ModBlocks.blockHutGuardTower,12,-10,"military/guardtower",1);
            // The native paid-field path applies before a Warehouse opens.
            var depot=existing(ModBlocks.blockHutDeliveryman,-9,-12,"craftsmanship/storage/deliveryman",1);
            var home=existing(ModBlocks.blockHutHome,-12,12,"fundamentals/residence",4);
            var second=existing(ModBlocks.blockHutHome,-20,12,"fundamentals/residence",1);
            courier=inhabit(depot,home,center.south(),false);
            require(courier.getJob() instanceof com.minecolonies.core.colony.jobs.JobDeliveryman,"Native courier unavailable");
            inhabit(builder,home,builder.getID().south(),false);
            inhabit(lab,home,lab.getID().south(),false);
            inhabit(guard,home,guard.getID().south(),false);
            fifth=inhabit(null,second,second.getID().south(),child);
            require(fifth.getJob()==null && fifth.getWorkBuilding()==null && original.size()==4,"Expected four occupied jobs");
            require(colony.getWorkManager().getWorkOrders().isEmpty(),"Unexpected initial orders");
            require(Boolean.TRUE.equals(method("HutRecipeProcurement","withoutWarehouse",IColony.class)
                .invoke(null,colony)),"Expected a pre-Warehouse colony");
            require(colony.getCitizenManager().getCitizens().size()==5,"Unexpected population");
            mark(child?"four_workers_one_child":"five_adults");
            stage="finite_stock";
            rack=(TileEntityRack)level.getBlockEntity(center);
            require(count(rack.getInventory(),Items.BREAD)==0 && count(rack.getInventory(),Items.WHEAT)==0,"Unexpected food stock");
            level.setBlockAndUpdate(center.east(2),Blocks.CRAFTING_TABLE.defaultBlockState());
            rack.getPersistentData().putLong("colonyautopilot:founding_table",center.east(2).asLong());
            supply(new ItemStack(Items.BREAD));
            supply(new ItemStack(Items.WHEAT_SEEDS,48));
            supply(new ItemStack(ModBlocks.blockHutFarmer));
            supply(new ItemStack(ModBlocks.blockScarecrow));
            supply(new ItemStack(Items.OAK_LOG,12));
            supply(new ItemStack(Items.OAK_PLANKS,24));
            supply(new ItemStack(Items.OAK_SLAB,32));
            supply(new ItemStack(Items.WOODEN_HOE));
            supply(new ItemStack(Items.WOODEN_AXE));
            supply(new ItemStack(Items.WOODEN_SHOVEL));
            bread=available(Items.BREAD);
            seedStock=available(Items.WHEAT_SEEDS);
            require(bread==1 && seedStock==48 && available(Items.WHEAT)==0
                && available(ModBlocks.blockHutFarmer.asItem())==1
                && available(ModBlocks.blockScarecrow.asItem())==1,"Unexpected starting inventory");
            mark(stage);
            stage="paid_meal";
            paidMeal();
            stage="eligibility";
            staffing();
            start=level.getGameTime();
            test.runAfterDelay(1L,this::tick);
        }

        static java.lang.reflect.Method method(String type,String name,Class<?>... types) throws Exception {
            var m=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,types);
            m.setAccessible(true);
            return m;
        }
        void paidMeal() throws Exception {
            // Same synchronous review/serve path as the native founding controls.
            // No game tick can exchange inventory between the debit and observation.
            var governor=Class.forName("com.backwards.colonyautopilot.StrategicGovernor").getDeclaredField("activeInstance");
            governor.setAccessible(true);
            method("StrategicGovernor","review",IColony.class,ServerLevel.class).invoke(governor.get(null),colony,level);
            var before=courier.getSaturation();
            int stock=count(rack.getInventory(),Items.BREAD);
            require(stock==1 && before==0 && count(courier.getInventory(),Items.BREAD)==0,"Expected one paid portion");
            var result=method("FoundingFood","serveReserve",IColony.class,ServerLevel.class,IBuilding.class)
                .invoke(null,colony,level,hall);
            bread=available(Items.BREAD);
            require(result!=null && bread==0 && count(rack.getInventory(),Items.BREAD)==stock-1
                && courier.getSaturation()>before && count(courier.getInventory(),Items.BREAD)==0
                && residents.stream().filter(c->c!=courier).allMatch(c->c.getSaturation()==0)
                && courier.getWorkBuilding()==original.get(courier),"Missing exact debit or native consumption");
            paid=1;
            mark("paid_meal");
        }
        void staffing() throws Exception {
            Object hold=method("WorkplaceFeasibility","placementHold",IColony.class,Block.class)
                .invoke(null,colony,ModBlocks.blockHutFarmer);
            if(child) {
                require(fifth.isChild() && fifth.getWorkBuilding()==null && fifth.getJob()==null,"Child cannot work");
                require(hold instanceof String && ((String)hold).contains("available adult"),"Missing adult workforce hold");
                mark("eligibility");
            } else {
                // The military provider can legitimately withhold a hungry adult.
                // Observe eligibility when it arrives. Never clear the veto or feed by fiat.
                require(!fifth.isChild() && fifth.getWorkBuilding()==null && fifth.getJob()==null,
                    "Expected an unassigned fifth adult before placement");
                if(hold==null)mark("eligibility");
                else mark("adult_held");
            }
        }
        void household() {
            var people=colony.getCitizenManager().getCitizens();
            if (people.size()!=5 || !people.containsAll(residents)) {
                long retained=residents.stream().filter(people::contains).count();
                long children=people.stream().filter(ICitizenData::isChild).count();
                long newAdults=people.stream().filter(c->!residents.contains(c) && !c.isChild()).count();
                long loaded=residents.stream().filter(c->c.getEntity().isPresent()).count();
                long alive=residents.stream().filter(c->c.getEntity().map(e->e.isAlive()).orElse(false)).count();
                throw new IllegalStateException("Population changed: size="+people.size()+" retained="+retained+
                    " newAdults="+newAdults+" children="+children+" originalLoaded="+loaded+
                    " originalAlive="+alive+" fifthPresent="+people.contains(fifth)+
                    " workOrders="+colony.getWorkManager().getWorkOrders().size()+" next="+missing());
            }
            for(var c:residents)require(c.getEntity().isPresent(),"Resident not loaded");
            for(var entry:original.entrySet())
                require(!entry.getKey().isChild() && entry.getKey().getJob()!=null
                    && entry.getKey().getWorkBuilding()==entry.getValue(),"Existing role changed");
            require(child==fifth.isChild(),"Age changed inside control interval");
        }
        int available(Item item) {
            // Deduplicate primary and registered racks. No virtual stock or requests.
            int n=0;
            Set<BlockPos> positions=new HashSet<>();
            for(var b:colony.getServerBuildingManager().getBuildings().values()) {
                positions.add(b.getID());
                positions.addAll(b.getContainers());
            }
            for(var pos:positions) {
                require(level.isLoaded(pos),"Unloaded stock");
                if(level.getBlockEntity(pos) instanceof TileEntityRack store)n+=count(store.getInventory(),item);
            }
            for(var c:residents)n+=count(c.getInventory(),item);
            return n;
        }
        void inspectFarm() throws Exception {
            var farms=colony.getServerBuildingManager().getBuildings().values().stream()
                .filter(BuildingFarmer.class::isInstance).map(BuildingFarmer.class::cast).toList();
            if(child) {
                require(farms.isEmpty() && fifth.getJob()==null && fifth.getWorkBuilding()==null,"Restricted case gained a workplace");
                return;
            }
            if(farms.isEmpty()){
                require(!done.contains("off_grid"),"Farm disappeared");
                return;
            }
            require(farms.size()==1,"Duplicate Farm");
            var farm=farms.get(0);
            var at=farm.getID();
            require(done.contains("eligibility") && at.equals(pad) && PACK.equals(farm.getStructurePack()),
                "Unexpected site or design pack");
            require(level.getBlockState(at).is(ModBlocks.blockHutFarmer),"Missing physical Farm hut");
            if(!done.contains("off_grid"))require(available(ModBlocks.blockHutFarmer.asItem())==0,"Farm item still in stock");
            mark("off_grid");
            for(var order:colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class)) {
                if(order.getLocation().equals(at) && order.getTargetLevel()==1) {
                    require(PACK.equals(order.getStructurePack()) && DESIGN.equals(order.getStructurePath()),"Wrong Farm blueprint");
                    mark("order");
                    if(order.isClaimed() && builder.getID().equals(order.getClaimedBy()))mark("claimed");
                }
            }
            if(farm.getBuildingLevel()<1)return;
            require(done.contains("claimed"),"No observed native builder claim");
            if(!done.contains("built")) {
                checkBorder();
                require(level.getBlockState(pad.above(3)).is(Blocks.OAK_SLAB),"Missing shelter ridge");
                for(int x:new int[]{-2,2})for(int z:new int[]{-1,1})
                    require(level.getBlockState(pad.offset(x,1,z)).is(Blocks.OAK_LOG),"Missing shelter post");
            }
            mark("built");
            if(done.contains("staffed") && elapsed%20!=0)return;
            if(farm.getAllAssignedCitizen().isEmpty()){
                require(!done.contains("staffed"),"Farm lost its worker");
                return;
            }
            require(fifth.getWorkBuilding()==farm && fifth.getJob()!=null && !fifth.isChild()
                && farm.getAllAssignedCitizen().contains(fifth),"Unexpected Farm staff");
            mark("staffed");
            if(!done.contains("field")) {
                if(elapsed%20!=0)return;
                var fields=(List<?>)method("FoodCommissioning","configuredFields",ServerLevel.class,BuildingFarmer.class)
                    .invoke(null,level,farm);
                if(fields.isEmpty())return;
                var site=((FarmField)fields.get(0)).getPosition();
                require(level.getBlockState(site).is(ModBlocks.blockScarecrow)
                    && Boolean.TRUE.equals(method("FoundingFieldSite","hydrated",ServerLevel.class,BlockPos.class)
                        .invoke(null,level,site.below())),"Missing physical hydrated field");
            }
            if(!done.contains("field"))require(available(ModBlocks.blockScarecrow.asItem())==0,"Field token still available");
            mark("field");
            var stats=farm.getModule(BuildingStatisticsModule.class);
            if(stats==null)return;
            int next=stats.getBuildingStatisticsManager().getStatTotal(
                StatisticsConstants.ITEM_OBTAINED+";"+Items.WHEAT.getDescriptionId());
            int crops=colony.getStatisticsManager().getStatTotal(StatisticsConstants.CROPS_HARVESTED);
            if(elapsed-previousHarvest<DAY) {
                // Discard the rest of the same burst, even if the next day is idle.
                wheat=next;
                harvests=crops;
            } else if(next>wheat && crops>harvests) {
                cycles++;
                previousHarvest=elapsed;
                wheat=next;
                harvests=crops;
                mark("harvest");
                if(cycles>=2)mark("second_harvest");
            }
        }
        void observeFood() {
            bread=available(Items.BREAD);
            seedStock=available(Items.WHEAT_SEEDS);
            // One initial loaf was debited before ticks began. Require a later
            // fall in bread count and a separate new increase after harvest two.
            if(cycles>0 && bread>previousBread && firstMeal<0) {
                firstMeal=elapsed;
                mark("new_bread");
            }
            if(firstMeal>=0 && elapsed>firstMeal && bread<previousBread)mark("drawdown");
            if(cycles>=2 && done.contains("drawdown") && bread>previousBread && seedStock>0)mark("replenished");
            previousBread=bread;
            if(elapsed%1200==0) {
                boolean fed=residents.stream().allMatch(c->c.getSaturation()>=6);
                fedSamples=done.contains("replenished") && fed && seedStock>0 ? fedSamples+1 : 0;
                event("sample","observe");
            }
        }
        String missing() {
            for(String goal:List.of("eligibility","off_grid","order","claimed","built","staffed","field","harvest",
                "new_bread","drawdown","second_harvest","replenished"))
                if(!done.contains(goal))return goal;
            return "sustained";
        }
        void tick() {
            guarded(()->{
                elapsed=level.getGameTime()-start;
                colony.getPackageManager().getCloseSubscribers().add(observer);
                stage="roles";
                household();
                if(elapsed%200==0){stage="policy";policy();stage="terrain";checkBorder();}
                stage=child?"restricted":missing();
                if(!child && !done.contains("eligibility") && elapsed%20==0)staffing();
                inspectFarm();
                if(!child && (elapsed==200 || elapsed%12000==0)){
                    var lines=com.backwards.colonyautopilot.GrowthDirector.planningStatus(colony);
                    String plan=String.join(" | ",lines);
                    LogUtils.getLogger().info("FOOD_PLAN t={} next={} orders={} plan={}",elapsed,missing(),
                        colony.getWorkManager().getWorkOrders().size(),plan.substring(0,Math.min(1000,plan.length())));
                }
                if(child) {
                    if(elapsed%100==0)staffing();
                    if(elapsed>=2400) {
                        mark("child_ineligible");
                        finish();
                        return;
                    }
                } else {
                    if(elapsed%20==0)observeFood();
                    if(fedSamples>=21 && done.contains("replenished") && bread>=5 && count(rack.getInventory(),Items.BREAD)>=5 && seedStock>0) {
                        if(fifth.getWorkBuilding() instanceof BuildingFarmer farm
                            && Boolean.TRUE.equals(method("FoundingFieldSite","foodReady",ServerLevel.class,BuildingFarmer.class)
                                .invoke(null,level,farm))) {
                            mark("sustained");
                            finish();
                            return;
                        }
                    }
                    if(elapsed>=20L*DAY){
                        stage=missing();
                        throw new IllegalStateException("Recovery deadline");
                    }
                }
                test.runAfterDelay(1L,this::tick);
            });
        }
        void finish() {
            policy();
            checkBorder();
            event("complete","pass");
            finished=true;
            test.succeed();
        }
    }
}
