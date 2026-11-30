package net.vibmc.world.gen.vanilla;

public class PerlinNoise extends GradientNoise {
    public PerlinNoise(LegacyRandomSource random) {
        super(random);
    }

    public PerlinNoise(XoroshiroRandomSource random) {
        super(random);
    }

    public float get(double _x, double _y, double _z) {
        double x = wrap(_x) + this.offsetX;
        double y = wrap(_y) + this.offsetY;
        double z = wrap(_z) + this.offsetZ;
        int floorX = Mth.floor(x);
        int floorY = Mth.floor(y);
        int floorZ = Mth.floor(z);
        float relativeX = (float) (x - floorX);
        float relativeY = (float) (y - floorY);
        float relativeZ = (float) (z - floorZ);
        return sampleAndLerp(floorX, floorY, floorZ, relativeX, relativeY, relativeZ, relativeY);
    }

    protected float sampleAndLerp(int x, int y, int z, float relativeX, float relativeY, float relativeZ, float originalRelativeY) {
        int x0 = permute(x);
        int x1 = permute(x + 1);
        int xy00 = permute(x0 + y);
        int xy01 = permute(x0 + y + 1);
        int xy10 = permute(x1 + y);
        int xy11 = permute(x1 + y + 1);
        float d000 = gradDot(permute(xy00 + z), relativeX, relativeY, relativeZ);
        float d100 = gradDot(permute(xy10 + z), relativeX - 1.0F, relativeY, relativeZ);
        float d010 = gradDot(permute(xy01 + z), relativeX, relativeY - 1.0F, relativeZ);
        float d110 = gradDot(permute(xy11 + z), relativeX - 1.0F, relativeY - 1.0F, relativeZ);
        float d001 = gradDot(permute(xy00 + z + 1), relativeX, relativeY, relativeZ - 1.0F);
        float d101 = gradDot(permute(xy10 + z + 1), relativeX - 1.0F, relativeY, relativeZ - 1.0F);
        float d011 = gradDot(permute(xy01 + z + 1), relativeX, relativeY - 1.0F, relativeZ - 1.0F);
        float d111 = gradDot(permute(xy11 + z + 1), relativeX - 1.0F, relativeY - 1.0F, relativeZ - 1.0F);
        float xAlpha = Mth.smoothstep(relativeX);
        float yAlpha = Mth.smoothstep(originalRelativeY);
        float zAlpha = Mth.smoothstep(relativeZ);
        return Mth.lerp3(xAlpha, yAlpha, zAlpha, d000, d100, d010, d110, d001, d101, d011, d111);
    }
}
