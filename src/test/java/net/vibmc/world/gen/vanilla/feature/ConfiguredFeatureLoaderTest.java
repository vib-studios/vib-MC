package net.vibmc.world.gen.vanilla.feature;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;
import net.vibmc.world.gen.vanilla.XoroshiroRandomSource;
import net.vibmc.world.gen.vanilla.structure.BlockStateResolver;
import net.vibmc.world.gen.vanilla.structure.SyntheticFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Loader tests for configured/placed feature JSON using synthetic data. */
class ConfiguredFeatureLoaderTest {
    @TempDir Path temporaryDirectory;

    @Test
    void loadsWeightedStateProvidersAndPlacementModifiers() throws Exception {
        Path root = temporaryDirectory.resolve("features");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "configured_feature", "trees/mixed"),
                "{\"type\":\"minecraft:tree\",\"config\":{"
                        + "\"trunk_provider\":{\"type\":\"minecraft:weighted_state_provider\",\"entries\":["
                        + "{\"block\":{\"Name\":\"minecraft:oak_log\"},\"weight\":9},"
                        + "{\"block\":{\"Name\":\"minecraft:spruce_log\"},\"weight\":1}]},"
                        + "\"leaves_provider\":{\"type\":\"minecraft:simple_state_provider\",\"state\":{\"Name\":\"minecraft:oak_leaves\"}},"
                        + "\"height\":{\"type\":\"minecraft:uniform\",\"value\":{\"min_inclusive\":4,\"max_inclusive\":6}},"
                        + "\"radius\":2}}");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "placed_feature", "trees/mixed"),
                "{\"feature\":\"minecraft:trees/mixed\",\"placement\":["
                        + "{\"type\":\"minecraft:count\",\"count\":3},"
                        + "{\"type\":\"minecraft:rare_filter\",\"chance\":0.5},"
                        + "{\"type\":\"minecraft:biome\",\"biomes\":[\"minecraft:forest\",\"minecraft:taiga\"]}]}");
        VanillaFeatureRegistry.reloadFrom(root);
        try {
            assertEquals(1, VanillaFeatureRegistry.featureCount());
            PlacedFeature placed = VanillaFeatureRegistry.features().get(0);
            assertEquals(3, placed.count);
            assertEquals(0.5, placed.chance, 0.0001);
            assertTrue(placed.allow.contains("minecraft:forest"));
            assertTrue(placed.allow.contains("minecraft:taiga"));
            assertEquals(4, placed.feature.minHeight);
            assertEquals(6, placed.feature.maxHeight);
            assertNotNull(placed.feature.trunk.next(new XoroshiroRandomSource(1L)));
            assertTrue(Blocks.same(placed.feature.leaves.next(new XoroshiroRandomSource(1L)), Blocks.state("oak_leaves")));
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void missingFeatureDataDegradesToNoFeatures() {
        VanillaFeatureRegistry.reloadFrom(temporaryDirectory.resolve("absent"));
        try {
            assertEquals(0, VanillaFeatureRegistry.featureCount());
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void loads26ModernFeaturesFromTheFeatureDirectory() throws Exception {
        Path root = temporaryDirectory.resolve("modern-pack");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "feature", "flowers"),
                "{\"type\":\"minecraft:simple_block\",\"to_place\":{\"id\":\"minecraft:poppy\"}}");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "placed_feature", "flowers"),
                "{\"feature\":\"minecraft:flowers\",\"placement\":[{\"type\":\"minecraft:count\",\"count\":2}]}");
        VanillaFeatureRegistry.reloadFrom(root);
        try {
            assertEquals(1, VanillaFeatureRegistry.featureCount());
            ConfiguredFeature configured = VanillaFeatureRegistry.features().get(0).feature;
            assertEquals("minecraft:simple_block", configured.type);
            assertEquals("simple_block", configured.kind());
            assertNull(configured.trunk);
            assertNull(configured.leaves);
            assertTrue(configured.config.has("to_place"));
            assertTrue(configured.config.getAsJsonObject("to_place").has("id"));
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void stateHelperAcceptsModernLegacyAndStringSyntax() {
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put("distance", "7");
        properties.put("persistent", "false");
        WrappedBlockState expected = BlockStateResolver.resolve("minecraft:oak_leaves", properties);
        assertNotNull(expected);
        assertTrue(Blocks.same(expected, BlockProvider.state(
                com.google.gson.JsonParser.parseString("{\"id\":\"minecraft:oak_leaves\","
                        + "\"properties\":{\"distance\":\"7\",\"persistent\":\"false\"}}"))));
        assertTrue(Blocks.same(expected, BlockProvider.state(
                com.google.gson.JsonParser.parseString("{\"Name\":\"minecraft:oak_leaves\","
                        + "\"Properties\":{\"distance\":\"7\",\"persistent\":\"false\"}}"))));
        assertTrue(Blocks.same(expected, BlockProvider.state(
                new com.google.gson.JsonPrimitive("minecraft:oak_leaves[distance=7,persistent=false]"))));
        assertTrue(Blocks.same(Blocks.state("stone"), BlockProvider.state(new com.google.gson.JsonPrimitive("minecraft:stone"))));
        assertNull(BlockProvider.state(new com.google.gson.JsonPrimitive("#minecraft:stone_ore_replaceables")));
    }
}
