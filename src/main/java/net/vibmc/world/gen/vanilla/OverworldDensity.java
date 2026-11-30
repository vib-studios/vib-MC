package net.vibmc.world.gen.vanilla;

/**
 * 26.3 Overworld density functions needed for preliminary surface level.
 * Fresh-world blending is identity; beardifier is zero.
 */
public final class OverworldDensity {
    private final NormalNoise temperature;
    private final NormalNoise vegetation;
    private final NormalNoise continentsNoise;
    private final NormalNoise erosionNoise;
    private final NormalNoise ridgeNoise;
    private final NormalNoise offsetNoise;

    public OverworldDensity(long seed) {
        XoroshiroRandomSource world = new XoroshiroRandomSource(seed);
        XoroshiroPositionalRandomFactory splitter = world.forkPositional();
        this.temperature = NormalNoise.create(splitter, "minecraft:temperature", -10, 1.2453007926713473,
                6, true, new double[]{1.5, 0.0, 1.0, 0.0, 0.0, 0.0});
        this.vegetation = NormalNoise.create(splitter, "minecraft:vegetation", -8, 0.9494731054427978,
                6, true, new double[]{1.0, 1.0, 0.0, 0.0, 0.0, 0.0});
        this.continentsNoise = NormalNoise.create(splitter, "minecraft:continentalness", -9, 0.8880832896205223,
                9, true, new double[]{1.0, 1.0, 2.0, 2.0, 2.0, 1.0, 1.0, 1.0, 1.0});
        this.erosionNoise = NormalNoise.create(splitter, "minecraft:erosion", -9, 1.063180125160734,
                5, true, new double[]{1.0, 1.0, 0.0, 1.0, 1.0});
        this.ridgeNoise = NormalNoise.create(splitter, "minecraft:ridge", -7, 0.9147152149950137,
                6, true, new double[]{1.0, 2.0, 1.0, 0.0, 0.0, 0.0});
        this.offsetNoise = NormalNoise.create(splitter, "minecraft:offset", -3, 0.9381732587751005,
                4, true, new double[]{1.0, 1.0, 1.0, 0.0});
    }

    public double temperature(int x, int z) {
        return temperature.getValue(x * 0.25 + shiftX(x, z), 0.0, z * 0.25 + shiftZ(x, z));
    }

    public double vegetation(int x, int z) {
        return vegetation.getValue(x * 0.25 + shiftX(x, z), 0.0, z * 0.25 + shiftZ(x, z));
    }

    public double continents(int x, int z) {
        return continentsNoise.getValue(x * 0.25 + shiftX(x, z), 0.0, z * 0.25 + shiftZ(x, z));
    }

    public double erosion(int x, int z) {
        return erosionNoise.getValue(x * 0.25 + shiftX(x, z), 0.0, z * 0.25 + shiftZ(x, z));
    }

    public double ridges(int x, int z) {
        return ridgeNoise.getValue(x * 0.25 + shiftX(x, z), 0.0, z * 0.25 + shiftZ(x, z));
    }

    public double ridgesFolded(int x, int z) {
        double r = Math.abs(ridges(x, z));
        return -3.0 * (Math.abs(r - 0.6666667) - 0.33333334);
    }

    private double shiftX(int x, int z) {
        return offsetNoise.getValue(x * 0.25, 0.0, z * 0.25) * 4.0;
    }

    private double shiftZ(int x, int z) {
        return offsetNoise.getValue(z * 0.25, 0.0, x * 0.25) * 4.0;
    }

    // Fresh chunks have no old-generation blending: vanilla blend_alpha is 1,
    // so factor and offset use the datapack spline branches.
    public double offset(int x, int z) {
        return -0.50375 + OFFSET_CURVE.at(continents(x, z));
    }

    public double factor(int x, int z) {
        return FACTOR_CURVE.at(continents(x, z));
    }

    public double depth(int x, int y, int z) {
        double gradient = Mth.map(Mth.clamp((double) y, -64.0, 320.0), -64.0, 320.0, 1.5, -1.5);
        return gradient + offset(x, z);
    }

