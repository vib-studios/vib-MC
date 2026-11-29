package net.vibmc.world.noise;

/**
 * Preparatory 26.3-style carver context scaffold.
 *
 * <p>Captures minimal chunk/carving coordinates for future carver pipeline migration.
 * Not wired into live generation yet.</p>
 */
public final class CarverContext {
    private final long seed;
    private final int chunkX;
    private final int chunkZ;
    private final int minY;
    private final int maxY;

    public CarverContext(long seed, int chunkX, int chunkZ, int minY, int maxY) {
        if (maxY < minY) throw new IllegalArgumentException("maxY must be >= minY");
        this.seed = seed;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.minY = minY;
        this.maxY = maxY;
    }

    public long seed() { return seed; }
    public int chunkX() { return chunkX; }
    public int chunkZ() { return chunkZ; }
    public int minY() { return minY; }
    public int maxY() { return maxY; }
}
