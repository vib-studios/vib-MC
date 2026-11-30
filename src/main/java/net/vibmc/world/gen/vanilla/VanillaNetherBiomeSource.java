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
import java.util.Map;

/**
 * Resolves nether biomes from the vendored climate table and the two nether climate noises.
 *
 * <p>The nether router in noise_settings/nether.json samples temperature and vegetation with
 * {@code xz_scale = 0.25} and {@code y_scale = 0}. Remaining climate dimensions are fixed at
 * zero in biome_parameters/nether.json, so they can be ignored when finding the nearest
 * climate vector.</p>
 */
public final class VanillaNetherBiomeSource {
    private static final String[] PARAMETERS = {"temperature", "vegetation"};
    private static final String[] NOISES = {
            "minecraft:nether/temperature", "minecraft:nether/vegetation"
    };
    private static final double XZ_SCALE = 0.25;
    private static final double Y = 0.0;
    private static final String DEFAULT_BIOME = "minecraft:nether_wastes";

    private final VanillaDensity density;
    private final List<Entry> entries = new ArrayList<>();

    public VanillaNetherBiomeSource(long seed) {
        this(new VanillaDensity(seed, true));
    }

    /** Shares an existing density graph so biome lookups reuse its noise caches. */
    public VanillaNetherBiomeSource(VanillaDensity density) {
        if (density == null) throw new IllegalArgumentException("density is required");
        this.density = density;
        load();
    }

    private void load() {
        String path = "vanilla/biome_parameters/nether.json";
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            if (in == null) throw new IllegalStateException("nether biome parameter table missing");
            JsonObject table = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            for (Map.Entry<String, JsonElement> row : table.entrySet()) {
                JsonObject parameters = row.getValue().getAsJsonObject();
                long[][] bounds = new long[PARAMETERS.length][2];
                for (int i = 0; i < PARAMETERS.length; i++) {
                    bounds[i] = bounds(parameters.get(PARAMETERS[i]));
                }
                long offset = parameters.has("offset") ? quantize(parameters.get("offset").getAsDouble()) : 0L;
                entries.add(new Entry(row.getKey(), bounds, offset));
            }
        } catch (Exception e) {
            throw new IllegalStateException("failed to load nether biome parameters", e);
        }
        if (entries.isEmpty()) throw new IllegalStateException("nether biome parameter table is empty");
    }

    private static long quantize(double value) {
        return (long) (value * 10000.0);
    }

    /** Parameter ranges are either two-element arrays or a single point. */
    private static long[] bounds(JsonElement element) {
        if (element == null) return new long[]{0L, 0L};
        if (!element.isJsonArray()) {
            long point = quantize(element.getAsDouble());
            return new long[]{point, point};
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() == 0) return new long[]{0L, 0L};
        return new long[]{quantize(array.get(0).getAsDouble()), quantize(array.get(1).getAsDouble())};
    }

    private static long distance(long target, long[] bounds) {
        if (target < bounds[0]) return bounds[0] - target;
        if (target > bounds[1]) return target - bounds[1];
        return 0L;
    }

    /** Resolves the biome name for a column, using the nether climate at y=0. */
    public String nameAt(int x, int z) {
        long[] target = new long[PARAMETERS.length];
        for (int i = 0; i < PARAMETERS.length; i++) {
            target[i] = quantize(density.noiseAt(NOISES[i], x * XZ_SCALE, Y, z * XZ_SCALE));
        }
        String best = DEFAULT_BIOME;
        long bestFitness = Long.MAX_VALUE;
        for (Entry entry : entries) {
            long fitness = entry.offset * entry.offset;
            for (int i = 0; i < PARAMETERS.length; i++) {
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
