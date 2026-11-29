package net.vibmc.world.gen.vanilla;

import java.util.concurrent.atomic.AtomicLong;

/** Minimal 26.3-compatible legacy random source for worldgen parity. */
public class LegacyRandomSource implements RandomSource {
    private static final long MULTIPLIER = 25214903917L;
    private static final long INCREMENT = 11L;
    private static final long MODULUS_MASK = 281474976710655L;

    private final AtomicLong seed = new AtomicLong();
    private double nextNextGaussian;
    private boolean haveNextNextGaussian;

    public LegacyRandomSource(long seed) {
        setSeed(seed);
    }

    public void setSeed(long seed) {
        this.seed.set((seed ^ MULTIPLIER) & MODULUS_MASK);
        this.haveNextNextGaussian = false;
    }

    public long currentSeed() {
        return seed.get();
    }

    public int next(int bits) {
        long oldSeed;
        long newSeed;
        do {
            oldSeed = this.seed.get();
            newSeed = oldSeed * MULTIPLIER + INCREMENT & MODULUS_MASK;
        } while (!this.seed.compareAndSet(oldSeed, newSeed));
        return (int) (newSeed >>> (48 - bits));
    }

    public int nextInt() {
        return next(32);
    }

    public int nextInt(int bound) {
        if (bound <= 0) throw new IllegalArgumentException("Bound must be positive");
        if ((bound & -bound) == bound) {
            return (int) ((bound * (long) next(31)) >> 31);
        }
        int bits, val;
        do {
            bits = next(31);
            val = bits % bound;
        } while (bits - val + (bound - 1) < 0);
        return val;
    }

    public long nextLong() {
        return ((long) next(32) << 32) + next(32);
    }

    public float nextFloat() {
        return next(24) / ((float) (1 << 24));
    }

    public double nextDouble() {
        long l = ((long) next(26) << 27) + next(27);
        return l * 0x1.0p-53;
    }
}
