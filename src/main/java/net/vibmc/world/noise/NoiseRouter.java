package net.vibmc.world.noise;

import java.util.Objects;

/**
 * Preparatory 26.3-style noise router scaffold.
 *
 * <p>The current worldgen still uses legacy 2D fbm terrain + simple cave thresholding.
 * This record captures the target router shape so future parity work can migrate
 * incrementally without forcing a big-bang rewrite.</p>
 */
public final class NoiseRouter {
    private final DensityFunction temperature;
    private final DensityFunction vegetation;
    private final DensityFunction continents;
    private final DensityFunction erosion;
    private final DensityFunction depth;
    private final DensityFunction ridges;
    private final DensityFunction initialDensityWithoutJaggedness;
    private final DensityFunction finalDensity;
    private final DensityFunction veinToggle;
    private final DensityFunction veinRidged;
    private final DensityFunction veinGap;

    public NoiseRouter(DensityFunction temperature, DensityFunction vegetation, DensityFunction continents,
                       DensityFunction erosion, DensityFunction depth, DensityFunction ridges,
                       DensityFunction initialDensityWithoutJaggedness, DensityFunction finalDensity,
                       DensityFunction veinToggle, DensityFunction veinRidged, DensityFunction veinGap) {
        this.temperature = Objects.requireNonNull(temperature, "temperature");
        this.vegetation = Objects.requireNonNull(vegetation, "vegetation");
        this.continents = Objects.requireNonNull(continents, "continents");
        this.erosion = Objects.requireNonNull(erosion, "erosion");
        this.depth = Objects.requireNonNull(depth, "depth");
        this.ridges = Objects.requireNonNull(ridges, "ridges");
        this.initialDensityWithoutJaggedness = Objects.requireNonNull(initialDensityWithoutJaggedness, "initialDensityWithoutJaggedness");
        this.finalDensity = Objects.requireNonNull(finalDensity, "finalDensity");
        this.veinToggle = Objects.requireNonNull(veinToggle, "veinToggle");
        this.veinRidged = Objects.requireNonNull(veinRidged, "veinRidged");
        this.veinGap = Objects.requireNonNull(veinGap, "veinGap");
    }

    public DensityFunction temperature() { return temperature; }
    public DensityFunction vegetation() { return vegetation; }
    public DensityFunction continents() { return continents; }
    public DensityFunction erosion() { return erosion; }
    public DensityFunction depth() { return depth; }
    public DensityFunction ridges() { return ridges; }
    public DensityFunction initialDensityWithoutJaggedness() { return initialDensityWithoutJaggedness; }
    public DensityFunction finalDensity() { return finalDensity; }
    public DensityFunction veinToggle() { return veinToggle; }
    public DensityFunction veinRidged() { return veinRidged; }
    public DensityFunction veinGap() { return veinGap; }

    public static NoiseRouter constant(double value) {
        DensityFunction c = DensityFunction.constant(value);
        return new NoiseRouter(c, c, c, c, c, c, c, c, c, c, c);
    }
}
