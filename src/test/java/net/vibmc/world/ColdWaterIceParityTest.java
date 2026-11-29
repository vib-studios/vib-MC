package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.world.biome.Biome;
import com.github.retrooper.packetevents.protocol.world.biome.Biomes;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cold underwater columns freeze over at the water surface; warm water stays open. */
class ColdWaterIceParityTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void snowyBeachFreezesItsWaterSurface() {
        World world = world("cold-water-ice");
        int x = -3488, z = -800;
        assertEquals(Biomes.SNOWY_BEACH, world.biomeAt(x, z));
        int surface = world.terrainSurfaceAt(x, z);
        int seaLevel = world.getSeaLevel();
        assertTrue(surface < seaLevel, "fixture must be an underwater cold column");
        WorldChunk chunk = surfaceChunk(world, x, z);
        int lx = Math.floorMod(x, 16), lz = Math.floorMod(z, 16);
        assertTrue(Blocks.same(chunk.getBlock(lx, seaLevel, lz), Blocks.state("ice")),
                "cold water surface at " + x + "," + z + " should be ice");
        if (surface + 2 <= seaLevel) {
            assertTrue(Blocks.same(chunk.getBlock(lx, seaLevel - 1, lz), Blocks.state("water")),
                    "only the top water block freezes");
        }
    }

    @Test
    void warmWaterDoesNotFreeze() {
        World world = world("warm-water-open");
        int x = 240, z = 544;
        Biome biome = world.biomeAt(x, z);
        assertTrue(Biomes.OCEAN.equals(biome) || Biomes.DEEP_OCEAN.equals(biome));
        WorldChunk chunk = surfaceChunk(world, x, z);
        int lx = Math.floorMod(x, 16), lz = Math.floorMod(z, 16);
        assertTrue(Blocks.same(chunk.getBlock(lx, world.getSeaLevel(), lz), Blocks.state("water")),
                "warm ocean at " + x + "," + z + " must stay open water");
    }

    private World world(String name) {
        return new World(260301L, name,
                new WorldStorage(temporaryDirectory.resolve(name).toString()), WorldEnvironment.OVERWORLD);
    }

    private static WorldChunk surfaceChunk(World world, int x, int z) {
        return world.getChunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
    }
}
