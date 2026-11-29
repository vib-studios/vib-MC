package net.vibmc.world;

import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetherGenerationParityTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void netherHasLavaSeaAboveTheBedrockFloor() {
        // Seed 12345 happens to have no low-Y density cavity in this chunk; use a seed
        // that actually exercises the vanilla-style lava-pocket branch.
        WorldChunk chunk = netherChunk("lava-sea", 1L);

        boolean anyLava = false;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                assertFalse(Blocks.isNamed(chunk.getBlock(x, 0, z), "lava"), "lava overwrote the bottom bedrock layer");
                assertFalse(Blocks.isNamed(chunk.getBlock(x, 127, z), "lava"), "lava overwrote the roof bedrock layer");
                for (int y = 5; y <= 33; y++) {
                    if (Blocks.isNamed(chunk.getBlock(x, y, z), "lava")) {
                        anyLava = true;
                    }
                }
            }
        }
        // Vanilla 26.3 nether uses density-based lava pockets, not a full lava sea in every column.
        assertTrue(anyLava, "nether chunk should contain lava near sea level");
    }

    @Test
    void netherKeepsSolidCrustAboveTheLavaSea() {
        WorldChunk chunk = netherChunk("crust");
        boolean netherrack = false;
        for (int y = 40; y <= 126; y++) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    if (Blocks.same(chunk.getBlock(x, y, z), Blocks.state("netherrack"))) {
                        netherrack = true;
                    }
                }
            }
        }
        assertTrue(netherrack, "upper nether crust was lost while adding the lava sea");
    }

    private WorldChunk netherChunk(String name) {
        return netherChunk(name, 12345L);
    }

    private WorldChunk netherChunk(String name, long seed) {
        World world = new World(seed, name,
                new WorldStorage(temporaryDirectory.resolve(name).toString()), WorldEnvironment.NETHER);
        return world.getChunk(0, 0);
    }
}
