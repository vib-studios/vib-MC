package net.vibmc.world.gen.vanilla;

/** Vanilla 26.3 old_blended_noise used by nether/base_3d_noise. */
public final class BlendedNoise {
    private final double xzScale;
    private final double yScale;
    private final double xzFactor;
    private final double yFactor;
    private final double smearScaleMultiplier;
    private final PerlinNoise[] minLimitNoise;
    private final PerlinNoise[] maxLimitNoise;
    private final PerlinNoise[] mainNoise;
    private final double[] minLimitFreq;
    private final double[] maxLimitFreq;
    private final double[] mainFreq;
    private final float[] minLimitAmp;
    private final float[] maxLimitAmp;
    private final float[] mainAmp;

    public BlendedNoise(LegacyRandomSource random, double xzScale, double yScale, double xzFactor, double yFactor, double smearScaleMultiplier) {
        this.xzScale = xzScale;
        this.yScale = yScale;
        this.xzFactor = xzFactor;
        this.yFactor = yFactor;
        this.smearScaleMultiplier = smearScaleMultiplier;
        double limitSmearScaleY = yMultiplier() * smearScaleMultiplier;
        double mainSmearScaleY = limitSmearScaleY / yFactor;
        Fbm min = createFbm(random, -15, limitSmearScaleY, 0.9999847412109375);
        Fbm max = createFbm(random, -15, limitSmearScaleY, 0.9999847412109375);
        Fbm main = createFbm(random, -7, mainSmearScaleY, 12.75);
        this.minLimitNoise = min.noises; this.minLimitFreq = min.freq; this.minLimitAmp = min.amp;
        this.maxLimitNoise = max.noises; this.maxLimitFreq = max.freq; this.maxLimitAmp = max.amp;
        this.mainNoise = main.noises; this.mainFreq = main.freq; this.mainAmp = main.amp;
    }

    public BlendedNoise(XoroshiroRandomSource random, double xzScale, double yScale, double xzFactor, double yFactor, double smearScaleMultiplier) {
        this.xzScale = xzScale;
        this.yScale = yScale;
        this.xzFactor = xzFactor;
        this.yFactor = yFactor;
        this.smearScaleMultiplier = smearScaleMultiplier;
        double limitSmearScaleY = yMultiplier() * smearScaleMultiplier;
        double mainSmearScaleY = limitSmearScaleY / yFactor;
        Fbm min = createFbm(random, -15, limitSmearScaleY, 0.9999847412109375);
        Fbm max = createFbm(random, -15, limitSmearScaleY, 0.9999847412109375);
        Fbm main = createFbm(random, -7, mainSmearScaleY, 12.75);
        this.minLimitNoise = min.noises; this.minLimitFreq = min.freq; this.minLimitAmp = min.amp;
        this.maxLimitNoise = max.noises; this.maxLimitFreq = max.freq; this.maxLimitAmp = max.amp;
        this.mainNoise = main.noises; this.mainFreq = main.freq; this.mainAmp = main.amp;
    }

    private static final class Fbm {
        final PerlinNoise[] noises; final double[] freq; final float[] amp;
        Fbm(PerlinNoise[] noises, double[] freq, float[] amp) { this.noises = noises; this.freq = freq; this.amp = amp; }
    }

    private double xzMultiplier() { return 684.412 * this.xzScale; }
    private double yMultiplier() { return 684.412 * this.yScale; }

    private static Fbm createFbm(LegacyRandomSource random, int firstOctave, double smearScaleY, double valueFactor) {
        int octaves = -firstOctave + 1;
        PerlinNoise[] noises = new PerlinNoise[octaves];
        double[] freq = new double[octaves];
        float[] amp = new float[octaves];
        double factor = 1.0;
        valueFactor /= Math.pow(2.0, octaves) - 1.0;
        for (int i = octaves - 1; i >= 0; i--) {
            noises[i] = new SmearedPerlinNoise(random, smearScaleY * factor);
            freq[i] = factor;
            amp[i] = (float) valueFactor;
            factor /= 2.0;
            valueFactor *= 2.0;
        }
        return new Fbm(noises, freq, amp);
    }

    private static Fbm createFbm(XoroshiroRandomSource random, int firstOctave, double smearScaleY, double valueFactor) {
        int octaves = -firstOctave + 1;
        PerlinNoise[] noises = new PerlinNoise[octaves];
        double[] freq = new double[octaves];
        float[] amp = new float[octaves];
        double factor = 1.0;
        valueFactor /= Math.pow(2.0, octaves) - 1.0;
        for (int i = octaves - 1; i >= 0; i--) {
            noises[i] = new SmearedPerlinNoise(random, smearScaleY * factor);
            freq[i] = factor;
            amp[i] = (float) valueFactor;
            factor /= 2.0;
            valueFactor *= 2.0;
        }
        return new Fbm(noises, freq, amp);
    }

    public double compute(int blockX, int blockY, int blockZ) {
        double xzMul = xzMultiplier();
        double yMul = yMultiplier();
        double mainXzMul = xzMul / this.xzFactor;
        double mainYMul = yMul / this.yFactor;

        double main = sampleFbm(mainNoise, mainFreq, mainAmp, blockX * mainXzMul, blockY * mainYMul, blockZ * mainXzMul);
        float alpha = Mth.clamp((float) (main + 0.5), 0.0f, 1.0f);
        double min = sampleFbm(minLimitNoise, minLimitFreq, minLimitAmp, blockX * xzMul, blockY * yMul, blockZ * xzMul);
        double max = sampleFbm(maxLimitNoise, maxLimitFreq, maxLimitAmp, blockX * xzMul, blockY * yMul, blockZ * xzMul);
        return Mth.lerp(alpha, (float) min, (float) max);
    }

    private static double sampleFbm(PerlinNoise[] noises, double[] freq, float[] amp, double x, double y, double z) {
        double sum = 0.0;
        for (int i = 0; i < noises.length; i++) {
            double f = freq[i];
            sum += noises[i].get(x * f, y * f, z * f) * amp[i];
        }
        return sum;
    }
}
