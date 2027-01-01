package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;
import java.util.function.Predicate;

@GameTestHolder("colonyautopilot_wood")
@PrefixGameTestTemplate(false)
public final class WoodConversionGameTest {
    @GameTest(template="colony",templateNamespace="colonyautopilot_builder_recovery",batch="native_builder_storage")
    public static void builderStorageReliefRestartsNativeDump(GameTestHelper test) throws Exception {
        nativeBuilderStorageHandoff(test,false);
    }

    @GameTest(template="colony",templateNamespace="colonyautopilot_builder_recovery",batch="native_builder_old_blocks")
    public static void obsoleteBuildingBlocksReleaseNativeDumpCapacity(GameTestHelper test) throws Exception {
        nativeBuilderStorageHandoff(test,true);
    }

    private static void nativeBuilderStorageHandoff(GameTestHelper test,boolean oldBuildingParts) throws Exception {
        var level=test.getLevel();
        var at=test.absolutePos(new net.minecraft.core.BlockPos(3,3,3));
        var manager=com.minecolonies.api.colony.IColonyManager.getInstance();
        var owner=net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,
            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"BuilderStorage"));
        var colony=(com.minecolonies.core.colony.Colony)manager.createColony(level,at,owner,"Native Builder storage","Caledonia");
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutTownHall,
                at,"fundamentals/townhall",1);
            var builder=(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,
                com.minecolonies.api.blocks.ModBlocks.blockHutBuilder,at.east(8),"fundamentals/builder",1);
            var farm=NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutFarmer,
                at.east(8).south(8),"agriculture/horticulture/farmer",0);
            NativeStrategicGovernorGameTests.staff(test,colony,builder,
                builder.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.south(8));
            var citizen=builder.getAllAssignedCitizen().iterator().next();
            var worker=citizen.getEntity().orElseThrow();
            worker.setNoAi(true);
            worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.south(8)));
            var helperData=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(helperData,level,java.util.List.of(at.north()),true);
            var helper=helperData.getEntity().orElseThrow();
            helper.setNoAi(true);helperData.setSaturation(20);
            helper.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(builder.getID().south()));
            test.assertTrue(colony.getCitizenManager().getCitizens().stream()
                .noneMatch(c->c.getJob() instanceof com.minecolonies.core.colony.jobs.JobDeliveryman),
                "This recovery must work before a native Courier exists");

            var order=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,farm);
            colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
            var clear=com.minecolonies.core.entity.ai.workers.util.BuildingProgressStage.CLEAR;
            builder.setProgressPos(net.minecraft.core.BlockPos.ZERO,clear);
            var currentMaterial=new ItemStack(oldBuildingParts?Items.OAK_SLAB:Items.COBBLESTONE);
            var exported=currentMaterial.copyWithCount(64);
            if(oldBuildingParts){
                exported.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                    net.minecraft.network.chat.Component.literal("Previous Residence slabs"));
            }
            var bill=builder.getModule(com.minecolonies.core.colony.buildings.modules.BuildingModules.BUILDING_RESOURCES);
            bill.addNeededResource(currentMaterial,64);
            bill.addNeededResource(new ItemStack(Items.HAY_BLOCK),3);
            var anchor=(com.minecolonies.core.tileentities.TileEntityRack)level.getBlockEntity(builder.getID());
            var source=anchor.getInventory();
            for(int slot=0;slot<source.getSlots();slot++){source.setStackInSlot(slot,new ItemStack(Items.STONE_BRICK_SLAB,64));}
            source.setStackInSlot(0,exported.copy());
            source.setStackInSlot(1,currentMaterial.copyWithCount(64));
            source.setStackInSlot(2,new ItemStack(Items.HAY_BLOCK,3));
            var obsolete=new ItemStack(Items.SPRUCE_TRAPDOOR,64);
            var bag=citizen.getInventory();
            for(int slot=0;slot<bag.getSlots();slot++){bag.setStackInSlot(slot,new ItemStack(Items.OAK_DOOR,64));}
            bag.setStackInSlot(0,obsolete.copy());
            test.assertTrue(bag.getSlots()==27 && !bag.hasSpace() && anchor.getFreeSlots()==0
                && com.minecolonies.api.util.InventoryUtils.isBuildingFull(builder),
                "The fixture must start with genuinely full native worker and hut inventories");

            var job=(com.minecolonies.core.colony.jobs.JobBuilder)citizen.getJob();job.createAI();
            var ai=job.getWorkerAI();
            var full=com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.INVENTORY_FULL;
            for(int tick=0;tick<120 && ai.getState()!=full;tick++){ai.tick();}
            test.assertTrue(ai.getState()==full,"The real native Builder must enter INVENTORY_FULL from its full pockets");
            var dump=com.minecolonies.core.entity.ai.workers.AbstractEntityAIBasic.class.getDeclaredMethod("dumpInventory");
            dump.setAccessible(true);
            var navigation=worker.getNavigation();navigation.stop();
            test.assertTrue(dump.invoke(ai)==com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.PICK_UP
                && navigation.getPathResult()==null && !bag.hasSpace(),
                "A full native hut returns PICK_UP before starting a dump walk or moving carried stock");
            var procurement=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
            var relief=procurement.getDeclaredMethod("relieveBuilderStorage",com.minecolonies.api.colony.IColony.class,
                ServerLevel.class,com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder.class,
                com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class);
            relief.setAccessible(true);
            if(oldBuildingParts){
                var overflow=procurement.getDeclaredMethod("relieveSeedOverflow",com.minecolonies.api.colony.IColony.class,
                    ServerLevel.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,
                    com.minecolonies.core.tileentities.TileEntityRack.class,net.minecraft.nbt.CompoundTag.class);
                overflow.setAccessible(true);
                test.assertTrue(overflow.invoke(null,colony,level,helper,anchor,new net.minecraft.nbt.CompoundTag())==null
                    && anchor.getFreeSlots()==0 && ItemStack.matches(source.getStackInSlot(0),exported),
                    "Ordinary delivery overflow must not take obsolete building parts without the Builder storage-only purpose");
            }
            var action=relief.invoke(null,colony,level,builder,helper);
            final String parcelKey="colonyautopilot:first_builder_parcel";
            var parcel=helper.getPersistentData().getCompound(parcelKey);
            test.assertTrue(action!=null && source.getStackInSlot(0).isEmpty() && anchor.getFreeSlots()==1
                && !com.minecolonies.api.util.InventoryUtils.isBuildingFull(builder)
                && parcel.getBoolean("storageOnly") && parcel.getInt("overflowSeeds")==64
                && matchingCount(helperData.getInventory(),exported)==64,
                "Physical Builder storage relief must release native dump capacity while retaining the exact carried stack: "+action);
            test.assertTrue(matchingCount(source,currentMaterial)==64 && matchingCount(source,new ItemStack(Items.HAY_BLOCK))==3,
                "Relief consumed part of the active Farm bill or confused component-distinct obsolete slabs with required plain slabs");

            test.assertTrue(dump.invoke(ai)==full && !bag.hasSpace(),
                "A distant Builder must start the native dump walk without depositing remotely");
            var path=navigation.getPathResult();
            test.assertTrue(path!=null && path.getJob() instanceof com.minecolonies.core.entity.pathfinding.pathjobs.PathJobMoveCloseToXNearY close
                && close.desiredPosition.equals(builder.getID()),
                "The native dump path must target the Builder's own hut after storage relief");
            // Test the arrival boundary separately from terrain traversal: the native
            // transfer may run only after the worker is physically in hut range.
            navigation.stop();worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(builder.getID().south()));
            dump.invoke(ai);
            test.assertTrue(bag.hasSpace() && bag.getStackInSlot(0).isEmpty()
                && matchingCount(source,obsolete)==64 && anchor.getFreeSlots()==0,
                "At the hut, native dumpInventory must deposit the obsolete pocket stack and release a real worker slot");
            test.assertTrue(dump.invoke(ai)==com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.PICK_UP
                && builder.getWorkOrder()==order && builder.getProgress().getB()==clear
                && matchingCount(source,currentMaterial)==64 && matchingCount(source,new ItemStack(Items.HAY_BLOCK))==3,
                "The recovered native dump must preserve the active order, CLEAR cursor and fully paid construction bill");

            var bytes=new java.io.ByteArrayOutputStream();net.minecraft.nbt.NbtIo.writeCompressed(parcel,bytes);
            helper.getPersistentData().put(parcelKey,net.minecraft.nbt.NbtIo.readCompressed(
                new java.io.ByteArrayInputStream(bytes.toByteArray()),net.minecraft.nbt.NbtAccounter.unlimitedHeap()));
            var resume=procurement.getDeclaredMethod("resumeParcel",com.minecolonies.api.colony.IColony.class,ServerLevel.class,
                com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,com.minecolonies.api.colony.buildings.IBuilding.class);
            resume.setAccessible(true);
            var hallStock=((com.minecolonies.core.tileentities.TileEntityRack)level.getBlockEntity(hall.getID())).getInventory();
            resume.invoke(null,colony,level,helper,hall);
            test.assertTrue(matchingCount(hallStock,exported)==0 && matchingCount(helperData.getInventory(),exported)==64,
                "Reloaded surplus cannot teleport from the Builder hut to shared storage");
            helper.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(hall.getID().south()));
            resume.invoke(null,colony,level,helper,hall);resume.invoke(null,colony,level,helper,hall);
            test.assertTrue(matchingCount(hallStock,exported)==64 && matchingCount(helperData.getInventory(),exported)==0
                && !helper.getPersistentData().contains(parcelKey),
                "Saved storage cargo must reach existing shared storage exactly once, with its original item components");
            test.succeed();
        } catch(Exception failure) {
            throw new IllegalStateException("Native Builder storage handoff failed (old parts="+oldBuildingParts+")",failure);
        } finally {manager.deleteColonyByWorld(colony.getID(),false,level);}
    }

    private static int matchingCount(net.neoforged.neoforge.items.IItemHandler inventory,ItemStack sample){
        return java.util.stream.IntStream.range(0,inventory.getSlots()).mapToObj(inventory::getStackInSlot)
            .filter(stack->ItemStack.isSameItemSameComponents(stack,sample)).mapToInt(ItemStack::getCount).sum();
    }

    @GameTest(template="colony",batch="founding_housing_supplies")
    public static void splitSeedReserveAndConvertibleLogsRemainUsable(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        var at=test.absolutePos(new net.minecraft.core.BlockPos(6,4,6));
        var owner=net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"HousingSupplies"));
        var manager=com.minecolonies.api.colony.IColonyManager.getInstance();
        var colony=(com.minecolonies.core.colony.Colony)manager.createColony(level,at,owner,"Housing supplies","Caledonia");
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
            var person=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(person,level,java.util.List.of(at.south()),true);
            var actor=person.getEntity().orElseThrow();person.setSaturation(20);
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.south()));
            var rack=(com.minecolonies.core.tileentities.TileEntityRack)level.getBlockEntity(at);
            var compost=at.east();
            level.setBlockAndUpdate(compost,net.minecraft.world.level.block.Blocks.COMPOSTER.defaultBlockState());
            rack.getPersistentData().putLong("colonyautopilot:founding_composter",compost.asLong());
            person.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT_SEEDS,40));
            rack.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT_SEEDS,40));
            var dyes=Class.forName("com.backwards.colonyautopilot.FoundingDyes");
            var review=dyes.getDeclaredMethod("review",com.minecolonies.api.colony.IColony.class,ServerLevel.class,
                com.minecolonies.api.colony.buildings.IBuilding.class,com.minecolonies.core.tileentities.TileEntityRack.class,
                com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,java.util.List.class);
            review.setAccessible(true);
            var flowers=java.util.List.of(new ItemStack(Items.POPPY));
            var action=review.invoke(null,colony,level,hall,rack,actor,flowers);
            test.assertTrue(person.getInventory().getStackInSlot(0).getCount()+rack.getInventory().getStackInSlot(0).getCount()==79,
                "Split seed stock must fund one real native compost operation: "+action);
            person.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT_SEEDS,32));
            rack.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT_SEEDS,32));
            action=review.invoke(null,colony,level,hall,rack,actor,flowers);
            var waiting=dyes.getDeclaredMethod("waiting",String.class);waiting.setAccessible(true);
            test.assertTrue((boolean)waiting.invoke(null,action.toString())
                && person.getInventory().getStackInSlot(0).getCount()==32 && rack.getInventory().getStackInSlot(0).getCount()==32,
                "A blocked dye project must retain the shared 64-seed reserve and yield to other supplies");
            var donor=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(donor,level,java.util.List.of(at.west(),at.north()),true);
            donor.setSaturation(20);
            var donorEntity=donor.getEntity().orElseThrow();
            donorEntity.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.north(6)));
            donor.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT_SEEDS,64));
            donor.getInventory().setStackInSlot(1,new ItemStack(Items.WHEAT_SEEDS,16));
            var recover=dyes.getDeclaredMethod("collectSurplusSeeds",com.minecolonies.api.colony.IColony.class,ServerLevel.class,
                com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class);recover.setAccessible(true);
            donor.setPaused(true);
            test.assertTrue(recover.invoke(null,colony,level,actor)==null,"Paused citizens' carried supplies must stay protected");
            donor.setPaused(false);
            recover.invoke(null,colony,level,actor);
            test.assertTrue(person.getInventory().getStackInSlot(0).getCount()==32,"Distant worker seed stock must not teleport");
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.north(6).east()));
            action=recover.invoke(null,colony,level,actor);
            test.assertTrue(person.getInventory().getStackInSlot(0).getCount()==48
                && donor.getInventory().getStackInSlot(0).getCount()+donor.getInventory().getStackInSlot(1).getCount()==64,
                "A physical handoff must conserve the surplus and retain the donor's planting stack: "+action);
            test.assertTrue(recover.invoke(null,colony,level,actor)==null,"Repeated collection must not consume the donor's reserve");
            var forester=NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutLumberjack,at.west(5),"fundamentals/lumberjack",1);
            var logs=(com.minecolonies.core.tileentities.TileEntityRack)level.getBlockEntity(forester.getID());
            logs.getInventory().setStackInSlot(0,new ItemStack(Items.ACACIA_LOG,5));
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(forester.getID().south()));
            var pickup=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("collectSpecialistOutput",
                com.minecolonies.api.colony.IColony.class,ServerLevel.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,
                java.util.List.class,java.util.Set.class,boolean.class,boolean.class,boolean.class);
            pickup.setAccessible(true);
            var needs=java.util.List.of(new ItemStack(Items.DARK_OAK_LOG,2));
            action=pickup.invoke(null,colony,level,actor,needs,java.util.Set.of(),false,false,false);
            int carried=0;
            for(int slot=0;slot<person.getInventory().getSlots();slot++){
                var item=person.getInventory().getStackInSlot(slot);
                if(item.is(Items.ACACIA_LOG)){carried+=item.getCount();}
                test.assertTrue(!item.is(Items.DARK_OAK_LOG),"Transport must not simulate the later stonecutter conversion");
            }
            test.assertTrue(carried==2 && logs.getInventory().getStackInSlot(0).getCount()==3,
                "A registered two-step conversion must collect only its two actual local-log inputs: "+action);
            var compact=pickup.getDeclaringClass().getDeclaredMethod("compactDeliveryRack",ServerLevel.class,
                com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,com.minecolonies.core.tileentities.TileEntityRack.class);
            compact.setAccessible(true);
            var inv=logs.getInventory();
            for(int slot=0;slot<inv.getSlots();slot++){inv.setStackInSlot(slot,new ItemStack(Items.DIRT,64));}
            inv.setStackInSlot(0,new ItemStack(Items.COBBLESTONE,48));
            inv.setStackInSlot(1,new ItemStack(Items.COBBLESTONE,20));
            inv.setStackInSlot(2,new ItemStack(Items.COBBLESTONE,55));
            var named=new ItemStack(Items.COBBLESTONE,1);
            named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("Reserved marker"));
            inv.setStackInSlot(3,named);
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.south(12)));
            compact.invoke(null,level,actor,logs);
            test.assertTrue(inv.getStackInSlot(0).getCount()==48,"Distant supply racks must not be compacted remotely");
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(forester.getID().south()));
            for(int pass=0;pass<4;pass++){compact.invoke(null,level,actor,logs);}
            test.assertTrue(inv.getStackInSlot(0).getCount()==64 && inv.getStackInSlot(1).getCount()==59
                && inv.getStackInSlot(2).isEmpty() && ItemStack.matches(inv.getStackInSlot(3),named),
                "Physical consolidation must free a slot, conserve all 123 plain stones and preserve named items");
            var bag=person.getInventory();
            for(int slot=0;slot<bag.getSlots();slot++){bag.setStackInSlot(slot,new ItemStack(Items.DIRT,64));}
            bag.setStackInSlot(0,new ItemStack(Items.COBBLESTONE,48));
            bag.setStackInSlot(1,new ItemStack(Items.COBBLESTONE,20));
            bag.setStackInSlot(2,new ItemStack(Items.COBBLESTONE,55));
            bag.setStackInSlot(3,named.copy());
            var planning=pickup.getDeclaringClass().getDeclaredMethod("compaction",net.neoforged.neoforge.items.IItemHandler.class);
            planning.setAccessible(true);
            for(int pass=0;pass<4;pass++){
                var plan=planning.invoke(null,bag);
                if(plan==null){break;}
                var apply=plan.getClass().getDeclaredMethod("apply",net.neoforged.neoforge.items.IItemHandler.class);
                apply.setAccessible(true);apply.invoke(plan,bag);
            }
            test.assertTrue(bag.getStackInSlot(0).getCount()==64 && bag.getStackInSlot(1).getCount()==59
                && bag.getStackInSlot(2).isEmpty() && ItemStack.matches(bag.getStackInSlot(3),named),
                "Native citizen pockets must preserve the same quantities and item components");
            var overflow=pickup.getDeclaringClass().getDeclaredMethod("relieveSeedOverflow",com.minecolonies.api.colony.IColony.class,
                ServerLevel.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,
                com.minecolonies.core.tileentities.TileEntityRack.class,net.minecraft.nbt.CompoundTag.class);
            overflow.setAccessible(true);
            for(int slot=0;slot<inv.getSlots();slot++){inv.setStackInSlot(slot,ItemStack.EMPTY);}
            inv.setStackInSlot(0,new ItemStack(Items.WHEAT_SEEDS,64));
            inv.setStackInSlot(1,new ItemStack(Items.WHEAT_SEEDS,64));
            for(int slot=0;slot<bag.getSlots();slot++){bag.setStackInSlot(slot,ItemStack.EMPTY);}
            for(int slot=0;slot<rack.getInventory().getSlots();slot++){rack.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
            for(int slot=0;slot<3;slot++){rack.getInventory().setStackInSlot(slot,new ItemStack(Items.WHEAT_SEEDS,64));}
            var parcel=new net.minecraft.nbt.CompoundTag();parcel.putInt("order",77);
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.south(12)));
            overflow.invoke(null,colony,level,actor,rack,parcel);
            test.assertTrue(!parcel.contains("overflowSeeds") && rack.getInventory().getStackInSlot(0).getCount()==64,
                "Surplus seeds must not leave a distant source");
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.south()));
            overflow.invoke(null,colony,level,actor,rack,parcel);
            test.assertTrue(parcel.getInt("overflowSeeds")==64 && rack.getInventory().getStackInSlot(0).isEmpty()
                && rack.getInventory().getStackInSlot(1).getCount()+rack.getInventory().getStackInSlot(2).getCount()==128,
                "Overflow pickup must preserve two planting stacks and record the actual carried seeds");
            var bytes=new java.io.ByteArrayOutputStream();net.minecraft.nbt.NbtIo.writeCompressed(parcel,bytes);
            parcel=net.minecraft.nbt.NbtIo.readCompressed(new java.io.ByteArrayInputStream(bytes.toByteArray()),net.minecraft.nbt.NbtAccounter.unlimitedHeap());
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(forester.getID().south()));
            overflow.invoke(null,colony,level,actor,null,parcel);
            test.assertTrue(!parcel.contains("overflowSeeds") && parcel.getInt("order")==77
                && java.util.stream.IntStream.range(0,inv.getSlots()).mapToObj(inv::getStackInSlot)
                    .filter(s->s.is(Items.WHEAT_SEEDS)).mapToInt(ItemStack::getCount).sum()==192 && bag.getStackInSlot(0).isEmpty(),
                "Reloaded overflow delivery must conserve seed stock and preserve the original construction parcel");
            test.assertTrue(overflow.invoke(null,colony,level,actor,rack,parcel)==null,
                "Repeating relief must not take the source's planting reserve");
            var builder=(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,
                com.minecolonies.api.blocks.ModBlocks.blockHutBuilder,at.south(5),"fundamentals/builder",1);
            NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),builder.getID().north());
            builder.getModule(com.minecolonies.core.colony.buildings.modules.BuildingModules.BUILDING_RESOURCES)
                .addNeededResource(new ItemStack(Items.COBBLESTONE),160);
            var builderRack=(com.minecolonies.core.tileentities.TileEntityRack)level.getBlockEntity(builder.getID());
            for(int slot=0;slot<3;slot++){builderRack.getInventory().setStackInSlot(slot,new ItemStack(Items.COBBLESTONE,64));}
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(builder.getID().south()));
            var stonePickup=overflow.invoke(null,colony,level,actor,builderRack,parcel);
            test.assertTrue(parcel.getInt("overflowSeeds")==32 && bag.getStackInSlot(0).is(Items.COBBLESTONE)
                && bag.getStackInSlot(0).getCount()==32 && java.util.stream.IntStream.range(0,builderRack.getInventory().getSlots())
                    .mapToObj(builderRack.getInventory()::getStackInSlot).filter(s->s.is(Items.COBBLESTONE)).mapToInt(ItemStack::getCount).sum()==160,
                "Overflow relief must retain every stone in the real Builder's current construction bill: "+stonePickup+" parcel="+parcel+" bag="+bag.getStackInSlot(0)+" bill="+builder.getNeededResources().values().stream().map(line->line.getAmount()+" "+line.getItemStack()).toList());
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(forester.getID().south()));
            overflow.invoke(null,colony,level,actor,null,parcel);
            test.assertTrue(!parcel.contains("overflowItem") && parcel.getInt("order")==77
                && java.util.stream.IntStream.range(0,inv.getSlots()).mapToObj(inv::getStackInSlot)
                    .filter(s->s.is(Items.COBBLESTONE)).mapToInt(ItemStack::getCount).sum()==32,
                "The exact surplus stone must arrive without changing the construction parcel");
            test.assertTrue(overflow.invoke(null,colony,level,actor,builderRack,parcel)==null,"Reserved construction stock must not be hauled away on a repeat review");
            for(int slot=0;slot<rack.getInventory().getSlots();slot++){rack.getInventory().setStackInSlot(slot,new ItemStack(Items.DIRT,64));}
            rack.getInventory().setStackInSlot(0,new ItemStack(Items.OAK_PLANKS,4));
            rack.getInventory().setStackInSlot(1,new ItemStack(Items.OAK_PLANKS,4));
            bag.setStackInSlot(0,new ItemStack(Items.OAK_LOG,3));
            var timber=Class.forName("com.backwards.colonyautopilot.FoundingTimber");
            var cargo=timber.getDeclaredMethod("markCollectedSupply",com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,ItemStack.class);cargo.setAccessible(true);
            cargo.invoke(null,actor,new ItemStack(Items.OAK_LOG,3));
            var deliver=timber.getDeclaredMethod("review",com.minecolonies.api.colony.IColony.class,ServerLevel.class,com.minecolonies.api.colony.buildings.IBuilding.class,
                com.minecolonies.core.tileentities.TileEntityRack.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class);deliver.setAccessible(true);
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.south()));
            deliver.invoke(null,colony,level,hall,rack,actor);
            test.assertTrue(bag.getStackInSlot(0).getCount()==3 && rack.getInventory().getStackInSlot(0).getCount()==8 && rack.getInventory().getStackInSlot(1).isEmpty(),"A full Hall must consolidate before accepting the actual carried raw cargo");
            deliver.invoke(null,colony,level,hall,rack,actor);
            test.assertTrue(bag.getStackInSlot(0).isEmpty() && rack.getInventory().getStackInSlot(1).is(Items.OAK_LOG)
                && rack.getInventory().getStackInSlot(1).getCount()==3 && !actor.getPersistentData().contains("colonyautopilot:founding_log"),"Raw cargo must be deposited exactly once after storage recovery");
            test.succeed();
        } catch(Exception failure) {
            com.mojang.logging.LogUtils.getLogger().error("Housing supply regression failed",failure);
            throw new IllegalStateException("Housing supply regression failed: "+failure,failure);
        } finally {manager.deleteColonyByWorld(colony.getID(),false,level);}
    }

    @GameTest(template="colony",batch="paid_founding_cutter")
    public static void founderInstallsCutterAndPaysForExactWoodBeforeSawmill(GameTestHelper test) throws Exception {
        var level = test.getLevel();
        var home = test.absolutePos(new net.minecraft.core.BlockPos(6,8,6));
        var owner = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,new com.mojang.authlib.GameProfile(
            java.util.UUID.randomUUID(),"FounderCutter"));
        var manager = com.minecolonies.api.colony.IColonyManager.getInstance();
        var colony = (com.minecolonies.core.colony.Colony)manager.createColony(level,home,owner,"Founding cutter","Caledonia");
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,home);
            var hall = NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutTownHall,
                home,"fundamentals/townhall",1);
            var worker = colony.getCitizenManager().createAndRegisterCivilianData();
            var stand = home.south().east();
            colony.getCitizenManager().spawnOrCreateCivilian(worker,level,java.util.List.of(stand),true);
            var actor = worker.getEntity().orElseThrow();
            actor.setPos(stand.getX()+0.5,stand.getY(),stand.getZ()+0.5);
            var rack = (com.minecolonies.core.tileentities.TileEntityRack)level.getBlockEntity(home);
            var inv = rack.getInventory();
            inv.setStackInSlot(0,new ItemStack(Items.STONECUTTER));
            inv.setStackInSlot(1,new ItemStack(Items.ACACIA_LOG,2));
            var bill = java.util.List.of(new ItemStack(Items.CHERRY_LOG,2),new ItemStack(Items.ACACIA_LOG));
            var review = Class.forName("com.backwards.colonyautopilot.CitizenWoodConversion").getDeclaredMethod("foundingBill",
                com.minecolonies.api.colony.IColony.class,ServerLevel.class,com.minecolonies.api.colony.buildings.IBuilding.class,
                com.minecolonies.core.tileentities.TileEntityRack.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,
                java.util.List.class);
            review.setAccessible(true);
            Object action = review.invoke(null,colony,level,hall,rack,actor,bill);
            test.assertTrue(inv.getStackInSlot(0).isEmpty() && rack.getPersistentData().contains("colonyautopilot:founding_stonecutter"),
                "A founding citizen could not place the paid stonecutter: "+action);
            var cutter = net.minecraft.core.BlockPos.of(rack.getPersistentData().getLong("colonyautopilot:founding_stonecutter"));
            test.assertTrue(level.getBlockState(cutter).is(net.minecraft.world.level.block.Blocks.STONECUTTER),"No physical cutter at the saved position");
            actor.setPos(cutter.getX()+0.5,cutter.getY()+1,cutter.getZ()+0.5);
            review.invoke(null,colony,level,hall,rack,actor,bill);
            review.invoke(null,colony,level,hall,rack,actor,bill);
            test.assertTrue(inv.getStackInSlot(0).is(Items.CHERRY_LOG) && inv.getStackInSlot(0).getCount()==1
                && inv.getStackInSlot(1).is(Items.ACACIA_LOG) && inv.getStackInSlot(1).getCount()==1,
                "The two-step conversion must retain the acacia log reserved for the same construction bill");
            test.succeed();
        } finally { manager.deleteColonyByWorld(colony.getID(),false,level); }
    }

    @GameTest(template="colony")
    public static void paidForesterRejectsSpruceInTheHutAnchor(GameTestHelper test) throws ReflectiveOperationException {
        var type=Class.forName("com.backwards.colonyautopilot.SiteSelector$Placement");
        var ctor=type.getDeclaredConstructor(int.class,int.class,int.class,int.class,int.class,int.class,Integer.class);
        ctor.setAccessible(true);
        var placement=ctor.newInstance(9,9,4,4,0,0,1);
        var accepts=type.getDeclaredMethod("acceptsAnchor",ServerLevel.class,net.minecraft.core.BlockPos.class);
        accepts.setAccessible(true);
        var surface=test.absolutePos(new net.minecraft.core.BlockPos(3,2,3));
        var anchor=surface.above();
        var level=test.getLevel();
        level.setBlockAndUpdate(anchor,net.minecraft.world.level.block.Blocks.SPRUCE_LOG.defaultBlockState());
        test.assertTrue(!(boolean)accepts.invoke(placement,level,surface),"The planner proposed placing a paid hut inside the spruce trunk");
        level.setBlockAndUpdate(anchor,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        test.assertTrue((boolean)accepts.invoke(placement,level,surface),"The cleared anchor was still blocked");
        test.succeed();
    }

    @GameTest(template="colony")
    public static void foundingSupplyRetiresAfterBothStaffedSpecialistsProduce(GameTestHelper test) throws ReflectiveOperationException {
        var level=test.getLevel();
        var home=test.absolutePos(new net.minecraft.core.BlockPos(4,2,4));
        var owner=net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,new com.mojang.authlib.GameProfile(
            java.util.UUID.fromString("19df295b-a52c-4e34-be29-dcc63b16a3e9"),"SpecialistFixture"));
        var manager=com.minecolonies.api.colony.IColonyManager.getInstance();
        var colony=manager.createColony(level,home,owner,"Founding handoff","Caledonia");
        try{
            var forester=NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutLumberjack,
                home.west(4),"craftsmanship/wood/lumberjack",1);
            var miner=NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutMiner,
                home.east(4),"fundamentals/miner",1);
            var needs=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("foundingSupplyNeeded",
                com.minecolonies.api.colony.IColony.class,ServerLevel.class);
            needs.setAccessible(true);
            test.assertTrue((boolean)needs.invoke(null,colony,level),"Empty workplaces stopped founding labor");
            var module=com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class;
            NativeStrategicGovernorGameTests.staff(test,colony,forester,forester.getModule(module),forester.getID().south());
            test.assertTrue((boolean)needs.invoke(null,colony,level),"The staffed Forester also retired stone supply");
            NativeStrategicGovernorGameTests.staff(test,colony,miner,miner.getModule(module),miner.getID().south());
            test.assertTrue((boolean)needs.invoke(null,colony,level),"Staffing alone retired founding labor");
            var counters=com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule.class;
            forester.getModule(counters).incrementBy(com.minecolonies.api.util.constant.StatisticsConstants.TREE_CUT,1);
            test.assertTrue((boolean)needs.invoke(null,colony,level),"One tree also retired founding stone supply");
            miner.getModule(counters).incrementBy(com.minecolonies.api.util.constant.StatisticsConstants.BLOCKS_MINED,1);
            test.assertTrue(!(boolean)needs.invoke(null,colony,level),"Founding labor continued after both specialists produced");
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutTownHall,
                home,"fundamentals/townhall",1);
            var toolmaker=needs.getDeclaringClass().getDeclaredMethod("needsPermanentToolmaker",com.minecolonies.api.colony.IColony.class,ServerLevel.class);
            toolmaker.setAccessible(true);
            test.assertTrue(!(boolean)toolmaker.invoke(null,colony,level),"Production alone must not fabricate demand for tools");
            level.getBlockEntity(hall.getID()).getPersistentData().putInt("colonyautopilot:founding_tools_crafted",2);
            miner.getAllAssignedCitizen().iterator().next().setSaturation(0);
            test.assertTrue((boolean)toolmaker.invoke(null,colony,level),"A temporary hunger or equipment outage must preserve established demand for a Blacksmith");
            test.assertTrue((boolean)needs.invoke(null,colony,level),"Starving Miner retired the founders' stone supply");
            test.succeed();
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
    }
    @GameTest(template="colony")
    public static void nativeBuilderUsesAnInstalledStonecutterOnce(GameTestHelper test) throws ReflectiveOperationException {
        constructionConversion(test,false,false);
    }
    @GameTest(template="colony")
    public static void nativeBuilderInstallsDeliveredStonecutterBeforeConverting(GameTestHelper test) throws ReflectiveOperationException {
        constructionConversion(test,true,false);
    }
    @GameTest(template="colony",batch="sawmill_conversion")
    public static void sawmillConvertsForBuilderWithWarehouseCourier(GameTestHelper test) throws ReflectiveOperationException {
        try{constructionConversion(test,false,true);}
        catch(Exception failure){
            com.mojang.logging.LogUtils.getLogger().error("Sawmill acceptance failed",failure);
            throw new IllegalStateException("Sawmill acceptance failed: "+failure+" at "+failure.getStackTrace()[0],failure);
        }
    }
    private static void constructionConversion(GameTestHelper test,boolean install,boolean mill) throws ReflectiveOperationException {
        constructionConversion(test,install,mill,null);
    }
    static void constructionConversion(GameTestHelper test,boolean install,boolean mill,com.ldtteam.structurize.blueprints.v1.Blueprint blueprint) throws ReflectiveOperationException {
        boolean distant=blueprint!=null;
        var level=test.getLevel();
        var center=test.absolutePos(new net.minecraft.core.BlockPos(4,distant?14:2,4));
        var owner=net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,new com.mojang.authlib.GameProfile(
            java.util.UUID.fromString("fe2ea61f-eb24-45f0-8058-2564a2567c75"),"WoodFixture"));
        owner.setPos(center.getX()+0.5,center.getY(),center.getZ()+0.5);
        var manager=com.minecolonies.api.colony.IColonyManager.getInstance();
        var colony=manager.createColony(level,center,owner,"Wood fixture","Caledonia");
        try {
            if(distant){
                level.addNewPlayer(owner);
                for(var pos:net.minecraft.core.BlockPos.betweenClosed(center.offset(-22,0,-12),center.offset(8,10,12))){
                    level.setBlock(pos,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),2);
                }
            }
            if(mill){NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,center);}
            NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
            var hut=(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,
                com.minecolonies.api.blocks.ModBlocks.blockHutBuilder,center.east(4),"fundamentals/builder",1);
            var blocks=com.minecolonies.api.blocks.ModBlocks.blockHutSawmill;
            var workplace=mill?NativeStrategicGovernorGameTests.hut(test,colony,blocks,center.west(5),"craftsmanship/carpentry/sawmill",1):hut;
            var stand=workplace.getID().north().east();
            var module=com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class;
            NativeStrategicGovernorGameTests.staff(test,colony,workplace,workplace.getModule(module),stand);
            if(mill){NativeStrategicGovernorGameTests.staff(test,colony,hut,hut.getModule(module),hut.getID().south());}
            var actor=workplace.getAllAssignedCitizen().iterator().next().getEntity().orElseThrow();
            actor.setPos(stand.getX()+0.5,stand.getY(),stand.getZ()+0.5);
            var order=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.UPGRADE,hut);
            colony.getWorkManager().addWorkOrder(order,true);
            order.setClaimedBy(hut.getID());hut.setWorkOrder(order);
            hut.getModule(com.minecolonies.core.colony.buildings.modules.BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.CHERRY_LOG),2);
            var observedWarehouse=java.util.Map.of(new com.minecolonies.api.crafting.ItemStorage(new ItemStack(Items.CHERRY_LOG),false,false),1);
            var stock=NativeStrategicGovernorGameTests.rack(test,workplace);
            stock.insertItem(0,new ItemStack(Items.ACACIA_LOG,2),false);
            var review=Class.forName("com.backwards.colonyautopilot.CitizenWoodConversion").getDeclaredMethod("review",
                com.minecolonies.api.colony.IColony.class,ServerLevel.class,java.util.Map.class);
            review.setAccessible(true);
            test.assertTrue(review.invoke(null,colony,level,java.util.Map.of())==null,"Built without a stonecutter");
            if(install){
                level.setBlockAndUpdate(hut.getID().east(),net.minecraft.world.level.block.Blocks.CRAFTING_TABLE.defaultBlockState());
                stock.insertItem(1,new ItemStack(Items.STONECUTTER),false);
                review.invoke(null,colony,level,observedWarehouse);
                test.assertTrue(stock.getStackInSlot(1).isEmpty() && level.getBlockState(hut.getID().east().above()).is(net.minecraft.world.level.block.Blocks.STONECUTTER),
                    "The assigned worker did not install the delivered stonecutter exactly once");
            }else{
                level.setBlockAndUpdate(workplace.getID().east(),net.minecraft.world.level.block.Blocks.STONECUTTER.defaultBlockState());
            }
            if(mill){
                test.assertTrue(review.invoke(null,colony,level,observedWarehouse)==null,"Isolated Sawmill consumed the input");
                var warehouse=NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutWareHouse,center.north(5),"craftsmanship/storage/warehouse",1);
                var depot=NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutDeliveryman,center.south(5),"craftsmanship/storage/deliveryman",1);
                NativeStrategicGovernorGameTests.staff(test,colony,depot,depot.getModule(module),depot.getID().east());
                var courier=depot.getAllAssignedCitizen().iterator().next();
                test.assertTrue(warehouse.getModule(com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule.class).assignCitizen(courier),"Warehouse rejected its Courier");
                test.assertTrue(warehouse.getModule(com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule.class).getAssignedCitizen().contains(courier),"Warehouse did not retain courier");
                test.assertTrue(workplace.getContainers().contains(workplace.getID().north()),"Sawmill did not register its rack");
                // A new empty rack can be sideways to the cutter. Stand at a point with sight to both use faces.
                var rackPos=workplace.getID().north();
                var cutterPos=workplace.getID().east();
                var eyes=actor.getEyeHeight();
                var workPos=net.minecraft.core.BlockPos.betweenClosedStream(rackPos.offset(-2,0,-2),rackPos.offset(2,0,2))
                    .filter(p->workplace.isInBuilding(p) && level.isEmptyBlock(p) && level.isEmptyBlock(p.above()))
                    .filter(p->java.util.stream.Stream.of(rackPos,cutterPos).allMatch(target->{
                        var origin=net.minecraft.world.phys.Vec3.atBottomCenterOf(p).add(0,eyes,0);
                        var end=net.minecraft.world.phys.Vec3.atCenterOf(target);
                        return origin.distanceToSqr(end)<=13 && level.clip(new net.minecraft.world.level.ClipContext(origin,end,
                            net.minecraft.world.level.ClipContext.Block.OUTLINE,net.minecraft.world.level.ClipContext.Fluid.NONE,actor)).getBlockPos().equals(target);
                    })).findFirst().orElseThrow(()->new IllegalStateException("No usable rack and cutter position inside the Sawmill")).immutable();
                actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(workPos));
            }
            if(distant){
                colony.getPackageManager().getCloseSubscribers().add(owner);
                level.setChunkForced(workplace.getID().getX()>>4,workplace.getID().getZ()>>4,true);
                var origin=workplace.getID().subtract(blueprint.getPrimaryBlockOffset());
                var max=origin.offset(blueprint.getSizeX()-1,blueprint.getSizeY()-1,blueprint.getSizeZ()-1);
                var tile=(com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding)level.getBlockEntity(workplace.getID());
                tile.setSchematicCorners(origin,max);
                tile.setStructurePack(com.ldtteam.structurize.storage.StructurePacks.getStructurePack("Fortress"));
                tile.setBlueprintPath("craftsmanship/carpentry/sawmill2.blueprint");
                var nativeMill=(com.minecolonies.core.colony.buildings.AbstractBuilding)workplace;
                nativeMill.setBuildingLevel(2);
                nativeMill.setCorners(origin,max);
                var units=stock.extractItem(0,2,false);
                net.minecraft.core.BlockPos rackAt=null,cutterAt=null;
                for(var local:net.minecraft.core.BlockPos.betweenClosed(net.minecraft.core.BlockPos.ZERO,max.subtract(origin))){
                    var at=origin.offset(local);
                    if(at.equals(workplace.getID())){continue;}
                    var state=blueprint.getBlockState(local);
                    if(state==null || state.is(com.ldtteam.structurize.blocks.ModBlocks.blockSubstitution.get())){continue;}
                    level.setBlock(at,state,2);
                    if(state.is(net.minecraft.world.level.block.Blocks.STONECUTTER)){cutterAt=at;}
                    if(state.is(com.minecolonies.api.blocks.ModBlocks.blockRack)){
                        workplace.registerBlockPosition(state,at,level);rackAt=at;
                    }
                }
                final var rack=java.util.Objects.requireNonNull(rackAt);
                final var station=java.util.Objects.requireNonNull(cutterAt);
                test.assertTrue(rack.distSqr(station)==65,"Expected the Fortress two-floor layout");
                var output=((com.minecolonies.core.tileentities.TileEntityRack)level.getBlockEntity(rack)).getInventory();
                output.insertItem(0,units,false);
                var initial=net.minecraft.core.BlockPos.withinManhattanStream(rack,2,1,2)
                    .filter(at->level.isEmptyBlock(at) && level.isEmptyBlock(at.above()) && level.getBlockState(at.below()).isFaceSturdy(level,at.below(),net.minecraft.core.Direction.UP))
                    .findFirst().orElseThrow().immutable();
                actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(initial));
                // The earlier no-station probe populated the scan cache before this fixture placed the cutter.
                var cache=Class.forName("com.backwards.colonyautopilot.CitizenWoodConversion").getDeclaredField("cutters");
                cache.setAccessible(true);
                ((java.util.Map<?,?>)cache.get(null)).clear();
                var finder=Class.forName("com.backwards.colonyautopilot.WorkstationWalk").getDeclaredMethod("route",ServerLevel.class,net.minecraft.core.BlockPos.class,net.minecraft.core.BlockPos.class);
                finder.setAccessible(true);
                var initialPath=finder.invoke(null,level,actor.blockPosition(),station);
                String[] last={"idle"};
                test.succeedWhen(()->{
                    colony.getPackageManager().getCloseSubscribers().add(owner);
                    String status=null;
                    try{if(level.getGameTime()%5==0){status=(String)review.invoke(null,colony,level,observedWarehouse);if(status!=null){last[0]=status;}}}catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
                    test.assertTrue(output.getStackInSlot(0).getCount()==1 && output.getStackInSlot(1).is(Items.CHERRY_LOG),
                        "path "+initialPath+" speed "+actor.getSpeed()+" noAI "+actor.isNoAi()+" goals "+actor.goalSelector.getAvailableGoals().stream().filter(g->g.isRunning()).map(g->g.getGoal().getClass().getSimpleName()).toList()+" last "+last[0]+" asleep "+actor.getCitizenData().isAsleep()+" mode "+actor.getCitizenData().getJob()+" inside "+workplace.isInBuilding(station)+" Carpenter has not returned paid wood; position "+actor.blockPosition()+" ticks "+actor.tickCount+" nav "+actor.getNavigation().isDone()+" cargo "+actor.getPersistentData().getCompound("colonyautopilot:carpenter_trip"));
                    manager.deleteColonyByWorld(colony.getID(),false,level);
                });
                return;
            }
            var result=review.invoke(null,colony,level,observedWarehouse);
            var worker=actor.getCitizenData();
            var reach=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("inReach",ServerLevel.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,net.minecraft.core.BlockPos.class);
            reach.setAccessible(true);
            test.assertTrue(result!=null,"No conversion for the outstanding log: job="+worker.getJob().getClass().getSimpleName()
                +", type="+workplace.getClass().getName()+", level="+workplace.getBuildingLevel()+", orders="+hut.getNeededResources().values().stream().map(r->r.getAmount()+"/"+r.getAvailable()+"/"+r.getAmountInDelivery()).toList()
                +", routes="+colony.getServerBuildingManager().getBuildings().values().stream().filter(b->b.getBuildingLevel()>0).flatMap(b->b.getModules(com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule.class).stream()).map(m->m.getAssignedCitizen().size()).toList()
                +", cutter="+level.getBlockState(workplace.getID().east())+", reachable="+reach.invoke(null,level,actor,workplace.getID().east())+"/"+reach.invoke(null,level,actor,workplace.getID().north())
                +", inside="+workplace.isInBuilding(actor.blockPosition())+", worker="+actor.blockPosition()+", rack="+workplace.getID().north()
                +", asleep="+worker.isAsleep()+", task="+(worker.getJob() instanceof com.minecolonies.core.colony.jobs.AbstractJobCrafter<?,?> crafter && crafter.hasTask())
                +", order="+hut.hasWorkOrder()+", stock="+stock.getStackInSlot(0));
            test.assertTrue(review.invoke(null,colony,level,observedWarehouse)==null && stock.getStackInSlot(0).getCount()==1,
                "Repeated review consumed extra logs");
            test.assertTrue(stock.getStackInSlot(1).is(Items.CHERRY_LOG),"Converted log missing from the worker's physical rack");
            test.succeed();
        } finally {if(!distant){manager.deleteColonyByWorld(colony.getID(),false,level);}}
    }
    @GameTest(template="colony")
    public static void installedScriptPaysForBothStepsAndProtectsReservedInput(GameTestHelper test) throws ReflectiveOperationException {
        var stock=new ItemStackHandler(2);
        stock.setStackInSlot(0,new ItemStack(Items.ACACIA_LOG,2));
        var target=new ItemStack(Items.CHERRY_LOG);
        var convert=Class.forName("com.backwards.colonyautopilot.CitizenWoodConversion").getDeclaredMethod("convert",
            ServerLevel.class,IItemHandlerModifiable.class,ItemStack.class,Predicate.class);
        convert.setAccessible(true);
        Predicate<ItemStack> reserved=s->false, free=s->true;
        test.assertTrue(convert.invoke(null,test.getLevel(),stock,target,reserved)==null && stock.getStackInSlot(0).getCount()==2,
            "Reserved input was consumed");
        var report=(String)convert.invoke(null,test.getLevel(),stock,target,free);
        test.assertTrue(report!=null && report.contains(" → ") && report.contains("kubejs:universal_wood_v14/")
            && stock.getStackInSlot(0).is(Items.ACACIA_LOG) && stock.getStackInSlot(0).getCount()==1
            && stock.getStackInSlot(1).is(Items.CHERRY_LOG) && stock.getStackInSlot(1).getCount()==1,
            "Actual installed two-stage conversion failed: "+report);
        test.succeed();
    }
}
