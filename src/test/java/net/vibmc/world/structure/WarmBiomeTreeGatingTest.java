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

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tree features honour biome allow lists and inverted deny modifiers. */
class WarmBiomeTreeGatingTest {
    @TempDir Path temporaryDirectory;

    private static World world(String biome) {
        return new World(2L, "biome-gate-" + biome, null) {
            @Override
            public String biomeAtName(int x, int z) { return biome; }
            @Override
            public int terrainSurfaceAt(int x, int z) { return 70; }
        };
    }

    private static int oakBlocks(String biome) {
        World world = world(biome);
        WrappedBlockState[] stored = new WrappedBlockState[16 * 16 * world.worldHeight()];
        Arrays.fill(stored, Blocks.state("air"));
        WorldChunk chunk = WorldChunk.fromStored(world, 0, 0, stored);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 0; y <= 70; y++) chunk.setBlock(x, y, z, Blocks.state("stone").clone());
            }
        }
        VanillaFeatureRegistry.decorate(chunk, world);
        int count = 0;
        for (WrappedBlockState state : chunk.blocks()) {
            if (Blocks.inTag(state, BlockTags.LOGS) || Blocks.inTag(state, BlockTags.LEAVES)) count++;
        }
        return count;
    }

    @Test
    void explicitAllowListIncludesWarmBiomesButExcludesBarrenOnes() throws Exception {
        Path root = temporaryDirectory.resolve("allow-pack");
        SyntheticFixtures.writeTreeFeature(root, "oak", "minecraft:oak_log", "minecraft:oak_leaves",
                4, 4, 1,"\"minecraft:savanna\",\"minecraft:jungle\",\"minecraft:forest\"", 1, 1.0);
        VanillaFeatureRegistry.reloadFrom(root);
        try {
            assertTrue(oakBlocks("minecraft:savanna") > 0, "savanna must get a placement attempt");
            assertTrue(oakBlocks("minecraft:jungle") > 0, "jungle must get a placement attempt");
            assertTrue(oakBlocks("minecraft:desert") == 0, "desert must be denied");
            assertTrue(oakBlocks("minecraft:ocean") == 0, "ocean must be denied");
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void invertedBiomeModifierDeniesASpecies() throws Exception {
        Path root = temporaryDirectory.resolve("deny-pack");
        SyntheticFixtures.writeTreeFeature(root, "oak", "minecraft:oak_log", "minecraft:oak_leaves",
                4, 4, 1,"", 1, 1.0);
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "placed_feature", "oak"),
                "{\"feature\":\"minecraft:oak\",\"placement\":[{\"type\":\"minecraft:count\",\"count\":1},"
                        + "{\"type\":\"minecraft:heightmap\",\"heightmap\":\"WORLD_SURFACE\"},"
                        + "{\"type\":\"minecraft:biome\",\"name\":\"minecraft:savanna\",\"invert\":true}]}");
        VanillaFeatureRegistry.reloadFrom(root);
        try {
            assertTrue(oakBlocks("minecraft:forest") > 0);
            assertTrue(oakBlocks("minecraft:savanna") == 0, "inverted biome modifier must deny savanna");
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }
}
