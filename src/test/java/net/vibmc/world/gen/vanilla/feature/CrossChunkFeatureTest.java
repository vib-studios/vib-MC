package net.vibmc.world.gen.vanilla.feature;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.gen.vanilla.structure.SyntheticFixtures;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A tree whose foliage crosses a chunk border must write into the neighbour chunk. */
class CrossChunkFeatureTest {
    @TempDir Path temporaryDirectory;

    @Test
    void foliageCrossingTheBorderIsWrittenToTheAdjacentChunk() throws Exception {
        Path root = temporaryDirectory.resolve("cross-chunk");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "configured_feature", "cross_tree"),
                "{\"type\":\"minecraft:tree\",\"trunk_provider\":{\"id\":\"minecraft:oak_log\"},"
                        + "\"foliage_provider\":{\"id\":\"minecraft:oak_leaves\"},"
                        + "\"trunk_placer\":{\"type\":\"minecraft:straight_trunk_placer\","
                        + "\"base_height\":5,\"height_rand_a\":0,\"height_rand_b\":0},"
                        + "\"foliage_placer\":{\"type\":\"minecraft:blob_foliage_placer\","
                        + "\"radius\":2,\"offset\":0,\"height\":2},\"radius\":2}");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "placed_feature", "cross_tree"),
                "{\"feature\":\"minecraft:cross_tree\",\"placement\":["
                        + "{\"type\":\"minecraft:count\",\"count\":1},"
                        + "{\"type\":\"minecraft:height_range\",\"height\":{\"min_inclusive\":{\"absolute\":71},"
                        + "\"max_inclusive\":{\"absolute\":71}}},"
                        + "{\"type\":\"minecraft:offset\",\"x\":15,\"z\":8}]}");
        VanillaFeatureRegistry.reloadFrom(root);
        try {
            World world = new World(1L, "cross-chunk",
                    new WorldStorage(temporaryDirectory.resolve("storage").toString()),
                    WorldEnvironment.OVERWORLD) {
                @Override public String biomeAtName(int x, int z) { return "minecraft:forest"; }
                @Override public int terrainSurfaceAt(int x, int z) { return 70; }
            };
            WrappedBlockState[] stored = new WrappedBlockState[16 * 16 * world.worldHeight()];
            Arrays.fill(stored, Blocks.state("air"));
            WorldChunk origin = WorldChunk.fromStored(world, 0, 0, stored);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = 0; y <= 70; y++) origin.setBlock(x, y, z, Blocks.state("stone").clone());
                }
            }
            VanillaFeatureRegistry.decorate(origin, world);

            WorldChunk east = world.getChunk(1, 0);
            int leaves = 0;
            for (WrappedBlockState state : east.blocks()) {
                if (state != null && state.getType() != null
                        && state.getType().getName().toString().endsWith("oak_leaves")) leaves++;
            }
            assertTrue(leaves > 0, "foliage must cross into the adjacent chunk");
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void neighbourGenerationDoesNotRepeatSourceFeatures() throws Exception {
        Path root = temporaryDirectory.resolve("source-once");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "configured_feature", "source_marker"),
                "{\"type\":\"minecraft:simple_block\",\"to_place\":{\"id\":\"minecraft:diamond_block\"}}");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "placed_feature", "source_marker"),
                "{\"feature\":\"minecraft:source_marker\",\"placement\":["
                        + "{\"type\":\"minecraft:count\",\"count\":1},"
                        + "{\"type\":\"minecraft:height_range\",\"height\":{\"min_inclusive\":{\"absolute\":120},"
                        + "\"max_inclusive\":{\"absolute\":120}}},"
                        + "{\"type\":\"minecraft:offset\",\"x\":8,\"z\":8}]}");
        VanillaFeatureRegistry.reloadFrom(root);
        try {
            World world = new World(1L, "source-once",
                    new WorldStorage(temporaryDirectory.resolve("storage-source-once").toString()),
                    WorldEnvironment.OVERWORLD) {
                @Override public String biomeAtName(int x, int z) { return "minecraft:plains"; }
                @Override public int terrainSurfaceAt(int x, int z) { return 70; }
            };
            WorldChunk origin = world.getChunk(0, 0);
            assertEquals(1, countDiamond(origin));
            world.getChunk(1, 0);
            assertEquals(1, countDiamond(origin), "neighbour decoration must not rerun this source");
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    private static int countDiamond(WorldChunk chunk) {
        WrappedBlockState expected = net.vibmc.world.gen.vanilla.structure.BlockStateResolver.resolve(
                "minecraft:diamond_block", java.util.Collections.<String, String>emptyMap());
        int count = 0;
        for (WrappedBlockState state : chunk.blocks()) {
            if (state != null && expected != null && state.getType() == expected.getType()) count++;
        }
        return count;
    }
}
