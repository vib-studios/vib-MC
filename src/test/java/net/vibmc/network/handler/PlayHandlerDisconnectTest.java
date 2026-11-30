package net.vibmc.network.handler;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.player.PlayerManager;
import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import net.vibmc.world.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Paths;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.Assertions;

import static java.util.Locale.ROOT;

class PlayHandlerDisconnectTest {
    @AfterEach
    void clearInstance() throws Exception {
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, null);
    }

    @Test
    void disconnectCleanupRunsWhenMainQueueIsSaturated() throws Exception {
        VibMC server = newServer();
        PlayerManager players = new PlayerManager(Paths.get("build/test-playerdata-disconnect"));
        World world = new World(1L, "disconnect-test");
        setField(server, "playerManager", players);
        setField(server, "automaticSaving", false);

        RecordingUser user = new RecordingUser();
        PacketEvents.getAPI().getProtocolManager().setUser(user.getChannel(), user);
        ServerPlayer player = new ServerPlayer(world, user, "Disconnecting", UUID.randomUUID());
        world.addEntity(player);
        injectOnlinePlayer(players, player);
        assertNotNull(players.getPlayer(player.getUuid()));
        assertTrue(world.getEntities().contains(player));

        Queue<Runnable> mainQueue = queue(server, "mainThreadTasks");
        AtomicInteger queued = counter(server, "queuedMainThreadTaskCount");
        for (int i = 0; i < 65536; i++) {
            mainQueue.add(() -> {});
        }
        queued.set(65536);
        setField(server, "tickThread", new Thread(() -> {}, "test-tick"));

        new PlayHandler(player).onDisconnect(player, "test");

        assertEquals(65537, queued.get(), "critical disconnect cleanup must bypass normal queue cap");
        assertEquals(1, queue(server, "criticalMainThreadTasks").size(), "critical cleanup should be queued");
        assertEquals(65536, queue(server, "mainThreadTasks").size(), "normal queue should remain saturated");

        Runnable cleanup = queue(server, "criticalMainThreadTasks").poll();
        queued.decrementAndGet();
        assertNotNull(cleanup);
        try {
            cleanup.run();
        } catch (Throwable t) {
            t.printStackTrace();
            fail("cleanup threw: " + t);
        }

        assertFalse(world.getEntities().contains(player), "player entity should be removed from world");
        assertNull(players.getPlayer(player.getUuid()), "player should be removed from PlayerManager");
        assertNull(PacketEvents.getAPI().getProtocolManager().getUser(user.getChannel()),
                "PacketEvents user should be removed after authoritative cleanup");
    }

    private static VibMC newServer() throws Exception {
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
        setField(server, "running", true);
        setField(server, "pluginsEnabled", false);
        setField(server, "automaticSaving", true);
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, server);
        return server;
    }

    private static void injectOnlinePlayer(PlayerManager players, ServerPlayer player) throws Exception {
        @SuppressWarnings("unchecked")
        Map<UUID, ServerPlayer> byUuid = (Map<UUID, ServerPlayer>) getField(players, "players");
        @SuppressWarnings("unchecked")
        Map<String, ServerPlayer> byName = (Map<String, ServerPlayer>) getField(players, "byName");
        byUuid.put(player.getUuid(), player);
        byName.put(player.getUsername().toLowerCase(ROOT), player);
    }

    @SuppressWarnings("unchecked")
    private static Queue<Runnable> queue(VibMC server, String name) throws Exception {
        return (Queue<Runnable>) getField(server, name);
    }

    private static AtomicInteger counter(VibMC server, String name) throws Exception {
        return (AtomicInteger) getField(server, name);
    }

    private static Object getField(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static final class RecordingUser extends User {
        RecordingUser() {
            super(new EmbeddedChannel(), ConnectionState.PLAY, null, new UserProfile(null, null));
        }
    }
}
