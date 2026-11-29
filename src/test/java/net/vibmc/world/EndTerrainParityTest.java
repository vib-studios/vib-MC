package net.vibmc.world;

import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EndTerrainParityTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void chunkZeroZeroMatchesVanilla263Seed260301SampleColumns() {
        World world = new World(260301L, "end-parity",
                new WorldStorage(temporaryDirectory.resolve("end-parity").toString()),
                WorldEnvironment.END, true, "default");
        WorldChunk chunk = world.getChunk(0, 0);

        assertColumn(chunk, 0, 0, 11, 62);
        assertColumn(chunk, 8, 8, 11, 63);
        assertColumn(chunk, 15, 15, 12, 62);
        assertColumn(chunk, 0, 15, 12, 60);
        assertColumn(chunk, 15, 0, 11, 63);
    }

    private static void assertColumn(WorldChunk chunk, int x, int z, int bottom, int top) {
        int actualBottom = Integer.MAX_VALUE, actualTop = Integer.MIN_VALUE;
        for (int y = 0; y < 128; y++) {
            boolean solid = Blocks.same(chunk.getBlock(x, y, z), Blocks.state("end_stone"));
            if (solid) { actualBottom = Math.min(actualBottom, y); actualTop = Math.max(actualTop, y); }
        }
        for (int y = 0; y < 128; y++) {
            boolean solid = Blocks.same(chunk.getBlock(x, y, z), Blocks.state("end_stone"));
            boolean expected = y >= bottom && y <= top;
            assertEquals(expected, solid, "mismatch at " + x + "," + y + "," + z + " actualBottom="+actualBottom+" actualTop="+actualTop);
        }
        assertTrue(bottom >= 0 && top < 128);
    }
}
