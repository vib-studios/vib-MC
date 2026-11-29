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

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Flowers must never be left floating in a cave void. */
class FlowerSupportTest {
    @TempDir Path temporaryDirectory;

    private Path fixture() throws Exception {
        Path root = temporaryDirectory.resolve("flower-pack");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "configured_feature", "flower"),
                "{\"type\":\"minecraft:simple_block\",\"config\":{\"to_place\":{\"id\":\"minecraft:poppy\"}}}");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "placed_feature", "flower"),
                "{\"feature\":\"minecraft:flower\",\"placement\":[{\"type\":\"minecraft:count\",\"count\":1},"
                        + "{\"type\":\"minecraft:height_range\",\"height\":{"
                        + "\"min_inclusive\":{\"absolute\":71},\"max_inclusive\":{\"absolute\":71}}}]}");
        return root;
    }

    private World world() {
        return new World(31L, "flower-support", null) {
            @Override public String biomeAtName(int x, int z) { return "minecraft:forest"; }
            @Override public int terrainSurfaceAt(int x, int z) { return 70; }
        };
    }

    private int decorate(boolean withGround) throws Exception {
        VanillaFeatureRegistry.reloadFrom(fixture());
        try {
            World world = world();
            WrappedBlockState[] stored = new WrappedBlockState[16 * 16 * world.worldHeight()];
            Arrays.fill(stored, Blocks.state("air"));
            WorldChunk chunk = WorldChunk.fromStored(world, 0, 0, stored);
            if (withGround) {
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        chunk.setBlock(x, 70, z, Blocks.state("grass_block").clone());
                    }
                }
            }
            VanillaFeatureRegistry.decorate(chunk, world);
            int poppies = 0;
            for (WrappedBlockState state : chunk.blocks()) {
                if (Blocks.isNamed(state, "poppy")) {
                    poppies++;
                }
            }
            return poppies;
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void poppyIsPlacedWhenItHasSolidGround() throws Exception {
        assertEquals(1, decorate(true));
    }

    @Test
    void poppyIsRejectedWhenItsSupportIsAir() throws Exception {
        assertEquals(0, decorate(false));
    }
}
