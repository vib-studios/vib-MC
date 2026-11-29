package net.vibmc.world.gen.vanilla.feature;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.vibmc.world.gen.vanilla.RandomSource;
import net.vibmc.world.gen.vanilla.structure.BlockStateResolver;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Reads the vanilla block-provider JSON used by configured features. */
public interface BlockProvider {
    WrappedBlockState next(RandomSource random);

    static BlockProvider parse(JsonElement element) {
        if (element == null) return null;
        if (element.isJsonPrimitive()) {
            WrappedBlockState state = state(element);
            return state == null ? null : random -> state;
        }
        if (!element.isJsonObject()) return null;
        JsonObject json = element.getAsJsonObject();
        String type = bareType(string(json, "type", ""));
        if (type.isEmpty() && json.has("id")) {
            // 26.3 block-state providers are plain {id, properties} objects.
            WrappedBlockState state = state(json);
            return state == null ? null : random -> state;
        }
        if (type.equals("no_op") || type.equals("air")) return random -> null;
        if (type.equals("simple_state_provider") || type.equals("state_provider")) {
            WrappedBlockState resolved = state(json.has("state") ? json.get("state") : json);
            return resolved == null ? null : random -> resolved;
        }
        if (type.equals("weighted_state_provider") || type.equals("weighted")) {
            List<Weighted> entries = new ArrayList<>();
            JsonArray array = array(json, "entries");
            if (array.size() == 0) array = array(json, "states");
            for (JsonElement child : array) {
                if (!child.isJsonObject()) continue;
                JsonObject entry = child.getAsJsonObject();
                WrappedBlockState resolved = state(entry.get("block"));
                if (resolved == null) resolved = state(entry.get("state"));
                if (resolved == null) resolved = state(entry.get("data"));
                if (resolved == null) resolved = state(entry);
                if (resolved != null) entries.add(new Weighted(Math.max(1, integer(entry, "weight", 1)), resolved));
            }
            if (entries.isEmpty()) return null;
            return new WeightedProvider(entries);
        }
        if (type.equals("rule_based")) {
            JsonArray rules = array(json, "rules");
            for (JsonElement rule : rules) {
                if (!rule.isJsonObject()) continue;
                WrappedBlockState resolved = state(rule.getAsJsonObject().get("then"));
                if (resolved != null) return random -> resolved;
            }
            return null;
        }
        if (type.equals("randomized_int")) {
            JsonObject source = object(json, "source");
            WrappedBlockState base = state(source);
            if (base == null) return null;
            String name = base.getType().getName().toString();
            String property = string(json, "property", "");
            JsonObject values = object(json, "values");
            int min = integer(values, "min_inclusive", 0);
            int max = integer(values, "max_inclusive", min);
            Map<String, String> baseProperties = propertyMap(source.get("properties"));
            return random -> {
                Map<String, String> properties = new LinkedHashMap<String, String>(baseProperties);
                int value = max <= min ? min : min + random.nextInt(max - min + 1);
                if (!property.isEmpty()) properties.put(property, String.valueOf(value));
                return BlockStateResolver.resolve(name, properties);
            };
        }
        return null;
    }

    /**
     * Resolves any block-state spelling used by vanilla data: a 26.3 {@code {id, properties}}
     * object, a legacy {@code {Name, Properties}} object, or a state string such as
     * {@code minecraft:oak_leaves[distance=7]}.
     */
    static WrappedBlockState state(JsonElement element) {
        if (element == null) return null;
        if (element.isJsonObject()) {
            JsonObject json = element.getAsJsonObject();
            WrappedBlockState resolved = resolveModernState(json);
            if (resolved != null) return resolved;
            resolved = resolveState(json);
            if (resolved != null) return resolved;
            resolved = state(json.get("state"));
            if (resolved != null) return resolved;
            return state(json.get("block"));
        }
        if (!element.isJsonPrimitive()) return null;
        String raw = element.getAsString().trim();
        if (raw.isEmpty() || raw.startsWith("#")) return null;
        int bracket = raw.indexOf('[');
        String name = bracket >= 0 ? raw.substring(0, bracket) : raw;
        Map<String, String> properties = new LinkedHashMap<>();
        if (bracket >= 0 && raw.endsWith("]")) {
            String body = raw.substring(bracket + 1, raw.length() - 1);
            for (String part : body.split(",")) {
                int equals = part.indexOf('=');
                if (equals <= 0) continue;
                properties.put(part.substring(0, equals).trim(),
                        part.substring(equals + 1).trim().replace("\"", ""));
            }
        }
        return BlockStateResolver.resolve(name, properties);
    }

    static WrappedBlockState resolveState(JsonObject json) {
        if (json == null || !json.has("Name")) return null;
        Map<String, String> properties = new LinkedHashMap<>();
        JsonElement propertyElement = json.get("Properties");
        if (propertyElement != null && propertyElement.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : propertyElement.getAsJsonObject().entrySet()) {
                if (entry.getValue().isJsonPrimitive()) properties.put(entry.getKey(), entry.getValue().getAsString());
            }
        }
        return BlockStateResolver.resolve(string(json, "Name", ""), properties);
    }

    static WrappedBlockState resolveModernState(JsonObject json) {
        if (json == null || !json.has("id")) return null;
        Map<String, String> properties = new LinkedHashMap<String, String>();
        JsonElement propertyElement = json.get("properties");
        if (propertyElement != null && propertyElement.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : propertyElement.getAsJsonObject().entrySet()) {
                if (entry.getValue().isJsonPrimitive()) properties.put(entry.getKey(), entry.getValue().getAsString());
            }
        }
        return BlockStateResolver.resolve(string(json, "id", ""), properties);
    }

    static Map<String, String> propertyMap(JsonElement element) {
        Map<String, String> properties = new LinkedHashMap<String, String>();
        if (element != null && element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                if (entry.getValue().isJsonPrimitive()) properties.put(entry.getKey(), entry.getValue().getAsString());
            }
        }
        return properties;
    }

    static JsonObject object(JsonObject parent, String key) {
        JsonElement element = parent.get(key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
    }

    static JsonArray array(JsonObject parent, String key) {
        JsonElement element = parent.get(key);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }

    static String string(JsonObject parent, String key, String fallback) {
        JsonElement element = parent.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : fallback;
    }

    static int integer(JsonObject parent, String key, int fallback) {
        JsonElement element = parent.get(key);
        try {
            return element != null && element.isJsonPrimitive() ? element.getAsInt() : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    static String bareType(String type) {
        if (type == null) return "";
        String lower = type.toLowerCase(Locale.ROOT);
        int colon = lower.lastIndexOf(':');
        return colon >= 0 ? lower.substring(colon + 1) : lower;
    }

    final class WeightedProvider implements BlockProvider {
        private final List<Weighted> entries;
        private final int total;
        WeightedProvider(List<Weighted> entries) {
            this.entries = entries;
            int sum = 0;
            for (Weighted entry : entries) sum += entry.weight;
            this.total = sum;
        }
        @Override
        public WrappedBlockState next(RandomSource random) {
            int pick = random.nextInt(total);
            for (Weighted entry : entries) {
                pick -= entry.weight;
                if (pick < 0) return entry.state;
            }
            return entries.get(entries.size() - 1).state;
        }
    }

    final class Weighted {
        final int weight;
        final WrappedBlockState state;
        Weighted(int weight, WrappedBlockState state) { this.weight = weight; this.state = state; }
    }
}
