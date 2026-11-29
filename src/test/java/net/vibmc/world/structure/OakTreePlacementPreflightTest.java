package net.vibmc.world.structure;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.gen.vanilla.feature.VanillaFeatureRegistry;
import net.vibmc.world.gen.vanilla.structure.SyntheticFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Trees from configured features are committed as a unit, never as a clipped partial tree. */
class OakTreePlacementPreflightTest {
    @TempDir Path temporaryDirectory;

    private Path fixture() throws Exception {
        Path root = temporaryDirectory.resolve("tree-pack");
        SyntheticFixtures.writeTreeFeature(root, "oak", "minecraft:oak_log", "minecraft:oak_leaves",
                4, 4, 1, "\"minecraft:forest\"", 1, 1.0);
        return root;
    }

    private static World world(int surface) {
        return new World(2L, "tree-preflight-" + surface, null) {
            @Override
            public String biomeAtName(int x, int z) { return "minecraft:forest"; }
            @Override
            public int terrainSurfaceAt(int x, int z) { return surface; }
        };
    }

    private static WorldChunk emptyChunk(World world) {
        WrappedBlockState[] stored = new WrappedBlockState[16 * 16 * world.worldHeight()];
        Arrays.fill(stored, Blocks.state("air"));
        WorldChunk chunk = WorldChunk.fromStored(world, 0, 0, stored);
        int surface = world.terrainSurfaceAt(8, 8);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 0; y <= surface; y++) chunk.setBlock(x, y, z, Blocks.state("stone").clone());
            }
        }
        return chunk;
    }

    private static int treeBlocks(WorldChunk chunk) {
        int count = 0;
        for (WrappedBlockState state : chunk.blocks()) if (Blocks.inTag(state, BlockTags.LOGS) || Blocks.inTag(state, BlockTags.LEAVES)) count++;
        return count;
    }

    private static int[] firstLog(WorldChunk chunk) {
        for (int x = 0; x < 16; x++) for (int y = chunk.getMinY(); y < chunk.getMaxY(); y++) {
            for (int z = 0; z < 16; z++) {
                if (Blocks.same(chunk.getBlock(x, y, z), Blocks.state("oak_log"))) return new int[]{x, y, z};
            }
        }
        return null;
    }

    @Test
    void configuredTreePlacesCompletely() throws Exception {
        VanillaFeatureRegistry.reloadFrom(fixture());
        try {
            World world = world(70);
            WorldChunk chunk = emptyChunk(world);
            VanillaFeatureRegistry.decorate(chunk, world);
            int[] log = firstLog(chunk);
            assertTrue(log != null, "unobstructed tree must place a trunk");
            assertTrue(treeBlocks(chunk) >= 4, "trunk and canopy must both be present");
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void trunkCollisionRejectsTheWholeTree() throws Exception {
        VanillaFeatureRegistry.reloadFrom(fixture());
        try {
            World world = world(70);
            WorldChunk reference = emptyChunk(world);
            VanillaFeatureRegistry.decorate(reference, world);
            int[] log = firstLog(reference);
            assertTrue(log != null);

            WorldChunk blocked = emptyChunk(world);
            blocked.setBlock(log[0], log[1], log[2], Blocks.state("stone"));
            VanillaFeatureRegistry.decorate(blocked, world);
            assertEquals(0, treeBlocks(blocked), "a blocked trunk slot must reject the whole tree");
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void treesAreNotPlacedBelowSeaLevel() throws Exception {
        VanillaFeatureRegistry.reloadFrom(fixture());
        try {
            World world = world(60);
            WorldChunk chunk = emptyChunk(world);
            VanillaFeatureRegistry.decorate(chunk, world);
            assertEquals(0, treeBlocks(chunk));
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }
}
