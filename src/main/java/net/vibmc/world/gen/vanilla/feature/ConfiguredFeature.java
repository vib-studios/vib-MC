package net.vibmc.world.gen.vanilla.feature;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashSet;
import java.util.Set;

/** A configured feature loaded from feature/configured_feature JSON. */
public final class ConfiguredFeature {
    public final String id;
    /** Full vanilla feature type, including its namespace. */
    public final String type;
    /** Full feature config JSON; 26.3 keeps config fields at the top level. */
    public final JsonObject config;
    /** Tree-only providers; either may be null for other feature kinds. */
    public final BlockProvider trunk;
    public final BlockProvider leaves;
    /** Vanilla tree placer configs, kept so height/foliage are sampled like 26.3. */
    public final JsonObject trunkPlacer;
    public final JsonObject foliagePlacer;
    public final JsonObject minimumSize;
    public final int minHeight, maxHeight, radius;
    public final Set<String> biomes;

    ConfiguredFeature(String id, String type, JsonObject config, BlockProvider trunk, BlockProvider leaves,
                      JsonObject trunkPlacer, JsonObject foliagePlacer, JsonObject minimumSize,
                      int minHeight, int maxHeight, int radius, Set<String> biomes) {
        this.id = id;
        this.type = type;
        this.config = config;
        this.trunk = trunk;
        this.leaves = leaves;
        this.trunkPlacer = trunkPlacer;
        this.foliagePlacer = foliagePlacer;
        this.minimumSize = minimumSize;
        this.minHeight = minHeight;
        this.maxHeight = maxHeight;
        this.radius = radius;
        this.biomes = biomes;
    }

    /** Namespace-free lower-case feature type, usable for generic dispatch. */
    public String kind() {
        return BlockProvider.bareType(type);
    }

    public boolean treeFeature() {
        return trunk != null && kind().contains("tree");
    }

    static ConfiguredFeature parse(String id, JsonObject root) {
        JsonObject json = root;
        if (root.has("feature") && root.get("feature").isJsonObject()) {
            json = root.getAsJsonObject("feature");
        }
        String type = BlockProvider.string(json, "type", "");
        JsonElement configElement = json.get("config");
        JsonObject config;
        if (configElement != null && configElement.isJsonObject()) {
            config = configElement.getAsJsonObject().deepCopy();
        } else {
            // 26.3 stores config fields beside "type" rather than in a nested object.
            config = json.deepCopy();
            config.remove("type");
            config.remove("feature");
        }
        BlockProvider trunk = BlockProvider.parse(config.get("trunk_provider"));
        BlockProvider leaves = BlockProvider.parse(config.get("leaves_provider"));
        if (leaves == null) leaves = BlockProvider.parse(config.get("foliage_provider"));
        int[] height = intRange(config.get("height"), 5, 7, 16);
        height[0] = Math.max(1, height[0]);
        height[1] = Math.max(height[0], height[1]);
        JsonObject placer = BlockProvider.object(config, "trunk_placer");
        if (!config.has("height") && placer.has("base_height")) {
            int base = Math.max(1, BlockProvider.integer(placer, "base_height", 5));
            int spread = BlockProvider.integer(placer, "height_rand_a", 0)
                    + BlockProvider.integer(placer, "height_rand_b", 0);
            height = new int[]{base, Math.min(16, base + Math.max(0, spread))};
        }
        int[] canopy = intRange(config.get("radius"), 2, 2, 4);
        canopy[0] = Math.max(1, canopy[0]);
        canopy[1] = Math.max(canopy[0], canopy[1]);
        JsonObject trunkPlacer = BlockProvider.object(config, "trunk_placer");
        JsonObject foliagePlacer = BlockProvider.object(config, "foliage_placer");
        JsonObject minimumSize = BlockProvider.object(config, "minimum_size");
        Set<String> biomes = strings(config.get("biomes"));
        if (biomes.isEmpty()) biomes = strings(config.get("biome"));
        return new ConfiguredFeature(id, type, config, trunk, leaves,
                trunkPlacer, foliagePlacer, minimumSize,
                height[0], height[1], canopy[1], biomes);
    }

    /** Reads a plain integer or an int provider (uniform/trapezoid/weighted) from JSON. */
    public static int intValue(JsonElement element, int fallback) {
        return intRange(element, fallback, fallback, Integer.MAX_VALUE)[0];
    }

    /**
     * Reads an int provider into a min/max pair. Unknown shapes keep the supplied fallbacks
     * so malformed data degrades without aborting a whole datapack load.
     */
    public static int[] intRange(JsonElement element, int fallbackMin, int fallbackMax, int cap) {
        if (element == null) return new int[]{fallbackMin, fallbackMax};
        if (element.isJsonPrimitive()) {
            try {
                int fixed = element.getAsInt();
                return new int[]{fixed, fixed};
            } catch (NumberFormatException ignored) {
                return new int[]{fallbackMin, fallbackMax};
            }
        }
        if (!element.isJsonObject()) return new int[]{fallbackMin, fallbackMax};
        JsonObject json = element.getAsJsonObject();
        for (String key : new String[]{"absolute", "above_bottom", "below_top", "relative_to_sea_level"}) {
            if (json.has(key)) {
                int fixed = intValue(json.get(key), fallbackMin);
                return new int[]{fixed, fixed};
            }
        }
        JsonElement nested = null;
        for (String key : new String[]{"value", "min_inclusive", "min", "distribution", "count"}) {
            if (json.has(key)) {
                nested = json.get(key);
                break;
            }
        }
        int min = fallbackMin, max = fallbackMax;
        if (json.has("min_inclusive") || json.has("min")) {
            JsonElement minElement = json.has("min_inclusive") ? json.get("min_inclusive") : json.get("min");
            JsonElement maxElement = json.has("max_inclusive") ? json.get("max_inclusive") : json.get("max");
            min = intValue(minElement, fallbackMin);
            max = intValue(maxElement, fallbackMax);
        } else if (json.has("max_inclusive") || json.has("max")) {
            JsonElement maxElement = json.has("max_inclusive") ? json.get("max_inclusive") : json.get("max");
            max = intValue(maxElement, fallbackMax);
            min = intValue(json.get("min_inclusive"), Math.min(fallbackMin, max));
        } else if (nested != null && nested.isJsonObject()) {
            JsonObject nestedObject = nested.getAsJsonObject();
            int[] resolved = intRange(nestedObject, fallbackMin, fallbackMax, cap);
            min = resolved[0];
            max = nestedObject.has("max_inclusive") || nestedObject.has("max") ? resolved[1] : min;
        } else if (nested != null && nested.isJsonPrimitive()) {
            min = intValue(nested, fallbackMin);
            max = min;
        } else if (nested != null && nested.isJsonArray()) {
            int[] widest = new int[]{fallbackMin, fallbackMax};
            for (JsonElement entry : nested.getAsJsonArray()) {
                JsonElement data = entry.isJsonObject() ? entry.getAsJsonObject().get("data") : entry;
                int[] resolved = intRange(data, fallbackMin, fallbackMax, cap);
                widest[0] = Math.min(widest[0], resolved[0]);
                widest[1] = Math.max(widest[1], resolved[1]);
            }
            min = widest[0];
            max = widest[1];
        }
        max = Math.max(min, Math.min(max, cap));
        return new int[]{min, max};
    }

    public static Set<String> strings(JsonElement element) {
        Set<String> values = new LinkedHashSet<>();
        if (element == null) return values;
        if (element.isJsonPrimitive()) values.add(element.getAsString());
        else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) if (child.isJsonPrimitive()) values.add(child.getAsString());
        }
        return values;
    }
}