    /** Vanilla preliminary_surface_level search. */
    public int preliminarySurfaceLevel(int x, int z) {
        double f = factor(x, z);
        double o = offset(x, z);
        double upper = Mth.clamp(128.0 - 128.0 * (0.2734375 / f - o), -40.0, 320.0);
        int start = (int) Math.floor(upper / 8.0) * 8;
        for (int y = start; y >= -64; y -= 8) {
            if (preliminaryDensity(x, y, z, f, o) > 0.0) return y;
        }
        return -64;
    }

    private double preliminaryDensity(int x, int y, int z, double f, double o) {
        double bottom = y <= -64 ? 0.0 : y >= -40 ? 1.0 : Mth.map(y, -64, -40, 0.0, 1.0);
        double top = y <= 240 ? 1.0 : y >= 256 ? 0.0 : Mth.map(y, 240, 256, 1.0, 0.0);
        double d = depth(x, y, z) * f;
        double clamped = Mth.clamp(4.0 * quarterNegative(d) - 0.703125, -64.0, 64.0);
        double inner = Mth.lerp(top, -0.078125, clamped);
        return Mth.lerp(bottom, 0.1171875, inner) - 0.390625;
    }

    private static double quarterNegative(double v) {
        return v > 0.0 ? v : v * 0.25;
    }

    // ------------------------------------------------------------------
    // Spline infrastructure
    // ------------------------------------------------------------------
    private interface Curve {
        double at(double x);
    }

    private static Curve c(double value) {
        return x -> value;
    }

    private static final class Point {
        final double location;
        final Curve value;
        final double derivative;
        Point(double location, Curve value, double derivative) {
            this.location = location;
            this.value = value;
            this.derivative = derivative;
        }
    }

    private static Point p(double location, double value) {
        return new Point(location, c(value), 0.0);
    }

    private static Point p(double location, Curve value) {
        return new Point(location, value, 0.0);
    }

    private static Point pd(double location, double value, double derivative) {
        return new Point(location, c(value), derivative);
    }

    private static Point pd(double location, Curve value, double derivative) {
        return new Point(location, value, derivative);
    }

    private static final class Spline implements Curve {
        private final Point[] points;
        Spline(Point... points) { this.points = points; }

        @Override
        public double at(double x) {
            Point first = points[0];
            Point last = points[points.length - 1];
            if (x <= first.location) return first.value.at(x) + first.derivative * (x - first.location);
            if (x >= last.location) return last.value.at(x) + last.derivative * (x - last.location);
            int i = 0;
            while (i + 1 < points.length && points[i + 1].location <= x) i++;
            Point a = points[i];
            Point b = points[i + 1];
            double width = b.location - a.location;
            double t = (x - a.location) / width;
            double t2 = t * t;
            double t3 = t2 * t;
            double h00 = 2.0 * t3 - 3.0 * t2 + 1.0;
            double h10 = t3 - 2.0 * t2 + t;
            double h01 = -2.0 * t3 + 3.0 * t2;
            double h11 = t3 - t2;
            return h00 * a.value.at(x) + h10 * a.derivative * width
                    + h01 * b.value.at(x) + h11 * b.derivative * width;
        }
    }

    private static Spline s(Point... points) { return new Spline(points); }

