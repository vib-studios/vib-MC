package net.vibmc.world.gen.vanilla;

import net.vibmc.world.Blocks;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;

/**
 * 26.3 cave fluid selection. The four aquifers use the vendored noise domains;
 * lava is confined to deep, dry aquifer cells instead of every low cave.
 */
public final class VanillaAquifer {
    private static final double AMPLITUDE = 0.955388882960065;
    private static final int OCTAVES = 2;

    private final NormalNoise barrier;
    private final NormalNoise floodedness;
    private final NormalNoise levelSpread;
    private final NormalNoise lava;

    public VanillaAquifer(long seed) {
        XoroshiroPositionalRandomFactory splitter = new XoroshiroRandomSource(seed).forkPositional();
        this.barrier = NormalNoise.create(splitter, "minecraft:aquifer/barrier", -3, AMPLITUDE, OCTAVES, true, null);
        this.floodedness = NormalNoise.create(splitter, "minecraft:aquifer/fluid_level_floodedness",
                -7, AMPLITUDE, OCTAVES, true, null);
        this.levelSpread = NormalNoise.create(splitter, "minecraft:aquifer/fluid_level_spread",
                -5, AMPLITUDE, OCTAVES, true, null);
        this.lava = NormalNoise.create(splitter, "minecraft:aquifer/lava", -1, AMPLITUDE, OCTAVES, true, null);
    }

    /** Returns the block that should occupy a cave void at the given block position. */
    public WrappedBlockState fluidAt(int x, int y, int z) {
        if (barrier.getValue(x, y, z) > 0.0F) return Blocks.state("air");
        float lavaNoise = lava.getValue(x, y, z);
        if (y < -32 && lavaNoise > 0.28F) return Blocks.state("lava");
        if (floodedness.getValue(x, y, z) < -0.08F) return Blocks.state("air");
        int level = 12 + Math.round(levelSpread.getValue(x, y, z) * 16.0F);
        return y <= level ? Blocks.state("water") : Blocks.state("air");
    }
}
