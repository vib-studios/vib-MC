package net.vibmc.player;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import static java.nio.charset.StandardCharsets.UTF_8;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo.PlayerData;
import static com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo.Action.REMOVE_PLAYER;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Assertions;

class PlayerManagerLoginRaceTest {

    private Object previousInstance;

    @AfterEach
    void restoreVibmc() throws Exception {
        if (previousInstance != null || getInstanceField().get(null) != null) {
            getInstanceField().set(null, previousInstance);
        }
    }

    private static final class ThrowingJoinPacketsPlayerManager extends PlayerManager {
        private final RuntimeException failure;
        private boolean thrown;

        ThrowingJoinPacketsPlayerManager(Path dir, RuntimeException failure) {
            super(dir);
            this.failure = failure;
        }

        @Override
        void sendJoinPackets(ServerPlayer player) {
            if (!thrown) {
                thrown = true;
                throw failure;
            }
            // Retry path: skip real packet sends in this unit test.
        }
    }

    private static final class ThrowingAfterVisibilityPlayerManager extends PlayerManager {
        private final RuntimeException failure;
        private boolean thrown;

        ThrowingAfterVisibilityPlayerManager(Path dir, RuntimeException failure) {
            super(dir);
            this.failure = failure;
        }

        @Override
        void sendJoinPackets(ServerPlayer player) {
            // No-op: allow addPlayer to reach post-visibility side effects.
        }

        @Override
        public void broadcastEquipment(ServerPlayer changed) {
            if (!thrown) {
                thrown = true;
                throw failure;
            }
        }
    }

    private static final class RecordingUser extends User {
        private final List<PacketWrapper<?>> sent = new ArrayList<>();

        private RecordingUser(Object channel, ClientVersion version, String name, UUID uuid) {
            super(channel, ConnectionState.PLAY, version, new UserProfile(uuid, name));
        }

        @Override
        public void sendPacket(PacketWrapper<?> wrapper) {
            sent.add(wrapper);
        }
    }

    private static void register(PlayerManager manager, ServerPlayer player) throws Exception {
        Field playersField = PlayerManager.class.getDeclaredField("players");
        playersField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<UUID, ServerPlayer> players = (Map<UUID, ServerPlayer>) playersField.get(manager);
        players.put(player.getUuid(), player);
        Field byNameField = PlayerManager.class.getDeclaredField("byName");
        byNameField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, ServerPlayer> byName = (Map<String, ServerPlayer>) byNameField.get(manager);
        byName.put(player.getUsername().toLowerCase(Locale.ROOT), player);
    }

    private static boolean hasDestroy(List<PacketWrapper<?>> packets, int entityId) {
        for (PacketWrapper<?> packet : packets) {
            if (packet instanceof WrapperPlayServerDestroyEntities) {
                for (int id : ((WrapperPlayServerDestroyEntities) packet).getEntityIds()) {
                    if (id == entityId) return true;
                }
            }
        }
        return false;
    }

    private static boolean hasPlayerInfoRemove(List<PacketWrapper<?>> packets, UUID uuid) {
        for (PacketWrapper<?> packet : packets) {
            if (packet instanceof WrapperPlayServerPlayerInfoRemove) {
                if (((WrapperPlayServerPlayerInfoRemove) packet).getProfileIds().contains(uuid)) return true;
            }
            if (packet instanceof WrapperPlayServerPlayerInfo) {
                WrapperPlayServerPlayerInfo info =
                        (WrapperPlayServerPlayerInfo) packet;
                if (info.getAction() == REMOVE_PLAYER) {
                    for (PlayerData data : info.getPlayerDataList()) {
                        if (uuid.equals(data.getUserProfile().getUUID())) return true;
                    }
                }
            }
        }
        return false;
    }

