package net.vibmc.world.gen;

import net.vibmc.world.noise.SimplexNoise;

/**
 * Vanilla 26.3 End island density helper.
 * Central island uses distance-to-origin density; outer islands use EndIslandDensityFunction.
 */
public final class EndIslandDensity {
    private EndIslandDensity() {}

    public static float getHeightValue(SimplexNoise islandNoise, int x, int z) {
        int i = x / 2;
        int j = z / 2;
        int k = x % 2;
        int l = z % 2;
        float f = -100.0F;
        for (int m = -12; m <= 12; m++) {
            for (int n = -12; n <= 12; n++) {
                long o = (long) i + m;
                long p = (long) j + n;
                if (o * o + p * p > 4096L && islandNoise.getValue((double) o, (double) p) < -0.9F) {
                    float q = (Math.abs((float) o) * 3439.0F + Math.abs((float) p) * 147.0F) % 13.0F + 9.0F;
                    float r = (float) (k - m * 2);
                    float s = (float) (l - n * 2);
                    float t = 100.0F - (float) Math.sqrt(r * r + s * s) * q;
                    t = clamp(t, -100.0F, 80.0F);
                    f = Math.max(f, t);
                }
            }
        }
        return f;
    }

    public static float centralIslandDensity(int blockX, int blockY, int blockZ) {
        // minecraft:end/islands.json left branch, sliced at y=0
        // clamp(100 - euclideanDistance(x,0,z), -100, 80) - 8) * 0.0078125
        float dist = (float) Math.sqrt((double) blockX * blockX + (double) blockZ * blockZ);
        float v = clamp(100.0F - dist, -100.0F, 80.0F);
        return (v - 8.0F) * 0.0078125F;
    }

    private static float clamp(float v, float min, float max) {
        return v < min ? min : Math.min(v, max);
    }
}
