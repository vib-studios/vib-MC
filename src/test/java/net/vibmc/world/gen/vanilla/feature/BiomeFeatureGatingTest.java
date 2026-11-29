package net.vibmc.world.gen.vanilla.feature;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** 26.3 biome JSON decides which placed features may run in a biome. */
class BiomeFeatureGatingTest {
    @TempDir Path temporaryDirectory;

    @Test
    void biomeFeaturesAreLoadedFromVanillaBiomeData() throws Exception {
        VanillaFeatureRegistry.reload();
        try {
            assertTrue(VanillaFeatureRegistry.allowsBiomeFeature(
                    "minecraft:deep_dark", "minecraft:sculk_vein"));
            assertFalse(VanillaFeatureRegistry.allowsBiomeFeature(
                    "minecraft:nether_wastes", "minecraft:sculk_vein"));
            assertTrue(VanillaFeatureRegistry.allowsBiomeFeature(
                    "minecraft:crimson_forest", "minecraft:crimson_fungi"));
            assertFalse(VanillaFeatureRegistry.allowsBiomeFeature(
                    "minecraft:plains", "minecraft:crimson_fungi"));
            assertTrue(VanillaFeatureRegistry.allowsBiomeFeature(
                    "minecraft:plains", "minecraft:trees_plains"));
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void netherChunkContainsNoDeepDarkFeatures() throws Exception {
        VanillaFeatureRegistry.reload();
        try {
            World world = new World(260301L, "biome-gating-nether",
                    new WorldStorage(temporaryDirectory.resolve("nether").toString()),
                    WorldEnvironment.NETHER);
            WorldChunk chunk = world.getChunk(0, 0);
            for (WrappedBlockState state : chunk.blocks()) {
                assertFalse(state.getType().getName().toString().contains("sculk"),
                        "deep-dark features must not leak into the nether");
            }
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void netherOresAreEmbeddedInsteadOfFloatingInAir() throws Exception {
        VanillaFeatureRegistry.reload();
        try {
            World world = new World(260301L, "nether-ore-support",
                    new WorldStorage(temporaryDirectory.resolve("ore-nether").toString()),
                    WorldEnvironment.NETHER);
            int[][] offsets = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
            for (int[] at : new int[][]{{0, 0}, {-1, 12}, {4, 19}}) {
                WorldChunk chunk = world.getChunk(at[0], at[1]);
                for (int y = chunk.getMinY(); y <= chunk.getMaxY(); y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            WrappedBlockState state = chunk.getBlock(x, y, z);
                            if (state == null) continue;
                            String name = state.getType().getName().toString();
                            if (!name.endsWith("_ore") && !name.equals("minecraft:ancient_debris")) continue;
                            boolean supported = false;
                            for (int[] offset : offsets) {
                                WrappedBlockState neighbor = neighbor(chunk, x + offset[0], y + offset[1], z + offset[2]);
                                if (neighbor != null && !neighbor.getType().isAir()) {
                                    supported = true;
                                    break;
                                }
                            }
                            if (!supported) {
                                fail("floating " + name + " at " + (at[0] * 16 + x) + "," + y + ","
                                        + (at[1] * 16 + z));
                            }
                        }
                    }
                }
            }
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void overworldOresAndGravelAreEmbeddedInReportedChunk() throws Exception {
        VanillaFeatureRegistry.reload();
        try {
            World world = new World(-5396207011417507010L, "overworld-ore-support",
                    new WorldStorage(temporaryDirectory.resolve("ore-overworld").toString()),
                    WorldEnvironment.OVERWORLD);
            int[][] offsets = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
            WorldChunk chunk = world.getChunk(-90, 112);
            for (int y = chunk.getMinY(); y <= chunk.getMaxY(); y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        WrappedBlockState state = chunk.getBlock(x, y, z);
                        if (state == null) continue;
                        String name = state.getType().getName().toString();
                        if (!name.endsWith("_ore") && !name.equals("minecraft:gravel")) continue;
                        boolean supported = false;
                        for (int[] offset : offsets) {
                            WrappedBlockState adjacent = neighbor(chunk,
                                    x + offset[0], y + offset[1], z + offset[2]);
                            if (adjacent != null && !adjacent.getType().isAir()) {
                                supported = true;
                                break;
                            }
                        }
                        if (!supported) {
                            fail("floating " + name + " at " + (-90 * 16 + x) + "," + y + ","
                                    + (112 * 16 + z));
                        }
                    }
                }
            }
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    private static WrappedBlockState neighbor(WorldChunk chunk, int x, int y, int z) {
        if (x < 0 || x > 15 || z < 0 || z > 15) return null;
        if (y < chunk.getMinY() || y > chunk.getMaxY()) return null;
        return chunk.getBlock(x, y, z);
    }
}
