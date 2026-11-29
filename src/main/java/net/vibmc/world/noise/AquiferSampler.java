package net.vibmc.world.noise;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;

/**
 * Preparatory 26.3-style aquifer sampler scaffold.
 *
 * <p>Current worldgen has no aquifers; this interface is a no-behavior-change landing pad
 * for future fluid-aware carving/generation work.</p>
 */
public interface AquiferSampler {
    AquiferSampler NONE = (x, y, z, defaultState) -> defaultState;

    WrappedBlockState sample(int blockX, int blockY, int blockZ, WrappedBlockState defaultState);
}
