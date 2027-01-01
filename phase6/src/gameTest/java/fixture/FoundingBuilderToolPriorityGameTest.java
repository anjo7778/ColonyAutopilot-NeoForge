// Colony Autopilot - GPL-3.0
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.google.common.reflect.TypeToken;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Finite, synchronous native allocation controls. The fixture supplies one axe
 * and two citizens; it does not establish crafting, physical delivery or a
 * successful Town Hall-only start. No production result or request is injected.
 */
@GameTestHolder("colonyautopilot_builder_tool_priority")
@PrefixGameTestTemplate(false)
public final class FoundingBuilderToolPriorityGameTest {
    private static final String PARCEL = "colonyautopilot:first_builder_parcel";

    @GameTest(template = "colony", batch = "builder_requested_tool_priority", timeoutTicks = 4200)
    public static void blockedFirstBuilderReceivesTheOnlyAxeBeforeHelperEquipment(GameTestHelper test) throws Exception {
        prepare(test, true);
    }

    @GameTest(template = "colony", batch = "builder_unrequested_helper_tool", timeoutTicks = 4200)
    public static void unrequestedAxeCanStillEquipAFoundingHelper(GameTestHelper test) throws Exception {
        prepare(test, false);
    }

    private static void prepare(GameTestHelper test, boolean requested) {
        var at = test.absolutePos(new BlockPos(requested ? 351040 : 352064, 80, 16));
        NativeFixtureReady.run(test, at, () -> {
            try { run(test, requested, at); }
            catch (Exception failure) { throw new IllegalStateException(failure); }
        });
    }