    private static Object installServerStub(Path dir) throws Exception {
        Class<?> vibMcClass = Class.forName("net.vibmc.server.VibMC");
        Class<?> configClass = Class.forName("net.vibmc.server.ServerConfig");
        Class<?> loggerClass = Class.forName("net.vibmc.server.util.Logger");
        Class<?> pluginManagerClass = Class.forName("net.vibmc.plugin.PluginManager");
        Files.createDirectories(dir);
        Path props = dir.resolve("server.properties");
        Files.write(props, "view-distance=4\n".getBytes(UTF_8));
        Object config = configClass.getMethod("load", Path.class).invoke(null, props);

        Constructor<?> objCtor = Object.class.getDeclaredConstructor();
        Method rfGet = Class.forName("sun.reflect.ReflectionFactory").getMethod("getReflectionFactory");
        Object rf = rfGet.invoke(null);
        Method newCtor = rf.getClass()
                .getMethod("newConstructorForSerialization", Class.class, Constructor.class);
        @SuppressWarnings("unchecked")
        Constructor<Object> ctor =
                (Constructor<Object>) newCtor.invoke(rf, vibMcClass, objCtor);
        ctor.setAccessible(true);
        Object stub = ctor.newInstance();
        setDeclaredField(vibMcClass, "config", stub, config);
        Object logger = loggerClass.getConstructor(String.class, boolean.class).newInstance("test", false);
        setDeclaredField(vibMcClass, "logger", stub, logger);
        Object pluginManager = pluginManagerClass.getConstructor().newInstance();
        setDeclaredField(vibMcClass, "pluginManager", stub, pluginManager);

        Field instanceField = getInstanceField();
        Object previous = instanceField.get(null);
        instanceField.set(null, stub);
        return previous;
    }

    private static Field getInstanceField() throws Exception {
        Field f = Class.forName("net.vibmc.server.VibMC").getDeclaredField("instance");
        f.setAccessible(true);
        return f;
    }

    private static void setDeclaredField(Class<?> type, String name, Object target, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }


    @Test
    void addPlayerReturnsFalseForDuplicateUuid() {
        PlayerManager manager = new PlayerManager(Paths.get("build/test-playerdata-login-race-uuid"));
        World world = new World(1L, "login-race-uuid");
        UUID uuid = UUID.randomUUID();
        ServerPlayer first = new ServerPlayer(world, null, "Alice", uuid);
        ServerPlayer second = new ServerPlayer(world, null, "Bob", uuid);

        assertTrue(manager.addPlayer(first));
        assertFalse(manager.addPlayer(second));

        assertSame(first, manager.getPlayer(uuid));
        assertEquals(1, manager.getOnlineCount());
        assertNull(manager.getPlayer("Bob"));
    }

    @Test
    void addPlayerReturnsFalseForDuplicateName() {
        PlayerManager manager = new PlayerManager(Paths.get("build/test-playerdata-login-race-name"));
        World world = new World(2L, "login-race-name");
        ServerPlayer first = new ServerPlayer(world, null, "Alice", UUID.randomUUID());
        ServerPlayer second = new ServerPlayer(world, null, "alice", UUID.randomUUID());

        assertTrue(manager.addPlayer(first));
        assertFalse(manager.addPlayer(second));

        assertSame(first, manager.getPlayer("Alice"));
        assertEquals(1, manager.getOnlineCount());
    }

    @Test
    void addPlayerRollsBackRegistrationWhenJoinSideEffectThrows() throws Exception {
        Path dir = Paths.get("build/test-playerdata-login-race-rollback");
        previousInstance = installServerStub(dir);
        RuntimeException failure = new RuntimeException("boom during join packets");
        ThrowingJoinPacketsPlayerManager manager = new ThrowingJoinPacketsPlayerManager(dir, failure);
        World world = new World(4L, "login-race-rollback");
        UUID uuid = UUID.randomUUID();
        ServerPlayer player = new ServerPlayer(world, null, "RollbackUser", uuid);

        RuntimeException thrown = assertThrows(RuntimeException.class, () -> manager.addPlayer(player));
        assertSame(failure, thrown);

        assertNull(manager.getPlayer(uuid));
        assertNull(manager.getPlayer("RollbackUser"));
        assertEquals(0, manager.getOnlineCount());
        assertFalse(manager.getOnlinePlayers().contains(player));

        ServerPlayer retry = new ServerPlayer(world, null, "RollbackUser", uuid);
        assertTrue(manager.addPlayer(retry), "same identity should be able to log in again after rollback");
        assertSame(retry, manager.getPlayer(uuid));
        assertSame(retry, manager.getPlayer("RollbackUser"));
        assertEquals(1, manager.getOnlineCount());
    }

