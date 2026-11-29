package net.vibmc.world.noise;

/**
 * Preparatory 26.3-style density function scaffold.
 *
 * <p>This is intentionally not wired into live chunk generation yet. It provides a small,
 * deterministic API surface for future noise-router/density-function migration work.</p>
 */
@FunctionalInterface
public interface DensityFunction {
    double compute(int blockX, int blockY, int blockZ);

    default DensityFunction map(DoubleUnaryFunction fn) {
        return (x, y, z) -> fn.applyAsDouble(compute(x, y, z));
    }

    static DensityFunction constant(double value) {
        return (x, y, z) -> value;
    }

    static DensityFunction add(DensityFunction a, DensityFunction b) {
        return (x, y, z) -> a.compute(x, y, z) + b.compute(x, y, z);
    }

    static DensityFunction mul(DensityFunction a, DensityFunction b) {
        return (x, y, z) -> a.compute(x, y, z) * b.compute(x, y, z);
    }

    static DensityFunction min(DensityFunction a, DensityFunction b) {
        return (x, y, z) -> Math.min(a.compute(x, y, z), b.compute(x, y, z));
    }

    static DensityFunction max(DensityFunction a, DensityFunction b) {
        return (x, y, z) -> Math.max(a.compute(x, y, z), b.compute(x, y, z));
    }

    @FunctionalInterface
    interface DoubleUnaryFunction {
        double applyAsDouble(double value);
    }
}
