package net.vibmc.player;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Locale.ROOT;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import com.github.retrooper.packetevents.protocol.player.User;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Map;
import org.junit.jupiter.api.Assertions;

class PlayerManagerJoinChunkStreamRaceTest {

    private Object previousInstance;

    @AfterEach
    void restoreVibmc() throws Exception {
        if (previousInstance != null || getInstanceField().get(null) != null) {
            getInstanceField().set(null, previousInstance);
        }
    }

    @Test
    void concurrentJoinChunkSetupAndTickSendsEachChunkOnce() throws Exception {
        Path dir = Paths.get("build/test-playerdata-join-chunk-race");
        previousInstance = installServerStub(dir, 4);

        World world = new World(77L, "join-chunk-race");
        ServerPlayer player = new ServerPlayer(world, null, "RaceJoin", UUID.randomUUID());
        player.setPosition(8.5, 70.0, 8.5);
        player.resetChunkStreaming();

        RecordingPlayerManager manager = new RecordingPlayerManager(dir);
        register(manager, player);

        int iterations = 200;
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < iterations; i++) {
                synchronized (player) {
                    player.resetChunkStreaming();
                }
                manager.sentChunkKeys.clear();
                manager.duplicateChunkKeys.clear();

                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                Future<?> init = pool.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(5, TimeUnit.SECONDS));
                    manager.sendInitialChunks(player);
                    return null;
                });
                Future<?> tick = pool.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(5, TimeUnit.SECONDS));
                    for (int t = 0; t < 50; t++) {
                        manager.tickAll();
                        Thread.yield();
                    }
                    return null;
                });

                assertTrue(ready.await(5, TimeUnit.SECONDS));
                start.countDown();
                init.get(10, TimeUnit.SECONDS);
                tick.get(10, TimeUnit.SECONDS);

                assertNoDuplicateChunkSends(manager, "iteration " + i);
                assertConsistentChunkState(player, 4, "iteration " + i);
            }
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private static void assertNoDuplicateChunkSends(RecordingPlayerManager manager, String context) {
        assertFalse(manager.sentChunkKeys.isEmpty(), context + ": expected chunk sends");
        assertTrue(manager.duplicateChunkKeys.isEmpty(),
                context + ": duplicate chunk sends " + manager.duplicateChunkKeys);
    }

    private static void assertConsistentChunkState(ServerPlayer player, int viewDistance, String context) {
        int cx = (int) Math.floor(player.getX()) >> 4;
        int cz = (int) Math.floor(player.getZ()) >> 4;
        synchronized (player) {
            int loadedCx = player.getLoadedChunkX();
            int loadedCz = player.getLoadedChunkZ();
            int streamed = player.getStreamedViewDistance();
            assertEquals(cx, loadedCx, context + ": loadedChunkX");
            assertEquals(cz, loadedCz, context + ": loadedChunkZ");
            assertTrue(streamed >= Math.min(1, viewDistance), context + ": streamedViewDistance lower bound");
            assertTrue(streamed <= viewDistance, context + ": streamedViewDistance upper bound");

            // updateChunkStream ramps streamedViewDistance after sending; depending on
            // scheduling, sentChunks may correspond to streamed or streamed-1.
            Set<Long> expectedStreamed = expectedSquare(loadedCx, loadedCz, streamed);
            Set<Long> expectedPrev = streamed > 0 ? expectedSquare(loadedCx, loadedCz, streamed - 1) : expectedStreamed;
            Set<Long> actual = new HashSet<>(player.getSentChunks());
            assertTrue(actual.equals(expectedStreamed) || actual.equals(expectedPrev),
                    context + ": sentChunks/loaded chunk center remain consistent; streamed=" + streamed
                            + " actualSize=" + actual.size()
                            + " expectedSizes=" + expectedPrev.size() + "/" + expectedStreamed.size());
        }
    }

    private static Set<Long> expectedSquare(int cx, int cz, int radius) {
        Set<Long> expected = ConcurrentHashMap.newKeySet();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                expected.add(chunkKey(cx + dx, cz + dz));
            }
        }
        return expected;
    }

    private static long chunkKey(int x, int z) {
        return (((long) x) << 32) ^ (z & 0xffffffffL);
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

    private static Object installServerStub(Path dir, int viewDistance) throws Exception {
        Class<?> vibMcClass = Class.forName("net.vibmc.server.VibMC");
        Class<?> configClass = Class.forName("net.vibmc.server.ServerConfig");
        Files.createDirectories(dir);
        Path props = dir.resolve("server.properties");
        Files.write(props, ("view-distance=" + viewDistance + "\n").getBytes(UTF_8));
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

    private static final class RecordingPlayerManager extends PlayerManager {
        final Set<Long> sentChunkKeys = Collections.newSetFromMap(new ConcurrentHashMap<>());
        final Set<Long> duplicateChunkKeys = Collections.newSetFromMap(new ConcurrentHashMap<>());

        RecordingPlayerManager(Path dir) {
            super(dir);
        }

        @Override
        void sendChunk(ServerPlayer player, World world, int chunkX, int chunkZ) {
            long key = (((long) chunkX) << 32) ^ (chunkZ & 0xffffffffL);
            if (!sentChunkKeys.add(key)) {
                duplicateChunkKeys.add(key);
            }
        }

        @Override
        void sendViewDistance(User user, int distance) {
        }

        @Override
        void sendViewPosition(User user, int chunkX, int chunkZ) {
        }

        @Override
        void sendUnloadChunk(User user, int chunkX, int chunkZ) {
        }
    }
}
