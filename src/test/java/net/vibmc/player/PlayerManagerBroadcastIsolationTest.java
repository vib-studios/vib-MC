package net.vibmc.player;

import static java.util.Locale.ROOT;
import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import io.netty.channel.embedded.EmbeddedChannel;
import net.kyori.adventure.text.Component;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import net.vibmc.world.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Assertions;

class PlayerManagerBroadcastIsolationTest {
    @TempDir
    Path playerData;

    @AfterEach
    void clearInstance() throws Exception {
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, null);
    }

    @Test
    void broadcastBlockChangeContinuesWhenOneRecipientFails() throws Exception {
        stubServer();
        PlayerManager manager = new PlayerManager(playerData);
        World world = new World(1L, "world");

        RecordingUser badUser = new RecordingUser("Bad", true);
        RecordingUser goodUser = new RecordingUser("Good", false);
        ServerPlayer bad = new ServerPlayer(world, badUser, "Bad", UUID.randomUUID());
        ServerPlayer good = new ServerPlayer(world, goodUser, "Good", UUID.randomUUID());
        putPlayer(manager, bad);
        putPlayer(manager, good);

        WrappedBlockState state = WrappedBlockState.getDefaultState(StateTypes.STONE);
        assertDoesNotThrow(() -> manager.broadcastBlockChange(world, 1, 64, 2, state));

        assertTrue(badUser.sendAttempts.get() > 0, "bad recipient should be attempted");
        assertFalse(goodUser.sent.isEmpty(), "good recipient should still receive block change");
    }

    @Test
    void broadcastWorldTimeContinuesWhenOneRecipientFails() throws Exception {
        stubServer();
        PlayerManager manager = new PlayerManager(playerData);
        World world = new World(2L, "world");

        RecordingUser badUser = new RecordingUser("Bad", true);
        RecordingUser goodUser = new RecordingUser("Good", false);
        ServerPlayer bad = new ServerPlayer(world, badUser, "Bad", UUID.randomUUID());
        ServerPlayer good = new ServerPlayer(world, goodUser, "Good", UUID.randomUUID());
        putPlayer(manager, bad);
        putPlayer(manager, good);

        assertDoesNotThrow(() -> manager.broadcastWorldTime(world));

        assertTrue(badUser.sendAttempts.get() > 0, "bad recipient should be attempted");
        assertFalse(goodUser.sent.isEmpty(), "good recipient should still receive time update");
    }

    @Test
    void broadcastWeatherContinuesWhenOneRecipientFails() throws Exception {
        stubServer();
        PlayerManager manager = new PlayerManager(playerData);
        World world = new World(3L, "world");

        RecordingUser badUser = new RecordingUser("Bad", true);
        RecordingUser goodUser = new RecordingUser("Good", false);
        ServerPlayer bad = new ServerPlayer(world, badUser, "Bad", UUID.randomUUID());
        ServerPlayer good = new ServerPlayer(world, goodUser, "Good", UUID.randomUUID());
        putPlayer(manager, bad);
        putPlayer(manager, good);

        assertDoesNotThrow(() -> manager.broadcastWeather(world, "rain"));

        assertTrue(badUser.sendAttempts.get() > 0, "bad recipient should be attempted");
        assertFalse(goodUser.sent.isEmpty(), "good recipient should still receive weather packets");
    }

    @Test
    void broadcastMessageContinuesWhenOneRecipientFails() throws Exception {
        stubServer();
        PlayerManager manager = new PlayerManager(playerData);

        RecordingUser badUser = new RecordingUser("Bad", true);
        RecordingUser goodUser = new RecordingUser("Good", false);
        ServerPlayer bad = new ServerPlayer(new World(4L, "world"), badUser, "Bad", UUID.randomUUID());
        ServerPlayer good = new ServerPlayer(new World(4L, "world"), goodUser, "Good", UUID.randomUUID());
        putPlayer(manager, bad);
        putPlayer(manager, good);

        assertDoesNotThrow(() -> manager.broadcastMessage("{\"text\":\"hello\"}"));

        assertTrue(badUser.messageAttempts.get() > 0, "bad recipient should be attempted");
        assertEquals(1, goodUser.messages.size(), "good recipient should still receive message");
    }

    @Test
    void broadcastMessageExcludeContinuesWhenOneRecipientFails() throws Exception {
        stubServer();
        PlayerManager manager = new PlayerManager(playerData);
        World world = new World(5L, "world");

        RecordingUser badUser = new RecordingUser("Bad", true);
        RecordingUser goodUser = new RecordingUser("Good", false);
        RecordingUser senderUser = new RecordingUser("Sender", false);
        ServerPlayer bad = new ServerPlayer(world, badUser, "Bad", UUID.randomUUID());
        ServerPlayer good = new ServerPlayer(world, goodUser, "Good", UUID.randomUUID());
        ServerPlayer sender = new ServerPlayer(world, senderUser, "Sender", UUID.randomUUID());
        putPlayer(manager, bad);
        putPlayer(manager, good);
        putPlayer(manager, sender);

        assertDoesNotThrow(() -> manager.broadcastMessage("{\"text\":\"hello\"}", sender));

        assertTrue(badUser.messageAttempts.get() > 0, "bad recipient should be attempted");
        assertEquals(1, goodUser.messages.size(), "good recipient should still receive message");
        assertTrue(senderUser.messages.isEmpty(), "excluded sender should not receive message");
    }

    @SuppressWarnings("unchecked")
    private static void putPlayer(PlayerManager manager, ServerPlayer player) throws Exception {
        Field playersField = PlayerManager.class.getDeclaredField("players");
        playersField.setAccessible(true);
        ((Map<UUID, ServerPlayer>) playersField.get(manager)).put(player.getUuid(), player);
        Field byNameField = PlayerManager.class.getDeclaredField("byName");
        byNameField.setAccessible(true);
        ((Map<String, ServerPlayer>) byNameField.get(manager))
                .put(player.getUsername().toLowerCase(ROOT), player);
    }

    private static VibMC stubServer() throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field unsafeField = unsafeClass.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Object unsafe = unsafeField.get(null);
        Method allocateInstance = unsafeClass.getMethod("allocateInstance", Class.class);
        VibMC server = (VibMC) allocateInstance.invoke(unsafe, VibMC.class);

        setField(server, "logger", new Logger("test", false));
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
        private final CopyOnWriteArrayList<PacketWrapper<?>> sent = new CopyOnWriteArrayList<>();
        private final CopyOnWriteArrayList<String> messages = new CopyOnWriteArrayList<>();
        private final AtomicInteger sendAttempts = new AtomicInteger();
        private final AtomicInteger messageAttempts = new AtomicInteger();
        private final boolean fail;

        private RecordingUser(String name, boolean fail) {
            super(new EmbeddedChannel(), ConnectionState.PLAY, ClientVersion.V_1_12_2,
                    new UserProfile(UUID.randomUUID(), name));
            this.fail = fail;
        }

        @Override
        public void sendPacket(PacketWrapper<?> wrapper) {
            sendAttempts.incrementAndGet();
            if (fail) {
                throw new RuntimeException("synthetic send failure for " + getName());
            }
            sent.add(wrapper);
        }

        @Override
        public void sendMessage(String message) {
            messageAttempts.incrementAndGet();
            if (fail) {
                throw new RuntimeException("synthetic message failure for " + getName());
            }
            messages.add(message);
        }

        @Override
        public void sendMessage(Component component) {
            // ServerPlayer.sendMessage(String) parses the JSON into a Component and calls this
            // overload, so failures have to be injected here as well as on the String overload.
            messageAttempts.incrementAndGet();
            if (fail) {
                throw new RuntimeException("synthetic message failure for " + getName());
            }
            messages.add(component == null ? "" : component.toString());
        }
    }
}
