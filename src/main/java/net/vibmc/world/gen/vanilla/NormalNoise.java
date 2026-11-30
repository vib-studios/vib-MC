package net.vibmc.world.gen.vanilla;

import java.util.ArrayList;
import java.util.List;

/**
 * 26.3 normal (double Perlin) noise stack. Two independent Perlin layers per octave,
 * with vanilla datapack amplitude normalization.
 */
public final class NormalNoise {
    private static final double INPUT_FACTOR = 1.0181268882175227;
    private static final double TARGET_DEVIATION = 1.0 / 3.0;
    private static final double DEVIATION_COEFFICIENT = 0.2702247831245211;

    private final Layer[] layers;

    private NormalNoise(Layer[] layers) {
        this.layers = layers;
    }

    public static NormalNoise create(XoroshiroPositionalRandomFactory splitter, String id,
                                     int baseOctave, double baseAmplitude, int octaveCount,
                                     boolean normalize, double[] modifiers) {
        XoroshiroRandomSource random = splitter.fromHashOf(id);
        return createFromRandom(random, baseOctave, baseAmplitude, octaveCount, normalize, modifiers);
    }

    public static NormalNoise createFromRandom(XoroshiroRandomSource random, int baseOctave,
                                               double baseAmplitude, int octaveCount,
                                               boolean normalize, double[] modifiers) {
        List<Octave> octaves = new ArrayList<>();
        double frequency = Math.pow(2.0, baseOctave);
        double amplitude = baseAmplitude;
        if (normalize) {
            amplitude *= Math.pow(2.0, octaveCount - 1) / (Math.pow(2.0, octaveCount) - 1.0);
        }
        for (int i = 0; i < octaveCount; i++) {
            double modifier = modifiers == null || i >= modifiers.length ? 1.0 : modifiers[i];
            if (modifier != 0.0) {
                octaves.add(new Octave(baseOctave + i, frequency, amplitude * modifier));
            }
            frequency *= 2.0;
            amplitude *= 0.5;
        }
        double targetAmplitude = 0.0;
        double variance = 0.0;
        for (Octave o : octaves) {
            double abs = Math.abs(o.amplitude);
            targetAmplitude += abs;
            variance += Math.pow(DEVIATION_COEFFICIENT * abs, 2.0);
        }
        double normalization = variance == 0.0 ? 0.0
                : targetAmplitude * TARGET_DEVIATION / (Math.sqrt(variance) * Math.sqrt(2.0));

        XoroshiroPositionalRandomFactory firstStream = random.forkPositional();
        XoroshiroPositionalRandomFactory secondStream = random.forkPositional();
        Layer[] result = new Layer[octaves.size() * 2];
        int i = 0;
        for (Octave o : octaves) {
            String name = "octave_" + o.index;
            float amp = (float) (normalization * o.amplitude);
            result[i++] = new Layer(new PerlinNoise(firstStream.fromHashOf(name)),
                    o.frequency, amp);
            result[i++] = new Layer(new PerlinNoise(secondStream.fromHashOf(name)),
                    o.frequency * INPUT_FACTOR, amp);
        }
        return new NormalNoise(result);
    }

    public float getValue(double x, double y, double z) {
        float total = 0.0f;
        for (Layer layer : layers) {
            total += layer.amplitude * layer.noise.get(x * layer.frequency,
                    y * layer.frequency, z * layer.frequency);
        }
        return total;
    }

    private static final class Octave {
        final int index;
        final double frequency;
        final double amplitude;
        Octave(int index, double frequency, double amplitude) {
            this.index = index;
            this.frequency = frequency;
            this.amplitude = amplitude;
        }
    }

    private static final class Layer {
        final PerlinNoise noise;
        final double frequency;
        final float amplitude;
        Layer(PerlinNoise noise, double frequency, float amplitude) {
            this.noise = noise;
            this.frequency = frequency;
            this.amplitude = amplitude;
        }
    }
}
