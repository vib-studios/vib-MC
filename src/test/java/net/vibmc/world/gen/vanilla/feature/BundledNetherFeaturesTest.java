package net.vibmc.world.gen.vanilla.feature;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.gen.vanilla.structure.BlockStateResolver;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Bundled 26.3 features must load beyond trees and decorate nether forest chunks. */
class BundledNetherFeaturesTest {
    private static WrappedBlockState state(String name) {
        WrappedBlockState state = BlockStateResolver.resolve(name, Collections.<String, String>emptyMap());
        assertNotNull(state, "test state must resolve: " + name);
        return state;
    }

    @Test
    void bundledCatalogLoadsMoreThanOneHundredPlacedFeatures() throws Exception {
        VanillaFeatureRegistry.reload();
        try {
            assertTrue(VanillaFeatureRegistry.featureCount() > 100,
                    "expected the vendored 26.3 placed-feature set to load");
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void crimsonForestChunkReceivesNetherFeatureBlocks() throws Exception {
        VanillaFeatureRegistry.reload();
        try {
            World world = new World(23L, "nether-features", null, WorldEnvironment.NETHER) {
                @Override
                public String biomeAtName(int x, int z) { return "minecraft:crimson_forest"; }
                @Override
                public int terrainSurfaceAt(int x, int z) { return 64; }
            };
            WrappedBlockState[] stored = new WrappedBlockState[16 * 16 * world.worldHeight()];
            Arrays.fill(stored, Blocks.state("air"));
            WorldChunk chunk = WorldChunk.fromStored(world, 0, 0, stored);
            WrappedBlockState netherrack = state("minecraft:netherrack");
            WrappedBlockState nylium = state("minecraft:crimson_nylium");
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = 0; y <= 63; y++) chunk.setBlock(x, y, z, netherrack.clone());
                    chunk.setBlock(x, 64, z, nylium.clone());
                }
            }
            VanillaFeatureRegistry.decorate(chunk, world);
            String[] netherFeatures = {"minecraft:crimson_roots", "minecraft:crimson_fungus",
                    "minecraft:warped_roots", "minecraft:warped_fungus", "minecraft:crimson_stem",
                    "minecraft:warped_stem", "minecraft:ancient_debris", "minecraft:blackstone",
                    "minecraft:basalt", "minecraft:glow_lichen", "minecraft:shroomlight"};
            int placed = 0;
            for (String name : netherFeatures) {
                WrappedBlockState expected = state(name);
                for (WrappedBlockState actual : chunk.blocks()) {
                    if (actual != null && actual.getType() == expected.getType()) {
                        placed++;
                        break;
                    }
                }
            }
            assertTrue(placed > 0, "a bundled nether feature must place its configured blocks");
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }
}
