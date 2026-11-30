package net.vibmc.player;

import static java.util.Locale.ROOT;
import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTimeUpdate;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.inventory.WindowSession;
import net.vibmc.inventory.Inventory;
import net.vibmc.world.BlockEntities;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Assertions;

class PlayerManagerRespawnTest {
    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    @TempDir
    Path playerData;

    @Test
    void invalidRespawnRequestDoesNotCloseWindowOrReturnItems() {
        World world = new World(7L, "respawn-test");
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        PlayerManager manager = new PlayerManager(Paths.get("build/test-playerdata-respawn"));

        Inventory chest = new Inventory("Chest", BlockEntities.CHEST_SIZE);
        WindowSession session = new WindowSession(3, WindowSession.Type.CHEST, chest, null,
                WindowSession.NO_BLOCK_POSITION);
        player.setOpenWindow(session);
        player.setCarriedItem(stack(ItemTypes.DIAMOND, 3));
        player.getCrafting().setSlot(0, stack(ItemTypes.OAK_PLANKS, 2));

        assertTrue(player.isAlive());
        assertTrue(player.isInWorld());

        manager.respawnPlayer(player);

        assertSame(session, player.getOpenWindow(), "invalid respawn must not close open window");
        assertEquals(ItemTypes.DIAMOND, player.getCarriedItem().getType(), "cursor item must remain");
        assertEquals(3, player.getCarriedItem().getAmount());
        assertEquals(ItemTypes.OAK_PLANKS, player.getCrafting().getSlot(0).getType(), "crafting grid must remain");
        assertEquals(2, player.getCrafting().getSlot(0).getAmount());
    }

    @Test
    void respawnSendsDestroyAndSpawnToSameWorldViewer() throws Exception {
        World world = new World(11L, "respawn-visibility");
        EmbeddedChannel viewerChannel = new EmbeddedChannel();
        EmbeddedChannel deadChannel = new EmbeddedChannel();
        RecordingUser viewerUser = new RecordingUser(viewerChannel, ClientVersion.V_26_3, "Viewer");
        RecordingUser deadUser = new RecordingUser(deadChannel, ClientVersion.V_26_3, "Dead");
        ServerPlayer viewer = new ServerPlayer(world, viewerUser, "Viewer", UUID.randomUUID());
        ServerPlayer dead = new ServerPlayer(world, deadUser, "Dead", UUID.randomUUID());
        viewer.setPosition(8.5, 70.0, 8.5);
        dead.setPosition(9.5, 70.0, 8.5);

        Object previousInstance = installServerStub(playerData);
        try {
            PlayerManager manager = new PlayerManager(playerData);
            register(manager, viewer);
            register(manager, dead);

            markDead(dead);
            assertFalse(dead.isAlive());

            manager.respawnPlayer(dead);

            int destroyIndex = indexOf(viewerUser.sent, WrapperPlayServerDestroyEntities.class, dead.getEntityId());
            int spawnIndex = indexOfSpawn(viewerUser.sent, dead.getEntityId());
            assertTrue(destroyIndex >= 0, "viewer must receive destroy for respawned entity");
            assertTrue(spawnIndex > destroyIndex, "viewer must receive spawn after destroy for same entity id");
        } finally {
            restoreServerInstance(previousInstance);
            viewerChannel.finishAndReleaseAll();
            deadChannel.finishAndReleaseAll();
        }
    }

    @Test
    void respawnSendsDestroyBeforeReSpawningOtherSameWorldPlayersToRespawningClient() throws Exception {
        World world = new World(12L, "respawn-visibility-self");
        EmbeddedChannel viewerChannel = new EmbeddedChannel();
        EmbeddedChannel deadChannel = new EmbeddedChannel();
        RecordingUser viewerUser = new RecordingUser(viewerChannel, ClientVersion.V_26_3, "Viewer");
        RecordingUser deadUser = new RecordingUser(deadChannel, ClientVersion.V_26_3, "Dead");
        ServerPlayer viewer = new ServerPlayer(world, viewerUser, "Viewer", UUID.randomUUID());
        ServerPlayer dead = new ServerPlayer(world, deadUser, "Dead", UUID.randomUUID());
        viewer.setPosition(8.5, 70.0, 8.5);
        dead.setPosition(9.5, 70.0, 8.5);

        Object previousInstance = installServerStub(playerData);
        try {
            PlayerManager manager = new PlayerManager(playerData);
            register(manager, viewer);
            register(manager, dead);

            markDead(dead);
            assertFalse(dead.isAlive());
            deadUser.clear();

            manager.respawnPlayer(dead);

            int destroyIndex = indexOf(deadUser.sent, WrapperPlayServerDestroyEntities.class, viewer.getEntityId());
            int spawnIndex = indexOfSpawn(deadUser.sent, viewer.getEntityId());
            assertTrue(destroyIndex >= 0, "respawning client must receive destroy for already-visible player");
            assertTrue(spawnIndex > destroyIndex, "respawning client must receive re-spawn after destroy to avoid duplicate entities");
        } finally {
            restoreServerInstance(previousInstance);
            viewerChannel.finishAndReleaseAll();
            deadChannel.finishAndReleaseAll();
        }
    }

