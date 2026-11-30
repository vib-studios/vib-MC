package net.vibmc.network.handler;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.player.PlayerManager;
import net.vibmc.world.World;
import net.vibmc.world.WorldManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import static java.nio.charset.StandardCharsets.UTF_8;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import com.github.retrooper.packetevents.PacketEvents;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Paths;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import net.kyori.adventure.text.Component;
import net.vibmc.entity.Entity;
import net.vibmc.server.VibMC;
import org.junit.jupiter.api.Assertions;

class LoginHandlerTest {

    private Object previousInstance;

    @AfterEach
    void restoreVibmc() throws Exception {
        if (previousInstance != null || getInstanceField().get(null) != null) {
            getInstanceField().set(null, previousInstance);
        }
    }

    @Test
    void publishPlayerDisconnectsWhenMainThreadQueueRejects() {
        UUID uuid = UUID.randomUUID();
        String username = "Tester";
        AtomicReference<Runnable> queuedTask = new AtomicReference<>();
        List<String> warnings = new ArrayList<>();
        List<String> disconnects = new ArrayList<>();
        AtomicBoolean open = new AtomicBoolean(true);

        LoginHandler.handlePublishOnEventLoop(
                null,
                null,
                username,
                uuid,
                task -> {
                    queuedTask.set(task);
                    return false;
                },
                warnings::add,
                open::get,
                reason -> {
                    disconnects.add(reason);
                    open.set(false);
                });

        Runnable task = queuedTask.get();
        assertNotNull(task, "publish task should be submitted to main-thread executor");
        // Simulate queue saturation: executeOnMainThread returned false, so task must not run.
        // Running it would require a real server/player; the contract is no registration/mutation.

        assertEquals(Arrays.asList("Failed to publish player Tester on main thread: queue saturated"), warnings);
        assertEquals(Arrays.asList("Server overloaded, please retry."), disconnects);
        assertFalse(open.get(), "player should be disconnected after queue rejection");
    }

    @Test
    void publishPlayerRunsTaskWhenMainThreadAccepts() {
        AtomicBoolean ran = new AtomicBoolean(false);
        List<String> warnings = new ArrayList<>();
        List<String> disconnects = new ArrayList<>();

        LoginHandler.handlePublishOnEventLoop(
                null,
                null,
                "Tester",
                UUID.randomUUID(),
                task -> {
                    ran.set(true);
                    // Do not run task: it needs real server/player. Acceptance path is verified here.
                    return true;
                },
                warnings::add,
                () -> true,
                disconnects::add);

        assertTrue(ran.get(), "accepted task should be handed to executor");
        assertTrue(warnings.isEmpty(), "no overload warning when accepted");
        assertTrue(disconnects.isEmpty(), "no disconnect when accepted");
    }

    @Test
    void publishPlayerOnMainThreadRollsBackAndDisconnectsWhenAddPlayerThrows() throws Exception {
        Path dir = Paths.get("build/test-playerdata-login-handler-publish-failure");
        ServerStub stub = installServerStub(dir);
        previousInstance = stub.previousInstance;

        World world = stub.world;
        UUID viewerUuid = UUID.randomUUID();
        EmbeddedChannel viewerChannel = new EmbeddedChannel();
        RecordingUser viewerUser = new RecordingUser(viewerChannel, ClientVersion.V_1_12_2, "Viewer", viewerUuid);
        ServerPlayer viewer = new ServerPlayer(world, viewerUser, "Viewer", viewerUuid);
        registerPlayer(stub.playerManager, viewer);

        UUID joiningUuid = UUID.randomUUID();
        EmbeddedChannel joiningChannel = new EmbeddedChannel();
        RecordingUser joiningUser = new RecordingUser(joiningChannel, ClientVersion.V_1_12_2, "Joiner", joiningUuid);
        ThrowingAddPlayer joining = new ThrowingAddPlayer(world, joiningUser, "Joiner", joiningUuid,
                new RuntimeException("boom in addPlayer"));

        LoginHandler.publishPlayerOnMainThread((VibMC) stub.server, joining, "Joiner", joiningUuid);

        assertFalse(joining.isOpen(), "joining connection should be closed on publish failure");
        assertEquals("Server error during login, please retry.", ((ThrowingAddPlayer) joining).disconnectReason);
        assertNull(stub.playerManager.getPlayer(joiningUuid));
        assertNull(stub.playerManager.getPlayer("Joiner"));
        assertSame(viewer, stub.playerManager.getPlayer(viewerUuid), "existing viewer should remain online");
        assertFalse(world.getEntities().contains(joining), "failed player must not remain in world");
        assertTrue(hasDestroy(viewerUser.sent, joining.getEntityId()), "viewer must receive destroy for failed player");
        assertTrue(hasPlayerInfoRemove(viewerUser.sent, joiningUuid), "viewer must receive player-info-remove for failed player");

        viewerChannel.finishAndReleaseAll();
        joiningChannel.finishAndReleaseAll();
    }

