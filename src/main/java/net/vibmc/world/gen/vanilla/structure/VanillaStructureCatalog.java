package net.vibmc.world.gen.vanilla.structure;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.vibmc.world.gen.vanilla.VanillaResources;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Reads structure/structure_set/template_pool/processor_list JSON and structure NBT from the
 * vendored vanilla datapack on the runtime classpath. Missing resources yield an empty catalog.
 */
public final class VanillaStructureCatalog {
    public static final class StructureDefinition {
        public final String id;
        public final String type;
        public final String startPool;
        public final Set<String> biomes;
        StructureDefinition(String id, String type, String startPool, Set<String> biomes) {
            this.id = id; this.type = type; this.startPool = startPool;
            this.biomes = Collections.unmodifiableSet(new LinkedHashSet<>(biomes));
        }
    }

    public static final class StructureEntry {
        public final String structure;
        public final int weight;
        StructureEntry(String structure, int weight) { this.structure = structure; this.weight = weight; }
    }

    public static final class Placement {
        public final String type;
        public final String spreadType;
        public final int salt, spacing, separation, offsetX, offsetZ;
        Placement(String type, String spreadType, int salt, int spacing, int separation,
                  int offsetX, int offsetZ) {
            this.type = type;
            this.spreadType = spreadType == null || spreadType.isEmpty() ? "linear" : spreadType;
            this.salt = salt; this.spacing = spacing;
            this.separation = separation; this.offsetX = offsetX; this.offsetZ = offsetZ;
        }
        public boolean triangularSpread() {
            return "triangular".equalsIgnoreCase(spreadType) || spreadType.endsWith(":triangular");
        }
        public boolean randomSpread() {
            return "minecraft:random_spread".equals(type) || "random_spread".equals(type);
        }
    }

    public static final class StructureSet {
        public final String id;
        public final List<StructureEntry> structures;
        public final Placement placement;
        StructureSet(String id, List<StructureEntry> structures, Placement placement) {
            this.id = id;
            this.structures = Collections.unmodifiableList(new ArrayList<>(structures));
            this.placement = placement;
        }
    }

    public static final class PoolEntry {
        public final int weight;
        public final String element;
        public final String processors;
        PoolEntry(int weight, String element, String processors) {
            this.weight = weight; this.element = element; this.processors = processors;
        }
    }

    public static final class TemplatePool {
        public final String id;
        public final String fallback;
        public final List<PoolEntry> entries;
        TemplatePool(String id, String fallback, List<PoolEntry> entries) {
            this.id = id; this.fallback = fallback;
            this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
        }
    }

    private final Map<String, StructureDefinition> structures;
    private final Map<String, StructureSet> sets;
    private final Map<String, TemplatePool> pools;
    private final Map<String, List<StructureProcessor.Processor>> processorLists;
    private final Map<String, StructureNbt> nbt;

    private VanillaStructureCatalog(Map<String, StructureDefinition> structures,
                                    Map<String, StructureSet> sets,
                                    Map<String, TemplatePool> pools,
                                    Map<String, List<StructureProcessor.Processor>> processorLists,
                                    Map<String, StructureNbt> nbt) {
        this.structures = Collections.unmodifiableMap(new LinkedHashMap<>(structures));
        this.sets = Collections.unmodifiableMap(new LinkedHashMap<>(sets));
        this.pools = Collections.unmodifiableMap(new LinkedHashMap<>(pools));
        this.processorLists = Collections.unmodifiableMap(new LinkedHashMap<>(processorLists));
        this.nbt = Collections.unmodifiableMap(new LinkedHashMap<>(nbt));
    }

    public static VanillaStructureCatalog empty() {
        return new VanillaStructureCatalog(Collections.<String, StructureDefinition>emptyMap(),
                Collections.<String, StructureSet>emptyMap(), Collections.<String, TemplatePool>emptyMap(),
                Collections.<String, List<StructureProcessor.Processor>>emptyMap(),
                Collections.<String, StructureNbt>emptyMap());
    }

    public Map<String, StructureDefinition> structures() { return structures; }
    public Map<String, StructureSet> sets() { return sets; }
    public Map<String, TemplatePool> pools() { return pools; }
    public Map<String, List<StructureProcessor.Processor>> processorLists() { return processorLists; }
    public Map<String, StructureNbt> nbt() { return nbt; }