    @Test
    void respawnSendsCurrentWorldTime() throws Exception {
        World world = new World(13L, "respawn-time");
        world.setWorldTime(12345L);
        EmbeddedChannel deadChannel = new EmbeddedChannel();
        RecordingUser deadUser = new RecordingUser(deadChannel, ClientVersion.V_26_3, "Dead");
        ServerPlayer dead = new ServerPlayer(world, deadUser, "Dead", UUID.randomUUID());
        dead.setPosition(8.5, 70.0, 8.5);

        Object previousInstance = installServerStub(playerData);
        try {
            PlayerManager manager = new PlayerManager(playerData);
            register(manager, dead);
            markDead(dead);
            deadUser.clear();

            manager.respawnPlayer(dead);

            boolean sentWorldTime = deadUser.sent.stream()
                    .filter(WrapperPlayServerTimeUpdate.class::isInstance)
                    .map(WrapperPlayServerTimeUpdate.class::cast)
                    .anyMatch(packet -> packet.getWorldAge() == world.getWorldTime()
                            && packet.getTimeOfDay() == world.getDayTime());
            assertTrue(sentWorldTime, "respawn should send current world time to client");
        } finally {
            restoreServerInstance(previousInstance);
            deadChannel.finishAndReleaseAll();
        }
    }

    @Test
    void respawnInEndMovesPlayerToMainWorld() throws Exception {
        World main = new World(21L, "world", new net.vibmc.world.storage.WorldStorage(playerData.resolve("world").toString()), net.vibmc.world.WorldEnvironment.OVERWORLD);
        World end = new World(21L, "world_the_end", new net.vibmc.world.storage.WorldStorage(playerData.resolve("world_the_end").toString()), net.vibmc.world.WorldEnvironment.END);
        EmbeddedChannel deadChannel = new EmbeddedChannel();
        RecordingUser deadUser = new RecordingUser(deadChannel, ClientVersion.V_26_3, "Dead");
        ServerPlayer dead = new ServerPlayer(end, deadUser, "Dead", UUID.randomUUID());
        dead.setPosition(0.5, 70.0, 0.5);
        end.addEntity(dead);

        Object previousInstance = installServerStub(playerData, main, end);
        try {
            PlayerManager manager = new PlayerManager(playerData);
            register(manager, dead);
            markDead(dead);

            manager.respawnPlayer(dead);

            assertTrue(dead.isAlive(), "respawn should revive player");
            assertSame(main, dead.getWorld(), "death in End should respawn in main world");
            assertFalse(end.getEntities().contains(dead), "player should be removed from End world entities");
            assertTrue(main.getEntities().contains(dead), "player should be present in main world entities");
        } finally {
            restoreServerInstance(previousInstance);
            deadChannel.finishAndReleaseAll();
        }
    }

    private static Object installServerStub(Path dir) throws Exception {
        return installServerStub(dir, null, null);
    }

