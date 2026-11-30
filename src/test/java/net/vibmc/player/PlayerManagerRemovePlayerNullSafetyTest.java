package net.vibmc.player;

import static java.util.Locale.ROOT;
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
import net.vibmc.network.handler.PlayHandler;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.vibmc.crafting.CraftingGrid;
import org.junit.jupiter.api.Assertions;

class PlayerManagerRemovePlayerNullSafetyTest {
    @TempDir
    Path playerData;

    @AfterEach
    void clearInstance() throws Exception {
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, null);
    }

    @Test
    void removePlayerHandlesNullUsernameAndStillCleansUuidState() throws Exception {
        PlayerManager manager = new PlayerManager(playerData);
        World world = new World(1L, "null-username");
        RecordingUser viewerUser = new RecordingUser("Viewer");
        ServerPlayer viewer = new ServerPlayer(world, viewerUser, "Viewer", UUID.randomUUID());
        RecordingUser leavingUser = new RecordingUser("Ghost");
        UUID leavingUuid = UUID.randomUUID();
        ServerPlayer leaving = new ServerPlayer(world, leavingUser, null, leavingUuid);

        putPlayer(manager, viewer);
        putPlayerRaw(manager, leavingUuid, null, leaving);

        assertDoesNotThrow(() -> manager.removePlayer(leaving));
        assertNull(getPlayers(manager).get(leavingUuid));
        assertFalse(getPlayers(manager).containsValue(leaving));
        assertFalse(getByName(manager).containsValue(leaving));
        assertTrue(viewerUser.sent.stream().anyMatch(p -> p instanceof WrapperPlayServerDestroyEntities),
                "viewer should receive destroy when UUID-present player is removed");
        assertTrue(viewerUser.sent.stream().anyMatch(p -> p instanceof WrapperPlayServerPlayerInfoRemove
                        || p instanceof WrapperPlayServerPlayerInfo),
                "viewer should receive player info remove when UUID-present player is removed");
    }

    @Test
    void removePlayerHandlesNullUuidAndRemovesRegisteredPlayer() throws Exception {
        PlayerManager manager = new PlayerManager(playerData);
        World world = new World(2L, "null-uuid");
        RecordingUser leavingUser = new RecordingUser("Ghost");
        ServerPlayer leaving = new ServerPlayer(world, leavingUser, "Ghost", null);

        Map<UUID, ServerPlayer> players = new HashMap<>();
        players.put(null, leaving);
        setField(manager, "players", players);
        getByName(manager).put("ghost", leaving);

        assertDoesNotThrow(() -> manager.removePlayer(leaving));
        assertFalse(players.containsValue(leaving));
        assertFalse(getByName(manager).containsValue(leaving));
    }

    @Test
    void removePlayerStillRemovesWhenWindowCloseThrows() throws Exception {
        PlayerManager manager = new PlayerManager(playerData);
        World world = new World(4L, "close-throws");
        RecordingUser leavingUser = new RecordingUser("Leaver");
        UUID uuid = UUID.randomUUID();
        ServerPlayer leaving = new ServerPlayer(world, leavingUser, "Leaver", uuid) {
            @Override
            public CraftingGrid getCrafting() {
                throw new RuntimeException("boom close");
            }
        };

        putPlayer(manager, leaving);

        assertDoesNotThrow(() -> manager.removePlayer(leaving));
        assertNull(manager.getPlayer(uuid));
        assertNull(manager.getPlayer("Leaver"));
        assertFalse(getPlayers(manager).containsValue(leaving));
        assertFalse(getByName(manager).containsValue(leaving));
    }

    @Test
    void forceRemoveFromPlayerManagerHandlesNullUsername() throws Exception {
        VibMC server = stubServer();
        PlayerManager manager = new PlayerManager(playerData);
        setField(server, "playerManager", manager);

        World world = new World(3L, "force-null");
        RecordingUser user = new RecordingUser("Ghost");
        UUID uuid = UUID.randomUUID();
        ServerPlayer player = new ServerPlayer(world, user, null, uuid);
        getPlayers(manager).put(uuid, player);

        PlayHandler handler = new PlayHandler(player);
        Method force = PlayHandler.class.getDeclaredMethod("forceRemoveFromPlayerManager", VibMC.class);
        force.setAccessible(true);

        assertDoesNotThrow(() -> force.invoke(handler, server));
        assertFalse(getPlayers(manager).containsKey(uuid));
        assertFalse(getPlayers(manager).containsValue(player));
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, ServerPlayer> getPlayers(PlayerManager manager) throws Exception {
        Field field = PlayerManager.class.getDeclaredField("players");
        field.setAccessible(true);
        return (Map<UUID, ServerPlayer>) field.get(manager);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, ServerPlayer> getByName(PlayerManager manager) throws Exception {
        Field field = PlayerManager.class.getDeclaredField("byName");
        field.setAccessible(true);
        return (Map<String, ServerPlayer>) field.get(manager);
    }

    @SuppressWarnings("unchecked")
    private static void putPlayer(PlayerManager manager, ServerPlayer player) throws Exception {
        getPlayers(manager).put(player.getUuid(), player);
        getByName(manager).put(player.getUsername().toLowerCase(ROOT), player);
    }

    private static void putPlayerRaw(PlayerManager manager, UUID uuid, String name, ServerPlayer player) throws Exception {
        getPlayers(manager).put(uuid, player);
        if (name != null) getByName(manager).put(name.toLowerCase(ROOT), player);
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
        private final List<PacketWrapper<?>> sent = new CopyOnWriteArrayList<>();

        private RecordingUser(String name) {
            super(new EmbeddedChannel(), ConnectionState.PLAY, ClientVersion.V_1_12_2,
                    new UserProfile(UUID.randomUUID(), name));
        }

        @Override
        public void sendPacket(PacketWrapper<?> wrapper) {
            sent.add(wrapper);
        }
    }


}
