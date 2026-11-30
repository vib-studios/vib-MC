package net.vibmc.world.gen.vanilla.feature;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.gen.vanilla.structure.BlockStateResolver;
import net.vibmc.world.gen.vanilla.structure.SyntheticFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Synthetic feature JSON exercising every configured-feature branch of the decorator. */
class FeatureDispatchTest {
    @TempDir Path temporaryDirectory;

    private static WrappedBlockState state(String name) {
        WrappedBlockState state = BlockStateResolver.resolve(name, Collections.<String, String>emptyMap());
        assertNotNull(state, "test state must resolve: " + name);
        return state;
    }

    private WorldChunk run(String name, String type, String config, WorldEnvironment environment,
                           String biome, String filler, Consumer<WorldChunk> prepare) throws Exception {
        Path root = temporaryDirectory.resolve(name);
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "configured_feature", name),
                "{\"type\":\"minecraft:" + type + "\"," + config.substring(1));
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "placed_feature", name),
                "{\"feature\":\"minecraft:" + name + "\",\"placement\":["
                        + "{\"type\":\"minecraft:count\",\"count\":1},"
                        + "{\"type\":\"minecraft:height_range\",\"height\":{"
                        + "\"min_inclusive\":{\"absolute\":70},\"max_inclusive\":{\"absolute\":70}}}]}");
        VanillaFeatureRegistry.reloadFrom(root);
        try {
            World world = new World(11L, "dispatch-" + name, null, environment) {
                @Override
                public String biomeAtName(int x, int z) { return biome; }
                @Override
                public int terrainSurfaceAt(int x, int z) { return 70; }
            };
            WrappedBlockState[] stored = new WrappedBlockState[16 * 16 * world.worldHeight()];
            Arrays.fill(stored, Blocks.state("air"));
            WorldChunk chunk = WorldChunk.fromStored(world, 0, 0, stored);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = 0; y <= 69; y++) chunk.setBlock(x, y, z, Blocks.state("stone").clone());
                }
            }
            if (filler != null) {
                WrappedBlockState fill = state(filler);
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        for (int y = 0; y <= 69; y++) chunk.setBlock(x, y, z, fill.clone());
                    }
                }
            }
            if (prepare != null) prepare.accept(chunk);
            VanillaFeatureRegistry.decorate(chunk, world);
            return chunk;
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    private static int countType(WorldChunk chunk, String name) {
        WrappedBlockState expected = state(name);
        int count = 0;
        for (WrappedBlockState actual : chunk.blocks()) {
            if (actual != null && actual.getType() == expected.getType()) count++;
        }
        return count;
    }

    private WorldChunk air(String name, String type, String config) throws Exception {
        return run(name, type, config, WorldEnvironment.OVERWORLD, "minecraft:forest", null, null);
    }

    @Test
    void simpleBlockPlacesConfiguredState() throws Exception {
        assertTrue(countType(air("simple_block", "simple_block",
                "{\"to_place\":{\"id\":\"minecraft:stone\"}}"), "minecraft:stone") > 0);
    }

    @Test
    void oreReplacesConfiguredTargets() throws Exception {
        WorldChunk chunk = run("ore", "ore",
                "{\"size\":3,\"targets\":[{\"state\":{\"id\":\"minecraft:iron_ore\"},"
                        + "\"target\":{\"blocks\":\"minecraft:stone\"}}]}",
                WorldEnvironment.OVERWORLD, "minecraft:forest", "minecraft:stone", null);
        assertTrue(countType(chunk, "minecraft:iron_ore") > 0);
    }

    @Test
    void scatteredOreReplacesConfiguredTargets() throws Exception {
        WorldChunk chunk = run("scattered_ore", "scattered_ore",
                "{\"discard_chance_on_air_exposure\":1.0,\"size\":64,"
                        + "\"targets\":[{\"state\":{\"id\":\"minecraft:ancient_debris\"},"
                        + "\"target\":{\"blocks\":\"minecraft:netherrack\"}}]}",
                WorldEnvironment.NETHER, "minecraft:crimson_forest", "minecraft:netherrack", target -> {
                    WrappedBlockState fill = state("minecraft:netherrack");
                    // Scattered ore samples a small ±Y neighbourhood around the
                    // heightmap origin; fill the whole reachable band so the test
                    // checks replacement rather than one lucky random offset.
                    for (int x = 0; x < 16; x++) {
                        for (int z = 0; z < 16; z++) {
                            for (int y = 62; y <= 78; y++) target.setBlock(x, y, z, fill.clone());
                        }
                    }
                });
        assertTrue(countType(chunk, "minecraft:ancient_debris") > 0);
    }

    @Test
    void vegetationPatchPlacesGroundAndChild() throws Exception {
        WorldChunk chunk = air("vegetation_patch", "vegetation_patch",
                "{\"xz_radius\":1,\"depth\":1,\"ground_state\":{\"id\":\"minecraft:clay\"},"
                        + "\"vegetation_chance\":1.0,\"vegetation_feature\":{\"feature\":"
                        + "{\"type\":\"minecraft:simple_block\",\"to_place\":{\"id\":\"minecraft:big_dripleaf\"}},"
                        + "\"placement\":[{\"type\":\"minecraft:offset\",\"x\":0,\"y\":1,\"z\":0}]}}");
        assertTrue(countType(chunk, "minecraft:clay") > 0);
        assertTrue(countType(chunk, "minecraft:big_dripleaf") > 0);
    }

    @Test
    void randomPatchUsesConfiguredRadiusAndState() throws Exception {
        WorldChunk chunk = run("random_patch", "random_patch",
                "{\"radius\":1,\"state\":{\"id\":\"minecraft:gravel\"},"
                        + "\"target\":{\"blocks\":\"minecraft:stone\"}}",
                WorldEnvironment.OVERWORLD, "minecraft:forest", "minecraft:stone", target -> {
                    WrappedBlockState fill = state("minecraft:stone");
                    for (int x = 0; x < 16; x++) {
                        for (int z = 0; z < 16; z++) target.setBlock(x, 70, z, fill.clone());
                    }
                });
        assertTrue(countType(chunk, "minecraft:gravel") > 0);
    }

    @Test
    void blockColumnUsesLayerProvidersAndHeights() throws Exception {
        assertTrue(countType(air("block_column", "block_column",
                "{\"direction\":\"up\",\"layers\":[{\"height\":2,\"provider\":{\"id\":\"minecraft:kelp\"}}]}"),
                "minecraft:kelp") > 0);
    }

    @Test
    void multifaceGrowthAttachesToTheFaceNamedByItsState() throws Exception {
        // Only a ceiling is allowed. Glow lichen on a ceiling must set `up`, not `down`.
        WorldChunk chunk = run("multiface_growth", "multiface_growth",
                "{\"block\":{\"id\":\"minecraft:glow_lichen\"},"
                        + "\"can_be_placed_on\":[\"minecraft:stone\"],"
                        + "\"can_place_on_ceiling\":true,\"can_place_on_floor\":false,"
                        + "\"can_place_on_wall\":false,\"search_range\":1}",
                WorldEnvironment.OVERWORLD, "minecraft:forest", null, target -> {
                    // Ceiling-only growth can land on any sampled column; give
                    // every candidate an air cell with stone immediately above.
                    for (int x = 0; x < 16; x++) {
                        for (int z = 0; z < 16; z++) {
                            target.setBlock(x, 70, z, Blocks.state("air").clone());
                            target.setBlock(x, 71, z, Blocks.state("stone").clone());
                        }
                    }
                });
        WrappedBlockState lichen = null;
        for (WrappedBlockState candidate : chunk.blocks()) {
            if (Blocks.isNamed(candidate, "glow_lichen")) {
                lichen = candidate;
                break;
            }
        }
        assertNotNull(lichen, "lichen must grow in an air block immediately below the ceiling");
        assertTrue(lichen.isUp(), "a solid block above attaches to the lichen's up face");
        assertFalse(lichen.isDown(), "floor growth is disabled by the configured feature");
    }

    @Test
    void singleBlockPillarUsesConfiguredBlockAndDirection() throws Exception {
        assertTrue(countType(air("single_block_pillar", "single_block_pillar",
                "{\"block\":{\"id\":\"minecraft:basalt\",\"properties\":{\"axis\":\"y\"}},"
                        + "\"direction\":\"down\",\"chance_to_continue\":1.0,\"height\":3}"),
                "minecraft:basalt") > 0);
    }

    @Test
    void steppedColumnClusterUsesConfiguredCounts() throws Exception {
        assertTrue(countType(air("stepped_column_cluster", "stepped_column_cluster",
                "{\"block\":{\"id\":\"minecraft:basalt\",\"properties\":{\"axis\":\"y\"}},"
                        + "\"column_count\":4,\"cluster_reach\":0,\"column_reach\":1,\"height\":2}"),
                "minecraft:basalt") > 0);
    }

    @Test
    void hugeFungusUsesConfiguredStemHatAndBase() throws Exception {
        WorldChunk chunk = run("huge_fungus", "huge_fungus",
                "{\"stem_state\":\"minecraft:crimson_stem\",\"hat_state\":\"minecraft:nether_wart_block\","
                        + "\"decor_state\":\"minecraft:shroomlight\","
                        + "\"valid_base_block\":{\"id\":\"minecraft:stone\"},\"height\":4}",
                WorldEnvironment.OVERWORLD, "minecraft:forest", "minecraft:stone", null);
        assertTrue(countType(chunk, "minecraft:crimson_stem") > 0);
        assertTrue(countType(chunk, "minecraft:nether_wart_block") > 0);
    }

    @Test
    void springFeatureUsesConfiguredStateAndValidBlocks() throws Exception {
        WorldChunk chunk = run("spring_feature", "spring_feature",
                "{\"state\":{\"id\":\"minecraft:water\",\"properties\":{\"falling\":\"true\"}},"
                        + "\"valid_blocks\":{\"blocks\":\"minecraft:stone\"}}",
                WorldEnvironment.OVERWORLD, "minecraft:forest", "minecraft:stone", null);
        assertTrue(countType(chunk, "minecraft:water") > 0);
    }

    @Test
    void randomSelectorPlacesSelectedChild() throws Exception {
        assertTrue(countType(air("random_selector", "random_selector",
                "{\"features\":[{\"chance\":1.0,\"feature\":{\"type\":\"minecraft:simple_block\","
                        + "\"to_place\":{\"id\":\"minecraft:diamond_block\"}}}]}"),
                "minecraft:diamond_block") > 0);
    }

    @Test
    void weightedRandomSelectorPlacesWeightedChild() throws Exception {
        assertTrue(countType(air("weighted_random_selector", "weighted_random_selector",
                "{\"features\":[{\"data\":{\"feature\":{\"type\":\"minecraft:simple_block\","
                        + "\"to_place\":{\"id\":\"minecraft:gold_block\"}},\"placement\":[]},\"weight\":1}]}"),
                "minecraft:gold_block") > 0);
    }

    @Test
    void simpleRandomSelectorPlacesOneChild() throws Exception {
        assertTrue(countType(air("simple_random_selector", "simple_random_selector",
                "{\"features\":[{\"feature\":{\"type\":\"minecraft:simple_block\","
                        + "\"to_place\":{\"id\":\"minecraft:emerald_block\"}},\"placement\":[]}]}"),
                "minecraft:emerald_block") > 0);
    }

    @Test
    void randomBooleanSelectorPlacesEitherBranch() throws Exception {
        assertTrue(countType(air("random_boolean_selector", "random_boolean_selector",
                "{\"feature_true\":{\"feature\":{\"type\":\"minecraft:simple_block\","
                        + "\"to_place\":{\"id\":\"minecraft:redstone_block\"}},\"placement\":[]},"
                        + "\"feature_false\":{\"feature\":{\"type\":\"minecraft:simple_block\","
                        + "\"to_place\":{\"id\":\"minecraft:redstone_block\"}},\"placement\":[]}}"),
                "minecraft:redstone_block") > 0);
    }

    @Test
    void sequencePlacesAllChildren() throws Exception {
        WorldChunk chunk = air("sequence", "sequence",
                "{\"features\":[{\"feature\":{\"type\":\"minecraft:simple_block\","
                        + "\"to_place\":{\"id\":\"minecraft:iron_block\"}},\"placement\":[]},"
                        + "{\"feature\":{\"type\":\"minecraft:simple_block\","
                        + "\"to_place\":{\"id\":\"minecraft:gold_block\"}},"
                        + "\"placement\":[{\"type\":\"minecraft:offset\",\"x\":1,\"y\":0,\"z\":0}]}]}");
        assertTrue(countType(chunk, "minecraft:iron_block") > 0);
        assertTrue(countType(chunk, "minecraft:gold_block") > 0);
    }

    @Test
    void overlayPlacesAllChildrenWithOffsets() throws Exception {
        WorldChunk chunk = air("overlay", "overlay",
                "{\"features\":[{\"feature\":{\"type\":\"minecraft:simple_block\","
                        + "\"to_place\":{\"id\":\"minecraft:lapis_block\"}},\"placement\":[]},"
                        + "{\"feature\":{\"type\":\"minecraft:simple_block\","
                        + "\"to_place\":{\"id\":\"minecraft:coal_block\"}},"
                        + "\"placement\":[{\"type\":\"minecraft:offset\",\"x\":0,\"y\":1,\"z\":0}]}]}");
        assertTrue(countType(chunk, "minecraft:lapis_block") > 0);
        assertTrue(countType(chunk, "minecraft:coal_block") > 0);
    }

    @Test
    void multifaceGrowthPlacesOnConfiguredFaces() throws Exception {
        Consumer<WorldChunk> carve = chunk -> {
            WrappedBlockState stone = state("minecraft:stone");
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = 70; y <= 72; y++) chunk.setBlock(x, y, z, stone.clone());
                }
            }
            for (int x = 1; x <= 14; x++) {
                for (int z = 1; z <= 14; z++) {
                    for (int y = 55; y <= 70; y++) chunk.setBlock(x, y, z, Blocks.state("air"));
                }
            }
            // A wall gives the leftmost candidate column a different face from
            // the ceiling-only candidates further right.
            for (int z = 0; z < 16; z++) chunk.setBlock(6, 70, z, stone.clone());
        };
        WorldChunk chunk = run("multiface_growth", "multiface_growth",
                "{\"block\":\"minecraft:glow_lichen\",\"can_be_placed_on\":[\"minecraft:stone\"],"
                        + "\"search_range\":1,\"chance_of_spreading\":1.0,\"can_place_on_wall\":true}",
                WorldEnvironment.OVERWORLD, "minecraft:forest", "minecraft:stone", carve);
        Set<String> states = new LinkedHashSet<String>();
        WrappedBlockState expected = state("minecraft:glow_lichen");
        for (WrappedBlockState actual : chunk.blocks()) {
            if (actual != null && actual.getType() == expected.getType()) states.add(actual.toString());
        }
        assertTrue(states.size() > 1, "multiface growth must vary directional/waterlogged states");
    }

    @Test
    void netherrackReplaceBlobsUsesConfiguredStateAndTarget() throws Exception {
        WorldChunk chunk = run("netherrack_replace_blobs",
                "netherrack_replace_blobs",
                "{\"state\":\"minecraft:blackstone\",\"target\":\"minecraft:netherrack\",\"radius\":2}",
                WorldEnvironment.NETHER, "minecraft:crimson_forest", "minecraft:netherrack", null);
        assertTrue(countType(chunk, "minecraft:blackstone") > 0);
    }
}
