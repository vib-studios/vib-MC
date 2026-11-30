package net.vibmc.world.storage;

import org.junit.jupiter.api.Test;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;
import net.vibmc.world.WorldChunk;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldStorageTest {
    private static final int BLOCKS_PER_CHUNK = 16 * 16 * 384;

    private WorldStorage storageIn(Path dir) {
        return new WorldStorage(dir.resolve("world").toString());
    }

    @Test
    void prepareCreatesWorldAndRegionDirectories(@TempDir Path dir) throws IOException {
        WorldStorage storage = storageIn(dir);
        storage.prepare();

        assertTrue(Files.isDirectory(dir.resolve("world")));
        assertTrue(Files.isDirectory(dir.resolve("world").resolve("region")));
    }

    @Test
    void levelDataSurvivesARoundTrip(@TempDir Path dir) throws IOException {
        WorldStorage storage = storageIn(dir);
        storage.writeLevel(new LevelData(42L, 1234L, 15000L, "rain"));

        LevelData read = new WorldStorage(dir.resolve("world").toString()).readLevel();

        assertEquals(42L, read.seed());
        assertEquals(1234L, read.worldTime());
        assertEquals(15000L, read.timeOfDay());
        assertEquals("rain", read.weather());
    }

    @Test
    void chunkBlocksSurviveARoundTrip(@TempDir Path dir) throws IOException {
        WorldStorage storage = storageIn(dir);
        WrappedBlockState[] blocks = new WrappedBlockState[BLOCKS_PER_CHUNK];
        for (int i = 0; i < blocks.length; i++) {
            blocks[i] = new com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState[]{Blocks.state("air"),Blocks.state("stone"),Blocks.state("grass_block"),Blocks.state("dirt"),Blocks.state("oak_log"),Blocks.state("oak_leaves"),Blocks.state("water"),Blocks.state("lava"),Blocks.state("chest"),Blocks.state("furnace"),Blocks.state("crafting_table"),Blocks.state("oak_door"),Blocks.state("oak_trapdoor"),Blocks.state("sand"),Blocks.state("gravel"),Blocks.state("bedrock"),Blocks.state("andesite"),Blocks.state("diorite")}[i % 18];
        }

        storage.writeChunk(3, -2, blocks);
        WrappedBlockState[] read = new WorldStorage(dir.resolve("world").toString()).readChunk(3, -2);

        assertArrayEquals(blocks, read);
    }

    @Test
    void negativeChunkCoordinatesRoundTrip(@TempDir Path dir) throws IOException {
        WorldStorage storage = storageIn(dir);
        WrappedBlockState[] blocks = new WrappedBlockState[BLOCKS_PER_CHUNK];
        java.util.Arrays.fill(blocks,Blocks.state("air"));
        blocks[0] = Blocks.state("bedrock");

        storage.writeChunk(-7, -13, blocks);

        assertTrue(storage.hasChunk(-7, -13));
        assertArrayEquals(blocks, storage.readChunk(-7, -13));
    }

    @Test
    void unsavedChunkReadsAsNull(@TempDir Path dir) throws IOException {
        WorldStorage storage = storageIn(dir);
        storage.prepare();

        assertNull(storage.readChunk(0, 0));
        assertTrue(!storage.hasChunk(0, 0));
    }

    @Test
    void corruptChunkIsReportedRatherThanReturningGarbage(@TempDir Path dir) throws IOException {
        WorldStorage storage = storageIn(dir);
        storage.prepare();
        Files.write(dir.resolve("world").resolve("region").resolve("r.1.1.chunk"),
                "definitely not a chunk".getBytes(StandardCharsets.UTF_8));

        assertThrows(IOException.class, () -> storage.readChunk(1, 1));
    }

    @Test
    void chunkStoredUnderDifferentCoordinatesIsRejected(@TempDir Path dir) throws IOException {
        WorldStorage storage = storageIn(dir);
        storage.writeChunk(2, 2, emptyStates(BLOCKS_PER_CHUNK));

        Path region = dir.resolve("world").resolve("region");
        Files.move(region.resolve("r.2.2.chunk"), region.resolve("r.5.5.chunk"));

        assertThrows(IOException.class, () -> storage.readChunk(5, 5));
    }

    @Test
    void writingLeavesNoTemporaryFilesBehind(@TempDir Path dir) throws IOException {
        WorldStorage storage = storageIn(dir);
        storage.writeLevel(new LevelData(1L, 0L, 0L, "clear"));
        storage.writeChunk(0, 0, emptyStates(BLOCKS_PER_CHUNK));

        try (java.util.stream.Stream<Path> files = Files.walk(dir)) {
            assertTrue(files.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")));
        }
    }

    @Test
    void wrongBlockCountIsRejected(@TempDir Path dir) {
        WorldStorage storage = storageIn(dir);

        assertThrows(IOException.class, () -> storage.writeChunk(0, 0, emptyStates(10)));
    }

    @Test
    void levelDataWithTrailingBytesIsRejected(@TempDir Path dir) throws IOException {
        WorldStorage storage = storageIn(dir);
        storage.writeLevel(new LevelData(7L, 8L, 9L, "clear"));
        Path level = dir.resolve("world").resolve("level.dat");
        byte[] bytes = Files.readAllBytes(level);
        byte[] extended = new byte[bytes.length + 1];
        System.arraycopy(bytes, 0, extended, 0, bytes.length);
        extended[bytes.length] = 1;
        Files.write(level, extended);

        assertThrows(IOException.class, storage::readLevel,
                "trailing bytes indicate corruption, not a valid level.dat");
    }

    @Test
    void writeEntitiesRejectsOversizedCollections(@TempDir Path dir) {
        WorldStorage storage = storageIn(dir);
        java.util.ArrayList<net.vibmc.entity.Entity> entities = new java.util.ArrayList<>();
        net.vibmc.world.World world = new net.vibmc.world.World(1L, dir.resolve("world").toString(), storage);
        for (int i = 0; i < (1 << 16) + 1; i++) {
            entities.add(new net.vibmc.entity.mob.ItemEntity(world,
                    com.github.retrooper.packetevents.protocol.item.ItemStack.builder()
                            .type(com.github.retrooper.packetevents.protocol.item.type.ItemTypes.DIRT)
                            .amount(1)
                            .version(com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_12_2)
                            .build(),
                    i, 64, 0, null));
        }

        IOException ex = assertThrows(IOException.class, () -> storage.writeEntities(entities));
        assertTrue(ex.getMessage().contains("too many entities to save"));
    }

    private static WrappedBlockState[] emptyStates(int size) {
        WrappedBlockState[] states = new WrappedBlockState[size];
        java.util.Arrays.fill(states, Blocks.state("air"));
        return states;
    }

    @Test
    void readsLegacy256ChunkIntoExpandedWorld(@TempDir Path tempDir) throws Exception {
        Path root = tempDir.resolve("legacy-world");
        Files.createDirectories(root.resolve("region"));
        WrappedBlockState[] legacy = new WrappedBlockState[16 * 16 * 256];
        Arrays.fill(legacy, Blocks.state("air"));
        legacy[0] = Blocks.state("bedrock"); // y=0 in legacy layout
        int legacyTop = ((255 * 16) + 0) * 16 + 0;
        legacy[legacyTop] = Blocks.state("oak_log");
        Path chunk = root.resolve("region").resolve("r.0.0.chunk");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(chunk))))) {
            out.writeInt(0x5642434B);
            out.writeInt(3); // legacy 256-high chunk version
            out.writeInt(0);
            out.writeInt(0);
            for (int i = 0; i < legacy.length; i++) out.writeInt(legacy[i].getGlobalId());
        }
        WorldStorage storage = new WorldStorage(root.toString());
        WrappedBlockState[] loaded = storage.readChunk(0, 0);
        assertNotNull(loaded);
        assertEquals(16 * 16 * 384, loaded.length);
        int y0 = ((0 - WorldChunk.MIN_Y) * 16 + 0) * 16 + 0;
        int y255 = ((255 - WorldChunk.MIN_Y) * 16 + 0) * 16 + 0;
        int yNeg1 = (((-1) - WorldChunk.MIN_Y) * 16 + 0) * 16 + 0;
        assertEquals(Blocks.state("bedrock").getGlobalId(), loaded[y0].getGlobalId());
        assertEquals(Blocks.state("oak_log").getGlobalId(), loaded[y255].getGlobalId());
        assertEquals(Blocks.state("air").getGlobalId(), loaded[yNeg1].getGlobalId());
    }

    @Test
    void readsBaseVersion2LevelData(@TempDir Path tempDir) throws Exception {
        Path root = tempDir.resolve("base-level");
        Files.createDirectories(root);
        Path level = root.resolve("level.dat");
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(level))) {
            out.writeInt(0x56424C56);
            out.writeInt(2);
            out.writeLong(123L);
            out.writeLong(456L);
            out.writeLong(789L);
            byte[] weather = "rain".getBytes(StandardCharsets.UTF_8);
            out.writeShort(weather.length);
            out.write(weather);
        }

        LevelData loaded = new WorldStorage(root.toString()).readLevel();
        assertEquals(123L, loaded.seed());
        assertEquals(456L, loaded.worldTime());
        assertEquals(789L, loaded.timeOfDay());
        assertEquals("rain", loaded.weather());
    }

    @Test
    void readsBaseVersion2ChunkIntoExpandedWorld(@TempDir Path tempDir) throws Exception {
        Path root = tempDir.resolve("base-world");
        Files.createDirectories(root.resolve("region"));
        WrappedBlockState[] legacy = new WrappedBlockState[16 * 16 * 256];
        Arrays.fill(legacy, Blocks.state("air"));
        legacy[0] = Blocks.state("bedrock");
        legacy[((255 * 16) + 0) * 16 + 0] = Blocks.state("oak_log");
        Path chunk = root.resolve("region").resolve("r.0.0.chunk");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new GZIPOutputStream(Files.newOutputStream(chunk))))) {
            out.writeInt(0x5642434B);
            out.writeInt(2); // base 256-high chunk version
            out.writeInt(0);
            out.writeInt(0);
            for (WrappedBlockState state : legacy) out.writeInt(state.getGlobalId());
        }

        WrappedBlockState[] loaded = new WorldStorage(root.toString()).readChunk(0, 0);
        assertNotNull(loaded);
        assertEquals(BLOCKS_PER_CHUNK, loaded.length);
        int y0 = ((0 - WorldChunk.MIN_Y) * 16 + 0) * 16 + 0;
        int y255 = ((255 - WorldChunk.MIN_Y) * 16 + 0) * 16 + 0;
        int yNeg1 = (((-1) - WorldChunk.MIN_Y) * 16 + 0) * 16 + 0;
        assertEquals(Blocks.state("bedrock").getGlobalId(), loaded[y0].getGlobalId());
        assertEquals(Blocks.state("oak_log").getGlobalId(), loaded[y255].getGlobalId());
        assertEquals(Blocks.state("air").getGlobalId(), loaded[yNeg1].getGlobalId());
    }
}
