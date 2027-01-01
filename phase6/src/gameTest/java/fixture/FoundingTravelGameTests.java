package fixture;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_founding_travel")
@PrefixGameTestTemplate(false)
public final class FoundingTravelGameTests {
    @GameTest(template="colony",batch="founding_rack_walk",timeoutTicks=2200)
    public static void founderWalksAroundWallToSupplyRack(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(6400,80,10));
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("e1c58153-a7aa-4b7a-ae1c-ce33029edc91"),"RackWalker"));
        owner.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(center));
        level.addNewPlayer(owner);
        var manager=IColonyManager.getInstance();
        var colony=(Colony)manager.createColony(level,center,owner,"Founding rack walk","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
        var target=center.east(20);
        NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,target,"fundamentals/builder",1);
        for(var p:BlockPos.betweenClosed(target.offset(-2,0,-5),target.offset(-2,2,5))){level.setBlockAndUpdate(p,Blocks.COBBLESTONE.defaultBlockState());}
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,java.util.List.of(center.east(),center.south(),center.west()),true);
        person.setSaturation(20);
        var worker=person.getEntity().orElseThrow();
        var food=Class.forName("com.backwards.colonyautopilot.FoundingFood");
        var approach=food.getDeclaredMethod("approachSupplyRack",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class);
        var reach=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class);
        approach.setAccessible(true);reach.setAccessible(true);
        test.assertTrue(!(boolean)approach.invoke(null,level,worker,target),"The rack must start outside reach");
        test.succeedWhen(()->{
            level.setDayTime(3000); // Isolate daytime work; full settlement replay retains normal day/night.
            colony.getPackageManager().getCloseSubscribers().add(owner);
            try{test.assertTrue((boolean)reach.invoke(null,level,worker,target),"Waiting for real walking around the wall: "+worker.blockPosition()
                +" goals="+worker.goalSelector.getAvailableGoals().stream().filter(g->g.isRunning()).map(g->g.getGoal().getClass().getSimpleName()).toList()
                +" saturation="+person.getSaturation()+" target="+target);}
            catch(ReflectiveOperationException ex){throw new IllegalStateException(ex);}
            manager.deleteColonyByWorld(colony.getID(),false,level);
        });
    }

    @GameTest(template="colony",batch="founding_cattle",timeoutTicks=2200)
    public static void leatherRequiresAColonyBredCalf(GameTestHelper test) throws Exception {
        breedingAndLeather(test,false);
    }

    @GameTest(template="colony",batch="founding_open_cattle",timeoutTicks=6400)
    public static void unfencedCattleCanBeLedTogether(GameTestHelper test) throws Exception {
        breedingAndLeather(test,true);
    }

    private static void breedingAndLeather(GameTestHelper test,boolean openPasture) throws Exception {
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(openPasture?4936:8200,80,10));
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString(openPasture?
            "ca9ea922-5386-49a4-a126-5b985bb2fa82":"86eb8eb9-d005-4c9a-a9a7-b59ebd48c7e7"),"FoundingHerd"));
        owner.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(center));
        level.addNewPlayer(owner);
        var manager=IColonyManager.getInstance();
        var colony=(Colony)manager.createColony(level,center,owner,"Founding herd","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
        var pasture=center.east(22);
        level.setChunkForced(pasture.getX()>>4,pasture.getZ()>>4,true);
        for(var cell:BlockPos.betweenClosed(pasture.offset(-3,0,-8),pasture.offset(3,0,8))){
            if(openPasture){continue;}
            if(Math.abs(cell.getX()-pasture.getX())==3 || Math.abs(cell.getZ()-pasture.getZ())==8){level.setBlockAndUpdate(cell,Blocks.OAK_FENCE.defaultBlockState());}
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
        var rack=(TileEntityRack)level.getBlockEntity(center);
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,java.util.List.of(center.east(),center.south(),center.west(),center.north()),true);
        var worker=person.getEntity().orElseThrow();
        person.setSaturation(20);
        var herd=new java.util.ArrayList<net.minecraft.world.entity.animal.Cow>();
        for(int i=0;i<2;i++){
            var cow=net.minecraft.world.entity.EntityType.COW.create(level);
            cow.moveTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(pasture.south(openPasture?24*i-12:12*i-6)));
            level.addFreshEntity(cow);herd.add(cow);
        }
        var collect=Class.forName("com.backwards.colonyautopilot.FoundingLivestock").getDeclaredMethod("collect",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class);
        collect.setAccessible(true);
        person.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT,2));
        worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(pasture.west()));
        collect.invoke(null,colony,level,hall,rack,worker);
        test.assertTrue(!herd.getFirst().isInLove() && person.getInventory().getStackInSlot(0).getCount()==2,"Breeding must wait for the colony meal reserve");
        rack.getInventory().setStackInSlot(0,new ItemStack(Items.BREAD,8));
        person.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT));
        rack.getInventory().setStackInSlot(1,new ItemStack(Items.WHEAT));
        worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(center.south()));
        collect.invoke(null,colony,level,hall,rack,worker);
        test.assertTrue(rack.getInventory().getStackInSlot(1).isEmpty() && person.getInventory().getStackInSlot(0).getCount()==2,
            "One carried wheat and one available wheat cover both parents while the bread reserve is full");
        worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(pasture.west()));
        var first=collect.invoke(null,colony,level,hall,rack,worker);
        test.assertTrue("bringing the breeding pair together with real wheat".equals(first) && person.getInventory().getStackInSlot(0).getCount()==2,
            "Separated adults must approach the citizen before spending wheat: "+first);
        if(!openPasture){
            var cow=herd.getFirst();
            var lead=Class.forName("com.backwards.colonyautopilot.FoundingLivestock").getDeclaredMethod("lead",
                net.minecraft.world.entity.animal.Cow.class,net.minecraft.world.entity.animal.Cow.class,AbstractEntityCitizen.class);
            lead.setAccessible(true);
            cow.goalSelector.getAvailableGoals().stream().map(g->g.getGoal())
                .filter(g->g.getClass().getSimpleName().equals("CitizenTemptGoal")).toList().forEach(cow.goalSelector::removeGoal);
            worker.getInventoryCitizen().setHeldItem(net.minecraft.world.InteractionHand.MAIN_HAND,2);
            lead.invoke(null,cow,herd.getLast(),worker);
            test.assertTrue(cow.goalSelector.getAvailableGoals().stream().anyMatch(g->g.getGoal().getClass().getSimpleName().equals("CitizenTemptGoal")),
                "Clearing the displayed hand must not discard an active herding task with real carried wheat");
        }
        collect.invoke(null,colony,level,hall,rack,worker);
        String[] last={"waiting"};
        var second=colony.getCitizenManager().createAndRegisterCivilianData();
        second.setSaturation(20);
        colony.getCitizenManager().spawnOrCreateCivilian(second,level,java.util.List.of(center.east(),center.south(),center.west(),center.north()),true);
        var other=second.getEntity().orElseThrow();
        second.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT,2));
        test.assertTrue(collect.invoke(null,colony,level,hall,rack,other)==null
            && second.getInventory().getStackInSlot(0).getCount()==2,"A second citizen must leave the active herder in control of the cattle");
        var grown=new java.util.concurrent.atomic.AtomicReference<net.minecraft.world.entity.animal.Cow>();
        test.succeedWhen(()->{
            level.setDayTime(3000); // Isolate daytime work; full settlement replay retains normal day/night.
            colony.getPackageManager().getCloseSubscribers().add(owner);
            if(grown.get()!=null){
                var calf=grown.get();
                if(calf.isAlive()){
                    worker.setPos(calf.position().add(.8,0,0));
                    try{collect.invoke(null,colony,level,hall,rack,worker);}
                    catch(ReflectiveOperationException ex){throw new IllegalStateException("harvest fixture",ex);}
                    test.assertTrue(false,"Waiting for the citizen to harvest the mature colony-bred cow");
                }
                test.assertTrue(herd.stream().allMatch(c->c.isAlive() && c.getHealth()==c.getMaxHealth()),"Harvesting must preserve both parents");
                test.assertTrue(java.util.stream.IntStream.range(0,person.getInventory().getSlots()).anyMatch(i->person.getInventory().getStackInSlot(i).is(Items.LEATHER)),
                    "The citizen must collect real leather from the native death drops");
                manager.deleteColonyByWorld(colony.getID(),false,level);
                return;
            }
            if(level.getGameTime()%40==0){
                try{last[0]=String.valueOf(collect.invoke(null,colony,level,hall,rack,worker));}
                catch(ReflectiveOperationException ex){throw new IllegalStateException("cattle fixture",ex);}
                // Native idle work can clear a citizen's displayed item during the trip.
                worker.getInventoryCitizen().setHeldItem(net.minecraft.world.InteractionHand.MAIN_HAND,2);
            }
            var young=level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class,new net.minecraft.world.phys.AABB(center).inflate(48),
                cow->cow.isBaby() && cow.getPersistentData().getInt("colonyautopilot:founding_calf")==colony.getID());
            test.assertTrue(!young.isEmpty(),"Waiting for actual vanilla breeding: "+last[0]+"; worker="+worker.blockPosition()+", wheat="+person.getInventory().getStackInSlot(0)+", meal="+person.getSaturation()+", herd="+herd.stream().map(c->c.blockPosition()+"/"+c.getAge()+"/"+c.getInLoveTime()+"/"+c.getPersistentData().getInt("colonyautopilot:founding_cattle_fed")).toList());
            test.assertTrue(person.getInventory().getStackInSlot(0).isEmpty(),"Two parents must consume two wheat");
            test.assertTrue(herd.stream().allMatch(c->c.isAlive() && c.getHealth()==c.getMaxHealth() && !c.getPersistentData().contains("colonyautopilot:founding_calf")),"Breeding stock was harmed or marked for harvesting");
            test.assertTrue(young.getFirst().getHealth()==young.getFirst().getMaxHealth(),"A calf must be left to mature");
            // Accelerate only maturation in this focused test. Breeding, damage and
            // the vanilla seeded death loot table still run through the actual server.
            var calf=young.getFirst();
            var tag=calf.saveWithoutId(new net.minecraft.nbt.CompoundTag());
            tag.putString("DeathLootTable","minecraft:entities/cow");
            tag.putLong("DeathLootTableSeed",42L);
            calf.load(tag);
            calf.setAge(0);
            grown.set(calf);
            test.assertTrue(false,"Waiting for the real harvesting step");
        });
    }
    @GameTest(template="colony",batch="starving_field_walk",timeoutTicks=5000)
    public static void starvingAdultReturnsWithARealMealFromDistantWheat(GameTestHelper test) throws Exception {
        fieldWalk(test,false);
    }

    @GameTest(template="colony",batch="founding_shared_oven",timeoutTicks=1800)
    public static void fedFounderReturnsToBakeTwoPaidLoaves(GameTestHelper test) throws Exception{
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(900,80,30));
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.randomUUID(),"FoundingBaker"));
        owner.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at));level.addNewPlayer(owner);
        var manager=IColonyManager.getInstance();
        var colony=(Colony)manager.createColony(level,at,owner,"Shared founding meals","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        level.setChunkForced(at.getX()>>4,at.getZ()>>4,true);
        level.setChunkForced((at.getX()+12)>>4,at.getZ()>>4,true);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
        var rack=(TileEntityRack)level.getBlockEntity(at);
        level.setBlockAndUpdate(at.west(),Blocks.CRAFTING_TABLE.defaultBlockState());
        rack.getPersistentData().putLong("colonyautopilot:founding_table",at.west().asLong());
        rack.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT,6));
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,java.util.List.of(at.east(),at.north(),at.south(),at.east(3)),true);
        var actor=person.getEntity().orElseThrow();
        person.setSaturation(20);
        // Reproduce the excavated level-zero Hall: both blocks are suspended,
        // and their upper faces offer a stand that a citizen below cannot reach.
        for(var floor:BlockPos.betweenClosed(at.offset(-5,-4,-3),at.offset(12,-4,3))){
            level.setBlockAndUpdate(floor,Blocks.DIRT.defaultBlockState());
            for(int n=1;n<=3;n++){level.setBlockAndUpdate(floor.above(n),Blocks.AIR.defaultBlockState());}
        }
        actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.east(10).below(3)));
        var bake=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("foundingMealCraft",IColony.class,ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,ItemStack.class,boolean.class);
        bake.setAccessible(true);
        var start=bake.invoke(null,colony,level,hall,actor,new ItemStack(Items.BREAD),false);
        test.assertTrue(rack.getInventory().getStackInSlot(0).getCount()==6,"Starting a distant errand cannot bake remotely: "+start);
        test.succeedWhen(()->{
            level.setDayTime(3000); // Isolate daytime work; full settlement replay retains normal day/night.
            colony.getPackageManager().getCloseSubscribers().add(owner);
            int loaves=0,grain=0;
            for(int i=0;i<rack.getInventory().getSlots();i++){
                var stack=rack.getInventory().getStackInSlot(i);
                if(stack.is(Items.BREAD)){loaves+=stack.getCount();}
                if(stack.is(Items.WHEAT)){grain+=stack.getCount();}
            }
            test.assertTrue(loaves==2 && grain==0,"A fed founder must finish the shared baking errand: "+loaves+" bread, "+grain+" wheat at "+actor.blockPosition());
            for(int slot=0;slot<person.getInventory().getSlots();slot++){
                person.getInventory().setStackInSlot(slot,new ItemStack(Items.WHEAT_SEEDS,64));
            }
            person.setSaturation(0);
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.below(3)));
            try{bake.invoke(null,colony,level,hall,actor,new ItemStack(Items.BREAD),true);}
            catch(ReflectiveOperationException ex){throw new IllegalStateException("full inventory meal fixture",ex);}
            int left=java.util.stream.IntStream.range(0,rack.getInventory().getSlots()).map(i->{
                var stack=rack.getInventory().getStackInSlot(i);return stack.is(Items.BREAD)?stack.getCount():0;
            }).sum();
            test.assertTrue(left==1 && person.getSaturation()>0,"A hungry citizen with full pockets must eat exactly one real loaf at the rack");
            manager.deleteColonyByWorld(colony.getID(),false,level);
        });
    }

    @GameTest(template="colony",batch="excavated_hall_meal",timeoutTicks=6500)
    public static void trappedFounderPaysForOneStepBeforeReturningWithFood(GameTestHelper test) throws Exception {
        fieldWalk(test,true);
    }

    @GameTest(template="colony",batch="staffed_founding_meal",timeoutTicks=6500)
    public static void staffedBuilderHarvestsAndCooksForHungryGuard(GameTestHelper test) throws Exception {
        fieldWalk(test,false,true);
    }

    private static void fieldWalk(GameTestHelper test,boolean trapped) throws Exception {
        fieldWalk(test,trapped,false);
    }

    private static void fieldWalk(GameTestHelper test,boolean trapped,boolean staffed) throws Exception {
        var level=test.getLevel();
        var hallPos=test.absolutePos(new BlockPos(staffed?15000:trapped?540:300,80,6));
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString(staffed?"c533755c-6d7c-4c46-8670-535f71a40013":trapped?"c533755c-6d7c-4c46-8670-535f71a40012":"6e411398-adf4-443c-9e24-dbf74597c213"),trapped?"PitWalker":"FieldWalker"));
        owner.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(hallPos));
        owner.setInvulnerable(true);
        level.addNewPlayer(owner);
        var manager=IColonyManager.getInstance();
        var colony=(Colony)manager.createColony(level,hallPos,owner,"Hunger recovery","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,hallPos);
        for(int x=(hallPos.getX()-8)>>4;x<=(hallPos.getX()+32)>>4;x++){
            for(int z=(hallPos.getZ()-8)>>4;z<=(hallPos.getZ()+8)>>4;z++){level.setChunkForced(x,z,true);}
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,hallPos,"fundamentals/townhall",1);
        hall.setBuildingLevel(0);
        var rack=(TileEntityRack)level.getBlockEntity(hallPos);
        level.setBlockAndUpdate(hallPos.west(),Blocks.CRAFTING_TABLE.defaultBlockState());
        rack.getPersistentData().putLong("colonyautopilot:founding_table",hallPos.west().asLong());
        var field=hallPos.east(25);
        var soil=new long[9];
        for(int i=0;i<soil.length;i++){
            var crop=field.offset(i%3,0,i/3);
            soil[i]=crop.below().asLong();
            level.setBlockAndUpdate(crop.below(),Blocks.FARMLAND.defaultBlockState());
            level.setBlockAndUpdate(crop,Blocks.WHEAT.defaultBlockState().setValue(net.minecraft.world.level.block.CropBlock.AGE,7));
        }
        rack.getPersistentData().putLongArray("colonyautopilot:founding_wheat_plots",soil);
        for(var at:BlockPos.betweenClosed(hallPos.offset(-3,-1,1),hallPos.offset(3,-1,4))){level.removeBlock(at,false);}
        var data=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(data,level,java.util.List.of(hallPos.east(),hallPos.north(),hallPos.east(3),hallPos.north(3),hallPos),true);
        var actor=data.getEntity().orElseThrow(()->new IllegalStateException("Native field worker did not spawn"));
        if(!trapped){
            // One bare cell beside ripe wheat previously remained empty while the
            // well-fed farmer repeatedly harvested and walked back to the Hall.
            level.setBlockAndUpdate(field,Blocks.AIR.defaultBlockState());
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(field.west()));
            data.setSaturation(20);
            data.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT_SEEDS));
            var tend=Class.forName("com.backwards.colonyautopilot.FoundingGrain").getDeclaredMethod("work",IColony.class,ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class);
            tend.setAccessible(true);
            tend.invoke(null,colony,level,hall,actor);
            test.assertTrue(level.getBlockState(field).is(Blocks.WHEAT) && data.getInventory().getStackInSlot(0).isEmpty(),
                "A fed citizen must plant the reachable empty cell with one real seed before the next harvest trip");
        }
        actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(hallPos.south(2).below()));
        if(trapped){
            for(var at:BlockPos.betweenClosed(hallPos.offset(-5,-2,-5),hallPos.offset(5,-1,5))){
                level.setBlockAndUpdate(at,Blocks.AIR.defaultBlockState());
                if(at.getY()==hallPos.getY()-2){level.setBlockAndUpdate(at.below(),Blocks.DIRT.defaultBlockState());}
            }
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(hallPos.south(2).below(2)));
            data.getInventory().insertItem(0,new ItemStack(Items.COBBLESTONE),false);
            var order=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,hall);
            colony.getWorkManager().addWorkOrder(order,true);
        }
        data.setSaturation(0);
        com.minecolonies.api.colony.ICitizenData recipient=data;
        if(staffed){
            var builder=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,hallPos.west(18),"fundamentals/builder",1);
            test.assertTrue(builder.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class).assignCitizen(data),"The helper must be a real employed Builder");
            data.setSaturation(12);
            var guard=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(guard,level,java.util.List.of(hallPos.north(2),hallPos.east(2)),true);
            test.assertTrue(guard.getEntity().isPresent(),"The hungry guard must spawn");
            guard.setSaturation(0);
            var tower=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutGuardTower,hallPos.north(18),"military/guardtower",1);
            var seat=tower.getModuleMatching(com.minecolonies.core.colony.buildings.modules.GuardBuildingModule.class,module->module.getJobEntry()==com.minecolonies.api.colony.jobs.ModJobs.knight.get());
            test.assertTrue(seat.assignCitizen(guard),"The hungry citizen must hold the real guard job");
            recipient=guard;
        }
        final var hungryCitizen=recipient;
        var review=Class.forName("com.backwards.colonyautopilot.FoundingFood").getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class);
        review.setAccessible(true);
        BlockPos[] exit={null};
        boolean[] visited={false};
        String[] action={""};
        test.succeedWhen(()->{
            level.setDayTime(3000); // Isolate daytime work; full settlement replay retains normal day/night.
            colony.getPackageManager().getCloseSubscribers().add(owner);
            if(exit[0]!=null){
                test.assertTrue(level.isEmptyBlock(exit[0]),"Waiting for safe removal after cancellation and a permanent alternative exit");
                int returned=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(exit[0]).inflate(2))
                    .stream().map(net.minecraft.world.entity.item.ItemEntity::getItem).filter(s->s.is(Items.COBBLESTONE)).mapToInt(ItemStack::getCount).sum();
                test.assertTrue(returned==1,"Cleanup should return the single paid stone");
                manager.deleteColonyByWorld(colony.getID(),false,level);
                return;
            }
            if(actor.blockPosition().distSqr(field)<36){visited[0]=true;}
            if(level.getGameTime()%40==0){
                try{action[0]=String.valueOf(review.invoke(null,colony,level,hall));}
                catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
            }
            test.assertTrue(visited[0] && hungryCitizen.getSaturation()>0,"Waiting for hungry adult to walk to wheat and eat: "+actor.blockPosition()+" "+action[0]);
            long harvested=java.util.Arrays.stream(soil).mapToObj(BlockPos::of).map(BlockPos::above)
                .filter(p->!level.getBlockState(p).is(Blocks.WHEAT) || level.getBlockState(p).getValue(net.minecraft.world.level.block.CropBlock.AGE)<7).count();
            test.assertTrue(harvested>=3,"A funded loaf requires at least three real wheat harvests");
            if(trapped){
                long steps=BlockPos.betweenClosedStream(hallPos.offset(-5,-2,-5),hallPos.offset(5,-2,5)).filter(p->level.getBlockState(p).is(Blocks.COBBLESTONE)).count();
                test.assertTrue(steps==1 && java.util.stream.IntStream.range(0,data.getInventory().getSlots()).noneMatch(i->data.getInventory().getStackInSlot(i).is(Items.COBBLESTONE)),
                    "One physical cobblestone must pay for the single excavation exit");
                exit[0]=BlockPos.betweenClosedStream(hallPos.offset(-5,-2,-5),hallPos.offset(5,-2,5))
                    .filter(p->level.getBlockState(p).is(Blocks.COBBLESTONE)).findFirst().orElseThrow().immutable();
                var order=colony.getWorkManager().getWorkOrdersOfType(com.minecolonies.core.colony.workorders.WorkOrderBuilding.class)
                    .stream().filter(o->o.getLocation().equals(hallPos)).findFirst().orElseThrow();
                colony.getWorkManager().removeWorkOrder(order);
                for(var neighbor:net.minecraft.core.Direction.Plane.HORIZONTAL){
                    var pos=exit[0].relative(neighbor);
                    if(level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above())){level.setBlockAndUpdate(pos,Blocks.DIRT.defaultBlockState());}
                }
                actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(field.west()));
                test.assertTrue(false,"Started the safe cleanup check");

            }
            manager.deleteColonyByWorld(colony.getID(),false,level);
        });
    }

    @GameTest(template="colony",batch="founding_cane",timeoutTicks=2400)
    public static void founderBringsRegrownCaneToHall(GameTestHelper test) throws Exception {
        checkShoreGathering(test,false);
    }

    @GameTest(template="colony",batch="founding_glass",timeoutTicks=3600)
    public static void founderMinesSandAndSmeltsRealGlass(GameTestHelper test) throws Exception {
        checkShoreGathering(test,true);
    }

    @GameTest(template="colony",batch="founding_gravel",timeoutTicks=3600)
    public static void founderCollectsRealExposedGravel(GameTestHelper test) throws Exception {
        checkShoreGathering(test,false,true);
    }

    private static void checkShoreGathering(GameTestHelper test,boolean glass) throws Exception {
        checkShoreGathering(test,glass,false);
    }

    private static void checkShoreGathering(GameTestHelper test,boolean glass,boolean gravel) throws Exception {
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(gravel?-5000:glass?-1400:-800,80,6));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString(gravel?"2a195ea8-91f9-470d-897f-96e177f07313":glass?"83c0cd67-dae5-4444-9a48-e3a06507c689":"fab82256-7e03-4dd2-9bbb-0f385be2704e"),glass?"GlassWorker":"FoundingReed"));
        owner.setPos(center.getX()+.5,center.getY(),center.getZ()+.5);
        level.addNewPlayer(owner);
        var colony=(Colony)manager.createColony(level,center,owner,"Founding cane","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
        for(int cx=(center.getX()-4)>>4;cx<=(center.getX()+4)>>4;cx++){
            for(int cz=(center.getZ()-4)>>4;cz<=(center.getZ()+4)>>4;cz++){level.setChunkForced(cx,cz,true);}
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
        var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
        citizen.setSaturation(20);
        colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,java.util.List.of(center.east(),center.north(),center.west(),center.south(),center),true);
        var actor=citizen.getEntity().orElseThrow(()->new IllegalStateException("Native citizen failed to spawn beside the test Town Hall"));
        var rack=(TileEntityRack)level.getBlockEntity(center);
        var inv=rack.getInventory();
        var cane=center.east(16);
        level.setChunkForced(cane.getX()>>4,cane.getZ()>>4,true);
        level.setBlockAndUpdate(cane.below(),Blocks.SAND.defaultBlockState());
        level.setBlockAndUpdate(cane.below().east(),Blocks.WATER.defaultBlockState());
        level.setBlockAndUpdate(cane,Blocks.SUGAR_CANE.defaultBlockState());
        level.setBlockAndUpdate(cane.above(),Blocks.SUGAR_CANE.defaultBlockState());
        var sand=cane.north(2);
        if(gravel){
            for(var p:BlockPos.betweenClosed(sand.below().north(3),sand.below().east(2))){level.setBlockAndUpdate(p,Blocks.GRAVEL.defaultBlockState());}
        }
        if(glass){
            level.setBlockAndUpdate(sand.below(),Blocks.SAND.defaultBlockState());
            inv.insertItem(0,new ItemStack(Items.FURNACE),false);
            inv.insertItem(1,new ItemStack(Items.COAL),false);
        }
        var furnace=Class.forName("com.backwards.colonyautopilot.FoundingSmelting").getDeclaredMethod("fire",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class,net.minecraft.world.item.Item.class);
        furnace.setAccessible(true);
        var raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
        var caneType=java.util.Arrays.stream(raw.getEnumConstants()).filter(v->v.toString().equals(gravel?"GRAVEL":"CANE")).findFirst().orElseThrow();
        var gathering=Class.forName("com.backwards.colonyautopilot.FoundingTimber").getDeclaredMethod("gather",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class,raw);
        gathering.setAccessible(true);
        String[] last={"idle"};
        test.succeedWhen(()->{
            level.setDayTime(3000); // Isolate daytime work; full settlement replay retains normal day/night.
            colony.getPackageManager().getCloseSubscribers().add(owner);
            if(level.getGameTime()%10==0){
                try{last[0]=glass?(String)furnace.invoke(null,colony,level,hall,rack,actor,Items.GLASS)
                    :(String)gathering.invoke(null,colony,level,hall,rack,actor,caneType);}
                catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
            }
            if(gravel){
                int collected=java.util.stream.IntStream.range(0,inv.getSlots()).mapToObj(inv::getStackInSlot).filter(s->s.is(Items.GRAVEL)).mapToInt(ItemStack::getCount).sum();
                test.assertTrue(collected>0,"Waiting for physical gravel harvesting and return: "+last[0]);
                long remaining=java.util.stream.StreamSupport.stream(BlockPos.betweenClosed(sand.below().north(3),sand.below().east(2)).spliterator(),false)
                    .filter(p->level.getBlockState(p).is(Blocks.GRAVEL)).count();
                test.assertTrue(collected<=12-remaining && level.getBlockState(cane).is(Blocks.SUGAR_CANE),"Collected gravel must come from broken terrain without clearing the planted cane");
            }else if(glass){
                test.assertTrue(java.util.stream.IntStream.range(0,inv.getSlots()).mapToObj(inv::getStackInSlot).anyMatch(s->s.is(Items.GLASS) && s.getCount()==1),"Waiting for one real glass block: "+last[0]);
                test.assertTrue(!level.getBlockState(sand.below()).is(Blocks.SAND) && level.getBlockState(cane.below()).is(Blocks.SAND),"Harvest the exposed sand and leave the planted shore intact");
            }else{
                test.assertTrue(java.util.stream.IntStream.range(0,inv.getSlots()).mapToObj(inv::getStackInSlot).anyMatch(stack->stack.is(Items.SUGAR_CANE)),
                    "The founder must bring the harvested cane to Hall storage: "+last[0]);
                test.assertTrue(level.getBlockState(cane).is(Blocks.SUGAR_CANE) && !level.getBlockState(cane.above()).is(Blocks.SUGAR_CANE),"Leave the living stalk in the soil");
            }

            manager.deleteColonyByWorld(colony.getID(),false,level);
        });
    }

    @GameTest(template="colony",batch="founding_iron",timeoutTicks=2400)
    public static void founderUsesPaidShearsAndReturnsNativeWool(GameTestHelper test) throws Exception {
        verifyBeddingSupply(test,false);
    }

    @GameTest(template="colony",batch="bedding_from_ore",timeoutTicks=7400)
    public static void founderMinesAndSmeltsShearsForBedding(GameTestHelper test) throws Exception {
        verifyBeddingSupply(test,true);
    }

    private static void verifyBeddingSupply(GameTestHelper test,boolean fromOre) throws Exception {
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(fromOre?13000:760,80,10));
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString(fromOre?"2b620435-ec27-49f2-bbaa-38ca28f970be":"2b620435-ec27-49f2-bbaa-38ca28f970bd"),"WoolWorker"));
        owner.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(center));
        level.addNewPlayer(owner);
        var manager=IColonyManager.getInstance();
        var colony=(Colony)manager.createColony(level,center,owner,"Bedding supply","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
        var pasture=center.east(16);
        for(int x=(center.getX()-4)>>4;x<=(pasture.getX()+4)>>4;x++){
            for(int z=(center.getZ()-24)>>4;z<=(center.getZ()+24)>>4;z++){level.setChunkForced(x,z,true);}
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
        var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
        citizen.setSaturation(20);
        colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,java.util.List.of(center.east(),center.north(),center.west(),center.south(),center),true);
        var worker=citizen.getEntity().orElseThrow();
        var rack=(TileEntityRack)level.getBlockEntity(center);
        // A real fenced pasture keeps native wandering from removing the sole
        // wool source while the ore/furnace prerequisite is being exercised.
        for(var cell:BlockPos.betweenClosed(pasture.offset(-4,0,-4),pasture.offset(4,0,4))){
            if(cell.getX()-pasture.getX()==4 || Math.abs(cell.getZ()-pasture.getZ())==4){
                level.setBlockAndUpdate(cell,Blocks.OAK_FENCE.defaultBlockState());
            }
        }
        var sheep=net.minecraft.world.entity.EntityType.SHEEP.create(level);
        sheep.setColor(net.minecraft.world.item.DyeColor.WHITE);
        sheep.moveTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(pasture));
        level.addFreshEntity(sheep);
        var collect=Class.forName("com.backwards.colonyautopilot.FoundingWool").getDeclaredMethod("collect",IColony.class,ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class);
        collect.setAccessible(true);
        var deliver=Class.forName("com.backwards.colonyautopilot.FoundingTimber").getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class);
        deliver.setAccessible(true);
        var seam=center.east(16).north(2);
        if(fromOre){
            var mine=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutMiner,center.north(20),"mining/miner",1);
            staffFoundingWorkshop(test,colony,mine,center);
            var gate=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("foundingSmelterNeeded",IColony.class,ServerLevel.class);
            gate.setAccessible(true);
            test.assertTrue((boolean)gate.invoke(null,colony,level),"Hiring a native Miner must not disable the paid founding furnace");
            level.setBlockAndUpdate(center.west(),Blocks.CRAFTING_TABLE.defaultBlockState());
            level.setBlockAndUpdate(seam,Blocks.IRON_ORE.defaultBlockState());
            level.setBlockAndUpdate(seam.east(),Blocks.IRON_ORE.defaultBlockState());
            rack.getInventory().insertItem(0,new ItemStack(Items.FURNACE),false);
            for(int i=0;i<3;i++){level.setBlockAndUpdate(seam.north(2).east(i),Blocks.COAL_ORE.defaultBlockState());}
            citizen.getInventory().insertItem(0,new ItemStack(Items.STONE_PICKAXE),false);
        }else{
            rack.getInventory().insertItem(0,new ItemStack(Items.SHEARS),false);
        }
        String[] last={"idle"};
        var carrying=deliver.getDeclaringClass().getDeclaredMethod("carrying",AbstractEntityCitizen.class);
        carrying.setAccessible(true);
        var alternate=new java.util.concurrent.atomic.AtomicReference<AbstractEntityCitizen>();
        var nativeSmeltery=new java.util.concurrent.atomic.AtomicReference<IBuilding>();
        test.succeedWhen(()->{
            level.setDayTime(3000); // Isolate daytime work; full settlement replay retains normal day/night.
            colony.getPackageManager().getCloseSubscribers().add(owner);
            if(nativeSmeltery.get()!=null){
                try{
                    var gate=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("foundingSmelterNeeded",IColony.class,ServerLevel.class);
                    gate.setAccessible(true);
                    test.assertTrue(!(boolean)gate.invoke(null,colony,level),"Waiting for the real Smeltery worker to become active and take over founding smelting");
                }catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
                manager.deleteColonyByWorld(colony.getID(),false,level);
                return;
            }
            var bag=citizen.getInventory();
            if(level.getGameTime()%10==0){
                try{last[0]=(boolean)carrying.invoke(null,worker)
                    ?(String)deliver.invoke(null,colony,level,hall,rack,worker):(String)collect.invoke(null,colony,level,hall,worker);}
                catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
            }
            var inventory=rack.getInventory();
            test.assertTrue(java.util.stream.IntStream.range(0,inventory.getSlots()).anyMatch(i->inventory.getStackInSlot(i).is(Items.WHITE_WOOL)),
                "Waiting for carried wool: "+last[0]+"; ore remaining "+level.getBlockState(seam)+" and "+level.getBlockState(seam.east()));
            int wool=java.util.stream.IntStream.range(0,inventory.getSlots()).mapToObj(inventory::getStackInSlot)
                .filter(s->s.is(Items.WHITE_WOOL)).mapToInt(ItemStack::getCount).sum();
            test.assertTrue(sheep.isAlive() && java.util.stream.IntStream.range(0,bag.getSlots()).anyMatch(i->bag.getStackInSlot(i).is(Items.SHEARS)
                && bag.getStackInSlot(i).getDamageValue()>0 && wool<=3*bag.getStackInSlot(i).getDamageValue()),
                "Collected native wool must be backed by real shears wear; sheep can regrow during the delivery walk");
            if(alternate.get()==null){
                var extra=colony.getCitizenManager().createAndRegisterCivilianData();
                extra.setSaturation(20);
                colony.getCitizenManager().spawnOrCreateCivilian(extra,level,java.util.List.of(center.north(2),center.south(2),center.east(2)),true);
                alternate.set(extra.getEntity().orElseThrow());
            }
            var unequipped=alternate.get();
            try{
                var choose=collect.getDeclaringClass().getDeclaredMethod("equippedWorker",IColony.class,ServerLevel.class,IBuilding.class,java.util.List.class,AbstractEntityCitizen.class);
                choose.setAccessible(true);
                test.assertTrue(choose.invoke(null,colony,level,hall,java.util.List.of(unequipped,worker),unequipped)==worker,
                    "Reuse the citizen's paid shears rather than requesting another two iron for a different helper");
            }catch(ReflectiveOperationException ex){throw new IllegalStateException(ex);}
            if(fromOre){
                test.assertTrue(level.isEmptyBlock(seam) && level.isEmptyBlock(seam.east()),"Both physical iron ore blocks must pay for the shears");
                var miner=colony.getCitizenManager().getCitizens().stream()
                    .filter(c->c.getWorkBuilding() instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner).findFirst().orElseThrow();
                int shearsSlot=java.util.stream.IntStream.range(0,bag.getSlots()).filter(i->bag.getStackInSlot(i).is(Items.SHEARS)).findFirst().orElseThrow();
                var paidShears=bag.extractItem(shearsSlot,1,false);
                int damage=paidShears.getDamageValue();
                var reserve=paidShears.copy();
                int kept=com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman.workerRequiresItem(
                    (com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner)miner.getWorkBuilding(),reserve,new java.util.ArrayList<>());
                if(kept==0){
                    // Additional controlled inventory input for the reserve check;
                    // only the original pair above was produced by the ore fixture.
                    test.assertTrue(net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(miner.getInventory(),reserve,false).isEmpty(),"Native Mine reserve must fit before testing the surplus tool");
                }
                test.assertTrue(net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(miner.getInventory(),paidShears,false).isEmpty(),"The real paid shears must fit in the Miner's inventory");
                unequipped.setPos(miner.getEntity().orElseThrow().position().add(1,0,0));
                try{
                    var recover=Class.forName("com.backwards.colonyautopilot.FoundingWool").getDeclaredMethod("recoverUnusedShears",IColony.class,ServerLevel.class,AbstractEntityCitizen.class);
                    recover.setAccessible(true);
                    var recovered=recover.invoke(null,colony,level,unequipped);
                    test.assertTrue(recovered!=null && recovered.toString().startsWith("recovered"),"A physical handoff must recover unused founding shears: "+recovered);
                    test.assertTrue(java.util.stream.IntStream.range(0,unequipped.getCitizenData().getInventory().getSlots())
                        .mapToObj(unequipped.getCitizenData().getInventory()::getStackInSlot).anyMatch(s->s.is(Items.SHEARS) && s.getDamageValue()==damage),"The handoff must preserve the actual tool's wear");
                    test.assertTrue(recover.invoke(null,colony,level,unequipped)==null,"Repeated reviews must not duplicate the tool");
                }catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
                var smeltery=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutSmeltery,center.south(20),"craftsmanship/smeltery",1);
                nativeSmeltery.set(smeltery);
                staffFoundingWorkshop(test,colony,smeltery,center);
                // Controlled readiness-counter check, not a claim that this new
                // worker has already performed a smelting job in this fixture.
                smeltery.getModule(com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule.class)
                    .incrementBy(com.minecolonies.api.util.constant.StatisticsConstants.ITEMS_SMELTED_DETAIL+";minecraft:iron_ingot",1);
                test.assertTrue(false,"Waiting one native tick for the newly staffed Smeltery");
            }
            manager.deleteColonyByWorld(colony.getID(),false,level);
        });
    }

    @GameTest(template="colony",batch="founding_iron",timeoutTicks=2400)
    public static void realFurnacePaysForOneIronIngot(GameTestHelper test) throws Exception {
        verifyFoundingFurnace(test,false);
    }

    @GameTest(template="colony",batch="founding_wood_fuel",timeoutTicks=4800)
    public static void foundingFurnaceHarvestsWoodWhenCoalIsAbsent(GameTestHelper test) throws Exception {
        verifyFoundingFurnace(test,true);
    }

    private static void verifyFoundingFurnace(GameTestHelper test,boolean coalFree) throws Exception {
        verifyFoundingFurnace(test,coalFree,false);
    }

    @GameTest(template="colony",batch="founding_native_ore",timeoutTicks=2400)
    public static void nativeOreBlocksSmeltWithoutRawIron(GameTestHelper test) throws Exception {
        verifyFoundingFurnace(test,false,true);
    }

    private static void verifyFoundingFurnace(GameTestHelper test,boolean coalFree,boolean oreStock) throws Exception {
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(oreStock?-19000:coalFree?-7000:-165,80,6));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString(oreStock?"62a40d32-03c7-4ed7-86e3-6db6de928aa1":coalFree?
            "4e8220eb-3cdd-45ac-8b0d-ea0c6573ef40":"43e82745-03b2-4e6d-b960-34dd65b7ce04"),"FoundingSmith"));
        owner.setPos(center.getX()+.5,center.getY(),center.getZ()+.5);
        level.addNewPlayer(owner);
        var colony=(Colony)manager.createColony(level,center,owner,"Founding iron","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
        for(int cx=(center.getX()-4)>>4;cx<=(center.getX()+4)>>4;cx++){
            for(int cz=(center.getZ()-4)>>4;cz<=(center.getZ()+4)>>4;cz++){level.setChunkForced(cx,cz,true);}
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
        var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
        citizen.setSaturation(20);
        colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,java.util.List.of(center.east(),center.north(),center.west(),center.south(),center),true);
        var actor=citizen.getEntity().orElseThrow(()->new IllegalStateException("Native citizen failed to spawn beside the test Town Hall"));
        var rack=(TileEntityRack)level.getBlockEntity(center);
        var inv=rack.getInventory();
        inv.insertItem(0,new ItemStack(Items.FURNACE),false);
        if(!coalFree){inv.insertItem(1,new ItemStack(Items.COAL),false);}
        var tree=center.west(16);
        if(coalFree){
            level.setChunkForced(tree.getX()>>4,tree.getZ()>>4,true);
            for(int y=0;y<4;y++){level.setBlockAndUpdate(tree.above(y),Blocks.SPRUCE_LOG.defaultBlockState());}
            for(var leaf:BlockPos.betweenClosed(tree.offset(-1,4,-1),tree.offset(1,4,1))){level.setBlockAndUpdate(leaf,Blocks.SPRUCE_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE,1));}
        }
        var seam=center.east(16);
        level.setChunkForced(seam.getX()>>4,seam.getZ()>>4,true);
        if(oreStock){inv.insertItem(3,new ItemStack(Items.IRON_ORE),false);}
        else{level.setBlockAndUpdate(seam,Blocks.IRON_ORE.defaultBlockState());}
        citizen.getInventory().insertItem(0,new ItemStack(Items.WOODEN_PICKAXE),false);
        inv.insertItem(2,new ItemStack(Items.STONE_PICKAXE),false);
        var review=Class.forName("com.backwards.colonyautopilot.FoundingSmelting").getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class);
        review.setAccessible(true);
        var charcoalReview=review.getDeclaringClass().getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class,boolean.class);
        charcoalReview.setAccessible(true);
        boolean[] ironPaid={false};
        String[] last={"idle"};
        test.succeedWhen(()->{
            level.setDayTime(3000); // Isolate daytime work; full settlement replay retains normal day/night.
            colony.getPackageManager().getCloseSubscribers().add(owner);
            if(level.getGameTime()%10==0){
                try{last[0]=ironPaid[0]?(String)charcoalReview.invoke(null,colony,level,hall,rack,actor,true)
                    :(String)review.invoke(null,colony,level,hall,rack,actor);}
                catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
            }
            int iron=java.util.stream.IntStream.range(0,inv.getSlots()).mapToObj(inv::getStackInSlot)
                .filter(s->s.is(Items.IRON_INGOT)).mapToInt(ItemStack::getCount).sum();
            test.assertTrue(iron==1,"Waiting for one paid, natively smelted iron ingot: "+last[0]);
            test.assertTrue(oreStock || !level.getBlockState(seam).is(Blocks.IRON_ORE) &&
                java.util.stream.IntStream.range(0,citizen.getInventory().getSlots()).mapToObj(citizen.getInventory()::getStackInSlot)
                    .anyMatch(s->s.is(Items.STONE_PICKAXE) && s.getDamageValue()>0),
                "The ingot must originate from an exposed ore block mined with the supplied capable pick");
            test.assertTrue(rack.getPersistentData().contains("colonyautopilot:founding_furnace") &&
                java.util.stream.IntStream.range(0,inv.getSlots()).mapToObj(inv::getStackInSlot)
                    .noneMatch(s->s.is(Items.RAW_IRON)||s.is(Items.IRON_ORE)||s.is(Items.COAL)||s.is(Items.FURNACE)),"Furnace, fuel and ore must have left Hall stock");
            if(oreStock){manager.deleteColonyByWorld(colony.getID(),false,level);return;}
            if(coalFree){
                test.assertTrue(!level.getBlockState(tree).is(Blocks.SPRUCE_LOG),"Fuel must originate from the physically harvested tree");
                manager.deleteColonyByWorld(colony.getID(),false,level);
                return;
            }
            if(!ironPaid[0]){
                test.assertTrue(net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(inv,new ItemStack(Items.OAK_LOG),false).isEmpty(),
                    "The fixture needs one free slot for the charcoal ingredient");
                ironPaid[0]=true;
                // The same founder is still at the stove after unloading the ingot.
                // Submit the second paid batch before the independent Builder planner can reserve its log.
                try{last[0]=(String)charcoalReview.invoke(null,colony,level,hall,rack,actor,true);}
                catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
            }
            test.assertTrue(java.util.stream.IntStream.range(0,inv.getSlots()).mapToObj(inv::getStackInSlot)
                .anyMatch(s->s.is(Items.CHARCOAL) && s.getCount()==1),"Waiting for the log to become real charcoal: "+last[0]);
            test.assertTrue(java.util.stream.IntStream.range(0,inv.getSlots()).mapToObj(inv::getStackInSlot).noneMatch(s->s.is(Items.OAK_LOG)),
                "The charcoal must consume the log supplied to the furnace");
            manager.deleteColonyByWorld(colony.getID(),false,level);
        });
    }

    @GameTest(template="colony",timeoutTicks=1200)
    public static void founderWalksToRequestedTreeAndHarvestsOnArrival(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(86,80,6));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("5fdc8296-daf1-4d99-a813-339a43d6ec8d"),"FoundingTraveler"));
        owner.setPos(center.getX()+.5,center.getY(),center.getZ()+.5);
        level.addNewPlayer(owner);
        var colony=(Colony)manager.createColony(level,center,owner,"Founding travel","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
        for(int x=(center.getX()-48)>>4;x<=(center.getX()+48)>>4;x++){
            for(int z=(center.getZ()-48)>>4;z<=(center.getZ()+48)>>4;z++){level.setChunkForced(x,z,true);}
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
        hall.setBuildingLevel(0);
        var root=center.east(20);
        test.assertTrue(level.getBlockState(root.below()).is(Blocks.GRASS_BLOCK),"The trunk should start on the soil surface");
        for(int y=0;y<4;y++){level.setBlockAndUpdate(root.above(y),Blocks.SPRUCE_LOG.defaultBlockState());}
        for(var leaf:BlockPos.betweenClosed(root.offset(-1,4,-1),root.offset(1,4,1))){
            level.setBlockAndUpdate(leaf,Blocks.SPRUCE_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE,1));
        }
        var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
        var crown=center.east(10).above(8);
        level.setBlockAndUpdate(crown,Blocks.SPRUCE_LOG.defaultBlockState());
        for(var leaf:BlockPos.betweenClosed(crown.offset(-1,1,-1),crown.offset(1,1,1))){
            level.setBlockAndUpdate(leaf,Blocks.SPRUCE_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE,1));
        }
        level.getBlockEntity(center).getPersistentData().putLong("colonyautopilot:founding_next_trunk",crown.asLong());
        citizen.setSaturation(20);
        colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,java.util.List.of(center.east(),center.north(),center.west(),center.south(),center),true);
        var actor=citizen.getEntity().orElseThrow(()->new IllegalStateException("Native citizen failed to spawn beside the test Town Hall"));
        var raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
        var timber=java.util.Arrays.stream(raw.getEnumConstants()).filter(value->value.toString().equals("TIMBER")).findFirst().orElseThrow();
        var gather=Class.forName("com.backwards.colonyautopilot.FoundingTimber").getDeclaredMethod("gather",IColony.class,ServerLevel.class,IBuilding.class,
            TileEntityRack.class,AbstractEntityCitizen.class,raw,ItemStack.class);
        gather.setAccessible(true);
        var result=gather.invoke(null,colony,level,hall,(TileEntityRack)level.getBlockEntity(center),actor,timber,new ItemStack(Items.SPRUCE_LOG));
        test.assertTrue(result.toString().contains("walking"),"The initial review must issue a walk to the distant tree: "+result);
        test.assertTrue(level.getBlockState(root).is(Blocks.SPRUCE_LOG),"A distant review removed the tree before arrival");
        for(int tick:new int[]{5,40,100,200}){
            test.runAtTickTime(tick,()->{
                var goal=actor.goalSelector.getAvailableGoals().stream().filter(g->g.getGoal().getClass().getSimpleName().equals("ForageTrip")).findFirst();
                com.mojang.logging.LogUtils.getLogger().info("Founding travel tick {} at {} job {} sat {} asleep {} goal eligible {} running {} navigation {}",
                    tick,actor.blockPosition(),citizen.getJob(),citizen.getSaturation(),citizen.isAsleep(),
                    goal.map(g->g.getGoal().canUse()),goal.map(g->g.isRunning()),actor.getNavigation().isDone());
            });
        }
        test.succeedWhen(()->{
            level.setDayTime(3000); // Isolate daytime work; full settlement replay retains normal day/night.
            colony.getPackageManager().getCloseSubscribers().add(owner);
            test.assertTrue(level.getBlockState(crown).is(Blocks.SPRUCE_LOG),"An unreachable crown must remain in place");
            test.assertTrue(!level.getBlockState(root).is(Blocks.SPRUCE_LOG)
                && java.util.stream.IntStream.range(0,citizen.getInventory().getSlots()).mapToObj(citizen.getInventory()::getStackInSlot)
                    .anyMatch(stack->stack.is(Items.SPRUCE_LOG)),
                "Awaiting a walked, physically collected log. Position "+actor.position()+", navigation "+actor.getNavigation().isDone()
                    +", goals "+actor.goalSelector.getAvailableGoals().stream().filter(goal->goal.isRunning()).map(goal->goal.getGoal().getClass().getSimpleName()).toList());
            manager.deleteColonyByWorld(colony.getID(),false,level);
        });
    }
    private static void staffFoundingWorkshop(GameTestHelper test,IColony colony,IBuilding building,BlockPos center){
        var level=test.getLevel();
        var sites=BlockPos.betweenClosedStream(center.offset(-4,0,-4),center.offset(4,0,4))
            .filter(p->level.isEmptyBlock(p) && level.isEmptyBlock(p.above())
                && level.getBlockState(p.below()).isFaceSturdy(level,p.below(),net.minecraft.core.Direction.UP)
                && level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,new net.minecraft.world.phys.AABB(p).inflate(.3,1,.3)).isEmpty())
            .map(BlockPos::immutable).toList();
        var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,sites,true);
        test.assertTrue(citizen.getEntity().isPresent(),"Founding workshop fixture needs a native worker on an unoccupied spawn cell: "+building.getID());
        citizen.setSaturation(20);
        test.assertTrue(building.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class).assignCitizen(citizen),
            "Native workshop must accept its fixture worker");
    }

}
