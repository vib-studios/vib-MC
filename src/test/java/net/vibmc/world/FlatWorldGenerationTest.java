package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlatWorldGenerationTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void flatLevelTypeGeneratesPresetLayersOnly() {
        World world = flatWorld("flat-layers");
        assertTrue(world.isFlat());
        WorldChunk chunk = world.getChunk(0, 0);

        assertTrue(Blocks.same(Blocks.state("bedrock"), chunk.getBlock(8, 0, 8)));
        assertTrue(Blocks.same(Blocks.state("dirt"), chunk.getBlock(8, 1, 8)));
        assertTrue(Blocks.same(Blocks.state("dirt"), chunk.getBlock(8, 2, 8)));
        assertTrue(Blocks.same(Blocks.state("grass_block"), chunk.getBlock(8, 3, 8)));
        assertTrue(Blocks.inTag(chunk.getBlock(8, 4, 8), BlockTags.AIR));
        assertFalse(contains(chunk, Blocks.state("stone")));
        assertFalse(contains(chunk, Blocks.state("coal_ore")));
    }

    @Test
    void flatWorldSpawnStandsOnPresetSurfaceWithoutArtificialPlatform() {
        World world = flatWorld("flat-spawn");
        assertTrue(world.isDryStandingColumn(8, 8));

        int[] spawn = world.findDrySpawn(8, 8, 8);
        assertArrayEquals(new int[]{8, 8}, spawn);
        assertEquals(3, world.getHighestSolidY(8, 8));
        assertTrue(Blocks.inTag(world.getBlockAt(8, 63, 8), BlockTags.AIR));
        assertEquals(4, world.findSafeSpawnY(8, 8));
    }

    @Test
    void flatWorldCreateDryPlatformKeepsPresetSurface() {
        World world = flatWorld("flat-platform");
        int standY = world.createDryPlatform(8, 8);
        assertEquals(4, standY);
        assertEquals(3, world.getHighestSolidY(8, 8));
        assertTrue(Blocks.same(Blocks.state("grass_block"), world.getBlockAt(8, 3, 8)));
        assertTrue(Blocks.inTag(world.getBlockAt(8, 63, 8), BlockTags.AIR));
    }

    private World flatWorld(String name) {
        return new World(12345L, name,
                new WorldStorage(temporaryDirectory.resolve(name).toString()),
                WorldEnvironment.OVERWORLD, true, "flat");
    }

    private static boolean contains(WorldChunk chunk, WrappedBlockState expected) {
        for (WrappedBlockState block : chunk.blocks()) {
            if (Blocks.same(block, expected)) return true;
        }
        return false;
    }
}
