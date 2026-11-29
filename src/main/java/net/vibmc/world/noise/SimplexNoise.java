package net.vibmc.world.noise;

import net.vibmc.world.gen.vanilla.XoroshiroRandomSource;

/**
 * Vanilla 26.3-compatible SimplexNoise used for End island density.
 */
public final class SimplexNoise {
    private static final double SQRT_3 = Math.sqrt(3.0);
    private static final double F2 = 0.5 * (SQRT_3 - 1.0);
    private static final double G2 = (3.0 - SQRT_3) / 6.0;
    private static final int[][] GRADIENT = {
            {1, 1, 0}, {-1, 1, 0}, {1, -1, 0}, {-1, -1, 0},
            {1, 0, 1}, {-1, 0, 1}, {1, 0, -1}, {-1, 0, -1},
            {0, 1, 1}, {0, -1, 1}, {0, 1, -1}, {0, -1, -1},
            {1, 1, 0}, {0, -1, 1}, {-1, 1, 0}, {0, -1, -1}
    };

    private final byte[] p = new byte[256];
    public final double xo;
    public final double yo;
    public final double zo;

    public SimplexNoise(XoroshiroRandomSource random) {
        this(random, false);
    }

    public SimplexNoise(XoroshiroRandomSource random, boolean noOffsets) {
        if (noOffsets) {
            this.xo = 0.0;
            this.yo = 0.0;
            this.zo = 0.0;
        } else {
            this.xo = random.nextDouble() * 256.0;
            this.yo = random.nextDouble() * 256.0;
            this.zo = random.nextDouble() * 256.0;
        }
        for (int i = 0; i < 256; i++) this.p[i] = (byte) i;
        for (int i = 0; i < 256; i++) {
            int j = random.nextInt(256 - i);
            byte tmp = this.p[i];
            this.p[i] = this.p[i + j];
            this.p[i + j] = tmp;
        }
    }

    private int p(int i) {
        return this.p[i & 255] & 255;
    }

    protected int permute(int i) {
        return p(i);
    }

    public double getValue(double x, double y) {
        double d = (x + y) * F2;
        int i = floor(x + d);
        int j = floor(y + d);
        double e = (i + j) * G2;
        double f = i - e;
        double g = j - e;
        double x0 = x - f;
        double y0 = y - g;
        int i1;
        int j1;
        if (x0 > y0) { i1 = 1; j1 = 0; } else { i1 = 0; j1 = 1; }
        double x1 = x0 - i1 + G2;
        double y1 = y0 - j1 + G2;
        double x2 = x0 - 1.0 + 2.0 * G2;
        double y2 = y0 - 1.0 + 2.0 * G2;
        int ii = i & 255;
        int jj = j & 255;
        int gi0 = p(ii + p(jj)) % 12;
        int gi1 = p(ii + i1 + p(jj + j1)) % 12;
        int gi2 = p(ii + 1 + p(jj + 1)) % 12;
        double t0 = cornerNoise(gi0, x0, y0, 0.5);
        double t1 = cornerNoise(gi1, x1, y1, 0.5);
        double t2 = cornerNoise(gi2, x2, y2, 0.5);
        return 70.0 * (t0 + t1 + t2);
    }

    private static double cornerNoise(int grad, double x, double y, double max) {
        double t = max - x * x - y * y;
        if (t < 0.0) return 0.0;
        t *= t;
        int[] g = GRADIENT[grad];
        return t * t * (g[0] * x + g[1] * y);
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }
}
