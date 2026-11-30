package net.vibmc.world.gen.vanilla.feature;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.vibmc.world.gen.vanilla.VanillaResources;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** Loads configured-feature, placed-feature and biome feature-order data. */
public final class VanillaFeatureCatalog {
    /** One entry in a biome's {@code features} array, preserving step and order. */
    public static final class BiomeFeature {
        public final int step;
        public final int index;
        public final String id;
        BiomeFeature(int step, int index, String id) {
            this.step = step;
            this.index = index;
            this.id = id;
        }
    }

    private final List<PlacedFeature> features;
    private final Map<String, ConfiguredFeature> configured;
    private final Map<String, Set<String>> biomeFeatures;
    private final Map<String, List<BiomeFeature>> biomeOrder;

    private VanillaFeatureCatalog(List<PlacedFeature> features, Map<String, ConfiguredFeature> configured,
                                  Map<String, Set<String>> biomeFeatures,
                                  Map<String, List<BiomeFeature>> biomeOrder) {
        this.features = Collections.unmodifiableList(new ArrayList<PlacedFeature>(features));
        this.configured = Collections.unmodifiableMap(new LinkedHashMap<String, ConfiguredFeature>(configured));
        Map<String, Set<String>> copy = new LinkedHashMap<String, Set<String>>();
        for (Map.Entry<String, Set<String>> entry : biomeFeatures.entrySet()) {
            copy.put(entry.getKey(), Collections.unmodifiableSet(new LinkedHashSet<String>(entry.getValue())));
        }
        this.biomeFeatures = Collections.unmodifiableMap(copy);
        Map<String, List<BiomeFeature>> order = new LinkedHashMap<String, List<BiomeFeature>>();
        for (Map.Entry<String, List<BiomeFeature>> entry : biomeOrder.entrySet()) {
            order.put(entry.getKey(), Collections.unmodifiableList(new ArrayList<BiomeFeature>(entry.getValue())));
        }
        this.biomeOrder = Collections.unmodifiableMap(order);
    }

    public static VanillaFeatureCatalog empty() {
        return new VanillaFeatureCatalog(Collections.<PlacedFeature>emptyList(),
                Collections.<String, ConfiguredFeature>emptyMap(),
                Collections.<String, Set<String>>emptyMap(),
                Collections.<String, List<BiomeFeature>>emptyMap());
    }

    public List<PlacedFeature> features() { return features; }

    /** Ordered feature entries for a biome, or an empty list when no biome data is bundled. */
    public List<BiomeFeature> biomeOrder(String biome) {
        if (biome == null || biomeOrder.isEmpty()) return Collections.emptyList();
        List<BiomeFeature> result = biomeOrder.get(namespaced(biome));
        return result == null ? Collections.<BiomeFeature>emptyList() : result;
    }

    /**
     * Vanilla does not seed features with their index inside one biome. It builds a
     * global, topologically sorted feature list from every biome in the 3x3
     * decoration neighbourhood, then seeds with the feature's index inside its
     * generation step. This reproduces that index mapping.
     */
    public List<BiomeFeature> globalOrder(List<String> possibleBiomes) {
        final Map<String, Integer> featureIndex = new LinkedHashMap<String, Integer>();
        final Map<Node, Set<Node>> edges = new LinkedHashMap<Node, Set<Node>>();
        final Comparator<Node> comparator = new Comparator<Node>() {
            @Override
            public int compare(Node a, Node b) {
                if (a.step != b.step) return a.step < b.step ? -1 : 1;
                if (a.globalIndex != b.globalIndex) return a.globalIndex < b.globalIndex ? -1 : 1;
                return 0;
            }
        };
        for (String biome : possibleBiomes) {
            List<BiomeFeature> order = biomeOrder(biome);
            List<Node> biomeNodes = new ArrayList<Node>();
            for (BiomeFeature entry : order) {
                Integer index = featureIndex.get(entry.id);
                if (index == null) {
                    index = Integer.valueOf(featureIndex.size());
                    featureIndex.put(entry.id, index);
                }
                biomeNodes.add(new Node(index.intValue(), entry.step, entry.id));
            }
            for (Node node : biomeNodes) {
                if (!edges.containsKey(node)) edges.put(node, new LinkedHashSet<Node>());
            }
            for (int i = 0; i + 1 < biomeNodes.size(); i++) {
                edges.get(biomeNodes.get(i)).add(biomeNodes.get(i + 1));
            }
        }
        List<Node> roots = new ArrayList<Node>(edges.keySet());
        Collections.sort(roots, comparator);
        List<Node> sorted = new ArrayList<Node>();
        Set<Node> discovered = new HashSet<Node>();
        for (Node root : roots) visit(root, edges, discovered, sorted, comparator);
        Collections.reverse(sorted);
        List<BiomeFeature> result = new ArrayList<BiomeFeature>();
        Map<Integer, Integer> stepIndex = new HashMap<Integer, Integer>();
        for (Node node : sorted) {
            Integer next = stepIndex.get(Integer.valueOf(node.step));
            int index = next == null ? 0 : next.intValue();
            stepIndex.put(Integer.valueOf(node.step), Integer.valueOf(index + 1));
            result.add(new BiomeFeature(node.step, index, node.id));
        }
        return result;
    }

