package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.util.constant.StatisticsConstants;
import com.minecolonies.core.blocks.BlockScarecrow;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Seeded native subsystems: this fixture does not claim unattended colony founding. */
@GameTestHolder("colonyautopilot_field_hydration")
@PrefixGameTestTemplate(false)
public final class FoundingFieldHydrationGameTest {
    private static final String PAID_FIELD = "colonyautopilot:paid_field";
    private static final int MAX_SITE_POLLS = 256;
    private static final int NATIVE_GROWTH_LIMIT = 144000;

    @GameTest(template="colony", batch="field_hydration_siting", timeoutTicks=2000)
    public static void paidFieldRejectsDryMeadowAndUsesExistingWater(GameTestHelper test) throws Exception {
        withScene(test, "FieldBank", false, scene -> {
            var oldLookup = method("GrowthDirector", "foundingFieldSoil", ServerLevel.class, IBuilding.class);
            test.assertTrue(oldLookup.invoke(null, scene.level, scene.farm)==null,
                "A nearer dry meadow must not qualify for a paid first field");
            test.assertTrue(water(scene).isEmpty(), "The negative control must contain no irrigation water");
            var nearerDry = scene.farm.getID().north(6).below();
            test.assertTrue(!naturallyHydrated(scene.level, nearerDry), "The closer control patch must be dry");
            // Terrain is seeded before the positive decision. Subsequent reviews
            // may use these nine source blocks but must create no water.
            pond(scene, scene.farm.getID().east(14).north(7).below());
            scene.waterBefore = water(scene);
            pollSite(test, scene, null, 0, soil -> {
                test.assertTrue(soil.distSqr(scene.farm.getID())>nearerDry.distSqr(scene.farm.getID()),
                    "The chosen existing water bank must beat a closer dry patch on suitability, not distance");
                commission(test, scene, soil, 0, field -> {
                    assertHydrated(test, scene, field);
                    test.assertTrue(countEverywhere(scene, ModBlocks.blockScarecrow.asItem())==1
                        && count(scene.person.getInventory(), ModBlocks.blockScarecrow.asItem())==0,
                        "Exactly the one seeded paid kit must become the native field");
                    test.assertTrue(canTend(scene), "An assigned field with no native wheat output must not end founding food work");
                    finish(test, scene);
                });
            });
        });
    }

    @GameTest(template="colony", batch="field_hydration_relocation", timeoutTicks=3000)
    public static void onlyRecordedAutomaticDryFieldRelocatesItsRealItem(GameTestHelper test) throws Exception {
        withScene(test, "FieldMove", false, scene -> {
            var old = placeLegacyField(test, scene, scene.farm.getID().south(12));
            pond(scene, old.getPosition().east(14).north(7).below());
            scene.waterBefore = water(scene);
            var module = scene.fields();
            position(scene.worker, stand(scene, old.getPosition()));

            // A physically identical manual field without our receipt stays put.
            scene.farmRack.getPersistentData().remove(PAID_FIELD);
            unchangedOldField(test, scene, old, "An unrecorded player field must remain untouched");
            scene.farmRack.getPersistentData().putLong(PAID_FIELD, old.getPosition().asLong());
            module.setAssignManually(true);
            try { unchangedOldField(test, scene, old, "Manual field assignment must remain untouched"); }
            finally { module.setAssignManually(false); }
            old.setRadius(Direction.EAST, 4);
            try { unchangedOldField(test, scene, old, "Player-edited field dimensions must remain untouched"); }
            finally { old.setRadius(Direction.EAST, FarmField.DEFAULT_RANGE); }
            old.setSeed(new ItemStack(Items.CARROT));
            try { unchangedOldField(test, scene, old, "A player-edited crop filter must remain untouched"); }
            finally { old.setSeed(new ItemStack(Items.WHEAT_SEEDS)); }
            shield(scene, true);
            try { unchangedOldField(test, scene, old, "A protected Farm must retain its existing field"); }
            finally { shield(scene, false); }
            protectField(scene, old.getPosition(), true);
            try { unchangedOldField(test, scene, old, "A protected field site must retain both native halves and assignment"); }
            finally { protectField(scene, old.getPosition(), false); }
            scene.person.setPaused(true);
            try { unchangedOldField(test, scene, old, "A paused Farmer must not remove the legacy field"); }
            finally { scene.person.setPaused(false); }
            for (var permission : List.of(Action.BREAK_BLOCKS, Action.PLACE_BLOCKS, Action.PLACE_HUTS,
                Action.OPEN_CONTAINER, Action.RIGHTCLICK_BLOCK)) {
                var rights = scene.colony.getPermissions();
                rights.setPermission(rights.getRankOwner(), permission, false);
                try { unchangedOldField(test, scene, old, "Denied "+permission+" must prevent relocation"); }
                finally { rights.setPermission(rights.getRankOwner(), permission, true); }
            }
            pollSite(test, scene, old.getPosition(), 0, soil -> relocate(test, scene, old, soil));
        });
    }

