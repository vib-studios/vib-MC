package net.vibmc.world;

import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Deterministic regression tests for lost-cache-race handling in {@link ChunkManager}. */
class ChunkManagerConcurrencyFixTest {
    private static final long SEED = 246813579L;

    @SuppressWarnings("unchecked")
    private static Map<Long, WorldChunk> loadedChunks(ChunkManager manager) throws Exception {
        Field field = ChunkManager.class.getDeclaredField("loadedChunks");
        field.setAccessible(true);
        return (Map<Long, WorldChunk>) field.get(manager);
    }

    @Test
    void promotionKeepsCacheWinnerAndMergesDecorationEdits(@TempDir Path dir) throws Exception {
        String name = dir.resolve("world").toString();
        World world = new World(SEED, name, new WorldStorage(name));
        ChunkManager manager = world.chunkManager();
        long key = ChunkManager.chunkKey(0, 0);

        WorldChunk pending = world.chunkForDecoration(0, 0);
        pending.setBlock(5, 40, 7, Blocks.state("chest"));

        // Recreate the state a concurrent getChunk can leave behind: a freshly created chunk
        // won the cache entry while the decoration chunk was being promoted.
        WorldChunk authoritative = WorldChunk.generate(world, 0, 0);
        authoritative.setBlock(9, 40, 9, Blocks.state("diamond_ore"));
        loadedChunks(manager).put(key, authoritative);

        WorldChunk returned = world.getChunk(0, 0);

        assertSame(authoritative, returned, "the existing cache entry stays authoritative");
        assertEquals(Blocks.state("chest"), authoritative.getBlock(5, 40, 7),
                "decoration edits must be merged into the authoritative chunk");
        assertEquals(Blocks.state("diamond_ore"), authoritative.getBlock(9, 40, 9),
                "the authoritative chunk's own edits must survive");
        assertFalse(loadedChunks(manager).containsValue(pending),
                "the decoration chunk must not become a second cached instance");
        assertTrue(pending.isDirty(), "the losing chunk keeps its dirty state for later writes");
    }

    @Test
    void evictedChunkCollisionMergesIntoAuthoritativeAndKeepsStaleWrites(@TempDir Path dir) throws Exception {
        String name = dir.resolve("world").toString();
        World world = new World(SEED, name, new WorldStorage(name));
        ChunkManager manager = world.chunkManager();
        long key = ChunkManager.chunkKey(0, 0);
        WorldChunk authoritative = world.getChunk(0, 0);

        WorldChunk stale = WorldChunk.generate(world, 0, 0);
        stale.setBlock(2, 40, 2, Blocks.state("emerald_ore"));
        stale.attachToManager(manager);
        stale.markEvicted();

        manager.reregisterEvictedChunk(stale);

        assertSame(authoritative, loadedChunks(manager).get(key));
        assertEquals(Blocks.state("emerald_ore"), authoritative.getBlock(2, 40, 2));
        assertTrue(stale.isDirty(), "the evicted chunk remains dirty and evicted");

        // A stale reference written after the collision must still reach the authoritative chunk.
        stale.setBlock(4, 40, 4, Blocks.state("lapis_ore"));
        assertEquals(Blocks.state("lapis_ore"), authoritative.getBlock(4, 40, 4));
        assertSame(authoritative, loadedChunks(manager).get(key),
                "stale writes must not install a duplicate cache entry");
    }

    @Test
    void unloadLostRaceMergesDirtyChunkIntoCacheWinner(@TempDir Path dir) throws Exception {
        String name = dir.resolve("world").toString();
        GateStorage storage = new GateStorage(name);
        World world = new World(SEED, name, storage);
        ChunkManager manager = world.chunkManager();
        WorldChunk original = world.getChunk(0, 0);
        original.setBlock(3, 40, 3, Blocks.state("gold_ore"));
        long key = ChunkManager.chunkKey(0, 0);
        Map<Long, WorldChunk> loaded = loadedChunks(manager);

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        storage.gate(entered, release);
        AtomicInteger result = new AtomicInteger(-1);
        Thread unloader = new Thread(() -> result.set(manager.unloadExcept(k -> false, true)), "unload-lost-race-test");
        unloader.start();
        assertTrue(entered.await(5, TimeUnit.SECONDS), "unload should reach the chunk write");

        // Replace the cache entry while the unload is inside the gated write, so its later
        // remove(key, chunk) loses the race with a different authoritative instance.
        WorldChunk authoritative = WorldChunk.generate(world, 0, 0);
        loaded.put(key, authoritative);
        release.countDown();
        unloader.join(5000);
        assertFalse(unloader.isAlive(), "unload must not deadlock after losing the cache race");
        assertEquals(0, result.get(), "the losing chunk must not be counted as unloaded");

        assertEquals(Blocks.state("gold_ore"), authoritative.getBlock(3, 40, 3),
                "the dirty chunk's edit must be merged into the cache winner");
        assertTrue(original.isDirty(), "the losing chunk stays dirty for reconciliation");
        assertSame(authoritative, loaded.get(key));
    }

    /** Storage that pauses inside a write so a cache race can be set up deterministically. */
    private static final class GateStorage extends WorldStorage {
        private CountDownLatch entered;
        private CountDownLatch release;

        GateStorage(String levelName) {
            super(levelName);
        }

        void gate(CountDownLatch entered, CountDownLatch release) {
            this.entered = entered;
            this.release = release;
        }

        @Override
        public void writeChunk(int chunkX, int chunkZ,
                               com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState[] blocks)
                throws IOException {
            CountDownLatch waitFor = release;
            if (waitFor != null) {
                entered.countDown();
                try {
                    if (!waitFor.await(5, TimeUnit.SECONDS)) {
                        throw new IOException("timed out waiting for test gate");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException(e);
                }
            }
            super.writeChunk(chunkX, chunkZ, blocks);
        }
    }
}
