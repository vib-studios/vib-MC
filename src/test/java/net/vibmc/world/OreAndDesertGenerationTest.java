package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.world.biome.Biome;
import com.github.retrooper.packetevents.protocol.world.biome.Biomes;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.gen.OreGenerator;
import net.vibmc.world.gen.TerrainGenerator;
import net.vibmc.world.gen.vanilla.feature.VanillaFeatureRegistry;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ore veins and desert cacti. */
class OreAndDesertGenerationTest {
    @Test
    void everyOreTypeGeneratesSomewhere() {
        TerrainGenerator terrain = new TerrainGenerator(4242L);
        Set<String> found = new HashSet<>();
        for (int x = 0; x < 160; x++) {
            for (int z = 0; z < 160; z++) {
                for (int y = 6; y < 90; y += 3) {
                    com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState ore =
                            OreGenerator.oreAt(terrain, x, y, z);
                    if (ore != null) found.add(ore.getType().getName().toString());
                }
            }
        }
        for (String expected : new String[]{"coal_ore", "copper_ore", "iron_ore",
                "gold_ore", "redstone_ore", "diamond_ore",
                "lapis_ore", "emerald_ore"}) {
            assertTrue(found.contains(expected), "expected " + expected + " to generate, found " + found);
        }
    }

    @Test
    void oreGeneratesInVeinsRatherThanSingleBlocks() {
        TerrainGenerator terrain = new TerrainGenerator(99L);
        int veins = 0;
        int clustered = 0;
        for (int x = 0; x < 120; x++) {
            for (int z = 0; z < 120; z++) {
                for (int y = 6; y < 60; y++) {
                    if (OreGenerator.oreAt(terrain, x, y, z) == null) continue;
                    veins++;
                    // A vein block should touch at least one more block of the same ore.
                    boolean touching =
                            sameOre(terrain, x, y, z, x + 1, y, z) || sameOre(terrain, x, y, z, x - 1, y, z)
                            || sameOre(terrain, x, y, z, x, y + 1, z) || sameOre(terrain, x, y, z, x, y - 1, z)
                            || sameOre(terrain, x, y, z, x, y, z + 1) || sameOre(terrain, x, y, z, x, y, z - 1);
                    if (touching) clustered++;
                }
            }
        }
        assertTrue(veins > 100, "ore should be reasonably common, found " + veins);
        assertTrue(clustered * 100L / veins > 80,
                "most ore blocks should belong to a vein, only " + (clustered * 100L / veins) + "% did");
    }

    private static boolean sameOre(TerrainGenerator terrain, int x, int y, int z, int nx, int ny, int nz) {
        com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState first =
                OreGenerator.oreAt(terrain, x, y, z);
        com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState second =
                OreGenerator.oreAt(terrain, nx, ny, nz);
        return first != null && second != null && Blocks.same(first, second);
    }

    @Test
    void deepslateHostUsesDeepslateOreVariants() {
        TerrainGenerator terrain = new TerrainGenerator(4242L);
        boolean sawDeepslateVariant = false;
        for (int x = 0; x < 160 && !sawDeepslateVariant; x++) {
            for (int z = 0; z < 160 && !sawDeepslateVariant; z++) {
                for (int y = 6; y < 90; y += 3) {
                    com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState stoneOre =
                            OreGenerator.oreAt(terrain, x, y, z, false);
                    com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState deepOre =
                            OreGenerator.oreAt(terrain, x, y, z, true);
                    if (stoneOre == null || deepOre == null) continue;
                    assertTrue(deepOre.getType().getName().toString().startsWith("deepslate_"),
                            "deepslate host should produce deepslate variant, got " + deepOre.getType().getName());
                    sawDeepslateVariant = true;
                    break;
                }
            }
        }
        assertTrue(sawDeepslateVariant, "expected at least one deepslate ore variant in sampled area");
    }

    @Test
    void emeraldOreOnlyGeneratesInMountainBiomes() {
        TerrainGenerator terrain = new TerrainGenerator(4242L);
        int emeraldPoints = 0;
        int mountainEmeraldPoints = 0;
        for (int x = 0; x < 256; x += 2) {
            for (int z = 0; z < 256; z += 2) {
                for (int y = 5; y <= 32; y += 2) {
                    WrappedBlockState base = OreGenerator.oreAt(terrain, x, y, z, false, null);
                    if (!Blocks.same(base, Blocks.state("emerald_ore"))) continue;
                    emeraldPoints++;
                    WrappedBlockState plains = OreGenerator.oreAt(terrain, x, y, z, false, Biomes.PLAINS);
                    WrappedBlockState mountain = OreGenerator.oreAt(terrain, x, y, z, false, Biomes.WINDSWEPT_HILLS);
                    assertTrue(plains == null,
                            "emerald ore should not generate outside mountain biomes at " + x + "," + y + "," + z);
                    assertTrue(Blocks.same(mountain, Blocks.state("emerald_ore")),
                            "emerald ore should generate in mountain biomes at " + x + "," + y + "," + z);
                    if (mountain != null) mountainEmeraldPoints++;
                }
            }
        }
        assertTrue(emeraldPoints > 0, "expected emerald vein points in sampled area");
        assertTrue(mountainEmeraldPoints > 0, "expected mountain emerald points in sampled area");
    }

