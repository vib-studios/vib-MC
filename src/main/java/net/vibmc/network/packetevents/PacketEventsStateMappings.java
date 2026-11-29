package net.vibmc.network.packetevents;

import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.enums.Half;
import com.github.retrooper.packetevents.protocol.world.states.enums.Hinge;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.protocol.world.states.type.StateValue;
import net.vibmc.registry.ViaMappings;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One semantic block-state conversion boundary shared by chunks and incremental updates.
 *
 * <p>Authoritative world states are created in the latest PacketEvents registry so modern
 * properties such as wall connections, door halves and fire spread directions can be
 * represented. Every client still receives a state built from its own registry; properties
 * that do not exist on that version are dropped, with the few renamed enum values translated.
 */
public final class PacketEventsStateMappings {
    /** Registry used for authoritative block states and chunk snapshots. */
    public static final ClientVersion STATE_VERSION = ClientVersion.getLatest();

    private static final Map<Long, Integer> IDS = new ConcurrentHashMap<>();
    private static volatile int[] inverse13To132 = null;

    private PacketEventsStateMappings() {}

    public static int id(WrappedBlockState source, ClientVersion version) {
        long key = ((long) version.getProtocolVersion() << 32) | (source == null ? 0 : source.getGlobalId());
        Integer cached = IDS.get(key);
        if (cached != null) return cached;

        WrappedBlockState mapped = state(source, version);
        int result = mapped.getGlobalId();

        // PacketEvents 2.13 groups 1.13/1.13.1 with 1.13.2. Use ViaVersion blockstate mapping
        // (mappings-1.13to1.13.2.nbt) to invert 1.13.2 -> 1.13 correctly, replacing the previous
        // magic -1 shift. This is data-driven via ViaVersion Mappings + PE NBT reader.
        if (version == ClientVersion.V_1_13 || version == ClientVersion.V_1_13_1) {
            int[] inverse = getInverse13();
            if (inverse != null && result >= 0 && result < inverse.length) {
                int shifted = inverse[result];
                if (shifted >= 0) result = shifted;
            }
        }

        Integer previous = IDS.putIfAbsent(key, result);
        return previous == null ? result : previous;
    }

    /** Converts an authoritative state into a state that exists in the target client registry. */
    public static WrappedBlockState state(WrappedBlockState source, ClientVersion version) {
        if (source == null || version == null) {
            return WrappedBlockState.getDefaultState(version == null ? STATE_VERSION : version,
                    StateTypes.AIR, true);
        }
        WrappedBlockState target = WrappedBlockState.getDefaultState(version, source.getType(), true);
        if (target == null || target.getType() != source.getType()) {
            return WrappedBlockState.getDefaultState(version, StateTypes.AIR, true);
        }
        // 1.12 and older encode the upper door half as a different metadata value with no
        // facing/open properties. Deriving it from the default lower state is invalid, so
        // resolve the upper state directly from the legacy registry instead.
        if (version.isOlderThanOrEquals(ClientVersion.V_1_12_2)
                && isDoor(source.getType())
                && source.hasProperty(StateValue.HALF) && source.getHalf() == Half.UPPER) {
            WrappedBlockState upper = legacyUpperDoor(version, source);
            if (upper != null) return upper;
        }
        for (Map.Entry<StateValue, Object> property : source.getInternalData().entrySet()) {
            StateValue key = property.getKey();
            if (!target.hasProperty(key) || Objects.equals(target.getData(key), property.getValue())) continue;
            setProperty(target, key, property.getValue());
        }
        return target;
    }

    private static boolean isDoor(com.github.retrooper.packetevents.protocol.world.states.type.StateType type) {
        if (type == null) return false;
        String name = type.getName();
        return name.endsWith("_door") && !name.contains("trapdoor");
    }

    private static WrappedBlockState legacyUpperDoor(ClientVersion version, WrappedBlockState source) {
        WrappedBlockState lower = WrappedBlockState.getDefaultState(version, source.getType(), false);
        if (lower == null) return null;
        int base = lower.getGlobalId() & ~0xF;
        Object hinge = source.hasProperty(StateValue.HINGE) ? source.getData(StateValue.HINGE) : null;
        int metadata = 8 + (hinge == Hinge.RIGHT ? 1 : 0);
        return WrappedBlockState.getByGlobalId(version, base | metadata, true);
    }

    private static void setProperty(WrappedBlockState target, StateValue key, Object value) {
        if (apply(target, key, value)) return;
        for (Object alias : aliases(key, value)) {
            if (apply(target, key, alias)) return;
        }
    }

    private static boolean apply(WrappedBlockState target, StateValue key, Object value) {
        try {
            target.setData(key, value);
            return Objects.equals(target.getData(key), value);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /** PacketEvents renamed door slab values between 1.12 and the flattened block format. */
    private static Object[] aliases(StateValue key, Object value) {
        if (key != StateValue.HALF) return new Object[0];
        if (value == Half.UPPER || value == Half.TOP) return new Object[]{Half.TOP, Half.UPPER};
        if (value == Half.LOWER || value == Half.BOTTOM) return new Object[]{Half.BOTTOM, Half.LOWER};
        return new Object[0];
    }

    private static int[] getInverse13() {
        if (inverse13To132 != null) return inverse13To132;
        synchronized (PacketEventsStateMappings.class) {
            if (inverse13To132 != null) return inverse13To132;
            try {
                inverse13To132 = ViaMappings.get().blockStateInverse13To132();
            } catch (Exception ex) {
                // If ViaVersion data unavailable, leave as null and use identity (no shift)
                inverse13To132 = new int[0];
            }
            return inverse13To132;
        }
    }
}
