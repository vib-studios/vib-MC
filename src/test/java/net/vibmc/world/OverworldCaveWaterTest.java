package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Underground cave fluids are aquifer-driven: dry voids remain, and lava is not blanket-placed. */
class OverworldCaveWaterTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void undergroundCavityIsNotFilledWithLavaOrEntirelyWithWater() {
        World world = new World(12345L, "cave-water",
                new WorldStorage(temporaryDirectory.resolve("cave-water").toString()),
                WorldEnvironment.OVERWORLD, false, "default");
        WorldChunk chunk = world.getChunk(0, 0);

        int caveBlocks = 0;
        int waterBlocks = 0;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int worldX = x;
                int worldZ = z;
                int surface = world.terrainSurfaceAt(worldX, worldZ);
                int ceiling = Math.min(world.getSeaLevel() - 1, surface - 6);
                for (int y = 0; y <= ceiling; y++) {
                    WrappedBlockState block = chunk.getBlock(x, y, z);
                    if (Blocks.inTag(block, BlockTags.AIR)) caveBlocks++;
                    if (Blocks.isNamed(block, "water")) waterBlocks++;
                    if (y >= -32) {
                        assertEquals(false, Blocks.isNamed(block, "lava"),
                                "lava must not fill shallow caves at " + worldX + "," + y + "," + worldZ);
                    }
                }
            }
        }
        assertTrue(caveBlocks > 0, "test chunk must contain dry cave voids");
        assertTrue(waterBlocks < caveBlocks + waterBlocks, "aquifers must not flood every cave void");
    }
}