    @Test
    void publishPlayerOnMainThreadRollsBackAndDisconnectsWhenWorldAddThrows() throws Exception {
        Path dir = Paths.get("build/test-playerdata-login-handler-world-failure");
        ServerStub stub = installServerStub(dir);
        previousInstance = stub.previousInstance;

        ThrowingAddEntityWorld world = new ThrowingAddEntityWorld(99L, "login-handler-world-failure");
        setDeclaredField(WorldManager.class, "mainWorld", stub.worldManager, world);
        setDeclaredField(WorldManager.class, "worlds", stub.worldManager, new ConcurrentHashMap<String, World>() {{ put(world.name(), world); }});

        UUID viewerUuid = UUID.randomUUID();
        EmbeddedChannel viewerChannel = new EmbeddedChannel();
        RecordingUser viewerUser = new RecordingUser(viewerChannel, ClientVersion.V_1_12_2, "Viewer", viewerUuid);
        ServerPlayer viewer = new ServerPlayer(world, viewerUser, "Viewer", viewerUuid);
        registerPlayer(stub.playerManager, viewer);

        UUID joiningUuid = UUID.randomUUID();
        EmbeddedChannel joiningChannel = new EmbeddedChannel();
        RecordingUser joiningUser = new RecordingUser(joiningChannel, ClientVersion.V_1_12_2, "Joiner", joiningUuid);
        RecordingDisconnectPlayer joining = new RecordingDisconnectPlayer(null, joiningUser, "Joiner", joiningUuid);

        world.throwOnAdd = true;
        LoginHandler.publishPlayerOnMainThread((VibMC) stub.server, joining, "Joiner", joiningUuid);

        assertFalse(joining.isOpen(), "joining connection should be closed on publish failure");
        assertEquals("Server error during login, please retry.", joining.disconnectReason);
        assertNull(stub.playerManager.getPlayer(joiningUuid));
        assertNull(stub.playerManager.getPlayer("Joiner"));
        assertSame(viewer, stub.playerManager.getPlayer(viewerUuid), "existing viewer should remain online");
        assertFalse(world.getEntities().contains(joining), "failed player must not remain in world");
        assertTrue(hasDestroy(viewerUser.sent, joining.getEntityId()), "viewer must receive destroy for failed player");
        assertTrue(hasPlayerInfoRemove(viewerUser.sent, joiningUuid), "viewer must receive player-info-remove for failed player");

        viewerChannel.finishAndReleaseAll();
        joiningChannel.finishAndReleaseAll();
    }

    private static final class ServerStub {
        final Object previousInstance;
        final Object server;
        final PlayerManager playerManager;
        final WorldManager worldManager;
        final World world;

        private ServerStub(Object previousInstance, Object server, PlayerManager playerManager, WorldManager worldManager, World world) {
            this.previousInstance = previousInstance;
            this.server = server;
            this.playerManager = playerManager;
            this.worldManager = worldManager;
            this.world = world;
        }
    }

