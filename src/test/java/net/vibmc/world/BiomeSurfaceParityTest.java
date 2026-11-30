package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.world.biome.Biome;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.biome.Biomes;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Biomes come from the vanilla climate functions, not from a height heuristic. */
class BiomeSurfaceParityTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void riverBiomesAreResolvedFromVanillaClimate() {
        World world = world("biome-river-parity");
        assertEquals(Biomes.RIVER, world.biomeAt(80, 0));
        assertEquals(Biomes.RIVER, world.biomeAt(83, 3), "biome is constant across a quart cell");
        assertEquals(Biomes.OLD_GROWTH_PINE_TAIGA, world.biomeAt(64, 0));
        assertEquals(Biomes.TAIGA, world.biomeAt(0, 0));
    }

    @Test
    void snowDoesNotSpreadToWarmOrSubmergedColumns() {
        World world = world("biome-surface-no-snow");
        WorldChunk snowy = world.getChunk(Math.floorDiv(-3712, 16), Math.floorDiv(-96, 16));
        boolean hasSnow = false;
        for (WrappedBlockState block : snowy.blocks()) {
            if (Blocks.same(block, Blocks.state("snow"))) hasSnow = true;
        }
        assertTrue(hasSnow, "snowy plains should generate surface snow");

        WorldChunk warm = world.getChunk(Math.floorDiv(2112, 16), Math.floorDiv(608, 16));
        for (WrappedBlockState block : warm.blocks()) {
            assertFalse(Blocks.same(block, Blocks.state("snow")), "desert chunk must not generate snow");
        }
        Biome submerged = world.biomeAt(-3488, -800);
        assertEquals(Biomes.SNOWY_BEACH, submerged);
        assertTrue(world.terrainSurfaceAt(-3488, -800) < world.getSeaLevel());
    }

    @Test
    void badlandsSurfaceUsesTerracottaInsteadOfGrass() {
        World world = new World(-5396207011417507010L, "badlands-surface",
                new WorldStorage(temporaryDirectory.resolve("badlands-surface").toString()),
                WorldEnvironment.OVERWORLD);
        WorldChunk chunk = world.getChunk(18080, 181);
        int checked = 0;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int wx = 18080 * 16 + x, wz = 181 * 16 + z;
                if (!Biomes.BADLANDS.equals(world.biomeAt(wx, wz))) continue;
                WrappedBlockState top = chunk.getBlock(x, world.terrainSurfaceAt(wx, wz), z);
                String name = top.getType().getName().toString();
                assertFalse(name.endsWith("grass_block"), "badlands surface must not be grass");
                assertFalse(name.endsWith(":dirt"), "badlands surface must not be dirt");
                assertTrue(name.endsWith("_terracotta") || name.endsWith(":terracotta"),
                        "badlands surface must be terracotta, got " + name);
                checked++;
            }
        }
        assertTrue(checked > 0, "test chunk must contain badlands columns");
    }

    private World world(String name) {
        return new World(260301L, name,
                new WorldStorage(temporaryDirectory.resolve(name).toString()), WorldEnvironment.OVERWORLD);
    }
}