    @GameTest(template="colony", batch="field_hydration_native_growth", timeoutTicks=148000)
    public static void seededNativeFarmerPlantsGrowsAndHarvestsWithoutInjectedMaturity(GameTestHelper test) throws Exception {
        withScene(test, "FieldCrop", true, scene -> {
            pond(scene, scene.farm.getID().east(14).north(7).below());
            scene.waterBefore = water(scene);
            pollSite(test, scene, null, 0, soil -> commission(test, scene, soil, 0, field -> {
                assertHydrated(test, scene, field);
                test.assertTrue(canTend(scene), "A configured field alone is not evidence of food production");
                test.assertTrue(crops(scene, field)==0 && harvested(scene)==0 && nativeWheat(scene)==0,
                    "The native growth fixture must start with no crops, wheat output or harvest statistics");
                scene.originalRandomTicks = scene.level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
                scene.level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(3, scene.level.getServer());
                scene.owner.setPos(Vec3.atBottomCenterOf(scene.hall.getID().south()));
                var job = (JobFarmer) scene.person.getJob();
                if (job.getWorkerAI()==null) { job.createAI(); }
                scene.worker.setNoAi(false);
                // No worker positioning, crop writes, item additions, AI-state
                // transitions or statistic mutations occur after this point.
                observeNativeGrowth(test, scene, field, test.getTick(), false, 0);
            }));
        });
    }

    /** Targeted wrapper: avoids enabling every unrelated old wood fixture. */
    @GameTest(template="colony", batch="field_hydration_paid_registration", timeoutTicks=2000)
    public static void originalPaidRegistrationAndSeedReserveStillHold(GameTestHelper test) throws Exception {
        FoundingTableGameTest.farmerPlacesOnePaidScarecrowAndUsesNativeRegistration(test);
    }

