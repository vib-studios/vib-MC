package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;
import net.vibmc.world.gen.vanilla.structure.BlockStateResolver;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Minimal factory and comparison helpers for PacketEvents block states. States are resolved on
 * demand from vanilla resource names; block grouping is done with vanilla tags at call sites.
 */
public final class Blocks {
    private static final ConcurrentHashMap<String, WrappedBlockState> DEFAULTS =
            new ConcurrentHashMap<String, WrappedBlockState>();

    private Blocks() {}

    private static String resource(String name) {
        return name.startsWith("minecraft:") ? name : "minecraft:" + name;
    }

    /** A default state resolved from the PacketEvents registry by vanilla name. */
    public static WrappedBlockState state(String name) {
        // Key on the caller's literal so the hot path never allocates a namespaced string.
        WrappedBlockState cached = DEFAULTS.get(name);
        if (cached != null) return cached;
        String key = name.indexOf(':') >= 0 ? name : "minecraft:" + name;
        cached = BlockStateResolver.resolve(key, null);
        if (cached == null) throw new IllegalStateException("Missing vanilla block state " + key);
        WrappedBlockState previous = DEFAULTS.putIfAbsent(name, cached);
        return previous != null ? previous : cached;
    }

    /** A fresh state with vanilla properties, e.g. {@code state("end_portal_frame", "eye", "true")}. */
    public static WrappedBlockState state(String name, String... properties) {
        Map<String, String> values = new LinkedHashMap<String, String>();
        for (int i = 0; i + 1 < properties.length; i += 2) {
            values.put(properties[i], properties[i + 1]);
        }
        String key = resource(name);
        WrappedBlockState state = BlockStateResolver.resolve(key, values);
        if (state == null) throw new IllegalStateException("Missing vanilla block state " + key);
        return state;
    }

    /** Exact state comparison, including properties such as door half or wall connections. */
    public static boolean same(WrappedBlockState a, WrappedBlockState b) {
        return a != null && b != null && a.getGlobalId() == b.getGlobalId();
    }

    /** Null-safe membership check against a vanilla block tag. */
    public static boolean inTag(WrappedBlockState state, BlockTags tag) {
        return tag != null && state != null && state.getType() != null
                && tag.contains(state.getType());
    }

    /** Compares a block's kind by resource name, ignoring state properties. */
    public static boolean isNamed(WrappedBlockState state, String name) {
        if (state == null || state.getType() == null) return false;
        String bare = name.startsWith("minecraft:") ? name.substring("minecraft:".length()) : name;
        String actual = state.getType().getName();
        return bare.equals(actual) || ("minecraft:" + bare).equals(actual);
    }
}