    // Factor splines ----------------------------------------------------
    private static final Curve F2 = s(p(-0.2, 6.3), p(0.2, 6.25));
    private static final Curve F3 = s(p(-0.05, 6.3), p(0.05, 2.67));
    private static final Curve F4 = s(p(-0.05, 2.67), p(0.05, 6.3));
    private static final Curve F6 = s(p(0.0, 6.25), p(0.1, 0.625));
    private static final Curve F5 = s(p(-0.9, 6.25), p(-0.69, F6));
    private static final Curve F8 = s(p(-0.2, 6.3), p(0.2, 5.47));
    private static final Curve F10 = s(p(0.0, 5.47), p(0.1, 0.625));
    private static final Curve F9 = s(p(-0.9, 5.47), p(-0.69, F10));
    private static final Curve F12 = s(p(-0.2, 6.3), p(0.2, 5.08));
    private static final Curve F14 = s(p(0.0, 5.08), p(0.1, 0.625));
    private static final Curve F13 = s(p(-0.9, 5.08), p(-0.69, F14));
    private static final Curve F16 = s(p(-0.2, 6.3), p(0.2, 4.69));
    private static final Curve F17 = s(p(0.45, F16), p(0.7, 1.56));
    private static final Curve F18 = s(p(-0.7, F16), p(-0.15, 1.37));
    private static final Curve F1 = s(p(-0.6, F2), p(-0.5, F3), p(-0.35, F2), p(-0.25, F2),
            p(-0.1, F4), p(0.03, F2), p(0.35, 6.25), p(0.45, F5), p(0.55, F5), p(0.62, 6.25));
    private static final Curve F7 = s(p(-0.6, F8), p(-0.5, F3), p(-0.35, F8), p(-0.25, F8),
            p(-0.1, F4), p(0.03, F8), p(0.35, 5.47), p(0.45, F9), p(0.55, F9), p(0.62, 5.47));
    private static final Curve F11 = s(p(-0.6, F12), p(-0.5, F3), p(-0.35, F12), p(-0.25, F12),
            p(-0.1, F4), p(0.03, F12), p(0.35, 5.08), p(0.45, F13), p(0.55, F13), p(0.62, 5.08));
    private static final Curve F15 = s(p(-0.6, F16), p(-0.5, F3), p(-0.35, F16), p(-0.25, F16),
            p(-0.1, F4), p(0.03, F16), p(0.05, F17), p(0.4, F17), p(0.45, F18), p(0.55, F18), p(0.58, 4.69));
    private static final Curve FACTOR_CURVE = s(p(-0.19, 3.95), p(-0.15, F1), p(-0.1, F7),
            p(0.03, F11), p(0.06, F15));

