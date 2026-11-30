package net.vibmc.world.gen.vanilla;

import net.vibmc.world.Blocks;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Deep lava pockets are noise-gated and shallow caves are never lava. */
class AquiferParityTest {
    @Test
    void deepCavesMixLavaWaterAndDryVoids() {
        VanillaAquifer aquifer = new VanillaAquifer(-5396207011417507010L);
        int lava = 0, water = 0, air = 0;
        for (int x = -32; x < 32; x++) {
            for (int z = -32; z < 32; z++) {
                for (int y = -48; y < -32; y++) {
                    com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState state =
                            aquifer.fluidAt(x, y, z);
                    if (Blocks.isNamed(state, "lava")) lava++;
                    else if (Blocks.isNamed(state, "water")) water++;
                    else air++;
                }
            }
        }
        assertTrue(lava > 0, "deep lava pockets must exist");
        assertTrue(water > 0, "deep water aquifers must exist");
        assertTrue(air > 0, "dry cave voids must remain");
        assertTrue(lava < air, "lava must not be the default cave fill");
    }

    @Test
    void shallowCavesNeverContainLava() {
        VanillaAquifer aquifer = new VanillaAquifer(-5396207011417507010L);
        for (int x = -32; x < 32; x++) {
            for (int z = -32; z < 32; z++) {
                for (int y = -20; y <= 0; y++) {
                    assertEquals(false, Blocks.isNamed(aquifer.fluidAt(x, y, z), "lava"),
                            "lava at " + x + "," + y + "," + z);
                }
            }
        }
    }
}
