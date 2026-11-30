package net.vibmc.world.gen.vanilla;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Multi-noise biome resolver for the vanilla 26.3 Overworld.
 *
 * <p>Six climate values come from the density-function graph; a nearest-hypercube
 * search against the vanilla parameter table then picks the biome. Values are
 * quantised to 1/10000, matching Climate.quantizeCoord.</p>
 */
public final class VanillaBiomeSource {
    private static final String[] CLIMATE_FUNCTIONS = {
            "minecraft:overworld/temperature",
            "minecraft:overworld/vegetation",
            "minecraft:overworld/continents",
            "minecraft:overworld/erosion",
            "minecraft:overworld/depth",
            "minecraft:overworld/ridges"
    };

    private final VanillaDensity density;
    private final List<Entry> entries = new ArrayList<>();

    public VanillaBiomeSource(long seed) {
        this(new VanillaDensity(seed));
    }

    /** Shares an existing density graph so biome lookups reuse its noise caches. */
    public VanillaBiomeSource(VanillaDensity density) {
        if (density == null) throw new IllegalArgumentException("density is required");
        this.density = density;
        load();
    }

    private void load() {
        try (InputStream in = getClass().getClassLoader()
                .getResourceAsStream("vanilla/biome_parameters/overworld.json")) {
            if (in == null) throw new IllegalStateException("vanilla biome parameter table missing");
            JsonArray biomes = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("biomes");
            for (JsonElement element : biomes) {
                JsonObject object = element.getAsJsonObject();
                JsonObject parameters = object.getAsJsonObject("parameters");
                long[][] bounds = {
                        bounds(parameters.get("temperature")),
                        bounds(parameters.get("humidity")),
                        bounds(parameters.get("continentalness")),
                        bounds(parameters.get("erosion")),
                        bounds(parameters.get("depth")),
                        bounds(parameters.get("weirdness"))
                };
                entries.add(new Entry(object.get("biome").getAsString(), bounds,
                        quantize(parameters.get("offset").getAsDouble())));
            }
        } catch (Exception e) {
            throw new IllegalStateException("failed to load vanilla biome parameters", e);
        }
    }

    private static long quantize(double value) {
        return (long) (value * 10000.0);
    }

    /** Parameter ranges are either two-element arrays or a single point. */
    private static long[] bounds(JsonElement element) {
        if (!element.isJsonArray()) {
            long point = quantize(element.getAsDouble());
            return new long[]{point, point};
        }
        JsonArray array = element.getAsJsonArray();
        return new long[]{quantize(array.get(0).getAsDouble()), quantize(array.get(1).getAsDouble())};
    }

    private static long distance(long target, long[] bounds) {
        if (target < bounds[0]) return bounds[0] - target;
        if (target > bounds[1]) return target - bounds[1];
        return 0;
    }

    /** Resolve the biome at a quart-cell origin and its surface Y coordinate. */
    public String nameAt(int x, int y, int z) {
        long[] target = new long[6];
        for (int i = 0; i < 6; i++) {
            target[i] = quantize(density.compute(CLIMATE_FUNCTIONS[i], x, y, z));
        }
        String best = "minecraft:plains";
        long bestFitness = Long.MAX_VALUE;
        for (Entry entry : entries) {
            long fitness = entry.offset * entry.offset;
            for (int i = 0; i < 6; i++) {
                long delta = distance(target[i], entry.bounds[i]);
                fitness += delta * delta;
            }
            if (fitness < bestFitness) {
                bestFitness = fitness;
                best = entry.name;
            }
        }
        return best;
    }

    private static final class Entry {
        private final String name;
        private final long[][] bounds;
        private final long offset;

        private Entry(String name, long[][] bounds, long offset) {
            this.name = name;
            this.bounds = bounds;
            this.offset = offset;
        }
    }
}
