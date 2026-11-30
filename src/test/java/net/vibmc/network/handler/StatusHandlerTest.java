package net.vibmc.network.handler;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.status.server.WrapperStatusServerPong;
import com.github.retrooper.packetevents.wrapper.status.server.WrapperStatusServerResponse;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.network.packetevents.PacketEventsRuntime;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class StatusHandlerTest {
    private Object previousInstance;

    @AfterEach
    void restoreVibmc() throws Exception {
        if (previousInstance != null || getInstanceField().get(null) != null) {
            getInstanceField().set(null, previousInstance);
        }
    }

    @Test
    void statusResponseAdvertisesServerVersionNotClientVersion() throws Exception {
        ServerStub stub = installServerStub(Paths.get("build/test-status-handler-version"));
        previousInstance = stub.previousInstance;

        UUID uuid = UUID.randomUUID();
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_1_8, "StatusClient", uuid);
        ServerPlayer connection = allocateServerPlayer(channel, user);

        new StatusHandler().processRequest(connection);

        WrapperStatusServerResponse response = user.sent.stream()
                .filter(WrapperStatusServerResponse.class::isInstance)
                .map(WrapperStatusServerResponse.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing status response"));

        String json = response.getComponentJson();
        String expectedName = PacketEventsRuntime.SERVER_VERSION.getReleaseName();
        int expectedProtocol = PacketEventsRuntime.SERVER_VERSION.getProtocolVersion();
        assertTrue(json.contains("\"name\":\"" + expectedName + "\""),
                "status should advertise server release name: " + json);
        assertTrue(json.contains("\"protocol\":" + expectedProtocol),
                "status should advertise server protocol: " + json);
        assertFalse(json.contains("\"name\":\"" + ClientVersion.V_1_8.getReleaseName() + "\"")
                        && expectedProtocol != ClientVersion.V_1_8.getProtocolVersion(),
                "status should not mirror the connecting client's version: " + json);
    }

    @Test
    void pingSchedulesChannelCloseAfterPong() throws Exception {
        UUID uuid = UUID.randomUUID();
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_1_8, "Pinger", uuid);
        ServerPlayer connection = allocateServerPlayer(channel, user);

        new StatusHandler().processPing(connection, 12345L);

        assertTrue(user.sent.stream().anyMatch(WrapperStatusServerPong.class::isInstance),
                "pong should be sent before close");
        assertTrue(channel.isOpen(), "channel should remain open briefly for pong flush");

        channel.advanceTimeBy(60, TimeUnit.MILLISECONDS);
        channel.runScheduledPendingTasks();
        channel.runPendingTasks();
        assertFalse(channel.isOpen(), "status channel should close after pong");
    }

    private static ServerPlayer allocateServerPlayer(EmbeddedChannel channel, RecordingUser user) throws Exception {
        ServerPlayer player = allocate(ServerPlayer.class);
        setDeclaredField(ServerPlayer.class, "user", player, user);
        // StatusHandler only needs getUser(); channel close uses connection.channel() which delegates to user.getChannel().
        // Ensure user channel is the embedded channel.
        return player;
    }

    private static final class RecordingUser extends User {
        private final List<PacketWrapper<?>> sent = new ArrayList<>();
        private RecordingUser(Object channel, ClientVersion version, String name, UUID uuid) {
            super(channel, ConnectionState.STATUS, version, new UserProfile(uuid, name));
        }
        @Override
        public void sendPacket(PacketWrapper<?> wrapper) { sent.add(wrapper); }
    }

    private static ServerStub installServerStub(Path dir) throws Exception {
        Files.createDirectories(dir);
        Files.write(dir.resolve("server.properties"), "max-players=20\nmotd=A vib-MC Server\n".getBytes(UTF_8));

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
        WorldManager worldManager = allocate(WorldManager.class);
        World world = new World(7L, "status-test");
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
        return new ServerStub(previous);
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        Constructor<?> objCtor = Object.class.getDeclaredConstructor();
        Method rfGet = Class.forName("sun.reflect.ReflectionFactory").getMethod("getReflectionFactory");
        Object rf = rfGet.invoke(null);
        Method newCtor = rf.getClass().getMethod("newConstructorForSerialization", Class.class, Constructor.class);
        @SuppressWarnings("unchecked")
        Constructor<T> ctor = (Constructor<T>) newCtor.invoke(rf, type, objCtor);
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

    private static final class ServerStub {
        final Object previousInstance;
        ServerStub(Object previousInstance) { this.previousInstance = previousInstance; }
    }
}
