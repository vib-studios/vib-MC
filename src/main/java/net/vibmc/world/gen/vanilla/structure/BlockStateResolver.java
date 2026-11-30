package net.vibmc.world.gen.vanilla.structure;

import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.enums.Axis;
import com.github.retrooper.packetevents.protocol.world.states.enums.East;
import com.github.retrooper.packetevents.protocol.world.states.enums.Half;
import com.github.retrooper.packetevents.protocol.world.states.enums.North;
import com.github.retrooper.packetevents.protocol.world.states.enums.South;
import com.github.retrooper.packetevents.protocol.world.states.enums.Type;
import com.github.retrooper.packetevents.protocol.world.states.enums.West;
import com.github.retrooper.packetevents.protocol.world.states.type.StateType;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import net.vibmc.network.packetevents.PacketEventsStateMappings;

import java.util.Locale;
import java.util.Map;

/** Converts vanilla block names/properties into PacketEvents states without bundling assets. */
public final class BlockStateResolver {
    private BlockStateResolver() {}

    public static WrappedBlockState resolve(String blockName, Map<String, String> properties) {
        if (blockName == null || blockName.trim().isEmpty()) return null;
        String name = blockName.trim().toLowerCase(Locale.ROOT);
        int colon = name.indexOf(':');
        if (colon >= 0) name = name.substring(colon + 1);
        StateType type = StateTypes.getByName(name);
        if (type == null) return null;
        WrappedBlockState state = WrappedBlockState.getDefaultState(PacketEventsStateMappings.STATE_VERSION, type);
        if (properties == null || properties.isEmpty()) return state;
        for (Map.Entry<String, String> entry : properties.entrySet()) {
            String value = entry.getValue() == null ? "" : entry.getValue().toLowerCase(Locale.ROOT);
            switch (entry.getKey()) {
                case "up":
                    state.setUp(Boolean.parseBoolean(value));
                    break;
                case "down":
                    state.setDown(Boolean.parseBoolean(value));
                    break;
                case "north":
                    state.setNorth(parseEnum(North.class, value));
                    break;
                case "south":
                    state.setSouth(parseEnum(South.class, value));
                    break;
                case "east":
                    state.setEast(parseEnum(East.class, value));
                    break;
                case "west":
                    state.setWest(parseEnum(West.class, value));
                    break;
                case "axis":
                    Axis axis = parseEnum(Axis.class, value);
                    if (axis != null) state.setAxis(axis);
                    break;
                case "facing":
                    BlockFace face = parseFacing(value);
                    if (face != null) state.setFacing(face);
                    break;
                case "half":
                    Half half = parseEnum(Half.class, value);
                    if (half != null) state.setHalf(half);
                    break;
                case "type":
                    Type stateType = parseEnum(Type.class, value);
                    if (stateType != null) state.setTypeData(stateType);
                    break;
                case "persistent":
                    state.setPersistent(Boolean.parseBoolean(value));
                    break;
                case "eye":
                    state.setEye(Boolean.parseBoolean(value));
                    break;
                case "waterlogged":
                    state.setWaterlogged(Boolean.parseBoolean(value));
                    break;
                case "conditional":
                    state.setConditional(Boolean.parseBoolean(value));
                    break;
                case "hanging":
                    state.setHanging(Boolean.parseBoolean(value));
                    break;
                case "snowy":
                    state.setSnowy(Boolean.parseBoolean(value));
                    break;
                case "level":
                case "distance":
                case "distance_x":
                case "distance_y":
                case "distance_z":
                case "stage":
                case "rotation": {
                    Integer number = parseNumber(value);
                    if (number == null) break;
                    if (entry.getKey().equals("level")) state.setLevel(number);
                    else if (entry.getKey().equals("stage")) state.setStage(number);
                    else if (entry.getKey().equals("rotation")) state.setRotation(number);
                    else state.setDistance(number);
                    break;
                }
                default:
                    // Unknown properties are intentionally ignored: a partial state is still
                    // better than failing to load an entire vanilla template.
                    break;
            }
        }
        return state;
    }

    private static Integer parseNumber(String value) {
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static <T extends Enum<T>> T parseEnum(Class<T> type, String value) {
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static BlockFace parseFacing(String value) {
        try {
            return BlockFace.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
