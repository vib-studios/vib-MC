package net.vibmc.world.gen.vanilla;

public class SmearedPerlinNoise extends PerlinNoise {
    private static final float SHIFT_UP_EPSILON = 1.0E-7F;
    private final double fudgeYScale;

    public SmearedPerlinNoise(LegacyRandomSource random, double fudgeYScale) {
        super(random);
        this.fudgeYScale = fudgeYScale;
    }

    public SmearedPerlinNoise(XoroshiroRandomSource random, double fudgeYScale) {
        super(random);
        this.fudgeYScale = fudgeYScale;
    }

    @Override
    public float get(double _x, double _y, double _z) {
        double x = wrap(_x) + this.offsetX;
        double y = wrap(_y) + this.offsetY;
        double z = wrap(_z) + this.offsetZ;
        int floorX = Mth.floor(x);
        int floorY = Mth.floor(y);
        int floorZ = Mth.floor(z);
        float relativeX = (float) (x - floorX);
        double relativeY = y - floorY;
        float relativeZ = (float) (z - floorZ);
        float fudgedRelativeY = (float) (relativeY - computeFudgeY(_y, relativeY));
        return sampleAndLerp(floorX, floorY, floorZ, relativeX, fudgedRelativeY, relativeZ, (float) relativeY);
    }

    private double computeFudgeY(double originalY, double relativeY) {
        double fudgeLimit = originalY >= 0.0 && originalY < relativeY ? originalY : relativeY;
        return Mth.floor(fudgeLimit / this.fudgeYScale + SHIFT_UP_EPSILON) * this.fudgeYScale;
    }
}
