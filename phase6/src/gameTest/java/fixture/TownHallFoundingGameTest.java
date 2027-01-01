package fixture;

import com.backwards.colonyautopilot.ColonyDashboard;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.UUID;

@GameTestHolder("colonyautopilot_founding")
@PrefixGameTestTemplate(false)
public final class TownHallFoundingGameTest {
    @GameTest(template="colony",timeoutTicks=48500)
    public static void emptyTownHallEstablishesFirstStaffedBuilder(GameTestHelper test) {
        runFounding(test,false);
    }

    static void runFounding(GameTestHelper test, boolean stopAtClaim) {
        runFounding(test,stopAtClaim,false);
    }
    static void runFounding(GameTestHelper test, boolean stopAtClaim,boolean rich) {
        runFounding(test,stopAtClaim,rich,false);
    }

    static void runFounding(GameTestHelper test, boolean stopAtClaim,boolean rich,boolean valley) {
        runFounding(test,stopAtClaim,rich,valley,false);
    }

    private static String foundingStock(net.neoforged.neoforge.items.IItemHandler inventory) {
        if (inventory == null) { return "unavailable"; }
        var items = new java.util.TreeMap<String,Integer>();
        for (int slot=0; slot<Math.min(inventory.getSlots(),512); slot++) {
            var item = inventory.getStackInSlot(slot);
            if (item.isEmpty()) { items.merge("empty",1,Integer::sum); continue; }
            if (item.is(net.minecraft.world.item.Items.WHEAT) || item.is(net.minecraft.world.item.Items.WHEAT_SEEDS)
                  || item.is(net.minecraft.world.item.Items.BREAD) || item.is(net.minecraft.tags.ItemTags.HOES)) {
                items.merge(item.getItem().toString(),item.getCount(),Integer::sum);
            }
        }
        return items.toString();
    }

    static void runFounding(GameTestHelper test, boolean stopAtClaim,boolean rich,boolean valley,boolean settlement) {
        runFounding(test,stopAtClaim,rich,valley,settlement,null);
    }

    static void runFounding(GameTestHelper test, boolean stopAtClaim,boolean rich,boolean valley,boolean settlement,String selectedStyle) {
        runFounding(test,stopAtClaim,rich,valley,settlement,selectedStyle,false);
    }

    static void runFounding(GameTestHelper test, boolean stopAtClaim,boolean rich,boolean valley,boolean settlement,String selectedStyle,boolean exposedIron) {
        runFounding(test,stopAtClaim,rich,valley,settlement,selectedStyle,exposedIron,false);
    }

    static void runEarlyReadiness(GameTestHelper test) {
        runFounding(test,false,true,true,true,"Caledonia",false,true);
    }

