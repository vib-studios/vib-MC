package net.vibmc.world.gen.vanilla;

/**
 * 26.3 worldgen random source. All feature, carver and structure positions must
 * come from these seed formulas; deriving positions from chunk coordinates alone
 * makes every chunk repeat the same pattern.
 */
public final class WorldgenRandom extends LegacyRandomSource {
    public WorldgenRandom(long seed) {
        super(seed);
    }

    /** Seeds a decoration stream for one chunk and returns the raw feature seed. */
    public long setDecorationSeed(long seed, int chunkX, int chunkZ) {
        setSeed(seed);
        long a = nextLong() | 1L;
        long b = nextLong() | 1L;
        // Vanilla adds the two salted chunk terms first, then XORs the world seed.
        // XORing the terms directly changes every decoration stream and moves all
        // features, including trees, to the wrong coordinates.
        long decoration = seed ^ ((long) chunkX * a + (long) chunkZ * b);
        setSeed(decoration);
        return decoration;
    }

    /** Seeds one feature inside a decoration step. */
    public void setFeatureSeed(long decorationSeed, int index, int step) {
        setSeed(decorationSeed + index + 10000L * step);
    }

    /** Seeds a large feature such as a carver or structure. */
    public void setLargeFeatureSeed(long seed, int x, int z) {
        setSeed(seed);
        long a = nextLong();
        long b = nextLong();
        setSeed((long) x * a ^ (long) z * b ^ seed);
    }

    /** Seeds a salted large feature, used by structure-set placement. */
    public void setLargeFeatureWithSalt(long seed, int x, int z, int salt) {
        setSeed(seed + (long) x * 341873128712L + (long) z * 132897987541L + salt);
    }
}
