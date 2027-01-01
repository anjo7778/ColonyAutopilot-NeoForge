package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.storage.StructurePacks;
import com.ldtteam.structurize.placement.StructurePlacer;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.util.LoadOnlyStructureHandler;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.workorders.WorkOrderDecoration;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import java.util.UUID;

@GameTestHolder("colonyautopilot_wall")
@PrefixGameTestTemplate(false)
public final class FirstWallGameTest {
    record FinishedSection(String path, BlockPos start, BlockPos end) {}
    record FinishedWall(Colony colony, BlockPos center, java.util.List<FinishedSection> sections) {}
    @GameTest(template="colony",timeoutTicks=24000)
    public static void staffedBuilderReceivesFundedFirstWallOrder(GameTestHelper test) {
        run(test,false);
    }

    static void run(GameTestHelper test,boolean requireCompletion) {
        run(test,requireCompletion,1);
    }
    static void run(GameTestHelper test,boolean requireCompletion,int sectionCount) {
        run(test,requireCompletion,sectionCount,null);
    }
    static void run(GameTestHelper test,boolean requireCompletion,int sectionCount,
                    java.util.function.Predicate<FinishedWall> verifyFinished) {
        var level=test.getLevel();
        if(sectionCount>1){
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false,level.getServer());
            level.setDayTime(2000);
        }
        String pack="Caledonia", path="walls/gates/single1.blueprint";
        if(StructurePacks.getStructurePack(pack)==null){
            test.runAfterDelay(10,()->run(test,requireCompletion,sectionCount,verifyFinished));return;
        }
        var center=test.absolutePos(new BlockPos(5,12,5));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.fromString("8915a72a-3b95-43fb-ac16-0700288e1bf4"),"WallOwner"));
        owner.setPos(center.getX()+0.5,center.getY(),center.getZ()+0.5);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,center,owner,"Wall test",pack);
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
        for(int x=(center.getX()-48)>>4;x<=(center.getX()+48)>>4;x++){
            for(int z=(center.getZ()-48)>>4;z<=(center.getZ()+48)>>4;z++){level.setChunkForced(x,z,true);}
        }
        NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",2);
        var builder=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,center.east(12),"fundamentals/builder",5);
        test.runAfterDelay(10,()->{
            var module=builder.getModule(WorkerBuildingModule.class);
            NativeStrategicGovernorGameTests.staff(test,colony,builder,module,center.east());
            if(sectionCount>1){
                var worker=builder.getAllAssignedCitizen().iterator().next();
                worker.getCitizenSkillHandler().incrementLevel(module.getPrimarySkill(),49);
                worker.getCitizenSkillHandler().incrementLevel(module.getSecondarySkill(),49);
            }
        });
        for(String pair:new String[]{"growth.enabled=false","autoupgrade.enabled=false","strategy.enabled=false","strategy.mode=auto",
            "cooperation.enabled=true","cooperation.publicWorks=true","planning.wallLayout=walled_town",
            "planning.firstWallDistance=32","planning.buildFirstWall=true"}){
            var entry=pair.split("=");
            test.assertTrue(ColonySettings.set(colony,ColonySettings.key(entry[0]),entry[1],"GameTest",false)==null,pair);
        }
        var future=StructurePacks.getBlueprintFuture(pack,path,level.registryAccess());
        var designs=java.util.stream.Stream.of(path,"walls/corners/corner_a.blueprint","walls/walls/long.blueprint")
            .map(p->StructurePacks.getBlueprintFuture(pack,p,level.registryAccess())).toList();
        var destination=center.north(32);
        boolean[] funded={false};
        Runnable[] restock={()->{}};
        BlockPos[] ordered={null};
        java.util.Map<BlockPos,net.minecraft.world.level.block.Block> masonry=new java.util.HashMap<>();
        var complete=new java.util.HashSet<BlockPos>();
        var finishedSections=new java.util.ArrayList<FinishedSection>();
        FinishedSection[] activeSection={null};
        test.runAtTickTime(200,()->{
            test.assertTrue(colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class).isEmpty(),"Unfunded wall order");
            var bp=future.getNow(null);
            test.assertTrue(bp!=null,"Missing installed Caledonia gate");
            var offset=bp.getPrimaryBlockOffset();
            var anchor=destination.offset(offset.getX()-bp.getSizeX()/2,
                com.ldtteam.structurize.blueprints.v1.BlueprintTagUtils.getGroundAnchorOffset(bp,1)-1,
                offset.getZ()-bp.getSizeZ()/2);
            var handler=new LoadOnlyStructureHandler(level,anchor,bp,RotationMirror.NONE);
            var placer=new StructurePlacer(handler);
            var rack=NativeStrategicGovernorGameTests.rack(test,builder);
            var stores=new java.util.ArrayList<net.neoforged.neoforge.items.IItemHandler>();
            stores.add(rack);
            for(var extra:java.util.List.of(builder.getID().south(),builder.getID().west(),builder.getID().north().west())){
                level.setBlockAndUpdate(extra,ModBlocks.blockRack.defaultBlockState());
                builder.registerBlockPosition(level.getBlockState(extra),extra,level);
                stores.add(((com.minecolonies.core.tileentities.TileEntityRack)level.getBlockEntity(extra)).getInventory());
            }
            if(requireCompletion){
                for(var tool:java.util.List.of(net.minecraft.world.item.Items.IRON_AXE,net.minecraft.world.item.Items.IRON_SHOVEL,
                    net.minecraft.world.item.Items.IRON_PICKAXE,net.minecraft.world.item.Items.BREAD)){
                    ItemHandlerHelper.insertItemStacked(rack,new net.minecraft.world.item.ItemStack(tool,tool==net.minecraft.world.item.Items.BREAD?32:1),false);
                }
            }
            for(var pos:BlockPos.betweenClosed(BlockPos.ZERO,new BlockPos(bp.getSizeX()-1,bp.getSizeY()-1,bp.getSizeZ()-1))){
                var state=bp.getBlockState(pos);
                if(state.isAir()){continue;}
                var at=handler.getProgressPosInWorld(pos);
                for(var stack:placer.getResourceRequirements(level,at,pos,state,bp.getTileEntityData(at,pos)).getRequiredItems()){
                    var left=stack.copy();
                    for(var storage:stores){left=ItemHandlerHelper.insertItemStacked(storage,left,false);if(left.isEmpty()){break;}}
                    test.assertTrue(left.isEmpty(),"Fixture racks full");
                }
            }
            funded[0]=true;
            if(sectionCount>1){
                var targets=new java.util.HashMap<com.minecolonies.api.crafting.ItemStorage,Integer>();
                for(var design:designs){
                    var print=design.getNow(null);
                    test.assertTrue(print!=null,"Missing funded wall design");
                    var reader=new LoadOnlyStructureHandler(level,anchor,print,RotationMirror.NONE);
                    var requirements=new StructurePlacer(reader);
                    var bill=new java.util.HashMap<com.minecolonies.api.crafting.ItemStorage,Integer>();
                    for(var p:BlockPos.betweenClosed(BlockPos.ZERO,new BlockPos(print.getSizeX()-1,print.getSizeY()-1,print.getSizeZ()-1))){
                        var state=print.getBlockState(p); if(state.isAir()){continue;}
                        var at=reader.getProgressPosInWorld(p);
                        for(var item:requirements.getResourceRequirements(level,at,p,state,print.getTileEntityData(at,p)).getRequiredItems()){
                            bill.merge(new com.minecolonies.api.crafting.ItemStorage(item.copyWithCount(1),1,false,true),item.getCount(),Integer::sum);
                        }
                    }
                    bill.forEach((item,count)->targets.merge(item,count,Math::max));
                }
                restock[0]=()->{
                    if(level.getGameTime()%400!=0){return;}
                    for(var tool:java.util.List.of(net.minecraft.world.item.Items.IRON_AXE,net.minecraft.world.item.Items.IRON_SHOVEL,
                        net.minecraft.world.item.Items.IRON_PICKAXE,net.minecraft.world.item.Items.BREAD)){
                        boolean available=false;
                        for(var storage:stores){for(int slot=0;slot<storage.getSlots();slot++){if(storage.getStackInSlot(slot).is(tool)){available=true;break;}}}
                        if(!available){ItemHandlerHelper.insertItemStacked(rack,new net.minecraft.world.item.ItemStack(tool,tool==net.minecraft.world.item.Items.BREAD?32:1),false);}
                    }
                    targets.forEach((material,count)->{
                        var sample=material.getItemStack(); int held=0;
                        for(var storage:stores){for(int i=0;i<storage.getSlots();i++){var stack=storage.getStackInSlot(i);if(net.minecraft.world.item.ItemStack.isSameItemSameComponents(stack,sample)){held+=stack.getCount();}}}
                        for(int missing=count+32-held;missing>0;missing-=sample.getMaxStackSize()){
                            var add=sample.copyWithCount(Math.min(sample.getMaxStackSize(),missing));
                            for(var storage:stores){add=ItemHandlerHelper.insertItemStacked(storage,add,false);if(add.isEmpty()){break;}}
                            if(!add.isEmpty()){break;}
                        }
                    });
                };
            }
        });
        for(int tick=1000;tick<24000;tick+=1000){
            test.runAtTickTime(tick,()->com.backwards.colonyautopilot.GrowthDirector.planningStatus(colony).stream()
                .filter(line->line.startsWith("First wall")).forEach(line->com.mojang.logging.LogUtils.getLogger().info("WALL_TEST {}",line)));
        }
        test.succeedWhen(()->{
            colony.getPackageManager().getCloseSubscribers().add(owner);
            if(complete.size()==sectionCount){
                test.assertTrue(verifyFinished==null || verifyFinished.test(new FinishedWall(colony,center,java.util.List.copyOf(finishedSections))),
                    "Native wall is complete; awaiting physical gate traversal");
                return;
            }
            restock[0].run();
            var orders=colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class);
            test.assertTrue(funded[0],"Waiting for native materials");
            if(requireCompletion && ordered[0]!=null && orders.stream().noneMatch(o->o.getLocation().equals(ordered[0]))){
                long installed=masonry.entrySet().stream().filter(e->level.getBlockState(e.getKey()).is(e.getValue())).count();
                test.assertTrue(!masonry.isEmpty() && installed==masonry.size(),
                    "Native order ended with "+installed+"/"+masonry.size()+" previously empty masonry positions built");
                test.assertTrue(complete.add(ordered[0]),"Duplicate completed wall order at "+ordered[0]);
                finishedSections.add(activeSection[0]);
                ordered[0]=null;masonry.clear();
                if(complete.size()==sectionCount){
                    test.assertTrue(verifyFinished==null || verifyFinished.test(new FinishedWall(colony,center,java.util.List.copyOf(finishedSections))),
                        "Native wall is complete; awaiting physical gate traversal");
                    return;
                }
            }
            test.assertTrue(orders.size()==1,"Awaiting funded wall order, completed "+complete.size()+"/"+sectionCount);
            var order=orders.getFirst();
            test.assertTrue(order.getStructurePath().startsWith("walls/") && order.canBuild(builder),"Unrelated work order");
            if(requireCompletion){
                if(ordered[0]==null){
                    var blueprint=order.getBlueprint();
                    test.assertTrue(blueprint!=null,"Waiting for the order blueprint");
                    ordered[0]=order.getLocation();
                    var start=ordered[0].subtract(blueprint.getPrimaryBlockOffset());
                    activeSection[0]=new FinishedSection(order.getStructurePath(),start,
                        start.offset(blueprint.getSizeX()-1,blueprint.getSizeY()-1,blueprint.getSizeZ()-1));
                    for(var rel:BlockPos.betweenClosed(BlockPos.ZERO,new BlockPos(blueprint.getSizeX()-1,blueprint.getSizeY()-1,blueprint.getSizeZ()-1))){
                        var state=blueprint.getBlockState(rel);
                        var at=start.offset(rel);
                        if(level.isEmptyBlock(at) && (state.is(net.minecraft.world.level.block.Blocks.STONE_BRICKS)
                            || state.is(net.minecraft.world.level.block.Blocks.COBBLESTONE)
                            || state.is(net.minecraft.world.level.block.Blocks.STONE_BRICK_STAIRS))){masonry.put(at,state.getBlock());}
                    }
                    com.mojang.logging.LogUtils.getLogger().info("WALL_BUILD {} at {} masonry targets {}",order.getStructurePath(),ordered[0],masonry.size());
                }
                test.fail("Waiting for physical gate completion at "+ordered[0].toShortString());
            }
        });
    }
}
