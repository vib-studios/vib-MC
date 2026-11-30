package net.vibmc.world.noise;

/**
 * Read-only fixture sampler for the staged climate/biome-router migration.
 *
 * <p>This is deliberately isolated from live chunk generation. It gives future fixture
 * tests a deterministic, seed-dependent temperature/vegetation pair expressed through the
 * existing {@link DensityFunction} scaffold, so router work can be tested before any
 * terrain or biome call site is switched.</p>
 */
public final class ClimateFixtureSampler {
    private static final int CELL_SIZE = 64;
    private static final long TEMPERATURE_SALT = 0x4A17C6B9A2D5F31DL;
    private static final long VEGETATION_SALT = 0x7B2E91F3D4C8A057L;

    private final long seed;
    private final DensityFunction temperature;
    private final DensityFunction vegetation;

    public ClimateFixtureSampler(long seed) {
        this.seed = seed;
        this.temperature = field(seed ^ TEMPERATURE_SALT);
        this.vegetation = field(seed ^ VEGETATION_SALT);
    }

    public long seed() {
        return seed;
    }

    /** Temperature in [-1, 1]; {@code blockY} is ignored because this is a 2D fixture. */
    public double temperature(int blockX, int blockZ) {
        return temperature.compute(blockX, 0, blockZ);
    }

    /** Vegetation in [-1, 1]; {@code blockY} is ignored because this is a 2D fixture. */
    public double vegetation(int blockX, int blockZ) {
        return vegetation.compute(blockX, 0, blockZ);
    }

    public DensityFunction temperatureField() {
        return temperature;
    }

    public DensityFunction vegetationField() {
        return vegetation;
    }

    private static DensityFunction field(final long salt) {
        return (blockX, blockY, blockZ) -> {
            int cellX = Math.floorDiv(blockX, CELL_SIZE);
            int cellZ = Math.floorDiv(blockZ, CELL_SIZE);
            double tx = smoothstep((blockX - (double) cellX * CELL_SIZE) / CELL_SIZE);
            double tz = smoothstep((blockZ - (double) cellZ * CELL_SIZE) / CELL_SIZE);

            double near = lerp(lattice(salt, cellX, cellZ), lattice(salt, cellX + 1, cellZ), tx);
            double far = lerp(lattice(salt, cellX, cellZ + 1), lattice(salt, cellX + 1, cellZ + 1), tx);
            double value = lerp(near, far, tz);
            return Math.max(-1.0, Math.min(1.0, value));
        };
    }

    private static double lattice(long salt, int cellX, int cellZ) {
        long hash = salt ^ ((long) cellX * 0x9E3779B97F4A7C15L) ^ ((long) cellZ * 0xC2B2AE3D27D4EB4FL);
        hash ^= hash >>> 30;
        hash *= 0xBF58476D1CE4E5B9L;
        hash ^= hash >>> 27;
        hash *= 0x94D049BB133111EBL;
        hash ^= hash >>> 31;
        return ((hash >>> 11) / (double) (1L << 53)) * 2.0 - 1.0;
    }

    private static double smoothstep(double t) {
        return t * t * (3.0 - 2.0 * t);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }
}