    private static void run(GameTestHelper test, boolean requested, BlockPos at) throws Exception {
        if (StructurePacks.getStructurePack("Caledonia") == null) {
            test.runAfterDelay(5, () -> {
                try { run(test, requested, at); }
                catch (Exception failure) { throw new IllegalStateException(failure); }
            });
            return;
        }
        var level = test.getLevel();
        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "BuilderAxePriority"));
        var manager = IColonyManager.getInstance();
        var colony = manager.createColony(level, at, owner, "First Builder tool allocation", "Caledonia");
        test.assertTrue(colony != null, "The native fixture colony must register");
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test, (Colony) colony, at);
            for (var setting : Map.of("planning.realisticProgression", "true", "planning.hutProcurement", "true",
                "growth.enabled", "true", "strategy.mode", "auto", "strategy.allowSpending", "true",
                "providence.enabled", "false").entrySet()) {
                test.assertTrue(ColonySettings.set(colony, ColonySettings.key(setting.getKey()), setting.getValue(),
                    "GameTest", false) == null, "Cannot configure actual supply policy: " + setting.getKey());
            }
            var hall = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall,
                at, "fundamentals/townhall", 0);
            var arrivals = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (arrivals.getValue()) { arrivals.trigger(); }
            var builder = (BuildingBuilder) NativeStrategicGovernorGameTests.hut(test, colony,
                ModBlocks.blockHutBuilder, at.east(8), "fundamentals/builder", 0);
            NativeStrategicGovernorGameTests.staff(test, colony, builder,
                builder.getModule(WorkerBuildingModule.class), builder.getID().south(2));
            var worker = builder.getAllAssignedCitizen().iterator().next();
            var workerEntity = worker.getEntity().orElseThrow();
            clear(worker.getInventory());
            var originalJob = worker.getJob();
            test.assertTrue(originalJob != null && builder.getBuildingLevel() == 0,
                "A real native worker must be employed by the unbuilt first Builder");
            var order = WorkOrderBuilding.create(WorkOrderType.BUILD, builder);
            colony.getWorkManager().addWorkOrder(order, true);
            order.setClaimedBy(builder.getID());
            builder.setWorkOrder(order);
            builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.OAK_LOG), 1);
            var builderRack = (TileEntityRack) level.getBlockEntity(builder.getID());
            clear(builderRack.getInventory());

            var helper = citizen(test, colony, at.south(2));
            var actor = helper.getEntity().orElseThrow();
            // Declared initial pose is inside actual Hall interaction reach. No
            // movement is bypassed during the single synchronous decision below.
            actor.setPos(Vec3.atBottomCenterOf(at.south(2)));
            clear(helper.getInventory());
            var rack = (TileEntityRack) level.getBlockEntity(hall.getID());
            clear(rack.getInventory());
            var axe = new ItemStack(Items.WOODEN_AXE);
            rack.getInventory().setStackInSlot(0, axe.copy());

            var tool = new Tool(ModEquipmentTypes.axe.get(), 0, 1);
            var token = requested ? builder.createRequest(worker, tool, false) : null;
            var request = token == null ? null : colony.getRequestManager().getRequestForToken(token);
            test.assertTrue(!requested || request != null && tool.matches(axe)
                && builder.getOpenRequestsOfType(worker.getId(), TypeToken.of(Tool.class)).stream()
                    .anyMatch(candidate -> candidate.getId().equals(token))
                && (boolean) method("ToolIncidents", "blocking", ICitizenData.class,
                    com.minecolonies.api.colony.requestsystem.request.IRequest.class).invoke(null, worker, request)
                && (boolean) method("ColonyLogistics", "isOpen", RequestState.class).invoke(null, request.getState()),
                "The requested control must contain a real open blocking native axe request");
            test.assertTrue(helper.getJob() == null && helper.getWorkBuilding() == null
                && (boolean) method("HutRecipeProcurement", "inReach", ServerLevel.class,
                    AbstractEntityCitizen.class, BlockPos.class).invoke(null, level, actor, hall.getID())
                && count(rack.getInventory(), Items.WOODEN_AXE) == 1
                && count(helper.getInventory(), Items.WOODEN_AXE) == 0
                && count(worker.getInventory(), Items.WOODEN_AXE) == 0,
                "The available helper must be in actual reach of one unreserved physical Hall axe");
            var result = method("HutRecipeProcurement", "supplyFirstBuilder", IColony.class, ServerLevel.class)
                .invoke(null, colony, level);
            var parcel = actor.getPersistentData().getCompound(PARCEL);
            LogUtils.getLogger().info("BUILDER TOOL PRIORITY requested={} result={} parcel={} hallAxes={} helperAxes={} workerAxes={}",
                requested, result, parcel, count(rack.getInventory(), Items.WOODEN_AXE),
                count(helper.getInventory(), Items.WOODEN_AXE), count(worker.getInventory(), Items.WOODEN_AXE));
            test.assertTrue(count(rack.getInventory(), Items.WOODEN_AXE) == 0
                && count(helper.getInventory(), Items.WOODEN_AXE) == 1
                && count(worker.getInventory(), Items.WOODEN_AXE) == 0
                && count(builderRack.getInventory(), Items.WOODEN_AXE) == 0,
                "Allocation must withdraw exactly the supplied axe into the actual helper inventory: " + result);
            test.assertTrue(builder.getWorkOrder() == order && colony.getWorkManager().getWorkOrder(order.getID()) == order
                && worker.getJob() == originalJob && worker.getEntity().orElseThrow() == workerEntity
                && helper.getEntity().orElseThrow() == actor && helper.getJob() == null,
                "Tool allocation must preserve the original native order, identities and jobs");
            if (requested) {
                var carried = ItemStack.parseOptional(level.registryAccess(), parcel.getCompound("stack"));
                test.assertTrue(actor.getPersistentData().contains(PARCEL)
                    && parcel.getLong("destination") == builder.getID().asLong()
                    && parcel.contains("order") && parcel.getInt("order") == order.getID()
                    && ItemStack.matches(axe, carried),
                    "The sole requested axe must be bound to the blocked Builder before helper equipment; result="
                        + result + " parcel=" + parcel);
                test.assertTrue(colony.getRequestManager().getRequestForToken(token) == request
                    && (boolean) method("ColonyLogistics", "isOpen", RequestState.class).invoke(null, request.getState()),
                    "Picking up a parcel must not prematurely fulfill the native request before delivery");
            } else {
                test.assertTrue(!actor.getPersistentData().contains(PARCEL),
                    "Without a blocking axe request the same axe remains available as the helper's own equipment");
            }
            test.succeed();
        } finally {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static ICitizenData citizen(GameTestHelper test, IColony colony, BlockPos at) {
        var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, test.getLevel(), List.of(at), true);
        test.assertTrue(citizen.getEntity().isPresent(), "The native helper must spawn on the declared ground");
        citizen.setSaturation(20);
        return citizen;
    }

    private static void clear(net.neoforged.neoforge.items.IItemHandlerModifiable inventory) {
        for (int slot = 0; slot < inventory.getSlots(); slot++) { inventory.setStackInSlot(slot, ItemStack.EMPTY); }
    }

    private static int count(IItemHandler inventory, net.minecraft.world.item.Item item) {
        int count = 0;
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            var stack = inventory.getStackInSlot(slot);
            if (stack.is(item)) { count += stack.getCount(); }
        }
        return count;
    }

    private static Method method(String name, String member, Class<?>... arguments) throws Exception {
        var method = Class.forName("com.backwards.colonyautopilot." + name).getDeclaredMethod(member, arguments);
        method.setAccessible(true);
        return method;
    }
}