    private static boolean isMountainBiome(com.github.retrooper.packetevents.protocol.world.biome.Biome biome) {
        if (biome == null) return false;
        if (Biomes.WINDSWEPT_HILLS.equals(biome) || Biomes.SNOWY_SLOPES.equals(biome)) return true;
        String name = biome.getName() == null ? "" : biome.getName().toString();
        return "minecraft:windswept_gravelly_hills".equals(name)
                || "minecraft:windswept_forest".equals(name)
                || "minecraft:meadow".equals(name)
                || "minecraft:grove".equals(name)
                || "minecraft:jagged_peaks".equals(name)
                || "minecraft:frozen_peaks".equals(name)
                || "minecraft:stony_peaks".equals(name);
    }

    private static String biomeName(com.github.retrooper.packetevents.protocol.world.biome.Biome biome) {
        return biome == null || biome.getName() == null ? "unknown" : biome.getName().toString();
    }

    @Test
    void deepOresStayDeepAndCoalDoesNot() {
        TerrainGenerator terrain = new TerrainGenerator(555L);
        for (int x = 0; x < 200; x++) {
            for (int z = 0; z < 200; z++) {
                for (int y = 40; y < 120; y += 2) {
                    com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState ore =
                            OreGenerator.oreAt(terrain, x, y, z);
                    if (ore == null) continue;
                    assertTrue(!Blocks.same(ore, Blocks.state("diamond_ore")) && !Blocks.same(ore, Blocks.state("redstone_ore")),
                            "diamond and redstone must stay below y=16, found one at y=" + y);
                }
            }
        }
    }