    private static void relocate(GameTestHelper test, Scene scene, FarmField old, BlockPos soil) throws Exception {
        var oldPos = old.getPosition();
        test.assertTrue(!soil.above().equals(oldPos), "Recovery must select a different naturally watered site");
        position(scene.worker, scene.hall.getID().south());
        String action = review(scene);
        test.assertTrue(scene.level.getBlockState(oldPos).is(ModBlocks.blockScarecrow)
            && fieldAt(scene, oldPos)==old && scene.dropIds.isEmpty()
            && count(scene.person.getInventory(), ModBlocks.blockScarecrow.asItem())==0,
            "A distant Farmer must approach the original field before any break or extraction: "+action);
        assertOneKit(test, scene);
        position(scene.worker, stand(scene, oldPos));
        test.assertTrue((boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                .invoke(null,scene.level,scene.worker,oldPos),
            "The seeded arrival stand must satisfy the real lower-half recovery reach predicate: "+reachDiagnostic(scene,oldPos));
        for (int attempt=0; attempt<4 && scene.level.getBlockState(oldPos).is(ModBlocks.blockScarecrow); attempt++) { action = review(scene); }
        test.assertTrue(!scene.level.getBlockState(oldPos).is(ModBlocks.blockScarecrow)
            && !scene.level.getBlockState(oldPos.above()).is(ModBlocks.blockScarecrow) && fieldAt(scene, oldPos)==null,
            "Native destruction must remove both old halves and the old native extension: "+action);
        test.assertTrue(scene.dropIds.size()==1 && scene.droppedKits==1,
            "The native break must produce exactly one actual ItemEntity drop, not a fabricated replacement");
        assertOneKit(test, scene);
        var pending = scene.level.getEntitiesOfClass(ItemEntity.class, scene.area,
            item -> item.isAlive() && item.getItem().is(ModBlocks.blockScarecrow.asItem()));
        if (!pending.isEmpty()) {
            position(scene.worker, scene.hall.getID().south());
            review(scene);
            test.assertTrue(count(scene.person.getInventory(), ModBlocks.blockScarecrow.asItem())==0,
                "A pending native drop must not be collected across the colony");
            position(scene.worker, stand(scene, pending.getFirst().blockPosition()));
            for (int attempt=0; attempt<4 && count(scene.person.getInventory(), ModBlocks.blockScarecrow.asItem())==0; attempt++) { review(scene); }
        }
        test.assertTrue(count(scene.person.getInventory(), ModBlocks.blockScarecrow.asItem())==1,
            "The original Farmer must physically collect the original native drop");
        position(scene.worker,stand(scene,soil.above()));
        scene.person.setPaused(true);
        try { unchangedCarriedKit(test,scene,soil,"Pausing the carrying Farmer must keep the original paid kit in its bag"); }
        finally { scene.person.setPaused(false); }
        protectField(scene,soil.above(),true);
        try { unchangedCarriedKit(test,scene,soil,"Protecting the destination during travel must hold the original kit without placing it"); }
        finally { protectField(scene,soil.above(),false); }
        // A native near-field break and pickup may share one review. Neither
        // permits placement across the colony at the new bank.
        position(scene.worker, stand(scene, oldPos));
        action = review(scene);
        test.assertTrue(!scene.level.getBlockState(soil.above()).is(ModBlocks.blockScarecrow)
            && count(scene.person.getInventory(), ModBlocks.blockScarecrow.asItem())==1,
            "The paid item must remain carried until the Farmer reaches the new field site: "+action);
        assertOneKit(test, scene);
        commission(test, scene, soil, 0, field -> {
            assertHydrated(test, scene, field);
            test.assertTrue(!field.getPosition().equals(oldPos) && scene.fields().getOwnedExtensions().size()==1
                && fieldAt(scene, oldPos)==null && scene.dropIds.size()==1,
                "Relocation must rebind exactly one replacement native extension to the original Farm");
            assertOneKit(test, scene);
            test.assertTrue(canTend(scene), "Relocation and native registration must not fabricate production readiness");
            var before = field.serializeNBT(scene.level.registryAccess());
            for (int repeat=0; repeat<3; repeat++) { review(scene); }
            test.assertTrue(before.equals(field.serializeNBT(scene.level.registryAccess())) && scene.dropIds.size()==1,
                "A hydrated relocated field must remain stable under repeated review");
            finish(test, scene);
        });
    }

    private static void observeNativeGrowth(GameTestHelper test, Scene scene, FarmField field, long started,
                                            boolean sawPlanting, int samples) {
        guarded(test, scene, () -> {
            scene.colony.getPackageManager().getCloseSubscribers().add(scene.owner);
            sameFarmer(test, scene);
            int growing = crops(scene, field);
            boolean planted = sawPlanting || growing>0;
            if (!sawPlanting && growing>0) {
                test.assertTrue(countEverywhere(scene, Items.WHEAT_SEEDS)<128,
                    "Native planting must consume the seeded real inventory seeds");
                System.out.println("[field-hydration] native planting observed at tick "+test.getTick()+"; crops="+growing);
            }
            if (harvested(scene)>0 && nativeWheat(scene)>0 && countEverywhere(scene, Items.WHEAT)>0) {
                test.assertTrue(planted, "The observer must see native planting before accepting native wheat harvest");
                assertHydrated(test, scene, field);
                test.assertTrue(!canTend(scene), "Actual native wheat output plus the Hall's seeded bread reserve must allow the food handoff");
                finish(test, scene);
                return;
            }
            if(!scene.fourDayReported && test.getTick()-started>=96000){
                scene.fourDayReported=true;
                System.out.println("[field-hydration] four-day 96000-tick milestone still pending; continuing to the predeclared six-day 144000-tick bound; "
                    +nativeGrowthDiagnostic(scene,field));
            }
            test.assertTrue(test.getTick()-started<NATIVE_GROWTH_LIMIT,
                "Seeded native Farmer must plant and harvest within six game days at normal random tick speed; stage="+field.getFieldStage()
                    +", crops="+growing+", native harvested="+harvested(scene)+", native wheat="+nativeWheat(scene)
                    +", saturation="+scene.person.getSaturation()+", job="+((JobFarmer)scene.person.getJob()).getWorkerAI().getState()
                    +", "+nativeGrowthDiagnostic(scene,field));
            if (samples%100==0) { assertWaterUnchanged(test, scene); }
            if (samples%120==0) {
                System.out.println("[field-hydration] native growth tick="+(test.getTick()-started)+", stage="+field.getFieldStage()
                    +", crops="+growing+", harvested="+harvested(scene)+", wheat="+nativeWheat(scene)
                    +", saturation="+scene.person.getSaturation()+", ai="+((JobFarmer)scene.person.getJob()).getWorkerAI().getState()
                    +", "+nativeGrowthDiagnostic(scene,field));
            }
            test.runAfterDelay(20, () -> observeNativeGrowth(test, scene, field, started, planted, samples+1));
        });
    }

    /** Read-only native growth admission, maturity and food evidence; no direct crop ticking. */
    private static String nativeGrowthDiagnostic(Scene scene,FarmField field){
        int[] ages=new int[8],moisture=new int[8];
        int minLight=15,maxLight=0,minSky=15,maxSky=0,skyVisible=0;
        var chunks=new java.util.LinkedHashMap<ChunkPos,String>();
        for(var soil:fieldSoils(field)){
            var cropPos=soil.above();
            if(!scene.level.isLoaded(cropPos)){continue;}
            var crop=scene.level.getBlockState(cropPos);
            if(crop.is(Blocks.WHEAT)){ages[crop.getValue(CropBlock.AGE)]++;}
            var ground=scene.level.getBlockState(soil);
            if(ground.is(Blocks.FARMLAND)){moisture[ground.getValue(net.minecraft.world.level.block.FarmBlock.MOISTURE)]++;}
            int light=scene.level.getRawBrightness(cropPos,0);
            int sky=scene.level.getBrightness(net.minecraft.world.level.LightLayer.SKY,cropPos);
            minLight=Math.min(minLight,light);maxLight=Math.max(maxLight,light);
            minSky=Math.min(minSky,sky);maxSky=Math.max(maxSky,sky);
            if(scene.level.canSeeSky(cropPos)){skyVisible++;}
            var chunkPos=new ChunkPos(cropPos);
            if(!chunks.containsKey(chunkPos)){
                var chunk=scene.level.getChunkAt(cropPos);
                chunks.put(chunkPos,"blockTicks="+scene.level.shouldTickBlocksAt(chunkPos.toLong())
                    +" entityTicks="+scene.level.isPositionEntityTicking(cropPos)+" natural="+scene.level.isNaturalSpawningAllowed(chunkPos)
                    +" nearbyPlayers="+scene.level.getChunkSource().chunkMap.getPlayersCloseForSpawning(chunkPos).size()
                    +" forced="+scene.level.getForcedChunks().contains(chunkPos.toLong())
                    +" randomSection="+chunk.getSection(chunk.getSectionIndex(cropPos.getY())).isRandomlyTicking());
            }
        }
        var requests=scene.farm.getOpenRequestsByRequestableType().values().stream().flatMap(java.util.Collection::stream).distinct()
            .map(scene.colony.getRequestManager()::getRequestForToken).filter(java.util.Objects::nonNull).limit(6)
            .map(r->r.getState()+" "+r.getRequest().getClass().getSimpleName()+" "+r.getDisplayStacks().stream().limit(3)
                .map(s->s.getCount()+"x"+BuiltInRegistries.ITEM.getKey(s.getItem())).toList()).toList();
        return "randomTickSpeed="+scene.level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING)+" dayTime="+scene.level.getDayTime()
            +" wheat ages0..7="+java.util.Arrays.toString(ages)+" farmland moisture0..7="+java.util.Arrays.toString(moisture)
            +" rawLight="+minLight+".."+maxLight+" skyLight="+minSky+".."+maxSky+" skyVisible="+skyVisible
            +" chunks="+chunks+" observer="+scene.owner.position()+" listed="+scene.level.players().contains(scene.owner)
            +" removed="+scene.owner.isRemoved()+" spectator="+scene.owner.isSpectator()
            +" bread[carried,Farm,Hall]="+List.of(count(scene.person.getInventory(),Items.BREAD),
                count(scene.farmRack.getInventory(),Items.BREAD),count(scene.hallRack.getInventory(),Items.BREAD))
            +" citizenAI="+((com.minecolonies.core.entity.citizen.EntityCitizen)scene.worker).getCitizenAI().getState()+" requests="+requests;
    }

