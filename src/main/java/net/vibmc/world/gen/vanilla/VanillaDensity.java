package net.vibmc.world.gen.vanilla;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Evaluates the 26.3 Overworld density-function graph directly from the shipped
 * data-pack JSON. Fresh-world blending is used (blend_alpha = 1, beardifier = 0).
 */
public final class VanillaDensity {
    private static final Gson GSON = new Gson();

    private final long seed;
    private final XoroshiroPositionalRandomFactory splitter;
    /** Nether noise settings use the legacy random source for blended terrain noise. */
    private final boolean legacyRandomSource;
    private final Map<String, JsonElement> rawFunctions = new HashMap<>();
    // Chunks share one graph during concurrent generation: everything mutated while sampling
    // must be safe for concurrent reads, and eviction must not clear another thread's entries.
    private final Map<String, Node> nodeCache = new ConcurrentHashMap<>();
    private final Map<String, NoiseDef> noiseDefs = new HashMap<>();
    private final Map<String, NormalNoise> noises = new ConcurrentHashMap<>();
    private final Map<NoiseKey, Double> noiseSamples = new ConcurrentHashMap<>();

    public VanillaDensity(long seed) {
        this(seed, false);
    }

    /** Creates a graph with legacy blended noise, as required by nether noise settings. */
    public VanillaDensity(long seed, boolean legacyRandomSource) {
        this.seed = seed;
        this.splitter = new XoroshiroRandomSource(seed).forkPositional();
        this.legacyRandomSource = legacyRandomSource;
        load();
        loadNetherNoiseSettings();
    }

    public double compute(String id, int x, int y, int z) {
        return function(id).eval(x, y, z);
    }

    /** Samples a single vendored noise definition, without going through the density graph. */
    public double noiseAt(String name, double x, double y, double z) {
        return sample(name, x, y, z);
    }

    private void load() {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("vanilla/index.txt")) {
            if (in == null) throw new IllegalStateException("vanilla density index missing");
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                String path = "vanilla/" + line.trim();
                if (path.endsWith("/density_function/") || path.trim().isEmpty()) continue;
                try (InputStream file = getClass().getClassLoader().getResourceAsStream(path)) {
                    if (file == null) throw new IllegalStateException("missing resource " + path);
                    JsonElement element = GSON.fromJson(new InputStreamReader(file, StandardCharsets.UTF_8), JsonElement.class);
                    String relative = line.trim();
                    String id;
                    if (relative.startsWith("density_function/")) {
                        id = "minecraft:" + relative.substring("density_function/".length(),
                                relative.length() - ".json".length());
                        rawFunctions.put(id, element);
                    } else if (relative.startsWith("noise/")) {
                        id = "minecraft:" + relative.substring("noise/".length(),
                                relative.length() - ".json".length());
                        noiseDefs.put(id, parseNoiseDef(element.getAsJsonObject()));
                    }
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("failed to load vanilla density resources", e);
        }
    }

