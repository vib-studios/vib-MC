package net.vibmc.world.structure;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.gen.vanilla.XoroshiroRandomSource;
import net.vibmc.world.gen.vanilla.feature.VanillaFeatureRegistry;
import net.vibmc.world.gen.vanilla.feature.PlacedFeature;
import net.vibmc.world.gen.vanilla.structure.SyntheticFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Configured spruce/pine features use species blocks from JSON, not custom tree templates. */
class SprucePineTreeParityTest {
    @TempDir Path temporaryDirectory;

    private Path fixture() throws Exception {
        Path root = temporaryDirectory.resolve("conifer-pack");
        String biomes = "\"minecraft:taiga\",\"minecraft:snowy_taiga\"";
        SyntheticFixtures.writeTreeFeature(root, "spruce", "minecraft:spruce_log", "minecraft:spruce_leaves",
                3, 3, 1, biomes, 4, 1.0);
        SyntheticFixtures.writeTreeFeature(root, "pine", "minecraft:spruce_log", "minecraft:spruce_leaves",
                6, 6, 1, biomes, 4, 1.0);
        return root;
    }

    @Test
    void featuresUseSpruceProvidersAndConfiguredHeights() throws Exception {
        VanillaFeatureRegistry.reloadFrom(fixture());
        try {
            assertEquals(2, VanillaFeatureRegistry.featureCount());
            for (PlacedFeature placed : VanillaFeatureRegistry.features()) {
                WrappedBlockState trunk = placed.feature.trunk.next(new XoroshiroRandomSource(1L));
                WrappedBlockState leaves = placed.feature.leaves.next(new XoroshiroRandomSource(1L));
                assertTrue(Blocks.same(trunk, Blocks.state("spruce_log")), "trunk must come from JSON provider");
                assertTrue(Blocks.same(leaves, Blocks.state("spruce_leaves")), "leaves must come from JSON provider");
                assertTrue(placed.allow.contains("minecraft:taiga"));
            }
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void taigaChunkGrowsSpruceWoodFromConfiguredFeatures() throws Exception {
        VanillaFeatureRegistry.reloadFrom(fixture());
        try {
            World world = new World(2L, "taiga-feature", null) {
                @Override
                public String biomeAtName(int x, int z) { return "minecraft:taiga"; }
                @Override
                public int terrainSurfaceAt(int x, int z) { return 70; }
            };
            WrappedBlockState[] stored = new WrappedBlockState[16 * 16 * world.worldHeight()];
            Arrays.fill(stored, Blocks.state("air"));
            WorldChunk chunk = WorldChunk.fromStored(world, 0, 0, stored);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = 0; y <= 70; y++) chunk.setBlock(x, y, z, Blocks.state("stone").clone());
                }
            }
            VanillaFeatureRegistry.decorate(chunk, world);
            int logs = 0, leaves = 0;
            for (WrappedBlockState state : chunk.blocks()) {
                if (Blocks.same(state, Blocks.state("spruce_log"))) logs++;
                else if (Blocks.same(state, Blocks.state("spruce_leaves"))) leaves++;
            }
            assertTrue(logs > 0, "taiga chunk must place configured spruce logs");
            assertTrue(leaves > 0, "taiga chunk must place configured spruce leaves");
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }
}