    @Test
    void addPlayerRollsBackVisibilityWhenPostVisibilitySideEffectThrows() throws Exception {
        Path dir = Paths.get("build/test-playerdata-login-race-visibility-rollback");
        previousInstance = installServerStub(dir);
        RuntimeException failure = new RuntimeException("boom after visibility");

        ThrowingAfterVisibilityPlayerManager manager = new ThrowingAfterVisibilityPlayerManager(dir, failure);
        World world = new World(5L, "login-race-visibility-rollback");

        EmbeddedChannel viewerChannel = new EmbeddedChannel();
        UUID viewerUuid = UUID.randomUUID();
        RecordingUser viewerUser = new RecordingUser(viewerChannel, ClientVersion.V_1_12_2, "Viewer", viewerUuid);
        ServerPlayer viewer = new ServerPlayer(world, viewerUser, "Viewer", viewerUuid);
        register(manager, viewer);

        UUID joiningUuid = UUID.randomUUID();
        EmbeddedChannel joiningChannel = new EmbeddedChannel();
        RecordingUser joiningUser = new RecordingUser(joiningChannel, ClientVersion.V_1_12_2, "Joiner", joiningUuid);
        ServerPlayer joining = new ServerPlayer(world, joiningUser, "Joiner", joiningUuid);

        RuntimeException thrown = assertThrows(RuntimeException.class, () -> manager.addPlayer(joining));
        assertSame(failure, thrown);

        assertNull(manager.getPlayer(joiningUuid));
        assertNull(manager.getPlayer("Joiner"));
        assertEquals(1, manager.getOnlineCount(), "existing viewer should remain online");
        assertSame(viewer, manager.getPlayer(viewerUuid));

        assertTrue(hasDestroy(viewerUser.sent, joining.getEntityId()),
                "viewer must receive destroy for failed joining player");
        assertTrue(hasPlayerInfoRemove(viewerUser.sent, joiningUuid),
                "viewer must receive player-info-remove for failed joining player");

        viewerChannel.finishAndReleaseAll();
        joiningChannel.finishAndReleaseAll();
    }

    @Test
    void concurrentAddAndRemoveSamePlayerPreservesRegistrationInvariant() throws Exception {
        Path dir = Paths.get("build/test-playerdata-login-race-add-remove");
        previousInstance = installServerStub(dir);
        PlayerManager manager = new PlayerManager(dir);
        World world = new World(5L, "login-race-add-remove");
        UUID uuid = UUID.randomUUID();
        String name = "AddRemoveRace";
        ServerPlayer player = new ServerPlayer(world, null, name, uuid);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger addSuccesses = new AtomicInteger();

        try {
            Future<?> addFuture = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                for (int i = 0; i < 200; i++) {
                    if (manager.addPlayer(player)) addSuccesses.incrementAndGet();
                }
                return null;
            });
            Future<?> removeFuture = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                for (int i = 0; i < 200; i++) {
                    manager.removePlayer(player);
                }
                return null;
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            addFuture.get(10, TimeUnit.SECONDS);
            removeFuture.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        ServerPlayer byUuid = manager.getPlayer(uuid);
        ServerPlayer byName = manager.getPlayer(name);
        if (byUuid == null || byName == null) {
            assertNull(byUuid, "uuid and name registrations must stay consistent");
            assertNull(byName, "uuid and name registrations must stay consistent");
            assertEquals(0, manager.getOnlineCount());
        } else {
            assertSame(player, byUuid);
            assertSame(player, byName);
            assertEquals(1, manager.getOnlineCount());
            assertTrue(addSuccesses.get() >= 1);
        }
    }

    @Test
    void concurrentAddPlayerSameIdentityAllowsOnlyOneRegistration() throws Exception {
        PlayerManager manager = new PlayerManager(Paths.get("build/test-playerdata-login-race-concurrent"));
        World world = new World(3L, "login-race-concurrent");
        UUID uuid = UUID.randomUUID();
        String name = "RacePlayer";
        ServerPlayer first = new ServerPlayer(world, null, name, uuid);
        ServerPlayer second = new ServerPlayer(world, null, name, uuid);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();

        try {
            Future<?> f1 = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                if (manager.addPlayer(first)) successes.incrementAndGet();
                return null;
            });
            Future<?> f2 = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                if (manager.addPlayer(second)) successes.incrementAndGet();
                return null;
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            f1.get(5, TimeUnit.SECONDS);
            f2.get(5, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, successes.get(), "exactly one concurrent registration should succeed");
        assertEquals(1, manager.getOnlineCount());
        ServerPlayer registered = manager.getPlayer(uuid);
        assertNotNull(registered);
        assertSame(registered, manager.getPlayer(name));
        assertTrue(registered == first || registered == second);
    }
}