    private static void runFounding(GameTestHelper test, boolean stopAtClaim,boolean rich,boolean valley,boolean settlement,String selectedStyle,boolean exposedIron,boolean earlyReadiness) {
        var level=test.getLevel();
        boolean firOnly=settlement && Boolean.getBoolean("colonyautopilot.fixture.fortressFir");
        String style=selectedStyle==null?(firOnly?"Fortress":"Caledonia"):selectedStyle;
        var pack=StructurePacks.getStructurePack(style);
        if(pack==null){test.runAfterDelay(10,()->runFounding(test,stopAtClaim,rich,valley,settlement,selectedStyle,exposedIron,earlyReadiness));return;}
        final long foundingTime=level.getGameTime();
        // Keep the walking settlement outside the GameTest structure barrier shell.
        var center=test.absolutePos(new BlockPos(settlement?86:6,settlement?80:12,6));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.fromString("1ec162bf-6759-4667-a490-970492045692"),"FoundingOwner"));
        owner.setPos(center.getX()+0.5,center.getY(),center.getZ()+0.5);
        if(settlement){
            owner.setInvulnerable(true);
            level.addNewPlayer(owner);
            test.assertTrue(level.players().contains(owner),"The settlement needs an observer in the level for random ticks");
            // GameTestServer disables random ticks globally; survival vegetation must be able to regrow.
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_RANDOMTICKING).set(3,level.getServer());
        }
        var colony=(Colony)IColonyManager.getInstance().createColony(level,center,owner,"Founding acceptance",style);
        test.assertTrue(colony!=null,"MineColonies could not found a disposable colony");
        // Strict fresh valley starts must also work without the native pathfinder's
        // optional stuck teleports. This only changes this disposable test colony.
        boolean strictMovement=Boolean.parseBoolean(System.getProperty(
            "colonyautopilot.fixture.foundingNoTeleport",Boolean.toString(valley && !settlement)));
        final var growth=earlyReadiness?new NaturalGrowthObservation(test,colony):null;
        var movement=FoundingMovementAudit.start(test,colony,strictMovement);
        if(growth!=null && strictMovement){movement.onObservedTick(observed->growth.observe());}
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
        if(valley){
            // The spatial-planning fixture otherwise has only two blocks over a void.
            for(var at:BlockPos.betweenClosed(center.offset(-48,-10,-48),center.offset(48,-3,48))){
                level.setBlock(at,Blocks.DIRT.defaultBlockState(),net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
            }
        }
        for(int x=(center.getX()-48)>>4;x<=(center.getX()+48)>>4;x++){
            for(int z=(center.getZ()-48)>>4;z<=(center.getZ()+48)>>4;z++){level.setChunkForced(x,z,true);}
        }
        for(int x=-12;x<=12;x+=6){
            level.setBlockAndUpdate(center.offset(x,-1,-8),Blocks.STONE.defaultBlockState());
            if(firOnly){continue;}
            var tree=center.offset(x,0,8);
            for(int y=0;y<4;y++){level.setBlockAndUpdate(tree.above(y),Blocks.OAK_LOG.defaultBlockState());}
            for(var leaf:BlockPos.betweenClosed(tree.offset(-1,4,-1),tree.offset(1,4,1))){
                level.setBlockAndUpdate(leaf,Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE,1));
            }
        }
        if(rich){
            for(int x=-24;!firOnly && x<=24;x+=4){
                for(int z:new int[]{-20,-16,16,20}){
                    var root=center.offset(x,0,z);
                    boolean birch=z==-20 && x%12==0;
                    var log=birch?Blocks.BIRCH_LOG:z>0?Blocks.SPRUCE_LOG:Blocks.OAK_LOG;
                    var leaves=birch?Blocks.BIRCH_LEAVES:z>0?Blocks.SPRUCE_LEAVES:Blocks.OAK_LEAVES;
                    for(int h=0;h<4;h++){level.setBlockAndUpdate(root.above(h),log.defaultBlockState());}
                    for(var at:BlockPos.betweenClosed(root.offset(-1,4,-1),root.offset(1,4,1))){
                        level.setBlockAndUpdate(at,leaves.defaultBlockState().setValue(LeavesBlock.DISTANCE,1));
                    }
                }
            }
            for(var at:BlockPos.betweenClosed(center.offset(-24,0,-10),center.offset(-15,2,10))){level.setBlockAndUpdate(at,Blocks.DIRT.defaultBlockState());}
            for(var at:BlockPos.betweenClosed(center.offset(15,-1,-10),center.offset(24,1,10))){level.setBlockAndUpdate(at,Blocks.STONE.defaultBlockState());}
            for(int z=-8;z<=8;z+=4){level.setBlockAndUpdate(center.offset(16,1,z),Blocks.COAL_ORE.defaultBlockState());}
            if(valley){
                for(int z=-10;z<=10;z++){level.setBlockAndUpdate(center.offset(14,0,z),Blocks.STONE.defaultBlockState());}
                for(int x=-12;!settlement && x<=12;x+=3){
                    for(int z:new int[]{-11,11}){level.setBlockAndUpdate(center.offset(x,0,z),Blocks.SWEET_BERRY_BUSH.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.SweetBerryBushBlock.AGE,3));}
                }
            }
        }
        if(exposedIron && !settlement){
            // Three pre-start raw ore blocks on the existing raised stone. Shire's native
            // Hall footprint reaches x=18 including its protective border; leave it intact.
            exposeFoundingIron(level,center,20);
        }
        if(settlement){
            // Generate full vanilla spruce crowns. The tiny four-log site probes above cannot
            // model leaf decay or renewable sapling yield for an entire construction bill.
            var trees=level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.CONFIGURED_FEATURE);
            var treeKey=firOnly?net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.CONFIGURED_FEATURE,net.minecraft.resources.ResourceLocation.parse("biomesoplenty:fir_tree")):net.minecraft.data.worldgen.features.TreeFeatures.SPRUCE;
            var treeFeature=trees.getHolderOrThrow(treeKey).value();
            int treesPlaced=0;
            var forestRandom=net.minecraft.util.RandomSource.create(412733L);
            for(int x=-36;x<=36;x+=8){
                for(int z:new int[]{-36,36}){
                    if(treeFeature.place(level,level.getChunkSource().getGenerator(),forestRandom,center.offset(x,0,z))){treesPlaced++;}
                }
            }
            if(firOnly){
                test.assertTrue(treesPlaced>0,"The founding terrain needs real Biomes O Plenty fir trees");
                for(String id:new String[]{"kubejs:universal_wood_v14/logs/biomesoplenty/fir_log/to/minecraft/oak_log","kubejs:universal_wood_v14/logs/minecraft/oak_log/to/minecraft/spruce_log"}){
                    test.assertTrue(level.getRecipeManager().byKey(net.minecraft.resources.ResourceLocation.parse(id)).isPresent(),"Missing registered conversion "+id);
                }
                com.mojang.logging.LogUtils.getLogger().info("Fortress founding terrain generated {} real fir trees and verified both wood conversion recipes",treesPlaced);
            }else if(Boolean.getBoolean("colonyautopilot.fixture.mixedForest")){
                var birch=trees.getHolderOrThrow(net.minecraft.data.worldgen.features.TreeFeatures.BIRCH).value();
                for(int z=-36;z<=36;z+=9){
                    birch.place(level,level.getChunkSource().getGenerator(),forestRandom,center.offset(-40,0,z));
                }
            }
            // GameTest is a flat world. Give the real Miner rock and ore below the buildable valley.
            for(var at:BlockPos.betweenClosed(center.offset(-48,-32,-48),center.offset(48,-4,48))){
                int x=at.getX()-center.getX(),y=at.getY()-center.getY(),z=at.getZ()-center.getZ();
                boolean seam=Math.floorMod(x,13)<2 && Math.floorMod(z,11)<2 && Math.floorMod(y,9)==0;
                var rock=seam?(Math.floorMod(x+z,3)==0?Blocks.COAL_ORE:Blocks.IRON_ORE):Blocks.STONE;
                level.setBlock(at,rock.defaultBlockState(),2);
            }
            // Exposed raw stone in the test terrain. The citizens must mine it and pay for polishing.
            // The Caledonia Mine needs an iron-bound rack before a Miner can start.
            // Expose the edge of an ore seam. Founders still need a suitable pick, fuel and real smelting.
            exposeFoundingIron(level,center,18);
            for(var at:BlockPos.betweenClosed(center.offset(-22,-1,23),center.offset(-15,0,30))){
                level.setBlockAndUpdate(at,Blocks.DIORITE.defaultBlockState());
            }
            for(var at:BlockPos.betweenClosed(center.offset(27,-2,9),center.offset(32,-1,17))){
                level.setBlockAndUpdate(at,Blocks.WATER.defaultBlockState());
            }
            for(var shore:BlockPos.betweenClosed(center.offset(33,-1,9),center.offset(35,-1,17))){
                level.setBlockAndUpdate(shore,Blocks.SAND.defaultBlockState());
            }
            // Raw terrain, not inventory supplies: the Fortress Mine has a gravel bill.
            for(var shore:BlockPos.betweenClosed(center.offset(33,-1,18),center.offset(35,-1,20))){
                level.setBlockAndUpdate(shore,Blocks.GRAVEL.defaultBlockState());
            }
            for(int z=10;z<=16;z++){
                var fish=net.minecraft.world.entity.EntityType.COD.create(level);
                if(fish!=null){fish.moveTo(center.getX()+27.5,center.getY()-1,center.getZ()+z+.5);level.addFreshEntity(fish);}
            }
            for(int z=10;z<=16;z+=3){
                var cane=center.offset(26,0,z);
                level.setBlockAndUpdate(cane,Blocks.SUGAR_CANE.defaultBlockState());
                level.setBlockAndUpdate(cane.above(),Blocks.SUGAR_CANE.defaultBlockState());
            }
            for(int x=4;x<=29;x++){
                for(int z=8;z<=26;z+=3){
                    var site=center.offset(x,0,z);
                    if(level.isEmptyBlock(site) && Blocks.SHORT_GRASS.defaultBlockState().canSurvive(level,site)){
                        level.setBlockAndUpdate(site,Blocks.SHORT_GRASS.defaultBlockState());
                    }
                }
            }
            for(int dx:new int[]{26,30}){
                var cow=net.minecraft.world.entity.EntityType.COW.create(level);
                var sheep=net.minecraft.world.entity.EntityType.SHEEP.create(level);
                if(cow!=null){cow.moveTo(center.getX()+dx+.5,center.getY(),center.getZ()+22.5);level.addFreshEntity(cow);}
                if(sheep!=null){sheep.moveTo(center.getX()+dx+.5,center.getY(),center.getZ()+25.5);level.addFreshEntity(sheep);}
            }
        }
        level.setBlockAndUpdate(center,ModBlocks.blockHutTownHall.defaultBlockState());
        var tile=(AbstractTileEntityColonyBuilding)level.getBlockEntity(center);
        tile.setStructurePack(pack);
        tile.setBlueprintPath("fundamentals/townhall1.blueprint");
        var hall=colony.getServerBuildingManager().addNewBuilding(tile,level);
        test.assertTrue(hall!=null && hall.getBuildingLevel()==0,"Expected a newly placed level-zero Town Hall");
        test.assertTrue(java.util.stream.IntStream.range(0,tile.getInventory().getSlots())
            .allMatch(slot->tile.getInventory().getStackInSlot(slot).isEmpty()),"A strict founding Hall must start with empty inventory");
        if(exposedIron){
            // Give native asynchronous schematic loading its normal setup interval, then
            // validate the source before the founding construction reaches this material.
            test.runAfterDelay(100,()->{
                var corners=hall.getCorners();
                test.assertTrue(!corners.getA().equals(corners.getB()),"Expected the real native Hall footprint");
                for(int z:new int[]{-7,-4,-1}){
                    var source=center.offset(20,1,z);
                    test.assertTrue(level.getBlockState(source).is(Blocks.IRON_ORE)
                        && level.isEmptyBlock(source.above())
                        && level.getBlockState(source.below()).isFaceSturdy(level,source.below(),net.minecraft.core.Direction.UP),
                        "The raw seam must begin exposed on solid terrain");
                    test.assertTrue(IColonyManager.getInstance().getColonyByPosFromWorld(level,source)==colony,
                        "The raw seam must be in the native colony claim");
                    test.assertTrue(colony.getServerBuildingManager().getBuildings().values().stream()
                        .noneMatch(building->building.isInBuilding(source)),
                        "The raw seam must lie outside every native building footprint");
                }
                com.mojang.logging.LogUtils.getLogger().info("SHIRE_RAW_SOURCE verified three exposed claimed ore blocks outside native footprints at Hall x+20; no inventory inputs supplied");
            });
        }
        int deadline=earlyReadiness?480000:settlement?960000:valley?480000:rich?192000:48000;
        test.succeedWhen(()->{
            if(growth!=null && !strictMovement){growth.observe();}
            colony.getPackageManager().getCloseSubscribers().add(owner);
            test.assertTrue(!stopAtClaim && level.getGameTime()%200==0 && colony.getServerBuildingManager().getBuildings().values().stream()
                .anyMatch(b->b instanceof BuildingBuilder && b.getBuildingLevel()>0 && !b.getAllAssignedCitizen().isEmpty()
                    && style.equals(b.getStructurePack())) && style.equals(colony.getStructurePack()) && style.equals(hall.getStructurePack()),
                "Awaiting a completed staffed Builder");
            if(exposedIron){assertFoundingIronHarvested(test,center);}
            if(earlyReadiness){EarlyReadinessFoundingGameTest.check(test,colony,foundingTime,false);}
            else if(settlement){settlementReady(test,colony,false);}
            if(growth!=null){growth.report();}
            movement.finish();
        });
        for(int tick=4000;tick<deadline;tick+=4000){
            test.runAtTickTime(tick,()->com.backwards.colonyautopilot.GrowthDirector.planningStatus(colony).stream()
                .filter(line->line.startsWith("Hut item") || line.startsWith("First Builder supplies")).forEach(line->com.mojang.logging.LogUtils.getLogger().info("FOUNDING_CHECK {}",line)));
        }
        if (settlement) {
            // Witness world-age milestones separately from the colony-age settlement gate.
            test.runAfterDelay(Math.max(1,480000L-level.getGameTime()),
                () -> EarlyReadinessFoundingGameTest.progress(test,colony,foundingTime));
            test.runAfterDelay(Math.max(1,960000L-level.getGameTime()),
                () -> EarlyReadinessFoundingGameTest.progressDayForty(test,colony,foundingTime));
            for (int tick = 12000; tick < deadline; tick += 12000) {
                int elapsed = tick;
                test.runAtTickTime(tick, () -> {
                    var fieldRecord = level.getBlockEntity(hall.getID());
                    if (fieldRecord == null) { return; }
                    var plots = fieldRecord.getPersistentData().getLongArray("colonyautopilot:founding_wheat_plots");
                    var fields = java.util.Arrays.stream(plots).limit(96).mapToObj(BlockPos::of).collect(
                        java.util.stream.Collectors.groupingBy(pos -> {
                            if (!level.isLoaded(pos)) { return "unloaded"; }
                            var crop = level.getBlockState(pos.above());
                            if (crop.getBlock() instanceof net.minecraft.world.level.block.CropBlock plant) {
                                return plant.isMaxAge(crop) ? "ripe" : "growing";
                            }
                            return crop.isAir() ? "empty" : "other";
                        }, java.util.stream.Collectors.counting()));
                    var residents = colony.getCitizenManager().getCitizens().stream().limit(24).map(person ->
                        "#" + person.getId() + " food=" + (int)person.getSaturation() + " " + person.getEntity().map(e ->
                           e.blockPosition().subtract(hall.getID()).toShortString() + " navDone=" + e.getNavigation().isDone()
                           + " state=" + (e instanceof com.minecolonies.core.entity.citizen.EntityCitizen actor
                             ? actor.getCitizenAI().getState().toString() : "unknown")).orElse("absent")
                        + " " + foundingStock(person.getInventory())).toList();
                    com.mojang.logging.LogUtils.getLogger().info("FOUNDING_FOOD tick={} fields={} hall={} workers={}",
                        elapsed, fields, foundingStock(hall.getItemHandlerCap()), residents);
                    for (var site : colony.getServerBuildingManager().getBuildings().values()) {
                        if (!(site instanceof BuildingBuilder builder) || !builder.hasWorkOrder()) { continue; }
                        var crew = builder.getAllAssignedCitizen().stream()
                            .filter(c -> c.getJob() != null && c.getJob().getWorkerAI() != null)
                            .map(c -> c.getJob().getWorkerAI().getState()).toList();
                        var open = builder.getNeededResources().values().stream()
                            .filter(line -> line.getAmount() > line.getAvailable() + line.getAmountInDelivery())
                            .limit(64).map(line -> line.getItemStack().getItem() + "="
                                + (line.getAmount() - line.getAvailable() - line.getAmountInDelivery())).toList();
                        com.mojang.logging.LogUtils.getLogger().info("FOUNDING_BILL tick={} order={} state={} nativeShortfall={}",
                            elapsed, builder.getWorkOrder().getID(), crew, open);
                    }
                });
            }
        }
        if(earlyReadiness){
            for(int tick=24000;tick<deadline;tick+=24000){
                test.runAtTickTime(tick,()->{EarlyReadinessFoundingGameTest.progress(test,colony,foundingTime);growth.report();});
            }
        }
        final Runnable finalObservation=()->{
            if(growth!=null){growth.report();}
            movement.finish();
            var snapshot=ColonyDashboard.capture(colony);
            if(earlyReadiness){EarlyReadinessFoundingGameTest.check(test,colony,foundingTime,true);}
            else if(settlement){settlementReady(test,colony,true);}
            if(stopAtClaim){
                var builders=colony.getServerBuildingManager().getBuildings().values().stream()
                    .filter(BuildingBuilder.class::isInstance).map(BuildingBuilder.class::cast).toList();
                test.assertTrue(builders.size()==1,"Expected exactly one autonomously placed Builder's Hut");
                var builder=builders.getFirst();
                test.assertTrue(!builder.getAllAssignedCitizen().isEmpty(),"The founding Builder's Hut has no worker");
                test.assertTrue(builder.getBuildingLevel()>0 || colony.getWorkManager().getWorkOrders().values().stream()
                    .anyMatch(order->order.isClaimed() && builder.getID().equals(order.getClaimedBy())
                    && builder.getID().equals(order.getLocation()) && order.getTargetLevel()==1),"Missing claimed level-one founding order");
                test.succeed();
                return;
            }
            test.assertTrue(colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(b ->
                b instanceof BuildingBuilder && b.getBuildingLevel()>0 && !b.getAllAssignedCitizen().isEmpty()
                    && style.equals(b.getStructurePack())) && style.equals(colony.getStructurePack()) && style.equals(hall.getStructurePack()),
                "After "+deadline+" ticks: citizens="+colony.getCitizenManager().getCurrentCitizenCount()
                +", orders="+colony.getWorkManager().getWorkOrders().size()+", planning="+snapshot.sections()
                +", construction bill="+colony.getServerBuildingManager().getBuildings().values().stream()
                  .filter(BuildingBuilder.class::isInstance).map(BuildingBuilder.class::cast)
                  .flatMap(b->b.getNeededResources().values().stream()).map(r->r.getAmount()+" × "+r.getItemStack()).toList()
                +", remaining trunks="+java.util.stream.IntStream.rangeClosed(-2,2).mapToObj(index->{
                    var base=center.offset(index*6,0,8);
                    return java.util.stream.IntStream.range(0,4).filter(y->level.getBlockState(base.above(y)).is(Blocks.OAK_LOG)).boxed().toList();
                }).toList()
                +", hall inventory="+java.util.stream.IntStream.range(0,tile.getInventory().getSlots()).mapToObj(i->tile.getInventory().getStackInSlot(i))
                  .filter(s->!s.isEmpty()).toList()+", citizens="+colony.getCitizenManager().getCitizens().stream()
                  .map(c->c.getEntity().map(e->e.blockPosition().subtract(center)+" navDone="+e.getNavigation().isDone()).orElse("unloaded")).toList()
                +", holds="+com.backwards.colonyautopilot.GrowthDirector.planningStatus(colony));
            if(exposedIron){assertFoundingIronHarvested(test,center);}
            test.succeed();
        };
        if(earlyReadiness){
            // The arrival clock is absolute world game time, not time since this fixture began.
            // Preserve that deadline even when native test/pack startup consumed a few ticks.
            test.runAfterDelay(Math.max(1,480000L-level.getGameTime()),finalObservation);
        }else {test.runAtTickTime(deadline,finalObservation);}
    }

    private static void exposeFoundingIron(net.minecraft.server.level.ServerLevel level,BlockPos center,int x){
        for(int z=-7;z<0;z+=3){level.setBlockAndUpdate(center.offset(x,1,z),Blocks.IRON_ORE.defaultBlockState());}
    }

    private static void assertFoundingIronHarvested(GameTestHelper test,BlockPos center){
        test.assertTrue(java.util.stream.IntStream.of(-7,-4,-1)
            .anyMatch(z->!test.getLevel().getBlockState(center.offset(20,1,z)).is(Blocks.IRON_ORE)),
            "The Shire rack bill must use a genuinely harvested raw iron source");
    }

    static void settlementReady(GameTestHelper test,Colony colony,boolean report){
        var huts=colony.getServerBuildingManager().getBuildings().values().stream().filter(b->b.getBuildingLevel()>0).toList();
        var staffed=huts.stream().filter(b->!b.getAllAssignedCitizen().isEmpty())
            .map(b->b.getBuildingType().getBuildingBlock()).collect(java.util.stream.Collectors.toSet());
        boolean homes=huts.stream().anyMatch(b->b.getBuildingType().getBuildingBlock()==ModBlocks.blockHutHome);
        boolean food=java.util.stream.Stream.of(ModBlocks.blockHutFarmer,ModBlocks.blockHutFisherman,ModBlocks.blockHutSwineHerder,
            ModBlocks.blockHutChickenHerder,ModBlocks.blockHutCowboy,ModBlocks.blockHutShepherd,ModBlocks.blockHutRabbitHutch,
            ModBlocks.blockHutPlantation,ModBlocks.blockHutBaker,ModBlocks.blockHutBeekeeper,ModBlocks.blockHutKitchen).anyMatch(staffed::contains);
        var completedResearch=colony.getResearchManager().getResearchTree() instanceof com.minecolonies.core.research.LocalResearchTree tree
            ? tree.getCompletedList():java.util.List.<net.minecraft.resources.ResourceLocation>of();
        boolean research=completedResearch.stream().anyMatch(id->id.getNamespace().equals("minecolonies"));
        var counters=com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule.class;
        boolean timber=false,stone=false,tools=false;
        for(var hut:huts){
            var module=hut.getModule(counters);
            if(module==null || hut.getAllAssignedCitizen().isEmpty()){continue;}
            var kind=hut.getBuildingType().getBuildingBlock();
            var stats=module.getBuildingStatisticsManager();
            if(kind==ModBlocks.blockHutLumberjack){timber|=stats.getStatTotal(com.minecolonies.api.util.constant.StatisticsConstants.TREE_CUT)>0;}
            if(kind==ModBlocks.blockHutMiner){stone|=stats.getStatTotal(com.minecolonies.api.util.constant.StatisticsConstants.BLOCKS_MINED)>0;}
            if(kind==ModBlocks.blockHutBlacksmith){
                // Pinned MineColonies records item display names, including spaces.
                // Check only this staffed smith's native totals, exactly as in prepared growth.
                tools|=net.minecraft.core.registries.BuiltInRegistries.ITEM.stream()
                    .filter(item -> item instanceof net.minecraft.world.item.DiggerItem)
                    .map(item -> com.minecolonies.api.util.constant.StatisticsConstants.ITEMS_CRAFTED_DETAIL+";"
                        +new net.minecraft.world.item.ItemStack(item).getHoverName().getString())
                    .anyMatch(key -> stats.getStatTotal(key)>0);
            }
        }
        boolean complete=homes && food && timber && stone && tools && staffed.contains(ModBlocks.blockHutUniversity) && research;
        if(!complete && report){
            var bills=colony.getServerBuildingManager().getBuildings().values().stream().filter(BuildingBuilder.class::isInstance).map(BuildingBuilder.class::cast).filter(BuildingBuilder::hasWorkOrder)
                .map(b->b.getWorkOrder().getLocation()+" remaining="+b.getNeededResources().values().stream()
                    .map(line->line.getAmount()+"x "+line.getItemStack()).toList()+" worker state="+b.getAllAssignedCitizen().stream()
                    .filter(c->c.getJob()!=null && c.getJob().getWorkerAI()!=null).map(c->c.getJob().getWorkerAI().getState()).toList()).toList();
            var hall=colony.getServerBuildingManager().getTownHall();
            var hallTile=hall==null?null:test.getLevel().getBlockEntity(hall.getID());
            var forage=hallTile==null?"unknown":hallTile.getPersistentData().getString("colonyautopilot:forage_status");
            var hunger=colony.getCitizenManager().getCitizens().stream()
                .map(c->"#"+c.getId()+" saturation="+c.getSaturation()+" at "+c.getEntity().map(e->e.blockPosition().toShortString()).orElse("unloaded")).toList();
            var detail="Unattended settlement: completed native research="+research+" "+completedResearch+", forage="+forage+", citizens="+hunger+", residence="+homes+", staffed food="+food+", staffed huts="+staffed
                +", specialist output: logs="+timber+", mined blocks="+stone+", smith tools="+tools+", construction="+bills+", planner="+com.backwards.colonyautopilot.GrowthDirector.planningStatus(colony);
            com.mojang.logging.LogUtils.getLogger().warn("{}",detail);
            test.fail(detail.substring(0,Math.min(850,detail.length())));
        }
        test.assertTrue(complete,"Waiting for housing, staffed production and completed research");
    }
}
