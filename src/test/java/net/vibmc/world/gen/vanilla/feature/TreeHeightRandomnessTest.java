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
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Straight trunk placer must consume both height-random terms, including zero. */
class TreeHeightRandomnessTest {
    @TempDir Path temporaryDirectory;

    private Path fixture() throws Exception {
        Path root = temporaryDirectory.resolve("height-pack");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "configured_feature", "random_oak"),
                "{\"type\":\"minecraft:tree\",\"trunk_provider\":{\"id\":\"minecraft:oak_log\"},"
                        + "\"foliage_provider\":{\"id\":\"minecraft:oak_leaves\"},"
                        + "\"trunk_placer\":{\"type\":\"minecraft:straight_trunk_placer\","
                        + "\"base_height\":3,\"height_rand_a\":3,\"height_rand_b\":2},"
                        + "\"foliage_placer\":{\"type\":\"minecraft:blob_foliage_placer\","
                        + "\"radius\":1,\"offset\":0,\"height\":1},\"radius\":1}");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "placed_feature", "random_oak"),
                "{\"feature\":\"minecraft:random_oak\",\"placement\":[{\"type\":\"minecraft:count\",\"count\":1},"
                        + "{\"type\":\"minecraft:heightmap\",\"heightmap\":\"WORLD_SURFACE\"}]}");
        return root;
    }

    @Test
    void trunkHeightsVaryAcrossChunks() throws Exception {
        VanillaFeatureRegistry.reloadFrom(fixture());
        try {
            World world = new World(97L, "height-randomness", null) {
                @Override public String biomeAtName(int x, int z) { return "minecraft:forest"; }
                @Override public int terrainSurfaceAt(int x, int z) { return 70; }
            };
            TreeSet<Integer> heights = new TreeSet<Integer>();
            for (int chunkX = 0; chunkX < 64; chunkX++) {
                WrappedBlockState[] stored = new WrappedBlockState[16 * 16 * world.worldHeight()];
                Arrays.fill(stored, Blocks.state("air"));
                WorldChunk chunk = WorldChunk.fromStored(world, chunkX, 0, stored);
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        for (int y = 0; y <= 70; y++) chunk.setBlock(x, y, z, Blocks.state("stone").clone());
                    }
                }
                VanillaFeatureRegistry.decorate(chunk, world);
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        if (!Blocks.isNamed(chunk.getBlock(x, 71, z), "oak_log")) {
                            continue;
                        }
                        int height = 0;
                        while (Blocks.isNamed(chunk.getBlock(x, 71 + height, z), "oak_log")) {
                            height++;
                        }
                        heights.add(height);
                    }
                }
            }
            assertTrue(heights.size() >= 4, "expected varied trunk heights, got " + heights);
            assertTrue(heights.first() >= 3, "height_rand must not shorten the base height: " + heights);
            assertTrue(heights.last() <= 8, "both random terms must be bounded inclusively: " + heights);
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }
}
