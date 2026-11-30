package net.vibmc.world;

/** Semantic server dimension; PacketEvents owns protocol dimension mappings. */
public enum WorldEnvironment {
    OVERWORLD(-64, 384, 63),
    NETHER(0, 256, 32),
    END(0, 256, 0);

    private final int minY;
    private final int height;
    private final int seaLevel;

    WorldEnvironment(int minY, int height, int seaLevel) {
        this.minY = minY;
        this.height = height;
        this.seaLevel = seaLevel;
    }

    public int minY() { return minY; }
    public int height() { return height; }
    public int maxY() { return minY + height - 1; }
    public int seaLevel() { return seaLevel; }
    public int sectionCount() { return height / 16; }
}