    /** Loads the vendored vanilla datapack from the runtime classpath. */
    public static VanillaStructureCatalog load() {
        Map<String, StructureDefinition> structures = new LinkedHashMap<String, StructureDefinition>();
        Map<String, StructureSet> sets = new LinkedHashMap<String, StructureSet>();
        Map<String, TemplatePool> pools = new LinkedHashMap<String, TemplatePool>();
        Map<String, List<StructureProcessor.Processor>> processors =
                new LinkedHashMap<String, List<StructureProcessor.Processor>>();
        Map<String, StructureNbt> nbt = new LinkedHashMap<String, StructureNbt>();

        String root = VanillaResources.DATA_ROOT + "worldgen/";
        loadJsonResources(root + "structure", ".json", (id, json) ->
                structures.put(id, parseStructure(id, json)));
        loadJsonResources(root + "structure_set", ".json", (id, json) ->
                sets.put(id, parseSet(id, json)));
        loadJsonResources(root + "template_pool", ".json", (id, json) ->
                pools.put(id, parsePool(id, json)));
        loadJsonResources(root + "processor_list", ".json", (id, json) ->
                processors.put(id, StructureProcessor.parse(json)));
        loadNbtResources(VanillaResources.DATA_ROOT + "structure", nbt);

        return new VanillaStructureCatalog(structures, sets, pools, processors, nbt);
    }

    /** Directory loader kept for synthetic test fixtures; production always uses {@link #load()}. */
    public static VanillaStructureCatalog load(Path root) {
        Map<String, StructureDefinition> structures = new LinkedHashMap<>();
        Map<String, StructureSet> sets = new LinkedHashMap<>();
        Map<String, TemplatePool> pools = new LinkedHashMap<>();
        Map<String, List<StructureProcessor.Processor>> processors = new LinkedHashMap<>();
        Map<String, StructureNbt> nbt = new LinkedHashMap<>();
        if (root == null || !Files.isDirectory(root)) return empty();
        try {
            loadJsonDirectory(root.resolve("data/minecraft/worldgen/structure"), ".json", (id, json) ->
                    structures.put(id, parseStructure(id, json)));
            loadJsonDirectory(root.resolve("data/minecraft/worldgen/structure_set"), ".json", (id, json) ->
                    sets.put(id, parseSet(id, json)));
            loadJsonDirectory(root.resolve("data/minecraft/worldgen/template_pool"), ".json", (id, json) ->
                    pools.put(id, parsePool(id, json)));
            loadJsonDirectory(root.resolve("data/minecraft/worldgen/processor_list"), ".json", (id, json) ->
                    processors.put(id, StructureProcessor.parse(json)));
            loadNbtDirectory(root.resolve("data/minecraft/structure"), nbt);
        } catch (RuntimeException ignored) {
            // A single malformed file must never stop server startup; individual files are
            // skipped in their own try/catch blocks below as well.
        }
        return new VanillaStructureCatalog(structures, sets, pools, processors, nbt);
    }

    private static void loadJsonResources(String directory, String suffix, JsonConsumer consumer) {
        for (VanillaResources.Resource resource : VanillaResources.list(directory, suffix)) {
            try (Reader reader = new InputStreamReader(resource.url.openStream(), StandardCharsets.UTF_8)) {
                JsonElement parsed = JsonParser.parseReader(reader);
                if (parsed.isJsonObject()) consumer.accept(resource.id, parsed.getAsJsonObject());
            } catch (Exception ignored) {
                // Skip this file; the rest of the datapack is still usable.
            }
        }
    }

    private static void loadNbtResources(String directory, Map<String, StructureNbt> target) {
        for (VanillaResources.Resource resource : VanillaResources.list(directory, ".nbt")) {
            try {
                target.put(resource.id, StructureNbt.read(resource.url, resource.id));
            } catch (Exception ignored) {
                // Skip invalid templates; an unavailable structure degrades to no structure.
            }
        }
    }

    private interface JsonConsumer { void accept(String id, JsonObject json) throws IOException; }

