// GPL-3.0. Two actual JVMs reuse one funded native colony and its request datastore.
package fixture;

import com.backwards.colonyautopilot.CarpenterOutputReservations;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.StandardFactoryController;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.util.constant.NbtTagConstants;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.jobs.JobSawmill;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.UUID;

@GameTestHolder(CarpenterRestartGameTest.NAMESPACE)
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = "colonyautopilot_gametest")
public final class CarpenterRestartGameTest
{
    public static final String NAMESPACE = "colonyautopilot_carpenter_restart";
    public static final UUID OWNER = UUID.fromString("a8dd3443-2ba4-4c43-b9e5-4a5265d6d512");
    private static final UUID BOOT = UUID.randomUUID();
    private static final Path CHECKPOINT = Path.of("carpenter-restart-checkpoint.nbt");
    private static final Path SAVED_CLOCK = Path.of("carpenter-restart-level.dat");
    private static long restoredTime = -1;
    private static boolean holdCitizens = Files.exists(CHECKPOINT);
    private static long heldCitizenTicks;

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void freezeBoundary(final EntityTickEvent.Pre event)
    {
        if (holdCitizens && NAMESPACE.equals(System.getProperty("neoforge.enabledGameTestNamespaces"))
          && event.getEntity() instanceof AbstractEntityCitizen citizen && citizen.getCitizenData() != null)
        {
            // Permit the native initial registration tick, then hold before
            // native work can run. Citizens intentionally ignore vanilla NoAI.
            // This is a test-only boundary, never part of production behavior.
            heldCitizenTicks++;
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void restoreClock(final ServerStartedEvent event) throws Exception
    {
        if (!NAMESPACE.equals(System.getProperty("neoforge.enabledGameTestNamespaces")) || !Files.exists(CHECKPOINT)) { return; }
        // The driver copies the first process's actual level.dat before starting
        // this second GameTestServer, which otherwise resets the saved clock.
        final var data = NbtIo.readCompressed(SAVED_CLOCK, NbtAccounter.create(32L * 1024 * 1024)).getCompound("Data");
        if (!data.contains("Time") || !data.contains("DayTime")) { throw new IllegalStateException("Missing saved native clock"); }
        restoredTime = data.getLong("Time");
        final var world = event.getServer().getWorldData().overworldData();
        world.setGameTime(restoredTime);
        world.setDayTime(data.getLong("DayTime"));
        LogUtils.getLogger().info("[CARPENTER RESTART] restored actual level clock {} in JVM {}", restoredTime, BOOT);
    }

    @GameTest(template = "colony", timeoutTicks = 12000)
    public static void activeNativeOutputDeliverySurvivesAFullServerProcessRestart(final GameTestHelper test) throws Exception
    {
        if (!Files.exists(CHECKPOINT))
        {
            CarpenterPrerequisiteGameTest.prepareOutputRestart(test);
            return;
        }
        final var saved = NbtIo.readCompressed(CHECKPOINT, NbtAccounter.create(32L * 1024 * 1024));
        test.assertTrue(!saved.getUUID("boot").equals(BOOT), "Reload must run in a genuinely new JVM, not reconstruct entities in the same process");
        test.assertTrue(restoredTime >= saved.getLong("time") && test.getLevel().getGameTime() >= restoredTime,
          "Reload must preserve the native clock and request timeout history");
        final var level = test.getLevel();
        final var colony = IColonyManager.getInstance().getAllColonies().stream()
          .filter(c -> c.getWorld() == level && c.getID() == saved.getInt("colony")).findFirst().orElseThrow();
        test.assertTrue(colony.getPermissions().getOwner().equals(OWNER), "The saved colony owner must survive native permission loading");
        final var center = BlockPos.of(saved.getLong("center"));
        for (int x = (center.getX() - 32) >> 4; x <= (center.getX() + 32) >> 4; x++)
        {
            for (int z = (center.getZ() - 32) >> 4; z <= (center.getZ() + 32) >> 4; z++) { level.setChunkForced(x, z, true); }
        }
        final var owner = FakePlayerFactory.get(level, new GameProfile(OWNER, "CarpenterRestart"));
        owner.setInvulnerable(true);
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 3.5);
        level.addNewPlayer(owner);
        awaitNativeLoad(test, colony, owner, saved, 0);
    }

    static void checkpoint(final CarpenterPrerequisiteGameTest.Scene s) throws Exception
    {
        final var manager = s.colony.getRequestManager();
        final var parent = manager.getRequestForToken(s.parent);
        final var pickup = ((JobDeliveryman) s.courier.getJob()).getCurrentTask();
        s.test.assertTrue(parent != null && parent.getState() == RequestState.FOLLOWUP_IN_PROGRESS
          && parent.getRequest() instanceof PublicCrafting && pickup != null && pickup.getRequest() instanceof Pickup,
          "The shutdown checkpoint must contain the real original completed production and older active Pickup");
        final var deliveries = parent.getChildren().stream().map(manager::getRequestForToken)
          .filter(r -> r != null && r.getRequest() instanceof Delivery).toList();
        s.test.assertTrue(deliveries.size() == 1, "The finite eight-plank bill must have one original native output Delivery");
        final var delivery = deliveries.getFirst();
        s.test.assertTrue(CarpenterOutputReservations.pickupAllowance(s.mill, new ItemStack(Items.OAK_PLANKS, 8), 8) == 0,
          "The active original output reservation must exist before shutdown");
        s.test.assertTrue(countAll(s.colony, s.level, s.center, Items.OAK_PLANKS) == 8
          && count(s.hall.getItemHandlerCap(), Items.OAK_PLANKS) == 0
          && count(s.warehouse.getItemHandlerCap(), Items.OAK_PLANKS) == 0,
          "The native output must still be at its source before the original delivery resumes");

        // Freeze only native entity ticking at the process boundary. Jobs,
        // task queues, request graph, inventories and native saved data remain
        // untouched; the new process must restore all of them normally.
        holdCitizens = true;
        final var saved = new CompoundTag();
        saved.putUUID("boot", BOOT);
        saved.putLong("jvmStart", java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime());
        saved.putLong("time", s.level.getGameTime());
        saved.putInt("colony", s.colony.getID());
        saved.putLong("center", s.center.asLong());
        saved.putLong("mill", s.mill.getID().asLong());
        saved.putLong("hall", s.hall.getID().asLong());
        saved.putLong("warehouse", s.warehouse.getID().asLong());
        saved.putInt("carpenter", s.carpenter.getId());
        saved.putInt("courier", s.courier.getId());
        saved.putLong("courierWorkplace", s.courier.getWorkBuilding().getID().asLong());
        saved.putUUID("carpenterEntity", s.carpenter.getEntity().orElseThrow().getUUID());
        saved.putUUID("courierEntity", s.courier.getEntity().orElseThrow().getUUID());
        final var factory = StandardFactoryController.getInstance();
        saved.put("root", factory.serializeTag(s.level.registryAccess(), s.root));
        saved.put("parent", factory.serializeTag(s.level.registryAccess(), s.parent));
        saved.put("delivery", factory.serializeTag(s.level.registryAccess(), delivery.getId()));
        saved.put("pickup", factory.serializeTag(s.level.registryAccess(), pickup.getId()));
        saved.put("graph", graph(s.colony, s.level, s.root, pickup.getId()));
        saved.put("inventories", inventories(s.colony, s.level));
        saved.put("carpenterStore", s.originalJob.serializeNBT(s.level.registryAccess()).getCompound(NbtTagConstants.TAG_RS_DMANJOB_DATASTORE));
        saved.put("courierStore", ((JobDeliveryman) s.courier.getJob()).serializeNBT(s.level.registryAccess()).getCompound(NbtTagConstants.TAG_RS_DMANJOB_DATASTORE));
        saved.put("managerIds", managerIds(s.colony, s.level));
        saved.putInt("cobble", countAll(s.colony, s.level, s.center, Items.COBBLESTONE));
        saved.putInt("dirt", countAll(s.colony, s.level, s.center, Items.DIRT));
        NbtIo.writeCompressed(saved, CHECKPOINT);
        manager.markDirty();
        s.colony.markDirty();
        LogUtils.getLogger().info("[CARPENTER RESTART] PREPARED JVM={} root={} parent={} delivery={} oldPickup={} exact inventories and native datastore IDs recorded; normal server shutdown follows",
          BOOT, s.root, s.parent, delivery.getId(), pickup.getId());
        // Do not delete the colony or release its live native requests. The
        // GameTestServer completes normally, saves the actual world and exits.
        s.test.succeed();
    }

    private static void awaitNativeLoad(final GameTestHelper test, final IColony colony, final FakePlayer owner,
      final CompoundTag saved, final int polls)
    {
        final var level = test.getLevel();
        colony.getPackageManager().getCloseSubscribers().add(owner);
        final var carpenter = citizen(colony, saved.getInt("carpenter"));
        final var courier = citizen(colony, saved.getInt("courier"));
        if (carpenter.getEntity().isEmpty() || courier.getEntity().isEmpty()
          || !level.isPositionEntityTicking(BlockPos.of(saved.getLong("center"))))
        {
            test.assertTrue(polls < 1200, "The original saved citizen entities must load without recreating the colony or jobs");
            test.runAfterDelay(1, () -> awaitNativeLoad(test, colony, owner, saved, polls + 1));
            return;
        }
        test.assertTrue(carpenter.getJob() instanceof JobSawmill && courier.getJob() instanceof JobDeliveryman,
          "Native Carpenter and Courier professions must survive process restart");
        test.assertTrue(carpenter.getWorkBuilding().getID().asLong() == saved.getLong("mill")
          && courier.getWorkBuilding().getID().asLong() == saved.getLong("courierWorkplace"), "The original workplaces must remain assigned");
        test.assertTrue(carpenter.getEntity().orElseThrow().getUUID().equals(saved.getUUID("carpenterEntity"))
          && courier.getEntity().orElseThrow().getUUID().equals(saved.getUUID("courierEntity")), "Reload must retain both original citizen entity UUIDs");
        if (heldCitizenTicks == 0)
        {
            test.runAfterDelay(1, () -> awaitNativeLoad(test, colony, owner, saved, polls + 1));
            return;
        }
        test.assertTrue(holdCitizens, "The test-only entity tick boundary must hold work until identity and inventory verification");
        final var root = token(level, saved, "root");
        final var pickup = token(level, saved, "pickup");
        test.assertTrue(samePersistentData(graph(colony, level, root, pickup), saved.getCompound("graph")),
          "Native loading must retain the exact original root, production, Delivery and Pickup graph with their request contents");
        test.assertTrue(inventories(colony, level).equals(saved.getCompound("inventories")),
          "Every physical citizen and rack stack must survive the process boundary exactly");
        test.assertTrue(samePersistentData(managerIds(colony, level), saved.getCompound("managerIds")), "The native request-manager datastore identities must persist");
        test.assertTrue(samePersistentData(((JobSawmill) carpenter.getJob()).serializeNBT(level.registryAccess()).getCompound(NbtTagConstants.TAG_RS_DMANJOB_DATASTORE), saved.getCompound("carpenterStore"))
          && samePersistentData(((JobDeliveryman) courier.getJob()).serializeNBT(level.registryAccess()).getCompound(NbtTagConstants.TAG_RS_DMANJOB_DATASTORE), saved.getCompound("courierStore")),
          "Both native job datastore tokens must survive; the fixture may not reconstruct their task queues");
        test.assertTrue(((JobDeliveryman) courier.getJob()).getCurrentTask() != null
          && ((JobDeliveryman) courier.getJob()).getCurrentTask().getId().equals(pickup), "The same older native Pickup must remain the current task");
        final var mill = colony.getServerBuildingManager().getBuilding(BlockPos.of(saved.getLong("mill")));
        test.assertTrue(CarpenterOutputReservations.pickupAllowance(mill, new ItemStack(Items.OAK_PLANKS, 8), 8) == 0,
          "The original active native Delivery must reserve its source output after full request-manager reload");
        LogUtils.getLogger().info("[CARPENTER RESTART] RELOADED JVM={} previousJVM={} exact original graph, job/datastore tokens, entity UUIDs and every inventory matched; {} citizen ticks held at verification boundary",
          BOOT, saved.getUUID("boot"), heldCitizenTicks);
        holdCitizens = false;
        observe(new Reloaded(test, colony, owner, saved, carpenter, courier, mill));
    }

    private static final class Reloaded
    {
        final GameTestHelper test; final IColony colony; final FakePlayer owner; final CompoundTag saved;
        final ICitizenData carpenter, courier; final IBuilding mill; final long began;
        boolean originalDeliveryObserved, outputCarried; long delivered;
        Reloaded(GameTestHelper test, IColony colony, FakePlayer owner, CompoundTag saved, ICitizenData carpenter, ICitizenData courier, IBuilding mill)
        { this.test=test;this.colony=colony;this.owner=owner;this.saved=saved;this.carpenter=carpenter;this.courier=courier;this.mill=mill;this.began=test.getLevel().getGameTime(); }
    }

    private static void observe(final Reloaded r)
    {
        final var level = r.test.getLevel();
        level.setDayTime(2400); // Same daytime isolation as the original funded Carpenter fixture.
        r.colony.getPackageManager().getCloseSubscribers().add(r.owner);
        final var manager = r.colony.getRequestManager();
        final var originalDelivery = token(level, r.saved, "delivery");
        final var current = ((JobDeliveryman) r.courier.getJob()).getCurrentTask();
        if (current != null && current.getId().equals(originalDelivery)) { r.originalDeliveryObserved=true; }
        if (count(r.courier.getInventory(), Items.OAK_PLANKS) > 0) { r.outputCarried=true; }
        final var center = BlockPos.of(r.saved.getLong("center"));
        final var hall = r.colony.getServerBuildingManager().getBuilding(BlockPos.of(r.saved.getLong("hall")));
        final var warehouse = r.colony.getServerBuildingManager().getBuilding(BlockPos.of(r.saved.getLong("warehouse")));
        r.test.assertTrue(countAll(r.colony, level, center, Items.OAK_LOG) == 0
          && countAll(r.colony, level, center, Items.ACACIA_LOG) == 0 && countAll(r.colony, level, center, Items.OAK_PLANKS) == 8,
          "Restart may not repay the finished recipe, create another output or lose its original eight planks");
        r.test.assertTrue(count(warehouse.getItemHandlerCap(), Items.OAK_PLANKS) == 0,
          "The restored older Pickup may not sweep the original Delivery's output to Warehouse");
        r.test.assertTrue(r.carpenter.getJob() instanceof JobSawmill && r.courier.getJob() instanceof JobDeliveryman
          && r.carpenter.getWorkBuilding() == r.mill, "Restart delivery must preserve the original native jobs");
        if (count(hall.getItemHandlerCap(), Items.OAK_PLANKS) == 8)
        {
            if (r.delivered == 0) { r.delivered=level.getGameTime(); }
            if (level.getGameTime() - r.delivered >= 100)
            {
                r.test.assertTrue(r.originalDeliveryObserved && r.outputCarried, "The same original native Delivery must physically carry the saved output");
                r.test.assertTrue(manager.getRequestForToken(token(level, r.saved, "root")) == null
                  && manager.getRequestForToken(token(level, r.saved, "parent")) == null
                  && manager.getRequestForToken(originalDelivery) == null,
                  "Native successful completion must retire the original root, production and Delivery without replacement");
                r.test.assertTrue(countAll(r.colony, level, center, Items.COBBLESTONE) == r.saved.getInt("cobble")
                  && countAll(r.colony, level, center, Items.DIRT) == r.saved.getInt("dirt"), "All unrelated real storage blockers must also be conserved");
                r.test.assertTrue(CarpenterOutputReservations.pickupAllowance(r.mill, new ItemStack(Items.OAK_PLANKS, 8), 8) == 8,
                  "Completed native delivery must release its reservation after restart");
                final var result = new CompoundTag(); result.putUUID("boot", BOOT);result.putUUID("previousBoot", r.saved.getUUID("boot"));
                result.putLong("completed", level.getGameTime());result.putInt("hallPlanks", 8);result.putInt("warehousePlanks", 0);
                try { NbtIo.writeCompressed(result, Path.of("carpenter-restart-completed.nbt")); } catch (java.io.IOException failure) { throw new IllegalStateException(failure); }
                LogUtils.getLogger().info("[CARPENTER RESTART] PASS second JVM={} original delivery={} Hall8 Warehouse0 wood8 cobble={} dirt={} unchanged; native original request graph completed",
                  BOOT, originalDelivery, r.saved.getInt("cobble"), r.saved.getInt("dirt"));
                r.test.succeed(); return;
            }
        }
        r.test.assertTrue(level.getGameTime() - r.began < 8000, "The original native Delivery stalled after genuine server-process restart");
        r.test.runAfterDelay(1, () -> observe(r));
    }

    private static ICitizenData citizen(final IColony colony, final int id)
    { return colony.getCitizenManager().getCitizens().stream().filter(c -> c.getId() == id).findFirst().orElseThrow(); }

    private static IToken<?> token(final ServerLevel level, final CompoundTag saved, final String key)
    { return StandardFactoryController.getInstance().deserializeTag(level.registryAccess(), saved.getCompound(key)); }

    private static CompoundTag graph(final IColony colony, final ServerLevel level, final IToken<?> root, final IToken<?> pickup)
    {
        final var result = new CompoundTag(); final var pending = new ArrayDeque<IToken<?>>(); final var seen = new HashSet<IToken<?>>();
        pending.add(root);pending.add(pickup);
        while (!pending.isEmpty())
        {
            final var id = pending.removeFirst(); if (!seen.add(id)) { continue; }
            final var request = colony.getRequestManager().getRequestForToken(id);
            if (request == null) { throw new IllegalStateException("Missing original request " + id); }
            result.put(id.getIdentifier().toString(), StandardFactoryController.getInstance().serializeTag(level.registryAccess(), request));
            pending.addAll(request.getChildren());
        }
        return result;
    }

    private static CompoundTag managerIds(final IColony colony, final ServerLevel level)
    {
        final var all = colony.getRequestManager().serializeNBT(level.registryAccess()); final var ids = new CompoundTag();
        for (final var key : all.getAllKeys()) { if (key.endsWith("Id")) { ids.put(key, all.get(key).copy()); } }
        return ids;
    }

    private static boolean samePersistentData(final Tag before, final Tag after)
    { return canonicalTokens(before).equals(canonicalTokens(after)); }

    private static Tag canonicalTokens(final Tag raw)
    {
        if (raw instanceof CompoundTag compound)
        {
            final var data = compound.getCompound("Data");
            // Native output-factory selection uses a HashSet. Its standard,
            // initialized and random-seeded factories (IDs 0/1/2) all inherit
            // AbstractTokenFactory's identical UUID serializer/deserializer.
            // Preserve the exact UUID bits; normalize only that interchangeable
            // wrapper, never request types, states, amounts, links or locations.
            if (compound.getAllKeys().equals(java.util.Set.of("NType", "Data"))
              && compound.getShort("NType") >= 0 && compound.getShort("NType") <= 2
              && data.getAllKeys().equals(java.util.Set.of("Id_MSB", "Id_LSB")))
            {
                final var token = new CompoundTag();
                token.putUUID("nativeToken", new UUID(data.getLong("Id_MSB"), data.getLong("Id_LSB")));
                return token;
            }
            final var result = new CompoundTag();
            for (final var key : compound.getAllKeys()) { result.put(key, canonicalTokens(compound.get(key))); }
            return result;
        }
        if (raw instanceof ListTag list)
        {
            final var result = new ListTag();
            for (final var entry : list) { result.add(canonicalTokens(entry)); }
            return result;
        }
        return raw.copy();
    }

    private static CompoundTag inventories(final IColony colony, final ServerLevel level)
    {
        final var result = new CompoundTag(); final var seen = new HashSet<BlockPos>();
        for (final var citizen : colony.getCitizenManager().getCitizens()) { result.put("citizen/" + citizen.getId(), inventory(level, citizen.getInventory())); }
        for (final var building : colony.getServerBuildingManager().getBuildings().values())
        {
            for (final var pos : java.util.stream.Stream.concat(java.util.stream.Stream.of(building.getID()), building.getContainers().stream()).toList())
            { if (seen.add(pos) && level.getBlockEntity(pos) instanceof TileEntityRack rack) { result.put("rack/" + pos.asLong(), inventory(level, rack.getInventory())); } }
        }
        return result;
    }

    private static ListTag inventory(final ServerLevel level, final IItemHandler inventory)
    {
        final var stacks = new ListTag();
        for (int slot = 0; slot < inventory.getSlots(); slot++)
        { final var item = new CompoundTag();item.putInt("slot", slot);if (!inventory.getStackInSlot(slot).isEmpty()) { item.put("stack", inventory.getStackInSlot(slot).save(level.registryAccess())); } stacks.add(item); }
        return stacks;
    }

    private static int count(final IItemHandler inventory, final Item item)
    { int count=0;for(int slot=0;slot<inventory.getSlots();slot++){final var stack=inventory.getStackInSlot(slot);if(stack.is(item)){count+=stack.getCount();}}return count; }

    private static int countAll(final IColony colony, final ServerLevel level, final BlockPos center, final Item item)
    {
        int total=colony.getCitizenManager().getCitizens().stream().mapToInt(c -> count(c.getInventory(),item)).sum();
        final var seen=new HashSet<BlockPos>();
        for(final var building:colony.getServerBuildingManager().getBuildings().values())
        {
            for(final var pos:java.util.stream.Stream.concat(java.util.stream.Stream.of(building.getID()),building.getContainers().stream()).toList())
            { if(seen.add(pos) && level.getBlockEntity(pos) instanceof TileEntityRack rack){total+=count(rack.getInventory(),item);} }
        }
        total+=level.getEntitiesOfClass(ItemEntity.class,new AABB(center).inflate(32),e -> e.isAlive() && e.getItem().is(item)).stream().mapToInt(e -> e.getItem().getCount()).sum();
        return total;
    }
}
