package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DimensionGenerationTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void overworldHasVanillaScaleTerrainWithoutGeneratedPortals() {
        World world = world("overworld", WorldEnvironment.OVERWORLD);
        WorldChunk chunk = world.getChunk(0, 0);

        assertTrue(world.getHighestSolidY(8, 8) > 40);
        assertTrue(contains(chunk, Blocks.state("water")) || contains(chunk, Blocks.state("grass_block")));
        assertTrue(contains(chunk, Blocks.state("coal_ore")) || contains(chunk, Blocks.state("iron_ore")));
        assertTrue(hasUndergroundCave(chunk));
        assertFalse(contains(chunk, Blocks.state("nether_portal")));
        assertFalse(contains(chunk, Blocks.state("end_portal")));
    }

    @Test
    void netherHasCeilingAndCavernsWithoutGeneratedPortal() {
        World world = world("nether", WorldEnvironment.NETHER);
        WorldChunk chunk = world.getChunk(0, 0);

        assertEquals(Blocks.state("bedrock"), chunk.getBlock(0, 0, 0));
        assertEquals(Blocks.state("bedrock"), chunk.getBlock(0, 127, 0));
        assertTrue(contains(chunk, Blocks.state("netherrack")));
        assertFalse(contains(chunk, Blocks.state("nether_portal")));
    }

    @Test
    void endHasAnIslandWithoutGeneratedPortalOrDragonContent() {
        World world = world("end", WorldEnvironment.END);
        WorldChunk chunk = world.getChunk(0, 0);

        assertTrue(contains(chunk, Blocks.state("end_stone")));
        assertFalse(contains(chunk, Blocks.state("end_portal")));
    }

    @Test
    void flatOverworldUsesPlainsBiomeInsteadOfTerrainNoise() {
        World world = new World(12345L, "flat-overworld",
                new WorldStorage(temporaryDirectory.resolve("flat-overworld").toString()),
                WorldEnvironment.OVERWORLD, true, "flat");

        assertTrue(world.isFlat());
        assertEquals("minecraft:plains", world.biomeAt(0, 0).getName().toString());
        assertEquals("minecraft:plains", world.biomeAt(1000, -1000).getName().toString());
    }

    private World world(String name, WorldEnvironment environment) {
        return new World(12345L, name,
                new WorldStorage(temporaryDirectory.resolve(name).toString()), environment);
    }

    private static boolean hasUndergroundCave(WorldChunk chunk) {
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 10; y < 50; y++) {
            com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState block = chunk.getBlock(x, y, z);
            if ((Blocks.inTag(block, BlockTags.AIR) || (block != null && block.isFluid()))
                    && !Blocks.inTag(chunk.getBlock(x, Math.min(60, y + 10), z), BlockTags.AIR)) return true;
        }
        return false;
    }

    private static boolean contains(WorldChunk chunk, com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState expected) {
        for (com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState block : chunk.blocks()) if (Blocks.same(block, expected)) return true;
        return false;
    }
}