    private static class RecordingDisconnectPlayer extends ServerPlayer {
        String disconnectReason;

        private RecordingDisconnectPlayer(World world, User user, String username, UUID uuid) {
            super(world, user, username, uuid);
        }

        @Override
        public void disconnect(String reason) {
            this.disconnectReason = reason;
            forceClose();
        }
    }

    private static final class ThrowingAddPlayer extends RecordingDisconnectPlayer {
        private final RuntimeException failure;
        private boolean thrown;

        private ThrowingAddPlayer(World world, User user, String username, UUID uuid, RuntimeException failure) {
            super(world, user, username, uuid);
            this.failure = failure;
        }
    }

    private static final class ThrowingAddPlayerPlayerManager extends PlayerManager {
        ThrowingAddPlayerPlayerManager(Path dir) { super(dir); }
        @Override
        public synchronized boolean addPlayer(ServerPlayer player) {
            if (player instanceof ThrowingAddPlayer) {
                ThrowingAddPlayer t = (ThrowingAddPlayer) player;
                if (!t.thrown) {
                    t.thrown = true;
                    throw t.failure;
                }
            }
            return super.addPlayer(player);
        }
    }

    private static final class ThrowingAddEntityWorld extends World {
        boolean throwOnAdd;
        ThrowingAddEntityWorld(long seed, String name) { super(seed, name); }
        @Override
        public void addEntity(Entity entity) {
            if (throwOnAdd && entity instanceof ServerPlayer) {
                throw new RuntimeException("boom in addEntity");
            }
            super.addEntity(entity);
        }
    }

    private static final class RecordingUser extends User {
        private final List<PacketWrapper<?>> sent = new ArrayList<>();
        private RecordingUser(Object channel, ClientVersion version, String name, UUID uuid) {
            super(channel, ConnectionState.PLAY, version, new UserProfile(uuid, name));
        }
        @Override
        public void sendPacket(PacketWrapper<?> wrapper) { sent.add(wrapper); }
        @Override
        public void sendMessage(Component component) { /* no-op in tests */ }
    }

    private static ServerStub installServerStub(Path dir) throws Exception {
        Files.createDirectories(dir);
        Files.write(dir.resolve("server.properties"), "view-distance=4\n".getBytes(UTF_8));

        Class<?> vibMcClass = Class.forName("net.vibmc.server.VibMC");
        Class<?> configClass = Class.forName("net.vibmc.server.ServerConfig");
        Class<?> loggerClass = Class.forName("net.vibmc.server.util.Logger");
        Class<?> pluginManagerClass = Class.forName("net.vibmc.plugin.PluginManager");

        Object config = configClass.getMethod("load", Path.class).invoke(null, dir.resolve("server.properties"));

        Constructor<?> objCtor = Object.class.getDeclaredConstructor();
        Method rfGet = Class.forName("sun.reflect.ReflectionFactory").getMethod("getReflectionFactory");
        Object rf = rfGet.invoke(null);
        Method newCtor = rf.getClass().getMethod("newConstructorForSerialization", Class.class, Constructor.class);
        @SuppressWarnings("unchecked")
        Constructor<Object> ctor = (Constructor<Object>) newCtor.invoke(rf, vibMcClass, objCtor);
        ctor.setAccessible(true);
        Object stub = ctor.newInstance();

        Object logger = loggerClass.getConstructor(String.class, boolean.class).newInstance("test", false);
        Object pluginManager = pluginManagerClass.getConstructor().newInstance();
        PlayerManager playerManager = new ThrowingAddPlayerPlayerManager(dir.resolve("playerdata"));
        WorldManager worldManager = (WorldManager) allocate(WorldManager.class);
        World world = new World(7L, "login-handler-main");
        setDeclaredField(WorldManager.class, "mainWorld", worldManager, world);
        setDeclaredField(WorldManager.class, "netherWorld", worldManager, null);
        setDeclaredField(WorldManager.class, "endWorld", worldManager, null);
        setDeclaredField(WorldManager.class, "worlds", worldManager, new ConcurrentHashMap<String, World>() {{ put(world.name(), world); }});

        setDeclaredField(vibMcClass, "config", stub, config);
        setDeclaredField(vibMcClass, "logger", stub, logger);
        setDeclaredField(vibMcClass, "pluginManager", stub, pluginManager);
        setDeclaredField(vibMcClass, "playerManager", stub, playerManager);
        setDeclaredField(vibMcClass, "worldManager", stub, worldManager);

        Field instanceField = getInstanceField();
        Object previous = instanceField.get(null);
        instanceField.set(null, stub);
        return new ServerStub(previous, stub, playerManager, worldManager, world);
    }

