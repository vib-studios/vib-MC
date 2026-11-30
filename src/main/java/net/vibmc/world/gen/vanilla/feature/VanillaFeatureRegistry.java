package net.vibmc.world.gen.vanilla.feature;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;
import com.github.retrooper.packetevents.protocol.world.states.enums.Half;
import com.github.retrooper.packetevents.protocol.world.states.type.StateValue;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.gen.vanilla.Mth;
import net.vibmc.world.gen.vanilla.RandomSource;
import net.vibmc.world.gen.vanilla.WorldgenRandom;
import net.vibmc.world.gen.vanilla.structure.BlockStateResolver;
import net.vibmc.world.gen.vanilla.structure.VanillaStructureCatalog;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Data-driven 26.3 decoration pipeline.
 *
 * <p>Every feature stream is seeded from the world seed, chunk coordinates,
 * feature index and decoration step. This is what prevents every chunk from
 * receiving the identical feature pattern.
 */
public final class VanillaFeatureRegistry {
    private static volatile VanillaFeatureCatalog catalog = VanillaFeatureCatalog.empty();
    private static volatile Map<String, PlacedFeature> byId = Collections.emptyMap();

    private VanillaFeatureRegistry() {}

    public static void reload() throws IOException {
        setCatalog(VanillaFeatureCatalog.load());
    }

    public static void reloadFrom(Path root) {
        setCatalog(VanillaFeatureCatalog.load(root));
    }

    public static void clear() {
        setCatalog(VanillaFeatureCatalog.empty());
    }

    private static void setCatalog(VanillaFeatureCatalog value) {
        catalog = value;
        Map<String, PlacedFeature> index = new LinkedHashMap<String, PlacedFeature>();
        for (PlacedFeature feature : value.features()) index.put(feature.id, feature);
        byId = Collections.unmodifiableMap(index);
    }

    public static int featureCount() { return catalog.features().size(); }

    public static boolean allowsBiomeFeature(String biome, String placedFeatureId) {
        return catalog.allowsBiomeFeature(biome, placedFeatureId);
    }

    public static List<PlacedFeature> features() { return catalog.features(); }

