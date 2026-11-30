package net.vibmc.network.handler;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.player.PlayerManager;
import net.vibmc.server.VibMC;
import net.vibmc.world.World;
import net.vibmc.world.WorldManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class LoginHandlerRollbackVisibilityParityTest {

    private Object previousInstance;

    @AfterEach
    void restoreVibmc() throws Exception {
        if (previousInstance != null || getInstanceField().get(null) != null) {
            getInstanceField().set(null, previousInstance);
        }
    }

    @Test
    void publishFailureRollbackSendsVersionAwarePlayerInfoRemove() throws Exception {
        Path dir = Paths.get("build/test-playerdata-login-handler-rollback-parity");
        ServerStub stub = installServerStub(dir);
        previousInstance = stub.previousInstance;

        ThrowingAddEntityWorld world = new ThrowingAddEntityWorld(77L, "rollback-parity");
        setDeclaredField(WorldManager.class, "mainWorld", stub.worldManager, world);
        setDeclaredField(WorldManager.class, "worlds", stub.worldManager,
                new ConcurrentHashMap<String, World>() {{ put(world.name(), world); }});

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

        assertTrue(hasLegacyPlayerInfoRemove(viewerUser.sent, joiningUuid),
                "legacy viewer must receive PlayerInfo REMOVE_PLAYER on rollback");
        assertFalse(hasModernPlayerInfoRemove(viewerUser.sent, joiningUuid),
                "legacy viewer must not receive 1.19.3+ PlayerInfoRemove on rollback");

        viewerChannel.finishAndReleaseAll();
        joiningChannel.finishAndReleaseAll();
    }

    private static boolean hasLegacyPlayerInfoRemove(List<PacketWrapper<?>> packets, UUID uuid) {
        for (PacketWrapper<?> packet : packets) {
            if (!(packet instanceof WrapperPlayServerPlayerInfo)) continue;
            WrapperPlayServerPlayerInfo info = (WrapperPlayServerPlayerInfo) packet;
            if (info.getAction() != WrapperPlayServerPlayerInfo.Action.REMOVE_PLAYER) continue;
            for (WrapperPlayServerPlayerInfo.PlayerData data : info.getPlayerDataList()) {
                if (data != null && data.getUser() != null && uuid.equals(data.getUser().getUUID())) return true;
            }
        }
        return false;
    }

    private static boolean hasModernPlayerInfoRemove(List<PacketWrapper<?>> packets, UUID uuid) {
        for (PacketWrapper<?> packet : packets) {
            if (packet instanceof WrapperPlayServerPlayerInfoRemove) {
                if (((WrapperPlayServerPlayerInfoRemove) packet).getProfileIds().contains(uuid)) return true;
            }
        }
        return false;
    }

    private static final class ServerStub {
        final Object previousInstance;
        final Object server;
        final PlayerManager playerManager;
        final WorldManager worldManager;

        ServerStub(Object previousInstance, Object server, PlayerManager playerManager, WorldManager worldManager) {
            this.previousInstance = previousInstance;
            this.server = server;
            this.playerManager = playerManager;
            this.worldManager = worldManager;
        }
    }

    private static final class ThrowingAddEntityWorld extends World {
        boolean throwOnAdd;
        ThrowingAddEntityWorld(long seed, String name) { super(seed, name); }
        @Override
        public void addEntity(net.vibmc.entity.Entity entity) {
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
        public void sendMessage(net.kyori.adventure.text.Component component) { }
    }

    private static final class RecordingDisconnectPlayer extends ServerPlayer {
        String disconnectReason;
        RecordingDisconnectPlayer(World world, User user, String username, UUID uuid) {
            super(world, user, username, uuid);
        }
        @Override
        public void disconnect(String reason) {
            this.disconnectReason = reason;
            super.disconnect(reason);
        }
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
        PlayerManager playerManager = new PlayerManager(dir.resolve("playerdata"));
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
        return new ServerStub(previous, stub, playerManager, worldManager);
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
}