    /**
     * The nether router is shipped as noise settings rather than standalone density-function
     * files. Registering it here lets nether generation and surface scans read the same graph.
     */
    private void loadNetherNoiseSettings() {
        String path = "vanilla/data/minecraft/worldgen/noise_settings/nether.json";
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            if (in == null) throw new IllegalStateException("missing resource " + path);
            JsonObject settings = GSON.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), JsonObject.class);
            JsonObject router = settings.getAsJsonObject("noise_router");
            if (router == null) throw new IllegalStateException("nether noise router missing");
            registerNetherFunction(router, "final_density");
            registerNetherFunction(router, "temperature");
            registerNetherFunction(router, "vegetation");
        } catch (Exception e) {
            throw new IllegalStateException("failed to load nether noise settings", e);
        }
    }

    private void registerNetherFunction(JsonObject router, String name) {
        JsonElement element = router.get(name);
        if (element != null) rawFunctions.put("minecraft:nether/" + name, element);
    }

    private static NoiseDef parseNoiseDef(JsonObject o) {
        int baseOctave = o.has("base_octave") ? o.get("base_octave").getAsInt() : 0;
        int octaveCount = o.has("octave_count") ? o.get("octave_count").getAsInt() : 1;
        double baseAmplitude = o.has("base_amplitude") ? o.get("base_amplitude").getAsDouble() : 1.0;
        boolean normalize = !o.has("normalize") || o.get("normalize").getAsBoolean();
        double[] modifiers = new double[octaveCount];
        for (int i = 0; i < octaveCount; i++) modifiers[i] = 1.0;
        if (o.has("amplitude_modifiers")) {
            JsonArray array = o.getAsJsonArray("amplitude_modifiers");
            for (int i = 0; i < Math.min(array.size(), octaveCount); i++) {
                modifiers[i] = array.get(i).getAsDouble();
            }
        }
        return new NoiseDef(baseOctave, octaveCount, baseAmplitude, normalize, modifiers);
    }

    private Node function(String id) {
        Node cached = nodeCache.get(id);
        if (cached != null) return cached;
        JsonElement raw = rawFunctions.get(id);
        if (raw == null) throw new IllegalStateException("unknown density function " + id);
        Node parsed = parse(raw);
        Node existing = nodeCache.putIfAbsent(id, parsed);
        return existing != null ? existing : parsed;
    }

    private Node parse(JsonElement element) {
        return new MemoNode(parseRaw(element));
    }

    private Node parseRaw(JsonElement element) {
        if (element.isJsonPrimitive()) {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (primitive.isNumber()) {
                double value = primitive.getAsDouble();
                return (x, y, z) -> value;
            }
            return function(primitive.getAsString());
        }
        JsonObject object = element.getAsJsonObject();
        String type = object.has("type") ? object.get("type").getAsString()
                : object.has("points") ? "minecraft:spline" : "?";
        if (object.has("spline")) {
            object = object.getAsJsonObject("spline");
        }
        switch (type) {
            case "minecraft:add": {
                Node a = child(object, "left");
                Node b = child(object, "right");
                return (x, y, z) -> a.eval(x, y, z) + b.eval(x, y, z);
            }
            case "minecraft:sub": {
                Node a = child(object, "left");
                Node b = child(object, "right");
                return (x, y, z) -> a.eval(x, y, z) - b.eval(x, y, z);
            }
            case "minecraft:mul": {
                Node a = child(object, "left");
                Node b = child(object, "right");
                return (x, y, z) -> a.eval(x, y, z) * b.eval(x, y, z);
            }
            case "minecraft:div": {
                Node a = child(object, "left");
                Node b = child(object, "right");
                return (x, y, z) -> a.eval(x, y, z) / b.eval(x, y, z);
            }
            case "minecraft:min": {
                Node a = child(object, "left");
                Node b = child(object, "right");
                return (x, y, z) -> Math.min(a.eval(x, y, z), b.eval(x, y, z));
            }
            case "minecraft:max": {
                Node a = child(object, "left");
                Node b = child(object, "right");
                return (x, y, z) -> Math.max(a.eval(x, y, z), b.eval(x, y, z));
            }
            case "minecraft:clamp": {
                Node input = child(object, "input");
                Node min = child(object, "min");
                Node max = child(object, "max");
                return (x, y, z) -> Mth.clamp(input.eval(x, y, z), min.eval(x, y, z), max.eval(x, y, z));
            }
            case "minecraft:lerp": {
                Node alpha = child(object, "alpha");
                Node first = child(object, "first");
                Node second = child(object, "second");
                return (x, y, z) -> Mth.lerp(alpha.eval(x, y, z), first.eval(x, y, z), second.eval(x, y, z));
            }
            case "minecraft:range_choice": {
                Node input = child(object, "input");
                Node min = child(object, "min_inclusive");
                Node max = child(object, "max_exclusive");
                Node inRange = child(object, "when_in_range");
                Node outOfRange = child(object, "when_out_of_range");
                return (x, y, z) -> {
                    double value = input.eval(x, y, z);
                    return value >= min.eval(x, y, z) && value < max.eval(x, y, z)
                            ? inRange.eval(x, y, z) : outOfRange.eval(x, y, z);
                };
            }
            case "minecraft:quarter_negative": {
                Node input = child(object, "input");
                return (x, y, z) -> quarterNegative(input.eval(x, y, z));
            }
            case "minecraft:half_negative": {
                Node input = child(object, "input");
                return (x, y, z) -> {
                    double value = input.eval(x, y, z);
                    return value > 0.0 ? value : value * 0.5;
                };
            }
            case "minecraft:abs": {
                Node input = child(object, "input");
                return (x, y, z) -> Math.abs(input.eval(x, y, z));
            }
            case "minecraft:square": {
                Node input = child(object, "input");
                return (x, y, z) -> {
                    double value = input.eval(x, y, z);
                    return value * value;
                };
            }
            case "minecraft:cube": {
                Node input = child(object, "input");
                return (x, y, z) -> {
                    double value = input.eval(x, y, z);
                    return value * value * value;
                };
            }
            case "minecraft:negate": {
                Node input = child(object, "input");
                return (x, y, z) -> -input.eval(x, y, z);
            }
            case "minecraft:squeeze": {
                Node input = child(object, "input");
                return (x, y, z) -> {
                    double value = Mth.clamp(input.eval(x, y, z), -1.0, 1.0);
                    return value / 2.0 - value * value * value / 24.0;
                };
            }
            case "minecraft:gradient": {
                String axis = object.get("axis").getAsString();
                Node fromValue = child(object, "from_value");
                Node toValue = child(object, "to_value");
                int from = object.get("from_coordinate").getAsInt();
                int to = object.get("to_coordinate").getAsInt();
                return (x, y, z) -> {
                    int coordinate = "x".equals(axis) ? x : "z".equals(axis) ? z : y;
                    double alpha = Mth.clamp(Mth.map(coordinate, from, to, 0.0, 1.0), 0.0, 1.0);
                    return Mth.lerp(alpha, fromValue.eval(x, y, z), toValue.eval(x, y, z));
                };
            }
            case "minecraft:noise": {
                String name = object.get("noise").getAsString();
                double xzScale = object.get("xz_scale").getAsDouble();
                double yScale = object.get("y_scale").getAsDouble();
                Node shiftX = object.has("shift_x") ? child(object, "shift_x") : null;
                Node shiftY = object.has("shift_y") ? child(object, "shift_y") : null;
                Node shiftZ = object.has("shift_z") ? child(object, "shift_z") : null;
                return (x, y, z) -> sample(name,
                        x * xzScale + (shiftX == null ? 0.0 : shiftX.eval(x, y, z)),
                        y * yScale + (shiftY == null ? 0.0 : shiftY.eval(x, y, z)),
                        z * xzScale + (shiftZ == null ? 0.0 : shiftZ.eval(x, y, z)));
            }
            case "minecraft:shift_a": {
                String name = object.get("noise").getAsString();
                return (x, y, z) -> sample(name, x / 4.0, 0.0, z / 4.0) * 4.0;
            }
            case "minecraft:shift_b": {
                String name = object.get("noise").getAsString();
                return (x, y, z) -> sample(name, z / 4.0, x / 4.0, 0.0) * 4.0;
            }
            case "minecraft:spline": {
                Node coordinate = child(object, "coordinate");
                JsonArray points = object.getAsJsonArray("points");
                double[] locations = new double[points.size()];
                double[] derivatives = new double[points.size()];
                Node[] values = new Node[points.size()];
                for (int i = 0; i < points.size(); i++) {
                    JsonObject point = points.get(i).getAsJsonObject();
                    locations[i] = point.get("location").getAsDouble();
                    derivatives[i] = point.has("derivative") ? point.get("derivative").getAsDouble() : 0.0;
                    values[i] = parse(point.get("value"));
                }
                return (x, y, z) -> spline(coordinate.eval(x, y, z), locations, derivatives,
                        values, x, y, z);
            }
            case "minecraft:interpolated": {
                int cellXZ = object.get("cell_size_xz").getAsInt();
                int cellY = object.get("cell_size_y").getAsInt();
                Node input = child(object, "input");
                return (x, y, z) -> interpolated(input, x, y, z, cellXZ, cellY);
            }
            case "minecraft:cache":
            case "minecraft:flat_cache": {
                Node input = child(object, "input");
                return (x, y, z) -> input.eval(x, y, z);
            }
            case "minecraft:blend_alpha":
                return (x, y, z) -> 1.0;
            case "minecraft:blend_offset":
                return (x, y, z) -> 0.0;
            case "minecraft:blend_density": {
                Node input = child(object, "input");
                return (x, y, z) -> input.eval(x, y, z);
            }
            case "minecraft:beardifier":
                return (x, y, z) -> 0.0;
            case "minecraft:interval_select": {
                JsonArray functionArray = object.getAsJsonArray("functions");
                JsonArray thresholdArray = object.getAsJsonArray("thresholds");
                Node[] functions = new Node[functionArray.size()];
                for (int i = 0; i < functions.length; i++) functions[i] = parse(functionArray.get(i));
                double[] thresholds = new double[thresholdArray.size()];
                for (int i = 0; i < thresholds.length; i++) thresholds[i] = thresholdArray.get(i).getAsDouble();
                Node input = child(object, "input");
                return (x, y, z) -> {
                    double value = input.eval(x, y, z);
                    int index = 0;
                    while (index < thresholds.length && value >= thresholds[index]) index++;
                    return functions[index].eval(x, y, z);
                };
            }
            case "minecraft:old_blended_noise": {
                double xzScale = object.get("xz_scale").getAsDouble();
                double yScale = object.get("y_scale").getAsDouble();
                double xzFactor = object.get("xz_factor").getAsDouble();
                double yFactor = object.get("y_factor").getAsDouble();
                double smear = object.get("smear_scale_multiplier").getAsDouble();
                BlendedNoise noise = legacyRandomSource
                        ? new BlendedNoise(new LegacyRandomSource(seed), xzScale, yScale, xzFactor, yFactor, smear)
                        : new BlendedNoise(splitter.fromHashOf("minecraft:terrain"), xzScale, yScale,
                                xzFactor, yFactor, smear);
                return (x, y, z) -> noise.compute(x, y, z);
            }
            case "minecraft:find_top_surface": {
                int cellHeight = object.get("cell_height").getAsInt();
                Node density = child(object, "density");
                Node lower = child(object, "lower_bound");
                Node upper = child(object, "upper_bound");
                return (x, y, z) -> {
                    double upperValue = upper.eval(x, y, z);
                    int start = (int) Math.floor(upperValue / cellHeight) * cellHeight;
                    int lowerValue = (int) lower.eval(x, y, z);
                    for (int candidate = start; candidate >= lowerValue; candidate -= cellHeight) {
                        if (density.eval(x, candidate, z) > 0.0) return candidate;
                    }
                    return lowerValue;
                };
            }
            default:
                throw new IllegalStateException("unsupported density node " + type);
        }
    }

    private Node child(JsonObject object, String name) {
        if (!object.has(name)) throw new IllegalStateException("missing " + name);
        return parse(object.get(name));
    }

    private double sample(String name, double x, double y, double z) {
        NoiseKey key = new NoiseKey(name, x, y, z);
        Double cached = noiseSamples.get(key);
        if (cached != null) return cached;
        double value = noise(name).getValue(x, y, z);
        if (noiseSamples.size() > 200_000) noiseSamples.clear();
        Double existing = noiseSamples.putIfAbsent(key, value);
        return existing != null ? existing : value;
    }

    private NormalNoise noise(String name) {
        NormalNoise cached = noises.get(name);
        if (cached != null) return cached;
        NoiseDef def = noiseDefs.get(name);
        if (def == null) throw new IllegalStateException("unknown noise " + name);
        NormalNoise created = NormalNoise.createFromRandom(splitter.fromHashOf(name),
                def.baseOctave, def.baseAmplitude, def.octaveCount, def.normalize, def.modifiers);
        NormalNoise existing = noises.putIfAbsent(name, created);
        return existing != null ? existing : created;
    }

    private static double quarterNegative(double value) {
        return value > 0.0 ? value : value * 0.25;
    }

    private static double spline(double x, double[] locations, double[] derivatives,
                                 Node[] values, int px, int py, int pz) {
        if (x <= locations[0]) {
            return values[0].eval(px, py, pz) + derivatives[0] * (x - locations[0]);
        }
        int last = locations.length - 1;
        if (x >= locations[last]) {
            return values[last].eval(px, py, pz) + derivatives[last] * (x - locations[last]);
        }
        int i = 0;
        while (i + 1 < locations.length && locations[i + 1] <= x) i++;
        double width = locations[i + 1] - locations[i];
        double t = (x - locations[i]) / width;
        double t2 = t * t;
        double t3 = t2 * t;
        double h00 = 2.0 * t3 - 3.0 * t2 + 1.0;
        double h10 = t3 - 2.0 * t2 + t;
        double h01 = -2.0 * t3 + 3.0 * t2;
        double h11 = t3 - t2;
        return h00 * values[i].eval(px, py, pz) + h10 * derivatives[i] * width
                + h01 * values[i + 1].eval(px, py, pz) + h11 * derivatives[i + 1] * width;
    }

    private static double interpolated(Node input, int x, int y, int z, int cellXZ, int cellY) {
        int x0 = Math.floorDiv(x, cellXZ) * cellXZ;
        int y0 = Math.floorDiv(y, cellY) * cellY;
        int z0 = Math.floorDiv(z, cellXZ) * cellXZ;
        int x1 = x0 + cellXZ;
        int y1 = y0 + cellY;
        int z1 = z0 + cellXZ;
        double fx = (double) (x - x0) / cellXZ;
        double fy = (double) (y - y0) / cellY;
        double fz = (double) (z - z0) / cellXZ;
        double c00 = Mth.lerp(fz, input.eval(x0, y0, z0), input.eval(x0, y0, z1));
        double c10 = Mth.lerp(fz, input.eval(x1, y0, z0), input.eval(x1, y0, z1));
        double c01 = Mth.lerp(fz, input.eval(x0, y1, z0), input.eval(x0, y1, z1));
        double c11 = Mth.lerp(fz, input.eval(x1, y1, z0), input.eval(x1, y1, z1));
        return Mth.lerp(fy, Mth.lerp(fx, c00, c10), Mth.lerp(fx, c01, c11));
    }

    private static double smooth(double value) {
        return value * value * (3.0 - 2.0 * value);
    }

    private interface Node {
        double eval(int x, int y, int z);
    }

    private final class MemoNode implements Node {
        private final Node inner;
        private final Map<Coord, Double> cache = new ConcurrentHashMap<>();

        MemoNode(Node inner) {
            this.inner = inner;
        }

        @Override
        public double eval(int x, int y, int z) {
            Coord key = new Coord(x, y, z);
            Double cached = cache.get(key);
            if (cached != null) return cached;
            double value = inner.eval(x, y, z);
            if (cache.size() > 8192) cache.clear();
            Double existing = cache.putIfAbsent(key, value);
            return existing != null ? existing : value;
        }
    }

    private static final class Coord {
        final int x;
        final int y;
        final int z;

        Coord(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Coord)) return false;
            Coord coord = (Coord) other;
            return x == coord.x && y == coord.y && z == coord.z;
        }

        @Override
        public int hashCode() {
            return (x * 31 + y) * 31 + z;
        }
    }

    private static final class NoiseKey {
        final String name;
        final double x;
        final double y;
        final double z;

        NoiseKey(String name, double x, double y, double z) {
            this.name = name;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof NoiseKey)) return false;
            NoiseKey key = (NoiseKey) other;
            return Double.compare(x, key.x) == 0 && Double.compare(y, key.y) == 0
                    && Double.compare(z, key.z) == 0 && name.equals(key.name);
        }

        @Override
        public int hashCode() {
            int result = name.hashCode();
            result = 31 * result + Double.hashCode(x);
            result = 31 * result + Double.hashCode(y);
            result = 31 * result + Double.hashCode(z);
            return result;
        }
    }

    private static final class NoiseDef {
        final int baseOctave;
        final int octaveCount;
        final double baseAmplitude;
        final boolean normalize;
        final double[] modifiers;

        NoiseDef(int baseOctave, int octaveCount, double baseAmplitude, boolean normalize, double[] modifiers) {
            this.baseOctave = baseOctave;
            this.octaveCount = octaveCount;
            this.baseAmplitude = baseAmplitude;
            this.normalize = normalize;
            this.modifiers = modifiers;
        }
    }
}
