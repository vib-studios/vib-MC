package net.vibmc.world.gen;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;

/**
 * Clustered ore placement.
 *
 * Ore used to be an independent hash roll per block, which scattered single blocks and never
 * produced a vein worth mining. Each ore now owns a cell grid; a cell either seeds one vein or
 * none, and the seed is kept a vein-radius away from its cell walls so a block only ever has
 * to test its own cell. That keeps generation a pure function of the seed and O(ore types)
 * per block, with no neighbour-chunk lookups.
 */
public final class OreGenerator {
    /** Maximum edge wobble added to a vein radius; margins must include it to avoid clipped veins. */
    private static final double JITTER = 0.6;

    /** One ore's distribution: grid size, how often a cell seeds a vein, height band, size. */
    private static final class Vein {
        final WrappedBlockState stone;
        final WrappedBlockState deepslate;
        final int cell, minY, maxY, salt;
        final double chance, radius;
        Vein(WrappedBlockState stone, WrappedBlockState deepslate, int cell, double chance,
             int minY, int maxY, double radius, int salt) {
            this.stone = stone; this.deepslate = deepslate; this.cell = cell; this.chance = chance;
            this.minY = minY; this.maxY = maxY; this.radius = radius; this.salt = salt;
        }
    }

    // Approximate 26.3-era distributions within vib-MC's current 0-255 world.
    // Deep variants appear when the host rock is deepslate.
    private static final Vein[] VEINS = {
            new Vein(Blocks.state("coal_ore"), Blocks.state("deepslate_coal_ore"), 12, 0.55, 5, 128, 2.1, 0x1F3A),
            // Separate upper band with its own salt, so high-elevation coal is not just a tail of the first band.
            new Vein(Blocks.state("coal_ore"), Blocks.state("deepslate_coal_ore"), 11, 0.30, 96, 192, 1.9, 0x1F3B),
            new Vein(Blocks.state("copper_ore"), Blocks.state("deepslate_copper_ore"), 13, 0.50, 5, 112, 2.0, 0x17B4),
            // Rarer, wider shallow veins give the larger iron/copper bodies expected at low depth.
            new Vein(Blocks.state("copper_ore"), Blocks.state("deepslate_copper_ore"), 20, 0.12, 5, 48, 3.0, 0x17B5),
            new Vein(Blocks.state("iron_ore"), Blocks.state("deepslate_iron_ore"), 14, 0.45, 5, 64, 1.8, 0x2B71),
            new Vein(Blocks.state("iron_ore"), Blocks.state("deepslate_iron_ore"), 19, 0.12, 5, 48, 3.0, 0x2B72),
            new Vein(Blocks.state("gold_ore"), Blocks.state("deepslate_gold_ore"), 20, 0.28, 5, 32, 1.6, 0x3C05),
            new Vein(Blocks.state("redstone_ore"), Blocks.state("deepslate_redstone_ore"), 18, 0.32, 5, 16, 1.8, 0x4D92),
            new Vein(Blocks.state("diamond_ore"), Blocks.state("deepslate_diamond_ore"), 24, 0.18, 5, 16, 1.5, 0x5EA7),
            new Vein(Blocks.state("lapis_ore"), Blocks.state("deepslate_lapis_ore"), 22, 0.22, 5, 32, 1.5, 0x6F13),
            new Vein(Blocks.state("emerald_ore"), Blocks.state("deepslate_emerald_ore"), 30, 0.06, 5, 32, 1.0, 0x70C8),
    };

    private OreGenerator() {}

    /** The ore belonging at this position, or null for ordinary stone. */
    public static WrappedBlockState oreAt(TerrainGenerator terrain, int x, int y, int z) {
        return oreAt(terrain, x, y, z, false, null);
    }

    /**
     * The ore belonging at this position, selecting the deepslate variant when the host rock
     * is deepslate. Returns null for ordinary stone/deepslate.
     */
    public static WrappedBlockState oreAt(TerrainGenerator terrain, int x, int y, int z, boolean deepslateHost) {
        return oreAt(terrain, x, y, z, deepslateHost, null);
    }

    /**
     * The ore belonging at this position, selecting the deepslate variant when the host rock
     * is deepslate. When a biome is provided, emerald ore is restricted to mountain biomes for
     * parity; other ores ignore the biome. Returns null for ordinary stone/deepslate.
     */
    public static WrappedBlockState oreAt(TerrainGenerator terrain, int x, int y, int z,
                                          boolean deepslateHost, com.github.retrooper.packetevents.protocol.world.biome.Biome biome) {
        boolean emeraldBiome = biome != null && isEmeraldBiome(biome);
        for (Vein vein : VEINS) {
            if (y < vein.minY || y > vein.maxY) continue;
            if (biome != null && Blocks.same(vein.stone, Blocks.state("emerald_ore")) && !emeraldBiome) continue;
            int cellX = Math.floorDiv(x, vein.cell);
            int cellY = Math.floorDiv(y, vein.cell);
            int cellZ = Math.floorDiv(z, vein.cell);
            int seed = terrain.hash(cellX * 31 + vein.salt, cellZ * 17 + cellY * 7919);
            if ((seed & 0xffff) / 65535.0 > vein.chance) continue;
            // Keep the seed far enough inside the cell that not even a jittered edge crosses a wall.
            int margin = (int) Math.ceil(vein.radius + JITTER);
            int span = Math.max(1, vein.cell - margin * 2);
            double centerX = cellX * vein.cell + margin + Math.floorMod(seed >>> 4, span);
            double centerY = cellY * vein.cell + margin + Math.floorMod(seed >>> 11, span);
            double centerZ = cellZ * vein.cell + margin + Math.floorMod(seed >>> 19, span);
            double dx = x - centerX, dy = y - centerY, dz = z - centerZ;
            double distance = dx * dx + dy * dy + dz * dz;
            // A little per-block jitter on the edge so veins are lumpy rather than spherical.
            double jitter = (terrain.hash(x ^ (y * 31), z ^ (y * 17)) & 0xff) / 255.0 * JITTER;
            if (distance <= (vein.radius + jitter) * (vein.radius + jitter)) {
                return deepslateHost ? vein.deepslate : vein.stone;
            }
        }
        return null;
    }

    private static boolean isEmeraldBiome(com.github.retrooper.packetevents.protocol.world.biome.Biome biome) {
        // Compare registry constants rather than allocating biome resource-location strings for
        // every ore candidate in every generated chunk.
        return com.github.retrooper.packetevents.protocol.world.biome.Biomes.WINDSWEPT_HILLS.equals(biome)
                || com.github.retrooper.packetevents.protocol.world.biome.Biomes.WINDSWEPT_GRAVELLY_HILLS.equals(biome)
                || com.github.retrooper.packetevents.protocol.world.biome.Biomes.WINDSWEPT_FOREST.equals(biome)
                || com.github.retrooper.packetevents.protocol.world.biome.Biomes.MEADOW.equals(biome)
                || com.github.retrooper.packetevents.protocol.world.biome.Biomes.GROVE.equals(biome)
                || com.github.retrooper.packetevents.protocol.world.biome.Biomes.SNOWY_SLOPES.equals(biome)
                || com.github.retrooper.packetevents.protocol.world.biome.Biomes.JAGGED_PEAKS.equals(biome)
                || com.github.retrooper.packetevents.protocol.world.biome.Biomes.FROZEN_PEAKS.equals(biome)
                || com.github.retrooper.packetevents.protocol.world.biome.Biomes.STONY_PEAKS.equals(biome);
    }
}
