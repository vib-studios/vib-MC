package net.vibmc.world.gen;

import net.vibmc.world.gen.vanilla.BlendedNoise;
import net.vibmc.world.gen.vanilla.LegacyRandomSource;
import net.vibmc.world.gen.vanilla.Mth;
import net.vibmc.world.gen.vanilla.XoroshiroRandomSource;
import net.vibmc.world.noise.SimplexNoise;

/**
 * Vanilla 26.3 End terrain for central/outer island density. Chunk generation currently
 * uses this for block placement; End spawn platform is applied separately per vanilla.
 */
public final class EndTerrainGenerator {
    private static final int ISLAND_NOISE_CONSUME = 17292;
    private final SimplexNoise islandNoise;
    private final BlendedNoise endBase3dNoise;

    public EndTerrainGenerator(long seed) {
        XoroshiroRandomSource rng = new XoroshiroRandomSource(seed);
        rng.consumeCount(ISLAND_NOISE_CONSUME);
        this.islandNoise = new SimplexNoise(rng);
        // end.json: legacy_random_source=true, base_3d_noise old_blended_noise
        // smear_scale_multiplier=4, xz_factor=80, xz_scale=0.25, y_factor=160, y_scale=0.25
        this.endBase3dNoise = new BlendedNoise(new LegacyRandomSource(seed), 0.25, 0.25, 80.0, 160.0, 4.0);
    }

    public boolean isSolid(int blockX, int blockY, int blockZ) {
        return finalDensity(blockX, blockY, blockZ) > 0.0D;
    }

    double finalDensity(int blockX, int blockY, int blockZ) {
        int cellX = Math.floorDiv(blockX, 8);
        int cellY = Math.floorDiv(blockY, 4);
        int cellZ = Math.floorDiv(blockZ, 8);
        float fx = (blockX - cellX * 8) / 8.0F;
        float fy = (blockY - cellY * 4) / 4.0F;
        float fz = (blockZ - cellZ * 8) / 8.0F;
        double d000 = cellDensity(cellX * 8, cellY * 4, cellZ * 8);
        double d100 = cellDensity((cellX + 1) * 8, cellY * 4, cellZ * 8);
        double d010 = cellDensity(cellX * 8, (cellY + 1) * 4, cellZ * 8);
        double d110 = cellDensity((cellX + 1) * 8, (cellY + 1) * 4, cellZ * 8);
        double d001 = cellDensity(cellX * 8, cellY * 4, (cellZ + 1) * 8);
        double d101 = cellDensity((cellX + 1) * 8, cellY * 4, (cellZ + 1) * 8);
        double d011 = cellDensity(cellX * 8, (cellY + 1) * 4, (cellZ + 1) * 8);
        double d111 = cellDensity((cellX + 1) * 8, (cellY + 1) * 4, (cellZ + 1) * 8);
        float interp = Mth.lerp3(fx, fy, fz,
                (float) d000, (float) d100, (float) d010, (float) d110,
                (float) d001, (float) d101, (float) d011, (float) d111);
        return squeeze(interp) * 0.64D;
    }

    private double cellDensity(int x, int y, int z) {
        double sloped = endIslands(x, y, z) + endBase3dNoise.compute(x, y, z);
        double a = clampedMap(y, 4.0D, 32.0D, 0.0D, 1.0D);
        double lower = Mth.lerp(a, -0.234375D, sloped);
        double b = clampedMap(y, 56.0D, 312.0D, 1.0D, 0.0D);
        return Mth.lerp(b, -23.4375D, lower);
    }

    private double endIslands(int x, int y, int z) {
        // end/islands.json: max(slice_y(0, central), end_outer_islands)
        float central = centralIsland(x, z);
        float outer = (EndIslandDensity.getHeightValue(this.islandNoise, x, z) - 8.0F) / 128.0F;
        return Math.max(central, outer);
    }

    private static float centralIsland(int x, int z) {
        float dist = (float) Math.sqrt((double) x * (double) x + (double) z * (double) z);
        float v = Mth.clamp(100.0F - dist, -100.0F, 80.0F);
        return (v - 8.0F) * 0.0078125F;
    }

    private static double squeeze(double v) {
        double c = Mth.clamp(v, -1.0D, 1.0D);
        return c / 2.0D - (c * c * c) / 24.0D;
    }

    private static double clampedMap(double value, double fromMin, double fromMax, double toMin, double toMax) {
        double t = (value - fromMin) / (fromMax - fromMin);
        if (t < 0.0D) t = 0.0D;
        else if (t > 1.0D) t = 1.0D;
        return Mth.lerp(t, toMin, toMax);
    }

}