    // Offset splines ----------------------------------------------------
    private static final Curve O2 = s(pd(-1.0, -0.08880186, 0.38940096), pd(1.0, 0.69000006, 0.38940096));
    private static final Curve O3 = s(pd(-1.0, -0.115760356, 0.37788022), pd(1.0, 0.6400001, 0.37788022));
    private static final Curve O4 = s(p(-1.0, -0.2222), p(-0.75, -0.2222), p(-0.65, 0.0),
            p(0.5954547, 2.9802322e-8), pd(0.6054547, 2.9802322e-8, 0.2534563),
            pd(1.0, 0.100000024, 0.2534563));
    private static final Curve O5 = s(pd(-1.0, -0.3, 0.5), p(-0.4, 0.05), p(0.0, 0.05), p(0.4, 0.05),
            pd(1.0, 0.060000002, 0.007000001));
    private static final Curve O6 = s(pd(-1.0, -0.15, 0.5), p(-0.4, 0.0), p(0.0, 0.0),
            pd(0.4, 0.05, 0.1), pd(1.0, 0.060000002, 0.007000001));
    private static final Curve O7 = s(pd(-1.0, -0.15, 0.5), p(-0.4, 0.0), p(0.0, 0.0), p(0.4, 0.0), p(1.0, 0.0));
    private static final Curve O8 = s(p(-1.0, -0.02), p(-0.4, -0.03), p(0.0, -0.03),
            pd(0.4, 0.0, 0.06), p(1.0, 0.0));
    private static final Curve O12 = s(pd(-1.0, -0.1, 0.5), p(-0.4, 0.01), p(0.0, 0.01),
            pd(0.4, 0.03, 0.04), pd(1.0, 0.1, 0.049));
    private static final Curve O10 = s(pd(-1.0, -0.25, 0.5), p(-0.4, 0.05), p(0.0, 0.05), p(0.4, 0.05),
            pd(1.0, 0.060000002, 0.007000001));
    private static final Curve O11 = s(pd(-1.0, -0.1, 0.5), pd(-0.4, 0.001, 0.01),
            pd(0.0, 0.003, 0.01), pd(0.4, 0.05, 0.094000004), pd(1.0, 0.060000002, 0.007000001));
    private static final Curve O13 = s(p(-1.0, -0.02), p(-0.4, -0.03), p(0.0, -0.03),
            pd(0.4, 0.03, 0.12), pd(1.0, 0.1, 0.049));
    private static final Curve O15 = s(p(-1.0, 0.20235021), pd(0.0, 0.7161751, 0.5138249),
            pd(1.0, 1.23, 0.5138249));
    private static final Curve O16 = s(p(-1.0, 0.2), pd(0.0, 0.44682026, 0.43317974),
            pd(1.0, 0.88, 0.43317974));
    private static final Curve O17 = s(p(-1.0, 0.2), pd(0.0, 0.30829495, 0.3917051),
            pd(1.0, 0.70000005, 0.3917051));
    private static final Curve O18 = s(pd(-1.0, -0.25, 0.5), p(-0.4, 0.35), p(0.0, 0.35), p(0.4, 0.35),
            pd(1.0, 0.42000002, 0.049000014));
    private static final Curve O19 = s(pd(-1.0, -0.1, 0.5), pd(-0.4, 0.0069999998, 0.07),
            pd(0.0, 0.021, 0.07), pd(0.4, 0.35, 0.658), pd(1.0, 0.42000002, 0.049000014));
    private static final Curve O20 = s(p(-1.0, -0.1), p(-0.4, O12), p(0.0, 0.17));
    private static final Curve O14 = s(p(-0.85, O15), p(-0.7, O16), p(-0.4, O17), p(-0.35, O18),
            p(-0.1, O19), p(0.2, O12), p(0.4, O12), p(0.45, O20), p(0.55, O20), p(0.58, O12), p(0.7, O13));
    private static final Curve O9 = s(p(-0.85, O2), p(-0.7, O3), p(-0.4, O4), p(-0.35, O10),
            p(-0.1, O11), p(0.2, O12), p(0.7, O13));
    private static final Curve O1 = s(p(-0.85, O2), p(-0.7, O3), p(-0.4, O4), p(-0.35, O5),
            p(-0.1, O6), p(0.2, O7), p(0.7, O8));
    private static final Curve O22 = s(p(-1.0, 0.34792626), pd(0.0, 0.9239631, 0.5760369),
            pd(1.0, 1.5, 0.5760369));
    private static final Curve O23 = s(p(-1.0, 0.2), pd(0.0, 0.5391705, 0.4608295),
            pd(1.0, 1.0, 0.4608295));
    private static final Curve O24 = s(pd(-1.0, -0.2, 0.5), p(-0.4, 0.5), p(0.0, 0.5), p(0.4, 0.5),
            pd(1.0, 0.6, 0.070000015));
    private static final Curve O25 = s(pd(-1.0, -0.05, 0.5), pd(-0.4, 0.01, 0.099999994),
            pd(0.0, 0.03, 0.099999994), pd(0.4, 0.5, 0.94), pd(1.0, 0.6, 0.070000015));
    private static final Curve O26 = s(pd(-1.0, -0.05, 0.5), p(-0.4, 0.01), p(0.0, 0.01),
            pd(0.4, 0.03, 0.04), pd(1.0, 0.1, 0.049));
    private static final Curve O27 = s(p(-1.0, -0.05), p(-0.4, O26), p(0.0, 0.17));
    private static final Curve O28 = s(pd(-1.0, -0.02, 0.015), p(-0.4, 0.01), p(0.0, 0.01),
            pd(0.4, 0.03, 0.04), pd(1.0, 0.1, 0.049));
    private static final Curve O21 = s(p(-0.85, O22), p(-0.7, O23), p(-0.4, O23), p(-0.35, O24),
            p(-0.1, O25), p(0.2, O26), p(0.4, O26), p(0.45, O27), p(0.55, O27), p(0.58, O26), p(0.7, O28));
    private static final Curve OFFSET_CURVE = s(p(-1.1, 0.044), p(-1.02, -0.2222), p(-0.51, -0.2222),
            p(-0.44, -0.12), p(-0.18, -0.12), p(-0.16, O1), p(-0.15, O1), p(-0.1, O9),
            p(0.25, O14), p(1.0, O21));
}
