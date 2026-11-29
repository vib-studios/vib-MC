package net.vibmc.player;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTimeUpdate;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.inventory.Inventory;
import net.vibmc.inventory.WindowSession;
import net.vibmc.server.ServerConfig;
import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import net.vibmc.world.BlockEntities;
import net.vibmc.world.World;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import net.vibmc.world.Blocks;
import org.junit.jupiter.api.Assertions;

class PlayerManagerTransferTest {
    @TempDir
    Path playerData;

    @AfterEach
    void clearInstance() throws Exception {
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, null);
    }

    @Test
    void transferToNetherUsesSafeStandingPosition() throws Exception {
        stubServer();
        PlayerManager manager = new PlayerManager(playerData);

        World overworld = new World(1L, "world");
        World nether = new World(2L, "world_nether", new WorldStorage("world_nether"), WorldEnvironment.NETHER);
        RecordingUser user = new RecordingUser(new EmbeddedChannel(), ClientVersion.V_1_12_2, "Traveler");
        ServerPlayer player = new ServerPlayer(overworld, user, "Traveler", UUID.randomUUID());
        overworld.addEntity(player);

        manager.transferPlayer(player, nether);

        assertSame(nether, player.getWorld());
        assertEquals(8.5, player.getX(), 1e-6, "nether transfer should use fixed transfer column X");
        assertEquals(8.5, player.getZ(), 1e-6, "nether transfer should use fixed transfer column Z");

        int bx = (int) Math.floor(player.getX());
        int by = (int) Math.floor(player.getY());
        int bz = (int) Math.floor(player.getZ());
        assertTrue(by >= 1 && by < 255, "safe Y must be within world bounds");
        WrappedBlockState floor = nether.getBlockAt(bx, by - 1, bz);
        WrappedBlockState feet = nether.getBlockAt(bx, by, bz);
        WrappedBlockState head = nether.getBlockAt(bx, by + 1, bz);
        assertTrue(Blocks.inTag(feet, BlockTags.AIR), "feet block must be air at y=" + by + " got " + feet.getType().getName() + " floor=" + floor.getType().getName());
        assertTrue(Blocks.inTag(head, BlockTags.AIR), "head block must be air at y=" + (by + 1) + " got " + head.getType().getName());
        assertFalse(Blocks.inTag(floor, BlockTags.AIR), "floor must be solid");
        assertFalse((floor != null && floor.isFluid()), "floor must not be fluid");
        assertFalse(Blocks.isNamed(floor, "lava"), "floor must not be lava");
        assertFalse(Blocks.isNamed(nether.getBlockAt(bx, by, bz), "lava"), "feet must not be in lava");
        assertFalse(Blocks.isNamed(nether.getBlockAt(bx, by + 1, bz), "lava"), "head must not be in lava");
    }

    @Test
    void transferToEndArrivesOnObsidianPlatform() throws Exception {
        stubServer();
        PlayerManager manager = new PlayerManager(playerData);

        World overworld = new World(1L, "world");
        World end = new World(2L, "world_the_end", new WorldStorage("world_the_end"), WorldEnvironment.END);
        RecordingUser user = new RecordingUser(new EmbeddedChannel(), ClientVersion.V_1_12_2, "Traveler");
        ServerPlayer player = new ServerPlayer(overworld, user, "Traveler", UUID.randomUUID());
        overworld.addEntity(player);

        manager.transferPlayer(player, end);

        assertSame(end, player.getWorld());
        assertEquals(100.5, player.getX(), 1e-6, "end transfer should arrive at the obsidian platform center X");
        assertEquals(49.0, player.getY(), 1e-6, "end transfer should arrive on top of the obsidian platform");
        assertEquals(0.5, player.getZ(), 1e-6, "end transfer should arrive at the obsidian platform center Z");
        assertTrue(Blocks.isNamed(end.getBlockAt(100, 48, 0), "obsidian"), "end arrival should stand on obsidian platform");
        assertTrue(Blocks.inTag(end.getBlockAt(100, 49, 0), BlockTags.AIR), "end arrival feet must be clear");
        assertTrue(Blocks.inTag(end.getBlockAt(100, 50, 0), BlockTags.AIR), "end arrival head must be clear");
    }

    @Test
    void transferClosesWindowAndPreservesCarriedAndCraftingItems() throws Exception {
        stubServer();
        PlayerManager manager = new PlayerManager(playerData);

        World overworld = new World(1L, "world");
        World nether = new World(2L, "world_nether", new WorldStorage("world_nether"), WorldEnvironment.NETHER);
        RecordingUser user = new RecordingUser(new EmbeddedChannel(), ClientVersion.V_1_12_2, "Traveler");
        ServerPlayer player = new ServerPlayer(overworld, user, "Traveler", UUID.randomUUID());
        overworld.addEntity(player);

        Inventory chest = new Inventory("Chest", BlockEntities.CHEST_SIZE);
        chest.setSlot(0, stack(ItemTypes.APPLE, 5));
        WindowSession session = new WindowSession(3, WindowSession.Type.CHEST, chest, null,
                WindowSession.NO_BLOCK_POSITION);
        player.setOpenWindow(session);
        player.setCarriedItem(stack(ItemTypes.DIAMOND, 3));
        player.getCrafting().setSlot(0, stack(ItemTypes.OAK_PLANKS, 2));

        manager.transferPlayer(player, nether);

        assertNull(player.getOpenWindow(), "transfer must close open window before respawn");
        assertEquals(3, totalOf(player, ItemTypes.DIAMOND), "carried diamonds must not be lost");
        assertEquals(2, totalOf(player, ItemTypes.OAK_PLANKS), "crafting items must not be lost");
        assertSame(nether, player.getWorld());
        assertTrue(nether.getEntities().contains(player));
        assertFalse(overworld.getEntities().contains(player));
    }

    @Test
    void transferSendsDestinationWorldTime() throws Exception {
        stubServer();
        PlayerManager manager = new PlayerManager(playerData);

        World overworld = new World(1L, "world");
        overworld.setWorldTime(12345L);
        World nether = new World(2L, "world_nether", new WorldStorage("world_nether"), WorldEnvironment.NETHER);
        nether.setWorldTime(67890L);
        RecordingUser user = new RecordingUser(new EmbeddedChannel(), ClientVersion.V_1_12_2, "Traveler");
        ServerPlayer player = new ServerPlayer(overworld, user, "Traveler", UUID.randomUUID());
        overworld.addEntity(player);

        manager.transferPlayer(player, nether);

        boolean sentDestinationTime = user.sent.stream()
                .filter(WrapperPlayServerTimeUpdate.class::isInstance)
                .map(WrapperPlayServerTimeUpdate.class::cast)
                .anyMatch(packet -> packet.getWorldAge() == nether.getWorldTime()
                        && packet.getTimeOfDay() == nether.getDayTime());
        assertTrue(sentDestinationTime, "dimension transfer should send destination world time to client");
    }

    private static int totalOf(ServerPlayer player, ItemType type) {
        int total = 0;
        if (player.getCarriedItem() != null && !player.getCarriedItem().isEmpty()
                && player.getCarriedItem().getType() == type) {
            total += player.getCarriedItem().getAmount();
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getSlot(i);
            if (item != null && !item.isEmpty() && item.getType() == type) total += item.getAmount();
        }
        for (int i = 0; i < player.getCrafting().size(); i++) {
            ItemStack item = player.getCrafting().getSlot(i);
            if (item != null && !item.isEmpty() && item.getType() == type) total += item.getAmount();
        }
        return total;
    }

    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    private static VibMC stubServer() throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field unsafeField = unsafeClass.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Object unsafe = unsafeField.get(null);
        Method allocateInstance = unsafeClass.getMethod("allocateInstance", Class.class);
        VibMC server = (VibMC) allocateInstance.invoke(unsafe, VibMC.class);

        setField(server, "logger", new Logger("test", false));
        Path configPath = Files.createTempFile("vibmc-transfer-test-", ".properties");
        configPath.toFile().deleteOnExit();
        Files.write(configPath, new byte[0]);
        setField(server, "config", ServerConfig.load(configPath));
        setField(server, "mainThreadTasks", new ConcurrentLinkedQueue<Runnable>());
        setField(server, "criticalMainThreadTasks", new ConcurrentLinkedQueue<Runnable>());
        setField(server, "queuedMainThreadTaskCount", new AtomicInteger());

        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, server);
        return server;
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static final class RecordingUser extends User {
        private final List<PacketWrapper<?>> sent = new ArrayList<>();

        private RecordingUser(Object channel, ClientVersion version, String name) {
            super(channel, ConnectionState.PLAY, version, new UserProfile(UUID.randomUUID(), name));
        }

        @Override
        public void sendPacket(PacketWrapper<?> wrapper) {
            sent.add(wrapper);
        }
    }
}