    private static Object installServerStub(Path dir, World mainWorld, World endWorld) throws Exception {
        Class<?> vibMcClass = Class.forName("net.vibmc.server.VibMC");
        Class<?> configClass = Class.forName("net.vibmc.server.ServerConfig");
        Object config = configClass.getMethod("load", Path.class).invoke(null, dir.resolve("server.properties"));

        Constructor<?> objCtor = Object.class.getDeclaredConstructor();
        Method rfGet = Class.forName("sun.reflect.ReflectionFactory")
                .getMethod("getReflectionFactory");
        Object rf = rfGet.invoke(null);
        Method newCtor = rf.getClass()
                .getMethod("newConstructorForSerialization", Class.class, Constructor.class);
        @SuppressWarnings("unchecked")
        Constructor<Object> ctor =
                (Constructor<Object>) newCtor.invoke(rf, vibMcClass, objCtor);
        ctor.setAccessible(true);
        Object stub = ctor.newInstance();

        setDeclaredField(vibMcClass, "config", stub, config);
        if (mainWorld != null) {
            Class<?> wmClass = Class.forName("net.vibmc.world.WorldManager");
            Object wm = allocate(wmClass);
            java.util.concurrent.ConcurrentHashMap<String, World> worlds = new java.util.concurrent.ConcurrentHashMap<String, World>();
            worlds.put(mainWorld.name(), mainWorld);
            if (endWorld != null) worlds.put(endWorld.name(), endWorld);
            setDeclaredField(wmClass, "worlds", wm, worlds);
            setDeclaredField(wmClass, "mainWorld", wm, mainWorld);
            setDeclaredField(wmClass, "endWorld", wm, endWorld);
            setDeclaredField(vibMcClass, "worldManager", stub, wm);
        }

        Field instanceField = vibMcClass.getDeclaredField("instance");
        instanceField.setAccessible(true);
        Object previous = instanceField.get(null);
        instanceField.set(null, stub);
        return previous;
    }

    @SuppressWarnings("unchecked")
    private static <T> T allocate(Class<T> type) throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field f = unsafeClass.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        Object unsafe = f.get(null);
        return (T) unsafeClass.getMethod("allocateInstance", Class.class).invoke(unsafe, type);
    }

    private static void restoreServerInstance(Object previous) throws Exception {
        Class<?> vibMcClass = Class.forName("net.vibmc.server.VibMC");
        Field instanceField = vibMcClass.getDeclaredField("instance");
        instanceField.setAccessible(true);
        instanceField.set(null, previous);
    }

    private static void markDead(ServerPlayer player) throws Exception {
        player.setHealth(0.0f);
        Class<?> entityClass = Class.forName("net.vibmc.entity.Entity");
        Field aliveField = entityClass.getDeclaredField("alive");
        aliveField.setAccessible(true);
        aliveField.set(player, false);
    }

    private static void setDeclaredField(Class<?> type, String name, Object target, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @SuppressWarnings("unchecked")
    private static void register(PlayerManager manager, ServerPlayer player) throws Exception {
        Field playersField = PlayerManager.class.getDeclaredField("players");
        playersField.setAccessible(true);
        ((Map<UUID, ServerPlayer>) playersField.get(manager)).put(player.getUuid(), player);
        Field byNameField = PlayerManager.class.getDeclaredField("byName");
        byNameField.setAccessible(true);
        ((Map<String, ServerPlayer>) byNameField.get(manager))
                .put(player.getUsername().toLowerCase(ROOT), player);
    }

    private static int indexOf(List<PacketWrapper<?>> packets, Class<? extends PacketWrapper<?>> type, int entityId) {
        for (int i = 0; i < packets.size(); i++) {
            PacketWrapper<?> packet = packets.get(i);
            if (packet instanceof WrapperPlayServerDestroyEntities) {
                WrapperPlayServerDestroyEntities destroy = (WrapperPlayServerDestroyEntities) packet;
                for (int id : destroy.getEntityIds()) {
                    if (id == entityId) return i;
                }
            }
        }
        return -1;
    }

    private static int indexOfSpawn(List<PacketWrapper<?>> packets, int entityId) {
        for (int i = 0; i < packets.size(); i++) {
            PacketWrapper<?> packet = packets.get(i);
            if (packet instanceof WrapperPlayServerSpawnEntity) {
                WrapperPlayServerSpawnEntity spawn = (WrapperPlayServerSpawnEntity) packet;
                if (spawn.getEntityId() == entityId && spawn.getEntityType() == EntityTypes.PLAYER) return i;
            }
        }
        return -1;
    }

    private static final class RecordingUser extends User {
        private final List<PacketWrapper<?>> sent = new ArrayList<>();

        private RecordingUser(Object channel, ClientVersion version, String name) {
            super(channel, ConnectionState.PLAY, version, new UserProfile(UUID.randomUUID(), name));
        }

        private void clear() { sent.clear(); }

        @Override
        public void sendPacket(PacketWrapper<?> wrapper) {
            sent.add(wrapper);
        }
    }
}
