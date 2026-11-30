package net.vibmc.world.gen.vanilla.structure;

import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.gen.vanilla.Mth;
import net.vibmc.world.gen.vanilla.WorldgenRandom;
import net.vibmc.world.gen.vanilla.XoroshiroRandomSource;
import net.vibmc.world.gen.vanilla.structure.VanillaStructureCatalog.PoolEntry;
import net.vibmc.world.gen.vanilla.structure.VanillaStructureCatalog.StructureDefinition;
import net.vibmc.world.gen.vanilla.structure.VanillaStructureCatalog.StructureSet;
import net.vibmc.world.gen.vanilla.structure.VanillaStructureCatalog.TemplatePool;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Vanilla-data-driven structure placement, including template_pool jigsaw assembly. */
public final class VanillaStructureRegistry {
    private static final int MAX_SPAWN_SEARCH_CELLS = 64;
    private static final int MAX_JIGSAW_DEPTH = 8;
    private static final int MAX_JIGSAW_PIECES = 48;
    private static final int MAX_PIECES_PER_POOL = 6;
    private static final String NETHER = "nether";
    private static final String NETHER_TAG = "is_" + NETHER;
    private static final String OVERWORLD_TAG = "is_overworld";
    private static final String END_TAG = "is_end";
    private static final String NETHER_BIOME_TAG = "#minecraft:" + NETHER_TAG;
    private static volatile VanillaStructureCatalog catalog = VanillaStructureCatalog.empty();
    private static final Map<String, Candidate> candidateCache = new ConcurrentHashMap<>();
    private static final Map<String, int[]> spawnCache = new ConcurrentHashMap<>();

    private VanillaStructureRegistry() {}

    public static void reload() throws IOException {
        catalog = VanillaStructureCatalog.load();
        candidateCache.clear();
        spawnCache.clear();
    }

    /** Reloads from an explicit directory; used only by tests with synthetic fixtures. */
    public static void reloadFrom(Path root) {
        catalog = VanillaStructureCatalog.load(root);
        candidateCache.clear();
        spawnCache.clear();
    }

    public static void clear() {
        catalog = VanillaStructureCatalog.empty();
        candidateCache.clear();
        spawnCache.clear();
    }