    private static void pollSite(GameTestHelper test, Scene scene, BlockPos excluded, int attempts, SiteReady ready) {
        guarded(test, scene, () -> {
            var site = method("GrowthDirector", "foundingFieldSite", ServerLevel.class, IBuilding.class, BlockPos.class)
                .invoke(null, scene.level, scene.farm, excluded);
            if (site!=null) {
                var soilMethod = site.getClass().getDeclaredMethod("soil");
                soilMethod.setAccessible(true);
                ready.accept((BlockPos) soilMethod.invoke(site));
                return;
            }
            test.assertTrue(attempts<MAX_SITE_POLLS, "Bounded incremental search must find the seeded existing water bank");
            test.runAfterDelay(1, () -> pollSite(test, scene, excluded, attempts+1, ready));
        });
    }

    private static void commission(GameTestHelper test, Scene scene, BlockPos soil, int attempts, FieldReady ready) {
        guarded(test, scene, () -> {
            // Explicit arrival-boundary positioning only; this is not a pathfinding assertion.
            position(scene.worker, stand(scene, soil.above()));
            var action = review(scene);
            var field = fieldAt(scene, soil.above());
            if (field!=null && scene.fields().getOwnedExtensions().contains(field) && !field.getSeed().isEmpty()) {
                ready.accept(field);
                return;
            }
            test.assertTrue(attempts<24, "The paid item must place/configure/assign at the chosen bank: "+action);
            test.runAfterDelay(1, () -> commission(test, scene, soil, attempts+1, ready));
        });
    }

    private static void withScene(GameTestHelper test, String name, boolean growing, SceneReady ready) {
        withTickingMeadow(test,name,meadow -> {
            var scene=scene(test,name,growing,meadow);
            guarded(test,scene,() -> ready.accept(scene));
        });
    }