    private static void visit(Node node, Map<Node, Set<Node>> edges, Set<Node> discovered,
                              List<Node> output, Comparator<Node> comparator) {
        if (!discovered.add(node)) return;
        List<Node> children = new ArrayList<Node>(edges.get(node));
        Collections.sort(children, comparator);
        for (Node child : children) visit(child, edges, discovered, output, comparator);
        output.add(node);
    }

    private static final class Node {
        final int globalIndex;
        final int step;
        final String id;

        Node(int globalIndex, int step, String id) {
            this.globalIndex = globalIndex;
            this.step = step;
            this.id = id;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Node)) return false;
            Node node = (Node) other;
            return globalIndex == node.globalIndex && step == node.step;
        }

        @Override
        public int hashCode() {
            return globalIndex * 31 + step;
        }
    }

    public int indexOf(String placedFeatureId) {
        for (int i = 0; i < features.size(); i++) {
            if (features.get(i).id.equals(placedFeatureId)) return i;
        }
        return 0;
    }

    /** Resolves a configured feature by id, used for child features inside selectors. */
    public ConfiguredFeature configured(String id) {
        if (id == null) return null;
        String key = id.contains(":") ? id : "minecraft:" + id;
        return configured.get(key);
    }

    public PlacedFeature placed(String id) {
        if (id == null) return null;
        String key = id.contains(":") ? id : "minecraft:" + id;
        for (PlacedFeature feature : features) {
            if (feature.id.equals(key)) return feature;
        }
        return null;
    }

    public boolean hasBiomeFeatures() { return !biomeFeatures.isEmpty(); }

    /**
     * True when the biome JSON declares the feature. Packs without biome JSON
     * fall back to the placed-feature filters and return true.
     */
    public boolean allowsBiomeFeature(String biome, String placedFeatureId) {
        if (biomeFeatures.isEmpty() || biome == null || placedFeatureId == null) return true;
        Set<String> allowed = biomeFeatures.get(namespaced(biome));
        return allowed != null && allowed.contains(namespaced(placedFeatureId));
    }

    private static String namespaced(String id) {
        String value = id.trim().toLowerCase(Locale.ROOT);
        return value.contains(":") ? value : "minecraft:" + value;
    }

    public static VanillaFeatureCatalog load() {
        Map<String, ConfiguredFeature> configured = new LinkedHashMap<String, ConfiguredFeature>();
        String root = VanillaResources.DATA_ROOT + "worldgen";
        loadJsonResources(root + "/configured_feature", (id, json) -> {
            ConfiguredFeature feature = ConfiguredFeature.parse(id, json);
            if (feature != null) configured.put(id, feature);
        });
        loadJsonResources(root + "/feature", (id, json) -> {
            ConfiguredFeature feature = ConfiguredFeature.parse(id, json);
            if (feature != null) configured.put(id, feature);
        });
        Map<String, Set<String>> biomeFeatures = new LinkedHashMap<String, Set<String>>();
        Map<String, List<BiomeFeature>> biomeOrder = new LinkedHashMap<String, List<BiomeFeature>>();
        loadJsonResources(root + "/biome", (id, json) -> parseBiomeFeatures(id, json, biomeFeatures, biomeOrder));
        return loadPlaced(root, configured, biomeFeatures, biomeOrder);
    }

    public static VanillaFeatureCatalog load(Path root) {
        if (root == null || !Files.isDirectory(root)) return empty();
        Map<String, ConfiguredFeature> configured = new LinkedHashMap<String, ConfiguredFeature>();
        loadJson(root.resolve("data/minecraft/worldgen/configured_feature"), (id, json) -> {
            ConfiguredFeature feature = ConfiguredFeature.parse(id, json);
            if (feature != null) configured.put(id, feature);
        });
        loadJson(root.resolve("data/minecraft/worldgen/feature"), (id, json) -> {
            ConfiguredFeature feature = ConfiguredFeature.parse(id, json);
            if (feature != null) configured.put(id, feature);
        });
        Map<String, Set<String>> biomeFeatures = new LinkedHashMap<String, Set<String>>();
        Map<String, List<BiomeFeature>> biomeOrder = new LinkedHashMap<String, List<BiomeFeature>>();
        loadJson(root.resolve("data/minecraft/worldgen/biome"),
                (id, json) -> parseBiomeFeatures(id, json, biomeFeatures, biomeOrder));
        return loadPlaced(root.resolve("data/minecraft/worldgen"), configured, biomeFeatures, biomeOrder);
    }

    private static VanillaFeatureCatalog loadPlaced(Path root,
                                                     Map<String, ConfiguredFeature> configured,
                                                     Map<String, Set<String>> biomeFeatures,
                                                     Map<String, List<BiomeFeature>> biomeOrder) {
        List<PlacedFeature> placed = new ArrayList<PlacedFeature>();
        loadJson(root.resolve("placed_feature"), (id, json) -> {
            PlacedFeature feature = PlacedFeature.parse(id, json, configured);
            if (feature != null) placed.add(feature);
        });
        return new VanillaFeatureCatalog(placed, configured, biomeFeatures, biomeOrder);
    }

    private static VanillaFeatureCatalog loadPlaced(String root,
                                                     Map<String, ConfiguredFeature> configured,
                                                     Map<String, Set<String>> biomeFeatures,
                                                     Map<String, List<BiomeFeature>> biomeOrder) {
        List<PlacedFeature> placed = new ArrayList<PlacedFeature>();
        loadJsonResources(root + "/placed_feature", (id, json) -> {
            PlacedFeature feature = PlacedFeature.parse(id, json, configured);
            if (feature != null) placed.add(feature);
        });
        return new VanillaFeatureCatalog(placed, configured, biomeFeatures, biomeOrder);
    }

    private static void parseBiomeFeatures(String id, JsonObject json,
                                           Map<String, Set<String>> target,
                                           Map<String, List<BiomeFeature>> order) {
        JsonElement stages = json.get("features");
        if (stages == null || !stages.isJsonArray()) return;
        Set<String> ids = new LinkedHashSet<String>();
        List<BiomeFeature> ordered = new ArrayList<BiomeFeature>();
        for (int step = 0; step < stages.getAsJsonArray().size(); step++) {
            int index = 0;
            JsonElement stage = stages.getAsJsonArray().get(step);
            if (!stage.isJsonArray()) continue;
            for (JsonElement entry : stage.getAsJsonArray()) {
                if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) continue;
                String value = entry.getAsString().trim();
                if (value.isEmpty() || value.startsWith("#")) continue;
                String namespaced = namespaced(value);
                ids.add(namespaced);
                ordered.add(new BiomeFeature(step, index++, namespaced));
            }
        }
        target.put(id, ids);
        order.put(id, ordered);
    }

    private static void loadJsonResources(String directory, Consumer consumer) {
        for (VanillaResources.Resource resource : VanillaResources.list(directory, ".json")) {
            try (Reader reader = new InputStreamReader(resource.url.openStream(), StandardCharsets.UTF_8)) {
                JsonElement element = JsonParser.parseReader(reader);
                if (element.isJsonObject()) consumer.accept(resource.id, element.getAsJsonObject());
            } catch (Exception ignored) {
                // Missing or malformed feature data degrades to fewer features, never a crash.
            }
        }
    }

    private interface Consumer { void accept(String id, JsonObject json); }

    private static void loadJson(Path directory, Consumer consumer) {
        if (!Files.isDirectory(directory)) return;
        List<Path> files = new ArrayList<Path>();
        try (Stream<Path> stream = Files.walk(directory)) {
            for (Path path : (Iterable<Path>) stream.filter(Files::isRegularFile)::iterator) {
                if (path.getFileName().toString().endsWith(".json")) files.add(path);
            }
        } catch (Exception ignored) {
            return;
        }
        Collections.sort(files);
        for (Path file : files) {
            String relative = directory.relativize(file).toString().replace('\\', '/');
            String id = "minecraft:" + relative.substring(0, relative.length() - ".json".length());
            try (Reader reader = new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8)) {
                JsonElement element = JsonParser.parseReader(reader);
                if (element.isJsonObject()) consumer.accept(id, element.getAsJsonObject());
            } catch (Exception ignored) {
                // Missing or malformed feature data degrades to fewer features, never a crash.
            }
        }
    }
}
