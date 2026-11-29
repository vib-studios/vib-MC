package net.vibmc.world.gen.vanilla;

/** Minimal XoroshiroRandomSource for End island density parity. */
public final class XoroshiroRandomSource implements RandomSource {
    private static final double DOUBLE_UNIT = 0x1.0p-53;
    private static final float FLOAT_UNIT = 1.0f / (1 << 24);
    private Xoroshiro128PlusPlus randomNumberGenerator;

    public XoroshiroRandomSource(long seed) {
        long[] bits = upgradeSeedTo128bit(seed);
        this.randomNumberGenerator = new Xoroshiro128PlusPlus(bits[0], bits[1]);
    }

    public XoroshiroRandomSource(long lo, long hi) {
        this.randomNumberGenerator = new Xoroshiro128PlusPlus(lo, hi);
    }

    /** Vanilla RandomSource.forkPositional(): consume two words for the positional splitter. */
    public XoroshiroPositionalRandomFactory forkPositional() {
        return new XoroshiroPositionalRandomFactory(nextLong(), nextLong());
    }

    /** Vanilla RandomSource.fromHashOf(name) for 26.3 named noise domains. */
    public XoroshiroRandomSource fromHashOf(String name) {
        long[] hash = seedFromHashOf(name);
        return new XoroshiroRandomSource(hash[0], hash[1]);
    }

    public static long[] seedFromHashOf(String name) {
        try {
            byte[] bytes = java.security.MessageDigest.getInstance("MD5")
                    .digest(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            long lo = 0L;
            long hi = 0L;
            for (int i = 0; i < 8; i++) {
                lo |= (long) (bytes[i] & 0xFF) << (8 * (7 - i));
                hi |= (long) (bytes[i + 8] & 0xFF) << (8 * (7 - i));
            }
            return new long[]{lo, hi};
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 unavailable", e);
        }
    }

    public void consumeCount(int count) {
        for (int i = 0; i < count; i++) nextInt();
    }

    public int nextInt() {
        return (int) this.randomNumberGenerator.nextLong();
    }

    public int nextInt(int bound) {
        if (bound <= 0) throw new IllegalArgumentException("Bound must be positive");
        long l = Integer.toUnsignedLong(nextInt());
        long m = l * bound;
        long n = m & 0xFFFFFFFFL;
        if (n < bound) {
            int i = Integer.remainderUnsigned(~bound + 1, bound);
            while (n < i) {
                l = Integer.toUnsignedLong(nextInt());
                m = l * bound;
                n = m & 0xFFFFFFFFL;
            }
        }
        return (int) (m >>> 32);
    }

    public long nextLong() {
        return this.randomNumberGenerator.nextLong();
    }

    public double nextDouble() {
        return (nextLong() >>> 11) * DOUBLE_UNIT;
    }

    public float nextFloat() {
        return (nextInt() >>> 8) * FLOAT_UNIT;
    }

    // RandomSupport.upgradeSeedTo128bit
    private static long[] upgradeSeedTo128bit(long seed) {
        long lo = seed ^ 7640891576956012809L;
        long hi = lo + -7046029254386353131L;
        return new long[]{mixStafford13(lo), mixStafford13(hi)};
    }

    public static long mixStafford13(long z) {
        z = (z ^ (z >>> 30)) * -4658895280553007687L;
        z = (z ^ (z >>> 27)) * -7723592293110705685L;
        return z ^ (z >>> 31);
    }
}
