package fixture;

import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_wood")
@PrefixGameTestTemplate(false)
public final class FoundingTableGameTest {
    @GameTest(template="colony",batch="founding_mine_wool")
    public static void managedExcavationDoesNotLockItsOwnBeddingWool(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(5,3,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("2f33cac5-c820-4479-aa7a-dacbaab3c1d5"),"MineWool"));
        var colony=manager.createColony(level,at,owner,"Mine bedding","Caledonia");
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
            NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
            var mine=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutMiner,at.east(16),"fundamentals/miner",0);
            var position=mine.getID().south();
            var blocks=Class.forName("com.backwards.colonyautopilot.FoundingWool").getDeclaredMethod("blocksShearing",IColony.class,IBuilding.class,BlockPos.class);
            blocks.setAccessible(true);
            test.assertTrue((boolean)blocks.invoke(null,colony,mine,position),"A manually placed Mine must retain footprint protection");
            NativeFoundingSuppliesGameTests.recordManagedPlacement(colony,mine.getID(),net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutMiner));
            test.assertTrue(!(boolean)blocks.invoke(null,colony,mine,position),"Wild wool inside a managed excavation must remain obtainable");
            mine.setBuildingLevel(1);
            test.assertTrue((boolean)blocks.invoke(null,colony,mine,position),"Completed workplaces must retain footprint protection");
            mine.setBuildingLevel(0);
            var shield=Class.forName("com.backwards.colonyautopilot.DashboardSiteSettings").getDeclaredMethod("setBuilding",IColony.class,BlockPos.class,net.minecraft.resources.ResourceLocation.class,boolean.class);
            shield.setAccessible(true);
            var mineType=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutMiner);
            shield.invoke(null,colony,mine.getID(),mineType,true);
            test.assertTrue((boolean)blocks.invoke(null,colony,mine,position),"A protected managed excavation must not permit shearing");
            shield.invoke(null,colony,mine.getID(),mineType,false);
            var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
            citizen.setSaturation(20);
            colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,java.util.List.of(at.south(),at.north(),at.west()),true);
            test.assertTrue(citizen.getEntity().isPresent(),"The native citizen must spawn on the prepared founding ground");
            var worker=citizen.getEntity().orElseThrow();
            worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(position.east()));
            citizen.getInventory().setStackInSlot(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SHEARS));
            var sheep=net.minecraft.world.entity.EntityType.SHEEP.create(level);
            sheep.setColor(net.minecraft.world.item.DyeColor.WHITE);
            sheep.moveTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(position));
            level.addFreshEntity(sheep);
            var collect=Class.forName("com.backwards.colonyautopilot.FoundingWool").getDeclaredMethod("collect",IColony.class,ServerLevel.class,IBuilding.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class);
            collect.setAccessible(true);
            var result=collect.invoke(null,colony,level,colony.getServerBuildingManager().getTownHall(),worker);
            test.assertTrue(sheep.isSheared() && citizen.getInventory().getStackInSlot(0).getDamageValue()==1,
                "The managed Mine exception must use native shearing and wear the paid tool: "+result);
            int wool=0;
            for(int slot=0;slot<citizen.getInventory().getSlots();slot++){
                var item=citizen.getInventory().getStackInSlot(slot);
                if(item.is(net.minecraft.world.item.Items.WHITE_WOOL)){wool+=item.getCount();}
            }
            test.assertTrue(wool>=1 && wool<=3,"The citizen must collect the native sheep's actual wool drops");
            sheep.discard();
            test.succeed();
        } finally {manager.deleteColonyByWorld(colony.getID(),false,level);}
    }

    @GameTest(template="colony",batch="founding_guard_reserve")
    public static void nativeGuardHiringPreservesTheFoundingReserve(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(5,3,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("c2bbdcab-09e7-45ea-8ec7-180fe5826db3"),"FoundingReserve"));
        var colony=manager.createColony(level,at,owner,"Founding reserve","Caledonia");
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
            NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
            var tower=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutGuardTower,at.east(6),"military/guardtower",1);
            var seat=tower.getModuleMatching(com.minecolonies.core.colony.buildings.modules.GuardBuildingModule.class,
                module->module.getJobEntry()==com.minecolonies.api.colony.jobs.ModJobs.knight.get());
            test.assertTrue(seat!=null,"The real guard post must expose a Knight module");
            for(var entry:java.util.Map.of("planning.realisticProgression","true","planning.hutProcurement","true",
                "growth.enabled","true","strategy.mode","auto","strategy.allowEmployment","true","workforce.reserve","1").entrySet()){
                test.assertTrue(com.backwards.colonyautopilot.ColonySettings.set(colony,com.backwards.colonyautopilot.ColonySettings.key(entry.getKey()),entry.getValue(),"GameTest",false)==null,
                    "Cannot configure founding reserve: "+entry.getKey());
            }
            var census=colony.getCitizenManager();
            var adult=census.createAndRegisterCivilianData();
            census.spawnOrCreateCivilian(adult,level,java.util.List.of(at.south()),true);
            adult.setSaturation(20);
            test.assertTrue(com.backwards.colonyautopilot.WorkforceDirector.nativeCandidate(census,seat,colony)==null,
                "Native automatic guard hiring must leave the last founding adult available for food and paid supplies");
            var staffGuard=Class.forName("com.backwards.colonyautopilot.GrowthDirector").getDeclaredMethod("staffGuardPost",IColony.class,IBuilding.class,java.util.Set.class);
            staffGuard.setAccessible(true);
            test.assertTrue(!(boolean)staffGuard.invoke(null,colony,tower,java.util.Set.of(seat.getJobEntry())) && adult.getJob()==null,
                "Autopilot's restored militia staffing path must preserve the same founding reserve");
            com.backwards.colonyautopilot.ColonySettings.set(colony,com.backwards.colonyautopilot.ColonySettings.key("workforce.reserve"),"0","GameTest",false);
            test.assertTrue(com.backwards.colonyautopilot.WorkforceDirector.nativeCandidate(census,seat,colony)!=null,"An explicit zero reserve must permit normal native guard hiring");
            com.backwards.colonyautopilot.ColonySettings.set(colony,com.backwards.colonyautopilot.ColonySettings.key("workforce.reserve"),"1","GameTest",false);
            var mine=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutMiner,at.west(6),"fundamentals/miner",1);
            var miner=census.createAndRegisterCivilianData();
            census.spawnOrCreateCivilian(miner,level,java.util.List.of(at.north()),true);miner.setSaturation(20);
            test.assertTrue(com.backwards.colonyautopilot.WorkforceDirector.nativeCandidate(census,seat,colony)==null,
                "Guard hiring must also reserve the adult required by an existing unstaffed Mine");
            mine.setBuildingLevel(0);
            NativeFoundingSuppliesGameTests.recordManagedPlacement(colony,mine.getID(),net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutMiner));
            var mineOrder=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,mine);
            colony.getWorkManager().addWorkOrder(mineOrder,true);
            test.assertTrue(com.backwards.colonyautopilot.WorkforceDirector.nativeCandidate(census,seat,colony)==null,
                "An embedded guard must not take the future Miner's adult while its managed Mine is still under construction");
            test.assertTrue(!(boolean)staffGuard.invoke(null,colony,tower,java.util.Set.of(seat.getJobEntry())) && miner.getJob()==null,
                "Direct militia staffing must also preserve the future Miner's adult");
            test.assertTrue(seat.assignCitizen(adult) && adult.getWorkBuilding()==tower,"Manual guard assignment must remain supported");
            com.backwards.colonyautopilot.WorkforceDirector.nativeCandidate(census,seat,colony);
            test.assertTrue(adult.getWorkBuilding()==tower,"Reserve enforcement must never remove an existing guard");
            test.succeed();
        } finally {manager.deleteColonyByWorld(colony.getID(),false,level);}
    }
    @GameTest(template="colony",batch="sawmill_local_sticks",timeoutTicks=500)
    public static void carpenterLearnsSticksFromAvailableSpruce(GameTestHelper test) throws Exception {
        verifyLocalStickLesson(test,net.minecraft.world.item.Items.SPRUCE_PLANKS);
    }

    static void verifyLocalStickLesson(GameTestHelper test,net.minecraft.world.item.Item wood) throws Exception {
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(5,3,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("cff70eb4-bde6-4e78-9455-efef746402fe"),"LocalWood"));
        var colony=manager.createColony(level,at,owner,"Local wood sticks","Caledonia");
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
            NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
            var mill=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutSawmill,at.east(5),"craftsmanship/carpentry/sawmill",1);
            NativeStrategicGovernorGameTests.staff(test,colony,mill,mill.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.east(4));
            var rack=(TileEntityRack)level.getBlockEntity(mill.getID());
            rack.getInventory().setStackInSlot(0,new net.minecraft.world.item.ItemStack(wood,16));
            var type=Class.forName("com.backwards.colonyautopilot.WorkshopDirector");
            var constructor=type.getDeclaredConstructor(com.backwards.colonyautopilot.GrowthDirector.class);
            constructor.setAccessible(true);
            var director=constructor.newInstance((Object)null);
            var teach=type.getDeclaredMethod("teachLessons",IColony.class,IBuilding.class,net.minecraft.world.level.block.Block.class,boolean.class);
            teach.setAccessible(true);
            // This is a controlled unlocked-workshop fixture, not a claim that
            // the founding colony earned research. Production still checks it.
            var unlock=NativeWorkshopTeamsGameTests.class.getDeclaredMethod("unlock",IColony.class,String.class,net.minecraft.world.level.block.Block.class);
            unlock.setAccessible(true);
            unlock.invoke(null,colony,"woodwork",ModBlocks.blockHutSawmill);
            teach.invoke(director,colony,mill,ModBlocks.blockHutSawmill,false);
            var query=type.getDeclaredMethod("recipeOptions",IColony.class,net.minecraft.world.item.ItemStack.class,java.util.function.ToIntFunction.class);
            query.setAccessible(true);
            var explanation=query.invoke(director,colony,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK),
                (java.util.function.ToIntFunction<net.minecraft.world.item.ItemStack>)(stack->stack.is(wood)?16:0));
            var recipes=mill.getModules(com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule.class).stream()
                .flatMap(module->module.getRecipes().stream()).map(manager.getRecipeManager()::getRecipe).filter(java.util.Objects::nonNull)
                .filter(recipe->recipe.getPrimaryOutput().is(net.minecraft.world.item.Items.STICK)).toList();
            test.assertTrue(recipes.stream().anyMatch(recipe->recipe.getCleanedInput().stream().allMatch(input->input.getItemStack().is(wood))),
                "The staffed Carpenter must learn a real compatible stick recipe using its available wood stock: "+recipes+" query="+explanation);
            test.assertTrue(recipes.stream().noneMatch(recipe->recipe.getCleanedInput().stream().anyMatch(input->input.getItemStack().is(net.minecraft.world.item.Items.OAK_PLANKS))),
                "Default lessons must not install an unfunded oak-only stick recipe");
            test.assertTrue(rack.getInventory().getStackInSlot(0).getCount()==16,"Learning must not consume materials or simulate production");
            var module=mill.getModules(com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule.class).getFirst();
            var cap=com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule.class.getDeclaredMethod("getMaxRecipes");
            cap.setAccessible(true);
            com.backwards.colonyautopilot.ColonySettings.set(colony,com.backwards.colonyautopilot.ColonySettings.key("production.unlimitedRecipes"),"false","GameTest",false);
            int normal=(int)cap.invoke(module);
            com.backwards.colonyautopilot.ColonySettings.set(colony,com.backwards.colonyautopilot.ColonySettings.key("production.unlimitedRecipes"),"true","GameTest",false);
            test.assertTrue((int)cap.invoke(module)==Integer.MAX_VALUE,"Enabled capacity option must reach native module and client serialization");
            for(var item:net.minecraft.core.registries.BuiltInRegistries.ITEM){
                var plank=new net.minecraft.world.item.ItemStack(item);
                if(!plank.is(net.minecraft.tags.ItemTags.PLANKS)){continue;}
                var input=net.minecraft.world.item.crafting.CraftingInput.of(2,2,java.util.List.of(plank,net.minecraft.world.item.ItemStack.EMPTY,plank.copy(),net.minecraft.world.item.ItemStack.EMPTY));
                var actual=level.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING,input,level);
                if(actual.isEmpty()){continue;}
                var output=actual.get().value().assemble(input,level.registryAccess());
                if(!output.is(net.minecraft.world.item.Items.STICK)){continue;}
                var storage=com.minecolonies.api.crafting.RecipeStorage.builder().withInputs(java.util.List.of(new com.minecolonies.api.crafting.ItemStorage(plank.copyWithCount(2))))
                    .withPrimaryOutput(output).withGridSize(2).withIntermediate(Blocks.AIR).build();
                module.addRecipe(manager.getRecipeManager().checkOrAddRecipe(storage));
            }
            int learned=module.getRecipes().size();
            test.assertTrue(learned>normal,"Real compatible recipes must be accepted beyond native capacity "+normal+", learned "+learned);
            var invalid=com.minecolonies.api.crafting.RecipeStorage.builder().withInputs(java.util.List.of(new com.minecolonies.api.crafting.ItemStorage(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT,3))))
                .withPrimaryOutput(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE)).withGridSize(3).withIntermediate(Blocks.AIR).build();
            test.assertTrue(!module.addRecipe(manager.getRecipeManager().checkOrAddRecipe(invalid)),"Unlimited capacity must not let a Carpenter accept a Blacksmith recipe");
            com.backwards.colonyautopilot.ColonySettings.set(colony,com.backwards.colonyautopilot.ColonySettings.key("production.unlimitedRecipes"),"false","GameTest",false);
            test.assertTrue((int)cap.invoke(module)==normal && module.getRecipes().size()==learned,"Disabling unlimited capacity must restore the limit without deleting existing recipes");

            test.succeed();
        } finally { manager.deleteColonyByWorld(colony.getID(),false,level); }
    }
    @GameTest(template="colony",batch="founding_partial_ingredients")
    public static void partialIngredientsAdvanceWithoutIngotNuggetCycles(GameTestHelper test) throws Exception {
        var root=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
        var trialType=Class.forName(root.getName()+"$Trial");
        var constructor=trialType.getDeclaredConstructor(net.neoforged.neoforge.items.IItemHandlerModifiable.class,java.util.Map.class);
        var funded=root.getDeclaredMethod("fundedHutIngredient",ServerLevel.class,trialType,net.minecraft.world.item.ItemStack.class);
        constructor.setAccessible(true);funded.setAccessible(true);
        var stock=new net.neoforged.neoforge.items.ItemStackHandler(4);
        stock.setStackInSlot(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_SLAB,6));
        stock.setStackInSlot(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_PLANKS,3));
        var step=funded.invoke(null,test.getLevel(),constructor.newInstance(stock,null),new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COMPOSTER));
        test.assertTrue(step!=null,"Six slabs must not hide the seventh slab required by the real composter recipe");
        var after=step.getClass().getDeclaredMethod("after");after.setAccessible(true);
        var result=(net.minecraft.world.item.ItemStack[])after.invoke(step);
        test.assertTrue(java.util.Arrays.stream(result).filter(s->s.is(net.minecraft.world.item.Items.OAK_SLAB)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum()==12
            && java.util.Arrays.stream(result).noneMatch(s->s.is(net.minecraft.world.item.Items.OAK_PLANKS)),"The next native recipe must consume three planks and produce six slabs");
        var bedding=new net.neoforged.neoforge.items.ItemStackHandler(9);
        bedding.setStackInSlot(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.POPPY,5));
        bedding.setStackInSlot(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHITE_WOOL,2));
        bedding.setStackInSlot(2,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STRING,13));
        bedding.setStackInSlot(3,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SPRUCE_PLANKS,8));
        test.assertTrue(funded.invoke(null,test.getLevel(),constructor.newInstance(bedding,null),new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.RED_BED))!=null,
            "A partial bed bill with real flowers and string must advance instead of endlessly composting more flowers");
        var paidBed=new net.neoforged.neoforge.items.ItemStackHandler(9);
        paidBed.setStackInSlot(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.RED_WOOL,3));
        paidBed.setStackInSlot(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SPRUCE_PLANKS,8));
        var searchType=Class.forName(root.getName()+"$Search");
        var searchConstructor=searchType.getDeclaredConstructor(ServerLevel.class);
        var ensure=searchType.getDeclaredMethod("ensure",trialType,net.minecraft.world.item.ItemStack.class,java.util.Set.class,int.class);
        searchConstructor.setAccessible(true);ensure.setAccessible(true);
        test.assertTrue(ensure.invoke(searchConstructor.newInstance(test.getLevel()),constructor.newInstance(paidBed,null),
            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.RED_BED),new java.util.HashSet<>(),0)!=null,
            "Fully paid coloured wool and non-oak planks must beat unfunded bed recolouring alternatives");
        stock.setStackInSlot(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT));
        stock.setStackInSlot(1,net.minecraft.world.item.ItemStack.EMPTY);
        test.assertTrue(funded.invoke(null,test.getLevel(),constructor.newInstance(stock,null),new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SHEARS))==null,
            "One of two required ingots must not loop through nuggets and back into the same single ingot");
        test.succeed();
    }
    @GameTest(template="colony",batch="installed_wool_string")
    public static void installedStringRecipeFundsTheFortressGuardHut(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        test.assertTrue(level.getRecipeManager().byKey(net.minecraft.resources.ResourceLocation.parse("betterwithminecolonies:blocks_of_things/wool_to_string")).isPresent(),
            "This integration profile must load the installed Better With Minecolonies recipe");
        var root=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
        var trialType=Class.forName(root.getName()+"$Trial");
        var searchType=Class.forName(root.getName()+"$Search");
        var trial=trialType.getDeclaredConstructor(net.neoforged.neoforge.items.IItemHandlerModifiable.class,java.util.Map.class);
        var search=searchType.getDeclaredConstructor(ServerLevel.class);
        var ensure=searchType.getDeclaredMethod("ensure",trialType,net.minecraft.world.item.ItemStack.class,java.util.Set.class,int.class);
        var steps=trialType.getDeclaredField("steps");
        var commit=trialType.getDeclaredMethod("commit",net.neoforged.neoforge.items.IItemHandlerModifiable.class,Class.forName(root.getName()+"$Step"));
        for(var access:java.util.List.<java.lang.reflect.AccessibleObject>of(trial,search,ensure,steps,commit)){access.setAccessible(true);}
        var stock=new net.neoforged.neoforge.items.ItemStackHandler(27);
        stock.setStackInSlot(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHITE_WOOL,4));
        stock.setStackInSlot(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.FLINT));
        stock.setStackInSlot(2,new net.minecraft.world.item.ItemStack(Blocks.SPRUCE_PLANKS,8));
        stock.setStackInSlot(4,new net.minecraft.world.item.ItemStack(Blocks.SPRUCE_LOG,4));
        stock.setStackInSlot(5,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK));
        stock.setStackInSlot(3,new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(
            net.minecraft.resources.ResourceLocation.parse("structurize:sceptergold")).orElseThrow()));
        var wanted=new net.minecraft.world.item.ItemStack(ModBlocks.blockHutGuardTower);
        var missing=searchType.getDeclaredField("missing");
        missing.setAccessible(true);
        stock.setStackInSlot(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHITE_WOOL,3));
        var shortSearch=search.newInstance(level);
        test.assertTrue(ensure.invoke(shortSearch,trial.newInstance(stock,null),wanted,new java.util.HashSet<>(),0)==null,
            "The hut chain must not manufacture missing wool");
        test.assertTrue(((java.util.Map<?,?>)missing.get(shortSearch)).values().stream()
            .anyMatch(value->((net.minecraft.world.item.ItemStack)value).is(net.minecraft.world.item.Items.WHITE_WOOL)),
            "The unpaid hut chain must expose its wool dependency for real shearing: "+missing.get(shortSearch));
        stock.setStackInSlot(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHITE_WOOL,4));
        stock.setStackInSlot(1,net.minecraft.world.item.ItemStack.EMPTY);
        shortSearch=search.newInstance(level);
        test.assertTrue(ensure.invoke(shortSearch,trial.newInstance(stock,null),wanted,new java.util.HashSet<>(),0)==null,
            "The hut chain must not manufacture missing flint");
        test.assertTrue(((java.util.Map<?,?>)missing.get(shortSearch)).values().stream()
            .anyMatch(value->((net.minecraft.world.item.ItemStack)value).is(net.minecraft.world.item.Items.FLINT)),
            "The unpaid hut chain must expose its flint dependency for real gravel harvesting: "+missing.get(shortSearch));
        stock.setStackInSlot(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.FLINT));
        // The same colony must work with logs rather than pre-supplied boards.
        // Ranking a plank tag alphabetically would exhaust the bounded search on
        // unavailable acacia/bamboo alternatives before using these spruce logs.
        stock.setStackInSlot(2,net.minecraft.world.item.ItemStack.EMPTY);
        var plan=ensure.invoke(search.newInstance(level),trial.newInstance(stock,null),wanted,new java.util.HashSet<>(),0);
        test.assertTrue(plan!=null,"The real wool/flint, bow and hut recipes must resolve as a paid chain");
        for(var step:(java.util.List<?>)steps.get(plan)){
            test.assertTrue((boolean)commit.invoke(trial.newInstance(stock,null),stock,step),"Each registered recipe step must commit its real inputs once");
        }
        test.assertTrue(java.util.stream.IntStream.range(0,stock.getSlots()).mapToObj(stock::getStackInSlot)
            .filter(s->s.is(wanted.getItem())).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum()==2,
            "The installed hut recipe produces exactly two Guard Tower items");
        test.assertTrue(java.util.stream.IntStream.range(0,stock.getSlots()).mapToObj(stock::getStackInSlot)
            .noneMatch(s->s.is(net.minecraft.world.item.Items.WHITE_WOOL) || s.is(net.minecraft.world.item.Items.FLINT)),"The string recipe must consume four wool and one flint");
        test.succeed();
    }

    @GameTest(template="colony",batch="scroll_timber_dependency")
    public static void resourceScrollRequestsTimberForItsMissingSticks(GameTestHelper test) throws Exception {
        var root=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
        var trialType=Class.forName(root.getName()+"$Trial");
        var searchType=Class.forName(root.getName()+"$Search");
        var trial=trialType.getDeclaredConstructor(net.neoforged.neoforge.items.IItemHandlerModifiable.class,java.util.Map.class);
        var search=searchType.getDeclaredConstructor(ServerLevel.class);
        var ensure=searchType.getDeclaredMethod("ensure",trialType,net.minecraft.world.item.ItemStack.class,java.util.Set.class,int.class);
        var missing=searchType.getDeclaredField("missing");
        var needsTimber=root.getDeclaredMethod("needsTimber",java.util.Collection.class);
        for(var access:java.util.List.<java.lang.reflect.AccessibleObject>of(trial,search,ensure,missing,needsTimber)){access.setAccessible(true);}
        var stock=new net.neoforged.neoforge.items.ItemStackHandler(27);
        stock.setStackInSlot(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LEATHER,3));
        stock.setStackInSlot(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK,2));
        var registry=net.minecraft.core.registries.BuiltInRegistries.ITEM;
        stock.setStackInSlot(2,new net.minecraft.world.item.ItemStack(registry.getOptional(net.minecraft.resources.ResourceLocation.parse("structurize:sceptergold")).orElseThrow()));
        var scroll=new net.minecraft.world.item.ItemStack(registry.getOptional(net.minecraft.resources.ResourceLocation.parse("minecolonies:resourcescroll")).orElseThrow());
        var planning=search.newInstance(test.getLevel());
        test.assertTrue(ensure.invoke(planning,trial.newInstance(stock,null),scroll,new java.util.HashSet<>(),0)==null,
            "Two sticks cannot pay the registered Resource Scroll recipe");
        var shortages=((java.util.Map<?,?>)missing.get(planning)).values();
        test.assertTrue((boolean)needsTimber.invoke(null,shortages),"The registered scroll dependency must ask founders to harvest wood for missing sticks");
        test.assertTrue(stock.getStackInSlot(0).getCount()==3 && stock.getStackInSlot(1).getCount()==2,
            "Feasibility checks must preserve the actual supplies");
        test.succeed();
    }

    @GameTest(template="colony",batch="reachable_trunk")
    public static void foundingWorkerCanReachExposedTrunkUnderside(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        var feet=test.absolutePos(new BlockPos(4,3,4));
        var target=feet.above(5);
        for(int i=1;i<5;i++){level.setBlockAndUpdate(feet.above(i),Blocks.AIR.defaultBlockState());}
        level.setBlockAndUpdate(target,Blocks.SPRUCE_LOG.defaultBlockState());
        var eyes=net.minecraft.world.phys.Vec3.atBottomCenterOf(feet).add(0,1.55,0);
        var visible=Class.forName("com.backwards.colonyautopilot.FoundingTimber")
            .getDeclaredMethod("visibleLogFace",ServerLevel.class,net.minecraft.world.phys.Vec3.class,BlockPos.class);
        visible.setAccessible(true);
        test.assertTrue((boolean)visible.invoke(null,level,eyes,target),"Exposed lower face should be within reach");
        test.assertTrue(!(boolean)visible.invoke(null,level,eyes.add(0,-1,0),target),"Log is too far above the citizen");
        level.setBlockAndUpdate(target.below(),Blocks.COBBLESTONE.defaultBlockState());
        test.assertTrue(!(boolean)visible.invoke(null,level,eyes,target),"Solid stone should block access");
        test.succeed();
    }

    @GameTest(template="colony",batch="tavern_barrel_supply")
    public static void tavernPrerequisiteUsesLocallyAvailableWoodForBarrelSlabs(GameTestHelper test) throws Exception {
        var root=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
        var trialType=Class.forName(root.getName()+"$Trial");
        var trial=trialType.getDeclaredConstructor(net.neoforged.neoforge.items.IItemHandlerModifiable.class,java.util.Map.class);
        var step=root.getDeclaredMethod("fundedHutIngredient",ServerLevel.class,trialType,net.minecraft.world.item.ItemStack.class);
        var commit=trialType.getDeclaredMethod("commit",net.neoforged.neoforge.items.IItemHandlerModifiable.class,Class.forName(root.getName()+"$Step"));
        trial.setAccessible(true);step.setAccessible(true);commit.setAccessible(true);
        var stock=new net.neoforged.neoforge.items.ItemStackHandler(10);
        stock.setStackInSlot(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BIRCH_PLANKS,3));
        stock.setStackInSlot(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SPRUCE_PLANKS,8));
        var buildTool=net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(net.minecraft.resources.ResourceLocation.parse("structurize:sceptergold")).orElseThrow();
        stock.setStackInSlot(2,new net.minecraft.world.item.ItemStack(buildTool));
        var kit=new net.minecraft.world.item.ItemStack(ModBlocks.blockHutTavern);
        for(int i=0;i<2;i++){
            var before=trial.newInstance(stock,null);
            var next=step.invoke(null,test.getLevel(),before,kit);
            test.assertTrue(next!=null && (boolean)commit.invoke(before,stock,next),"Could not fund step "+i+" towards the Tavern's barrel");
        }
        int barrels=java.util.stream.IntStream.range(0,stock.getSlots()).mapToObj(stock::getStackInSlot)
            .filter(item->item.is(net.minecraft.world.item.Items.BARREL)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
        test.assertTrue(barrels==1,"The registered Tavern recipe needs an actual vanilla barrel");
        test.succeed();
    }

    @GameTest(template="colony",batch="fence_material_reservations")
    public static void foundingFenceRetainsDarkOakWhileCraftingSticks(GameTestHelper test) throws Exception {
        var root=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
        var trialType=Class.forName(root.getName()+"$Trial");
        var searchType=Class.forName(root.getName()+"$Search");
        var trial=trialType.getDeclaredConstructor(net.neoforged.neoforge.items.IItemHandlerModifiable.class,java.util.Map.class);
        var search=searchType.getDeclaredConstructor(ServerLevel.class);
        var ensure=searchType.getDeclaredMethod("ensure",trialType,net.minecraft.world.item.ItemStack.class,java.util.Set.class,int.class);
        var steps=trialType.getDeclaredField("steps");
        var commit=trialType.getDeclaredMethod("commit",net.neoforged.neoforge.items.IItemHandlerModifiable.class,Class.forName(root.getName()+"$Step"));
        for(var member:java.util.List.of(trial,search,ensure,steps,commit)){member.setAccessible(true);}
        var stock=new net.neoforged.neoforge.items.ItemStackHandler(8);
        var dark=net.minecraft.world.item.Items.DARK_OAK_PLANKS;
        stock.setStackInSlot(0,new net.minecraft.world.item.ItemStack(dark,1));
        stock.setStackInSlot(1,new net.minecraft.world.item.ItemStack(dark,3));
        stock.setStackInSlot(2,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SPRUCE_PLANKS,2));
        stock.setStackInSlot(3,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK));
        var fence=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DARK_OAK_FENCE);
        for(int i=0;i<2;i++){
            var before=trial.newInstance(stock,null);
            var plan=ensure.invoke(search.newInstance(test.getLevel()),before,fence,new java.util.HashSet<>(),0);
            test.assertTrue(plan!=null,"A payable dark oak fence must reserve four dark oak boards and use spruce for the missing sticks");
            var first=((java.util.List<?>)steps.get(plan)).getFirst();
            test.assertTrue((boolean)commit.invoke(before,stock,first),"Paid table commit failed");
            if(i==0){test.assertTrue(stock.getStackInSlot(0).getCount()+stock.getStackInSlot(1).getCount()==4,
                "Preparing sticks consumed reserved dark oak boards");}
        }
        int total=java.util.stream.IntStream.range(0,stock.getSlots()).mapToObj(stock::getStackInSlot)
            .filter(stack->stack.is(fence.getItem())).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
        test.assertTrue(total==3,"One paid native recipe should have yielded three dark oak fences");
        test.succeed();
    }

    @GameTest(template="colony",batch="stored_sapling",timeoutTicks=400)
    public static void founderReplantsSpruceFromFirstBuildersRack(GameTestHelper test) throws Exception{
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(5,4,5));
        // These are stationary native transaction checks. Loading and claiming
        // ground alone does not make its actors or later work targets tick.
        for(int x=(at.getX()-96)>>4;x<=(at.getX()+96)>>4;x++)for(int z=(at.getZ()-96)>>4;z<=(at.getZ()+96)>>4;z++){
            level.getChunk(x,z,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,true);
        }
        var forced=new java.util.ArrayList<net.minecraft.world.level.ChunkPos>();
        for(int x=(at.getX()-64)>>4;x<=(at.getX()+64)>>4;x++)for(int z=(at.getZ()-64)>>4;z<=(at.getZ()+64)>>4;z++){
            var chunk=new net.minecraft.world.level.ChunkPos(x,z);
            if(!level.getForcedChunks().contains(chunk.toLong())){level.setChunkForced(x,z,true);forced.add(chunk);}
        }
        awaitStoredSpruceActivity(test,at,forced,0);
    }

    private static void awaitStoredSpruceActivity(GameTestHelper test,BlockPos at,
        java.util.List<net.minecraft.world.level.ChunkPos> forced,int waited){
        var level=test.getLevel();
        var cells=java.util.List.of(at,at.east(6).south(),at.east(23),at.east(23).south(),at.east(23).north(4),
            at.east(23).north(3),at.east(58).north(3));
        if(cells.stream().anyMatch(cell->!level.isLoaded(cell) || !level.isPositionEntityTicking(cell))){
            if(waited>=160){
                for(var chunk:forced){level.setChunkForced(chunk.x,chunk.z,false);}
                test.fail("The stored sapling fixture requires real native activity at its original transaction and errand cells");return;
            }
            test.runAfterDelay(5,()->awaitStoredSpruceActivity(test,at,forced,waited+5));return;
        }
        try{runStoredSpruceTransactions(test,at);}
        catch(Exception failure){throw new IllegalStateException(failure);}
        finally{for(var chunk:forced){level.setChunkForced(chunk.x,chunk.z,false);}}
    }

    private static void runStoredSpruceTransactions(GameTestHelper test,BlockPos at)throws Exception{
        var level=test.getLevel();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.randomUUID(),"SprucePlanter"));
        var manager=IColonyManager.getInstance();
        var colony=manager.createColony(level,at,owner,"Stored spruce","Caledonia");
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
            var builder=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.east(6),"fundamentals/builder",0);
            var stump=at.east(23);
            var hallRack=(TileEntityRack)level.getBlockEntity(at);
            var from=((TileEntityRack)level.getBlockEntity(builder.getID())).getInventory();
            from.setStackInSlot(0,new net.minecraft.world.item.ItemStack(Blocks.SPRUCE_SAPLING,5));
            hallRack.getPersistentData().putLongArray("colonyautopilot:founding_tree_stumps",new long[]{stump.asLong()});
            var species=new net.minecraft.nbt.CompoundTag();
            species.putString(Long.toString(stump.asLong()),"minecraft:spruce_sapling");
            hallRack.getPersistentData().put("colonyautopilot:founding_tree_stumps_species",species);
            var person=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(person,level,java.util.List.of(at.south(),at.north(),at.east()),true);
            var worker=person.getEntity().orElseThrow();
            worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(builder.getID().south()));
            var type=Class.forName("com.backwards.colonyautopilot.FoundingTimber");
            var collect=type.getDeclaredMethod("collectStoredSapling",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class);
            collect.setAccessible(true);
            var result=collect.invoke(null,colony,level,hall,hallRack,worker);
            test.assertTrue(from.getStackInSlot(0).getCount()==4,"Collect exactly one real sapling from the idle Builder rack: "+result);
            worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(stump.south()));
            var plant=type.getDeclaredMethod("replant",IColony.class,ServerLevel.class,TileEntityRack.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,boolean.class);
            plant.setAccessible(true);
            plant.invoke(null,colony,level,hallRack,worker,false);
            test.assertTrue(level.getBlockState(stump).is(Blocks.SPRUCE_SAPLING) && hallRack.getPersistentData().getLongArray("colonyautopilot:founding_tree_stumps").length==0,
                "Paid matching sapling must be planted at the recorded stump");
            collect.invoke(null,colony,level,hall,hallRack,worker);
            test.assertTrue(from.getStackInSlot(0).getCount()==4,"A completed stump must not withdraw another sapling");
            var unknown=stump.north(2);
            level.setBlockAndUpdate(unknown.above(6),Blocks.SPRUCE_LOG.defaultBlockState());
            hallRack.getPersistentData().putLongArray("colonyautopilot:founding_tree_stumps",new long[]{unknown.asLong()});
            worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(builder.getID().south()));
            collect.invoke(null,colony,level,hall,hallRack,worker);
            worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(unknown.south()));
            plant.invoke(null,colony,level,hallRack,worker,false);
            boolean nearbyPlant=false;
            for(var cell:BlockPos.betweenClosed(unknown.offset(-1,0,-1),unknown.offset(1,0,1))){
                nearbyPlant|=!cell.equals(unknown) && level.getBlockState(cell).is(Blocks.SPRUCE_SAPLING);
            }
            test.assertTrue(from.getStackInSlot(0).getCount()==3 && level.isEmptyBlock(unknown) && nearbyPlant,
                "Use one stored sapling in the clearing beside an old untyped stump with an overhead trunk");
            var exhausted=unknown.north(2);
            var leaf=exhausted.above(2);
            hallRack.getPersistentData().putLongArray("colonyautopilot:founding_tree_stumps",new long[]{exhausted.asLong()});
            worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(exhausted.south()));
            var recover=type.getDeclaredMethod("recoverCanopySeed",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,
                com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,java.util.List.class,BlockPos.class);
            recover.setAccessible(true);
            level.setBlockAndUpdate(leaf,Blocks.SPRUCE_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT,true));
            recover.invoke(null,colony,level,hall,hallRack,worker,java.util.List.of(),leaf);
            test.assertTrue(level.getBlockState(leaf).is(Blocks.SPRUCE_LEAVES),"A decorative leaf at a harvested site must survive");
            level.setBlockAndUpdate(leaf,Blocks.SPRUCE_LEAVES.defaultBlockState());
            com.mojang.logging.LogUtils.getLogger().info("[CANOPY ACTIVITY CONTROL] actor={} actorLoaded={} actorActive={} stump={} stumpLoaded={} stumpActive={} leaf={} leafLoaded={} leafActive={}",
                worker.blockPosition(),level.isLoaded(worker.blockPosition()),level.isPositionEntityTicking(worker.blockPosition()),
                exhausted,level.isLoaded(exhausted),level.isPositionEntityTicking(exhausted),leaf,level.isLoaded(leaf),level.isPositionEntityTicking(leaf));
            test.assertTrue(level.isPositionEntityTicking(worker.blockPosition()) && level.isPositionEntityTicking(exhausted)
                && level.isPositionEntityTicking(leaf),"The actual canopy payment must be tested with a ticking actor and work site");
            recover.invoke(null,colony,level,hall,hallRack,worker,java.util.List.of(),leaf);
            test.assertTrue(level.isEmptyBlock(leaf),"The citizen must physically harvest the reachable natural leaf");
            var food=Class.forName("com.backwards.colonyautopilot.FoundingFood");
            var raw=Class.forName(type.getName()+"$Raw");
            var citizenType=com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class;
            var travel=food.getDeclaredMethod("walkToSupply",ServerLevel.class,citizenType,BlockPos.class,BlockPos.class,raw,net.minecraft.world.item.ItemStack.class);
            var busy=food.getDeclaredMethod("hasHarvestErrand",citizenType,long.class);
            travel.setAccessible(true);busy.setAccessible(true);
            var now=level.getGameTime();
            var timber=raw.getDeclaredField("TIMBER");
            timber.setAccessible(true);
            com.mojang.logging.LogUtils.getLogger().info("[CANOPY ACTIVITY CONTROL] laterErrand={} loaded={} active={}",
                worker.blockPosition().east(35),level.isLoaded(worker.blockPosition().east(35)),level.isPositionEntityTicking(worker.blockPosition().east(35)));
            test.assertTrue(level.isPositionEntityTicking(worker.blockPosition().east(35)),
                "The ordinary expiry check needs an active declared timber destination");
            travel.invoke(null,level,worker,worker.blockPosition().east(35),at,timber.get(null),net.minecraft.world.item.ItemStack.EMPTY);
            test.assertTrue((boolean)busy.invoke(null,worker,now+200) && !(boolean)busy.invoke(null,worker,now+2401),
                "A distant harvest must survive routine reviews and release its worker at expiry");
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
        test.succeed();
    }
    @GameTest(template="colony",batch="founding_owner_tool",timeoutTicks=1800)
    public static void employedMinerWalksForOwnPaidTool(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        // The GameTest runner builds invisible barrier walls around its templates.
        // Put the physical trip in a separate claimed meadow beyond those walls.
        var at=test.absolutePos(new BlockPos(220,80,40));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.randomUUID(),"ToolFetcher"));
        owner.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at));level.addNewPlayer(owner);
        var colony=manager.createColony(level,at,owner,"Miner fetching a tool","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
        for(int x=(at.getX()-2)>>4;x<=(at.getX()+17)>>4;x++){
            for(int z=(at.getZ()-2)>>4;z<=(at.getZ()+2)>>4;z++){level.setChunkForced(x,z,true);}
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
        var mine=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutMiner,at.east(14),"fundamentals/mine",1);
        var miner=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(miner,level,java.util.List.of(at.east(),at.north(),at.west(),at.south(),at.east(3)),true);
        test.assertTrue(miner.getEntity().isPresent(),"Native civilian must spawn on the isolated meadow");
        test.assertTrue(mine.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class).assignCitizen(miner),"Mine must employ its citizen");
        miner.setSaturation(20);
        var actor=miner.getEntity().orElseThrow();
        actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.east(13)));
        var source=(TileEntityRack)level.getBlockEntity(at);
        var pick=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WOODEN_PICKAXE);
        source.getInventory().setStackInSlot(0,pick.copy());
        var request=new com.minecolonies.api.colony.requestsystem.requestable.Tool(com.minecolonies.api.equipment.ModEquipmentTypes.pickaxe.get(),0,mine.getMaxEquipmentLevel());
        var token=mine.createRequest(miner,request,false);
        test.assertTrue(token!=null,"Native Miner must request a real pickaxe");
        var supply=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("foundingSpecialistTool",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,java.util.List.class);
        supply.setAccessible(true);
        String[] last={"waiting for native demand"};
        double[] closest={Double.POSITIVE_INFINITY};
        test.succeedWhen(()->{
            colony.getPackageManager().getCloseSubscribers().add(owner);
            closest[0]=Math.min(closest[0],actor.position().distanceTo(net.minecraft.world.phys.Vec3.atCenterOf(at)));
            if(actor.tickCount%200==0){
                com.mojang.logging.LogUtils.getLogger().info("Miner pickup fixture at {}, Hall {}, closest {}, feet {}, navigation {}, outcome {}",
                    actor.position(),at,closest[0],level.getBlockState(actor.blockPosition()),actor.getNavigation().getTargetPos(),last[0]);
            }
            if(level.getGameTime()%10==0){
                try{last[0]=String.valueOf(supply.invoke(null,colony,level,hall,source,java.util.List.of(actor)));}
                catch(ReflectiveOperationException e){throw new IllegalStateException("specialist trip",e);}
            }
            test.assertTrue(source.getInventory().getStackInSlot(0).isEmpty(),"Waiting for physical pickup: "+last[0]+" at "+actor.blockPosition()
                +", Hall="+at+", age="+actor.tickCount+", asleep="+miner.isAsleep()+", saturation="+miner.getSaturation()
                +", goals="+actor.goalSelector.getAvailableGoals().stream().filter(g->g.isRunning() || g.getGoal().getClass().getSimpleName().equals("ForageTrip"))
                .map(g->g.getGoal().getClass().getSimpleName()+"/"+g.isRunning()).toList());
            int picks=java.util.stream.IntStream.range(0,miner.getInventory().getSlots()).map(i->{
                var stack=miner.getInventory().getStackInSlot(i);return request.matches(stack)?stack.getCount():0;
            }).sum();
            test.assertTrue(picks==1 && actor.blockPosition().distSqr(at)<=25 && miner.getWorkBuilding()==mine,
                "Miner must walk to the Hall and retain exactly one paid pickaxe and the original job");
            manager.deleteColonyByWorld(colony.getID(),false,level);
        });
    }
    @GameTest(template="colony",batch="founding_paid_native_field",timeoutTicks=2000)
    public static void farmerPlacesOnePaidScarecrowAndUsesNativeRegistration(GameTestHelper test) throws Exception {
        FoundingFieldHydrationGameTest.withTickingMeadow(test,"FieldFixture",meadow->{
        var level=test.getLevel();
        // Keep the seeded native field outside the small template's barrier shell.
        var center=meadow.center;
        var manager=IColonyManager.getInstance();
        var owner=meadow.owner;
        var colony=manager.createColony(level,center,owner,"Paid field test","Caledonia");
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,center);
            for(var pos:BlockPos.betweenClosed(center.offset(-48,0,-48),center.offset(48,3,48))){
                level.setBlock(pos,Blocks.AIR.defaultBlockState(),net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
            }
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
            var farm=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutFarmer,center.east(6),"agriculture/horticulture/farmer",1);
            NativeStrategicGovernorGameTests.staff(test,colony,farm,farm.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),center.south());
            var person=farm.getAllAssignedCitizen().iterator().next();
            var worker=person.getEntity().orElseThrow();
            worker.setNoAi(true);
            person.setSaturation(20);
            for(var entry:java.util.Map.of("planning.realisticProgression","true","planning.hutProcurement","true",
                "growth.enabled","true","strategy.mode","auto","strategy.allowSpending","true").entrySet()){
                test.assertTrue(com.backwards.colonyautopilot.ColonySettings.set(colony,com.backwards.colonyautopilot.ColonySettings.key(entry.getKey()),entry.getValue(),"GameTest",false)==null,
                    "Cannot configure paid field fixture: "+entry.getKey());
            }
            var pond=farm.getID().east(14).north(7).below();
            for(var pos:BlockPos.betweenClosed(pond.offset(-1,0,-1),pond.offset(1,0,1))){level.setBlockAndUpdate(pos,Blocks.WATER.defaultBlockState());}
            var rack=(TileEntityRack)level.getBlockEntity(center);
            var site=Class.forName("com.backwards.colonyautopilot.GrowthDirector").getDeclaredMethod("foundingFieldSoil",ServerLevel.class,IBuilding.class);
            site.setAccessible(true);
            var run=Class.forName("com.backwards.colonyautopilot.FoundingFarmField").getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class);
            run.setAccessible(true);
            var bag=person.getInventory();
            bag.setStackInSlot(0,new net.minecraft.world.item.ItemStack(ModBlocks.blockScarecrow,2));
            bag.setStackInSlot(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHEAT_SEEDS,8));
            class Poll {
                int attempts;
                void check(){
                    boolean done=false;
                    try{
                        var ground=(BlockPos)site.invoke(null,level,farm);
                        if(ground==null){
                            test.assertTrue(attempts++<256,"Expected bounded incremental siting to find the existing water bank");
                            test.runAfterDelay(1,this::check);return;
                        }
                        var stand=BlockPos.withinManhattanStream(ground.above(),2,0,2).map(BlockPos::immutable)
                            .filter(p->!p.equals(ground.above()) && level.isEmptyBlock(p) && level.isEmptyBlock(p.above())
                                && level.getBlockState(p.below()).isFaceSturdy(level,p.below(),Direction.UP)).findFirst().orElseThrow();
                        worker.getNavigation().stop();worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(stand));worker.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                        var action=run.invoke(null,colony,level,hall,rack,worker);
                        test.assertTrue(level.getBlockState(ground.above()).is(ModBlocks.blockScarecrow) && bag.getStackInSlot(0).getCount()==1,"Expected one real field item to be placed: "+action);
                        var registered=colony.getServerBuildingManager().getBuildingExtensions(ext->ext instanceof com.minecolonies.core.colony.buildingextensions.FarmField && ext.getPosition().equals(ground.above()));
                        test.assertTrue(registered.size()==1,"Native placement must register exactly one field");
                        var configureStand=FoundingFieldHydrationGameTest.reachableStand(level,worker,ground.above());
                        worker.getNavigation().stop();worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(configureStand));worker.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                        var confirm=run.invoke(null,colony,level,hall,rack,worker);
                        test.assertTrue(farm.getModule(com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule.class).getOwnedExtensions().contains(registered.iterator().next()),"Expected the native Farm to own the configured field: "+confirm);
                        run.invoke(null,colony,level,hall,rack,worker);
                        test.assertTrue(bag.getStackInSlot(0).getCount()==1 && bag.getStackInSlot(1).getCount()==8,"Repeating commissioning must preserve spare item and planting seeds");
                        var farmRack=(TileEntityRack)level.getBlockEntity(farm.getID());
                        var seed=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHEAT_SEEDS,64);
                        for(int i=0;i<bag.getSlots();i++){bag.setStackInSlot(i,seed.copy());}
                        farmRack.getInventory().setStackInSlot(0,seed.copy());farmRack.getInventory().setStackInSlot(1,seed.copy());
                        worker.getNavigation().stop();worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(farm.getID().south()));worker.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                        var tend=Class.forName("com.backwards.colonyautopilot.FoundingGrain").getDeclaredMethod("work",IColony.class,ServerLevel.class,IBuilding.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class);
                        tend.setAccessible(true);
                        var freed=tend.invoke(null,colony,level,hall,worker);
                        test.assertTrue(java.util.stream.IntStream.range(0,bag.getSlots()).filter(i->bag.getStackInSlot(i).isEmpty()).count()==1
                            && farmRack.getInventory().getStackInSlot(2).getCount()==64,"Farmer must store exactly one extra seed stack when the usual reserve is full and the harvest cannot fit: "+freed);
                        done=true;test.succeed();
                    }catch(Throwable failure){done=true;throw FoundingFieldHydrationGameTest.failure("Paid native field registration failed",failure);}
                    finally{if(done){manager.deleteColonyByWorld(colony.getID(),false,level);meadow.close();}}
                }
            }
            test.runAfterDelay(1,new Poll()::check);
        }catch(Throwable failure){manager.deleteColonyByWorld(colony.getID(),false,level);meadow.close();throw failure;}
        });
    }
    @GameTest(template="colony",batch="founding_farm_hay")
    public static void storedBreadDoesNotHideConstructionWheat(GameTestHelper test) throws ReflectiveOperationException {
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(5,4,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("b2138a18-8f11-478c-9ecb-e72d14a89af1"),"FoundingHay"));
        var colony=manager.createColony(level,at,owner,"Founding farm bill","Caledonia");
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
            var rack=(TileEntityRack)level.getBlockEntity(at);
            rack.getPersistentData().putLong("colonyautopilot:founding_table",at.east().asLong());
            var inv=rack.getInventory();
            inv.insertItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD,16),false);
            var field=Class.forName("com.backwards.colonyautopilot.FoundingFood").getDeclaredMethod("earlyField",IColony.class,ServerLevel.class,IBuilding.class);
            field.setAccessible(true);
            test.assertTrue(!(boolean)field.invoke(null,colony,level,hall),"Meals are already stocked");
            var builder=(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.east(4),"fundamentals/builder",1);
            NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.south());
            var order=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.UPGRADE,builder);
            colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
            builder.getModule(com.minecolonies.core.colony.buildings.modules.BuildingModules.BUILDING_RESOURCES)
                .addNeededResource(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.HAY_BLOCK),1);
            test.assertTrue((boolean)field.invoke(null,colony,level,hall),"A funded meal reserve still permits harvesting for the outstanding hay bale");
            inv.insertItem(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHEAT,9),false);
            test.assertTrue(!(boolean)field.invoke(null,colony,level,hall),"Enough grain for the bale should end the extra harvest");
            var person=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(person,level,java.util.List.of(at.west(),at.south(),at.north(),at),true);
            var helper=person.getEntity().orElseThrow();
            helper.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.west()));
            var bag=person.getInventory();
            var seeds=net.minecraft.world.item.Items.WHEAT_SEEDS;
            for(int slot=0;slot<bag.getSlots();slot++){bag.setStackInSlot(slot,new net.minecraft.world.item.ItemStack(seeds,64));}
            var work=Class.forName("com.backwards.colonyautopilot.FoundingGrain").getDeclaredMethod("work",IColony.class,ServerLevel.class,IBuilding.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class);
            work.setAccessible(true);
            work.invoke(null,colony,level,hall,helper);
            int deposited=java.util.stream.IntStream.range(0,inv.getSlots()).mapToObj(inv::getStackInSlot)
                .filter(s->s.is(seeds)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
            test.assertTrue(deposited==64 && bag.getStackInSlot(0).isEmpty(),"A founder with a seed-filled pack must deposit one real stack and free a harvest slot");
            bag.setStackInSlot(0,new net.minecraft.world.item.ItemStack(seeds,64));
            inv.setStackInSlot(3,new net.minecraft.world.item.ItemStack(seeds,64));
            for(int slot=4;slot<inv.getSlots()-3;slot++){inv.setStackInSlot(slot,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIRT,64));}
            work.invoke(null,colony,level,hall,helper);
            int empty=(int)java.util.stream.IntStream.range(0,inv.getSlots()).filter(slot->inv.getStackInSlot(slot).isEmpty()).count();
            test.assertTrue(bag.getStackInSlot(0).isEmpty() && empty==2,"Three remaining Hall slots must permit a paid seed deposit while keeping two food slots");
            bag.setStackInSlot(0,new net.minecraft.world.item.ItemStack(seeds,64));
            work.invoke(null,colony,level,hall,helper);
            test.assertTrue(bag.getStackInSlot(0).getCount()==64 && java.util.stream.IntStream.range(0,inv.getSlots()).filter(slot->inv.getStackInSlot(slot).isEmpty()).count()==2,
                "Further surplus must not consume the two reserved food slots");
            for(int slot=0;slot<bag.getSlots();slot++){
                bag.setStackInSlot(slot,slot<4?net.minecraft.world.item.ItemStack.EMPTY:new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIRT,64));
            }
            for(int slot=0;slot<inv.getSlots();slot++){
                if(inv.getStackInSlot(slot).isEmpty()){inv.setStackInSlot(slot,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIRT,64));}
            }
            helper.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.west(12)));
            work.invoke(null,colony,level,hall,helper);
            test.assertTrue(java.util.stream.IntStream.range(0,bag.getSlots()).noneMatch(slot->bag.getStackInSlot(slot).is(seeds)),
                "A distant citizen must not remotely extract Hall overflow");
            helper.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.west()));
            var recovery=work.invoke(null,colony,level,hall,helper);
            int hallSeeds=java.util.stream.IntStream.range(0,inv.getSlots()).mapToObj(inv::getStackInSlot).filter(stack->stack.is(seeds)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
            int carried=java.util.stream.IntStream.range(0,bag.getSlots()).mapToObj(bag::getStackInSlot).filter(stack->stack.is(seeds)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
            test.assertTrue(hallSeeds==128 && carried==64 && java.util.stream.IntStream.range(0,inv.getSlots()).filter(slot->inv.getStackInSlot(slot).isEmpty()).count()==1,
                "Overflow recovery must conserve all192 seeds, retain128 for planting and free one real slot: "+recovery);
        }catch(java.lang.reflect.InvocationTargetException e){throw new IllegalStateException("Founding hay scenario: "+e.getCause(),e.getCause());}
        finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
        test.succeed();
    }
    @GameTest(template="colony",batch="founding_university_bill")
    public static void universityBillKeepsBothBooksVisible(GameTestHelper test) throws ReflectiveOperationException {
        var procurement=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
        var trialType=Class.forName(procurement.getName()+"$Trial");
        var searchType=Class.forName(procurement.getName()+"$Search");
        var trial=trialType.getDeclaredConstructor(net.neoforged.neoforge.items.IItemHandlerModifiable.class,java.util.Map.class);
        var search=searchType.getDeclaredConstructor(ServerLevel.class);
        var review=procurement.getDeclaredMethod("foundingKitShortages",ServerLevel.class,trialType,net.minecraft.world.item.ItemStack.class,searchType);
        trial.setAccessible(true); search.setAccessible(true); review.setAccessible(true);
        var stock=new net.neoforged.neoforge.items.ItemStackHandler(8);
        var books=net.minecraft.world.item.Items.BOOK;
        var university=new net.minecraft.world.item.ItemStack(ModBlocks.blockHutUniversity);
        for(int paid=0;paid<=2;paid++){
            stock.setStackInSlot(0,new net.minecraft.world.item.ItemStack(books,paid));
            var bill=(java.util.List<?>)review.invoke(null,test.getLevel(),trial.newInstance(stock,null),university,search.newInstance(test.getLevel()));
            int needed=bill.stream().map(net.minecraft.world.item.ItemStack.class::cast).filter(item->item.is(books))
                .mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
            test.assertTrue(needed==2-paid,"Real University recipe owes "+(2-paid)+" books, diagnostic reported "+bill);
        }
        test.succeed();
    }
    @GameTest(template="colony",batch="founding_recover_grain")
    public static void starvingForesterReturnsSurplusWheatToTownHall(GameTestHelper test) throws ReflectiveOperationException{
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(5,4,5));
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.randomUUID(),"GrainRecovery"));
        var manager=IColonyManager.getInstance();
        var colony=manager.createColony(level,at,owner,"Recover wheat","Caledonia");
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
            var edit=Class.forName("com.backwards.colonyautopilot.FoundingAccess").getDeclaredMethod("editableBank",IColony.class,ServerLevel.class,BlockPos.class);
            edit.setAccessible(true);
            var limits=net.minecraft.world.level.levelgen.structure.BoundingBox.fromCorners(hall.getCorners().getA(),hall.getCorners().getB());
            var edge=new BlockPos(limits.maxX(),at.getY(),at.getZ());
            test.assertTrue(!(boolean)edit.invoke(null,colony,level,edge),"The last block inside the Hall blueprint must stay protected");
            var apron=edge.east();
            test.assertTrue(hall.isInBuilding(apron) && (boolean)edit.invoke(null,colony,level,apron),"Native padded apron outside "+limits+" must allow an authorized earth step at "+apron+"; padded="+hall.isInBuilding(apron)+" claimed="+(manager.getColonyByPosFromWorld(level,apron)==colony)+" interact="+level.mayInteract(owner,apron));
            var hut=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutLumberjack,at.east(9),"fundamentals/lumberjack",1);
            var worker=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(worker,level,java.util.List.of(at.south(),at.north(),at.east()),true);
            test.assertTrue(hut.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class).assignCitizen(worker),"Forester must be employed");
            worker.setSaturation(0);
            var actor=worker.getEntity().orElseThrow();
            var wheat=net.minecraft.world.item.Items.WHEAT;
            var shelf=((TileEntityRack)level.getBlockEntity(hut.getID())).getInventory();
            shelf.setStackInSlot(0,new net.minecraft.world.item.ItemStack(wheat,13));
            var recover=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("recoverFoodGrain",IColony.class,ServerLevel.class,IBuilding.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class);
            recover.setAccessible(true);
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.south()));
            test.assertTrue(recover.invoke(null,colony,level,hall,actor)==null && shelf.getStackInSlot(0).getCount()==13,"Distant stock must stay on its rack");
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(hut.getID().south()));
            recover.invoke(null,colony,level,hall,actor);
            test.assertTrue(shelf.getStackInSlot(0).getCount()==1,"Only the twelve funded wheat should leave the Forester rack");
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.south()));
            recover.invoke(null,colony,level,hall,actor);
            var food=((TileEntityRack)level.getBlockEntity(at)).getInventory();
            int delivered=java.util.stream.IntStream.range(0,food.getSlots()).mapToObj(food::getStackInSlot).filter(s->s.is(wheat)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
            test.assertTrue(delivered==12,"The Forester must deliver the paid wheat on arrival");
            test.succeed();
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
    }

    @GameTest(template="colony",batch="founding_framed_material")
    public static void identifyNativeWorkshopForFramedResidenceMaterial(GameTestHelper test) throws ReflectiveOperationException{
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(5,4,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("5f5a25ed-13aa-4a8b-baf5-5c5ce739477c"),"FrameWorker"));
        var colony=manager.createColony(level,at,owner,"Residence material audit","Caledonia");
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at.west(3),"fundamentals/townhall",1);
            var early=Class.forName("com.backwards.colonyautopilot.ConstructionPreflight").getDeclaredMethod("foundingResidence",IColony.class,net.minecraft.world.level.block.Block.class,int.class);
            early.setAccessible(true);
            test.assertTrue((boolean)early.invoke(null,colony,ModBlocks.blockHutHome,1),"Finishing the Town Hall must not skip the first Residence material check");
            var hold=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("foundingMaterialHold",IColony.class,ServerLevel.class,net.minecraft.world.item.ItemStack.class,int.class);
            hold.setAccessible(true);
            var material=FramedMaterialProbe.residenceMaterial();
            test.assertTrue(hold.invoke(null,colony,level,material,4)!=null,"Unfunded mixed-material Residence needs a real supplier");
            var crew=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.south(5),"fundamentals/builder",1);
            var builder=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(builder,level,java.util.List.of(at.south(),at.north(),at.east()),true);
            test.assertTrue(crew.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class).assignCitizen(builder),"The only adult must already have a job");
            var observe=Class.forName("com.backwards.colonyautopilot.AdaptiveDevelopment").getDeclaredMethod("observe",IColony.class,ServerLevel.class,Class.forName("com.backwards.colonyautopilot.ColonyEconomy"));
            observe.setAccessible(true);
            var goals=(java.util.List<?>)observe.invoke(null,colony,level,null);
            test.assertTrue(goals.stream().anyMatch(goal->goal.toString().contains("id=construction_artisan")),"Full employment must still expose the Residence supplier dependency: "+goals);
            test.assertTrue(goals.stream().anyMatch(goal->goal.toString().contains("id=founding_tavern")),"The colony needs a feasible housing alternative while the first Residence waits");
            var shelf=hall.getID().north();
            level.setBlockAndUpdate(shelf,ModBlocks.blockRack.defaultBlockState());
            hall.registerBlockPosition(level.getBlockState(shelf),shelf,level);
            var inventory=((TileEntityRack)level.getBlockEntity(shelf)).getInventory();
            inventory.insertItem(0,new net.minecraft.world.item.ItemStack(material.getItem(),4),false);
            test.assertTrue(hold.invoke(null,colony,level,material,4)!=null,"Untextured frames must not pay a component-specific Residence bill");
            inventory.extractItem(0,4,false);
            inventory.insertItem(0,material.copyWithCount(4),false);
            test.assertTrue(hold.invoke(null,colony,level,material,4)==null,"The exact four frames on an attached rack must cover the bill");
            test.assertTrue(((java.util.List<?>)observe.invoke(null,colony,level,null)).stream().noneMatch(goal->goal.toString().contains("id=construction_artisan")),"The funded bill must immediately withdraw its workshop goal");
            inventory.extractItem(0,4,false);
            var huts=new java.util.ArrayList<IBuilding>();
            int offset=0;
            var designs=java.util.Map.of(ModBlocks.blockHutBuilder,"fundamentals/builder",ModBlocks.blockHutSawmill,"craftsmanship/carpentry/sawmill",
                ModBlocks.blockHutStonemason,"craftsmanship/masonry/stonemason",ModBlocks.blockHutMechanic,"craftsmanship/metallurgy/mechanic",
                ModBlocks.blockHutStoneSmeltery,"craftsmanship/masonry/stonesmeltery",ModBlocks.blockHutGlassblower,"craftsmanship/luxury/glassblower",
                ModBlocks.blockHutFletcher,"craftsmanship/carpentry/fletcher");
            for(var design:designs.entrySet()){
                huts.add(NativeStrategicGovernorGameTests.hut(test,colony,design.getKey(),at.east(offset),design.getValue(),1));offset+=2;
            }
            var accepted=FramedMaterialProbe.accepting(level,huts);
            test.assertTrue(accepted.stream().anyMatch(name->name.contains("sawmill")) && accepted.stream().anyMatch(name->name.contains("stonemason")),
                "The level-one Carpenter and Stonemason both accept this exact native cutter recipe: "+accepted);
            test.assertTrue(hold.invoke(null,colony,level,material,4)==null,"Available specialist workshops allow the planner to consider the project");
            test.succeed();
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
    }

    @GameTest(template="colony",batch="founding_specialist_supplies",timeoutTicks=500)
    public static void hungryForesterUsesPaidBreadAndReceivesRequestedAxe(GameTestHelper test) throws Exception {
        verifyForesterSupplies(test,false);
    }
    @GameTest(template="colony",batch="founding_specialist_self_feed",timeoutTicks=500)
    public static void hungryForesterHarvestsWhenNoCookIsAvailable(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(5,3,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("1148a1ee-ff44-4bad-9e42-73f8ea516763"),"SelfFeedTest"));
        var colony=manager.createColony(level,at,owner,"Founding specialist food","Caledonia");
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
            var forester=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutLumberjack,at.east(5),"fundamentals/lumberjack",1);
            NativeStrategicGovernorGameTests.staff(test,colony,forester,forester.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.east());
            var worker=forester.getAllAssignedCitizen().iterator().next();
            var actor=worker.getEntity().orElseThrow();
            var job=worker.getJob();
            worker.setSaturation(3);
            var rack=(TileEntityRack)level.getBlockEntity(at);
            level.setBlockAndUpdate(at.south(),Blocks.CRAFTING_TABLE.defaultBlockState());
            rack.getPersistentData().putLong("colonyautopilot:founding_table",at.south().asLong());
            var builder=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.north(5),"fundamentals/builder",1);
            NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.north());
            var cook=builder.getAllAssignedCitizen().iterator().next();
            cook.setSaturation(20);
            for(int slot=0;slot<cook.getInventory().getSlots();slot++){
                cook.getInventory().setStackInSlot(slot,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIRT,64));
            }
            cook.setPaused(true);
            var crop=BlockPos.betweenClosedStream(at.offset(-24,0,-24),at.offset(24,0,24))
                .filter(p->manager.getColonyByPosFromWorld(level,p)==colony && level.isEmptyBlock(p) && level.isEmptyBlock(p.east()))
                .filter(p->colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(b->b.isInBuilding(p) || b.isInBuilding(p.below())))
                .findFirst().orElseThrow().immutable();
            level.setBlockAndUpdate(crop.below(),Blocks.FARMLAND.defaultBlockState());
            level.setBlockAndUpdate(crop,Blocks.WHEAT.defaultBlockState().setValue(net.minecraft.world.level.block.CropBlock.AGE,7));
            rack.getPersistentData().putLongArray("colonyautopilot:founding_wheat_plots",new long[]{crop.below().asLong()});
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(crop.east()));
            var review=Class.forName("com.backwards.colonyautopilot.FoundingFood").getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class);
            review.setAccessible(true);
            worker.setPaused(true);
            review.invoke(null,colony,level,hall);
            test.assertTrue(level.getBlockState(crop).getValue(net.minecraft.world.level.block.CropBlock.AGE)==7,"Paused workers must not forage");
            cook.setPaused(false);
            worker.setPaused(false);
            var result=review.invoke(null,colony,level,hall);
            test.assertTrue(!level.getBlockState(crop).equals(Blocks.WHEAT.defaultBlockState().setValue(net.minecraft.world.level.block.CropBlock.AGE,7)),"Hungry specialist must harvest real ripe wheat without a free cook: "+result);
            test.assertTrue(worker.getJob()==job && worker.getWorkBuilding()==forester,"Food recovery must preserve the native job assignment");
            // A cook with free inventory is still unavailable while walking for paid supplies.
            for(int slot=0;slot<cook.getInventory().getSlots();slot++){cook.getInventory().setStackInSlot(slot,net.minecraft.world.item.ItemStack.EMPTY);}
            var food=Class.forName("com.backwards.colonyautopilot.FoundingFood");
            var pickup=food.getDeclaredMethod("approachSupplyRack",ServerLevel.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,BlockPos.class);
            var busy=food.getDeclaredMethod("hasSupplyErrand",com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,long.class);
            pickup.setAccessible(true);busy.setAccessible(true);
            var cookActor=cook.getEntity().orElseThrow();
            pickup.invoke(null,level,cookActor,at.south(20));
            test.assertTrue((boolean)busy.invoke(null,cookActor,level.getGameTime()),"Cook must begin the physical supply trip");
            level.setBlockAndUpdate(crop,Blocks.WHEAT.defaultBlockState().setValue(net.minecraft.world.level.block.CropBlock.AGE,7));
            for(int slot=0;slot<worker.getInventory().getSlots();slot++){worker.getInventory().setStackInSlot(slot,net.minecraft.world.item.ItemStack.EMPTY);}
            worker.setSaturation(3);
            review.invoke(null,colony,level,hall);
            test.assertTrue((boolean)busy.invoke(null,cookActor,level.getGameTime()),"Delegated cooking must not overwrite a paid supply trip");
            test.assertTrue(level.getBlockState(crop).getValue(net.minecraft.world.level.block.CropBlock.AGE)<7,"The hungry specialist must self-provision while the cook finishes supplies");
            test.succeed();
        } finally {manager.deleteColonyByWorld(colony.getID(),false,level);}
    }
    @GameTest(template="colony",batch="founding_smith_bootstrap",timeoutTicks=500)
    public static void staffedSmithWithoutWarehouseDoesNotStrandTheForestersAxe(GameTestHelper test) throws Exception {
        verifyForesterSupplies(test,true);
    }
    private static void verifyForesterSupplies(GameTestHelper test,boolean smithPresent) throws Exception {
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(5,3,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("09c51987-71ef-4cdd-a612-bbafdf0befb0"),"ForesterSupply"));
        var colony=manager.createColony(level,at,owner,"Specialist supplies","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
        var forester=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutLumberjack,at.east(3),"fundamentals/lumberjack",1);
        NativeStrategicGovernorGameTests.staff(test,colony,forester,forester.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.east());
        var worker=forester.getAllAssignedCitizen().iterator().next();
        worker.getEntity().orElseThrow().setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.east()));
        worker.setSaturation(3);
        var source=(TileEntityRack)level.getBlockEntity(at);
        var inventory=source.getInventory();
        var bread=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD);
        var axe=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WOODEN_AXE);
        inventory.insertItem(0,bread.copy(),false);
        var feed=Class.forName("com.backwards.colonyautopilot.FoundingFood").getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class);
        feed.setAccessible(true);
        feed.invoke(null,colony,level,hall);
        feed.invoke(null,colony,level,hall);
        test.assertTrue(worker.getSaturation()>3 && inventory.getStackInSlot(0).isEmpty(),"The working Forester did not collect and eat its funded loaf");
        var helper=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(helper,level,java.util.List.of(at.east(2)),true);
        var adult=helper.getEntity().orElseThrow();
        adult.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.east(2)));
        helper.setSaturation(20);
        if(smithPresent){
            var smith=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBlacksmith,at.north(6),"craftsmanship/blacksmith",1);
            NativeStrategicGovernorGameTests.staff(test,colony,smith,smith.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.north(5));
            level.setBlockAndUpdate(at.south(),Blocks.CRAFTING_TABLE.defaultBlockState());
            inventory.insertItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_PLANKS,8),false);
            inventory.insertItem(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK,4),false);
        }else{inventory.insertItem(0,axe.copy(),false);}
        var request=new com.minecolonies.api.colony.requestsystem.requestable.Tool(com.minecolonies.api.equipment.ModEquipmentTypes.axe.get(),0,forester.getMaxEquipmentLevel());
        var token=forester.createRequest(worker,request,false);
        var procurement=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
        var send=procurement.getDeclaredMethod("foundingSpecialistTool",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,java.util.List.class);
        var arrive=procurement.getDeclaredMethod("resumeParcel",IColony.class,ServerLevel.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,IBuilding.class);
        send.setAccessible(true);arrive.setAccessible(true);
        test.runAfterDelay(12,()->{
            try {
                if(smithPresent){
                    adult.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.east()));
                    for(int attempt=0;attempt<12 && !adult.getPersistentData().contains("colonyautopilot:first_builder_parcel");attempt++){
                        send.invoke(null,colony,level,hall,source,java.util.List.of(adult));
                    }
                }
                var sent=send.invoke(null,colony,level,hall,source,java.util.List.of(adult));
                test.assertTrue(adult.getPersistentData().contains("colonyautopilot:first_builder_parcel")
                    && (smithPresent?inventory.getStackInSlot(0).getCount()<8:inventory.getStackInSlot(0).isEmpty()),
                    "Requested axe was not paid and collected: "+sent+" native state "+colony.getRequestManager().getRequestForToken(token).getState());
                adult.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.east(2)));
                var destination=((TileEntityRack)level.getBlockEntity(forester.getID())).getInventory();
                for(int i=0;i<destination.getSlots();i++){
                    destination.insertItem(i,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIRT,64),false);
                }
                worker.getEntity().orElseThrow().setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.east()));
                var delivered=arrive.invoke(null,colony,level,adult,hall);
                var recipient=worker.getInventory();
                test.assertTrue(java.util.stream.IntStream.range(0,recipient.getSlots()).mapToObj(recipient::getStackInSlot)
                    .filter(stack->stack.is(axe.getItem())).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum()==1
                    && !adult.getPersistentData().contains("colonyautopilot:first_builder_parcel"),"Full hut must allow one paid handoff to the requesting worker: "+delivered);
                for(int i=0;i<destination.getSlots();i++){destination.extractItem(i,64,false);}
                var logs=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SPRUCE_LOG,4);
                net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(destination,logs.copy(),false);
                var pickup=procurement.getDeclaredMethod("collectSpecialistOutput",IColony.class,ServerLevel.class,
                    com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,java.util.List.class,java.util.Set.class,boolean.class,boolean.class,boolean.class);
                pickup.setAccessible(true);
                var need=java.util.List.of(logs.copyWithCount(2));
                var taken=pickup.invoke(null,colony,level,adult,need,java.util.Set.of(),false,false,false);
                test.assertTrue(taken!=null && pickup.invoke(null,colony,level,adult,need,java.util.Set.of(),false,false,false)==null,
                    "A helper may only collect one cargo at a time: "+taken);
                int remaining=java.util.stream.IntStream.range(0,destination.getSlots()).mapToObj(destination::getStackInSlot)
                    .filter(s->s.is(logs.getItem())).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
                test.assertTrue(remaining==2,"The helper must leave the two unrequested logs in the Forester's inventory");
                var deposit=Class.forName("com.backwards.colonyautopilot.FoundingTimber").getDeclaredMethod("review",
                    IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class);
                deposit.setAccessible(true);
                adult.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.north()));
                deposit.invoke(null,colony,level,hall,source,adult);
                var mine=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutMiner,at.west(4),"fundamentals/mine",1);
                var stone=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE);
                var mineStock=((TileEntityRack)level.getBlockEntity(mine.getID())).getInventory();
                int floor=mine.getRequiredItemsAndAmount().entrySet().stream().filter(e->e.getKey().test(stone)).mapToInt(e->e.getValue().getA()).max().orElseThrow();
                for(int i=0;i<floor;i++){
                    test.assertTrue(net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(mineStock,stone.copy(),false).isEmpty(),"Insufficient fixture space for the native mining reserve");
                }
                adult.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(mine.getID().east()));
                test.assertTrue(pickup.invoke(null,colony,level,adult,java.util.List.of(stone.copyWithCount(3)),java.util.Set.of(),true,false,false)==null,
                    "A pickup must preserve the native Mine reserve");
                var shelf=mine.getID().north();
                level.setBlockAndUpdate(shelf,ModBlocks.blockRack.defaultBlockState());
                mine.registerBlockPosition(level.getBlockState(shelf),shelf,level);
                var shelfStock=((TileEntityRack)level.getBlockEntity(shelf)).getInventory();
                adult.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(shelf.east()));
                net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(shelfStock,stone.copyWithCount(6),false);
                pickup.invoke(null,colony,level,adult,java.util.List.of(stone.copyWithCount(3)),java.util.Set.of(),true,false,false);
                int left=java.util.stream.IntStream.range(0,mineStock.getSlots()).mapToObj(mineStock::getStackInSlot)
                    .filter(s->s.is(stone.getItem())).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
                test.assertTrue(left==floor && shelfStock.getStackInSlot(0).getCount()==3,"Only three requested stones should leave the registered shelf; the reserved "+floor+" must stay in the anchor");
                test.succeed();
            } catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
            finally {manager.deleteColonyByWorld(colony.getID(),false,level);}
        });
    }

    @GameTest(template="colony",batch="warehouse_table_recovery")
    public static void warehouseProcurementRestoresTableWithAnIdleBuilder(GameTestHelper test) throws Exception{
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(5,4,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("9f807332-9cea-48ca-9c4e-b548b0c9d966"),"TableRecovery"));
        var colony=manager.createColony(level,center,owner,"Lost founding table","Caledonia");
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,center);
            NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
            var rack=(TileEntityRack)level.getBlockEntity(center);
            var memory=rack.getPersistentData();
            memory.putLong("colonyautopilot:table_replacement_after",level.getGameTime()+900000);
            memory.putLong("colonyautopilot:founding_table",center.north().asLong());
            rack.getInventory().insertItem(0,new net.minecraft.world.item.ItemStack(Blocks.CRAFTING_TABLE,2),false);
            var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,java.util.List.of(center.east(),center.south(),center.west()),true);
            var actor=citizen.getEntity().orElseThrow();
            actor.setPos(center.getX()+1.5,center.getY(),center.getZ()+0.5);
            citizen.setSaturation(20);
            var hut=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,center.south(20),"fundamentals/builder",1);
            test.assertTrue(hut.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class).assignCitizen(citizen),"Native Builder assignment failed");
            var restore=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("procure",IColony.class,ServerLevel.class,net.minecraft.world.item.ItemStack.class,com.backwards.colonyautopilot.api.AddonApi.Region.class);
            restore.setAccessible(true);
            var first=restore.invoke(null,colony,level,new net.minecraft.world.item.ItemStack(ModBlocks.blockHutWareHouse),null);
            var placed=BlockPos.of(memory.getLong("colonyautopilot:founding_table"));
            test.assertTrue(level.getBlockState(placed).is(Blocks.CRAFTING_TABLE) && rack.getInventory().getStackInSlot(0).getCount()==1,
                "Warehouse procurement must recover one real table after the Builder exists: "+first);
            test.assertTrue(citizen.getWorkBuilding()==hut && citizen.getJob()!=null,"Recovery must retain the Builder job");
            test.succeed();
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
    }

    @GameTest(template="colony",batch="founding_table_recovery")
    public static void lostWorktableIsReplacedFromPhysicalStockOnce(GameTestHelper test) throws Exception{
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(5,4,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("b86bf258-b52e-4586-8aea-1714efb8f251"),"TableRecovery"));
        var colony=manager.createColony(level,center,owner,"Lost founding table","Caledonia");
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,center);
            NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
            var rack=(TileEntityRack)level.getBlockEntity(center);
            var memory=rack.getPersistentData();
            memory.putLong("colonyautopilot:table_replacement_after",level.getGameTime()+900000);
            memory.putLong("colonyautopilot:founding_table",center.north().asLong());
            rack.getInventory().insertItem(0,new net.minecraft.world.item.ItemStack(Blocks.CRAFTING_TABLE,2),false);
            var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,java.util.List.of(center.east(),center.south(),center.west()),true);
            var actor=citizen.getEntity().orElseThrow();
            actor.setPos(center.getX()+1.5,center.getY(),center.getZ()+0.5);
            citizen.setSaturation(20);
            var restore=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("establishFirstTable",IColony.class,ServerLevel.class);
            restore.setAccessible(true);
            var first=restore.invoke(null,colony,level);
            var placed=BlockPos.of(memory.getLong("colonyautopilot:founding_table"));
            restore.invoke(null,colony,level);
            test.assertTrue(level.getBlockState(placed).is(Blocks.CRAFTING_TABLE) && rack.getInventory().getStackInSlot(0).getCount()==1,
                "Expected one paid replacement for a cleared worktable, got "+first);
            level.removeBlock(placed,false);
            restore.invoke(null,colony,level);
            test.assertTrue(rack.getInventory().getStackInSlot(0).getCount()==1,"Repeated site clearance drained the remaining table");
            test.succeed();
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
    }
    @GameTest(template="colony",batch="founding_mine_supplies")
    public static void nativeMineRequestsOnlyItsMissingLadders(GameTestHelper test) throws Exception{
        verifyMineSupply(test,false);
    }
    @GameTest(template="colony",batch="founding_mine_self_supply")
    public static void employedMinerCollectsOwnLaddersWithoutFreeCourier(GameTestHelper test) throws Exception{
        verifyMineSupply(test,true);
    }
    @GameTest(template="colony",batch="founding_mine_stairs")
    public static void employedMinerCollectsShaftStairsWithoutCourier(GameTestHelper test) throws Exception {
        verifyMineSupply(test,true,net.minecraft.world.item.Items.COBBLESTONE_STAIRS);
    }
    @GameTest(template="colony",batch="founding_miner_paid_stairs")
    public static void employedMinerCraftsShaftStairsFromOwnStone(GameTestHelper test) throws Exception {
        verifyMineSupply(test,true,net.minecraft.world.item.Items.COBBLESTONE_STAIRS,true);
    }
    @GameTest(template="colony",batch="founding_miner_building_receipt")
    public static void minerSelfSupplyCompletesBuildingOwnedShaftRequest(GameTestHelper test) throws Exception {
        verifyMineSupply(test,true,net.minecraft.world.item.Items.COBBLESTONE_STAIRS,false,true);
    }
    @GameTest(template="colony",batch="founding_miner_artisan")
    public static void nativeMineFramesExposeTheExistingArtisanDependency(GameTestHelper test) throws Exception {
        verifyMineSupply(test,false,net.minecraft.world.item.Items.STICK,false,true,true);
    }
    @GameTest(template="colony",batch="founding_construction_yield")
    public static void managedHousingYieldsAndRestoresItsNativeOrderAfterSavedStateReload(GameTestHelper test) throws Exception {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(5,4,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("d082c46f-0e7a-4a14-9a1f-aa8490f3486a"),"YieldFixture"));
        var colony=manager.createColony(level,at,owner,"Yield fixture","Caledonia");
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
            NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
            var home=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.south(6),"fundamentals/residence",0);
            var crew=(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.east(6),"fundamentals/builder",1);
            NativeStrategicGovernorGameTests.staff(test,colony,crew,crew.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.east(5));
            var order=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,home);
            colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(crew.getID());crew.setWorkOrder(order);
            crew.addNeededResource(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT),2);
            var rack=(TileEntityRack)level.getBlockEntity(crew.getID());
            rack.getInventory().insertItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_PLANKS,17),false);
            var placed=home.getID().above();level.setBlockAndUpdate(placed,Blocks.OAK_PLANKS.defaultBlockState());
            var type=Class.forName("com.backwards.colonyautopilot.FoundingConstructionYield");
            var observe=type.getDeclaredMethod("observe",IColony.class,ServerLevel.class,IBuilding.class,crew.getClass(),order.getClass());observe.setAccessible(true);
            var resume=type.getDeclaredMethod("resume",IColony.class,ServerLevel.class,IBuilding.class);resume.setAccessible(true);
            var tile=level.getBlockEntity(home.getID());String key="colonyautopilot:founding_construction_yield";
            observe.invoke(null,colony,level,home,crew,order);
            test.assertTrue(!tile.getPersistentData().contains(key),"A manual order must never be postponed");
            NativeFoundingSuppliesGameTests.recordManagedPlacement(colony,home.getID(),net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutHome));
            observe.invoke(null,colony,level,home,crew,order);
            test.assertTrue(colony.getWorkManager().getWorkOrder(order.getID())!=null,"Transient shortage must keep its order");
            tile.getPersistentData().getCompound(key).putLong("since",level.getGameTime()-1200);
            observe.invoke(null,colony,level,home,crew,order);
            test.assertTrue(tile.getPersistentData().getCompound(key).contains("order") && colony.getWorkManager().getWorkOrder(order.getID())==null,
                "Persistent managed shortage must save and release precisely its native order");
            var saved=tile.saveWithFullMetadata(level.registryAccess());
            tile.getPersistentData().remove(key);tile.loadWithComponents(saved,level.registryAccess());
            resume.invoke(null,colony,level,home);
            test.assertTrue(colony.getWorkManager().getWorkOrder(order.getID())==null,"Reload must not resume an unfunded bill");
            rack.getInventory().insertItem(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT,2),false);
            resume.invoke(null,colony,level,home);resume.invoke(null,colony,level,home);
            var restored=colony.getWorkManager().getWorkOrder(order.getID());
            test.assertTrue(restored!=null && restored.getLocation().equals(home.getID()) && restored.getStructurePath().equals(order.getStructurePath())
                && colony.getWorkManager().getWorkOrdersOfType(order.getClass()).size()==1,"Resume must preserve identity/blueprint without duplicate orders");
            test.assertTrue(level.getBlockState(placed).is(Blocks.OAK_PLANKS) && rack.getInventory().getStackInSlot(0).getCount()==17
                && rack.getInventory().getStackInSlot(1).getCount()==2,"Yield/resume must not remove blocks, refund or consume paid stock");
            test.succeed();
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
    }
    private static void verifyMineSupply(GameTestHelper test,boolean selfSupply) throws Exception{
        verifyMineSupply(test,selfSupply,net.minecraft.world.item.Items.LADDER);
    }
    private static void verifyMineSupply(GameTestHelper test,boolean selfSupply,net.minecraft.world.item.Item material) throws Exception{
        verifyMineSupply(test,selfSupply,material,false);
    }
    private static void verifyMineSupply(GameTestHelper test,boolean selfSupply,net.minecraft.world.item.Item material,boolean ownCraft) throws Exception{
        verifyMineSupply(test,selfSupply,material,ownCraft,false);
    }
    private static void verifyMineSupply(GameTestHelper test,boolean selfSupply,net.minecraft.world.item.Item material,boolean ownCraft,boolean buildingRequest) throws Exception{
        verifyMineSupply(test,selfSupply,material,ownCraft,buildingRequest,false);
    }
    private static void verifyMineSupply(GameTestHelper test,boolean selfSupply,net.minecraft.world.item.Item material,boolean ownCraft,boolean buildingRequest,boolean artisan) throws Exception{
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(5,4,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("45957faa-f160-49ee-abce-e7d21d2cdb06"),"MineSupplies"));
        owner.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at));level.addNewPlayer(owner);
        var colony=manager.createColony(level,at,owner,"Mine supplies","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
        var mine=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutMiner,at.east(6),"fundamentals/mine",1);
        NativeStrategicGovernorGameTests.staff(test,colony,mine,mine.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.east(5));
        var miner=mine.getAllAssignedCitizen().iterator().next();
        var citizen=selfSupply?miner:colony.getCitizenManager().createAndRegisterCivilianData();
        if(!selfSupply){colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,java.util.List.of(at.east(),at.north(),at),true);}
        var actor=citizen.getEntity().orElseThrow();
        citizen.setSaturation(20);
        actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.east()));
        var source=(TileEntityRack)level.getBlockEntity(at);
        var target=(TileEntityRack)level.getBlockEntity(mine.getID());
        var ladder=artisan?FramedMaterialProbe.residenceMaterial():new net.minecraft.world.item.ItemStack(material);
        var wanted=new com.minecolonies.api.colony.requestsystem.requestable.Stack(ladder,10,1);
        var token=buildingRequest?mine.createRequest(wanted,false):mine.createRequest(miner,wanted,false);
        var type=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
        var supply=type.getDeclaredMethod("foundingMineLadders",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,com.minecolonies.core.colony.buildings.AbstractBuilding.class,com.minecolonies.api.colony.ICitizenData.class);
        var review=type.getDeclaredMethod("foundingSpecialistTool",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,java.util.List.class);
        review.setAccessible(true);
        var arrive=type.getDeclaredMethod("resumeParcel",IColony.class,ServerLevel.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,IBuilding.class);
        supply.setAccessible(true);arrive.setAccessible(true);
        test.runAfterDelay(12,()->{
            try{
                if(artisan){
                    citizen.setSaturation(0);
                    miner.setSaturation(0);
                    var demand=type.getDeclaredMethod("materialWorkshopDemand",IColony.class,long.class);
                    demand.setAccessible(true);
                    test.assertTrue(demand.invoke(null,colony,level.getGameTime())!=null,
                        "The planner must discover the Mine's component-specific frames even with no eligible supply worker");
                    test.assertTrue(source.getInventory().getStackInSlot(0).isEmpty(),"No framed blocks may be generated");
                    var builder=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.west(6),"fundamentals/builder",1);
                    NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.west(5));
                    var home=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.south(6),"fundamentals/house",0);
                    var adaptive=Class.forName("com.backwards.colonyautopilot.AdaptiveDevelopment");
                    var observe=adaptive.getDeclaredMethod("observe",IColony.class,ServerLevel.class,Class.forName("com.backwards.colonyautopilot.ColonyEconomy"));
                    observe.setAccessible(true);
                    var goals=observe.invoke(null,colony,level,null).toString();
                    test.assertTrue(goals.contains("construction_artisan") && goals.contains("founding_tavern"),
                        "An unfinished Residence must not hide specialist and alternative housing dependencies: "+goals);
                    home.setBuildingLevel(1);
                    test.assertTrue(!observe.invoke(null,colony,level,null).toString().contains("founding_tavern"),
                        "A finished Residence must retire the founding alternative");
                    // Reproduce the saved Residence -> blocked Tavern -> University chain.
                    home.setBuildingLevel(0);citizen.setSaturation(20);miner.setSaturation(20);
                    for(var setting:java.util.Map.of("strategy.mode","auto","growth.enabled","true","growth.needsDriven","true",
                        "planning.hutProcurement","true","planning.realisticProgression","true").entrySet()){
                        test.assertTrue(com.backwards.colonyautopilot.ColonySettings.set(colony,com.backwards.colonyautopilot.ColonySettings.key(setting.getKey()),setting.getValue(),"GameTest",false)==null,"Configure "+setting.getKey());
                    }
                    var crew=(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)builder;
                    var yieldType=Class.forName("com.backwards.colonyautopilot.FoundingConstructionYield");
                    var hold=yieldType.getDeclaredMethod("observe",IColony.class,ServerLevel.class,IBuilding.class,crew.getClass(),com.minecolonies.core.colony.workorders.WorkOrderBuilding.class);hold.setAccessible(true);
                    String holdKey="colonyautopilot:founding_construction_yield";
                    NativeFoundingSuppliesGameTests.recordManagedPlacement(colony,home.getID(),net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutHome));
                    var homeOrder=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,home);
                    colony.getWorkManager().addWorkOrder(homeOrder,true);homeOrder.setClaimedBy(crew.getID());crew.setWorkOrder(homeOrder);
                    crew.addNeededResource(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT),7);
                    hold.invoke(null,colony,level,home,crew,homeOrder);
                    level.getBlockEntity(home.getID()).getPersistentData().getCompound(holdKey).putLong("since",level.getGameTime()-1200);
                    hold.invoke(null,colony,level,home,crew,homeOrder);
                    test.assertTrue(level.getBlockEntity(home.getID()).getPersistentData().getCompound(holdKey).contains("order"),"First Residence must be held");
                    var tavern=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTavern,at.north(4),"fundamentals/tavern",0);
                    NativeFoundingSuppliesGameTests.recordManagedPlacement(colony,tavern.getID(),net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutTavern));
                    var tavernOrder=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,tavern);
                    colony.getWorkManager().addWorkOrder(tavernOrder,true);tavernOrder.setClaimedBy(crew.getID());crew.setWorkOrder(tavernOrder);
                    crew.addNeededResource(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.CAULDRON),1);
                    var growthType=Class.forName("com.backwards.colonyautopilot.GrowthDirector");
                    var active=growthType.getDeclaredMethod("active");active.setAccessible(true);var growth=active.invoke(null);
                    var planningMethod=growthType.getDeclaredMethod("colonyPlanning");planningMethod.setAccessible(true);var planning=planningMethod.invoke(growth);
                    var yieldReview=yieldType.getDeclaredMethod("review",IColony.class,ServerLevel.class,planning.getClass(),growthType);yieldReview.setAccessible(true);
                    yieldReview.invoke(null,colony,level,planning,growth);
                    var heldTavern=level.getBlockEntity(tavern.getID()).getPersistentData().getCompound(holdKey);
                    test.assertTrue(heldTavern.contains("since"),"A saved Residence must not hide the Tavern's actionable research prerequisite: "+com.backwards.colonyautopilot.GrowthDirector.planningStatus(colony));
                    heldTavern.putLong("since",level.getGameTime()-1200);
                    yieldReview.invoke(null,colony,level,planning,growth);
                    test.assertTrue(heldTavern.contains("order") && colony.getWorkManager().getWorkOrder(tavernOrder.getID())==null,"Stalled Tavern must release the native Builder for its prerequisite");
                    test.assertTrue(level.getBlockEntity(home.getID()).getPersistentData().getCompound(holdKey).contains("order"),"Original Residence order must remain saved");
                    test.succeed();return;
                }
                if(ownCraft){
                    level.setBlockAndUpdate(at.south(),Blocks.CRAFTING_TABLE.defaultBlockState());
                    miner.getInventory().insertItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE,12),false);
                    var action=supply.invoke(null,colony,level,hall,source,actor,mine,miner);
                    int stone=java.util.stream.IntStream.range(0,miner.getInventory().getSlots()).mapToObj(miner.getInventory()::getStackInSlot)
                        .filter(s->s.is(net.minecraft.world.item.Items.COBBLESTONE)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
                    int stairs=java.util.stream.IntStream.range(0,miner.getInventory().getSlots()).mapToObj(miner.getInventory()::getStackInSlot)
                        .filter(s->s.is(material)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
                    test.assertTrue(stone==6 && stairs==4,"Real six-stone recipe must pay for four stairs: "+stone+"/"+stairs+" "+action);
                    test.assertTrue(miner.getWorkBuilding()==mine && miner.getJob()!=null,"Paid crafting preserves the Miner job");
                    test.assertTrue(source.getInventory().getStackInSlot(0).isEmpty(),"No supplies generated in the Hall");
                    test.succeed();return;
                }
                source.getInventory().insertItem(0,ladder.copyWithCount(12),false);
                target.getInventory().insertItem(0,ladder.copyWithCount(3),false);
                if(selfSupply){miner.setSaturation(8);}
                var action=selfSupply?review.invoke(null,colony,level,hall,source,java.util.List.of(actor))
                    :supply.invoke(null,colony,level,hall,source,actor,mine,miner);
                test.assertTrue(miner.getWorkBuilding()==mine && miner.getJob()!=null,"Supply collection must preserve the native Miner job");
                test.assertTrue(source.getInventory().getStackInSlot(0).getCount()==5,"Only seven missing ladders may leave the Hall: "+action+" "+colony.getRequestManager().getRequestForToken(token).getState());
                supply.invoke(null,colony,level,hall,source,actor,mine,miner);
                test.assertTrue(source.getInventory().getStackInSlot(0).getCount()==5,"An in-flight ladder parcel must be counted once");
                if(buildingRequest){
                    var request=colony.getRequestManager().getRequestForToken(token);
                    boolean removed=request==null && mine.getOpenRequestsByRequestableType().values().stream()
                        .noneMatch(tokens->tokens.contains(token));
                    test.assertTrue(removed || request!=null && java.util.EnumSet.of(com.minecolonies.api.colony.requestsystem.request.RequestState.RESOLVED,
                        com.minecolonies.api.colony.requestsystem.request.RequestState.OVERRULED,
                        com.minecolonies.api.colony.requestsystem.request.RequestState.COMPLETED,
                        com.minecolonies.api.colony.requestsystem.request.RequestState.RECEIVED,
                        com.minecolonies.api.colony.requestsystem.request.RequestState.FINALIZING).contains(request.getState()),
                        "The building-owned request must acknowledge the Miner's seven paid stairs plus three at the Mine: "+(request==null?"removed":request.getState()));
                }
                if(selfSupply){
                    int carried=java.util.stream.IntStream.range(0,miner.getInventory().getSlots()).mapToObj(miner.getInventory()::getStackInSlot)
                        .filter(s->s.is(material)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
                    test.assertTrue(carried==7 && target.getInventory().getStackInSlot(0).getCount()==3,
                        "Self-collected supplies must stay available to native Miner AI, without a return-to-Hall parcel");
                    test.succeed();return;
                }
                actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(mine.getID().east()));
                var delivered=arrive.invoke(null,colony,level,actor,hall);
                test.assertTrue(target.getInventory().getStackInSlot(0).getCount()==10,"The citizen must deliver the seven paid ladders: "+delivered);
                test.succeed();
            }catch(ReflectiveOperationException e){throw new IllegalStateException("Mine supply: "+e.getCause(),e);}
            finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
        });
    }

    @GameTest(template="colony",batch="founding_builder_surplus")
    public static void builderKeepsDirectStoneBillAndReleasesSurplusForWalls(GameTestHelper test) throws Exception{
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(5,4,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.randomUUID(),"BuilderStock"));
        owner.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at));
        level.addNewPlayer(owner);
        var colony=manager.createColony(level,at,owner,"Builder's own ingredients","Caledonia");
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
            NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at.north(3),"fundamentals/townhall",1);
            var builder=(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at,"fundamentals/builder",1);
            NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.west());
            var stock=(TileEntityRack)level.getBlockEntity(at);
            var stone=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE);
            var walls=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE_WALL,8);
            var bill=builder.getModule(com.minecolonies.core.colony.buildings.modules.BuildingModules.BUILDING_RESOURCES);
            bill.addNeededResource(stone,8);
            bill.addNeededResource(walls,8);
            var helper=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(helper,level,java.util.List.of(at.east(),at.west(),at.north(),at),true);
            var actor=helper.getEntity().orElseThrow();
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.east()));
            var pickup=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("collectFromRack",IColony.class,ServerLevel.class,
                com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,java.util.List.class,java.util.Set.class,boolean.class,boolean.class,boolean.class,IBuilding.class,TileEntityRack.class,java.util.List.class);
            pickup.setAccessible(true);
            var shared=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("collectSpecialistOutput",IColony.class,ServerLevel.class,
                com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,java.util.List.class,java.util.Set.class,boolean.class,boolean.class,boolean.class);
            shared.setAccessible(true);
            stock.getInventory().insertItem(0,stone.copyWithCount(20),false);
            String action;
            try{action=(String)shared.invoke(null,colony,level,actor,java.util.List.of(walls),java.util.Set.of(),true,false,false);}
            catch(java.lang.reflect.InvocationTargetException e){throw new IllegalStateException("Builder surplus: "+e.getCause(),e.getCause());}
            int remaining=stock.getInventory().getStackInSlot(0).getCount();
            test.assertTrue(remaining==8 && action!=null,"Eight directly required stones stay and twelve pay for two real wall crafts: "+remaining+" "+action);
            var hall=colony.getServerBuildingManager().getTownHall();
            var hallRack=(TileEntityRack)level.getBlockEntity(hall.getID());
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(hall.getID().west()));
            var unload=Class.forName("com.backwards.colonyautopilot.FoundingTimber").getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class);
            unload.setAccessible(true);
            unload.invoke(null,colony,level,hall,hallRack,actor);
            hallRack.getInventory().setStackInSlot(1,new net.minecraft.world.item.ItemStack(Blocks.DIORITE));
            stock.getInventory().setStackInSlot(1,new net.minecraft.world.item.ItemStack(Blocks.DIORITE,20));
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.east()));
            var polished=new net.minecraft.world.item.ItemStack(Blocks.POLISHED_DIORITE,8);
            bill.addNeededResource(polished,8);
            var moved=pickup.invoke(null,colony,level,actor,java.util.List.of(polished),java.util.Set.of(),false,false,true,builder,stock,new java.util.ArrayList<>());
            test.assertTrue(stock.getInventory().getStackInSlot(1).getCount()==13,
                "One diorite at the Hall leaves seven to collect for two native polishing batches: "+moved);
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(hall.getID().west()));
            unload.invoke(null,colony,level,hall,hallRack,actor);
            hallRack.getInventory().setStackInSlot(2,new net.minecraft.world.item.ItemStack(Blocks.SPRUCE_LOG));
            stock.getInventory().setStackInSlot(2,new net.minecraft.world.item.ItemStack(Blocks.SPRUCE_LOG,5));
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.east()));
            var stairs=new net.minecraft.world.item.ItemStack(Blocks.SPRUCE_STAIRS,8);
            moved=pickup.invoke(null,colony,level,actor,java.util.List.of(stairs),java.util.Set.of(Blocks.SPRUCE_PLANKS.asItem()),false,false,false,builder,stock,new java.util.ArrayList<>());
            test.assertTrue(stock.getInventory().getStackInSlot(2).getCount()==3,
                "Two stair batches require twelve planks; one log is stocked and two should be collected: "+moved);
            test.succeed();
        }catch(Exception failure){
            com.mojang.logging.LogUtils.getLogger().error("Native Builder surplus fixture failed",failure);
            throw failure;
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
    }

    @GameTest(template="colony",batch="founding_builder_baking",timeoutTicks=300)
    public static void idleBuilderBakesPaidSharedFoodBatch(GameTestHelper test) throws Exception{
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(5,4,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.randomUUID(),"SharedBaking"));
        var colony=manager.createColony(level,at,owner,"Paid shared bread","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
        var builder=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.east(10),"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.east());
        var person=builder.getAllAssignedCitizen().iterator().next();
        person.setSaturation(20);
        var actor=person.getEntity().orElseThrow();
        actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.east()));
        level.setBlockAndUpdate(at.south(),Blocks.CRAFTING_TABLE.defaultBlockState());
        var rack=(TileEntityRack)level.getBlockEntity(at);
        rack.getPersistentData().putLong("colonyautopilot:founding_table",at.south().asLong());
        rack.getInventory().insertItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHEAT,6),false);
        var bake=Class.forName("com.backwards.colonyautopilot.FoundingFood").getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class);
        bake.setAccessible(true);
        bake.invoke(null,colony,level,hall);
        test.runAfterDelay(80,()->{
            try{
                int bread=java.util.stream.IntStream.range(0,rack.getInventory().getSlots()).mapToObj(rack.getInventory()::getStackInSlot)
                    .filter(s->s.is(net.minecraft.world.item.Items.BREAD)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
                int wheat=java.util.stream.IntStream.range(0,rack.getInventory().getSlots()).mapToObj(rack.getInventory()::getStackInSlot)
                    .filter(s->s.is(net.minecraft.world.item.Items.WHEAT)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
                test.assertTrue(bread==2 && wheat==0,"Builder must finish the shared batch through its real goal: bread="+bread+", wheat="+wheat);
                test.assertTrue(person.getWorkBuilding()==builder,"Baking must retain the Builder job");
                var home=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.north(4),"fundamentals/residence",0);
                var order=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,home);
                colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());
                ((com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)builder).setWorkOrder(order);
                person.setSaturation(12);
                test.assertTrue(bake.invoke(null,colony,level,hall)==null,"A working Builder with adequate food must not be redirected to the Hall for routine top-ups");
                person.setSaturation(7);
                actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.east()));
                bake.invoke(null,colony,level,hall);bake.invoke(null,colony,level,hall);
                test.assertTrue(person.getSaturation()>7 && person.getWorkBuilding()==builder,"A genuinely hungry working Builder must still eat the paid shared loaf without losing its job");
                test.succeed();
            }catch(ReflectiveOperationException failure){throw new IllegalStateException("Builder meal regression",failure);
            }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
        });
    }

    @GameTest(templateNamespace="colonyautopilot_builder_recovery",template="colony",batch="founding_builder_trip_lifecycle")
    public static void builderTripsReleaseMovementWhenNativeWorkResumes(GameTestHelper test) throws Exception {
        var scene=builderTripScene(test);
        try {
            var food=Class.forName("com.backwards.colonyautopilot.FoundingFood");
            var pickup=food.getDeclaredMethod("approachSupplyRack",ServerLevel.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,BlockPos.class);
            var meal=food.getDeclaredMethod("walkForMeal",ServerLevel.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,BlockPos.class,BlockPos.class,boolean.class,boolean.class);
            var busy=food.getDeclaredMethod("hasSupplyErrand",com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,long.class);
            pickup.setAccessible(true);meal.setAccessible(true);busy.setAccessible(true);
            var order=scene.builder().getWorkOrder();
            var job=scene.person().getJob();
            var retained=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_STAIRS,11);
            scene.person().getInventory().setStackInSlot(0,retained.copy());
            scene.person().setSaturation(12);
            for(boolean baking:java.util.List.of(false,true)){
                for(var resumed:java.util.List.of(
                    com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.START_WORKING,
                    com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.INVENTORY_FULL)){
                    builderTripState(test,scene,com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.NEEDS_ITEM);
                    if(baking){meal.invoke(null,test.getLevel(),scene.actor(),scene.hall().getID(),scene.hall().getID(),false,true);}
                    else{test.assertTrue(!(boolean)pickup.invoke(null,test.getLevel(),scene.actor(),scene.hall().getID()),"The supply rack must be out of reach");}
                    var trip=startBuilderTrip(test,scene.actor());
                    test.assertTrue(trip.getGoal().canContinueToUse(),"A blocked Builder must retain the in-flight founding trip");
                    builderTripState(test,scene,resumed);
                    scene.actor().goalSelector.tick();
                    test.assertTrue(!trip.isRunning() && !trip.getGoal().canUse(),
                        "An unladen "+(baking?"meal":"supply")+" trip must release priority-zero movement after native "+resumed);
                    test.assertTrue(!(boolean)busy.invoke(null,scene.actor(),test.getLevel().getGameTime()),
                        "A retired supply target must not remain registered as an active errand");
                    test.assertTrue(scene.person().getJob()==job && scene.builder().getWorkOrder()==order
                        && ((com.minecolonies.core.colony.jobs.JobBuilder)job).getWorkerAI().getState()==resumed
                        && net.minecraft.world.item.ItemStack.matches(retained,scene.person().getInventory().getStackInSlot(0)),
                        "Releasing a movement goal must preserve the native job, order, worker state and carried supplies");
                    builderTripState(test,scene,com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.NEEDS_ITEM);
                    test.assertTrue(!trip.getGoal().canUse(),"A retired trip must not revive on a later native material wait");
                }
            }
            test.succeed();
        } finally {IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    @GameTest(templateNamespace="colonyautopilot_builder_recovery",template="colony",batch="founding_builder_trip_lifecycle")
    public static void builderTripsKeepPaidCargoBlockingToolsAndEmergencyMeals(GameTestHelper test) throws Exception {
        var scene=builderTripScene(test);
        try {
            var level=test.getLevel();
            var food=Class.forName("com.backwards.colonyautopilot.FoundingFood");
            var walk=food.getDeclaredMethod("walkToTask",ServerLevel.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,BlockPos.class);
            var meal=food.getDeclaredMethod("walkForMeal",ServerLevel.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,BlockPos.class,BlockPos.class,boolean.class,boolean.class);
            var ownTool=food.getDeclaredMethod("allowOwnToolTrip",com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,IBuilding.class,com.minecolonies.api.colony.requestsystem.request.IRequest.class);
            walk.setAccessible(true);meal.setAccessible(true);ownTool.setAccessible(true);
            var timber=Class.forName("com.backwards.colonyautopilot.FoundingTimber");
            var mark=timber.getDeclaredMethod("markCollectedSupply",com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,net.minecraft.world.item.ItemStack.class);
            var release=timber.getDeclaredMethod("releaseCargo",com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,int.class);
            mark.setAccessible(true);release.setAccessible(true);
            var bag=scene.person().getInventory();
            var source=(TileEntityRack)level.getBlockEntity(scene.hall().getID());
            var raw=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_LOG,3);
            source.getInventory().setStackInSlot(0,raw.copy());
            var paidRaw=source.getInventory().extractItem(0,3,false);
            test.assertTrue(bag.insertItem(0,paidRaw,false).isEmpty(),"Fixture needs room for its actual paid logs");
            mark.invoke(null,scene.actor(),paidRaw);
            builderTripState(test,scene,com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.START_WORKING);
            walk.invoke(null,level,scene.actor(),scene.hall().getID());
            var trip=startBuilderTrip(test,scene.actor());
            test.assertTrue(trip.getGoal().canContinueToUse() && source.getInventory().getStackInSlot(0).isEmpty()
                && net.minecraft.world.item.ItemStack.matches(raw,bag.getStackInSlot(0)),"Actual carried raw supplies must finish their return trip exactly once");
            release.invoke(null,scene.actor(),3);
            scene.actor().goalSelector.tick();
            test.assertTrue(!trip.isRunning(),"Finishing recorded raw cargo must release the stale helper trip");

            // A real paid parcel may be returning after cancellation. Its items and
            // original identity must survive native Builder execution starting.
            var stones=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE,2);
            source.getInventory().setStackInSlot(1,stones.copy());
            test.assertTrue(bag.insertItem(1,source.getInventory().extractItem(1,2,false),false).isEmpty(),"Fixture needs room for its paid parcel");
            var parcel=new net.minecraft.nbt.CompoundTag();
            parcel.putLong("destination",scene.hall().getID().asLong());
            parcel.putInt("order",scene.builder().getWorkOrder().getID());
            parcel.put("stack",stones.save(level.registryAccess()));
            final String parcelKey="colonyautopilot:first_builder_parcel";
            scene.actor().getPersistentData().put(parcelKey,parcel);
            walk.invoke(null,level,scene.actor(),scene.hall().getID());
            trip=startBuilderTrip(test,scene.actor());
            test.assertTrue(trip.getGoal().canContinueToUse() && parcel.equals(scene.actor().getPersistentData().getCompound(parcelKey))
                && net.minecraft.world.item.ItemStack.matches(stones,bag.getStackInSlot(1)),"A paid parcel must retain its movement, stock and native order identity");
            scene.actor().getPersistentData().remove(parcelKey);
            scene.actor().goalSelector.tick();

            var seeds=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHEAT_SEEDS,64);
            source.getInventory().setStackInSlot(2,seeds.copy());
            test.assertTrue(bag.insertItem(2,source.getInventory().extractItem(2,64,false),false).isEmpty(),"Fixture needs room for real overflow stock");
            var overflow=new net.minecraft.nbt.CompoundTag();
            overflow.putBoolean("storageOnly",true);
            overflow.putLong("destination",scene.builder().getID().asLong());
            overflow.putLong("overflowOrigin",scene.hall().getID().asLong());
            overflow.putInt("overflowSeeds",64);
            overflow.put("overflowItem",seeds.copyWithCount(1).save(level.registryAccess()));
            scene.actor().getPersistentData().put(parcelKey,overflow);
            builderTripState(test,scene,com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.INVENTORY_FULL);
            walk.invoke(null,level,scene.actor(),scene.builder().getID());
            trip=startBuilderTrip(test,scene.actor());
            test.assertTrue(trip.getGoal().canContinueToUse() && overflow.equals(scene.actor().getPersistentData().getCompound(parcelKey))
                && net.minecraft.world.item.ItemStack.matches(seeds,bag.getStackInSlot(2)),"A paid storage-only overflow must retain its source and carried stock");
            scene.actor().getPersistentData().remove(parcelKey);
            scene.actor().goalSelector.tick();

            var requested=new com.minecolonies.api.colony.requestsystem.requestable.Tool(com.minecolonies.api.equipment.ModEquipmentTypes.hoe.get(),0,scene.builder().getMaxEquipmentLevel());
            var token=scene.builder().createRequest(scene.person(),requested,false);
            var request=scene.colony().getRequestManager().getRequestForToken(token);
            test.assertTrue(request!=null,"The real native tool request must exist");
            walk.invoke(null,level,scene.actor(),scene.hall().getID());
            ownTool.invoke(null,scene.actor(),scene.hall(),request);
            trip=startBuilderTrip(test,scene.actor());
            test.assertTrue(trip.getGoal().canContinueToUse(),"A still-blocking own-tool request must preserve the Builder's trip");
            scene.colony().getRequestManager().updateRequestState(token,com.minecolonies.api.colony.requestsystem.request.RequestState.CANCELLED);
            scene.actor().goalSelector.tick();
            test.assertTrue(!trip.isRunning(),"Closing the native tool request must release the unladen trip");

            scene.person().setSaturation(7);
            meal.invoke(null,level,scene.actor(),scene.hall().getID(),scene.hall().getID(),false,false);
            trip=startBuilderTrip(test,scene.actor());
            test.assertTrue(trip.getGoal().canContinueToUse(),"Emergency hunger must retain an active Builder's meal trip");
            scene.person().setSaturation(12);
            scene.actor().goalSelector.tick();
            test.assertTrue(!trip.isRunning() && !trip.getGoal().canUse(),"Recovery above the existing hunger boundary must retire the obsolete meal trip");
            test.assertTrue(scene.person().getWorkBuilding()==scene.builder()
                && net.minecraft.world.item.ItemStack.matches(raw,bag.getStackInSlot(0))
                && net.minecraft.world.item.ItemStack.matches(stones,bag.getStackInSlot(1))
                && net.minecraft.world.item.ItemStack.matches(seeds,bag.getStackInSlot(2)),"Movement handoffs must conserve all real carried supplies and employment");
            test.succeed();
        } finally {IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    record BuilderTripScene(IColony colony,IBuilding hall,com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder builder,
        com.minecolonies.api.colony.ICitizenData person,com.minecolonies.api.entity.citizen.AbstractEntityCitizen actor) {}

    static BuilderTripScene builderTripScene(GameTestHelper test){
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(3,3,3));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.randomUUID(),"BuilderTripTest"));
        var colony=manager.createColony(level,at,owner,"Builder trip lifecycle","Caledonia");
        boolean ready=false;
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
            var builder=(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.east(8),"fundamentals/builder",1);
            NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.south(8));
            var person=builder.getAllAssignedCitizen().iterator().next();
            var actor=person.getEntity().orElseThrow();
            actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.south(8)));person.setSaturation(12);
            var home=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.east(8).south(8),"fundamentals/residence",0);
            var order=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,home);
            colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
            for(var entry:java.util.Map.of("planning.realisticProgression","true","planning.hutProcurement","true",
                "growth.enabled","true","strategy.mode","auto","strategy.allowSpending","true").entrySet()){
                test.assertTrue(com.backwards.colonyautopilot.ColonySettings.set(colony,com.backwards.colonyautopilot.ColonySettings.key(entry.getKey()),entry.getValue(),"GameTest",false)==null,
                    "Cannot configure Builder trip fixture: "+entry.getKey());
            }
            var scene=new BuilderTripScene(colony,hall,builder,person,actor);
            builderTripState(test,scene,com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.NEEDS_ITEM);
            ready=true;return scene;
        } finally {if(!ready){manager.deleteColonyByWorld(colony.getID(),false,level);}}
    }

    static void builderTripState(GameTestHelper test,BuilderTripScene scene,com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState state){
        var job=(com.minecolonies.core.colony.jobs.JobBuilder)scene.person().getJob();
        if(job.getWorkerAI()==null){job.createAI();}
        var ai=job.getWorkerAI();
        test.assertTrue(ai!=null && ai.getStateAI().checkTransition(new com.minecolonies.api.entity.ai.statemachine.AITarget<>(ai.getState(),state,0))
            && ai.getState()==state,"The fixture must transition the actual native Builder worker AI to "+state);
    }

    private static net.minecraft.world.entity.ai.goal.WrappedGoal startBuilderTrip(GameTestHelper test,com.minecolonies.api.entity.citizen.AbstractEntityCitizen actor){
        var trip=actor.goalSelector.getAvailableGoals().stream().filter(entry->entry.getGoal().getClass().getSimpleName().equals("ForageTrip")).findFirst().orElseThrow();
        test.assertTrue(trip.getPriority()==0 && trip.getGoal().getFlags().contains(net.minecraft.world.entity.ai.goal.Goal.Flag.MOVE),"The fixture must exercise the actual priority-zero movement goal");
        for(int tick=0;tick<3;tick++){actor.goalSelector.tick();}
        test.assertTrue(trip.isRunning(),"The founding trip must already be in flight before the native handoff: "+trip.getGoal());
        return trip;
    }

    @GameTest(template="colony",batch="founding_receipt")
    public static void builderConfirmsSplitDeliveryOnlyOnceAndOnlyWhenFullyFunded(GameTestHelper test) throws Exception{
        var scene=builderTripScene(test);
        var level=test.getLevel();var center=scene.builder().getID();
        var manager=IColonyManager.getInstance();var colony=scene.colony();
        var builder=scene.builder();var citizen=scene.person();
        var item=new net.minecraft.world.item.ItemStack(Blocks.COBBLESTONE);
        builder.getModule(com.minecolonies.core.colony.buildings.modules.BuildingModules.BUILDING_RESOURCES).addNeededResource(item,4);
        var token=builder.createRequest(citizen,new com.minecolonies.api.colony.requestsystem.requestable.Stack(item,32,4),false);
        builder.createRequest(citizen,new com.minecolonies.api.colony.requestsystem.requestable.Tool(
            com.minecolonies.api.equipment.ModEquipmentTypes.hoe.get(),0,builder.getMaxEquipmentLevel()),false);
        var receipt=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("acknowledgeDeliveredBill",IColony.class,builder.getClass());
        receipt.setAccessible(true);
        test.runAfterDelay(20,()->{
            try{
                var requests=colony.getRequestManager();
                test.assertTrue(requests.getPlayerResolver().getAllAssignedRequests().contains(token)
                    || requests.getRetryingRequestResolver().getAllAssignedRequests().contains(token),
                    "Expected unresolved local stock, got "+requests.getRequestForToken(token).getState()+" via "+requests.getResolverForRequest(token));
                var rack=((TileEntityRack)level.getBlockEntity(center)).getInventory();
                rack.insertItem(0,item.copyWithCount(2),false);
                test.assertTrue(receipt.invoke(null,colony,builder)==null,"Stock below the native minimum of four closed the request");
                citizen.getInventory().insertItem(0,item.copyWithCount(2),false);
                test.assertTrue(receipt.invoke(null,colony,builder)!=null && receipt.invoke(null,colony,builder)==null,"Full split delivery must close the native request exactly once");
                test.assertTrue(rack.getStackInSlot(0).getCount()==2 && citizen.getInventory().getStackInSlot(0).getCount()==2,"Acknowledging a delivery changed physical stock");
                rack.insertItem(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WOODEN_SHOVEL),false);
                test.assertTrue(receipt.invoke(null,colony,builder)==null,"A shovel cannot close a hoe request");
                rack.insertItem(2,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WOODEN_HOE),false);
                test.assertTrue(receipt.invoke(null,colony,builder)!=null && receipt.invoke(null,colony,builder)==null
                    && rack.getStackInSlot(2).getCount()==1,"A real hoe must settle its own request exactly once");
                test.succeed();
            }catch(ReflectiveOperationException error){throw new IllegalStateException(error);}
            finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
        });
    }
    @GameTest(template="colony",batch="founding_meal")
    public static void hungryFounderHarvestsAndEatsRealBerries(GameTestHelper test) throws Exception{
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(5,4,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("076ba177-214c-4b16-9f17-ed5f005a7ece"),"ForageFixture"));
        var colony=manager.createColony(level,center,owner,"Founding meal","Caledonia");
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,center);
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
            var bush=BlockPos.betweenClosedStream(center.offset(-12,0,-12),center.offset(12,0,12))
                .filter(p->manager.getColonyByPosFromWorld(level,p)==colony && !hall.isInBuilding(p) && center.distSqr(p)>9
                    && level.isEmptyBlock(p) && level.canSeeSky(p) && level.isEmptyBlock(p.west())
                    && level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,p.getX(),p.getZ())<=p.getY())
                .findFirst().orElseThrow(()->new IllegalStateException("No unobstructed bush site outside the Hall footprint")).immutable();
            var spawn=bush.west();
            for(var pos:BlockPos.betweenClosed(spawn.below(),bush.below())){level.setBlockAndUpdate(pos,Blocks.GRASS_BLOCK.defaultBlockState());}
            var age=net.minecraft.world.level.block.SweetBerryBushBlock.AGE;
            level.setBlockAndUpdate(bush,Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(age,3));
            var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,java.util.List.of(center.east(),center.south(),center.west(),center.north()),true);
            var actor=citizen.getEntity().orElseThrow(()->new IllegalStateException("Foraging citizen failed to spawn at the fixture Town Hall"));
            actor.setPos(spawn.getX()+0.5,spawn.getY(),spawn.getZ()+0.5);
            citizen.setSaturation(5);
            test.assertTrue(manager.getColonyByPosFromWorld(level,bush)==colony && !hall.isInBuilding(bush)
                && level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,bush.getX(),bush.getZ())==bush.getY()+1,
                "Fixture needs a claimed exposed bush outside the Town Hall footprint");
            var review=Class.forName("com.backwards.colonyautopilot.FoundingFood")
                .getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class);
            review.setAccessible(true);
            var result=review.invoke(null,colony,level,hall);
            var inventory=citizen.getInventory();
            java.util.function.IntSupplier berries=()->java.util.stream.IntStream.range(0,inventory.getSlots())
                .mapToObj(inventory::getStackInSlot).filter(s->s.is(net.minecraft.world.item.Items.SWEET_BERRIES))
                .mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
            int gathered=berries.getAsInt();
            test.assertTrue(gathered>=2 && gathered<=3 && level.getBlockState(bush).getValue(age)==1,"Expected a native ripe harvest, got "+result+" with "+gathered+" berries");
            review.invoke(null,colony,level,hall);
            test.assertTrue(berries.getAsInt()==gathered-1 && citizen.getSaturation()>5,"Eating must consume one harvested berry and feed the citizen");
            test.succeed();
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
    }
    @GameTest(template="colony",batch="founding_full_pantry")
    public static void fullPantryConsolidatesBeforeBakingPaidBread(GameTestHelper test) throws Exception {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(5,4,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.randomUUID(),"FullPantry"));
        var colony=manager.createColony(level,at,owner,"Full founding pantry","Caledonia");
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
            var rack=(TileEntityRack)level.getBlockEntity(at);var inv=rack.getInventory();
            for(int i=0;i<inv.getSlots();i++){inv.setStackInSlot(i,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE,64));}
            inv.setStackInSlot(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHEAT,64));
            inv.setStackInSlot(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_PLANKS,4));
            inv.setStackInSlot(2,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_PLANKS,4));
            level.setBlockAndUpdate(at.east(),Blocks.CRAFTING_TABLE.defaultBlockState());
            rack.getPersistentData().putLong("colonyautopilot:founding_table",at.east().asLong());
            var data=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(data,level,java.util.List.of(at.north()),true);
            var citizen=data.getEntity().orElseThrow();citizen.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.north()));data.setSaturation(0);
            var craft=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("foundingMealCraft",IColony.class,ServerLevel.class,IBuilding.class,
                com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,net.minecraft.world.item.ItemStack.class);
            craft.setAccessible(true);
            var loaf=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD);
            craft.invoke(null,colony,level,hall,citizen,loaf);
            test.assertTrue(inv.getStackInSlot(0).getCount()==64 && inv.getStackInSlot(1).getCount()==8 && inv.getStackInSlot(2).isEmpty(),"Full pantry must consolidate without consuming wheat or deleting supplies");
            craft.invoke(null,colony,level,hall,citizen,loaf);
            test.assertTrue(inv.getStackInSlot(0).getCount()==61 && java.util.stream.IntStream.range(0,inv.getSlots()).mapToObj(inv::getStackInSlot)
                .filter(s->s.is(net.minecraft.world.item.Items.BREAD)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum()==1,"Exactly three real wheat must fund the loaf in the recovered slot");
            // Begin with an already completed native furnace output; this case
            // verifies safe collection under storage pressure, not smelting itself.
            var stove=at.north();level.setBlockAndUpdate(stove,Blocks.FURNACE.defaultBlockState());
            var furnace=(net.minecraft.world.level.block.entity.FurnaceBlockEntity)level.getBlockEntity(stove);
            furnace.getPersistentData().putLong("colonyautopilot:founding_furnace_hall",at.asLong());
            rack.getPersistentData().putLong("colonyautopilot:founding_furnace",stove.asLong());
            furnace.setItem(2,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.CHARCOAL));
            for(int i=0;i<inv.getSlots();i++){inv.setStackInSlot(i,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE,64));}
            inv.setStackInSlot(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_PLANKS,4));
            inv.setStackInSlot(2,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_PLANKS,4));
            citizen.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.west()));
            var collect=Class.forName("com.backwards.colonyautopilot.FoundingSmelting").getDeclaredMethod("fire",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,
                com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,net.minecraft.world.item.Item.class);collect.setAccessible(true);
            collect.invoke(null,colony,level,hall,rack,citizen,net.minecraft.world.item.Items.CHARCOAL);
            test.assertTrue(furnace.getItem(2).getCount()==1 && inv.getStackInSlot(2).isEmpty(),"Storage recovery must leave the finished output in the furnace until it can fit");
            collect.invoke(null,colony,level,hall,rack,citizen,net.minecraft.world.item.Items.CHARCOAL);
            test.assertTrue(furnace.getItem(2).isEmpty() && inv.getStackInSlot(2).is(net.minecraft.world.item.Items.CHARCOAL)
                && inv.getStackInSlot(2).getCount()==1,"The existing furnace output must reach storage exactly once");
            test.succeed();
        } finally {manager.deleteColonyByWorld(colony.getID(),false,level);}
    }

    @GameTest(template="colony",batch="founding_grain_meal")
    public static void hungryFounderUsesRealWheatAtAWorktable(GameTestHelper test) throws Exception{
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(5,4,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("2bb59dc9-4ee2-45d7-96d8-3ff1ed93bc65"),"WheatFixture"));
        var colony=manager.createColony(level,at,owner,"Wheat meal","Caledonia");
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,(com.minecolonies.core.colony.Colony)colony,at);
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
            var rack=(TileEntityRack)level.getBlockEntity(at);
            var inv=rack.getInventory();
            inv.insertItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHEAT,3),false);
            level.setBlockAndUpdate(at.east(),Blocks.CRAFTING_TABLE.defaultBlockState());
            var data=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(data,level,java.util.List.of(at.north()),true);
            var citizen=data.getEntity().orElseThrow();
            citizen.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at.north()));
            data.setSaturation(4);
            var review=Class.forName("com.backwards.colonyautopilot.FoundingFood").getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class);
            review.setAccessible(true);
            rack.getPersistentData().putLong("colonyautopilot:founding_table",at.east().asLong());
            var field=review.getDeclaringClass().getDeclaredMethod("earlyField",IColony.class,ServerLevel.class,IBuilding.class);
            field.setAccessible(true);
            test.assertTrue((boolean)field.invoke(null,colony,level,hall),"Finishing the Town Hall before a staffed food hut must preserve the founding food reserve");
            var actions=new java.util.ArrayList<Object>();
            for(int i=0;i<3;i++){actions.add(review.invoke(null,colony,level,hall));}
            test.assertTrue(data.getSaturation()>4 && inv.getStackInSlot(0).isEmpty(),"Expected three wheat to pay for one consumed loaf: "+actions);
            inv.insertItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_LOG,2),false);
            var provision=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("foundingMealCraft",IColony.class,ServerLevel.class,IBuilding.class,
                com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,net.minecraft.world.item.ItemStack.class);
            provision.setAccessible(true);
            var hoe=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WOODEN_HOE);
            for(int i=0;i<8;i++){actions.add(provision.invoke(null,colony,level,hall,citizen,hoe));if(java.util.stream.IntStream.range(0,data.getInventory().getSlots())
                .mapToObj(data.getInventory()::getStackInSlot).anyMatch(stack->stack.is(hoe.getItem()))){break;}}
            test.assertTrue(java.util.stream.IntStream.range(0,data.getInventory().getSlots()).mapToObj(data.getInventory()::getStackInSlot)
                .anyMatch(stack->stack.is(hoe.getItem())),"Logs must fund planks, sticks and a real carried hoe: "+actions);
            var crop=BlockPos.betweenClosedStream(at.offset(-24,0,-24),at.offset(24,0,24))
                .filter(pos->!hall.isInBuilding(pos) && !hall.isInBuilding(pos.below()) && !hall.isInBuilding(pos.north().below())
                    && level.isEmptyBlock(pos) && level.isEmptyBlock(pos.north()) && level.isEmptyBlock(pos.east()))
                .filter(pos->manager.getColonyByPosFromWorld(level,pos)==colony).findFirst().orElseThrow().immutable();
            var spare=crop.north();
            rack.getPersistentData().putLongArray("colonyautopilot:founding_wheat_plots",new long[]{spare.below().asLong(),crop.below().asLong()});
            level.setBlockAndUpdate(spare.below(),Blocks.FARMLAND.defaultBlockState());
            level.setBlockAndUpdate(crop.below(),Blocks.FARMLAND.defaultBlockState());
            level.setBlockAndUpdate(crop,Blocks.WHEAT.defaultBlockState().setValue(net.minecraft.world.level.block.CropBlock.AGE,7));
            net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(data.getInventory(),new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHEAT_SEEDS),false);
            citizen.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(crop.east()));
            data.setSaturation(4);
            var tend=Class.forName("com.backwards.colonyautopilot.FoundingGrain").getDeclaredMethod("work",IColony.class,ServerLevel.class,IBuilding.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class);
            tend.setAccessible(true);
            var standable=Class.forName("com.backwards.colonyautopilot.WorkstationWalk").getDeclaredMethod("standable",ServerLevel.class,BlockPos.class);
            standable.setAccessible(true);
            test.assertTrue((boolean)standable.invoke(null,level,crop),"Ripe wheat on lowered farmland must allow citizen footing");
            citizen.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(at));
            var harvest=tend.invoke(null,colony,level,hall,citizen);
            test.assertTrue(level.getBlockState(crop).getValue(net.minecraft.world.level.block.CropBlock.AGE)==7,
                "A distant citizen must leave the crop intact");
            var trip=citizen.goalSelector.getAvailableGoals().stream().map(g->g.getGoal())
                .filter(g->g.getClass().getSimpleName().equals("ForageTrip")).findFirst().orElseThrow();
            citizen.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(crop.east()));
            trip.tick();
            test.assertTrue(level.getBlockState(crop).is(Blocks.WHEAT) && level.getBlockState(crop).getValue(net.minecraft.world.level.block.CropBlock.AGE)==0 && level.isEmptyBlock(spare),"A hungry founder must harvest and resow the ripe plot before visiting an empty plot: "+harvest+" crop "+level.getBlockState(crop)+" soil "+level.getBlockState(crop.below()));
            var stump=crop.south();
            level.setBlockAndUpdate(stump.below(),Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(stump,Blocks.AIR.defaultBlockState());
            var memory=rack.getPersistentData();
            memory.putLongArray("colonyautopilot:founding_tree_stumps",new long[]{stump.asLong()});
            var species=new net.minecraft.nbt.CompoundTag();
            species.putString(Long.toString(stump.asLong()),"minecraft:spruce_sapling");
            memory.put("colonyautopilot:founding_tree_stumps_species",species);
            var seeds=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SPRUCE_SAPLING);
            net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(data.getInventory(),seeds,false);
            var plant=Class.forName("com.backwards.colonyautopilot.FoundingTimber").getDeclaredMethod("replant",IColony.class,ServerLevel.class,TileEntityRack.class,
                com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,boolean.class);
            plant.setAccessible(true);
            plant.invoke(null,colony,level,rack,citizen,true);
            test.assertTrue(level.getBlockState(stump).is(Blocks.SPRUCE_SAPLING)
                && java.util.stream.IntStream.range(0,data.getInventory().getSlots()).mapToObj(data.getInventory()::getStackInSlot)
                    .noneMatch(stack->stack.is(net.minecraft.world.item.Items.SPRUCE_SAPLING)),"A recorded stump must cost the planter one real spruce sapling");
            test.succeed();
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
    }
    @GameTest(template="colony",batch="founding_capacity")
    public static void levelZeroHallReservesCrewOnlyWhenOrdered(GameTestHelper test) throws Exception{
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(4,3,4));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("fe223ed8-8d05-44d0-8611-063a3e9f97e2"),"CrewFixture"));
        var colony=manager.createColony(level,at,owner,"Founding capacity","Caledonia");
        try{
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
            ((com.minecolonies.core.colony.buildings.AbstractBuilding)hall).setBuildingLevel(0);
            NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.east(4),"fundamentals/builder",1);
            var load=Class.forName("com.backwards.colonyautopilot.BuilderCap").getDeclaredMethod("load",IColony.class);
            load.setAccessible(true);
            var jobs=load.getReturnType().getDeclaredMethod("jobs");
            jobs.setAccessible(true);
            test.assertTrue((int)jobs.invoke(load.invoke(null,colony))==0,"Unscheduled Town Hall occupied the only Builder");
            var order=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,hall);
            colony.getWorkManager().addWorkOrder(order,true);
            test.assertTrue((int)jobs.invoke(load.invoke(null,colony))==1,"Real Town Hall build did not occupy exactly one Builder");
            test.succeed();
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
    }

    @GameTest(template="colony")
    public static void cancelledFoundingParcelReturnsOnlyItsReservedItems(GameTestHelper test) throws Exception{
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(5,3,5));
        var manager=IColonyManager.getInstance();
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("ae78083d-0149-438d-88cc-f3d9071db016"),"ParcelFixture"));
        var colony=manager.createColony(level,center,owner,"Cancelled delivery","Caledonia");
        try{
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
            var data=colony.getCitizenManager().createAndRegisterCivilianData();
            var spawn=center.east();
            level.setBlockAndUpdate(spawn.below(),Blocks.STONE.defaultBlockState());
            colony.getCitizenManager().spawnOrCreateCivilian(data,level,java.util.List.of(spawn),true);
            var worker=data.getEntity().orElseThrow();
            worker.setPos(spawn.getX()+0.5,spawn.getY(),spawn.getZ()+0.5);
            data.setSaturation(20);
            var stack=new net.minecraft.world.item.ItemStack(Blocks.COBBLESTONE,3);
            data.getInventory().insertItem(0,stack.copy(),false);
            var parcel=new net.minecraft.nbt.CompoundTag();
            parcel.putLong("destination",center.south(2).asLong());
            parcel.putInt("order",147);
            parcel.put("stack",stack.copyWithCount(2).save(level.registryAccess()));
            worker.getPersistentData().put("colonyautopilot:first_builder_parcel",parcel);
            data.setSaturation(12);
            var forage=Class.forName("com.backwards.colonyautopilot.FoundingFood").getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class);
            forage.setAccessible(true);
            test.assertTrue(forage.invoke(null,colony,level,hall)==null && !worker.getPersistentData().contains("colonyautopilot:last_forage_turn"),
                "Moderate hunger or optional planting diverted the paid carrier");
            var code=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
            var review=code.getDeclaredMethod("supplyFirstBuilder",IColony.class,ServerLevel.class);
            review.setAccessible(true);
            review.invoke(null,colony,level);
            review.invoke(null,colony,level);
            var inv=((TileEntityRack)level.getBlockEntity(center)).getInventory();
            int stored=java.util.stream.IntStream.range(0,inv.getSlots()).mapToObj(inv::getStackInSlot)
                .mapToInt(i->i.is(stack.getItem())?i.getCount():0).sum();
            test.assertTrue(stored==2 && data.getInventory().getStackInSlot(0).getCount()==1 && !worker.getPersistentData().contains("colonyautopilot:first_builder_parcel"),
                "Cancelled delivery must return two reserved stones once and leave the citizen's third stone");
            var food=Class.forName("com.backwards.colonyautopilot.FoundingFood");
            var pickup=food.getDeclaredMethod("approachSupplyRack",ServerLevel.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,BlockPos.class);
            var active=food.getDeclaredMethod("hasSupplyErrand",com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,long.class);
            pickup.setAccessible(true);active.setAccessible(true);
            pickup.invoke(null,level,worker,center.east(12));
            worker.getPersistentData().remove("colonyautopilot:last_forage_turn");
            test.assertTrue((boolean)active.invoke(null,worker,level.getGameTime()),"A distant rack must retain its pickup errand");
            test.assertTrue(forage.invoke(null,colony,level,hall)==null
                && !worker.getPersistentData().contains("colonyautopilot:last_forage_turn")
                && (boolean)active.invoke(null,worker,level.getGameTime()),
                "Routine food work must not cancel a moderately hungry citizen's supply pickup");
            test.succeed();
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
    }
    @GameTest(template="colony")
    public static void everySideOfANewHallOffersAUsableCraftingStation(GameTestHelper test) throws Exception{
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(6,5,6));
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("94430780-7460-4ef3-8ac8-fe2ac235c1b5"),"TableFixture"));
        var manager=IColonyManager.getInstance();
        var colony=manager.createColony(level,center,owner,"Founding table","Caledonia");
        try{
            for(var at:BlockPos.betweenClosed(center.offset(-4,-1,-4),center.offset(4,-1,4))){
                level.setBlockAndUpdate(at,Blocks.GRASS_BLOCK.defaultBlockState());
            }
            level.setBlockAndUpdate(center,ModBlocks.blockHutTownHall.defaultBlockState());
            var tile=(AbstractTileEntityColonyBuilding)level.getBlockEntity(center);
            tile.setStructurePack(StructurePacks.getStructurePack("Caledonia"));
            tile.setBlueprintPath("fundamentals/townhall1.blueprint");
            var hall=colony.getServerBuildingManager().addNewBuilding(tile,level);
            var code=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
            var region=com.backwards.colonyautopilot.api.AddonApi.Region.class;
            var station=code.getDeclaredMethod("station",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,region,java.util.List.class);
            station.setAccessible(true);
            for(Direction side:Direction.Plane.HORIZONTAL){
                var pos=center.relative(side);
                level.setBlockAndUpdate(pos,Blocks.CRAFTING_TABLE.defaultBlockState());
                test.assertTrue(station.invoke(null,colony,level,hall,tile,null,java.util.List.of())!=null,
                    "Founding table on "+side+" had no usable shared stand at "+center.toShortString());
                level.removeBlock(pos,false);
            }
            test.succeed();
        }finally{manager.deleteColonyByWorld(colony.getID(),false,level);}
    }
}
