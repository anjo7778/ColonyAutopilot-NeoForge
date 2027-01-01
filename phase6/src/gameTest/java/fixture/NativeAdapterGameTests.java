// GPL-3.0. Machine endpoints and operation exist only in the disposable GameTest mod.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.api.AddonApi;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.UUID;

@GameTestHolder(ColonyGameTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class NativeAdapterGameTests
{
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ColonyGameTests.NAMESPACE);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ColonyGameTests.NAMESPACE);
    private static final DeferredBlock<PortBlock> PORT = BLOCKS.register("adapter_port", PortBlock::new);
    private static final DeferredHolder<BlockEntityType<?>, BlockEntityType<Port>> PORT_TILE = BLOCK_ENTITIES.register("adapter_port",
      () -> BlockEntityType.Builder.of(Port::new, PORT.get()).build(null));
    private static final ResourceLocation RECIPE = id("fixture_planks");
    private static final ResourceLocation LOG = ResourceLocation.parse("minecraft:oak_log");
    private static final ResourceLocation PLANK = ResourceLocation.parse("minecraft:oak_planks");

    static void registerPorts(final IEventBus bus)
    {
        BLOCKS.register(bus);
        BLOCK_ENTITIES.register(bus);
        bus.addListener((final RegisterCapabilitiesEvent event) -> event.registerBlockEntity(Capabilities.ItemHandler.BLOCK,
          PORT_TILE.get(), (port, facing) -> facing == Direction.UP ? port.items : null));
    }

    static List<AddonApi.AdapterCapability> adapters()
    {
        final var recipe = new AddonApi.AdapterRecipe(RECIPE, 1, 1, List.of(new AddonApi.RecipeCell(LOG)));
        return List.of(new AddonApi.AdapterCapability(id("cut_logs"), AddonApi.AdapterKind.PRODUCTION,
            PORT.getId(), Direction.UP, PORT.getId(), Direction.UP, recipe, 15),
          new AddonApi.AdapterCapability(id("transport"), AddonApi.AdapterKind.TRANSPORT,
            PORT.getId(), Direction.UP, PORT.getId(), Direction.UP, null, 10));
    }

    @GameTest(template = "colony", batch = "native_sdk_adapters", timeoutTicks = 4400)
    public static void physicalAdaptersConsumeNativeRecipeAndConserveTransportedItems(final GameTestHelper test)
    {
        final String pack = "Caledonia";
        if (StructurePacks.getStructurePack(pack) == null || test.getLevel().getRecipeManager().byKey(RECIPE).isEmpty())
        {
            test.runAfterDelay(10, () -> physicalAdaptersConsumeNativeRecipeAndConserveTransportedItems(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(4, 1, 4));
        final var player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("4d2ae79a-5b11-49c4-bd6e-48e094cb1c8a"), "TestAdapterOwner"));
        player.setPos(center.getX() + .5, center.getY(), center.getZ() + .5);
        final var manager = IColonyManager.getInstance();
        final var colony = manager.createColony(level, center, player, "Disposable physical adapter colony", pack);
        test.assertTrue(colony != null, "Could not create the disposable adapter colony");
        boolean scheduled = false;
        try
        {
            set(test, colony, "strategy.enabled", "true");
            set(test, colony, "strategy.mode", "auto");
            set(test, colony, "planning.emergencyManagement", "false");
            set(test, colony, "growth.enabled", "false");
            set(test, colony, "research.autoResearch", "false");
            set(test, colony, "production.enabled", "true");
            final Port source = port(test, center.east());
            final Port staging = port(test, center.east(2));
            final Port destination = port(test, center.east(3));
            source.items.setStackInSlot(0, new ItemStack(Items.OAK_LOG, 2));
            final var access = ColonyGameTests.researchAddon;
            test.assertTrue(access != null, "Missing test provider access");
            final var ref = new AddonApi.ColonyRef(colony.getDimension().location(), colony.getID());
            final var region = new AddonApi.Region(id("yard"), center.offset(1, -1, -1), center.offset(4, 2, 1));
            final var production = request(ref, "produce", AddonApi.AdapterKind.PRODUCTION, 4, source.getBlockPos(), staging.getBlockPos(), region);
            final var incompatible = request(ref, "invalid_batch", AddonApi.AdapterKind.PRODUCTION, 3, source.getBlockPos(), staging.getBlockPos(), region);
            final var transport = request(ref, "transport_output", AddonApi.AdapterKind.TRANSPORT, 4, staging.getBlockPos(), destination.getBlockPos(), region);
            test.assertTrue(access.submit(production).state() == AddonApi.State.REJECTED, "Registered adapter could operate before colonist consent");
            authorize(test, colony, player, "resources");
            test.assertTrue(access.submit(production).state() == AddonApi.State.REJECTED, "Region consent was not checked separately");
            authorize(test, colony, player, "regions");
            test.assertTrue(access.submit(production).state() == AddonApi.State.ACCEPTED
                && access.submit(incompatible).state() == AddonApi.State.ACCEPTED && access.submit(transport).state() == AddonApi.State.ACCEPTED,
              "The governor did not admit the three test requests");
            test.runAfterDelay(10, new Replay(test, colony, player, access, production, incompatible, transport, source, staging, destination)::tick);
            scheduled = true;
        }
        finally
        {
            if (!scheduled) { manager.deleteColonyByWorld(colony.getID(), false, level); }
        }
    }

    private static final class Replay
    {
        private final GameTestHelper test;
        private final IColony colony;
        private final ServerPlayer owner;
        private final AddonApi.Access access;
        private final AddonApi.Request production;
        private final AddonApi.Request incompatible;
        private final AddonApi.Request transport;
        private final Port source;
        private final Port staging;
        private final Port destination;
        private boolean crafted;
        private boolean transported;

        private Replay(final GameTestHelper test, final IColony colony, final ServerPlayer owner, final AddonApi.Access access,
          final AddonApi.Request production, final AddonApi.Request incompatible, final AddonApi.Request transport,
          final Port source, final Port staging, final Port destination)
        {
            this.test = test;
            this.colony = colony;
            this.owner = owner;
            this.access = access;
            this.production = production;
            this.incompatible = incompatible;
            this.transport = transport;
            this.source = source;
            this.staging = staging;
            this.destination = destination;
        }

        private void tick()
        {
            boolean next = false;
            try
            {
                colony.getPackageManager().getCloseSubscribers().add(owner);
                final var ref = production.colony();
                final var machine = access.status(ref, production.id());
                final var carrier = access.status(ref, transport.id());
                final var wrong = access.status(ref, incompatible.id());
                test.assertTrue(wrong.state() != AddonApi.State.STARTED && wrong.state() != AddonApi.State.COMPLETED,
                  "The production adapter invented a partial native recipe output: " + wrong);
                if (!crafted && access.activeAdapterWork(ref, production.id()).isPresent())
                {
                    set(test, colony, "strategy.mode", "paused");
                    test.assertTrue(access.activeAdapterWork(ref, production.id()).isEmpty(), "Paused colony still granted machine work");
                    set(test, colony, "strategy.mode", "auto");
                    test.assertTrue(access.activeAdapterWork(ref, production.id()).isPresent()
                        && access.activeAdapterWork(ref, transport.id()).isEmpty(), "Two physical jobs shared the active output port");
                    final var recipe = (CraftingRecipe) test.getLevel().getRecipeManager().byKey(RECIPE).orElseThrow().value();
                    final var held = source.items.extractItem(0, 1, true);
                    final var input = CraftingInput.of(1, 1, List.of(held));
                    test.assertTrue(recipe.matches(input, test.getLevel()), "Native recipe rejected the physically staged ingredient");
                    final var produced = recipe.assemble(input, test.getLevel().registryAccess());
                    test.assertTrue(source.items.extractItem(0, 1, false).getCount() == 1 && staging.items.insertItem(0, produced, false).isEmpty(),
                      "The test machine could not consume and stage the live recipe output");
                    crafted = true;
                }
                if (!transported && access.activeAdapterWork(ref, transport.id()).isPresent())
                {
                    test.assertTrue(machine.state() == AddonApi.State.COMPLETED, "The next job reused a port before physical production was verified");
                    final var shipment = staging.items.extractItem(0, 4, false);
                    test.assertTrue(shipment.getCount() == 4 && destination.items.insertItem(0, shipment, false).isEmpty(),
                      "The demo carrier did not move exactly four of the produced planks");
                    transported = true;
                }
                if (transported && carrier.state() == AddonApi.State.COMPLETED)
                {
                    test.assertTrue(wrong.state() == AddonApi.State.BLOCKED && source.items.getStackInSlot(0).getCount() == 1
                        && staging.items.getStackInSlot(0).isEmpty() && destination.items.getStackInSlot(0).getCount() == 4,
                      "Physical port conservation, native recipe guard or destination count failed");
                    test.assertTrue(access.submit(transport).state() == AddonApi.State.COMPLETED
                        && access.activeAdapterWork(ref, transport.id()).isEmpty(), "A completed stable ID could dispatch a duplicate shipment");
                    test.succeed();
                    return;
                }
                test.assertTrue(test.getTick() < 4000, "Physical adapters stalled: " + machine + " / " + carrier + " / " + wrong);
                test.runAfterDelay(10, this::tick);
                next = true;
            }
            finally
            {
                if (!next) { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, test.getLevel()); }
            }
        }
    }

    private static Port port(final GameTestHelper test, final BlockPos position)
    {
        test.getLevel().setBlockAndUpdate(position, PORT.get().defaultBlockState());
        test.assertTrue(test.getLevel().getBlockEntity(position) instanceof Port, "The registered physical port did not create its native block entity");
        return (Port) test.getLevel().getBlockEntity(position);
    }

    private static AddonApi.Request request(final AddonApi.ColonyRef ref, final String name, final AddonApi.AdapterKind kind, final int quantity,
      final BlockPos source, final BlockPos destination, final AddonApi.Region region)
    {
        return new AddonApi.Request(ref, id(name), 70,
          new AddonApi.AdapterWork(id(kind == AddonApi.AdapterKind.PRODUCTION ? "cut_logs" : "transport"), kind, PLANK, quantity, source, destination),
          region, List.of());
    }

    private static void set(final GameTestHelper test, final IColony colony, final String setting, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(setting), value, "GameTest", false) == null,
          "Could not set adapter fixture option " + setting);
    }

    private static void authorize(final GameTestHelper test, final IColony colony, final ServerPlayer owner, final String capability)
    {
        final var level = test.getLevel();
        final var source = level.getServer().createCommandSourceStack().withLevel(level).withEntity(owner).withPermission(0).withSource(CommandSource.NULL);
        try
        {
            test.assertTrue(level.getServer().getCommands().getDispatcher().execute(
              "colonyautopilot addons authorize " + ColonyGameTests.NAMESPACE + " " + capability + " " + colony.getID(), source) == 1,
              "Owner could not authorize " + capability);
        }
        catch (final CommandSyntaxException failure) { throw new IllegalStateException(failure); }
    }

    private static ResourceLocation id(final String value) { return ResourceLocation.fromNamespaceAndPath(ColonyGameTests.NAMESPACE, value); }

    private static final class PortBlock extends Block implements EntityBlock
    {
        private PortBlock() { super(BlockBehaviour.Properties.of().strength(2)); }
        @Override public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) { return new Port(pos, state); }
    }

    private static final class Port extends BlockEntity
    {
        private final ItemStackHandler items = new ItemStackHandler(4)
        {
            @Override protected void onContentsChanged(final int slot) { setChanged(); }
        };

        private Port(final BlockPos pos, final BlockState state) { super(PORT_TILE.get(), pos, state); }

        @Override protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries)
        {
            super.saveAdditional(tag, registries);
            tag.put("inventory", items.serializeNBT(registries));
        }

        @Override protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries)
        {
            super.loadAdditional(tag, registries);
            items.deserializeNBT(registries, tag.getCompound("inventory"));
        }
    }
}
