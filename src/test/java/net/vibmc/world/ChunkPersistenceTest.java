package net.vibmc.world;

import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkPersistenceTest {
    private static final long SEED = 987654321L;

    private World worldIn(Path dir) {
        String name = dir.resolve("world").toString();
        return new World(SEED, name, new WorldStorage(name));
    }

    @Test
    void generatedChunkIsDirtyAndSavesOnce(@TempDir Path dir) {
        World world = worldIn(dir);
        WorldChunk chunk = world.getChunk(0, 0);

        assertTrue(chunk.isDirty(), "a freshly generated chunk has never been written");
        assertEquals(1, world.chunkManager().saveAll());
        assertFalse(chunk.isDirty());
        assertEquals(0, world.chunkManager().saveAll(), "an unchanged chunk is not rewritten");
    }

    @Test
    void placedBlocksSurviveAReload(@TempDir Path dir) {
        World first = worldIn(dir);
        WorldChunk chunk = first.getChunk(3, -2);
        com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState generated = chunk.getBlock(9, 0, 9);
        chunk.setBlock(5, 40, 7, Blocks.state("chest"));
        first.chunkManager().saveAll();

        World reloaded = worldIn(dir);
        WorldChunk restored = reloaded.getChunk(3, -2);

        assertEquals(Blocks.state("chest"), restored.getBlock(5, 40, 7));
        assertEquals(generated, restored.getBlock(9, 0, 9), "generated terrain is preserved too");
        assertFalse(restored.isDirty(), "a chunk read from disk starts clean");
    }

    @Test
    void chunkNotOnDiskIsStillGenerated(@TempDir Path dir) {
        World world = worldIn(dir);
        WorldChunk chunk = world.getChunk(64, 64);

        assertEquals(Blocks.state("bedrock"), chunk.getBlock(0, world.getMinY(), 0));
        assertTrue(chunk.isDirty());
    }

    @Test
    void unreadableChunkFallsBackToGeneration(@TempDir Path dir) throws IOException {
        World world = worldIn(dir);
        world.getChunk(1, 1);
        world.chunkManager().saveAll();

        Path region = dir.resolve("world").resolve("region").resolve("r.1.1.chunk");
        java.nio.file.Files.write(region, new byte[]{1, 2, 3});

        World reloaded = worldIn(dir);
        WorldChunk chunk = reloaded.getChunk(1, 1);

        assertEquals(Blocks.state("bedrock"), chunk.getBlock(0, reloaded.getMinY(), 0),
                "a damaged chunk regenerates instead of taking the server down");
    }

    @Test
    void setBlockOnlyMarksDirtyWhenSomethingChanges(@TempDir Path dir) {
        World world = worldIn(dir);
        WorldChunk chunk = world.getChunk(0, 0);
        world.chunkManager().saveAll();
        assertFalse(chunk.isDirty());

        com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState existing = chunk.getBlock(4, 0, 4);
        chunk.setBlock(4, 0, 4, existing);
        assertFalse(chunk.isDirty(), "rewriting the same block is not a change");

        assertNotEquals(Blocks.state("lava"), existing);
        chunk.setBlock(4, 0, 4, Blocks.state("lava"));
        assertTrue(chunk.isDirty());
    }

    @Test
    void unsavedChunkCountTracksPendingWork(@TempDir Path dir) {
        World world = worldIn(dir);
        world.getChunk(0, 0);
        world.getChunk(0, 1);

        assertEquals(2, world.chunkManager().getUnsavedChunkCount());
        world.chunkManager().saveAll();
        assertEquals(0, world.chunkManager().getUnsavedChunkCount());
    }

    @Test
    void unloadingWritesDirtyChunksAndDropsThem(@TempDir Path dir) {
        World world = worldIn(dir);
        world.getChunk(0, 0).setBlock(1, 100, 1, Blocks.state("glass"));
        world.getChunk(5, 5);
        long kept = ChunkManager.chunkKey(5, 5);

        assertEquals(1, world.chunkManager().unloadExcept(key -> key == kept, true));
        assertEquals(1, world.chunkManager().getLoadedChunkCount());
        assertEquals(Blocks.state("glass"), world.getChunk(0, 0).getBlock(1, 100, 1),
                "an unloaded chunk comes back from disk with its changes");
    }

    @Test
    void unloadingWithSavingOffKeepsUnsavedChunks(@TempDir Path dir) {
        World world = worldIn(dir);
        world.getChunk(0, 0);
        assertEquals(0, world.chunkManager().unloadExcept(key -> false, false),
                "with saving off an unsaved chunk would be lost, so it stays");
        world.chunkManager().saveAll();
        assertEquals(1, world.chunkManager().unloadExcept(key -> false, false), "once saved it can go");
    }

    @Test
    void unloadingWithSavingOffKeepsLiveMutationDuringUnload(@TempDir Path dir) throws Exception {
        String name = dir.resolve("world").toString();
        GateStorage storage = new GateStorage(name);
        World world = new World(SEED, name, storage);
        WorldChunk chunk = world.getChunk(0, 0);
        world.chunkManager().saveAll();
        assertFalse(chunk.isDirty());

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        storage.gateWrites(entered, release);

        AtomicInteger written = new AtomicInteger(-1);
        Thread saver = new Thread(() -> written.set(world.chunkManager().saveAll()), "chunk-saving-off-race-test");
        chunk.setBlock(2, 64, 2, Blocks.state("glass")); // makes dirty; next save will gate
        saver.start();
        assertTrue(entered.await(5, TimeUnit.SECONDS), "saveAll should reach the chunk write");

        assertEquals(0, world.chunkManager().unloadExcept(key -> false, false),
                "saving-off unload must not drop a chunk whose state became dirty in parallel");
        assertEquals(1, world.chunkManager().getLoadedChunkCount());

        release.countDown();
        saver.join(5000);
        assertFalse(saver.isAlive());
        assertEquals(1, written.get());

        storage.clearGate();
        world.chunkManager().saveAll();
        World reloaded = new World(SEED, name, new WorldStorage(name));
        assertEquals(Blocks.state("glass"), reloaded.getChunk(0, 0).getBlock(2, 64, 2));
    }

    @Test
    void mutationDuringSaveStaysDirtyAndUnloadSkipsInFlightSave(@TempDir Path dir) throws Exception {
        String name = dir.resolve("world").toString();
        GateStorage storage = new GateStorage(name);
        World world = new World(SEED, name, storage);
        WorldChunk chunk = world.getChunk(0, 0);

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        storage.gateWrites(entered, release);
        AtomicInteger written = new AtomicInteger(-1);
        Thread saver = new Thread(() -> written.set(world.chunkManager().saveAll()), "chunk-save-race-test");
        saver.start();

        assertTrue(entered.await(5, TimeUnit.SECONDS), "saveAll should reach the chunk write");
        chunk.setBlock(5, 40, 7, Blocks.state("glass"));
        assertTrue(chunk.isDirty(), "a mutation during I/O must redirty the chunk");
        assertTrue(chunk.isSaveInFlight());
        assertEquals(0, world.chunkManager().unloadExcept(key -> false, true),
                "unloading must skip a chunk whose save is in flight");
        assertEquals(1, world.chunkManager().getLoadedChunkCount());

        release.countDown();
        saver.join(5000);
        assertFalse(saver.isAlive(), "saveAll should finish after the gate is released");
        assertEquals(1, written.get());
        assertFalse(chunk.isSaveInFlight());
        assertTrue(chunk.isDirty(), "the in-flight snapshot is stale, so the chunk stays dirty");

        storage.clearGate();
        assertEquals(1, world.chunkManager().saveAll(), "the next save writes the mutation");
        assertFalse(chunk.isDirty());
        World reloaded = new World(SEED, name, new WorldStorage(name));
        assertEquals(Blocks.state("glass"), reloaded.getChunk(0, 0).getBlock(5, 40, 7));
    }

    @Test
    void failedSaveDuringUnloadKeepsChunkLoadedDirtyAndPersistsLater(@TempDir Path dir) throws Exception {
        String name = dir.resolve("world").toString();
        GateStorage storage = new GateStorage(name);
        storage.setFailWrites(true);
        World world = new World(SEED, name, storage);
        WorldChunk chunk = world.getChunk(0, 0);
        chunk.setBlock(6, 41, 6, Blocks.state("chest"));

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        storage.gateWrites(entered, release);
        AtomicInteger written = new AtomicInteger(-1);
        Thread saver = new Thread(() -> written.set(world.chunkManager().saveAll()), "chunk-failed-save-test");
        saver.start();

        assertTrue(entered.await(5, TimeUnit.SECONDS), "saveAll should reach the failing chunk write");
        assertEquals(0, world.chunkManager().unloadExcept(key -> false, true),
                "a failed in-flight save must not let unload drop the chunk");
        assertEquals(1, world.chunkManager().getLoadedChunkCount());
        assertTrue(chunk.isSaveInFlight());

        release.countDown();
        saver.join(5000);
        assertFalse(saver.isAlive(), "saveAll should finish after the gate is released");
        assertEquals(0, written.get(), "the gated write must fail");
        assertFalse(chunk.isSaveInFlight());
        assertTrue(chunk.isDirty(), "a failed save leaves the chunk dirty");
        assertEquals(1, world.chunkManager().getLoadedChunkCount());

        storage.setFailWrites(false);
        storage.clearGate();
        assertEquals(1, world.chunkManager().saveAll(), "a later successful save persists the pending change");
        assertFalse(chunk.isDirty());
        assertEquals(1, world.chunkManager().unloadExcept(key -> false, true), "a clean chunk can now unload");

        World reloaded = new World(SEED, name, new WorldStorage(name));
        assertEquals(Blocks.state("chest"), reloaded.getChunk(0, 0).getBlock(6, 41, 6));
    }

    @Test
    void runtimeFailureDuringSaveLeavesChunkDirtyAndRetryable(@TempDir Path dir) throws Exception {
        String name = dir.resolve("world").toString();
        RuntimeFailStorage storage = new RuntimeFailStorage(name);
        World world = new World(SEED, name, storage);
        WorldChunk chunk = world.getChunk(0, 0);
        chunk.setBlock(3, 64, 3, Blocks.state("diamond_ore"));

        assertEquals(0, world.chunkManager().saveAll(), "runtime write failure must not count as saved");
        assertFalse(chunk.isSaveInFlight(), "runtime failure must clear save-in-flight");
        assertTrue(chunk.isDirty(), "runtime failure must leave chunk dirty for retry");
        assertEquals(1, world.chunkManager().getLoadedChunkCount());

        storage.setFailWrites(false);
        assertEquals(1, world.chunkManager().saveAll(), "chunk should save after runtime failure clears");
        assertFalse(chunk.isDirty());

        World reloaded = new World(SEED, name, new WorldStorage(name));
        assertEquals(Blocks.state("diamond_ore"), reloaded.getChunk(0, 0).getBlock(3, 64, 3));
    }

    @Test
    void runtimeFailureDuringUnloadSaveKeepsChunkLoadedDirtyAndRetryable(@TempDir Path dir) throws Exception {
        String name = dir.resolve("world").toString();
        RuntimeFailStorage storage = new RuntimeFailStorage(name);
        World world = new World(SEED, name, storage);
        WorldChunk chunk = world.getChunk(0, 0);
        chunk.setBlock(7, 65, 7, Blocks.state("gold_ore"));

        assertEquals(0, world.chunkManager().unloadExcept(key -> false, true),
                "runtime failure during unload save must not drop chunk");
        assertEquals(1, world.chunkManager().getLoadedChunkCount());
        assertFalse(chunk.isSaveInFlight());
        assertTrue(chunk.isDirty());

        storage.setFailWrites(false);
        assertEquals(1, world.chunkManager().saveAll(), "dirty chunk should remain retryable after unload failure");
        World reloaded = new World(SEED, name, new WorldStorage(name));
        assertEquals(Blocks.state("gold_ore"), reloaded.getChunk(0, 0).getBlock(7, 65, 7));
    }

    @Test
    void staleChunkReferenceMutationAfterUnloadIsNotLost(@TempDir Path dir) {
        String name = dir.resolve("world").toString();
        World world = new World(SEED, name, new WorldStorage(name));
        WorldChunk chunk = world.getChunk(4, -3);
        world.chunkManager().saveAll();
        assertFalse(chunk.isDirty());

        assertEquals(1, world.chunkManager().unloadExcept(key -> false, true),
                "clean saved chunk should unload");
        assertEquals(0, world.chunkManager().getLoadedChunkCount());

        // Simulate stale reference held by gameplay code mutating after eviction.
        chunk.setBlock(2, 64, 2, Blocks.state("emerald_ore"));
        assertTrue(chunk.isDirty(), "mutation must dirty evicted chunk");
        assertEquals(1, world.chunkManager().getLoadedChunkCount(),
                "evicted dirty chunk must be re-registered for saving");
        assertEquals(1, world.chunkManager().saveAll(),
                "re-registered dirty chunk must be saved");

        World reloaded = new World(SEED, name, new WorldStorage(name));
        assertEquals(Blocks.state("emerald_ore"), reloaded.getChunk(4, -3).getBlock(2, 64, 2),
                "stale-reference mutation must survive unload/save/reload");
    }

    private static final class RuntimeFailStorage extends WorldStorage {
        private boolean failWrites = true;

        RuntimeFailStorage(String levelName) {
            super(levelName);
        }

        void setFailWrites(boolean failWrites) {
            this.failWrites = failWrites;
        }

        @Override
        public void writeChunk(int chunkX, int chunkZ,
                               com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState[] blocks)
                throws IOException {
            if (failWrites) {
                throw new RuntimeException("simulated runtime chunk write failure");
            }
            super.writeChunk(chunkX, chunkZ, blocks);
        }
    }

    /** Test storage that can pause or fail chunk writes to exercise save/unload races. */
    private static final class GateStorage extends WorldStorage {
        private CountDownLatch entered;
        private CountDownLatch release;
        private boolean failWrites;

        GateStorage(String levelName) {
            super(levelName);
        }

        void gateWrites(CountDownLatch entered, CountDownLatch release) {
            this.entered = entered;
            this.release = release;
        }

        void clearGate() {
            gateWrites(null, null);
        }

        void setFailWrites(boolean failWrites) {
            this.failWrites = failWrites;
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
            if (failWrites) {
                throw new IOException("simulated chunk write failure");
            }
            super.writeChunk(chunkX, chunkZ, blocks);
        }
    }
}
