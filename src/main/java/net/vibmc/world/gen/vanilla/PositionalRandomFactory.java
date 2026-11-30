package net.vibmc.world.gen.vanilla;

public final class PositionalRandomFactory {
    private final long seed;

    public PositionalRandomFactory(long seed) {
        this.seed = seed;
    }

    public LegacyRandomSource at(int x, int y, int z) {
        long positionalSeed = Mth.getSeed(x, y, z);
        long randomSeed = positionalSeed ^ this.seed;
        return new LegacyRandomSource(randomSeed);
    }

    public PositionalRandomFactory fromHashOf(String name) {
        return new PositionalRandomFactory(name.hashCode() ^ this.seed);
    }

    public PositionalRandomFactory forkPositional() {
        return new PositionalRandomFactory(new LegacyRandomSource(this.seed).nextLong());
    }
}
