package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.world.biome.Biome;
import com.github.retrooper.packetevents.protocol.world.biome.Biomes;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Seed 260301 biome fixtures decoded from the vanilla 26.3 world. */
class VanillaBiomeParityTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void overworldQuartBiomesMatchVanilla() {
        World world = new World(260301L, "vanilla-biome-parity",
                new WorldStorage(temporaryDirectory.resolve("vanilla-biome-parity").toString()),
                WorldEnvironment.OVERWORLD);

        assertBiome(world, 0, 0, Biomes.TAIGA);
        assertBiome(world, 16, 0, Biomes.TAIGA);
        assertBiome(world, 64, 0, Biomes.OLD_GROWTH_PINE_TAIGA);
        assertBiome(world, 80, 0, Biomes.RIVER);
    }

    private static void assertBiome(World world, int x, int z, Biome expected) {
        Biome actual = world.biomeAt(x, z);
        assertEquals(expected.getName().toString(), actual.getName().toString(),
                "biome at " + x + "," + z);
    }
}
