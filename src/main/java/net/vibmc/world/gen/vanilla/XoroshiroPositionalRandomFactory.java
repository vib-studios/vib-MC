package net.vibmc.world.gen.vanilla;

/** 26.3 Xoroshiro positional random factory used by normal-noise streams. */
public final class XoroshiroPositionalRandomFactory {
    private final long seedLo;
    private final long seedHi;

    public XoroshiroPositionalRandomFactory(long seedLo, long seedHi) {
        this.seedLo = seedLo;
        this.seedHi = seedHi;
    }

    public XoroshiroRandomSource at(int x, int y, int z) {
        return new XoroshiroRandomSource(Mth.getSeed(x, y, z) ^ seedLo, seedHi);
    }

    /** Name-derived random source, XORing both MD5 words into the splitter. */
    public XoroshiroRandomSource fromHashOf(String name) {
        long[] hash = XoroshiroRandomSource.seedFromHashOf(name);
        return new XoroshiroRandomSource(hash[0] ^ seedLo, hash[1] ^ seedHi);
    }
}
