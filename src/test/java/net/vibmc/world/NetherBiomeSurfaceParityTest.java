package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.gen.vanilla.VanillaDensity;
import net.vibmc.world.gen.vanilla.VanillaNetherBiomeSource;
import net.vibmc.world.gen.vanilla.structure.BlockStateResolver;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Nether climate resolution and biome-specific surface material parity. */
class NetherBiomeSurfaceParityTest {
    private static final long SEED = 260301L;
    private static final int SCAN_RADIUS = 256;
    private static final int SCAN_STEP = 32;

    @TempDir
    Path temporaryDirectory;

    @Test
    void densityNoiseAtExposesVendoredNetherNoise() {
        VanillaDensity density = new VanillaDensity(SEED, true);
        double origin = density.noiseAt("minecraft:nether/temperature", 0.0, 0.0, 0.0);
        double away = density.noiseAt("minecraft:nether/temperature", 100.0, 0.0, 100.0);
        assertTrue(Double.isFinite(origin) && Double.isFinite(away));
        assertNotEquals(origin, away, "climate noise must vary with x/z");
    }

    @Test
    void netherBiomeVariesAcrossBoundedScanForFixedSeed() {
        World world = netherWorld("biome-scan");
        Set<String> names = new HashSet<>();
        for (int x = -SCAN_RADIUS; x <= SCAN_RADIUS; x += SCAN_STEP) {
            for (int z = -SCAN_RADIUS; z <= SCAN_RADIUS; z += SCAN_STEP) {
                names.add(world.biomeAtName(x, z));
            }
        }
        assertTrue(names.size() > 1, "nether biome must not be hardcoded at every column");
        assertTrue(names.contains("minecraft:nether_wastes"), "missing expected nether biome: " + names);
    }

    @Test
    void netherSurfaceBlockFollowsBiome() {
        VanillaNetherBiomeSource source = new VanillaNetherBiomeSource(SEED);
        Map<String, int[]> sites = new LinkedHashMap<>();
        for (int x = -SCAN_RADIUS; x <= SCAN_RADIUS && sites.size() < 3; x += SCAN_STEP) {
            for (int z = -SCAN_RADIUS; z <= SCAN_RADIUS && sites.size() < 3; z += SCAN_STEP) {
                String name = source.nameAt(x, z);
                if (!sites.containsKey(name)) sites.put(name, new int[]{x, z});
            }
        }
        assertTrue(sites.size() >= 2, "bounded scan must find at least two nether biomes");

        Set<WrappedBlockState> observed = new HashSet<>();
        int index = 0;
        for (Map.Entry<String, int[]> site : sites.entrySet()) {
            String name = site.getKey();
            int x = site.getValue()[0];
            int z = site.getValue()[1];
            World world = netherWorld("surface-" + index++);
            assertEquals(name, world.biomeAtName(x, z), "world and source must agree at " + x + "," + z);
            WorldChunk chunk = world.getChunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
            int surface = world.terrainSurfaceAt(x, z);
            assertTrue(surface > 0 && surface < 122, "unexpected nether surface at " + x + "," + z + ": " + surface);

            WrappedBlockState expected = BlockStateResolver.resolve(
                    surfaceBlock(name), Collections.<String, String>emptyMap());
            WrappedBlockState actual = chunk.getBlock(Math.floorMod(x, 16), surface, Math.floorMod(z, 16));
            assertEquals(expected.getGlobalId(), actual.getGlobalId(),
                    "wrong surface block for " + name + " at " + x + "," + z + "," + surface);
            observed.add(actual);
        }
        assertTrue(observed.size() >= 2, "different biomes must produce different surface blocks");
    }

    private World netherWorld(String name) {
        return new World(SEED, name,
                new WorldStorage(temporaryDirectory.resolve(name).toString()), WorldEnvironment.NETHER);
    }

    private static String surfaceBlock(String biomeName) {
        if (biomeName.endsWith(":soul_sand_valley")) return "minecraft:soul_sand";
        if (biomeName.endsWith(":crimson_forest")) return "minecraft:crimson_nylium";
        if (biomeName.endsWith(":warped_forest")) return "minecraft:warped_nylium";
        if (biomeName.endsWith(":basalt_deltas")) return "minecraft:basalt";
        return "minecraft:netherrack";
    }
}