    /** The native spawn API requires an entity-ticking chunk, not only a loaded one. */
    static void withTickingMeadow(GameTestHelper test,String name,MeadowReady ready){
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(192,80,192));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),name));
        owner.setGameMode(GameType.SURVIVAL);
        owner.setPos(Vec3.atBottomCenterOf(center.south(3)));
        owner.setInvulnerable(true);
        var meadow=new Meadow(level,center,owner);
        try{
            level.addNewPlayer(owner);
            for(int x=(center.getX()-48)>>4;x<=(center.getX()+48)>>4;x++){
                for(int z=(center.getZ()-48)>>4;z<=(center.getZ()+48)>>4;z++){
                    var chunk=new ChunkPos(x,z);
                    if(!level.getForcedChunks().contains(chunk.toLong())){level.setChunkForced(x,z,true);meadow.forced.add(chunk);}
                }
            }
            class AwaitSpawnChunk {
                int polls;
                void check(){
                    try{
                        if(!com.minecolonies.api.util.WorldUtil.isEntityBlockLoaded(level,center.south())){
                            test.assertTrue(polls++<200,"Seeded meadow must become entity-ticking before native citizen spawning");
                            test.runAfterDelay(1,this::check);return;
                        }
                        ready.accept(meadow);
                    }catch(Throwable failure){meadow.close();throw failure("Seeded native meadow setup failed",failure);}
                }
            }
            test.runAfterDelay(1,new AwaitSpawnChunk()::check);
        }catch(Throwable failure){meadow.close();throw failure;}
    }

    private static Scene scene(GameTestHelper test, String name, boolean growing, Meadow meadow) throws Exception {
        var level = test.getLevel();
        // Outside the small template's barrier shell. Only this disposable seeded
        // meadow is prepared; every production edit still goes through review().
        var at = meadow.center;
        var owner = meadow.owner;
        var colony = (Colony) IColonyManager.getInstance().createColony(level, at, owner, name, "Caledonia");
        Scene scene = null;
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test, colony, at);
            for (var pos : BlockPos.betweenClosed(at.offset(-48,0,-48), at.offset(48,3,48))) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            var hall = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall,
                at.west(12), "fundamentals/townhall", 1);
            var farm = (BuildingFarmer) NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutFarmer,
                at, "agriculture/horticulture/farmer", 1);
            NativeStrategicGovernorGameTests.staff(test, colony, farm, farm.getModule(WorkerBuildingModule.class), at.south());
            var person = farm.getAllAssignedCitizen().iterator().next();
            var worker = person.getEntity().orElseThrow();
            worker.setNoAi(true);
            person.setSaturation(20);
            for (var entry : Map.of("planning.realisticProgression", "true", "planning.hutProcurement", "true",
                "growth.enabled", "true", "strategy.mode", "paused", "strategy.allowSpending", "true", "zones.enabled", "true").entrySet()) {
                setting(test, colony, entry.getKey(), entry.getValue());
            }
            person.getInventory().setStackInSlot(0, new ItemStack(ModBlocks.blockScarecrow));
            person.getInventory().setStackInSlot(1, new ItemStack(Items.WHEAT_SEEDS,64));
            if (growing) {
                person.getInventory().setStackInSlot(2, new ItemStack(Items.WHEAT_SEEDS,64));
                person.getInventory().setStackInSlot(3, new ItemStack(Items.STONE_HOE));
                person.getInventory().setStackInSlot(4, new ItemStack(Items.BREAD,16));
            }
            var hallRack = (TileEntityRack) level.getBlockEntity(hall.getID());
            hallRack.getInventory().setStackInSlot(0, new ItemStack(Items.BREAD,32));
            scene = new Scene(test, colony, hall, farm, person, worker, meadow);
            var established = scene;
            scene.dropListener = event -> {
                if (event.getLevel()==level && event.getEntity() instanceof ItemEntity item
                    && established.area.contains(item.position()) && item.getItem().is(ModBlocks.blockScarecrow.asItem())
                    && established.dropIds.add(item.getUUID())) {
                    established.droppedKits += item.getItem().getCount();
                }
            };
            NeoForge.EVENT_BUS.addListener(scene.dropListener);
            return scene;
        } catch (Throwable failure) {
            if (scene!=null) { scene.close(); }
            else { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);meadow.close(); }
            throw failure;
        }
    }

    private static FarmField placeLegacyField(GameTestHelper test, Scene scene, BlockPos pos) throws Exception {
        var offered = scene.person.getInventory().extractItem(0,1,false);
        test.assertTrue(offered.is(ModBlocks.blockScarecrow.asItem()), "The legacy fixture must spend its one real seeded kit");
        var previous = scene.owner.getMainHandItem();
        scene.owner.setItemInHand(InteractionHand.MAIN_HAND, offered);
        try {
            scene.owner.gameMode.useItemOn(scene.owner,scene.level,offered,InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0,.49,0),Direction.UP,pos.below(),false));
        } finally { scene.owner.setItemInHand(InteractionHand.MAIN_HAND, previous); }
        var field = fieldAt(scene,pos);
        test.assertTrue(offered.isEmpty() && field!=null && scene.level.getBlockState(pos.above()).is(ModBlocks.blockScarecrow),
            "The native item placement hook must consume one item and register both halves");
        field.setSeed(new ItemStack(Items.WHEAT_SEEDS));
        field.setFieldStage(FarmField.Stage.HOED);
        test.assertTrue(scene.fields().assignExtension(field), "The legacy native Farm must own its actual native extension");
        for (var direction : Direction.Plane.HORIZONTAL) {
            test.assertTrue(field.getRadius(direction)==FarmField.DEFAULT_RANGE, "The seeded legacy field must retain native radius five");
        }
        // This reproduces the receipt written by the released paid-placement path.
        scene.farmRack.getPersistentData().putLong(PAID_FIELD,pos.asLong());
        scene.farmRack.setChanged();
        assertOneKit(test,scene);
        return field;
    }

    private static void unchangedOldField(GameTestHelper test, Scene scene, FarmField field, String reason) throws Exception {
        var saved = field.serializeNBT(scene.level.registryAccess());
        var before = inventorySnapshot(scene);
        int drops = scene.dropIds.size();
        var action = review(scene);
        test.assertTrue(fieldAt(scene,field.getPosition())==field && saved.equals(field.serializeNBT(scene.level.registryAccess()))
            && scene.level.getBlockState(field.getPosition()).is(ModBlocks.blockScarecrow)
            && scene.level.getBlockState(field.getPosition().above()).is(ModBlocks.blockScarecrow)
            && before.equals(inventorySnapshot(scene)) && scene.dropIds.size()==drops, reason+": "+action);
        assertOneKit(test,scene);
    }

    private static void unchangedCarriedKit(GameTestHelper test,Scene scene,BlockPos soil,String reason) throws Exception {
        var before=inventorySnapshot(scene);
        int drops=scene.dropIds.size();
        var action=review(scene);
        test.assertTrue(count(scene.person.getInventory(),ModBlocks.blockScarecrow.asItem())==1
            && before.equals(inventorySnapshot(scene)) && scene.dropIds.size()==drops
            && !scene.level.getBlockState(soil.above()).is(ModBlocks.blockScarecrow) && fieldAt(scene,soil.above())==null,
            reason+": "+action);
        assertOneKit(test,scene);
    }

    private static String review(Scene scene) throws Exception {
        setting(scene.test,scene.colony,"strategy.mode","auto");
        try {
            return (String)method("FoundingFarmField","review",IColony.class,ServerLevel.class,IBuilding.class,
                TileEntityRack.class,AbstractEntityCitizen.class).invoke(null,scene.colony,scene.level,scene.hall,scene.hallRack,scene.worker);
        } finally { setting(scene.test,scene.colony,"strategy.mode","paused"); }
    }

    private static boolean canTend(Scene scene) throws Exception {
        return (boolean)method("FoundingFood","canTendFoundingPlot",ServerLevel.class,ICitizenData.class)
            .invoke(null,scene.level,scene.person);
    }

    private static void assertHydrated(GameTestHelper test, Scene scene, FarmField field) {
        int soilCells = 0;
        for (var soil : fieldSoils(field)) {
            var state = scene.level.getBlockState(soil);
            test.assertTrue(state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.FARMLAND),
                "The configured native rectangle must contain workable existing soil: "+soil+"="+state);
            test.assertTrue(naturallyHydrated(scene.level,soil), "Every configured native crop cell needs real nearby water: "+soil);
            soilCells++;
        }
        test.assertTrue(soilCells>=16 && field.getSeed().is(Items.WHEAT_SEEDS)
            && scene.farm.getID().equals(field.getBuildingId()) && scene.fields().getOwnedExtensions().contains(field),
            "The original Farm must own a usable native wheat field with at least sixteen irrigated crop cells");
        sameFarmer(test,scene);
        assertWaterUnchanged(test,scene);
    }

    private static boolean naturallyHydrated(ServerLevel level, BlockPos soil) {
        var farmland = Blocks.FARMLAND.defaultBlockState();
        for (var source : BlockPos.betweenClosed(soil.offset(-4,0,-4),soil.offset(4,1,4))) {
            if (level.getFluidState(source).is(FluidTags.WATER)
                && farmland.canBeHydrated(level,soil,level.getFluidState(source),source)) { return true; }
        }
        return false;
    }

    private static List<BlockPos> fieldSoils(FarmField field) {
        var result = new ArrayList<BlockPos>();
        for (int x=-field.getRadius(Direction.WEST); x<=field.getRadius(Direction.EAST); x++) {
            for (int z=-field.getRadius(Direction.NORTH); z<=field.getRadius(Direction.SOUTH); z++) {
                if (x!=0 || z!=0) { result.add(field.getPosition().below().offset(x,0,z)); }
            }
        }
        return result;
    }

    private static FarmField fieldAt(Scene scene, BlockPos pos) {
        return scene.colony.getServerBuildingManager().getBuildingExtensions(extension -> extension instanceof FarmField && extension.getPosition().equals(pos))
            .stream().map(FarmField.class::cast).findFirst().orElse(null);
    }

    private static int crops(Scene scene, FarmField field) {
        return (int)fieldSoils(field).stream().filter(pos -> scene.level.getBlockState(pos.above()).getBlock() instanceof CropBlock).count();
    }

    private static int harvested(Scene scene) {
        return scene.colony.getStatisticsManager().getStatTotal(StatisticsConstants.CROPS_HARVESTED);
    }

    private static int nativeWheat(Scene scene) {
        return scene.farm.getModule(BuildingStatisticsModule.class).getBuildingStatisticsManager()
            .getStatTotal(StatisticsConstants.ITEM_OBTAINED+";"+Items.WHEAT.getDescriptionId());
    }

    private static void sameFarmer(GameTestHelper test, Scene scene) {
        test.assertTrue(scene.person.getJob()==scene.originalJob && scene.person.getWorkBuilding()==scene.farm
            && scene.person.getEntity().orElse(null)==scene.worker, "The original native Farmer, job and workplace must remain unchanged");
    }

    private static void assertOneKit(GameTestHelper test, Scene scene) {
        test.assertTrue(countEverywhere(scene,ModBlocks.blockScarecrow.asItem())==1,
            "Exactly one paid scarecrow must exist across lower world blocks, real item drops, colony racks and citizen inventories");
        sameFarmer(test,scene);
        assertWaterUnchanged(test,scene);
    }

    private static int countEverywhere(Scene scene, Item item) {
        int total = inventories(scene).stream().mapToInt(inv -> count(inv,item)).sum();
        total += scene.level.getEntitiesOfClass(ItemEntity.class,scene.area,e -> e.isAlive() && e.getItem().is(item))
            .stream().mapToInt(e -> e.getItem().getCount()).sum();
        if (item==ModBlocks.blockScarecrow.asItem()) {
            for (var pos : BlockPos.betweenClosed(scene.center.offset(-48,0,-48),scene.center.offset(48,2,48))) {
                var state = scene.level.getBlockState(pos);
                if (state.is(ModBlocks.blockScarecrow) && state.getValue(BlockScarecrow.HALF)==DoubleBlockHalf.LOWER) { total++; }
            }
        }
        return total;
    }

    private static int count(IItemHandler inventory, Item item) {
        int total=0;
        for (int slot=0; slot<inventory.getSlots(); slot++) {
            var stack=inventory.getStackInSlot(slot);if(stack.is(item)){total+=stack.getCount();}
        }
        return total;
    }

    private static List<IItemHandler> inventories(Scene scene) {
        var result = new ArrayList<IItemHandler>();
        scene.colony.getCitizenManager().getCitizens().forEach(c -> result.add(c.getInventory()));
        scene.colony.getServerBuildingManager().getBuildings().values().forEach(b -> {
            if (scene.level.getBlockEntity(b.getID()) instanceof TileEntityRack rack) { result.add(rack.getInventory()); }
        });
        return result;
    }

    private static List<String> inventorySnapshot(Scene scene) {
        return inventories(scene).stream().flatMap(inv -> java.util.stream.IntStream.range(0,inv.getSlots())
            .mapToObj(slot -> inv.getStackInSlot(slot).saveOptional(scene.level.registryAccess()).toString())).toList();
    }

    private static void pond(Scene scene, BlockPos soil) {
        for (var pos : BlockPos.betweenClosed(soil.offset(-1,0,-1),soil.offset(1,0,1))) {
            scene.level.setBlockAndUpdate(pos,Blocks.WATER.defaultBlockState());
        }
    }

    private static Map<BlockPos,BlockState> water(Scene scene) {
        var result = new HashMap<BlockPos,BlockState>();
        for (var pos : BlockPos.betweenClosed(scene.center.offset(-48,-2,-48),scene.center.offset(48,2,48))) {
            if (scene.level.getFluidState(pos).is(FluidTags.WATER)) { result.put(pos.immutable(),scene.level.getBlockState(pos)); }
        }
        return result;
    }

    private static void assertWaterUnchanged(GameTestHelper test, Scene scene) {
        if (scene.waterBefore!=null) { test.assertTrue(scene.waterBefore.equals(water(scene)), "Field management must not create, move or consume water blocks"); }
    }

    private static BlockPos stand(Scene scene, BlockPos target) {
        return reachableStand(scene.level,scene.worker,target);
    }

    static BlockPos reachableStand(ServerLevel level,AbstractEntityCitizen worker,BlockPos target){
        var center=Vec3.atCenterOf(target);
        for (var p : BlockPos.withinManhattan(target,3,0,3)) {
            if (p.equals(target)) { continue; }
            var eyes=Vec3.atBottomCenterOf(p).add(0,worker.getEyeHeight(),0);
            if (level.getBlockState(p).getCollisionShape(level,p).isEmpty()
                && level.getBlockState(p.above()).getCollisionShape(level,p.above()).isEmpty()
                && level.getFluidState(p).isEmpty() && level.getBlockState(p.below()).isFaceSturdy(level,p.below(),Direction.UP)
                && eyes.distanceToSqr(center)<=13 && level.clip(new net.minecraft.world.level.ClipContext(eyes,center,
                    net.minecraft.world.level.ClipContext.Block.OUTLINE,net.minecraft.world.level.ClipContext.Fluid.NONE,worker))
                    .getBlockPos().equals(target)) {
                return p.immutable();
            }
        }
        throw new IllegalStateException("Missing physical arrival stand with real reach to "+target+"; "+reachDiagnostic(level,worker,target));
    }

    private static String reachDiagnostic(Scene scene,BlockPos target){
        return reachDiagnostic(scene.level,scene.worker,target);
    }

    private static String reachDiagnostic(ServerLevel level,AbstractEntityCitizen worker,BlockPos target){
        var eyes=worker.getEyePosition();var end=Vec3.atCenterOf(target);
        var hit=level.clip(new net.minecraft.world.level.ClipContext(eyes,end,net.minecraft.world.level.ClipContext.Block.OUTLINE,
            net.minecraft.world.level.ClipContext.Fluid.NONE,worker));
        return "worker="+worker.position()+", eyeHeight="+worker.getEyeHeight()+", target="+target
            +", distanceSquared="+eyes.distanceToSqr(end)+", rayHit="+hit.getBlockPos()+"/"+hit.getType();
    }

    private static void position(AbstractEntityCitizen worker, BlockPos at) {
        worker.getNavigation().stop();worker.setPos(Vec3.atBottomCenterOf(at));worker.setDeltaMovement(Vec3.ZERO);
    }

    private static void shield(Scene scene, boolean enabled) throws Exception {
        method("DashboardSiteSettings","setBuilding",IColony.class,BlockPos.class,net.minecraft.resources.ResourceLocation.class,boolean.class)
            .invoke(null,scene.colony,scene.farm.getID(),BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutFarmer),enabled);
    }

    private static void protectField(Scene scene, BlockPos pos, boolean enabled) throws Exception {
        var zones=method("ProtectedZones","get",ServerLevel.class).invoke(null,scene.level);
        if (!enabled) { method("ProtectedZones","removeAt",int.class,int.class,int.class).invoke(zones,scene.colony.getID(),pos.getX(),pos.getZ());return; }
        var type=Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
        var constructor=type.getDeclaredConstructor(int.class,int.class,int.class,int.class);constructor.setAccessible(true);
        var box=constructor.newInstance(pos.getX()-5,pos.getZ()-5,pos.getX()+5,pos.getZ()+5);
        scene.test.assertTrue((boolean)method("ProtectedZones","add",int.class,type).invoke(zones,scene.colony.getID(),box),
            "The protected-site negative control must register its actual protected zone");
    }

    private static void setting(GameTestHelper test, IColony colony, String key, String value) {
        test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Cannot set "+key+"="+value);
    }

    private static Method method(String owner, String name, Class<?>... arguments) throws Exception {
        var result=Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name,arguments);result.setAccessible(true);return result;
    }

    private static void guarded(GameTestHelper test, Scene scene, Checked action) {
        try { action.run(); }
        catch (Throwable failure) { scene.close();throw failure("Seeded native field regression failed",failure); }
    }

    /** Keep native GameTest assertion text visible in XML while retaining complete diagnostics. */
    static RuntimeException failure(String context,Throwable failure){
        com.mojang.logging.LogUtils.getLogger().error(context,failure);
        var cause=failure;
        var seen=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable,Boolean>());
        while(cause.getCause()!=null && seen.add(cause)){cause=cause.getCause();}
        if(cause instanceof RuntimeException runtime){return runtime;}
        if(cause instanceof Error error){throw error;}
        return new IllegalStateException(context+": "+cause.getClass().getSimpleName()+": "+cause.getMessage(),failure);
    }

    private static void finish(GameTestHelper test, Scene scene) { test.succeed();scene.close(); }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
    @FunctionalInterface private interface SceneReady { void accept(Scene scene) throws Exception; }
    @FunctionalInterface interface MeadowReady { void accept(Meadow meadow) throws Exception; }
    @FunctionalInterface private interface SiteReady { void accept(BlockPos soil) throws Exception; }
    @FunctionalInterface private interface FieldReady { void accept(FarmField field) throws Exception; }

    static final class Meadow {
        final ServerLevel level;final BlockPos center;final FakePlayer owner;final List<ChunkPos> forced=new ArrayList<>();
        boolean closed;
        Meadow(ServerLevel level,BlockPos center,FakePlayer owner){this.level=level;this.center=center;this.owner=owner;}
        void close(){
            if(closed){return;}closed=true;owner.discard();
            for(var chunk:forced){level.setChunkForced(chunk.x,chunk.z,false);}
        }
    }

    private static final class Scene {
        final GameTestHelper test;final ServerLevel level;final Colony colony;final IBuilding hall;final BuildingFarmer farm;
        final TileEntityRack hallRack,farmRack;final ICitizenData person;final AbstractEntityCitizen worker;final Object originalJob;
        final FakePlayer owner;final BlockPos center;final AABB area;final Meadow meadow;
        final Set<UUID> dropIds=new HashSet<>();int droppedKits;Consumer<EntityJoinLevelEvent> dropListener;
        Map<BlockPos,BlockState> waterBefore;int originalRandomTicks=-1;boolean fourDayReported,closed;
        Scene(GameTestHelper test,Colony colony,IBuilding hall,BuildingFarmer farm,ICitizenData person,
              AbstractEntityCitizen worker,Meadow meadow) {
            this.test=test;this.level=test.getLevel();this.colony=colony;this.hall=hall;this.farm=farm;this.person=person;
            this.worker=worker;this.owner=meadow.owner;this.center=meadow.center;this.meadow=meadow;this.originalJob=person.getJob();
            this.hallRack=(TileEntityRack)level.getBlockEntity(hall.getID());this.farmRack=(TileEntityRack)level.getBlockEntity(farm.getID());
            this.area=new AABB(Vec3.atLowerCornerOf(center.offset(-48,-2,-48)),Vec3.atLowerCornerOf(center.offset(49,6,49)));
        }
        BuildingExtensionsModule fields(){return farm.getModule(BuildingExtensionsModule.class);}
        void close(){
            if(closed){return;}closed=true;
            if(dropListener!=null){NeoForge.EVENT_BUS.unregister(dropListener);}
            if(originalRandomTicks>=0){level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(originalRandomTicks,level.getServer());}
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);
            meadow.close();
        }
    }
}
