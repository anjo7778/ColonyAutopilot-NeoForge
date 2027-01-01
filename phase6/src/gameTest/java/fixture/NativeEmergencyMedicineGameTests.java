// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.AbstractDeliverymanRequestable;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingHospital;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.datalistener.DiseasesListener;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import org.slf4j.Logger;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

@GameTestHolder("colonyautopilot_emergency")
@PrefixGameTestTemplate(false)
public final class NativeEmergencyMedicineGameTests
{
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String PACK = "Caledonia";
    private static final String PREFIX = "Colony Autopilot emergency / medical care / ";
    private static final int MAX_WAIT = 3150;
    private static final List<Item> REMEDY = List.of(Items.CARROT, Items.POTATO);

    @GameTest(template = "colony", batch = "a3_hospital_continuity", timeoutTicks = 400)
    public static void keepsCareAccessibleDuringAutomaticHospitalUpgrade(final GameTestHelper test)
    {
        final var influenza = DiseasesListener.getDisease(ResourceLocation.parse("minecolonies:influenza"));
        if (StructurePacks.getStructurePack(PACK) == null || influenza == null)
        {
            test.runAfterDelay(10, () -> keepsCareAccessibleDuringAutomaticHospitalUpgrade(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(6, 2, 6));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("0bb24671-23f9-46ef-bd0c-958851e82ebe"),
          "HospitalCoverage"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable Hospital continuity", PACK);
        test.assertTrue(colony != null, "Could not create the Hospital continuity colony");
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "production.serviceContinuity", "true");
            for (final BlockPos floor : BlockPos.betweenClosed(center.offset(-7, -1, -4), center.offset(7, -1, 6)))
            {
                level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
            }
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final var first = (BuildingHospital) hut(test, colony, ModBlocks.blockHutHospital, center.west(4), "fundamentals/hospital");
            final var second = (BuildingHospital) hut(test, colony, ModBlocks.blockHutHospital, center.east(4), "fundamentals/hospital");
            rack(test, first);
            citizen(test, colony, first, first.getID().south());
            citizen(test, colony, second, second.getID().south());
            final var supply = rack(test, second);
            final BlockPos foot = second.getID().south(2);
            test.assertTrue(NativeEmergencyRestaurantGameTests.serviceHold(colony, first) != null,
              "An automatic upgrade admitted an alternate Hospital without a native bed");
            bed(test, second, foot);
            final var patient = citizen(test, colony, null, center.south(4));
            final var save = new CompoundTag();
            final var disease = new CompoundTag();
            disease.putString("disease_id", influenza.id().toString());
            save.put("disease", disease);
            patient.getCitizenDiseaseHandler().read(save);
            test.assertTrue(NativeEmergencyRestaurantGameTests.serviceHold(colony, first) != null,
              "The alternative Hospital lacked the exact remedies for a sick resident");
            int slot = 0;
            for (final var cure : influenza.cureItems())
            {
                test.assertTrue(supply.insertItem(slot++, cure.getItemStack().copyWithCount(cure.getAmount()), false).isEmpty(),
                  "Could not stock known native remedies");
            }
            test.assertTrue(NativeEmergencyRestaurantGameTests.serviceHold(colony, first) == null,
              "The staffed, stocked, reachable Hospital did not cover an automatic upgrade");
            for (final var direction : Direction.Plane.HORIZONTAL)
            {
                final BlockPos adjacent = second.getID().relative(direction);
                level.setBlockAndUpdate(adjacent, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(adjacent.above(), Blocks.STONE.defaultBlockState());
            }
            test.assertTrue(NativeEmergencyRestaurantGameTests.serviceHold(colony, first) != null,
              "The care continuity check accepted a blocked walking approach");
            test.succeed();
        }
        finally { manager.deleteColonyByWorld(colony.getID(), false, level); }
    }

    @GameTest(template = "colony", batch = "native_emergency_medicine", timeoutTicks = 3400)
    public static void deliversRealMedicineAndRecoversBothPatients(final GameTestHelper test)
    {
        final var influenza = DiseasesListener.getDisease(ResourceLocation.parse("minecolonies:influenza"));
        if (StructurePacks.getStructurePack(PACK) == null || influenza == null)
        {
            test.runAfterDelay(10, () -> deliversRealMedicineAndRecoversBothPatients(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(6, 1, 6));
        final var manager = IColonyManager.getInstance();
        final var player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("4cc46a0e-f1f3-4cd1-a6a5-dab4ee34c512"), "MedicineFixture"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final IColony colony = manager.createColony(level, center, player, "Disposable medical recovery", PACK);
        test.assertTrue(colony != null, "Could not create a native medical recovery colony");
        final long startedAt = level.getGameTime();
        final long oldDayTime = level.getDayTime();
        boolean started = false;
        try
        {
            level.setDayTime(3000);
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "growth.buildPaths", "false");
            setting(test, colony, "growth.lightVillage", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "research.autoResearch", "false");
            setting(test, colony, "production.enabled", "false");
            setting(test, colony, "production.workplaceCommissioning", "true");
            setting(test, colony, "providence.enabled", "false");
            setting(test, colony, "tweaks.villageGolem", "false");
            setting(test, colony, "planning.emergencyManagement", "true");
            setting(test, colony, "planning.emergencyConfirmTicks", "100");
            setting(test, colony, "planning.emergencyRecoveryTicks", "100");

            for (final BlockPos floor : BlockPos.betweenClosed(center.offset(-8, -1, -8), center.offset(8, -1, 8)))
            {
                level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.above(3), Blocks.AIR.defaultBlockState());
            }
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (moveIn.getValue())
            {
                moveIn.trigger();
            }
            final var warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.east(4), "craftsmanship/storage/warehouse");
            final var hospital = (BuildingHospital) hut(test, colony, ModBlocks.blockHutHospital, center.west(4), "fundamentals/hospital");
            final var courierHut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.north(4), "craftsmanship/storage/deliveryman");
            final IItemHandler warehouseRack = rack(test, warehouse);
            final IItemHandler hospitalRack = rack(test, hospital);
            bed(test, hospital, hospital.getID().south(2));
            bed(test, hospital, hospital.getID().south(2).east(2));
            final var courier = citizen(test, colony, courierHut, courierHut.getID().south());
            test.assertTrue(warehouse.getModule(CourierAssignmentModule.class).assignCitizen(courier), "Could not assign the native Courier to its Warehouse");
            final var healer = citizen(test, colony, hospital, hospital.getID().east());
            final var repair = WorkOrderBuilding.create(WorkOrderType.REPAIR, hospital);
            repair.setID(606);
            IMinecoloniesAPI.getInstance().getEventBus().post(new BuildingConstructionModEvent(hospital, repair));
            final var patients = List.of(citizen(test, colony, null, center.south(4)), citizen(test, colony, null, center.south(4).east(2)));

            final var patientData = new CompoundTag();
            final var diseaseData = new CompoundTag();
            diseaseData.putString("disease_id", influenza.id().toString());
            patientData.put("disease", diseaseData);
            for (final ICitizenData patient : patients)
            {
                // Load the native saved disease. The test allows patients to move after the remedies reach the Hospital.
                patient.getCitizenDiseaseHandler().read(patientData);
                patient.getEntity().orElseThrow().setNoAi(true);
                test.assertTrue(patient.getCitizenDiseaseHandler().getDisease() == influenza, "Could not stage native influenza");
            }
            test.runAfterDelay(5, new MedicineRun(test, colony, player, hospital, warehouse, warehouseRack, hospitalRack, courier, healer, patients,
              startedAt, oldDayTime)::observe);
            started = true;
        }
        finally
        {
            if (!started)
            {
                cleanup(test, colony, startedAt, oldDayTime);
            }
        }
    }

    private static final class MedicineRun
    {
        private final GameTestHelper test;
        private final IColony colony;
        private final ServerPlayer observer;
        private final BuildingHospital hospital;
        private final IBuilding warehouseHut;
        private final IItemHandler warehouse;
        private final IItemHandler hospitalRack;
        private final ICitizenData courier;
        private final ICitizenData healer;
        private final List<ICitizenData> patients;
        private final long startedAt;
        private final long oldDayTime;
        private final Set<Item> queued = new HashSet<>();
        private final Set<Item> delivered = new HashSet<>();
        private final Set<Item> carried = new HashSet<>();
        private final Set<Integer> admitted = new HashSet<>();
        private final Set<IToken<?>> shipments = new HashSet<>();
        private boolean patientsReleased;
        private boolean medicalActive;
        private boolean medicalRecovered;

        private MedicineRun(final GameTestHelper test, final IColony colony, final ServerPlayer observer, final BuildingHospital hospital,
          final IBuilding warehouseHut, final IItemHandler warehouse, final IItemHandler hospitalRack, final ICitizenData courier,
          final ICitizenData healer, final List<ICitizenData> patients, final long startedAt, final long oldDayTime)
        {
            this.test = test;
            this.colony = colony;
            this.observer = observer;
            this.hospital = hospital;
            this.warehouseHut = warehouseHut;
            this.warehouse = warehouse;
            this.hospitalRack = hospitalRack;
            this.courier = courier;
            this.healer = healer;
            this.patients = patients;
            this.startedAt = startedAt;
            this.oldDayTime = oldDayTime;
        }

        private void observe()
        {
            boolean finished = true;
            try
            {
                colony.getPackageManager().getCloseSubscribers().add(observer);
                final var requests = colony.getRequestManager();
                final var orders = hospital.getOpenRequestsByRequestableType().values().stream().flatMap(java.util.Collection::stream)
                  .distinct().map(requests::getRequestForToken).filter(request -> request != null && request.getRequest() instanceof StackList supplies
                    && supplies.getDescription().startsWith(PREFIX)).toList();
                final var awaiting = warehouseHut.getModule(BuildingModules.WAREHOUSE_REQUEST_QUEUE).getMutableRequestList();
                final var carrying = ((JobDeliveryman) courier.getJob()).getTaskQueue();
                final var routes = Stream.concat(awaiting.stream(), carrying.stream()).distinct()
                  .map(requests::getRequestForToken).filter(request -> request != null && request.getRequest() instanceof Delivery delivery
                    && delivery.getTarget().getInDimensionLocation().equals(hospital.getID())).toList();
                final long age = test.getLevel().getGameTime() - startedAt;
                if (age % 40 == 0)
                {
                    final var status = GrowthDirector.planningStatus(colony);
                    final boolean active = status.stream().anyMatch(line -> line.startsWith("Emergency · Medical"));
                    if (active && !medicalActive)
                    {
                        // Earlier native requests keep their priority. Supply the stock once the shortage is confirmed.
                        test.assertTrue(warehouse.insertItem(0, new ItemStack(Items.CARROT, 2), false).isEmpty()
                            && warehouse.insertItem(1, new ItemStack(Items.POTATO, 2), false).isEmpty(),
                          "Could not restock the native Warehouse during the medical emergency");
                        requests.onColonyUpdate(request -> request.getRequester().getLocation().getInDimensionLocation().equals(hospital.getID()));
                    }
                    medicalRecovered = medicalActive && !active;
                    medicalActive |= active;
                }
                for (final Item item : REMEDY)
                {
                    final var lines = orders.stream().filter(request -> ((StackList) request.getRequest()).matches(new ItemStack(item))).toList();
                    test.assertTrue(lines.size() <= 1, "Repeated emergency review duplicated " + item);
                    for (final var delivery : routes)
                    {
                        final var route = (Delivery) delivery.getRequest();
                        if (route.getStack().is(item) && shipments.add(delivery.getId()))
                        {
                            test.assertTrue(queued.add(item), "Duplicate native medicine shipment for " + item);
                            final var parent = delivery.hasParent() ? requests.getRequestForToken(delivery.getParent()) : null;
                            final int normalPriority = AbstractDeliverymanRequestable.getDefaultDeliveryPriority(true);
                            test.assertTrue(route.getPriority() > normalPriority && route.getStack().getCount() == 2,
                              "Medical shipment had the wrong quantity or priority " + route);
                            LOGGER.info("[MEDICAL FIXTURE] Native Courier queued two {} at priority {} for {}", item, route.getPriority(),
                              parent == null ? "a detached follow-up" : parent.getRequest().getClass().getSimpleName());
                        }
                    }
                    if (count(courier.getInventory(), item) > 0)
                    {
                        carried.add(item);
                    }
                    if (count(warehouse, item) == 0 && count(hospitalRack, item) == 2 && delivered.add(item))
                    {
                        LOGGER.info("[MEDICAL FIXTURE] Native Courier delivered two {} to the Hospital rack", item);
                    }
                }
                if (!patientsReleased && delivered.containsAll(REMEDY))
                {
                    // Start each released patient at an open ward entrance. Admission, bed selection and treatment run natively.
                    releasePatient(patients.get(0), hospital.getID().west().south());
                    releasePatient(patients.get(1), hospital.getID().east(3).south());
                    patientsReleased = true;
                }
                hospital.getPatients().forEach(patient -> admitted.add(patient.getId()));
                final var decisions = medicalRecovered ? com.backwards.colonyautopilot.ColonyJournal.history(colony) : List.<String>of();
                final var statistics = colony.getStatisticsManager();
                final int treatments = statistics.getStatTotal("num_diseases_treated");
                final int recoveries = statistics.getStatTotal("citizens_healed");
                test.assertTrue(treatments <= 2 && recoveries <= 2, "Native Hospital repeated a treatment or recovery: " + treatments + "/" + recoveries);
                if (patients.stream().noneMatch(patient -> patient.getCitizenDiseaseHandler().isSick()) && medicalRecovered
                      && treatments == 2 && recoveries == 2
                      && GrowthDirector.planningStatus(colony).stream().anyMatch(line -> line.contains("1 with verified new output"))
                      && decisions.stream().anyMatch(line -> line.contains("Medical emergency cleared")))
                {
                    test.assertTrue(decisions.stream().filter(line -> line.contains("Medical emergency confirmed")).count() == 1
                        && decisions.stream().filter(line -> line.contains("Medical emergency cleared")).count() == 1,
                      "The dashboard journal must record one onset and recovery for the native medical emergency: " + decisions);
                    test.assertTrue(queued.containsAll(REMEDY) && carried.containsAll(REMEDY) && delivered.containsAll(REMEDY),
                      "Medical response did not produce both priority deliveries: queued=" + queued + ", carried=" + carried + ", delivered=" + delivered);
                    test.assertTrue(patients.stream().allMatch(patient -> admitted.contains(patient.getId())), "Native Hospital did not admit both patients");
                    test.assertTrue(REMEDY.stream().allMatch(item -> count(hospitalRack, item) == 0 && count(warehouse, item) == 0
                        && count(courier.getInventory(), item) == 0 && count(healer.getInventory(), item) == 0
                        && patients.stream().allMatch(patient -> count(patient.getInventory(), item) == 0)),
                      "Both patients did not consume the exact medicine stock supplied to the native Warehouse");
                    LOGGER.info("[MEDICAL FIXTURE] PASS: two patients admitted and recovered, two native Healer treatments, exactly two carrots and two potatoes consumed, Medical alert cleared");
                    test.succeed();
                    return;
                }
                test.assertTrue(age < MAX_WAIT,
                  "Medical workflow timed out: queued=" + queued + ", physically delivered=" + delivered + ", admitted=" + admitted
                    + ", treatments/recoveries=" + treatments + "/" + recoveries
                    + ", Medical ever active=" + medicalActive + ", recovered=" + medicalRecovered
                    + ", journal=" + decisions
                    + ", Courier=" + courier.getEntity().map(entity -> entity.blockPosition().toShortString())
                    + ", Healer=" + healer.getEntity().map(entity -> entity.blockPosition().toShortString())
                    + ", patients=" + patients.stream().map(patient -> patient.getEntity().map(entity -> entity.blockPosition().toShortString())).toList()
                    + ", patient files=" + hospital.getPatients().stream().map(patient -> patient.getId() + ":" + patient.getState()).toList());
                test.runAfterDelay(5, this::observe);
                finished = false;
            }
            finally
            {
                if (finished)
                {
                    cleanup(test, colony, startedAt, oldDayTime);
                }
            }
        }
    }

    private static void releasePatient(final ICitizenData data, final BlockPos wardEntrance)
    {
        final var entity = data.getEntity().orElseThrow();
        entity.setPos(wardEntrance.getX() + 0.5, wardEntrance.getY(), wardEntrance.getZ() + 0.5);
        entity.setNoAi(false);
    }

    private static void cleanup(final GameTestHelper test, final IColony colony, final long gameTime, final long dayTime)
    {
        final var level = test.getLevel();
        level.setDayTime(dayTime + level.getGameTime() - gameTime);
        IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String path)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path + "1.blueprint");
        tile.setSchematicCorners(pos.offset(-2, -1, -2), pos.offset(2, 2, 2));
        final IBuilding hut = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(hut != null, "Could not register " + path);
        hut.setBuildingLevel(1);
        hut.onUpgradeComplete(null, 1);
        return hut;
    }

    private static IItemHandler rack(final GameTestHelper test, final IBuilding owner)
    {
        final var world = test.getLevel();
        final BlockPos at = owner.getID().north();
        world.setBlockAndUpdate(at, ModBlocks.blockRack.defaultBlockState());
        owner.registerBlockPosition(world.getBlockState(at), at, world);
        return ((TileEntityRack) world.getBlockEntity(at)).getInventory();
    }

    private static void bed(final GameTestHelper test, final IBuilding hut, final BlockPos foot)
    {
        final var world = test.getLevel();
        final var state = Blocks.WHITE_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        world.setBlockAndUpdate(foot.north(), state.setValue(BedBlock.PART, BedPart.HEAD));
        world.setBlockAndUpdate(foot, state.setValue(BedBlock.PART, BedPart.FOOT));
        hut.registerBlockPosition(world.getBlockState(foot), foot, world);
    }

    private static ICitizenData citizen(final GameTestHelper test, final IColony colony, final IBuilding hut, final BlockPos spawn)
    {
        final var worker = colony.getCitizenManager().createAndRegisterCivilianData();
        worker.setSaturation(20);
        colony.getCitizenManager().spawnOrCreateCivilian(worker, test.getLevel(), List.of(spawn), true);
        test.assertTrue(worker.getEntity().isPresent(), "Could not spawn a native citizen");
        if (hut != null)
        {
            test.assertTrue(hut.getModule(WorkerBuildingModule.class).assignCitizen(worker), "Could not staff " + hut.getBuildingDisplayName());
        }
        return worker;
    }

    private static int count(final IItemHandler inventory, final Item item)
    {
        int amount = 0;
        for (int slot = 0; slot < inventory.getSlots(); slot++)
        {
            final ItemStack stack = inventory.getStackInSlot(slot);
            if (stack.is(item))
            {
                amount += stack.getCount();
            }
        }
        return amount;
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String name, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(name), value, "GameTest", false) == null, "Could not set " + name);
    }
}