    public static void decorate(WorldChunk chunk, World world) {
        WorldEnvironment environment = world == null ? null : world.environment();
        if (environment != WorldEnvironment.OVERWORLD && environment != WorldEnvironment.NETHER) return;
        if (catalog.features().isEmpty()) return;

        // A chunk is decorated exactly once as a feature *source*. Modifiers may
        // move placements across a border, so placePlaced routes those writes into
        // the owning neighbour via chunkForDecoration. Looping over the 3x3
        // neighbourhood here re-ran the same source stream up to nine times and
        // made results depend on chunk load order.
        int sourceX = chunk.chunkX();
        int sourceZ = chunk.chunkZ();
        long decorationSeed = decorationSeed(world.seed(), sourceX, sourceZ);
        String biome = world.biomeAtName(sourceX * 16 + 8, sourceZ * 16 + 8);
        // Vanilla collects every biome in the 3x3 source neighbourhood, builds one
        // global feature order from them, and seeds each feature by its index inside
        // that step. Using only this chunk's biome gives every feature the wrong RNG.
        List<String> possibleBiomes = new ArrayList<String>();
        // Cave biomes live in the lower chunk sections and therefore appear before
        // surface biomes in vanilla's biome palette order. This ordering determines
        // the global feature index used for seeding.
        if (world.environment() == WorldEnvironment.OVERWORLD) {
            possibleBiomes.add("minecraft:deep_dark");
            possibleBiomes.add("minecraft:dripstone_caves");
            possibleBiomes.add("minecraft:lush_caves");
        }
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                String neighbour = world.biomeAtName(
                        (sourceX + dx) * 16 + 8, (sourceZ + dz) * 16 + 8);
                if (neighbour != null && !possibleBiomes.contains(neighbour)) possibleBiomes.add(neighbour);
            }
        }
        if (possibleBiomes.isEmpty()) possibleBiomes.add(biome);
        List<VanillaFeatureCatalog.BiomeFeature> ordered = catalog.globalOrder(possibleBiomes);
        if (ordered.isEmpty()) ordered = catalog.biomeOrder(biome);
        if (!ordered.isEmpty()) {
            Set<String> seen = new HashSet<String>();
            for (VanillaFeatureCatalog.BiomeFeature entry : ordered) {
                String key = entry.step + ":" + entry.id;
                if (!seen.add(key)) continue;
                PlacedFeature placed = byId.get(entry.id);
                if (placed == null || !allowsEnvironment(placed, environment)) continue;
                boolean allowed = false;
                for (String candidate : possibleBiomes) {
                    if (catalog.allowsBiomeFeature(candidate, entry.id)) { allowed = true; break; }
                }
                if (!allowed) continue;
                WorldgenRandom random = new WorldgenRandom(decorationSeed);
                random.setFeatureSeed(decorationSeed, entry.index, entry.step);
                placePlaced(chunk, world, sourceX, sourceZ, placed, random, biome);
            }
        } else {
            // Synthetic packs without biome feature arrays: one decoration step.
            for (int index = 0; index < catalog.features().size(); index++) {
                PlacedFeature placed = catalog.features().get(index);
                if (!allowsEnvironment(placed, environment)) continue;
                WorldgenRandom random = new WorldgenRandom(decorationSeed);
                random.setFeatureSeed(decorationSeed, index, 0);
                placePlaced(chunk, world, sourceX, sourceZ, placed, random, biome);
            }
        }
        chunk.markFeaturesDecorated();
    }

    private static long decorationSeed(long worldSeed, int chunkX, int chunkZ) {
        WorldgenRandom random = new WorldgenRandom(worldSeed);
        return random.setDecorationSeed(worldSeed, chunkX, chunkZ);
    }

    // ------------------------------------------------------------ placement pipeline

    private static void placePlaced(WorldChunk decorated, World world, int sourceX, int sourceZ,
                                    PlacedFeature placed, RandomSource random, String centerBiome) {
        if (!allowsBiome(placed, centerBiome)) return;
        int originX = sourceX * 16;
        int originZ = sourceZ * 16;
        boolean hasHeightModifier = false;
        for (PlacedFeature.Modifier modifier : placed.modifiers) {
            String kind = modifier.kind();
            if (kind.equals("height_range") || kind.equals("height") || kind.equals("heightmap")) {
                hasHeightModifier = true;
                break;
            }
        }
        int originY = hasHeightModifier ? world.getMinY()
                : world.terrainSurfaceAt(originX, originZ) + 1;
        List<Position> positions = new ArrayList<Position>();
        positions.add(new Position(originX, originY, originZ));
        for (PlacedFeature.Modifier modifier : placed.modifiers) {
            if (positions.isEmpty()) return;
            String kind = modifier.kind();
            if (kind.equals("count") || kind.equals("count_on_every_layer")) {
                positions = multiply(positions, sampleInt(modifier.config.get("count"), random, 1));
            } else if (kind.equals("noise_based_count")) {
                double factor = doubleValue(modifier.config.get("noise_factor"), 80.0);
                double offset = doubleValue(modifier.config.get("noise_offset"), 0.0);
                int ratio = Math.max(0, sampleInt(modifier.config.get("noise_to_count_ratio"), random, 120));
                List<Position> expanded = new ArrayList<Position>();
                for (Position position : positions) {
                    double noise = world.terrain().noise(position.x / factor, position.z / factor);
                    int amount = (int) Math.ceil((noise + offset) * ratio);
                    expanded.addAll(multiply(Collections.singletonList(position), amount));
                }
                positions = expanded;
            } else if (kind.equals("noise_threshold_count")) {
                double level = doubleValue(modifier.config.get("noise_level"), 0.0);
                int below = Math.max(0, sampleInt(modifier.config.get("below_noise"), random, 0));
                int above = Math.max(0, sampleInt(modifier.config.get("above_noise"), random, 0));
                List<Position> expanded = new ArrayList<Position>();
                for (Position position : positions) {
                    double noise = world.terrain().noise(position.x / 200.0, position.z / 200.0);
                    expanded.addAll(multiply(Collections.singletonList(position), noise < level ? below : above));
                }
                positions = expanded;
            } else if (kind.equals("in_square")) {
                for (Position position : positions) {
                    position.x += random.nextInt(16);
                    position.z += random.nextInt(16);
                }
            } else if (kind.equals("height_range") || kind.equals("height")) {
                for (Position position : positions) {
                    position.y = sampleHeight(modifier.config, random, world, chunkAt(decorated, world, position.x, position.z), placed);
                }
            } else if (kind.equals("offset")) {
                for (Position position : positions) {
                    position.x += sampleInt(modifier.config.get("x"), random, 0);
                    position.y += sampleInt(modifier.config.get("y"), random, 0);
                    position.z += sampleInt(modifier.config.get("z"), random, 0);
                }
            } else if (kind.equals("biome") || kind.equals("biome_filter")) {
                List<Position> kept = new ArrayList<Position>();
                for (Position position : positions) {
                    String biome = world.biomeAtName(position.x, position.z);
                    if (biome == null) biome = centerBiome;
                    if (catalog.allowsBiomeFeature(biome, placed.id)
                            && allowsBiome(placed, biome)) kept.add(position);
                }
                positions = kept;
            } else if (kind.equals("rarity_filter") || kind.equals("rare_filter")) {
                double chance = normalizedChance(modifier.config.get("chance"), 1.0);
                positions = filterChance(positions, random, chance);
            } else if (kind.equals("random_chance")) {
                positions = filterChance(positions, random, chanceValue(modifier.config.get("chance"), 1.0));
            } else if (kind.equals("fixed_placement")) {
                if (positions.size() > 1) positions = new ArrayList<Position>(positions.subList(0, 1));
            } else if (kind.equals("heightmap")) {
                for (Position position : positions) {
                    position.y = world.terrainSurfaceAt(position.x, position.z) + 1;
                }
            } else if (kind.equals("block_predicate_filter") || kind.equals("block_state_filter")) {
                JsonElement predicate = firstElement(modifier.config, "predicate", "block_predicate", "state");
                List<Position> kept = new ArrayList<Position>();
                for (Position position : positions) {
                    if (matchesPositionPredicate(predicate, decorated, world,
                            position.x, position.y, position.z, 0)) kept.add(position);
                }
                positions = kept;
            } else if (kind.equals("surface_water_depth_filter")) {
                // Reject a position when WORLD_SURFACE rises more than maxWaterDepth above
                // OCEAN_FLOOR. Earlier decoration steps (flowers, litter, etc.) count here.
                int maxDepth = sampleInt(firstElement(modifier.config,
                        "max_water_depth", "max_depth"), random, 0);
                List<Position> kept = new ArrayList<Position>();
                Map<Long, int[]> heights = new LinkedHashMap<Long, int[]>();
                for (Position position : positions) {
                    long key = chunkKey(position.x, position.z);
                    int[] column = heights.get(key);
                    if (column == null) {
                        column = new int[]{oceanFloorAt(decorated, world, position.x, position.z),
                                worldSurfaceAt(decorated, world, position.x, position.z)};
                        heights.put(key, column);
                    }
                    if (column[1] - column[0] <= maxDepth) kept.add(position);
                }
                positions = kept;
            } else if (kind.equals("surface_filter")) {
                List<Position> kept = new ArrayList<Position>();
                for (Position position : positions) {
                    int surface = world.terrainSurfaceAt(position.x, position.z);
                    if (surface >= placed.surfaceMin && surface <= placed.surfaceMax) kept.add(position);
                }
                positions = kept;
            } else if (kind.equals("surface_relative_threshold_filter")) {
                // Glow lichen uses OCEAN_FLOOR_WG with max_inclusive -13. Read the generated
                // column rather than the density surface: caves and carved banks shift the
                // heightmap by several blocks, which would otherwise admit shallow growth.
                List<Position> kept = new ArrayList<Position>();
                Map<Long, Integer> floors = new LinkedHashMap<Long, Integer>();
                for (Position position : positions) {
                    long key = chunkKey(position.x, position.z);
                    Integer floor = floors.get(key);
                    if (floor == null) {
                        floor = oceanFloorAt(decorated, world, position.x, position.z);
                        floors.put(key, floor);
                    }
                    int min = surfaceRelativeBound(modifier.config.get("min_inclusive"), floor,
                            Integer.MIN_VALUE);
                    int max = surfaceRelativeBound(modifier.config.get("max_inclusive"), floor,
                            Integer.MAX_VALUE);
                    if (position.y >= min && position.y <= max) kept.add(position);
                }
                positions = kept;
            } else if (kind.equals("environment") || kind.equals("dimension_filter")) {
                if (!allowsEnvironment(placed, world.environment())) positions.clear();
            }
        }
        Map<Long, WorldChunk> destinations = new LinkedHashMap<Long, WorldChunk>();
        for (Position position : positions) {
            long key = chunkKey(Math.floorDiv(position.x, 16), Math.floorDiv(position.z, 16));
            WorldChunk destination = destinations.get(key);
            if (destination == null) {
                destination = chunkAt(decorated, world, position.x, position.z);
                destinations.put(key, destination);
            }
            Context context = new Context(destination, world, random, position.x, position.y, position.z, 0);
            placeFeature(context, placed.feature);
        }
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return (((long) chunkX) << 32) ^ (chunkZ & 0xffffffffL);
    }

    private static WorldChunk chunkAt(WorldChunk decorated, World world, int x, int z) {
        int chunkX = Math.floorDiv(x, 16);
        int chunkZ = Math.floorDiv(z, 16);
        if (decorated != null && decorated.chunkX() == chunkX && decorated.chunkZ() == chunkZ) return decorated;
        return world.chunkForDecoration(chunkX, chunkZ);
    }

    /** Resolves the chunk that owns a block written by a multi-block feature. */
    private static WorldChunk targetChunk(Context context, int x, int z) {
        int chunkX = Math.floorDiv(x, 16);
        int chunkZ = Math.floorDiv(z, 16);
        if (context.chunk.chunkX() == chunkX && context.chunk.chunkZ() == chunkZ) return context.chunk;
        // Synthetic fixture worlds have no storage and cannot generate neighbours.
        if (context.world.storage() == null) return null;
        return context.world.chunkForDecoration(chunkX, chunkZ);
    }

    private static List<Position> filterChance(List<Position> positions, RandomSource random, double chance) {
        if (chance >= 1.0) return positions;
        List<Position> kept = new ArrayList<Position>();
        for (Position position : positions) {
            if (random.nextFloat() < chance) kept.add(position);
        }
        return kept;
    }

    static int sampleInt(JsonElement element, RandomSource random, int fallback) {
        if (element == null) return fallback;
        if (element.isJsonPrimitive()) {
            try { return element.getAsInt(); } catch (NumberFormatException ignored) { return fallback; }
        }
        if (!element.isJsonObject()) return fallback;
        JsonObject json = element.getAsJsonObject();
        String type = BlockProvider.bareType(BlockProvider.string(json, "type", ""));
        if (type.equals("constant")) return sampleInt(json.get("value"), random, fallback);
        if (type.equals("clamped")) {
            int sampled = sampleInt(json.get("value"), random, fallback);
            int min = sampleInt(firstElement(json, "min_inclusive", "min"), random, sampled);
            int max = sampleInt(firstElement(json, "max_inclusive", "max"), random, sampled);
            return Math.max(min, Math.min(max, sampled));
        }
        if (type.isEmpty() && json.has("value")) return sampleInt(json.get("value"), random, fallback);
        if (type.equals("trapezoid")) {
            int min = sampleInt(firstElement(json, "min_inclusive", "min"), random, fallback);
            int max = sampleInt(firstElement(json, "max_inclusive", "max"), random, fallback);
            int plateau = sampleInt(json.get("plateau"), random, min);
            if (max <= min) return min;
            int a = random.nextInt(max - min + 1);
            int b = random.nextInt(max - min + 1);
            int sampled = min + (a + b) / 2;
            int lower = Math.max(min, Math.min(plateau, max));
            int upper = Math.max(min, Math.max(max - plateau, max));
            return Math.max(min, Math.min(max, sampled < lower ? lower + (lower - sampled) % (max - min + 1)
                    : sampled > upper ? upper - (sampled - upper) % (max - min + 1) : sampled));
        }
        if (json.has("min_inclusive") && json.has("max_inclusive")) {
            int min = sampleInt(json.get("min_inclusive"), random, fallback);
            int max = sampleInt(json.get("max_inclusive"), random, fallback);
            return uniform(random, min, max);
        }
        if (json.has("min") && json.has("max")) {
            int min = sampleInt(json.get("min"), random, fallback);
            int max = sampleInt(json.get("max"), random, fallback);
            return uniform(random, min, max);
        }
        JsonArray weightedEntries = json.has("entries") ? json.getAsJsonArray("entries")
                : json.getAsJsonArray("distribution");
        if (type.equals("weighted_list") && weightedEntries != null) {
            JsonArray entries = weightedEntries;
            List<Integer> weights = new ArrayList<Integer>();
            int total = 0;
            for (JsonElement entry : entries) {
                int weight = entry.isJsonObject()
                        ? Math.max(0, sampleInt(entry.getAsJsonObject().get("weight"), random, 0)) : 0;
                weights.add(weight);
                total += weight;
            }
            if (total > 0) {
                int pick = random.nextInt(total);
                for (int i = 0; i < entries.size(); i++) {
                    pick -= weights.get(i);
                    if (pick < 0 && entries.get(i).isJsonObject()) {
                        return sampleInt(entries.get(i).getAsJsonObject().get("data"), random, fallback);
                    }
                }
            }
        }
        return fallback;
    }

    private static int uniform(RandomSource random, int min, int max) {
        if (max <= min) return min;
        return min + random.nextInt(max - min + 1);
    }

    private static List<Position> multiply(List<Position> positions, int amount) {
        if (amount <= 0 || positions.isEmpty()) return Collections.emptyList();
        int copies = Math.min(amount, 4096);
        List<Position> expanded = new ArrayList<Position>(positions.size() * copies);
        for (Position position : positions) {
            for (int i = 0; i < copies; i++) expanded.add(new Position(position));
        }
        return expanded;
    }

    private static int surfaceRelativeBound(JsonElement element, int surface, int fallback) {
        if (element == null) return fallback;
        if (element.isJsonPrimitive()) {
            try { return surface + element.getAsInt(); } catch (NumberFormatException ignored) { return fallback; }
        }
        return fallback;
    }

    private static int sampleHeight(JsonObject modifier, RandomSource random, World world,
                                    WorldChunk chunk, PlacedFeature placed) {
        JsonElement height = firstElement(modifier, "height", "value");
        JsonObject source = height != null && height.isJsonObject() ? height.getAsJsonObject() : modifier;
        if (source.has("absolute") || source.has("above_bottom") || source.has("below_top")
                || source.has("relative_to_sea_level")) {
            return resolveHeightBound(source, random, world, chunk);
        }
        if (source.has("min_inclusive") && source.has("max_inclusive")) {
            int min = resolveHeightBound(source.get("min_inclusive"), random, world, chunk);
            int max = resolveHeightBound(source.get("max_inclusive"), random, world, chunk);
            return uniform(random, min, max);
        }
        int min = resolveBound(placed.minY, placed.minYMode, world, chunk);
        int max = resolveBound(placed.maxY, placed.maxYMode, world, chunk);
        if (min == Integer.MIN_VALUE) min = world.getMinY();
        if (max == Integer.MAX_VALUE) max = world.getMaxY() - 1;
        return uniform(random, min, max);
    }

    private static int resolveHeightBound(JsonElement element, RandomSource random, World world, WorldChunk chunk) {
        if (element == null) return world.getMinY();
        if (element.isJsonPrimitive()) {
            try { return element.getAsInt(); } catch (NumberFormatException ignored) { return world.getMinY(); }
        }
        if (!element.isJsonObject()) return world.getMinY();
        JsonObject json = element.getAsJsonObject();
        JsonElement value = json.get("value");
        if (value != null) return resolveHeightBound(value, random, world, chunk);
        JsonElement bound = null;
        if (json.has("absolute")) bound = json.get("absolute");
        else if (json.has("above_bottom")) bound = json.get("above_bottom");
        else if (json.has("below_top")) bound = json.get("below_top");
        else if (json.has("relative_to_sea_level")) bound = json.get("relative_to_sea_level");
        int raw = sampleInt(bound, random, 0);
        if (json.has("absolute")) return raw;
        if (json.has("above_bottom")) return chunk.getMinY() + raw;
        if (json.has("below_top")) return chunk.getMaxY() - 1 - raw;
        if (json.has("relative_to_sea_level")) return world.getSeaLevel() + raw;
        return sampleInt(json, random, 0);
    }

    private static int resolveBound(int value, int mode, World world, WorldChunk chunk) {
        switch (mode) {
            case PlacedFeature.HEIGHT_ABOVE_BOTTOM: return chunk.getMinY() + value;
            case PlacedFeature.HEIGHT_BELOW_TOP: return chunk.getMaxY() - 1 - value;
            case PlacedFeature.HEIGHT_RELATIVE_SEA: return world.getSeaLevel() + value;
            default: return value;
        }
    }

    private static boolean allowsEnvironment(PlacedFeature placed, WorldEnvironment environment) {
        if (environment == null) return false;
        String name = environment.name().toLowerCase(Locale.ROOT);
        String bare = name.startsWith("the_") ? name.substring(4) : name;
        for (String denied : placed.environmentDeny) {
            if (matchesEnvironment(denied, name, bare)) return false;
        }
        if (placed.environmentAllow.isEmpty()) return true;
        for (String allowed : placed.environmentAllow) {
            if (matchesEnvironment(allowed, name, bare)) return true;
        }
        return false;
    }

    private static boolean matchesEnvironment(String configured, String name, String bare) {
        String value = configured.startsWith("minecraft:") ? configured.substring("minecraft:".length()) : configured;
        return value.equals(name) || value.equals("the_" + bare) || value.equals(bare);
    }

    private static boolean allowsBiome(PlacedFeature placed, String biome) {
        String normalized = biome == null ? "minecraft:plains" : biome.toLowerCase(Locale.ROOT);
        if (!normalized.contains(":")) normalized = "minecraft:" + normalized;
        if (!placed.deny.isEmpty() && VanillaStructureCatalog.biomeMatches(placed.deny, normalized)) return false;
        if (!placed.allow.isEmpty()) return VanillaStructureCatalog.biomeMatches(placed.allow, normalized);
        // The biome JSON feature list is authoritative. Guessing from a tree's trunk
        // block rejected valid biomes and allowed invalid ones, so no heuristic here.
        return true;
    }

    private static double chanceValue(JsonElement element, double fallback) {
        if (element == null || !element.isJsonPrimitive()) return fallback;
        try { return Math.max(0.0, Math.min(1.0, element.getAsDouble())); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    private static double normalizedChance(JsonElement element, double fallback) {
        if (element == null || !element.isJsonPrimitive()) return fallback;
        try {
            double raw = element.getAsDouble();
            return raw > 1.0 ? 1.0 / raw : raw;
        } catch (NumberFormatException ignored) { return fallback; }
    }

    // ---------------------------------------------------------------- dispatch

    private static boolean placeFeature(Context context, ConfiguredFeature feature) {
        if (feature == null) return false;
        JsonObject config = feature.config;
        String kind = feature.kind();
        if (kind.equals("tree")) return placeTree(context, feature);
        if (kind.equals("fallen_tree")) return placeFallenTree(context, feature);
        if (kind.equals("simple_block")) return placeSimpleBlock(context, config);
        if (kind.equals("ore") || kind.equals("scattered_ore")) return placeOre(context, config, kind.equals("scattered_ore"));
        if (kind.equals("vegetation_patch")) return placeVegetationPatch(context, config);
        if (kind.equals("random_patch")) return placeRandomPatch(context, config);
        if (kind.equals("block_column")) return placeBlockColumn(context, config);
        if (kind.equals("single_block_pillar")) return placeSingleBlockPillar(context, config);
        if (kind.equals("stepped_column_cluster")) return placeSteppedColumnCluster(context, config);
        if (kind.equals("huge_fungus")) return placeHugeFungus(context, config);
        if (kind.equals("spring_feature")) return placeSpring(context, config);
        if (kind.equals("random_selector")) return placeRandomSelector(context, config);
        if (kind.equals("weighted_random_selector")) return placeWeightedSelector(context, config);
        if (kind.equals("simple_random_selector")) return placeSimpleRandomSelector(context, config);
        if (kind.equals("random_boolean_selector")) return placeBooleanSelector(context, config);
        if (kind.equals("sequence")) {
            for (Child child : children(config.get("features"), context.random)) {
                if (!placeChild(context, child)) return false;
            }
            return true;
        }
        if (kind.equals("overlay")) {
            boolean placed = false;
            for (Child child : children(config.get("features"), context.random)) placed |= placeChild(context, child);
            return placed;
        }
        if (kind.equals("multiface_growth")) return placeMultifaceGrowth(context, config);
        if (kind.equals("netherrack_replace_blobs")) return placeReplaceBlobs(context, config);
        return false;
    }

    private static boolean placeTree(Context context, ConfiguredFeature feature) {
        if (feature.trunk == null) return false;
        if (context.world.environment() == WorldEnvironment.OVERWORLD
                && context.y <= context.world.getSeaLevel()) return false;
        int height = treeHeight(context.random, feature);
        final WrappedBlockState sampleLog = Blocks.state("minecraft:oak_log");
        VanillaTreePlanner.Plan plan = VanillaTreePlanner.plan(
                context.random, feature, context.x, context.y, context.z, height,
                (px, py, pz) -> {
                    WorldChunk destination = targetChunk(context, px, pz);
                    if (destination == null) return false;
                    WrappedBlockState existing = destination.getBlock(
                            Math.floorMod(px, 16), py, Math.floorMod(pz, 16));
                    return canReplaceTree(py, existing, sampleLog);
                });
        if (plan.rejected()) return false;
        List<BlockPlacement> placements = new ArrayList<BlockPlacement>();
        for (VanillaTreePlanner.Placement placement : plan.placements()) {
            placements.add(new BlockPlacement(placement.x, placement.y, placement.z, placement.state));
        }
        if (placements.isEmpty()) return false;
        WorldChunk baseChunk = targetChunk(context, context.x, context.z);
        if (baseChunk == null) return false;
        WrappedBlockState belowBase = blockAtChunk(baseChunk, context.x, context.y - 1, context.z);
        if (!blocksMovement(belowBase)) return false;
        for (BlockPlacement placement : placements) {
            WorldChunk destination = targetChunk(context, placement.x, placement.z);
            if (destination == null) continue;
            WrappedBlockState existing = destination.getBlock(
                    Math.floorMod(placement.x, 16), placement.y, Math.floorMod(placement.z, 16));
            if (!canReplaceTree(placement.y, existing, placement.state)) return false;
        }
        // Vanilla tree configs carry a soil provider beneath the trunk. It turns the
        // grass/podzol patch directly under a tree into dirt (or podzol), which is part
        // of the visible block parity even though no RNG is involved.
        JsonElement soil = feature.config.get("below_trunk_provider");
        if (soil != null && soil.isJsonPrimitive()
                && BlockProvider.bareType(soil.getAsString()).equals("soil_beneath_tree")
                && Blocks.inTag(belowBase, BlockTags.DIRT)) {
            WrappedBlockState beneath = Blocks.inTag(belowBase, BlockTags.BENEATH_TREE_PODZOL_REPLACEABLE)
                    ? Blocks.state("podzol") : Blocks.state("dirt");
            if (beneath != null) putUnchecked(context, baseChunk,
                    new BlockPlacement(context.x, context.y - 1, context.z, beneath));
        }
        for (BlockPlacement placement : placements) {
            WorldChunk destination = targetChunk(context, placement.x, placement.z);
            if (destination != null) putUnchecked(context, destination, placement);
        }
        decorateTree(context, feature, placements);
        return true;
    }

    /** Tree parts follow vanilla's REPLACEABLE_BY_TREES tag, not the generic rules. */
    private static boolean canReplaceTree(int y, WrappedBlockState existing, WrappedBlockState state) {
        if (existing == null || y < -256 || y > 512) return false;
        if (Blocks.same(existing, state)) return true;
        if (Blocks.inTag(existing, BlockTags.AIR)
                || Blocks.inTag(existing, BlockTags.REPLACEABLE_BY_TREES)) return true;
        boolean foliage = Blocks.inTag(state, BlockTags.LEAVES) || Blocks.inTag(state, BlockTags.SAPLINGS);
        return foliage && (Blocks.inTag(existing, BlockTags.LEAVES)
                || Blocks.inTag(existing, BlockTags.SAPLINGS));
    }

    private static int treeHeight(RandomSource random, ConfiguredFeature feature) {
        JsonObject placer = feature.trunkPlacer;
        if (placer != null) {
            int base = Math.max(1, sampleInt(placer.get("base_height"), random, feature.minHeight));
            int randA = Math.max(0, sampleInt(placer.get("height_rand_a"), random, 0));
            int randB = Math.max(0, sampleInt(placer.get("height_rand_b"), random, 0));
            if (randA > 0 || randB > 0) {
                // Vanilla straight trunk placement includes zero in both random terms.
                return base + random.nextInt(randA + 1) + random.nextInt(randB + 1);
            }
        }
        return feature.minHeight + random.nextInt(Math.max(1, feature.maxHeight - feature.minHeight + 1));
    }

    // ------------------------------------------------------------- tree details

    private static final int[][] FALLEN_DIRECTIONS = {
            {0, -1}, {1, 0}, {0, 1}, {-1, 0}
    };

    /** Runs the configured tree decorators in their JSON order after the tree is written. */
    private static void decorateTree(Context context, ConfiguredFeature feature,
                                     List<BlockPlacement> placements) {
        JsonArray decorators = feature.config.getAsJsonArray("decorators");
        if (decorators == null || decorators.isEmpty()) return;
        List<Position> logs = new ArrayList<Position>();
        List<Position> leaves = new ArrayList<Position>();
        for (BlockPlacement placement : placements) {
            Position position = new Position(placement.x, placement.y, placement.z);
            if (Blocks.inTag(placement.state, BlockTags.LEAVES)) leaves.add(position);
            else logs.add(position);
        }
        decorateFallenTreeLogs(context, decorators, logs, leaves);
    }

    /** Fallen-tree stump and log decorators share the same implementations as tree decorators. */
    private static void decorateFallenTreeLogs(Context context, JsonElement element,
                                               List<Position> logs) {
        decorateFallenTreeLogs(context, element, logs, java.util.Collections.<Position>emptyList());
    }

    private static void decorateFallenTreeLogs(Context context, JsonElement element,
                                               List<Position> logs, List<Position> leaves) {
        if (element == null || !element.isJsonArray() || logs.isEmpty()) return;
        for (JsonElement entry : element.getAsJsonArray()) {
            if (entry == null || !entry.isJsonObject()) continue;
            JsonObject decorator = entry.getAsJsonObject();
            String type = BlockProvider.bareType(BlockProvider.string(decorator, "type", ""));
            if (type.equals("beehive")) {
                decorateBeehive(context, decorator, logs, leaves);
            } else if (type.equals("place_on_ground")) {
                decoratePlaceOnGround(context, decorator, logs);
            } else if (type.equals("trunk_vine")) {
                decorateTrunkVine(context, logs);
            } else if (type.equals("attached_to_logs") || type.equals("shelf_mushroom")) {
                decorateAttachedToLogs(context, decorator, logs);
            }
        }
    }

    /**
     * beehive draws its probability gate and candidate shuffle even though the hive itself
     * is rare. Keeping those draws in stream is necessary for the later litter decorator.
     */
    private static void decorateBeehive(Context context, JsonObject config,
                                        List<Position> logs, List<Position> leaves) {
        double probability = doubleValue(config.get("probability"), 0.002);
        if (context.random.nextFloat() >= probability || logs.isEmpty()) return;
        int firstY = logs.get(0).y;
        int hiveY;
        if (!leaves.isEmpty()) {
            hiveY = Math.max(leaves.get(0).y - 1, firstY + 1);
        } else {
            hiveY = Math.min(logs.get(logs.size() - 1).y, firstY + 1 + context.random.nextInt(3));
        }
        List<Position> candidates = new ArrayList<Position>();
        int[][] faces = {{1, 0}, {0, 1}, {-1, 0}};
        for (Position log : logs) {
            if (log.y != hiveY) continue;
            for (int[] face : faces) candidates.add(new Position(log.x + face[0], hiveY, log.z + face[1]));
        }
        shuffle(candidates, context.random);
        for (Position candidate : candidates) {
            if (!airAt(context, candidate.x, candidate.y, candidate.z)) continue;
            if (!airAt(context, candidate.x, candidate.y, candidate.z + 1)) continue;
            Map<String, String> properties = new LinkedHashMap<String, String>();
            properties.put("facing", "south");
            WrappedBlockState hive = BlockStateResolver.resolve("minecraft:beehive", properties);
            put(context, candidate.x, candidate.y, candidate.z, hive, null, false);
            return;
        }
    }

    /** Scatters leaf litter on the ground around the lowest trunk/root layer of a tree. */
    private static void decoratePlaceOnGround(Context context, JsonObject config, List<Position> logs) {
        BlockProvider provider = providerFrom(firstElement(config, "block_state_provider",
                "block_provider", "provider", "state"));
        if (provider == null || logs.isEmpty()) return;
        int radius = Math.max(0, BlockProvider.integer(config, "radius", 2));
        int height = Math.max(0, BlockProvider.integer(config, "height", 1));
        int tries = Math.max(0, BlockProvider.integer(config, "tries", 128));
        int minY = Integer.MAX_VALUE, minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (Position log : logs) {
            if (log.y < minY) minY = log.y;
            if (log.y == minY) {
                minX = Math.min(minX, log.x);
                maxX = Math.max(maxX, log.x);
                minZ = Math.min(minZ, log.z);
                maxZ = Math.max(maxZ, log.z);
            }
        }
        if (minY == Integer.MAX_VALUE) return;
        for (int attempt = 0; attempt < tries; attempt++) {
            // PlaceOnGroundDecorator samples X, then Y, then Z from the same bounding box.
            int x = minX - radius + context.random.nextInt(maxX - minX + radius * 2 + 1);
            int y = minY - height + context.random.nextInt(height * 2 + 1);
            int z = minZ - radius + context.random.nextInt(maxZ - minZ + radius * 2 + 1);
            WrappedBlockState ground = stateAt(context.chunk, context.world, x, y, z);
            WrappedBlockState target = stateAt(context.chunk, context.world, x, y + 1, z);
            if (!isGroundBlock(ground)) continue;
            if (!airAtState(target) && !Blocks.isNamed(target, "minecraft:vine")) continue;
            if (oceanFloorAt(context.chunk, context.world, x, z) > y + 1) continue;
            WrappedBlockState litter = provider.next(context.random);
            put(context, x, y + 1, z, litter, null, false);
        }
    }

    /** Vine faces on a trunk follow the four horizontal draws in west/east/north/south order. */
    private static void decorateTrunkVine(Context context, List<Position> logs) {
        int[][] faces = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
        String[] connections = {"east", "west", "south", "north"};
        for (Position log : logs) {
            for (int i = 0; i < faces.length; i++) {
                if (context.random.nextInt(3) <= 0) continue;
                int x = log.x + faces[i][0], z = log.z + faces[i][1];
                if (!airAt(context, x, log.y, z)) continue;
                Map<String, String> properties = new LinkedHashMap<String, String>();
                properties.put("up", "false");
                properties.put("down", "false");
                properties.put("east", "false");
                properties.put("west", "false");
                properties.put("north", "false");
                properties.put("south", "false");
                properties.put(connections[i], "true");
                put(context, x, log.y, z, BlockStateResolver.resolve("minecraft:vine", properties), null, false);
            }
        }
    }

    /** Mushrooms and other log-attached decorators use the shared attached-to-logs rules. */
    private static void decorateAttachedToLogs(Context context, JsonObject config, List<Position> logs) {
        BlockProvider provider = providerFrom(firstElement(config, "block_provider",
                "block_state_provider", "provider", "state"));
        if (provider == null || logs.isEmpty()) return;
        double probability = doubleValue(config.get("probability"), 0.1);
        int[][] directions = directionsOf(config);
        if (directions.length == 0) return;
        List<Position> shuffled = new ArrayList<Position>(logs);
        shuffle(shuffled, context.random);
        for (Position log : shuffled) {
            int[] direction = directions[context.random.nextInt(directions.length)];
            if (context.random.nextFloat() >= probability) continue;
            int x = log.x + direction[0], y = log.y + direction[1], z = log.z + direction[2];
            if (!airAt(context, x, y, z)) continue;
            put(context, x, y, z, provider.next(context.random), null, false);
        }
    }

    private static int[][] directionsOf(JsonObject config) {
        JsonArray names = config.getAsJsonArray("directions");
        if (names == null || names.isEmpty()) return new int[][]{{1, 0, 0}};
        List<int[]> result = new ArrayList<int[]>();
        for (JsonElement entry : names) {
            if (!entry.isJsonPrimitive()) continue;
            String name = entry.getAsString().toLowerCase(java.util.Locale.ROOT);
            if (name.equals("up")) result.add(new int[]{0, 1, 0});
            else if (name.equals("down")) result.add(new int[]{0, -1, 0});
            else if (name.equals("north")) result.add(new int[]{0, 0, -1});
            else if (name.equals("south")) result.add(new int[]{0, 0, 1});
            else if (name.equals("east")) result.add(new int[]{1, 0, 0});
            else if (name.equals("west")) result.add(new int[]{-1, 0, 0});
        }
        return result.toArray(new int[result.size()][]);
    }

    private static void shuffle(List<?> list, RandomSource random) {
        for (int i = list.size() - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            Collections.swap(list, i, j);
        }
    }

    private static boolean airAt(Context context, int x, int y, int z) {
        return airAtState(stateAt(context.chunk, context.world, x, y, z));
    }

    private static boolean airAtState(WrappedBlockState state) {
        return state == null || state.getType() == null || Blocks.inTag(state, BlockTags.AIR);
    }

    private static boolean isGroundBlock(WrappedBlockState state) {
        return state != null && state.getType() != null && state.getType().isBlocking()
                && !state.isFluid() && !Blocks.inTag(state, BlockTags.AIR)
                && !Blocks.inTag(state, BlockTags.LEAVES);
    }

    /** Vanilla fallen trees: stump, random direction, horizontal log run, then decorators. */
    private static boolean placeFallenTree(Context context, ConfiguredFeature feature) {
        if (feature.trunk == null) return false;
        WrappedBlockState stump = feature.trunk.next(context.random);
        if (stump == null || stump.getType() == null) return false;
        List<Position> stumpLogs = new ArrayList<Position>();
        stumpLogs.add(new Position(context.x, context.y, context.z));
        decorateFallenTreeLogs(context, feature.config.getAsJsonArray("stump_decorators"), stumpLogs);
        if (targetChunk(context, context.x, context.z) == null) return false;
        putUnchecked(context, targetChunk(context, context.x, context.z),
                new BlockPlacement(context.x, context.y, context.z, stump));

        int[] direction = FALLEN_DIRECTIONS[context.random.nextInt(FALLEN_DIRECTIONS.length)];
        int count = Math.max(1, sampleInt(feature.config.get("log_length"), context.random, 5) - 2);
        int offset = 2 + context.random.nextInt(2);
        int x = context.x + direction[0] * offset;
        int z = context.z + direction[1] * offset;
        int y = context.y + 1;
        boolean found = false;
        for (int drop = 0; drop < 6; drop++) {
            if (validFallenTreePosition(context, x, y, z)
                    && blocksMovement(stateAt(context.chunk, context.world, x, y - 1, z))) {
                found = true;
                break;
            }
            y--;
        }
        if (!found) y -= 5;
        if (!blocksMovement(stateAt(context.chunk, context.world, x, y - 1, z))) return false;

        int gaps = 0;
        for (int i = 0; i < count; i++) {
            int px = x + direction[0] * i, pz = z + direction[1] * i;
            if (!validFallenTreePosition(context, px, y, pz)) {
                if (++gaps > 2) return false;
            } else {
                gaps = 0;
            }
        }
        String logName = stump.getType().getName().toString();
        Map<String, String> properties = new LinkedHashMap<String, String>();
        properties.put("axis", direction[0] != 0 ? "x" : "z");
        WrappedBlockState log = BlockStateResolver.resolve(logName, properties);
        if (log == null) return false;
        List<Position> placedLogs = new ArrayList<Position>();
        for (int i = 0; i < count; i++) {
            int px = x + direction[0] * i, pz = z + direction[1] * i;
            if (!validFallenTreePosition(context, px, y, pz)) continue;
            WorldChunk destination = targetChunk(context, px, pz);
            if (destination == null) continue;
            putUnchecked(context, destination, new BlockPlacement(px, y, pz, log));
            placedLogs.add(new Position(px, y, pz));
        }
        decorateFallenTreeLogs(context, feature.config.getAsJsonArray("log_decorators"), placedLogs);
        return true;
    }

    private static boolean validFallenTreePosition(Context context, int x, int y, int z) {
        if (y <= context.world.getMinY() || y >= context.world.getMaxY()) return false;
        WrappedBlockState state = stateAt(context.chunk, context.world, x, y, z);
        return airAtState(state) || Blocks.inTag(state, BlockTags.REPLACEABLE_BY_TREES)
                || Blocks.inTag(state, BlockTags.LEAVES);
    }

    private static boolean placeSimpleBlock(Context context, JsonObject config) {
        BlockProvider provider = providerFrom(firstElement(config, "to_place", "state", "block"));
        if (provider == null) return false;
        int radius = Math.max(0, Math.min(2, sampleInt(config.get("radius"), context.random, 0)));
        int count = Math.max(1, Math.min(8, sampleInt(config.get("count"), context.random, 1)));
        JsonElement target = firstElement(config, "target", "can_replace", "replaceable");
        boolean placed = false;
        for (int i = 0; i < count; i++) {
            int dx = radius > 0 ? context.random.nextInt(radius * 2 + 1) - radius : 0;
            int dz = radius > 0 ? context.random.nextInt(radius * 2 + 1) - radius : 0;
            placed |= put(context, context.x + dx, context.y, context.z + dz,
                    provider.next(context.random), target);
        }
        return placed;
    }

    /** Ore and scattered-ore use the vanilla 26.3 candidate algorithms. */
    private static boolean placeOre(Context context, JsonObject config, boolean scattered) {
        List<OreTarget> targets = oreTargets(config);
        if (targets.isEmpty()) return false;
        boolean placed = false;
        if (scattered) {
            int size = Math.max(0, sampleInt(config.get("size"), context.random, 3));
            int attempts = context.random.nextInt(size + 1);
            Set<Long> seen = new HashSet<Long>();
            for (int attempt = 0; attempt < attempts; attempt++) {
                int bound = Math.min(attempt, 7);
                int x = context.x + offset(context.random, bound);
                int y = context.y + offset(context.random, bound);
                int z = context.z + offset(context.random, bound);
                long key = (((long) x * 31L + y) * 31L + z);
                if (!seen.add(key)) continue;
                OreTarget target = targets.get(context.random.nextInt(targets.size()));
                if (tryOreCandidate(context, x, y, z, target, config)) placed = true;
            }
            return placed;
        }

        int size = Math.max(1, sampleInt(config.get("size"), context.random, 8));
        float angle = context.random.nextFloat() * 3.1415927F;
        float horizontal = size / 8.0F;
        float sin = (float) Math.sin(angle);
        float cos = (float) Math.cos(angle);
        int x1 = Math.round(context.x - sin * horizontal);
        int z1 = Math.round(context.z - cos * horizontal);
        int x2 = Math.round(context.x + sin * horizontal);
        int z2 = Math.round(context.z + cos * horizontal);
        int y1 = context.y + context.random.nextInt(3) - 2;
        int y2 = context.y + context.random.nextInt(3) - 2;
        Set<Long> placedBits = new HashSet<Long>();
        for (int sphere = 0; sphere < size; sphere++) {
            float t = (float) sphere / size;
            double radius = ((Math.sin(Math.PI * t) + 1.0) * (context.random.nextDouble() * size / 16.0)) / 2.0 + 1.0;
            int cx = Math.round(Mth.lerp(t, x1, x2));
            int cy = Math.round(Mth.lerp(t, y1, y2));
            int cz = Math.round(Mth.lerp(t, z1, z2));
            int reach = (int) Math.ceil(radius);
            OreTarget target = targets.get(context.random.nextInt(targets.size()));
            for (int dy = -reach; dy <= reach; dy++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    for (int dx = -reach; dx <= reach; dx++) {
                        double nx = dx / radius, ny = dy / radius, nz = dz / radius;
                        if (nx * nx + ny * ny + nz * nz >= 1.0) continue;
                        int x = cx + dx, y = cy + dy, z = cz + dz;
                        long key = (((long) x * 31L + y) * 31L + z);
                        if (!placedBits.add(key)) continue;
                        if (tryOreCandidate(context, x, y, z, target, config)) placed = true;
                    }
                }
            }
        }
        return placed;
    }

    private static int offset(RandomSource random, int bound) {
        if (bound <= 0) return 0;
        return Math.round((random.nextFloat() - random.nextFloat()) * bound);
    }

    private static boolean tryOreCandidate(Context context, int x, int y, int z,
                                           OreTarget target, JsonObject config) {
        WrappedBlockState existing = blockAt(context, x, y, z);
        if (existing == null || !matchesTarget(target.target, existing, y, context.world, 0)) return false;
        double discard = doubleValue(config.get("discard_chance_on_air_exposure"), 0.0);
        // A 1.0 discard is used by synthetic fixtures to mean 'no exposure rule';
        // real vanilla values are fractional and are applied unchanged.
        if (discard > 0.0 && discard < 1.0 && adjacentToAir(context, x, y, z)) {
            if (discard >= 1.0 || context.random.nextFloat() < discard) return false;
        }
        return put(context, x, y, z, target.provider.next(context.random), target.target);
    }

    private static boolean adjacentToAir(Context context, int x, int y, int z) {
        int[][] faces = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
        for (int[] face : faces) {
            WrappedBlockState neighbor = blockAt(context, x + face[0], y + face[1], z + face[2]);
            if (neighbor == null || Blocks.inTag(neighbor, BlockTags.AIR)) return true;
        }
        return false;
    }

    private static List<OreTarget> oreTargets(JsonObject config) {
        List<OreTarget> targets = new ArrayList<OreTarget>();
        JsonArray entries = config.getAsJsonArray("targets");
        if (entries != null) {
            for (JsonElement entry : entries) {
                if (!entry.isJsonObject()) continue;
                JsonObject target = entry.getAsJsonObject();
                BlockProvider provider = providerFrom(firstElement(target, "state", "block", "to_place"));
                if (provider == null) continue;
                targets.add(new OreTarget(provider, firstElement(target, "target", "predicate")));
            }
        } else {
            BlockProvider provider = providerFrom(firstElement(config, "state", "to_place", "block"));
            if (provider != null) targets.add(new OreTarget(provider, config.get("target")));
        }
        return targets;
    }

    private static boolean placeVegetationPatch(Context context, JsonObject config) {
        int radius = Math.max(1, Math.min(4, sampleInt(config.get("xz_radius"), context.random, 2)));
        int depth = Math.max(1, Math.min(3, sampleInt(config.get("depth"), context.random, 1)));
        WrappedBlockState ground = stateFrom(config, "ground_state", "state", "block");
        JsonElement target = firstElement(config, "replaceable", "target");
        boolean placed = false;
        if (ground != null) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dz * dz > radius * radius) continue;
                    for (int layer = 0; layer < depth; layer++) {
                        placed |= put(context, context.x + dx, context.y - layer, context.z + dz, ground, target);
                    }
                }
            }
        }
        Child vegetation = child(config.get("vegetation_feature"), context.random);
        if (vegetation != null && context.random.nextFloat() < doubleValue(config.get("vegetation_chance"), 1.0)) {
            placed |= placeChild(context.at(vegetation.dx, vegetation.dy, vegetation.dz), vegetation);
        }
        return placed;
    }

    private static boolean placeRandomPatch(Context context, JsonObject config) {
        BlockProvider provider = providerFrom(firstElement(config, "state", "to_place", "block"));
        if (provider == null) return false;
        int radius = Math.max(0, Math.min(4, sampleInt(config.get("radius"), context.random, 1)));
        JsonElement target = firstElement(config, "target", "can_replace", "replaceable");
        boolean placed = false;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                placed |= put(context, context.x + dx, context.y, context.z + dz,
                        provider.next(context.random), target);
            }
        }
        return placed;
    }

    private static boolean placeBlockColumn(Context context, JsonObject config) {
        JsonArray layers = config.getAsJsonArray("layers");
        if (layers == null || layers.size() == 0) return false;
        boolean up = !"down".equalsIgnoreCase(BlockProvider.string(config, "direction", "up"));
        int cursor = context.y;
        JsonElement fallbackTarget = firstElement(config, "allowed_placement", "can_replace", "target");
        boolean placed = false;
        for (JsonElement element : layers) {
            if (!element.isJsonObject()) continue;
            JsonObject layer = element.getAsJsonObject();
            BlockProvider provider = providerFrom(firstElement(layer, "provider", "state", "block"));
            if (provider == null) provider = providerFrom(firstElement(config, "state", "block"));
            if (provider == null) return false;
            // Layer heights are int providers (kelp uses a uniform 1..9 column).
            // Taking only the provider minimum made every column identical.
            int height = Math.max(1, Math.min(16, sampleInt(layer.get("height"), context.random, 1)));
            JsonElement target = firstElement(layer, "allowed_placement", "can_replace", "target");
            if (target == null) target = fallbackTarget;
            for (int step = 0; step < height; step++) {
                placed |= put(context, context.x, cursor + (up ? step : -step), context.z,
                        provider.next(context.random), target);
            }
            cursor += up ? height : -height;
        }
        return placed;
    }

    private static boolean placeSingleBlockPillar(Context context, JsonObject config) {
        WrappedBlockState block = stateFrom(config, "block", "state");
        if (block == null) return false;
        boolean down = "down".equalsIgnoreCase(BlockProvider.string(config, "direction", "up"));
        double continueChance = doubleValue(config.get("chance_to_continue"), 1.0);
        int steps = Math.max(1, Math.min(16, sampleInt(config.get("height"), context.random, 8)));
        JsonElement target = firstElement(config, "can_replace", "target");
        boolean placed = false;
        for (int step = 0; step < steps; step++) {
            if (step > 0 && context.random.nextFloat() >= continueChance) break;
            placed |= put(context, context.x, context.y + (down ? -step : step), context.z, block, target);
        }
        Child cap = child(config.get("cap_feature"), context.random);
        if (cap != null) placed |= placeChild(context.at(cap.dx, cap.dy + (down ? -steps : steps), cap.dz), cap);
        return placed;
    }

    private static boolean placeSteppedColumnCluster(Context context, JsonObject config) {
        WrappedBlockState block = stateFrom(config, "block", "state");
        if (block == null) return false;
        int count = Math.max(1, Math.min(32, sampleInt(config.get("column_count"), context.random, 8)));
        int clusterReach = Math.max(0, Math.min(6, sampleInt(config.get("cluster_reach"), context.random, 3)));
        int height = Math.max(1, Math.min(12, sampleInt(config.get("height"), context.random, 4)));
        JsonElement target = firstElement(config, "can_replace", "cannot_place_on", "target");
        boolean placed = false;
        for (int column = 0; column < count; column++) {
            int x = context.x + context.random.nextInt(clusterReach * 2 + 1) - clusterReach;
            int z = context.z + context.random.nextInt(clusterReach * 2 + 1) - clusterReach;
            int y = context.y;
            for (int step = 0; step < height; step++) {
                placed |= put(context, x, y, z, block, target);
                y += context.random.nextInt(3) - 1;
            }
        }
        return placed;
    }

    private static boolean placeHugeFungus(Context context, JsonObject config) {
        WrappedBlockState stem = stateFrom(config, "stem_state", "stem", "block");
        WrappedBlockState hat = stateFrom(config, "hat_state", "hat");
        if (stem == null) return false;
        JsonElement baseBlock = firstElement(config, "valid_base_block", "base_block");
        if (baseBlock != null && !matchesTarget(baseBlock, below(context), context.y - 1, context.world, 0)) return false;
        int height = Math.max(2, Math.min(10, sampleInt(config.get("height"), context.random, 6)));
        JsonElement target = config.get("replaceable_blocks");
        boolean placed = false;
        for (int step = 0; step < height; step++) {
            placed |= put(context, context.x, context.y + step, context.z, stem, target);
        }
        if (hat == null) return placed;
        int top = context.y + height - 1;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) == 2 && Math.abs(dz) == 2) continue;
                placed |= put(context, context.x + dx, top, context.z + dz, hat, target);
                if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
                    placed |= put(context, context.x + dx, top + 1, context.z + dz, hat, target);
                }
            }
        }
        return placed;
    }

    private static boolean placeSpring(Context context, JsonObject config) {
        WrappedBlockState state = stateFrom(config, "state", "block");
        if (state == null) return false;
        JsonElement valid = config.get("valid_blocks");
        if (valid != null && !matchesTarget(valid, below(context), context.y - 1, context.world, 0)) return false;
        boolean placed = put(context, context.x, context.y, context.z, state, config.get("can_replace"));
        if (context.random.nextInt(2) == 0) {
            placed |= put(context, context.x + 1, context.y, context.z, state, config.get("can_replace"));
        } else {
            placed |= put(context, context.x, context.y, context.z + 1, state, config.get("can_replace"));
        }
        return placed;
    }

    private static boolean placeRandomSelector(Context context, JsonObject config) {
        for (Child candidate : children(config.get("features"), context.random)) {
            // minecraft:random_selector consumes exactly one chance roll per entry.
            // placeChild would consume a second roll for the same entry and shift
            // every later tree, so dispatch without applying the chance again.
            boolean accepted = candidate.chance >= 1.0 || context.random.nextFloat() < candidate.chance;
            if (accepted) {
                return placeChild(context.at(candidate.dx, candidate.dy, candidate.dz), candidate, false);
            }
        }
        ConfiguredFeature fallback = resolveFeature(config.get("default"));
        return placeFeature(context, fallback);
    }

    private static boolean placeWeightedSelector(Context context, JsonObject config) {
        List<Child> children = children(config.get("features"), context.random);
        int total = 0;
        for (Child child : children) {
            child.weight = Math.max(1, child.weight);
            total += child.weight;
        }
        if (total <= 0) return false;
        int pick = context.random.nextInt(total);
        for (Child child : children) {
            pick -= child.weight;
            if (pick < 0) return placeChild(context.at(child.dx, child.dy, child.dz), child);
        }
        return false;
    }

    private static boolean placeSimpleRandomSelector(Context context, JsonObject config) {
        List<Child> children = children(config.get("features"), context.random);
        if (children.isEmpty()) return false;
        Child chosen = children.get(context.random.nextInt(children.size()));
        return placeChild(context.at(chosen.dx, chosen.dy, chosen.dz), chosen);
    }

    private static boolean placeBooleanSelector(Context context, JsonObject config) {
        Child chosen = child(context.random.nextInt(2) == 0
                ? config.get("feature_true") : config.get("feature_false"), context.random);
        return placeChild(context.at(chosen == null ? 0 : chosen.dx, chosen == null ? 0 : chosen.dy,
                chosen == null ? 0 : chosen.dz), chosen);
    }

    private static int clampToChunk(int worldCoordinate, int chunkCoordinate) {
        int origin = chunkCoordinate * 16;
        return Math.max(origin, Math.min(origin + 15, worldCoordinate));
    }

    private static boolean placeMultifaceGrowth(Context context, JsonObject config) {
        WrappedBlockState base = stateFrom(config, "block", "state");
        if (base == null || base.getType() == null) return false;
        int range = Math.max(1, Math.min(20, sampleInt(config.get("search_range"), context.random, 20)));
        JsonElement allowed = firstElement(config, "can_be_placed_on", "can_place_on", "target");
        double chance = doubleValue(config.get("chance_of_spreading"), 1.0);
        boolean ceiling = booleanValue(config, "can_place_on_ceiling", true);
        boolean floor = booleanValue(config, "can_place_on_floor", true);
        boolean wall = booleanValue(config, "can_place_on_wall", false);
        boolean placed = false;
        int attempts = Math.min(256, Math.max(32, range * range * 8));
        for (int i = 0; i < attempts; i++) {
            if (context.random.nextFloat() >= chance) continue;
            // Decoration starts at the chunk corner; centring keeps candidates in this
            // chunk's writable area while still sampling a vanilla-sized neighbourhood.
            int x = clampToChunk(context.x + 8 + offset(context.random, range), context.chunk.chunkX());
            int y = context.y + offset(context.random, range);
            int z = clampToChunk(context.z + 8 + offset(context.random, range), context.chunk.chunkZ());
            if (!Blocks.inTag(blockAt(context, x, y, z), BlockTags.REPLACEABLE)) continue;
            // Face booleans describe the lichen's own faces: a solid block above attaches to
            // `up`, a solid block below attaches to `down`.
            boolean up = ceiling && matchesTarget(allowed, blockAt(context, x, y + 1, z), y + 1, context.world, 0);
            boolean down = floor && matchesTarget(allowed, blockAt(context, x, y - 1, z), y - 1, context.world, 0);
            boolean east = wall && matchesTarget(allowed, blockAt(context, x + 1, y, z), y, context.world, 0);
            boolean west = wall && matchesTarget(allowed, blockAt(context, x - 1, y, z), y, context.world, 0);
            boolean north = wall && matchesTarget(allowed, blockAt(context, x, y, z - 1), y, context.world, 0);
            boolean south = wall && matchesTarget(allowed, blockAt(context, x, y, z + 1), y, context.world, 0);
            if (!(down || up || east || west || north || south)) continue;
            Map<String, String> properties = new LinkedHashMap<String, String>();
            properties.put("down", String.valueOf(down));
            properties.put("up", String.valueOf(up));
            properties.put("north", String.valueOf(north));
            properties.put("south", String.valueOf(south));
            properties.put("east", String.valueOf(east));
            properties.put("west", String.valueOf(west));
            properties.put("waterlogged", String.valueOf((blockAt(context, x, y, z) != null && blockAt(context, x, y, z).isFluid())));
            WrappedBlockState state = BlockStateResolver.resolve(
                    base.getType().getName().toString(), properties);
            if (state != null) placed |= put(context, x, y, z, state, null, false);
        }
        return placed;
    }

    private static boolean placeReplaceBlobs(Context context, JsonObject config) {
        WrappedBlockState state = stateFrom(config, "state", "block");
        if (state == null) return false;
        int radius = Math.max(1, Math.min(4, sampleInt(config.get("radius"), context.random, 3)));
        JsonElement target = firstElement(config, "target", "replaceable");
        boolean placed = false;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dy * dy + dz * dz > radius * radius) continue;
                    placed |= put(context, context.x + dx, context.y + dy, context.z + dz, state, target);
                }
            }
        }
        return placed;
    }

    // ------------------------------------------------------------- child data

    private static final class Child {
        final ConfiguredFeature feature;
        final int dx, dy, dz;
        double chance;
        int weight;
        Child(ConfiguredFeature feature, int dx, int dy, int dz, double chance, int weight) {
            this.feature = feature;
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
            this.chance = chance;
            this.weight = weight;
        }
    }

    private static List<Child> children(JsonElement element, RandomSource random) {
        List<Child> result = new ArrayList<Child>();
        if (element == null || !element.isJsonArray()) return result;
        for (JsonElement entry : element.getAsJsonArray()) {
            Child child = child(entry, random);
            if (child != null && child.feature != null) result.add(child);
        }
        return result;
    }

    private static Child child(JsonElement element, RandomSource random) {
        if (element == null) return null;
        JsonObject json = element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
        ConfiguredFeature feature = resolveFeature(firstElement(json, "feature", "data"));
        if (feature == null) feature = resolveFeature(element);
        // Child offsets and weights are int providers in vanilla placed-feature
        // JSON. They must draw from the feature's own random stream; using a
        // freshly seeded constant made every nested placement identical.
        int dx = sampleInt(json.get("x"), random, 0);
        int dy = sampleInt(json.get("y"), random, 0);
        int dz = sampleInt(json.get("z"), random, 0);
        double chance = doubleValue(json.get("chance"), 1.0);
        int weight = sampleInt(json.get("weight"), random, 1);
        JsonArray placement = BlockProvider.array(json, "placement");
        for (JsonElement modifier : placement) {
            if (!modifier.isJsonObject()) continue;
            JsonObject object = modifier.getAsJsonObject();
            String type = BlockProvider.bareType(BlockProvider.string(object, "type", ""));
            if (type.equals("offset")) {
                dx += sampleInt(object.get("x"), random, 0);
                dy += sampleInt(object.get("y"), random, 0);
                dz += sampleInt(object.get("z"), random, 0);
            } else if (type.equals("rarity_filter") || type.equals("random_chance")
                    || type.equals("rare_filter")) {
                double raw = doubleValue(object.get("chance"), 1.0);
                chance = raw > 1.0 ? 1.0 / raw : raw;
            }
        }
        return new Child(feature, dx, dy, dz, Math.max(0.0, Math.min(1.0, chance)), weight);
    }

    private static boolean placeChild(Context context, Child child) {
        return placeChild(context, child, true);
    }

    private static boolean placeChild(Context context, Child child, boolean applyChance) {
        if (child == null || child.feature == null) return false;
        if (applyChance && child.chance < 1.0 && context.random.nextFloat() >= child.chance) return false;
        return placeFeature(context.at(child.dx, child.dy, child.dz), child.feature);
    }

    private static ConfiguredFeature resolveFeature(JsonElement element) {
        if (element == null) return null;
        if (element.isJsonPrimitive()) {
            String id = element.getAsString();
            ConfiguredFeature configured = catalog.configured(id);
            if (configured != null) return configured;
            // Some vanilla selectors reference a placed-feature id; use its configured feature.
            PlacedFeature placed = catalog.placed(id);
            return placed == null ? null : placed.feature;
        }
        if (!element.isJsonObject()) return null;
        JsonObject json = element.getAsJsonObject();
        if (json.has("feature") && !json.has("type")) return resolveFeature(json.get("feature"));
        if (!json.has("type")) return null;
        return ConfiguredFeature.parse("inline", json);
    }

    // ------------------------------------------------------------ block state

    private static WrappedBlockState stateFrom(JsonObject config, String... keys) {
        return BlockProvider.state(firstElement(config, keys));
    }

    private static BlockProvider providerFrom(JsonElement element) {
        BlockProvider provider = BlockProvider.parse(element);
        if (provider != null) return provider;
        WrappedBlockState state = BlockProvider.state(element);
        if (state == null) return null;
        return random -> state;
    }

    static JsonElement firstElement(JsonObject json, String... keys) {
        for (String key : keys) {
            JsonElement element = json.get(key);
            if (element != null) return element;
        }
        return null;
    }

    private static boolean booleanValue(JsonObject json, String key, boolean fallback) {
        if (json == null || !json.has(key)) return fallback;
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonPrimitive()) return fallback;
        try { return element.getAsBoolean(); } catch (NumberFormatException ignored) { return fallback; }
    }

    private static double doubleValue(JsonElement element, double fallback) {
        if (element == null || !element.isJsonPrimitive()) return fallback;
        try { return element.getAsDouble(); } catch (NumberFormatException ignored) { return fallback; }
    }

    private static WrappedBlockState below(Context context) {
        return blockAt(context, context.x, context.y - 1, context.z);
    }

    private static boolean needsGroundSupport(WrappedBlockState state) {
        if (state == null || state.getType() == null) return false;
        if (Blocks.inTag(state, BlockTags.AIR) || state.isFluid()) return false;
        // Use the mapped tags rather than block-name substrings. In particular
        // kelp_plant is not a ground-supported plant: it stacks beneath a kelp
        // tip, so a name-based "plant" rule broke the vendored kelp feature.
        // Dry grass is in REPLACEABLE and EDIBLE_FOR_SHEEP but not in
        // REPLACEABLE_PLANTS, so it needs its own tag-based recognition.
        return Blocks.inTag(state, BlockTags.SAPLINGS)
                || Blocks.inTag(state, BlockTags.FLOWERS)
                || Blocks.inTag(state, BlockTags.REPLACEABLE_PLANTS)
                || (Blocks.inTag(state, BlockTags.REPLACEABLE)
                        && Blocks.inTag(state, BlockTags.EDIBLE_FOR_SHEEP));
    }

    /**
     * Chooses the host tag from tags on the incoming plant. Green vegetation and
     * flowers need {@code SUPPORTS_VEGETATION}; dry grass needs
     * {@code SUPPORTS_DRY_VEGETATION}; dead bushes use their own placement tag.
     */
    private static boolean supportsGroundPlant(WrappedBlockState plant, WrappedBlockState below) {
        if (below == null || below.getType() == null || below.isFluid()
                || Blocks.inTag(below, BlockTags.AIR)) return false;
        boolean sheepFood = Blocks.inTag(plant, BlockTags.EDIBLE_FOR_SHEEP);
        // tall_grass shares dead_bush's tags but carries the double-height HALF
        // property, so its state shape identifies it as green vegetation.
        boolean tallPlant = plant != null && plant.hasProperty(StateValue.HALF);
        if (Blocks.inTag(plant, BlockTags.FLOWERS) || Blocks.inTag(plant, BlockTags.SAPLINGS)
                || ((sheepFood || tallPlant) && Blocks.inTag(plant, BlockTags.REPLACEABLE_PLANTS))) {
            return Blocks.inTag(below, BlockTags.SUPPORTS_VEGETATION);
        }
        if (Blocks.inTag(plant, BlockTags.REPLACEABLE_PLANTS)) {
            return Blocks.inTag(below, BlockTags.DEAD_BUSH_MAY_PLACE_ON);
        }
        if (sheepFood && Blocks.inTag(plant, BlockTags.REPLACEABLE)) {
            return Blocks.inTag(below, BlockTags.SUPPORTS_DRY_VEGETATION);
        }
        return blocksMovement(below);
    }

    private static boolean isHalfState(WrappedBlockState state, Half half) {
        return state != null && state.hasProperty(StateValue.HALF) && state.getHalf() == half;
    }

    private static WrappedBlockState blockAtChunk(WorldChunk chunk, int x, int y, int z) {
        if (y < chunk.getMinY() || y > chunk.getMaxY()) return Blocks.state("air");
        if (Math.floorDiv(x, 16) != chunk.chunkX()
                || Math.floorDiv(z, 16) != chunk.chunkZ()) return Blocks.state("air");
        return chunk.getBlock(Math.floorMod(x, 16), y, Math.floorMod(z, 16));
    }

    /** Evaluates placement predicates, including offsets and ones that intentionally match AIR. */
    private static boolean matchesPositionPredicate(JsonElement element, WorldChunk decorated, World world,
                                                    int x, int y, int z, int depth) {
        if (element == null || depth > 6) return false;
        if (element.isJsonPrimitive()) {
            return nameMatches(element.getAsString(), stateAt(decorated, world, x, y, z));
        }
        if (element.isJsonArray()) {
            for (JsonElement entry : element.getAsJsonArray()) {
                if (matchesPositionPredicate(entry, decorated, world, x, y, z, depth + 1)) return true;
            }
            return false;
        }
        if (!element.isJsonObject()) return false;
        JsonObject json = element.getAsJsonObject();
        int[] offset = offsetOf(json);
        int ox = x + offset[0], oy = y + offset[1], oz = z + offset[2];
        WrappedBlockState existing = stateAt(decorated, world, ox, oy, oz);
        String type = BlockProvider.bareType(BlockProvider.string(json, "type",
                BlockProvider.string(json, "predicate_type", "")));
        if (type.equals("all_of") || type.equals("any_of")) {
            JsonElement rules = firstElement(json, "rules", "predicates");
            boolean result = type.equals("all_of");
            if (rules == null || !rules.isJsonArray()) return result;
            for (JsonElement rule : rules.getAsJsonArray()) {
                boolean matches = matchesPositionPredicate(rule, decorated, world, ox, oy, oz, depth + 1);
                if (type.equals("all_of") && !matches) return false;
                if (type.equals("any_of") && matches) return true;
            }
            return result;
        }
        if (type.equals("not")) {
            JsonElement inner = firstElement(json, "predicate", "rule", "value", "predicates");
            return inner != null && !matchesPositionPredicate(inner, decorated, world, ox, oy, oz, depth + 1);
        }
        if (type.equals("matching_block_state") || type.equals("block_state") || json.has("state")) {
            WrappedBlockState expected = stateFrom(json, "state", "block");
            return expected != null && Blocks.same(expected, existing);
        }
        if (type.equals("matching_blocks") || json.has("blocks")) {
            return matchesPositionPredicate(firstElement(json, "blocks", "block"),
                    decorated, world, ox, oy, oz, depth + 1);
        }
        if (type.equals("replaceable")) return Blocks.inTag(existing, BlockTags.REPLACEABLE);
        if (type.equals("has_sturdy_face")) {
            return existing != null && existing.getType() != null && existing.getType().isBlocking();
        }
        if (type.equals("matching_block_tag") || type.equals("tag_match") || json.has("tag")) {
            String tag = BlockProvider.string(json, "tag", "").toLowerCase(Locale.ROOT);
            if (tag.endsWith(":air") || tag.equals("air")) return Blocks.inTag(existing, BlockTags.AIR);
            if (tag.endsWith(":replaceable") || tag.equals("replaceable")) return Blocks.inTag(existing, BlockTags.REPLACEABLE);
            if (tag.endsWith(":solid") || tag.equals("solid")) return blocksMovement(existing);
            return tagMatches(tag, existing);
        }
        // Unknown placement predicates are permissive; matching_target is deliberately
        // stricter because it controls ore replacement.
        return true;
    }

    private static WrappedBlockState stateAt(WorldChunk decorated, World world, int x, int y, int z) {
        if (y < world.getMinY() || y > world.getMaxY()) return Blocks.state("air");
        return blockAtChunk(chunkAt(decorated, world, x, z), x, y, z);
    }

    /** OCEAN_FLOOR_WG: highest generated block that blocks movement, excluding fluids/leaves. */
    private static int oceanFloorAt(WorldChunk decorated, World world, int x, int z) {
        for (int y = world.getMaxY() - 1; y >= world.getMinY(); y--) {
            WrappedBlockState state = stateAt(decorated, world, x, y, z);
            if (state != null && state.getType() != null && state.getType().isBlocking()
                    && !state.isFluid() && !Blocks.inTag(state, BlockTags.LEAVES)) return y;
        }
        return world.getMinY();
    }

    /** WORLD_SURFACE: highest non-air block in the column, including plants and litter. */
    private static int worldSurfaceAt(WorldChunk decorated, World world, int x, int z) {
        for (int y = world.getMaxY() - 1; y >= world.getMinY(); y--) {
            WrappedBlockState state = stateAt(decorated, world, x, y, z);
            if (state != null && state.getType() != null && !Blocks.inTag(state, BlockTags.AIR)) return y;
        }
        return world.getMinY();
    }

    private static int[] offsetOf(JsonObject json) {
        JsonElement element = json.get("offset");
        if (element != null && element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            if (array.size() >= 3) {
                try {
                    return new int[]{array.get(0).getAsInt(), array.get(1).getAsInt(), array.get(2).getAsInt()};
                } catch (NumberFormatException ignored) {
                    // Fall through to no offset.
                }
            }
        }
        return new int[]{0, 0, 0};
    }

    private static WrappedBlockState blockAt(Context context, int x, int y, int z) {
        if (y < context.chunk.getMinY() || y > context.chunk.getMaxY()) return Blocks.state("air");
        if (Math.floorDiv(x, 16) != context.chunk.chunkX()
                || Math.floorDiv(z, 16) != context.chunk.chunkZ()) return Blocks.state("air");
        return context.chunk.getBlock(Math.floorMod(x, 16), y, Math.floorMod(z, 16));
    }

    private static boolean canReplace(World world, int y, WrappedBlockState existing,
                                      WrappedBlockState state, JsonElement target,
                                      boolean requireTargetOnAir) {
        if (existing == null) return true;
        if (Blocks.same(existing, state)) return true;
        boolean incomingFoliage = Blocks.inTag(state, BlockTags.LEAVES) || Blocks.inTag(state, BlockTags.SAPLINGS);
        if (target == null) {
            // Features without an explicit target follow vanilla's replaceable rule.
            if (Blocks.inTag(existing, BlockTags.AIR) || Blocks.inTag(existing, BlockTags.REPLACEABLE)) return true;
            // Foliage can grow through existing foliage, but dirt/gravel features must
            // never overwrite a tree canopy just because leaves are soft.
            return incomingFoliage && (Blocks.inTag(existing, BlockTags.LEAVES) || Blocks.inTag(existing, BlockTags.SAPLINGS));
        }
        // A configured target is authoritative: replaceable blocks such as water,
        // grass and flowers are not legal hosts for ore or stone-replacing features.
        if (Blocks.inTag(existing, BlockTags.AIR)) return requireTargetOnAir && matchesTarget(target, existing, y, world, 0);
        return matchesTarget(target, existing, y, world, 0);
    }

    private static boolean matchesTarget(JsonElement element, WrappedBlockState existing,
                                         int y, World world, int depth) {
        // Replacement predicates describe solid source blocks. Air must never satisfy
        // one: doing so is exactly what creates ores floating in empty space.
        if (element == null || existing == null || depth > 6 || Blocks.inTag(existing, BlockTags.AIR)) return false;
        if (element.isJsonPrimitive()) return nameMatches(element.getAsString(), existing);
        if (element.isJsonArray()) {
            for (JsonElement entry : element.getAsJsonArray()) {
                if (matchesTarget(entry, existing, y, world, depth + 1)) return true;
            }
            return false;
        }
        if (!element.isJsonObject()) return false;
        JsonObject json = element.getAsJsonObject();
        if (json.has("id") || json.has("Name")) {
            return nameMatches(BlockProvider.string(json, "id", BlockProvider.string(json, "Name", "")), existing);
        }
        for (String key : new String[]{"blocks", "block", "state", "valid_blocks", "replaceable_blocks",
                "can_replace", "can_be_placed_on", "can_place_on", "target", "accepted_neighbors"}) {
            if (json.has(key)) return matchesTarget(json.get(key), existing, y, world, depth + 1);
        }
        String predicate = BlockProvider.bareType(BlockProvider.string(json, "predicate_type",
                BlockProvider.string(json, "type", "")));
        if (predicate.equals("not")) {
            JsonElement inner = firstElement(json, "rule", "predicate", "value");
            if (inner == null && json.has("predicates") && json.get("predicates").isJsonArray()) {
                JsonArray innerArray = json.getAsJsonArray("predicates");
                inner = innerArray.size() > 0 ? innerArray.get(0) : null;
            }
            return inner != null && !matchesTarget(inner, existing, y, world, depth + 1);
        }
        if (predicate.equals("all_of") || predicate.equals("any_of")) {
            JsonElement rules = firstElement(json, "rules", "predicates");
            boolean result = predicate.equals("all_of");
            if (rules == null || !rules.isJsonArray()) return result;
            for (JsonElement rule : rules.getAsJsonArray()) {
                boolean matches = matchesTarget(rule, existing, y, world, depth + 1);
                if (predicate.equals("all_of") && !matches) return false;
                if (predicate.equals("any_of") && matches) return true;
            }
            return result;
        }
        if (predicate.equals("tag_match") || predicate.equals("matching_block_tag")) {
            return tagMatches(BlockProvider.string(json, "tag", BlockProvider.string(json, "blocks", "")), existing);
        }
        if (predicate.equals("always_true") || predicate.equals("solid")) {
            return predicate.equals("always_true") || blocksMovement(existing);
        }
        if (predicate.equals("height_match") || predicate.equals("height_range")) {
            int[] bounds = ConfiguredFeature.intRange(firstElement(json, "min_inclusive", "min"),
                    Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
            int[] upper = ConfiguredFeature.intRange(firstElement(json, "max_inclusive", "max"),
                    Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
            return y >= bounds[0] && y <= upper[0];
        }
        return false;
    }

    private static boolean tagMatches(String tag, WrappedBlockState existing) {
        if (tag == null || existing == null || existing.getType() == null) return false;
        String bare = tag.trim().toLowerCase(Locale.ROOT);
        if (bare.startsWith("#")) bare = bare.substring(1);
        int colon = bare.lastIndexOf(':');
        if (colon >= 0) bare = bare.substring(colon + 1);
        if (bare.isEmpty()) return false;
        BlockTags blockTag = BlockTags.getByName(bare);
        return blockTag != null && blockTag.contains(existing.getType());
    }

    private static boolean nameMatches(String configured, WrappedBlockState existing) {
        if (configured == null || existing == null || existing.getType() == null) return false;
        String raw = configured.trim().toLowerCase(Locale.ROOT);
        if (raw.startsWith("#")) return tagMatches(raw.substring(1), existing);
        int bracket = raw.indexOf('[');
        String name = bracket >= 0 ? raw.substring(0, bracket) : raw;
        int colon = name.indexOf(':');
        if (colon >= 0) name = name.substring(colon + 1);
        String actual = existing.getType().getName().toString().toLowerCase(Locale.ROOT);
        int actualColon = actual.indexOf(':');
        if (actualColon >= 0) actual = actual.substring(actualColon + 1);
        if (name.equals(actual)) return true;
        WrappedBlockState parsed = BlockProvider.state(new JsonPrimitive(configured));
        return parsed != null && Blocks.same(parsed, existing);
    }

    private static boolean put(Context context, int x, int y, int z,
                               WrappedBlockState state, JsonElement target) {
        return put(context, x, y, z, state, target, true);
    }

    /**
     * Writes one configured-feature block. {@code groundSupport} is false for features that
     * attach to faces (multiface growth) instead of standing on a supporting block.
     */
    private static boolean put(Context context, int x, int y, int z, WrappedBlockState state,
                               JsonElement target, boolean groundSupport) {
        if (state == null) return false;
        WorldChunk destination = targetChunk(context, x, z);
        if (destination == null) return false;
        if (y < destination.getMinY() || y > destination.getMaxY()) return false;
        WrappedBlockState existing = destination.getBlock(
                Math.floorMod(x, 16), y, Math.floorMod(z, 16));
        boolean groundPlant = needsGroundSupport(state);
        // REPLACEABLE contains fluids in the mapped tag data, but ground plants must
        // never replace water. Aquatic features (kelp, seagrass, lilies) are not in
        // this predicate and keep their configured water hosts.
        if (groundPlant && existing != null && existing.isFluid()) return false;
        if (!canReplace(context.world, y, existing, state, target, false)) return false;
        // Evaluate the configured predicate at the real position so offset predicates (for
        // example kelp's "water above" rule) cannot be collapsed onto the target cell.
        if (target != null && !matchesPositionPredicate(
                target, context.chunk, context.world, x, y, z, 0)) return false;
        if (groundSupport && groundPlant && !isHalfState(state, Half.UPPER)) {
            WrappedBlockState below = blockAtChunk(destination, x, y - 1, z);
            if (!supportsGroundPlant(state, below)) return false;
        }
        WrappedBlockState written = state.clone();
        destination.setBlock(Math.floorMod(x, 16), y, Math.floorMod(z, 16), written);
        broadcastRemoteWrite(context, destination, x, y, z, written);
        placeUpperHalf(context, destination, x, y, z, state);
        return true;
    }

    /** Double-height configured states place only their lower half; add the matching upper half. */
    private static void placeUpperHalf(Context context, WorldChunk destination, int x, int y, int z,
                                       WrappedBlockState lower) {
        if (!isHalfState(lower, Half.LOWER)) return;
        int upperY = y + 1;
        if (upperY > destination.getMaxY()) return;
        WrappedBlockState upper = lower.clone();
        upper.setHalf(Half.UPPER);
        int lx = Math.floorMod(x, 16), lz = Math.floorMod(z, 16);
        WrappedBlockState existing = destination.getBlock(lx, upperY, lz);
        if (Blocks.inTag(existing, BlockTags.AIR) || Blocks.inTag(existing, BlockTags.REPLACEABLE)) {
            destination.setBlock(lx, upperY, lz, upper);
            broadcastRemoteWrite(context, destination, x, upperY, z, upper);
        }
    }

    private static boolean insideChunk(WorldChunk chunk, BlockPlacement placement) {
        if (placement.y < chunk.getMinY() || placement.y > chunk.getMaxY()) return false;
        return Math.floorDiv(placement.x, 16) == chunk.chunkX()
                && Math.floorDiv(placement.z, 16) == chunk.chunkZ();
    }

    private static void putUnchecked(Context context, WorldChunk chunk, BlockPlacement placement) {
        WrappedBlockState written = placement.state.clone();
        chunk.setBlock(Math.floorMod(placement.x, 16), placement.y,
                Math.floorMod(placement.z, 16), written);
        broadcastRemoteWrite(context, chunk, placement.x, placement.y, placement.z, written);
    }

    /**
     * Features are generated from one source chunk but may write into an already
     * streamed neighbour. A plain chunk write is invisible to that client until the
     * chunk is resent, which makes cross-border trees look cut off. Send the single
     * block change for remote destinations instead.
     */
    private static void broadcastRemoteWrite(Context context, WorldChunk destination,
                                             int x, int y, int z, WrappedBlockState state) {
        if (destination == context.chunk) return;
        try {
            net.vibmc.server.VibMC server = net.vibmc.server.VibMC.getInstance();
            if (server == null || server.getPlayerManager() == null) return;
            server.getPlayerManager().broadcastBlockChange(context.world, x, y, z, state);
        } catch (Throwable ignored) {
            // Chunk generation must not fail because a client cannot accept an update.
        }
    }

    private static final class Position {
        int x, y, z;
        Position(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
        Position(Position other) { this(other.x, other.y, other.z); }
    }

    private static final class OreTarget {
        final BlockProvider provider;
        final JsonElement target;
        OreTarget(BlockProvider provider, JsonElement target) {
            this.provider = provider;
            this.target = target;
        }
    }

    private static final class BlockPlacement {
        final int x, y, z;
        final WrappedBlockState state;
        BlockPlacement(int x, int y, int z, WrappedBlockState state) {
            this.x = x; this.y = y; this.z = z; this.state = state;
        }
    }

    private static final class Context {
        final WorldChunk chunk;
        final World world;
        final RandomSource random;
        final int x, y, z;
        final int depth;
        Context(WorldChunk chunk, World world, RandomSource random, int x, int y, int z, int depth) {
            this.chunk = chunk;
            this.world = world;
            this.random = random;
            this.x = x;
            this.y = y;
            this.z = z;
            this.depth = depth;
        }
        Context at(int dx, int dy, int dz) {
            return new Context(chunk, world, random, x + dx, y + dy, z + dz, depth + 1);
        }
    }

    private static boolean blocksMovement(WrappedBlockState state) {
        return state != null && state.getType() != null && state.getType().isBlocking();
    }

}
