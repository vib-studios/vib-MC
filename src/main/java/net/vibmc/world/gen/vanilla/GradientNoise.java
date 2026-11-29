package net.vibmc.world.gen.vanilla;

public abstract class GradientNoise {
    protected static final class Gradient {
        final int x, y, z;
        Gradient(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
        float dot(float x, float y, float z) { return this.x * x + this.y * y + this.z * z; }
        float dotXz(float x, float z) { return this.x * x + this.z * z; }
        float y() { return y; }
    }

    protected static final Gradient[] GRADIENT = new Gradient[] {
            new Gradient(1, 1, 0), new Gradient(-1, 1, 0), new Gradient(1, -1, 0), new Gradient(-1, -1, 0),
            new Gradient(1, 0, 1), new Gradient(-1, 0, 1), new Gradient(1, 0, -1), new Gradient(-1, 0, -1),
            new Gradient(0, 1, 1), new Gradient(0, -1, 1), new Gradient(0, 1, -1), new Gradient(0, -1, -1),
            new Gradient(1, 1, 0), new Gradient(0, -1, 1), new Gradient(-1, 1, 0), new Gradient(0, -1, -1)
    };

    private static final double HALF_ROUND_OFF = Math.nextDown(1.6777216E7);
    protected final byte[] perms = new byte[256];
    protected final double offsetX;
    protected final double offsetY;
    protected final double offsetZ;

    protected GradientNoise(LegacyRandomSource random) {
        this(random, 256.0);
    }

    protected GradientNoise(XoroshiroRandomSource random) {
        this(random, 256.0);
    }

    protected GradientNoise(LegacyRandomSource random, double noiseOffsetScale) {
        this.offsetX = random.nextDouble() * noiseOffsetScale;
        this.offsetY = random.nextDouble() * noiseOffsetScale;
        this.offsetZ = random.nextDouble() * noiseOffsetScale;
        for (int i = 0; i < 256; i++) perms[i] = (byte) i;
        for (int i = 0; i < 256; i++) {
            int offset = random.nextInt(256 - i);
            byte tmp = perms[i];
            perms[i] = perms[offset + i];
            perms[offset + i] = tmp;
        }
    }

    protected GradientNoise(XoroshiroRandomSource random, double noiseOffsetScale) {
        this.offsetX = random.nextDouble() * noiseOffsetScale;
        this.offsetY = random.nextDouble() * noiseOffsetScale;
        this.offsetZ = random.nextDouble() * noiseOffsetScale;
        for (int i = 0; i < 256; i++) perms[i] = (byte) i;
        for (int i = 0; i < 256; i++) {
            int offset = random.nextInt(256 - i);
            byte tmp = perms[i];
            perms[i] = perms[offset + i];
            perms[offset + i] = tmp;
        }
    }

    protected int permute(int x) { return perms[x & 0xFF] & 0xFF; }
    protected Gradient permuteToGrad(int x) { return GRADIENT[permute(x) & 15]; }
    protected static float gradDot(int hash, float x, float y, float z) { return GRADIENT[hash & 15].dot(x, y, z); }
    protected static double wrap(double x) {
        return x >= -HALF_ROUND_OFF && x < HALF_ROUND_OFF ? x : x - Math.floor(x / 3.3554432E7 + 0.5) * 3.3554432E7;
    }
}
