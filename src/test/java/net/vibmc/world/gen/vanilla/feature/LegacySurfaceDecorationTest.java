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

/** Legacy terrain rolls must not place biome-specific plants behind the feature system. */
class LegacySurfaceDecorationTest {
    @TempDir Path temporaryDirectory;

    @Test
    void forestTerrainDoesNotPlaceMelonsOrFlowers() throws Exception {
        World world = new World(1L, "legacy-plants",
                new WorldStorage(temporaryDirectory.resolve("storage").toString()),
                WorldEnvironment.OVERWORLD, false, "default") {
            @Override public String biomeAtName(int x, int z) { return "minecraft:forest"; }
            @Override public int terrainSurfaceAt(int x, int z) { return 70; }
        };
        WorldChunk chunk = WorldChunk.generate(world, 0, 0, false);
        for (WrappedBlockState state : chunk.blocks()) {
            if (state == null || state.getType() == null) continue;
            String name = state.getType().getName().toString();
            int colon = name.indexOf(':');
            String bare = colon >= 0 ? name.substring(colon + 1) : name;
            assertFalse(bare.equals("melon") || bare.equals("pumpkin")
                            || bare.equals("poppy") || bare.equals("dandelion")
                            || bare.equals("brown_mushroom") || bare.equals("red_mushroom"),
                    "terrain must not plant " + bare + " outside the feature pipeline");
        }
    }
}
