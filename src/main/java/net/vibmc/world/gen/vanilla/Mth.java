package net.vibmc.world.gen.vanilla;

/** Small math helpers matching vanilla 26.3 behavior used by nether noise. */
public final class Mth {
    private Mth() {}

    public static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }

    public static int floorDiv(int a, int b) {
        return Math.floorDiv(a, b);
    }

    public static float clamp(float value, float min, float max) {
        return value < min ? min : Math.min(value, max);
    }

    public static double clamp(double value, double min, double max) {
        return value < min ? min : Math.min(value, max);
    }

    public static float lerp(float alpha, float a, float b) {
        return a + alpha * (b - a);
    }

    public static double lerp(double alpha, double a, double b) {
        return a + alpha * (b - a);
    }

    public static double map(double value, double fromMin, double fromMax, double toMin, double toMax) {
        return lerp((value - fromMin) / (fromMax - fromMin), toMin, toMax);
    }

    public static float lerp2(float alpha1, float alpha2, float x00, float x10, float x01, float x11) {
        return lerp(alpha2, lerp(alpha1, x00, x10), lerp(alpha1, x01, x11));
    }

    public static float lerp3(float alpha1, float alpha2, float alpha3,
                              float x000, float x100, float x010, float x110,
                              float x001, float x101, float x011, float x111) {
        return lerp(alpha3, lerp2(alpha1, alpha2, x000, x100, x010, x110), lerp2(alpha1, alpha2, x001, x101, x011, x111));
    }

    public static float smoothstep(float x) {
        return x * x * x * (x * (x * 6.0F - 15.0F) + 10.0F);
    }

    public static float cube(float v) {
        return v * v * v;
    }

    public static float square(float v) {
        return v * v;
    }

    public static long getSeed(int x, int y, int z) {
        long l = (long) (x * 3129871) ^ (long) z * 116129781L ^ (long) y;
        l = l * l * 42317861L + l * 11L;
        return l >> 16;
    }
}
