package net.vibmc.world;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** Regression coverage for the height-range symptom reported in #1814/#1815. */
class OverworldHeightRangeParityTest {
    @Test
    void overworldChunkCoversVanillaHeightRange() {
        World world = new World(260301L, "height-parity");

        assertEquals(-64, world.getMinY());
        assertEquals(320, world.getMaxY());

        WorldChunk chunk = world.getChunk(1, 0);
        assertEquals(16 * 16 * (320 - (-64)), chunk.blocks().length);
        assertEquals("bedrock", chunk.getBlock(0, -64, 0).getType().getName().toString());
        assertEquals("air", chunk.getBlock(0, 319, 0).getType().getName().toString());
        assertNotEquals("bedrock", chunk.getBlock(1, 0, 0).getType().getName().toString(),
                "the old 0..255 height offset put bedrock at y=0");
    }

    @Test
    void reportedOverworldChunksCoverVanillaHeightRange() {
        World world = new World(260301L, "height-parity-batch");
        int[][] chunks = {{-1, 0}, {20, 20}, {1, 1}, {5, 5}, {-5, 5}, {50, 0},
                {0, -50}, {2, 0}, {-1, -1}, {0, 1}, {0, 2}, {0, 10}};

        for (int[] coordinates : chunks) {
            int chunkX = coordinates[0];
            int chunkZ = coordinates[1];
            String label = "chunk (" + chunkX + "," + chunkZ + ")";
            WorldChunk chunk = world.getChunk(chunkX, chunkZ);

            assertEquals(16 * 16 * (320 - (-64)), chunk.blocks().length, label);
            assertEquals("bedrock", chunk.getBlock(0, -64, 0).getType().getName().toString(), label);
            assertEquals("air", chunk.getBlock(0, 319, 0).getType().getName().toString(), label);
            assertNotEquals("bedrock", chunk.getBlock(0, 0, 0).getType().getName().toString(),
                    label + ": the old 0..255 height offset put bedrock at y=0");
        }
    }
}
