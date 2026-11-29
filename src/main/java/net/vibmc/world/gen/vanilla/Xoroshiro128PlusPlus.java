package net.vibmc.world.gen.vanilla;

/** Minimal xoroshiro128++ for vanilla worldgen parity (End island noise). */
public final class Xoroshiro128PlusPlus {
    private long seedLo;
    private long seedHi;

    public Xoroshiro128PlusPlus(long lo, long hi) {
        this.seedLo = lo;
        this.seedHi = hi;
        if ((this.seedLo | this.seedHi) == 0L) {
            this.seedLo = -7046029254386353131L;
            this.seedHi = 7640891576956012809L;
        }
    }

    public long nextLong() {
        long l = this.seedLo;
        long m = this.seedHi;
        long n = Long.rotateLeft(l + m, 17) + l;
        m ^= l;
        this.seedLo = Long.rotateLeft(l, 49) ^ m ^ (m << 21);
        this.seedHi = Long.rotateLeft(m, 28);
        return n;
    }
}
