package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EndSpawnPlatformParityTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void vanillaEndPlatformIsAt10049WithThreeClearBlocksAbove() {
        World world = endWorld("end-platform-spawn", 260301L);

        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int x = 100 + dx;
                int z = dz;
                assertTrue(Blocks.isNamed(world.getBlockAt(x, 48, z), "obsidian"),
                        "platform floor at " + x + "," + z + " should be obsidian");
                assertTrue(Blocks.inTag(world.getBlockAt(x, 49, z), BlockTags.AIR),
                        "air at " + x + "," + z + " y=49");
                assertTrue(Blocks.inTag(world.getBlockAt(x, 50, z), BlockTags.AIR),
                        "air at " + x + "," + z + " y=50");
                assertTrue(Blocks.inTag(world.getBlockAt(x, 51, z), BlockTags.AIR),
                        "air at " + x + "," + z + " y=51");
            }
        }
    }

    @Test
    void endPlatformDoesNotReplaceTerrainAwayFromFeature() {
        World world = endWorld("end-platform-locality", 260301L);
        assertFalse(Blocks.isNamed(world.getBlockAt(0, 48, 0), "obsidian"));
        assertTrue(contains(world.getChunk(0, 0), Blocks.state("end_stone")));
    }

    private World endWorld(String name, long seed) {
        return new World(seed, name,
                new WorldStorage(temporaryDirectory.resolve(name).toString()), WorldEnvironment.END);
    }

    private static boolean contains(WorldChunk chunk, WrappedBlockState expected) {
        for (WrappedBlockState block : chunk.blocks()) {
            if (Blocks.same(block, expected)) return true;
        }
        return false;
    }
}