    @Test
    void cactiGenerateOnDesertSand() {
        World world = new World(260301L, "desert-test");
        int cacti = 0;
        int checkedChunks = 0;
        for (int chunkX = 130; chunkX < 135 && cacti == 0; chunkX++) {
            for (int chunkZ = 36; chunkZ < 41 && cacti == 0; chunkZ++) {
                // Only generate chunks whose centre is desert, so the test stays quick.
                if (!Biomes.DESERT.equals(world.biomeAt(chunkX * 16 + 8, chunkZ * 16 + 8))) continue;
                checkedChunks++;
                WorldChunk chunk = world.getChunk(chunkX, chunkZ);
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        for (int y = 60; y < 120; y++) {
                            if (!Blocks.same(chunk.getBlock(x, y, z), Blocks.state("cactus"))) continue;
                            cacti++;
                            boolean supported = Blocks.same(chunk.getBlock(x, y - 1, z), Blocks.state("sand"))
                                    || Blocks.same(chunk.getBlock(x, y - 1, z), Blocks.state("cactus"));
                            assertTrue(supported, "a cactus must sit on sand or another cactus");
                        }
                    }
                }
            }
        }
        assertTrue(checkedChunks > 0, "the test seed must contain desert");
        assertTrue(cacti > 0, "deserts should generate cacti");
    }

    @Test
    void cactiDoNotGenerateOutsideDeserts() {
        World world = new World(2024L, "no-cactus-test");
        for (int chunkX = 0; chunkX < 6; chunkX++) {
            for (int chunkZ = 0; chunkZ < 6; chunkZ++) {
                if (Biomes.DESERT.equals(world.biomeAt(chunkX * 16 + 8, chunkZ * 16 + 8))) continue;
                WorldChunk chunk = world.getChunk(chunkX, chunkZ);
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        if (!Biomes.DESERT.equals(world.biomeAt(chunkX * 16 + x, chunkZ * 16 + z))) {
                            for (int y = 0; y < 256; y++) {
                                assertTrue(!Blocks.same(chunk.getBlock(x, y, z), Blocks.state("cactus")),
                                        "cacti must not generate outside desert biomes");
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void upperCoalBandGeneratesAboveTheLowerBand() {
        boolean found = false;
        for (long seed : new long[]{4242L, 99L, 555L, 31337L}) {
            TerrainGenerator terrain = new TerrainGenerator(seed);
            for (int x = 0; x < 96 && !found; x++) {
                for (int z = 0; z < 96 && !found; z++) {
                    for (int y = 130; y <= 180; y += 2) {
                        WrappedBlockState ore = OreGenerator.oreAt(terrain, x, y, z);
                        if (ore != null && Blocks.same(ore, Blocks.state("coal_ore"))) {
                            found = true;
                            break;
                        }
                    }
                }
            }
            if (found) break;
        }
        assertTrue(found, "expected an independent upper coal band above y=128");
    }

    @Test
    void shallowIronAndCopperFormWideVeins() {
        TerrainGenerator terrain = new TerrainGenerator(4242L);
        boolean foundWideVein = false;
        for (int x = 0; x < 96 && !foundWideVein; x++) {
            for (int z = 0; z < 96 && !foundWideVein; z++) {
                for (int y = 6; y <= 24 && !foundWideVein; y++) {
                    WrappedBlockState ore = OreGenerator.oreAt(terrain, x, y, z);
                    if (ore == null || (!Blocks.same(ore, Blocks.state("iron_ore"))
                            && !Blocks.same(ore, Blocks.state("copper_ore")))) continue;
                    int run = 0;
                    for (int dx = 0; dx < 6; dx++) {
                        if (!sameOre(terrain, x, y, z, x + dx, y, z)) break;
                        run++;
                    }
                    if (run >= 6) foundWideVein = true;
                }
            }
        }
        assertTrue(foundWideVein, "expected at least one wide shallow iron or copper vein");
    }

    @Test
    void snowyBiomesGenerateSnowLayers() {
        World world = new World(260301L, "snow-parity-test");
        WorldChunk chunk = world.getChunk(Math.floorDiv(-3712, 16), Math.floorDiv(-96, 16));
        int snowBlocks = 0;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 40; y < 140; y++) {
                    if (Blocks.same(chunk.getBlock(x, y, z), Blocks.state("snow"))) snowBlocks++;
                }
            }
        }
        assertTrue(snowBlocks > 0, "snowy biomes should generate surface snow layers");
    }

    @Test
    void forestBiomesGenerateMushroomsOrMelon() throws Exception {
        VanillaFeatureRegistry.reload();
        try {
            World world = new World(777L, "forest-parity-test");
            int forestColumns = 0;
            int decorators = 0;
            for (int chunkX = 0; chunkX < 28 && decorators == 0; chunkX++) {
                for (int chunkZ = 0; chunkZ < 28 && decorators == 0; chunkZ++) {
                    Biome biome = world.biomeAt(chunkX * 16 + 8, chunkZ * 16 + 8);
                    if (!Biomes.FOREST.equals(biome) && !Biomes.DARK_FOREST.equals(biome)) continue;
                    forestColumns++;
                    WorldChunk chunk = world.getChunk(chunkX, chunkZ);
                    for (int x = 0; x < 16; x++) {
                        for (int z = 0; z < 16; z++) {
                            for (int y = 60; y < 90; y++) {
                                WrappedBlockState block = chunk.getBlock(x, y, z);
                                if (Blocks.same(block, Blocks.state("brown_mushroom")) || Blocks.same(block, Blocks.state("red_mushroom"))
                                        || Blocks.same(block, Blocks.state("melon"))) decorators++;
                            }
                        }
                    }
                }
            }
            assertTrue(forestColumns > 0, "test seed should contain forest biomes");
            assertTrue(decorators > 0, "biome JSON features should plant forest decorators");
        } finally {
            VanillaFeatureRegistry.clear();
        }
    }

    @Test
    void oceanFloorsGenerateKelp() throws Exception {
        VanillaFeatureRegistry.reload();
        World world = new World(202607L, "ocean-parity-test");
        int kelp = 0;
        Set<Integer> heights = new HashSet<Integer>();
        // This seed's ocean starts near chunk -80,-80. Scanning from 0,0 only found swamps,
        // which is why the legacy terrain-height kelp pass hid this test's real failure.
        for (int chunkX = -80; chunkX < -72; chunkX++) {
            for (int chunkZ = -80; chunkZ < -72; chunkZ++) {
                WorldChunk chunk = world.getChunk(chunkX, chunkZ);
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        for (int y = 1; y < 63; y++) {
                            if (Blocks.same(chunk.getBlock(x, y, z), Blocks.state("kelp"))) {
                                kelp++;
                                heights.add(y);
                            }
                        }
                    }
                }
            }
        }
        assertTrue(kelp > 0, "ocean floors should generate kelp");
        assertTrue(heights.size() > 1, "kelp columns must have varied heights, not one fixed y");
    }

    @Test
    void kelpDoesNotSpawnInSwampWater() throws Exception {
        VanillaFeatureRegistry.reload();
        World world = new World(202607L, "swamp-kelp-parity-test");
        int kelp = 0;
        // Chunks 0..5 at this seed are swamp, which has no kelp placed feature. The removed
        // terrain-height pass used to drop a row of kelp there regardless of biome.
        for (int chunkX = 0; chunkX < 6; chunkX++) {
            for (int chunkZ = 0; chunkZ < 6; chunkZ++) {
                WorldChunk chunk = world.getChunk(chunkX, chunkZ);
                for (WrappedBlockState state : chunk.blocks()) {
                    if (Blocks.same(state, Blocks.state("kelp"))) kelp++;
                }
            }
        }
        assertFalse(kelp > 0, "kelp must be limited to its configured ocean biomes");
    }
}
