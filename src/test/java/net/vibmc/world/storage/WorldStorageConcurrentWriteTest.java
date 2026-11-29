package net.vibmc.world.storage;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.entity.Entity;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.inventory.Inventory;
import net.vibmc.world.BlockEntities;
import net.vibmc.world.Blocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression coverage for the fixed-temp concurrent-write races (#428/#484/#492).
 * Each writer must use its own same-directory temp file, allow both snapshots to be
 * completed before either is moved, and clean up its temp file afterwards.
 */
class WorldStorageConcurrentWriteTest {
    private static final int BLOCKS_PER_CHUNK = 16 * 16 * 384;
    private static final int TIMEOUT_SECONDS = 10;

    @FunctionalInterface
    private interface Write {
        void run(WorldStorage storage) throws IOException;
    }

    private static final class OverlapStorage extends WorldStorage {
        private final CountDownLatch arrived;
        private final CountDownLatch release;
        private final Set<Path> temps;

        OverlapStorage(String levelName, CountDownLatch arrived, CountDownLatch release, Set<Path> temps) {
            super(levelName);
            this.arrived = arrived;
            this.release = release;
            this.temps = temps;
        }

        @Override
        void beforeMove(Path temporary, Path target) throws IOException {
            temps.add(temporary.toAbsolutePath().normalize());
            arrived.countDown();
            try {
                if (!release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    throw new IOException("timed out waiting for the overlapping writer");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted in beforeMove", e);
            }
        }
    }

    private static final class FailingStorage extends WorldStorage {
        FailingStorage(String levelName) {
            super(levelName);
        }

        @Override
        void beforeMove(Path temporary, Path target) throws IOException {
            throw new IOException("simulated failure before move");
        }
    }

    /** Runs two writes against the same world, holding both at beforeMove before either moves. */
    private static Set<Path> overlap(Path dir, Write first, Write second) throws Exception {
        String levelName = dir.resolve("world").toString();
        CountDownLatch arrived = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        Set<Path> temps = ConcurrentHashMap.newKeySet();
        WorldStorage a = new OverlapStorage(levelName, arrived, release, temps);
        WorldStorage b = new OverlapStorage(levelName, arrived, release, temps);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> firstResult = pool.submit(() -> { first.run(a); return null; });
            Future<?> secondResult = pool.submit(() -> { second.run(b); return null; });
            assertTrue(arrived.await(TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "both writers must reach beforeMove before either snapshot is moved");
            release.countDown();
            firstResult.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            secondResult.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        return temps;
    }

    private static void assertUniqueTemps(Set<Path> temps, Path expectedDir, String prefix) {
        assertEquals(2, temps.size(), "concurrent writers must not share a temp file: " + temps);
        for (Path temp : temps) {
            assertEquals(expectedDir.toAbsolutePath().normalize(), temp.getParent(),
                    "temp must be in the destination directory so the move stays atomic");
            assertTrue(temp.getFileName().toString().startsWith(prefix), "unexpected temp name " + temp);
            assertTrue(temp.getFileName().toString().endsWith(".tmp"), "unexpected temp name " + temp);
            assertTrue(Files.notExists(temp), "temp file must be removed after the move: " + temp);
        }
    }

    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    private static BlockEntities chestWith(ItemType type, int amount) {
        BlockEntities entities = new BlockEntities();
        entities.container(1, 64, 1, "Chest", BlockEntities.CHEST_SIZE).setSlot(0, stack(type, amount));
        return entities;
    }

    private static ItemEntity drop(ItemType type, int amount) {
        return new ItemEntity(null, stack(type, amount), 1.0, 64.0, 2.0, null);
    }

    private static WrappedBlockState[] chunkWith(WrappedBlockState marker) {
        WrappedBlockState[] blocks = new WrappedBlockState[BLOCKS_PER_CHUNK];
        Arrays.fill(blocks, Blocks.state("air"));
        blocks[0] = marker;
        return blocks;
    }

    @Test
    void concurrentLevelWritesKeepOneCompleteSnapshot(@TempDir Path dir) throws Exception {
        Set<Path> temps = overlap(dir,
                s -> s.writeLevel(new LevelData(11L, 111L, 1111L, "clear")),
                s -> s.writeLevel(new LevelData(22L, 222L, 2222L, "rain")));

        LevelData read = new WorldStorage(dir.resolve("world").toString()).readLevel();
        if (read.seed() == 11L) {
            assertEquals(111L, read.worldTime());
            assertEquals(1111L, read.timeOfDay());
            assertEquals("clear", read.weather());
        } else {
            assertEquals(22L, read.seed());
            assertEquals(222L, read.worldTime());
            assertEquals(2222L, read.timeOfDay());
            assertEquals("rain", read.weather());
        }
        assertUniqueTemps(temps, dir.resolve("world"), "level.dat-");
    }

    @Test
    void concurrentContainerWritesKeepOneCompleteSnapshot(@TempDir Path dir) throws Exception {
        Set<Path> temps = overlap(dir,
                s -> s.writeContainers(chestWith(ItemTypes.DIAMOND, 7)),
                s -> s.writeContainers(chestWith(ItemTypes.EMERALD, 3)));

        BlockEntities restored = new BlockEntities();
        new WorldStorage(dir.resolve("world").toString()).readContainers(restored);
        net.vibmc.inventory.Inventory chest = restored.existing(1, 64, 1);
        assertNotNull(chest, "one complete container snapshot must survive");
        ItemStack item = chest.getSlot(0);
        if (item.getType() == ItemTypes.DIAMOND) {
            assertEquals(7, item.getAmount(), "a snapshot must not be partially overwritten");
        } else {
            assertEquals(ItemTypes.EMERALD, item.getType());
            assertEquals(3, item.getAmount());
        }
        assertUniqueTemps(temps, dir.resolve("world"), "containers.dat-");
    }

    @Test
    void concurrentEntityWritesKeepOneCompleteSnapshot(@TempDir Path dir) throws Exception {
        Set<Path> temps = overlap(dir,
                s -> s.writeEntities(Collections.singletonList(drop(ItemTypes.DIAMOND, 7))),
                s -> s.writeEntities(Collections.singletonList(drop(ItemTypes.EMERALD, 3))));

        List<Entity> restored = new WorldStorage(dir.resolve("world").toString()).readEntities(null);
        assertEquals(1, restored.size(), "one complete entity snapshot must survive");
        ItemStack item = ((ItemEntity) restored.get(0)).stack();
        if (item.getType() == ItemTypes.DIAMOND) {
            assertEquals(7, item.getAmount(), "a snapshot must not be partially overwritten");
        } else {
            assertEquals(ItemTypes.EMERALD, item.getType());
            assertEquals(3, item.getAmount());
        }
        assertUniqueTemps(temps, dir.resolve("world"), "entities.dat-");
    }

    @Test
    void concurrentChunkWritesKeepOneCompleteSnapshot(@TempDir Path dir) throws Exception {
        Set<Path> temps = overlap(dir,
                s -> s.writeChunk(9, 9, chunkWith(Blocks.state("bedrock"))),
                s -> s.writeChunk(9, 9, chunkWith(Blocks.state("diorite"))));

        WrappedBlockState[] read = new WorldStorage(dir.resolve("world").toString()).readChunk(9, 9);
        assertNotNull(read, "one complete chunk snapshot must survive");
        if (!Blocks.state("bedrock").equals(read[0])) {
            assertEquals(Blocks.state("diorite"), read[0], "a snapshot must not be partially overwritten");
        }
        for (int i = 1; i < read.length; i++) {
            assertEquals(Blocks.state("air"), read[i], "unexpected block at index " + i);
        }
        assertUniqueTemps(temps, dir.resolve("world").resolve("region"), "r.9.9.chunk-");
    }

    @Test
    void failedWritesCleanUpTheirOwnTempFiles(@TempDir Path dir) throws Exception {
        String levelName = dir.resolve("world").toString();
        WorldStorage storage = new WorldStorage(levelName);
        storage.prepare();
        storage.writeLevel(new LevelData(33L, 333L, 3333L, "clear"));
        storage.writeContainers(chestWith(ItemTypes.DIAMOND, 5));
        storage.writeEntities(Collections.singletonList(drop(ItemTypes.COAL, 4)));
        storage.writeChunk(4, 4, chunkWith(Blocks.state("bedrock")));

        WorldStorage failing = new FailingStorage(levelName);
        assertThrows(IOException.class, () -> failing.writeLevel(new LevelData(44L, 444L, 4444L, "rain")));
        assertThrows(IOException.class, () -> failing.writeContainers(chestWith(ItemTypes.EMERALD, 9)));
        assertThrows(IOException.class, () -> failing.writeEntities(Collections.singletonList(drop(ItemTypes.EMERALD, 9))));
        assertThrows(IOException.class, () -> failing.writeChunk(4, 4, chunkWith(Blocks.state("diorite"))));

        try (Stream<Path> files = Files.walk(dir)) {
            assertTrue(files.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")),
                    "every failed write must delete its temp file");
        }
        WorldStorage verify = new WorldStorage(levelName);
        assertEquals(33L, verify.readLevel().seed());
        BlockEntities restored = new BlockEntities();
        verify.readContainers(restored);
        assertEquals(5, restored.existing(1, 64, 1).getSlot(0).getAmount());
        List<Entity> entities = verify.readEntities(null);
        assertEquals(1, entities.size());
        assertEquals(4, ((ItemEntity) entities.get(0)).stack().getAmount());
        assertEquals(Blocks.state("bedrock"), verify.readChunk(4, 4)[0]);
    }
}