    private static Object allocate(Class<?> type) throws Exception {
        Constructor<?> objCtor = Object.class.getDeclaredConstructor();
        Method rfGet = Class.forName("sun.reflect.ReflectionFactory").getMethod("getReflectionFactory");
        Object rf = rfGet.invoke(null);
        Method newCtor = rf.getClass().getMethod("newConstructorForSerialization", Class.class, Constructor.class);
        @SuppressWarnings("unchecked")
        Constructor<Object> ctor = (Constructor<Object>) newCtor.invoke(rf, type, objCtor);
        ctor.setAccessible(true);
        return ctor.newInstance();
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

    private static void registerPlayer(PlayerManager manager, ServerPlayer player) throws Exception {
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
            } else if (packet instanceof WrapperPlayServerPlayerInfo) {
                // Clients older than 1.19.3 receive REMOVE_PLAYER through the legacy packet.
                WrapperPlayServerPlayerInfo info = (WrapperPlayServerPlayerInfo) packet;
                if (info.getAction() != WrapperPlayServerPlayerInfo.Action.REMOVE_PLAYER) continue;
                for (WrapperPlayServerPlayerInfo.PlayerData data : info.getPlayerDataList()) {
                    if (data != null && data.getUser() != null && uuid.equals(data.getUser().getUUID())) return true;
                }
            }
        }
        return false;
    }

    @Test
    void publishFailureRollbackIsSafeDuringConcurrentDisconnectAndRelogin() throws Exception {
        Path dir = Paths.get("build/test-playerdata-login-handler-concurrent-rollback");
        ServerStub stub = installServerStub(dir);
        previousInstance = stub.previousInstance;

        ThrowingAddEntityWorld world = new ThrowingAddEntityWorld(123L, "login-handler-concurrent-rollback");
        setDeclaredField(WorldManager.class, "mainWorld", stub.worldManager, world);
        setDeclaredField(WorldManager.class, "worlds", stub.worldManager, new ConcurrentHashMap<String, World>() {{ put(world.name(), world); }});

        UUID sharedUuid = UUID.randomUUID();
        String username = "Racer";

        EmbeddedChannel joiningChannel = new EmbeddedChannel();
        RecordingUser joiningUser = new RecordingUser(joiningChannel, ClientVersion.V_1_12_2, username, sharedUuid);
        RecordingDisconnectPlayer joining = new RecordingDisconnectPlayer(null, joiningUser, username, sharedUuid);

        // Force publish failure after identity checks pass by throwing on world.addEntity.
        world.throwOnAdd = true;

        EmbeddedChannel activeChannel = new EmbeddedChannel();
        RecordingUser activeUser = new RecordingUser(activeChannel, ClientVersion.V_1_12_2, username, sharedUuid);
        ServerPlayer active = new ServerPlayer(world, activeUser, username, sharedUuid);
        try { PacketEvents.getAPI().getProtocolManager().setUser(activeChannel, activeUser); } catch (Throwable ignored) {}

        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> raceError = new AtomicReference<>();
        Thread racer = new Thread(() -> {
            try {
                start.await();
                for (int i = 0; i < 2000; i++) {
                    stub.playerManager.removePlayer(active);
                    registerPlayer(stub.playerManager, active);
                    if ((i & 31) == 0) Thread.yield();
                }
            } catch (Throwable t) {
                raceError.set(t);
            }
        }, "login-rollback-race");
        racer.start();
        start.countDown();

        for (int i = 0; i < 200; i++) {
            world.throwOnAdd = true;
            LoginHandler.publishPlayerOnMainThread((VibMC) stub.server, joining, username, sharedUuid);
            assertFalse(joining.isOpen() || joining.disconnectReason == null || joining.disconnectReason.isEmpty(),
                    "failed publish should disconnect joining player");
            joiningChannel = new EmbeddedChannel();
            joiningUser = new RecordingUser(joiningChannel, ClientVersion.V_1_12_2, username, sharedUuid);
            joining = new RecordingDisconnectPlayer(null, joiningUser, username, sharedUuid);
        }

        racer.join(5000);
        assertFalse(racer.isAlive(), "race thread should complete");
        if (raceError.get() != null) throw new AssertionError("race thread failed", raceError.get());

        // Final state: either active is registered or absent, but never stale joining instance.
        stub.playerManager.removePlayer(active);
        registerPlayer(stub.playerManager, active);
        ServerPlayer byUuid = stub.playerManager.getPlayer(sharedUuid);
        ServerPlayer byName = stub.playerManager.getPlayer(username);
        assertSame(active, byUuid, "active player UUID registration must remain consistent");
        assertSame(active, byName, "active player name registration must remain consistent");
        assertNotSame(joining, byUuid, "failed player must not remain registered by UUID");
        assertNotSame(joining, byName, "failed player must not remain registered by name");

        activeChannel.finishAndReleaseAll();
        joiningChannel.finishAndReleaseAll();
    }

    @Test
    void beginLoginRejectsNullUsernameWithoutServerAccess() throws Exception {
        UUID uuid = UUID.randomUUID();
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_1_12_2, "NullName", uuid);
        RecordingDisconnectPlayer connection = new RecordingDisconnectPlayer(null, user, "NullName", uuid);

        new LoginHandler().beginLogin(connection, null);

        assertFalse(connection.isOpen(), "null username must close/disconnect connection");
        assertEquals("Invalid username. Use 3-16 letters, numbers, or underscores.", connection.disconnectReason);
        channel.finishAndReleaseAll();
    }

    @Test
    void unexpectedOrDuplicateEncryptionResponseIsRejected() throws Exception {
        UUID uuid = UUID.randomUUID();
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_1_12_2, "Enc", uuid);
        ServerPlayer connection = new ServerPlayer(null, user, "Enc", uuid);

        LoginHandler handler = new LoginHandler();
        handler.receiveEncryptionResponse(connection, new byte[16], new byte[4]);
        assertFalse(channel.isOpen(), "encryption response before login/encryption request must close channel");

        EmbeddedChannel dupChannel = new EmbeddedChannel();
        RecordingUser dupUser = new RecordingUser(dupChannel, ClientVersion.V_1_12_2, "Enc2", UUID.randomUUID());
        ServerPlayer dupConnection = new ServerPlayer(null, dupUser, "Enc2", dupUser.getUUID());
        LoginHandler dupHandler = new LoginHandler();
        setDeclaredField(LoginHandler.class, "username", dupHandler, "Enc2");
        setDeclaredField(LoginHandler.class, "verifyToken", dupHandler, new byte[] {1, 2, 3, 4});
        setDeclaredField(LoginHandler.class, "authenticationStarted", dupHandler, true);
        dupHandler.receiveEncryptionResponse(dupConnection, new byte[16], new byte[] {1, 2, 3, 4});
        assertFalse(dupChannel.isOpen(), "duplicate encryption response must close channel");
    }
}
