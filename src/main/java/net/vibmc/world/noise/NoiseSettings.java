package net.vibmc.world.noise;

/**
 * Preparatory 26.3-style noise settings scaffold.
 *
 * <p>Not yet used by live generation. Values here document the intended migration target
 * and provide a stable place for future generator wiring/tests.</p>
 */
public final class NoiseSettings {
    public static final NoiseSettings LEGACY_OVERWORLD = new NoiseSettings(-64, 384, 63, 4, 8);

    private final int minY;
    private final int height;
    private final int seaLevel;
    private final int cellWidth;
    private final int cellHeight;

    public NoiseSettings(int minY, int height, int seaLevel, int cellWidth, int cellHeight) {
        if (height <= 0) throw new IllegalArgumentException("height must be > 0");
        if (cellWidth <= 0) throw new IllegalArgumentException("cellWidth must be > 0");
        if (cellHeight <= 0) throw new IllegalArgumentException("cellHeight must be > 0");
        this.minY = minY;
        this.height = height;
        this.seaLevel = seaLevel;
        this.cellWidth = cellWidth;
        this.cellHeight = cellHeight;
    }

    public int minY() { return minY; }
    public int height() { return height; }
    public int seaLevel() { return seaLevel; }
    public int cellWidth() { return cellWidth; }
    public int cellHeight() { return cellHeight; }
}