    private static void loadJsonDirectory(Path directory, String suffix, JsonConsumer consumer) {
        if (!Files.isDirectory(directory)) return;
        List<Path> files = listFiles(directory, suffix);
        for (Path file : files) {
            String id = resourceId(directory, file, suffix);
            try (Reader reader = new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8)) {
                JsonElement parsed = JsonParser.parseReader(reader);
                if (parsed.isJsonObject()) consumer.accept(id, parsed.getAsJsonObject());
            } catch (Exception ignored) {
                // Skip this file; the rest of the datapack is still usable.
            }
        }
    }

    private static void loadNbtDirectory(Path directory, Map<String, StructureNbt> target) {
        if (!Files.isDirectory(directory)) return;
        for (Path file : listFiles(directory, ".nbt")) {
            String id = resourceId(directory, file, ".nbt");
            try {
                target.put(id, StructureNbt.read(file, id));
            } catch (Exception ignored) {
                // Skip invalid templates; an unavailable structure degrades to no structure.
            }
        }
    }

    private static List<Path> listFiles(Path directory, String suffix) {
        List<Path> files = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(directory)) {
            for (Path path : (Iterable<Path>) stream.filter(Files::isRegularFile)::iterator) {
                if (path.getFileName().toString().endsWith(suffix)) files.add(path);
            }
        } catch (IOException ignored) {
            return Collections.emptyList();
        }
        Collections.sort(files);
        return files;
    }

    private static String resourceId(Path root, Path file, String suffix) {
        String relative = root.relativize(file).toString().replace('\\', '/');
        relative = relative.substring(0, relative.length() - suffix.length());
        return "minecraft:" + relative;
    }

    private static StructureDefinition parseStructure(String id, JsonObject json) {
        String type = string(json, "type", "");
        JsonElement pool = json.get("start_pool");
        String startPool = "";
        if (pool != null && pool.isJsonObject()) {
            JsonObject object = pool.getAsJsonObject();
            startPool = string(object, "element", string(object, "name", ""));
        } else if (pool != null && pool.isJsonPrimitive()) {
            startPool = pool.getAsString();
        }
        Set<String> biomes = stringSet(json.get("biomes"));
        if (biomes.isEmpty()) biomes = stringSet(object(json, "biome").get("biomes"));
        return new StructureDefinition(id, type, startPool.isEmpty() ? "" : normalize(startPool), biomes);
    }

    private static StructureSet parseSet(String id, JsonObject json) {
        List<StructureEntry> structures = new ArrayList<>();
        JsonArray array = array(json, "structures");
        for (JsonElement element : array) {
            if (!element.isJsonObject()) continue;
            JsonObject entry = element.getAsJsonObject();
            String structure = string(entry, "structure", string(entry, "element", ""));
            if (structure.isEmpty()) continue;
            structures.add(new StructureEntry(normalize(structure), integer(entry, "weight", 1)));
        }
        JsonObject placementJson = object(json, "placement");
        String type = string(placementJson, "type", "");
        int salt = integer(placementJson, "salt", 0);
        int spacing = integer(placementJson, "spacing", 0);
        int separation = integer(placementJson, "separation", spacing);
        int offsetX = integer(placementJson, "offset", 0, 0);
        int offsetZ = integer(placementJson, "offset", 1, 0);
        String spreadType = string(placementJson, "spread_type", string(placementJson, "spreadType", "linear"));
        return new StructureSet(id, structures,
                new Placement(type, spreadType, salt, spacing, separation, offsetX, offsetZ));
    }

    private static TemplatePool parsePool(String id, JsonObject json) {
        List<PoolEntry> entries = new ArrayList<>();
        for (JsonElement element : array(json, "elements")) {
            if (!element.isJsonObject()) continue;
            JsonObject entry = element.getAsJsonObject();
            JsonElement nested = entry.get("element");
            if (nested != null && nested.isJsonObject()) {
                JsonObject inner = nested.getAsJsonObject();
                String elementId = string(inner, "element", string(inner, "name", ""));
                if (elementId.isEmpty()) continue;
                entries.add(new PoolEntry(integer(entry, "weight", integer(inner, "weight", 1)),
                        normalize(elementId), normalizeOptional(string(inner, "processors", ""))));
                continue;
            }
            String elementId = string(entry, "element", string(entry, "structure", ""));
            if (elementId.isEmpty()) continue;
            // Tag-backed pool elements are not resolvable without Mojang tag JSON.
            if (elementId.startsWith("#")) continue;
            entries.add(new PoolEntry(integer(entry, "weight", 1), normalize(elementId),
                    normalizeOptional(string(entry, "processors", ""))));
        }
        return new TemplatePool(id, normalizeOptional(string(json, "fallback", "")), entries);
    }

    private static String normalizeOptional(String id) {
        return id.isEmpty() ? "" : normalize(id);
    }

    private static String normalize(String id) {
        return id.indexOf(':') >= 0 ? id : "minecraft:" + id;
    }

    private static JsonObject object(JsonObject parent, String key) {
        JsonElement element = parent.get(key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
    }

    private static JsonArray array(JsonObject parent, String key) {
        JsonElement element = parent.get(key);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }

    private static String string(JsonObject parent, String key, String fallback) {
        JsonElement element = parent.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : fallback;
    }

    private static int integer(JsonObject parent, String key, int fallback) {
        JsonElement element = parent.get(key);
        try {
            return element != null && element.isJsonPrimitive() ? element.getAsInt() : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static int integer(JsonObject parent, String key, int index, int fallback) {
        JsonElement element = parent.get(key);
        if (element == null || !element.isJsonArray()) return fallback;
        JsonArray array = element.getAsJsonArray();
        if (index < 0 || index >= array.size()) return fallback;
        try {
            return array.get(index).getAsInt();
        } catch (NumberFormatException | UnsupportedOperationException ignored) {
            return fallback;
        }
    }

    private static Set<String> stringSet(JsonElement element) {
        Set<String> values = new LinkedHashSet<>();
        if (element == null) return values;
        if (element.isJsonPrimitive()) values.add(normalize(element.getAsString()));
        else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                if (child.isJsonPrimitive()) values.add(normalize(child.getAsString()));
            }
        }
        return values;
    }

    /** Coarse biome-tag support; the server does not bundle Mojang tag JSON. */
    public static boolean biomeMatches(Collection<String> tags, String biome) {
        if (tags == null || tags.isEmpty()) return true;
        String normalized = biome == null ? "minecraft:plains" : biome.toLowerCase(Locale.ROOT);
        if (!normalized.contains(":")) normalized = "minecraft:" + normalized;
        for (String tag : tags) {
            String value = tag.toLowerCase(Locale.ROOT);
            if (value.equals(normalized) || (value.indexOf(':') < 0 && normalized.endsWith(":" + value))) return true;
            String bare = value.startsWith("#") ? value.substring(1) : value;
            int colon = bare.indexOf(':');
            if (colon >= 0) bare = bare.substring(colon + 1);
            if (matchesBuiltinTag(bare, normalized)) return true;
        }
        return false;
    }

    private static boolean matchesBuiltinTag(String tag, String biome) {
        String name = biome.startsWith("minecraft:") ? biome.substring("minecraft:".length()) : biome;
        switch (tag) {
            case "is_overworld": return !name.startsWith("nether") && !name.endsWith("end")
                    && !name.contains("the_end") && !name.equals("the_void");
            case "is_nether": return name.startsWith("nether") || name.equals("warped_forest")
                    || name.equals("crimson_forest") || name.equals("soul_sand_valley")
                    || name.equals("basalt_deltas");
            case "is_end": return name.contains("end") || name.equals("the_void");
            case "is_forest": return name.contains("forest") || name.contains("grove") || name.contains("woods");
            case "is_jungle": return name.contains("jungle");
            case "is_desert": return name.contains("desert") || name.contains("badlands");
            case "is_savanna": return name.contains("savanna");
            case "is_taiga": return name.contains("taiga") || name.contains("grove");
            case "is_ocean": return name.contains("ocean");
            case "is_river": return name.contains("river");
            case "is_beach": return name.contains("beach");
            case "is_cold": return name.contains("snow") || name.contains("frozen") || name.contains("ice")
                    || name.contains("taiga") || name.contains("grove");
            case "is_hot": return name.contains("desert") || name.contains("jungle") || name.contains("savanna");
            default: return false;
        }
    }
}
