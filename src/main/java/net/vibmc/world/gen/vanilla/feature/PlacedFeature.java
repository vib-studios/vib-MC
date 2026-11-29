package net.vibmc.world.gen.vanilla.feature;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A placed feature: a configured feature plus its ordered placement modifiers.
 *
 * <p>26.3 stores modifier fields beside {@code "type"}; the {@code config}
 * wrapper used by older data is still accepted for synthetic fixtures. The
 * legacy aggregate fields are derived for compatibility with loader tests, but
 * placement itself always walks {@link #modifiers} in order so that count,
 * in-square, height-range and filters interact exactly as in vanilla.
 */
public final class PlacedFeature {
    public static final int HEIGHT_ABSOLUTE = 0;
    public static final int HEIGHT_ABOVE_BOTTOM = 1;
    public static final int HEIGHT_BELOW_TOP = 2;
    public static final int HEIGHT_RELATIVE_SEA = 3;

    public static final class Modifier {
        public final String type;
        public final JsonObject config;

        Modifier(String type, JsonObject config) {
            this.type = type;
            this.config = config;
        }

        public String kind() { return BlockProvider.bareType(type); }
    }

    public final String id;
    public final ConfiguredFeature feature;
    public final List<Modifier> modifiers;

    // Legacy derived fields, retained for loader tests and external readers.
    public final int count;
    public final double chance;
    public final Set<String> allow;
    public final Set<String> deny;
    public final Set<String> environmentAllow;
    public final Set<String> environmentDeny;
    public final int minY, maxY;
    public final int minYMode, maxYMode;
    public final boolean requireSurface;
    public final boolean heightSquare;
    public final int squareMin, squareMax;
    public final int surfaceMin, surfaceMax;
    public final int offsetX, offsetY, offsetZ;

    PlacedFeature(String id, ConfiguredFeature feature, List<Modifier> modifiers,
                  int count, double chance, Set<String> allow, Set<String> deny,
                  Set<String> environmentAllow, Set<String> environmentDeny,
                  int minY, int maxY, int minYMode, int maxYMode,
                  boolean requireSurface, boolean heightSquare, int squareMin, int squareMax,
                  int surfaceMin, int surfaceMax, int offsetX, int offsetY, int offsetZ) {
        this.id = id;
        this.feature = feature;
        this.modifiers = Collections.unmodifiableList(new ArrayList<Modifier>(modifiers));
        this.count = count;
        this.chance = chance;
        this.allow = allow;
        this.deny = deny;
        this.environmentAllow = environmentAllow;
        this.environmentDeny = environmentDeny;
        this.minY = minY;
        this.maxY = maxY;
        this.minYMode = minYMode;
        this.maxYMode = maxYMode;
        this.requireSurface = requireSurface;
        this.heightSquare = heightSquare;
        this.squareMin = squareMin;
        this.squareMax = squareMax;
        this.surfaceMin = surfaceMin;
        this.surfaceMax = surfaceMax;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.offsetZ = offsetZ;
    }

    static PlacedFeature parse(String id, JsonObject root, Map<String, ConfiguredFeature> configured) {
        JsonElement featureElement = root.get("feature");
        ConfiguredFeature feature = null;
        if (featureElement != null && featureElement.isJsonPrimitive()) {
            String reference = featureElement.getAsString();
            if (!reference.contains(":")) reference = "minecraft:" + reference;
            feature = configured.get(reference);
        } else if (featureElement != null && featureElement.isJsonObject()) {
            feature = ConfiguredFeature.parse(id, featureElement.getAsJsonObject());
        }
        if (feature == null) {
            String configuredId = id.replace("placed_feature", "configured_feature");
            feature = configured.get(configuredId);
        }
        if (feature == null || feature.type.isEmpty()) return null;

        List<Modifier> modifiers = new ArrayList<Modifier>();
        int count = 1;
        double chance = 1.0;
        int minY = Integer.MIN_VALUE, maxY = Integer.MAX_VALUE;
        int minYMode = HEIGHT_ABSOLUTE, maxYMode = HEIGHT_ABSOLUTE;
        int offsetX = 0, offsetY = 0, offsetZ = 0;
        boolean requireSurface = false;
        boolean heightSquare = false;
        int squareMin = Integer.MIN_VALUE, squareMax = Integer.MAX_VALUE;
        int surfaceMin = Integer.MIN_VALUE, surfaceMax = Integer.MAX_VALUE;
        Set<String> allow = new LinkedHashSet<String>(feature.biomes);
        Set<String> deny = new LinkedHashSet<String>();
        Set<String> environmentAllow = new LinkedHashSet<String>();
        Set<String> environmentDeny = new LinkedHashSet<String>();

        JsonArray placement = BlockProvider.array(root, "placement");
        for (JsonElement element : placement) {
            if (!element.isJsonObject()) continue;
            JsonObject modifierJson = element.getAsJsonObject();
            String type = BlockProvider.string(modifierJson, "type", "");
            JsonObject config = BlockProvider.object(modifierJson, "config");
            if (config.entrySet().isEmpty()) {
                config = modifierJson.deepCopy();
                config.remove("type");
            }
            String kind = BlockProvider.bareType(type);
            modifiers.add(new Modifier(type, config));
            switch (kind) {
                case "count":
                case "count_on_every_layer":
                case "noise_threshold_count":
                case "noise_based_count":
                    count = Math.max(0, ConfiguredFeature.intValue(config.get("count"), 1));
                    break;
                case "rarity_filter":
                case "rare_filter":
                    chance = normalizedChance(config.get("chance"), chance);
                    break;
                case "random_chance":
                    chance = chanceValue(config.get("chance"), chance);
                    break;
                case "fixed_placement":
                    count = 1;
                    break;
                case "biome":
                case "biome_filter": {
                    Set<String> biomes = new LinkedHashSet<String>();
                    JsonElement biomesElement = config.get("biomes");
                    if (biomesElement == null) biomesElement = config.get("biome");
                    if (biomesElement == null) biomesElement = config.get("name");
                    if (biomesElement == null && config.has("predicate")) {
                        JsonObject predicate = BlockProvider.object(config, "predicate");
                        biomesElement = predicate.get("biome");
                    }
                    if (biomesElement == null && config.has("condition")) {
                        JsonObject condition = BlockProvider.object(config, "condition");
                        JsonObject predicate = BlockProvider.object(condition, "predicate");
                        biomesElement = predicate.get("biome");
                    }
                    if (biomesElement != null) {
                        if (biomesElement.isJsonPrimitive()) biomes.add(biomesElement.getAsString());
                        else if (biomesElement.isJsonArray()) {
                            for (JsonElement child : biomesElement.getAsJsonArray()) {
                                if (child.isJsonPrimitive()) biomes.add(child.getAsString());
                            }
                        }
                    }
                    if (Boolean.parseBoolean(BlockProvider.string(config, "invert", "false"))) deny.addAll(biomes);
                    else if (!biomes.isEmpty()) allow.addAll(biomes);
                    break;
                }
                case "environment":
                case "dimension":
                case "dimension_filter": {
                    Set<String> values = stringSet(config.get("environment"));
                    if (values.isEmpty()) values = stringSet(config.get("dimension"));
                    if (values.isEmpty()) values = stringSet(config.get("allowed"));
                    if (values.isEmpty()) values = stringSet(config.get("name"));
                    if (!values.isEmpty()) environmentAllow.addAll(values);
                    Set<String> denied = stringSet(config.get("denied"));
                    if (Boolean.parseBoolean(BlockProvider.string(config, "invert", "false"))) {
                        environmentDeny.addAll(values);
                        environmentAllow.clear();
                    } else {
                        environmentDeny.addAll(denied);
                    }
                    break;
                }
                case "height_range":
                case "height": {
                    JsonObject value = BlockProvider.object(config, "value");
                    if (value.entrySet().isEmpty()) value = BlockProvider.object(config, "height");
                    JsonObject source = value.entrySet().isEmpty() ? config : value;
                    int[] lower = heightBound(source.get("min_inclusive"), source.get("min"),
                            Integer.MIN_VALUE, HEIGHT_ABSOLUTE);
                    int[] upper = heightBound(source.get("max_inclusive"), source.get("max"),
                            Integer.MAX_VALUE, HEIGHT_ABSOLUTE);
                    minY = lower[0];
                    minYMode = lower[1];
                    maxY = upper[0];
                    maxYMode = upper[1];
                    break;
                }
                case "height_square": {
                    JsonObject offset = BlockProvider.object(config, "seam_level_offset");
                    JsonObject source = offset.entrySet().isEmpty() ? config : offset;
                    squareMin = ConfiguredFeature.intValue(source.get("min_inclusive"),
                            ConfiguredFeature.intValue(source.get("min"), squareMin));
                    squareMax = ConfiguredFeature.intValue(source.get("max_inclusive"),
                            ConfiguredFeature.intValue(source.get("max"), squareMax));
                    heightSquare = true;
                    break;
                }
                case "surface":
                case "surface_filter": {
                    surfaceMin = ConfiguredFeature.intValue(config.get("min_inclusive"),
                            ConfiguredFeature.intValue(config.get("min_surface"),
                                    ConfiguredFeature.intValue(config.get("min"), surfaceMin)));
                    surfaceMax = ConfiguredFeature.intValue(config.get("max_inclusive"),
                            ConfiguredFeature.intValue(config.get("max_surface"),
                                    ConfiguredFeature.intValue(config.get("max"), surfaceMax)));
                    break;
                }
                case "surface_water_filter":
                case "surface_water_depth_filter":
                    requireSurface = true;
                    break;
                case "offset": {
                    offsetX = ConfiguredFeature.intValue(config.get("x"), offsetX);
                    offsetY = ConfiguredFeature.intValue(config.get("y"), offsetY);
                    offsetZ = ConfiguredFeature.intValue(config.get("z"), offsetZ);
                    break;
                }
                default:
                    break;
            }
        }
        chance = Math.max(0.0, Math.min(1.0, chance));
        return new PlacedFeature(id, feature, modifiers, count, chance, allow, deny,
                environmentAllow, environmentDeny, minY, maxY, minYMode, maxYMode,
                requireSurface, heightSquare, squareMin, squareMax, surfaceMin, surfaceMax,
                offsetX, offsetY, offsetZ);
    }

    private static double chanceValue(JsonElement element, double fallback) {
        if (element == null || !element.isJsonPrimitive()) return fallback;
        try {
            return Math.max(0.0, Math.min(1.0, element.getAsDouble()));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /** Vanilla rarity filters use 1/chance when the JSON value is greater than one. */
    private static double normalizedChance(JsonElement element, double fallback) {
        if (element == null || !element.isJsonPrimitive()) return fallback;
        try {
            double raw = element.getAsDouble();
            return raw > 1.0 ? 1.0 / raw : raw;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /** Reads a height bound, preserving whether it is relative to the world's bottom/top/sea. */
    private static int[] heightBound(JsonElement primary, JsonElement alternate,
                                     int fallback, int fallbackMode) {
        JsonElement element = primary != null ? primary : alternate;
        if (element == null) return new int[]{fallback, fallbackMode};
        if (element.isJsonPrimitive()) {
            try {
                return new int[]{element.getAsInt(), HEIGHT_ABSOLUTE};
            } catch (NumberFormatException ignored) {
                return new int[]{fallback, fallbackMode};
            }
        }
        if (!element.isJsonObject()) return new int[]{fallback, fallbackMode};
        JsonObject json = element.getAsJsonObject();
        String[][] modes = {{"absolute", ""}, {"above_bottom", ""}, {"below_top", ""},
                {"relative_to_sea_level", ""}};
        for (String[] mode : modes) {
            if (json.has(mode[0])) {
                int value = ConfiguredFeature.intValue(json.get(mode[0]), fallback);
                int resolved = mode[0].equals("absolute") ? HEIGHT_ABSOLUTE
                        : mode[0].equals("above_bottom") ? HEIGHT_ABOVE_BOTTOM
                        : mode[0].equals("below_top") ? HEIGHT_BELOW_TOP : HEIGHT_RELATIVE_SEA;
                return new int[]{value, resolved};
            }
        }
        if (json.has("value")) return heightBound(json.get("value"), null, fallback, fallbackMode);
        int[] range = ConfiguredFeature.intRange(element, fallback, fallback, Integer.MAX_VALUE);
        return new int[]{range[0], HEIGHT_ABSOLUTE};
    }

    private static Set<String> stringSet(JsonElement element) {
        Set<String> values = new LinkedHashSet<String>();
        if (element == null) return values;
        if (element.isJsonPrimitive()) values.add(element.getAsString().toLowerCase(Locale.ROOT));
        else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                if (child.isJsonPrimitive()) values.add(child.getAsString().toLowerCase(Locale.ROOT));
            }
        }
        return values;
    }
}
