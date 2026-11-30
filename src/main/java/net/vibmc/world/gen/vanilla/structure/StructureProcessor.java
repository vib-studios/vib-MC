package net.vibmc.world.gen.vanilla.structure;

import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.enums.Axis;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.vibmc.world.gen.vanilla.XoroshiroRandomSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Processor_list rules applied to jigsaw pieces as they are assembled. */
public final class StructureProcessor {
    public interface Processor {
        WrappedBlockState apply(StructureNbt.Block block, WrappedBlockState current,
                                int rotation, XoroshiroRandomSource random);
    }

    private StructureProcessor() {}

    public static List<Processor> parse(JsonObject json) {
        List<Processor> result = new ArrayList<>();
        JsonArray processors = array(json, "processors");
        for (JsonElement element : processors) {
            if (!element.isJsonObject()) continue;
            JsonObject entry = element.getAsJsonObject();
            String type = bare(string(entry, "processor_type", string(entry, "type", "")));
            String predicate = predicateName(entry);
            if (type.equals("block")) {
                JsonObject resultState = stateObject(entry.get("result"));
                if (resultState == null) resultState = stateObject(entry.get("output_state"));
                if (predicate.isEmpty() || resultState == null) continue;
                WrappedBlockState replacement = resolve(resultState);
                if (replacement != null) result.add(new BlockProcessor(predicate, replacement));
            } else if (type.equals("axis")) {
                if (!predicate.isEmpty()) result.add(new AxisProcessor(predicate));
            } else if (type.equals("rotation")) {
                if (!predicate.isEmpty()) result.add(new RotationProcessor(predicate));
            }
            // Unsupported processors (rule, gravity, etc.) are skipped so a datapack still
            // generates with the rules we can apply safely.
        }
        return result;
    }

    public static WrappedBlockState applyAll(List<Processor> processors, StructureNbt.Block block,
                                             int rotation, XoroshiroRandomSource random) {
        WrappedBlockState state = block.state;
        if (processors == null) return state;
        for (Processor processor : processors) {
            WrappedBlockState next = processor.apply(block, state, rotation, random);
            if (next != null) state = next;
        }
        return state;
    }

    private static String predicateName(JsonObject entry) {
        JsonElement predicate = entry.get("predicate");
        if (predicate == null) return "";
        if (predicate.isJsonArray()) {
            JsonArray array = predicate.getAsJsonArray();
            predicate = array.size() > 0 ? array.get(0) : null;
        }
        if (predicate == null || !predicate.isJsonObject()) return "";
        JsonObject object = predicate.getAsJsonObject();
        JsonObject state = stateObject(object.get("block"));
        if (state == null) state = stateObject(predicate);
        if (state == null) state = object;
        return normalize(string(state, "Name", ""));
    }

    private static JsonObject stateObject(JsonElement element) {
        if (element == null || !element.isJsonObject()) return null;
        JsonObject object = element.getAsJsonObject();
        if (object.has("state") && object.get("state").isJsonObject()) return object.getAsJsonObject("state");
        return object;
    }

    private static WrappedBlockState resolve(JsonObject state) {
        Map<String, String> properties = new LinkedHashMap<>();
        JsonElement propertyElement = state.get("Properties");
        if (propertyElement != null && propertyElement.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : propertyElement.getAsJsonObject().entrySet()) {
                if (entry.getValue().isJsonPrimitive()) properties.put(entry.getKey(), entry.getValue().getAsString());
            }
        }
        return BlockStateResolver.resolve(string(state, "Name", ""), properties);
    }

    private static boolean matches(String predicate, StructureNbt.Block block) {
        return predicate.equals(normalize(block.name));
    }

    private static String normalize(String name) {
        if (name == null || name.isEmpty()) return "";
        return name.indexOf(':') >= 0 ? name.toLowerCase(Locale.ROOT) : "minecraft:" + name.toLowerCase(Locale.ROOT);
    }

    private static String bare(String type) {
        int colon = type.lastIndexOf(':');
        return colon >= 0 ? type.substring(colon + 1) : type;
    }

    private static String string(JsonObject parent, String key, String fallback) {
        JsonElement element = parent.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : fallback;
    }

    private static JsonArray array(JsonObject parent, String key) {
        JsonElement element = parent.get(key);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }

    private static final class BlockProcessor implements Processor {
        private final String predicate;
        private final WrappedBlockState replacement;
        BlockProcessor(String predicate, WrappedBlockState replacement) {
            this.predicate = predicate; this.replacement = replacement;
        }
        @Override
        public WrappedBlockState apply(StructureNbt.Block block, WrappedBlockState current,
                                       int rotation, XoroshiroRandomSource random) {
            return matches(predicate, block) ? replacement : current;
        }
    }

    private static final class AxisProcessor implements Processor {
        private final String predicate;
        AxisProcessor(String predicate) { this.predicate = predicate; }
        @Override
        public WrappedBlockState apply(StructureNbt.Block block, WrappedBlockState current,
                                       int rotation, XoroshiroRandomSource random) {
            if (!matches(predicate, block) || current == null || !current.hasProperty(
                    com.github.retrooper.packetevents.protocol.world.states.type.StateValue.AXIS)) return current;
            Axis axis = current.getAxis();
            Axis next = axis;
            if (StructureRotation.normalize(rotation) % 180 == 90) {
                if (axis == Axis.X) next = Axis.Z;
                else if (axis == Axis.Z) next = Axis.X;
            }
            if (next == axis) return current;
            WrappedBlockState copy = current.clone();
            copy.setAxis(next);
            return copy;
        }
    }

    private static final class RotationProcessor implements Processor {
        private final String predicate;
        RotationProcessor(String predicate) { this.predicate = predicate; }
        @Override
        public WrappedBlockState apply(StructureNbt.Block block, WrappedBlockState current,
                                       int rotation, XoroshiroRandomSource random) {
            if (!matches(predicate, block) || current == null) return current;
            String value = block.properties.get("facing");
            BlockFace original = null;
            if (value != null) {
                try {
                    original = BlockFace.valueOf(value.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ignored) {
                    original = null;
                }
            }
            if (original == null) original = current.getFacing();
            BlockFace rotated = StructureRotation.rotateFacing(original, rotation);
            if (rotated == null || rotated == current.getFacing()) return current;
            WrappedBlockState copy = current.clone();
            copy.setFacing(rotated);
            return copy;
        }
    }
}
