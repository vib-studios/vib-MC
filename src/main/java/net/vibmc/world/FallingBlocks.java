package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The blocks whose vanilla implementation extends {@code FallingBlock}.
 *
 * This is deliberately an explicit block-family registry: vanilla gravity is a property of the
 * block class, not of any vanilla tag, and PacketEvents does not expose block classes. Tags are
 * therefore the wrong source of truth here.
 */
public final class FallingBlocks {
    private static final Set<String> FALLING = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "sand", "red_sand", "suspicious_sand", "suspicious_gravel", "gravel",
            "anvil", "chipped_anvil", "damaged_anvil", "dragon_egg", "scaffolding",
            "pointed_dripstone")));

    private FallingBlocks() {}

    public static boolean isFalling(WrappedBlockState state) {
        String name = name(state);
        return FALLING.contains(name) || name.endsWith("_concrete_powder");
    }

    public static boolean isConcretePowder(WrappedBlockState state) {
        return name(state).endsWith("_concrete_powder");
    }

    /** The hardened counterpart used when concrete powder touches a fluid. */
    public static WrappedBlockState hardened(WrappedBlockState powder) {
        String name = name(powder);
        if (!name.endsWith("_concrete_powder")) return null;
        return Blocks.state(name.substring(0, name.length() - "_powder".length()));
    }

    private static String name(WrappedBlockState state) {
        if (state == null || state.getType() == null) return "";
        String raw = state.getType().getName().toString().toLowerCase(Locale.ROOT);
        int colon = raw.lastIndexOf(':');
        return colon >= 0 ? raw.substring(colon + 1) : raw;
    }
}
