package net.vibmc.world.gen.vanilla.feature;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.gen.vanilla.structure.SyntheticFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Chunk-position determinism for configured-feature trees. */
class TreePlacementTest {
    @TempDir Path temporaryDirectory;

    private Path fixture() throws Exception {
        Path root = temporaryDirectory.resolve("determinism-pack");
        SyntheticFixtures.writeTreeFeature(root, "oak", "minecraft:oak_log", "minecraft:oak_leaves",
                3, 3, 2, "\"minecraft:forest\"", 1, 1.0);
        return root;
    }

    private static World world(int surface) {
        return new World(7L, "feature-determinism-" + surface, null) {
            @Override
            public String biomeAtName(int x, int z) { return "minecraft:forest"; }
            @Override
            public int terrainSurfaceAt(int x, int z) { return surface; }
        };
    }

    private static WorldChunk decorate(World world, int chunkX, int chunkZ) {
        WrappedBlockState[] stored = new WrappedBlockState[16 * 16 * world.worldHeight()];
        Arrays.fill(stored, Blocks.state("air"));
        WorldChunk chunk = WorldChunk.fromStored(world, chunkX, chunkZ, stored);
        int surface = world.terrainSurfaceAt(chunkX * 16 + 8, chunkZ * 16 + 8);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 0; y <= surface; y++) chunk.setBlock(x, y, z, Blocks.state("stone").clone());
            }
        }
        VanillaFeatureRegistry.decorate(chunk, world);
        return chunk;
    }

    private static int[] ids(WorldChunk chunk) {
        int[] ids = new int[chunk.blocks().length];
        for (int i = 0; i < ids.length; i++) ids[i] = chunk.blocks()[i].getGlobalId();
        return ids;
    }

    private static int[] firstLog(WorldChunk chunk) {
        int logId = Blocks.state("oak_log").getGlobalId();
        for (int x = 0; x < 16; x++) {
            for (int y = chunk.getMinY(); y < chunk.getMaxY(); y++) {
                for (int z = 0; z < 16; z++) {
                    if (chunk.getBlock(x, y, z).getGlobalId() == logId) return new int[]{x, y, z};
                }
            }
        }
        return null;
    }

    @Test
    void sameSeedAndChunkProduceIdenticalTrees() throws Exception {
        VanillaFeatureRegistry.reloadFrom(fixture());
        try {
            World first = world(70);
            World second = world(70);
            assertTrue(Arrays.equals(ids(decorate(first, 3, -2)), ids(decorate(second, 3, -2))));
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void treesRequireSurfaceAtOrAboveSeaLevel() throws Exception {
        VanillaFeatureRegistry.reloadFrom(fixture());
        try {
            WorldChunk dry = decorate(world(70), 0, 0);
            WorldChunk submerged = decorate(world(60), 0, 0);
            assertTrue(Arrays.stream(ids(dry)).anyMatch(id -> id == Blocks.state("oak_log").getGlobalId()));
            assertEquals(0, Arrays.stream(ids(submerged)).filter(id -> id == Blocks.state("oak_log").getGlobalId()).count());
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void blobCanopySpreadsLaterallyWithoutATallHollowTube() throws Exception {
        VanillaFeatureRegistry.reloadFrom(fixture());
        try {
            WorldChunk chunk = decorate(world(70), 0, 0);
            int[] log = firstLog(chunk);
            assertTrue(log != null, "tree fixture must place a trunk");
            int logId = Blocks.state("oak_log").getGlobalId();
            int leafId = Blocks.state("oak_leaves").getGlobalId();
            int top = log[1];
            for (int y = log[1] + 1; y < chunk.getMaxY(); y++) {
                if (chunk.getBlock(log[0], y, log[2]).getGlobalId() == logId) top = y;
            }
            boolean lateral = false;
            boolean cap = chunk.getBlock(log[0], top + 1, log[2]).getGlobalId() == leafId;
            for (int x = 0; x < 16; x++) {
                for (int y = chunk.getMinY(); y < chunk.getMaxY(); y++) {
                    for (int z = 0; z < 16; z++) {
                        if (chunk.getBlock(x, y, z).getGlobalId() != leafId) continue;
                        assertFalse(y > top + 1, "blob foliage must not stack hollow rings above the trunk");
                        if (Math.abs(x - log[0]) >= 2 || Math.abs(z - log[2]) >= 2) lateral = true;
                    }
                }
            }
            assertTrue(cap, "canopy must close over the trunk tip");
            assertTrue(lateral, "canopy must reach at least two blocks away from the trunk");
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }
}
