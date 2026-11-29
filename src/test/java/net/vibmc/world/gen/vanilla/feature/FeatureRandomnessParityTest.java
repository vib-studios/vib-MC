package net.vibmc.world.gen.vanilla.feature;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.gen.vanilla.structure.SyntheticFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Int providers nested in features must draw from the feature's seeded random stream. */
class FeatureRandomnessParityTest {
    @TempDir Path temporaryDirectory;

    private List<WorldChunk> decorateMany(String name, String configured, String placed, int chunks)
            throws Exception {
        return decorateMany(name, configured, placed, chunks, true, -1);
    }

    private List<WorldChunk> decorateMany(String name, String configured, String placed, int chunks,
                                          boolean ground, int waterTop) throws Exception {
        Path root = temporaryDirectory.resolve(name);
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "configured_feature", name), configured);
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "placed_feature", name), placed);
        VanillaFeatureRegistry.reloadFrom(root);
        try {
            World world = new World(12345L, name, null) {
                @Override public String biomeAtName(int x, int z) { return "minecraft:forest"; }
                @Override public int terrainSurfaceAt(int x, int z) { return 70; }
            };
            List<WorldChunk> result = new ArrayList<WorldChunk>();
            for (int chunkX = 0; chunkX < chunks; chunkX++) {
                WrappedBlockState[] stored = new WrappedBlockState[16 * 16 * world.worldHeight()];
                Arrays.fill(stored, Blocks.state("air"));
                WorldChunk chunk = WorldChunk.fromStored(world, chunkX, 0, stored);
                if (ground) {
                    for (int x = 0; x < 16; x++) {
                        for (int z = 0; z < 16; z++) {
                            for (int y = 0; y <= 69; y++) chunk.setBlock(x, y, z, Blocks.state("grass_block").clone());
                        }
                    }
                }
                if (waterTop >= 70) {
                    for (int x = 0; x < 16; x++) {
                        for (int z = 0; z < 16; z++) {
                            for (int y = 70; y <= waterTop; y++) chunk.setBlock(x, y, z, Blocks.state("water").clone());
                        }
                    }
                }
                VanillaFeatureRegistry.decorate(chunk, world);
                result.add(chunk);
            }
            return result;
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    private static String placed(String name, String extraModifiers) {
        String suffix = extraModifiers.isEmpty() ? "" : "," + extraModifiers;
        return "{\"feature\":\"minecraft:" + name + "\",\"placement\":["
                + "{\"type\":\"minecraft:count\",\"count\":1},"
                + "{\"type\":\"minecraft:height_range\",\"height\":{"
                + "\"min_inclusive\":{\"absolute\":70},\"max_inclusive\":{\"absolute\":70}}}"
                + suffix + "]}";
    }

    private static final String WATER_COLUMN =
            "\"allowed_placement\":{\"type\":\"minecraft:all_of\",\"predicates\":["
                    + "{\"type\":\"minecraft:matching_blocks\",\"blocks\":\"minecraft:water\"},"
                    + "{\"type\":\"minecraft:matching_blocks\",\"blocks\":\"minecraft:water\","
                    + "\"offset\":[0,1,0]}]},";

    private static final String KELP_LAYERS =
            "\"direction\":\"up\",\"layers\":["
                    + "{\"height\":{\"type\":\"minecraft:uniform\",\"min_inclusive\":1,\"max_inclusive\":8},"
                    + "\"provider\":{\"id\":\"minecraft:kelp_plant\"}},"
                    + "{\"height\":1,\"provider\":{\"id\":\"minecraft:kelp\"}}]}";

    @Test
    void blockColumnSamplesUniformLayerHeight() throws Exception {
        List<WorldChunk> chunks = decorateMany("variable_kelp",
                "{\"type\":\"minecraft:block_column\"," + WATER_COLUMN + KELP_LAYERS,
                placed("variable_kelp", ""), 48, true, 80);
        TreeSet<Integer> lengths = new TreeSet<Integer>();
        for (WorldChunk chunk : chunks) {
            int length = 0;
            while (Blocks.isNamed(chunk.getBlock(0, 70 + length, 0), "kelp_plant")) length++;
            assertTrue(Blocks.isNamed(chunk.getBlock(0, 70 + length, 0), "kelp"),
                    "column must end with its configured kelp top");
            assertTrue(Blocks.isNamed(chunk.getBlock(0, 71 + length, 0), "water"),
                    "kelp must stay below the water surface");
            lengths.add(length);
        }
        assertTrue(lengths.size() > 1, "kelp columns must vary in length, got " + lengths);
        assertTrue(lengths.last() > 1, "uniform provider must be sampled, not pinned to its minimum");
    }

    @Test
    void blockColumnHonorsOffsetAllowedPlacement() throws Exception {
        // Water at the target cell but air above: the vendored kelp rule requires water
        // on both levels, so no column may be written.
        List<WorldChunk> chunks = decorateMany("dry_kelp",
                "{\"type\":\"minecraft:block_column\"," + WATER_COLUMN + KELP_LAYERS,
                placed("dry_kelp", ""), 1, true, 70);
        for (WorldChunk chunk : chunks) {
            for (int y = chunk.getMinY(); y <= chunk.getMaxY(); y++) {
                assertFalse(Blocks.isNamed(chunk.getBlock(0, y, 0), "kelp"),
                        "kelp must not grow into a column whose cell above is air");
                assertFalse(Blocks.isNamed(chunk.getBlock(0, y, 0), "kelp_plant"),
                        "kelp_plant must not grow into a column whose cell above is air");
            }
        }
    }

    @Test
    void groundPlantsRequireASupportingBlock() throws Exception {
        String configured = "{\"type\":\"minecraft:simple_block\","
                + "\"to_place\":{\"id\":\"minecraft:short_grass\"}}";
        List<WorldChunk> supported = decorateMany("supported_grass", configured,
                placed("supported_grass", ""), 1);
        assertTrue(Blocks.isNamed(supported.get(0).getBlock(0, 70, 0), "short_grass"),
                "grass with vegetation-supporting ground must be placed");
        List<WorldChunk> floating = decorateMany("floating_grass", configured,
                placed("floating_grass", ""), 1, false, -1);
        for (WorldChunk chunk : floating) {
            for (int y = chunk.getMinY(); y <= chunk.getMaxY(); y++) {
                assertFalse(Blocks.isNamed(chunk.getBlock(0, y, 0), "short_grass"),
                        "grass without support must not be placed");
            }
        }
    }

    @Test
    void childOffsetProviderUsesFeatureRandom() throws Exception {
        List<WorldChunk> chunks = decorateMany("child_offset",
                "{\"type\":\"minecraft:sequence\",\"features\":[{"
                        + "\"feature\":{\"type\":\"minecraft:simple_block\","
                        + "\"to_place\":{\"id\":\"minecraft:diamond_block\"}},"
                        + "\"x\":{\"type\":\"minecraft:uniform\",\"min_inclusive\":0,\"max_inclusive\":7},"
                        + "\"y\":0,\"z\":0}]}",
                placed("child_offset", ""), 48);
        TreeSet<Integer> offsets = new TreeSet<Integer>();
        for (WorldChunk chunk : chunks) {
            for (int x = 0; x < 16; x++) {
                if (Blocks.isNamed(chunk.getBlock(x, 70, 0), "diamond_block")) offsets.add(x);
            }
        }
        assertTrue(offsets.size() > 1, "child offsets must vary with the feature seed, got " + offsets);
    }

    @Test
    void childPlacementOffsetProviderUsesFeatureRandom() throws Exception {
        List<WorldChunk> chunks = decorateMany("child_placement_offset",
                "{\"type\":\"minecraft:sequence\",\"features\":[{"
                        + "\"feature\":{\"type\":\"minecraft:simple_block\","
                        + "\"to_place\":{\"id\":\"minecraft:gold_block\"}},"
                        + "\"placement\":[{\"type\":\"minecraft:offset\","
                        + "\"x\":{\"type\":\"minecraft:uniform\",\"min_inclusive\":0,\"max_inclusive\":7},"
                        + "\"y\":0,\"z\":0}]}]}",
                placed("child_placement_offset", ""), 48);
        TreeSet<Integer> offsets = new TreeSet<Integer>();
        for (WorldChunk chunk : chunks) {
            for (int x = 0; x < 16; x++) {
                if (Blocks.isNamed(chunk.getBlock(x, 70, 0), "gold_block")) offsets.add(x);
            }
        }
        assertTrue(offsets.size() > 1, "child placement offsets must vary with the feature seed, got " + offsets);
    }

    @Test
    void treeCanopySamplesWeightedDistribution() throws Exception {
        List<WorldChunk> chunks = decorateMany("weighted_canopy",
                "{\"type\":\"minecraft:tree\","
                        + "\"trunk_provider\":{\"id\":\"minecraft:oak_log\"},"
                        + "\"foliage_provider\":{\"id\":\"minecraft:oak_leaves\"},"
                        + "\"trunk_placer\":{\"type\":\"minecraft:straight_trunk_placer\","
                        + "\"base_height\":4,\"height_rand_a\":0,\"height_rand_b\":0},"
                        + "\"foliage_placer\":{\"type\":\"minecraft:blob_foliage_placer\","
                        + "\"height\":1,\"offset\":0,\"radius\":{\"type\":\"minecraft:weighted_list\","
                        + "\"distribution\":[{\"data\":1,\"weight\":1},{\"data\":4,\"weight\":1}]}}}",
                placed("weighted_canopy", "{\"type\":\"minecraft:offset\",\"x\":8,\"y\":0,\"z\":8}"), 48);
        TreeSet<Integer> widths = new TreeSet<Integer>();
        for (WorldChunk chunk : chunks) {
            int min = 99, max = -99;
            for (int dx = -6; dx <= 6; dx++) {
                for (int dz = -6; dz <= 6; dz++) {
                    for (int y = 69; y <= 75; y++) {
                        if (Blocks.isNamed(chunk.getBlock(8 + dx, y, 8 + dz), "oak_leaves")) {
                            min = Math.min(min, dx);
                            max = Math.max(max, dx);
                        }
                    }
                }
            }
            assertTrue(max >= min, "each tree must place its configured canopy");
            widths.add(max - min + 1);
        }
        assertTrue(widths.size() > 1, "weighted foliage providers must vary canopy size, got " + widths);
    }
}