    public static Map<String, Integer> registryCounts() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("templates", catalog.nbt().size());
        counts.put("pools", catalog.pools().size());
        counts.put("composites", catalog.sets().size());
        counts.put("structureSets", catalog.sets().size());
        counts.put("jigsawStarts", countJigsawStarts());
        counts.put("processorLists", catalog.processorLists().size());
        return Collections.unmodifiableMap(counts);
    }

    private static int countJigsawStarts() {
        int count = 0;
        for (StructureDefinition definition : catalog.structures().values()) {
            if (definition.startPool != null && !definition.startPool.isEmpty()) count++;
        }
        return count;
    }

    public static void decorate(WorldChunk chunk, World world) {
        if (world == null || world.environment() == WorldEnvironment.END) return;
        WorldEnvironment environment = world.environment();
        if (environment != WorldEnvironment.OVERWORLD && environment != WorldEnvironment.NETHER) return;
        for (StructureSet set : catalog.sets().values()) {
            VanillaStructureCatalog.Placement placement = set.placement;
            if (placement == null || !placement.randomSpread()) continue;
            int region = placement.spacing - placement.separation;
            if (region <= 0 || set.structures.isEmpty()) continue;
            int cellX = Math.floorDiv(chunk.chunkX(), region);
            int cellZ = Math.floorDiv(chunk.chunkZ(), region);
            Candidate candidate = candidate(world.seed(), set, cellX, cellZ);
            if (candidate == null || candidate.definition == null) continue;
            if (!isSeparated(world.seed(), set, cellX, cellZ, candidate)) continue;
            int centerX = candidate.chunkX * 16 + 8;
            int centerZ = candidate.chunkZ * 16 + 8;
            if (centerX < -30000000 || centerX > 30000000 || centerZ < -30000000 || centerZ > 30000000) continue;
            int surface = world.terrainSurfaceAt(centerX, centerZ);
            if (surface < world.getSeaLevel()) continue;
            String biome = world.biomeAtName(centerX, centerZ);
            if (!allowsBiome(set, candidate.definition, environment, biome)) continue;

            String startPool = candidate.definition.startPool;
            if (startPool != null && !startPool.isEmpty() && catalog.pools().containsKey(startPool)) {
                assembleJigsaw(chunk, candidate, set, startPool, surface);
                continue;
            }
            StructureNbt template = catalog.nbt().get(candidate.definition.id);
            if (template == null) continue;
            place(chunk, template, Collections.<StructureProcessor.Processor>emptyList(),
                    0, candidate.chunkX * 16 + 8 - template.sizeX() / 2,
                    surface, candidate.chunkZ * 16 + 8 - template.sizeZ() / 2);
        }
    }

    /**
     * Vendored structures declare {@code has_structure/...} tags without shipping the tag JSON,
     * so the nether dimension is inferred from the set/structure data itself and then checked
     * against the built-in {@code is_nether} biome tag. Overworld candidates keep the original
     * data-driven biome filter.
     */
    private static boolean allowsBiome(StructureSet set, StructureDefinition definition,
                                       WorldEnvironment environment, String biome) {
        boolean netherCandidate = isNetherCandidate(set, definition);
        if (environment == WorldEnvironment.NETHER) {
            if (declaresOtherDimension(definition.biomes) || !netherCandidate) return false;
            List<String> tags = new ArrayList<>(definition.biomes);
            tags.add(NETHER_BIOME_TAG);
            return VanillaStructureCatalog.biomeMatches(tags, biome);
        }
        return !netherCandidate && VanillaStructureCatalog.biomeMatches(definition.biomes, biome);
    }

    private static boolean isNetherCandidate(StructureSet set, StructureDefinition definition) {
        if (bareName(set.id).contains(NETHER)) return true;
        for (String tag : definition.biomes) {
            if (bareName(tag).contains(NETHER)) return true;
        }
        return false;
    }

    private static boolean declaresOtherDimension(Set<String> tags) {
        for (String tag : tags) {
            String bare = bareName(tag);
            if (bare.equals(OVERWORLD_TAG) || bare.equals(END_TAG)) return true;
        }
        return false;
    }

    /** Strips tag/namespace prefixes so both biome tags and structure-set ids compare by name. */
    private static String bareName(String value) {
        if (value == null) return "";
        String bare = value.toLowerCase(Locale.ROOT);
        if (bare.startsWith("#")) bare = bare.substring(1);
        int colon = bare.indexOf(':');
        if (colon >= 0) bare = bare.substring(colon + 1);
        int slash = bare.lastIndexOf('/');
        if (slash >= 0) bare = bare.substring(slash + 1);
        return bare;
    }

    private static void assembleJigsaw(WorldChunk chunk, Candidate candidate, StructureSet set,
                                       String startPool, int surface) {
        long[] hash = XoroshiroRandomSource.seedFromHashOf(
                "jigsaw:" + set.id + ":" + candidate.definition.id);
        XoroshiroRandomSource random = new XoroshiroRandomSource(
                Mth.getSeed(candidate.chunkX, 0, candidate.chunkZ) ^ hash[0] ^ set.placement.salt, hash[1]);
        PoolEntry root = pick(startPool, random);
        if (root == null) return;
        StructureNbt rootTemplate = catalog.nbt().get(root.element);
        if (rootTemplate == null) return;
        int rootRotation = random.nextInt(4) * 90;
        int[] rootSize = rotatedSize(rootTemplate, rootRotation);
        Piece rootPiece = new Piece(rootTemplate, catalog.processorLists().get(root.processors),
                rootRotation,
                candidate.chunkX * 16 + 8 - rootSize[0] / 2,
                surface,
                candidate.chunkZ * 16 + 8 - rootSize[1] / 2);
        List<Piece> pieces = new ArrayList<>();
        pieces.add(rootPiece);
        Set<String> origins = new HashSet<>();
        origins.add(rootPiece.originX + ":" + rootPiece.baseY + ":" + rootPiece.originZ);
        ArrayDeque<Connector> queue = new ArrayDeque<>();
        enqueue(queue, rootPiece, 0);

        Map<String, Integer> poolCounts = new HashMap<>();
        while (!queue.isEmpty() && pieces.size() < MAX_JIGSAW_PIECES) {
            Connector connector = queue.poll();
            if (connector.depth >= MAX_JIGSAW_DEPTH) continue;
            TemplatePool pool = catalog.pools().get(connector.target);
            if (pool == null) continue;
            int used = poolCounts.getOrDefault(connector.target, 0);
            if (used >= MAX_PIECES_PER_POOL) continue;
            PoolEntry entry = pick(pool, random);
            if (entry == null) continue;
            StructureNbt template = catalog.nbt().get(entry.element);
            if (template == null) continue;
            Attachment attachment = attach(template, entry.processors, connector, random, origins);
            if (attachment == null) continue;
            pieces.add(attachment.piece);
            origins.add(attachment.piece.originX + ":" + attachment.piece.baseY + ":" + attachment.piece.originZ);
            poolCounts.put(connector.target, used + 1);
            enqueue(queue, attachment.piece, connector.depth + 1);
        }

        for (Piece piece : pieces) {
            place(chunk, piece.template, piece.processors, piece.rotation,
                    piece.originX, piece.baseY, piece.originZ);
        }
    }

    private static PoolEntry pick(String poolId, XoroshiroRandomSource random) {
        TemplatePool pool = catalog.pools().get(poolId);
        return pool == null ? null : pick(pool, random);
    }

    private static PoolEntry pick(TemplatePool pool, XoroshiroRandomSource random) {
        int total = 0;
        for (PoolEntry entry : pool.entries) if (entry.weight > 0) total += entry.weight;
        if (total <= 0) return null;
        int roll = random.nextInt(total);
        for (PoolEntry entry : pool.entries) {
            if (entry.weight <= 0) continue;
            roll -= entry.weight;
            if (roll < 0) return entry;
        }
        return pool.entries.get(pool.entries.size() - 1);
    }

    private static Attachment attach(StructureNbt template, String processorId, Connector connector,
                                     XoroshiroRandomSource random, Set<String> origins) {
        int start = random.nextInt(4);
        for (int step = 0; step < 4; step++) {
            int rotation = (start + step) % 4 * 90;
            for (StructureNbt.Jigsaw joint : template.jigsaws()) {
                if (!connector.target.equals(joint.name)) continue;
                BlockFace rotated = StructureRotation.rotateFacing(joint.facing, rotation);
                if (rotated != connector.facing.getOppositeFace()) continue;
                int[] local = StructureRotation.rotateXZ(joint.x, joint.z,
                        template.sizeX(), template.sizeZ(), rotation);
                Piece piece = new Piece(template, catalog.processorLists().get(processorId), rotation,
                        connector.x + connector.facing.getModX() - local[0],
                        connector.y - joint.y,
                        connector.z + connector.facing.getModZ() - local[1]);
                String origin = piece.originX + ":" + piece.baseY + ":" + piece.originZ;
                if (origins.contains(origin)) continue;
                return new Attachment(piece);
            }
        }
        return null;
    }

    private static void enqueue(ArrayDeque<Connector> queue, Piece piece, int depth) {
        for (StructureNbt.Jigsaw joint : piece.template.jigsaws()) {
            if (joint.target.isEmpty()) continue;
            int[] local = StructureRotation.rotateXZ(joint.x, joint.z,
                    piece.template.sizeX(), piece.template.sizeZ(), piece.rotation);
            // Vertical jigsaw joints are ignored: this generator attaches horizontally only.
            if (joint.facing == BlockFace.UP || joint.facing == BlockFace.DOWN) continue;
            queue.add(new Connector(piece.originX + local[0], piece.baseY + joint.y,
                    piece.originZ + local[1], joint.target,
                    StructureRotation.rotateFacing(joint.facing, piece.rotation), depth));
        }
    }

    private static int[] rotatedSize(StructureNbt template, int rotation) {
        int turn = StructureRotation.normalize(rotation);
        return turn == 90 || turn == 270
                ? new int[]{template.sizeZ(), template.sizeX()}
                : new int[]{template.sizeX(), template.sizeZ()};
    }

    private static void place(WorldChunk chunk, StructureNbt template,
                              List<StructureProcessor.Processor> processors, int rotation,
                              int originX, int baseY, int originZ) {
        XoroshiroRandomSource processorRandom = new XoroshiroRandomSource(
                Mth.getSeed(originX, baseY, originZ), 0x51ed270bL);
        for (StructureNbt.Block block : template.blocks()) {
            int[] local = StructureRotation.rotateXZ(block.x, block.z,
                    template.sizeX(), template.sizeZ(), rotation);
            int worldX = originX + local[0];
            int worldY = baseY + block.y;
            int worldZ = originZ + local[1];
            if (worldY < chunk.getMinY() || worldY >= chunk.getMaxY()
                    || Math.floorDiv(worldX, 16) != chunk.chunkX()
                    || Math.floorDiv(worldZ, 16) != chunk.chunkZ()) continue;
            WrappedBlockState existing = chunk.getBlock(Math.floorMod(worldX, 16), worldY,
                    Math.floorMod(worldZ, 16));
            if (Blocks.isNamed(existing, "bedrock")) continue;
            WrappedBlockState state = StructureProcessor.applyAll(processors, block, rotation, processorRandom);
            chunk.setBlock(Math.floorMod(worldX, 16), worldY, Math.floorMod(worldZ, 16), state);
        }
    }

    /** Deterministic spawn candidate derived from the same random_spread cells as generation. */
    public static int[] spawnPoint(World world) {
        if (world == null || world.environment() != WorldEnvironment.OVERWORLD) return null;
        String key = world.name() + ":" + world.seed() + ":" + world.environment();
        int[] cached = spawnCache.get(key);
        if (cached != null) return cached.clone();
        List<StructureSet> sets = new ArrayList<>(catalog.sets().values());
        Collections.sort(sets, (a, b) -> a.id.compareTo(b.id));
        for (StructureSet set : sets) {
            if (set.placement == null || !set.placement.randomSpread()) continue;
            int region = set.placement.spacing - set.placement.separation;
            if (region <= 0) continue;
            for (int cellZ = -MAX_SPAWN_SEARCH_CELLS; cellZ <= MAX_SPAWN_SEARCH_CELLS; cellZ++) {
                for (int cellX = -MAX_SPAWN_SEARCH_CELLS; cellX <= MAX_SPAWN_SEARCH_CELLS; cellX++) {
                    Candidate candidate = candidate(world.seed(), set, cellX, cellZ);
                    if (candidate == null || candidate.definition == null) continue;
                    if (!isSeparated(world.seed(), set, cellX, cellZ, candidate)) continue;
                    int centerX = candidate.chunkX * 16 + 8;
                    int centerZ = candidate.chunkZ * 16 + 8;
                    if (world.terrainSurfaceAt(centerX, centerZ) < world.getSeaLevel()) continue;
                    if (!VanillaStructureCatalog.biomeMatches(candidate.definition.biomes,
                            world.biomeAtName(centerX, centerZ))) continue;
                    int[] result = new int[]{centerX, centerZ};
                    spawnCache.put(key, result.clone());
                    return result;
                }
            }
        }
        return null;
    }

    private static boolean isSeparated(long seed, StructureSet set, int cellX, int cellZ, Candidate self) {
        int region = set.placement.spacing - set.placement.separation;
        int separation = set.placement.separation;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dz == 0) continue;
                Candidate other = candidate(seed, set, cellX + dx, cellZ + dz);
                if (other == null) continue;
                int distanceX = Math.abs(other.chunkX - self.chunkX);
                int distanceZ = Math.abs(other.chunkZ - self.chunkZ);
                if (distanceX < separation && distanceZ < separation) return false;
            }
        }
        // Different sets also need to stay apart. A coarse origin check uses the world seed
        // and each set's own salt, so it is stable without generating their chunks.
        for (StructureSet other : catalog.sets().values()) {
            if (other == set || other.placement == null || !other.placement.randomSpread()) continue;
            int otherRegion = other.placement.spacing - other.placement.separation;
            if (otherRegion <= 0) continue;
            int otherCellX = Math.floorDiv(self.chunkX, otherRegion);
            int otherCellZ = Math.floorDiv(self.chunkZ, otherRegion);
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    Candidate otherCandidate = candidate(seed, other, otherCellX + dx, otherCellZ + dz);
                    if (otherCandidate == null) continue;
                    int distanceX = Math.abs(otherCandidate.chunkX - self.chunkX);
                    int distanceZ = Math.abs(otherCandidate.chunkZ - self.chunkZ);
                    if (distanceX < Math.min(separation, other.placement.separation)
                            && distanceZ < Math.min(separation, other.placement.separation)) return false;
                }
            }
        }
        return true;
    }

    private static Candidate candidate(long worldSeed, StructureSet set, int cellX, int cellZ) {
        String key = worldSeed + ":" + set.id + ":" + cellX + ":" + cellZ;
        Candidate cached = candidateCache.get(key);
        if (cached != null) return cached;
        VanillaStructureCatalog.Placement placement = set.placement;
        int region = placement.spacing - placement.separation;
        WorldgenRandom random = new WorldgenRandom(worldSeed);
        random.setLargeFeatureWithSalt(worldSeed, cellX, cellZ, placement.salt);
        int totalWeight = 0;
        for (VanillaStructureCatalog.StructureEntry entry : set.structures) {
            if (entry.weight > 0) totalWeight += entry.weight;
        }
        if (totalWeight <= 0) return null;
        int pick = random.nextInt(totalWeight);
        StructureDefinition selected = null;
        for (VanillaStructureCatalog.StructureEntry entry : set.structures) {
            if (entry.weight <= 0) continue;
            pick -= entry.weight;
            if (pick < 0) {
                selected = catalog.structures().get(entry.structure);
                break;
            }
        }
        int spreadX, spreadZ;
        if (placement.triangularSpread() && region > 1) {
            spreadX = (random.nextInt(region) + random.nextInt(region)) / 2;
            spreadZ = (random.nextInt(region) + random.nextInt(region)) / 2;
        } else {
            spreadX = random.nextInt(region);
            spreadZ = random.nextInt(region);
        }
        int chunkX = cellX * region + placement.offsetX + spreadX;
        int chunkZ = cellZ * region + placement.offsetZ + spreadZ;
        Candidate result = new Candidate(chunkX, chunkZ, selected);
        candidateCache.put(key, result);
        return result;
    }

    private static final class Candidate {
        final int chunkX, chunkZ;
        final StructureDefinition definition;
        Candidate(int chunkX, int chunkZ, StructureDefinition definition) {
            this.chunkX = chunkX; this.chunkZ = chunkZ; this.definition = definition;
        }
    }

    private static final class Piece {
        final StructureNbt template;
        final List<StructureProcessor.Processor> processors;
        final int rotation, originX, baseY, originZ;
        Piece(StructureNbt template, List<StructureProcessor.Processor> processors, int rotation,
              int originX, int baseY, int originZ) {
            this.template = template; this.processors = processors; this.rotation = rotation;
            this.originX = originX; this.baseY = baseY; this.originZ = originZ;
        }
    }

    private static final class Connector {
        final int x, y, z, depth;
        final String target;
        final BlockFace facing;
        Connector(int x, int y, int z, String target, BlockFace facing, int depth) {
            this.x = x; this.y = y; this.z = z; this.target = target;
            this.facing = facing; this.depth = depth;
        }
    }

    private static final class Attachment {
        final Piece piece;
        Attachment(Piece piece) { this.piece = piece; }
    }
}
