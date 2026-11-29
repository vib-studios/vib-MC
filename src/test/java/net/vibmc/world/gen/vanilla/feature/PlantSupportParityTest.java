package net.vibmc.world.gen.vanilla.feature;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.enums.Half;
import com.github.retrooper.packetevents.protocol.world.states.type.StateValue;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.gen.vanilla.structure.SyntheticFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ground plants use vanilla host tags and never replace fluids or float. */
class PlantSupportParityTest {
    @TempDir Path temporaryDirectory;

    private WorldChunk decorate(String name, String plant, String host, boolean waterAtTarget)
            throws Exception {
        Path root = temporaryDirectory.resolve(name);
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "configured_feature", name),
                "{\"type\":\"minecraft:simple_block\",\"config\":{\"to_place\":{\"id\":\"minecraft:"
                        + plant + "\"}}}");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "placed_feature", name),
                "{\"feature\":\"minecraft:" + name + "\",\"placement\":["
                        + "{\"type\":\"minecraft:count\",\"count\":1},"
                        + "{\"type\":\"minecraft:height_range\",\"height\":{"
                        + "\"min_inclusive\":{\"absolute\":70},\"max_inclusive\":{\"absolute\":70}}}]}");
        VanillaFeatureRegistry.reloadFrom(root);
        try {
            World world = new World(77L, "plant-support-" + name, null) {
                @Override public String biomeAtName(int x, int z) { return "minecraft:forest"; }
                @Override public int terrainSurfaceAt(int x, int z) { return 70; }
            };
            WrappedBlockState[] stored = new WrappedBlockState[16 * 16 * world.worldHeight()];
            Arrays.fill(stored, Blocks.state("air"));
            WorldChunk chunk = WorldChunk.fromStored(world, 0, 0, stored);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = world.getMinY(); y <= 69; y++) {
                        chunk.setBlock(x, y, z, Blocks.state(host).clone());
                    }
                    if (waterAtTarget) chunk.setBlock(x, 70, z, Blocks.state("water").clone());
                }
            }
            VanillaFeatureRegistry.decorate(chunk, world);
            return chunk;
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    private static int count(WorldChunk chunk, String name) {
        int total = 0;
        for (WrappedBlockState state : chunk.blocks()) {
            if (Blocks.isNamed(state, name)) total++;
        }
        return total;
    }

    private static int countHalf(WorldChunk chunk, String name, Half half) {
        int total = 0;
        for (WrappedBlockState state : chunk.blocks()) {
            if (Blocks.isNamed(state, name) && state != null && state.hasProperty(StateValue.HALF)
                    && state.getHalf() == half) total++;
        }
        return total;
    }

    @Test
    void shortGrassRequiresVegetationSupport() throws Exception {
        assertEquals(1, count(decorate("grass_soil", "short_grass", "grass_block", false),
                "short_grass"));
        assertEquals(0, count(decorate("grass_sand", "short_grass", "sand", false),
                "short_grass"));
    }

    @Test
    void groundPlantsNeverReplaceWater() throws Exception {
        assertEquals(0, count(decorate("grass_water", "short_grass", "grass_block", true),
                "short_grass"));
        assertEquals(0, count(decorate("dry_grass_water", "short_dry_grass", "sand", true),
                "short_dry_grass"));
    }

    @Test
    void dryVegetationUsesDryHostTags() throws Exception {
        assertEquals(1, count(decorate("dry_grass_sand", "short_dry_grass", "sand", false),
                "short_dry_grass"));
        assertEquals(1, count(decorate("dead_bush_sand", "dead_bush", "sand", false),
                "dead_bush"));
        assertEquals(0, count(decorate("dry_grass_stone", "short_dry_grass", "stone", false),
                "short_dry_grass"));
    }

    @Test
    void doubleHeightPlantsPlaceBothHalves() throws Exception {
        WorldChunk chunk = decorate("tall_grass_pair", "tall_grass", "grass_block", false);
        assertTrue(countHalf(chunk, "tall_grass", Half.LOWER) > 0);
        assertTrue(countHalf(chunk, "tall_grass", Half.UPPER) > 0);
        assertEquals(0, count(decorate("tall_grass_sand", "tall_grass", "sand", false),
                "tall_grass"));
    }
}
