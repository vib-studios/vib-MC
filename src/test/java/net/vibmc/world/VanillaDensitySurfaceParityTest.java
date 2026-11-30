package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Locks the vanilla 26.3 density surface used by non-flat Overworld generation. */
class VanillaDensitySurfaceParityTest {
    @Test
    void finalDensityProducesKnownSeed260301Surfaces() {
        World world = new World(260301L, "vanilla-density-surface");
        assertEquals(68, world.terrainSurfaceAt(0, 0));
        assertEquals(67, world.terrainSurfaceAt(16, 0));
        assertEquals(67, world.terrainSurfaceAt(80, 80));
        assertEquals(69, world.terrainSurfaceAt(-16, 0));
        assertEquals(62, world.terrainSurfaceAt(800, 0));
        assertEquals(68, world.terrainSurfaceAt(-16, -16));
    }

    @Test
    void generatedColumnsStartAtTheDensitySurface() {
        World world = new World(260301L, "vanilla-density-columns");
        int[][] columns = {{0, 0}, {16, 0}, {80, 80}, {-16, 0}};
        for (int[] column : columns) {
            int x = column[0];
            int z = column[1];
            int surface = world.terrainSurfaceAt(x, z);
            WorldChunk chunk = world.getChunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
            int localX = Math.floorMod(x, 16);
            int localZ = Math.floorMod(z, 16);
            org.junit.jupiter.api.Assertions.assertTrue(world.getHighestSolidY(x, z) >= surface,
                    "generated column must reach the density surface at " + x + "," + z);
            assertTrueSolid(chunk.getBlock(localX, surface, localZ));
        }
    }

    private static void assertTrueSolid(com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState state) {
        org.junit.jupiter.api.Assertions.assertFalse(Blocks.inTag(state, BlockTags.AIR) || (state != null && state.isFluid()),
                "density surface must be a solid block");
    }
}
