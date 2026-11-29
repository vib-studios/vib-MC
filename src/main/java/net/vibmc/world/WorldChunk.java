package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import net.vibmc.world.gen.TerrainGenerator;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.biome.Biome;
import com.github.retrooper.packetevents.protocol.world.biome.Biomes;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.vibmc.world.gen.vanilla.VanillaAquifer;
import net.vibmc.world.gen.vanilla.feature.VanillaFeatureRegistry;
import net.vibmc.world.gen.vanilla.structure.BlockStateResolver;
import net.vibmc.world.gen.vanilla.structure.VanillaStructureRegistry;

public class WorldChunk {
    public static final int MIN_Y = -64;
    public static final int MAX_Y = 320; // exclusive
    public static final int DEFAULT_WORLD_HEIGHT = MAX_Y - MIN_Y; // 384
    private static final int SEA_LEVEL = 63;
    private static final Map<Long, VanillaAquifer> AQUIFERS = new ConcurrentHashMap<Long, VanillaAquifer>();

    private final World world;
    private final int chunkX;
    private final int chunkZ;
    private final int minY;
    private final int worldHeight;
    private final WrappedBlockState[] blocks;

    /** Set whenever blocks change, cleared once the chunk has been written to disk. */
    private volatile boolean dirty;
    /** True while a snapshot of this chunk is being written to disk. */
    private volatile boolean saveInFlight;
    /** Manager that currently owns this chunk, if loaded. */
    private volatile ChunkManager manager;
    /** Set when removed from the manager cache; mutations must re-register to avoid data loss. */
    private volatile boolean evicted;
    /** False for terrain-only neighbours created to receive cross-chunk feature blocks. */
    private volatile boolean featuresDecorated = true;

    private WorldChunk(World world, int chunkX, int chunkZ) {
        this.world = world;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        // Stored chunks can be rebuilt without a live World (e.g. structure preflight tests).
        // Fall back to the vanilla overworld height model in that case so the -64..319
        // migration does not reintroduce a null dereference here.
        this.minY = world != null ? world.getMinY() : MIN_Y;
        this.worldHeight = world != null ? world.worldHeight() : DEFAULT_WORLD_HEIGHT;
        this.blocks = new WrappedBlockState[16 * 16 * worldHeight];
        Arrays.fill(blocks, Blocks.state("air"));
    }

    public int minY() { return minY; }
    public int worldHeight() { return worldHeight; }
    /** Inclusive top block Y. */
    public int maxY() { return minY + worldHeight - 1; }
    public int getMinY() { return minY; }
    /** Exclusive upper bound. */
    public int getMaxY() { return minY + worldHeight; }

    /** Rebuilds a chunk from previously saved block data instead of regenerating it. */
    public static WorldChunk fromStored(World world, int chunkX, int chunkZ, WrappedBlockState[] stored) {
        WorldChunk chunk = new WorldChunk(world, chunkX, chunkZ);
        System.arraycopy(stored,0,chunk.blocks,0,chunk.blocks.length);
        chunk.dirty = false;
        return chunk;
    }

    void attachToManager(ChunkManager manager) {
        this.manager = manager;
        this.evicted = false;
    }

    public boolean featuresDecorated() { return featuresDecorated; }

    public void markFeaturesDecorated() { this.featuresDecorated = true; }

    synchronized void markEvicted() {
        this.evicted = true;
    }

    synchronized void clearEvicted() {
        this.evicted = false;
    }

    private void reregisterIfEvicted() {
        ChunkManager owner;
        boolean shouldRegister;
        synchronized (this) {
            shouldRegister = evicted && (dirty || saveInFlight);
            owner = manager;
        }
        if (shouldRegister && owner != null) {
            owner.reregisterEvictedChunk(this);
        }
    }

    public static WorldChunk generate(World world, int chunkX, int chunkZ) {
        return generate(world, chunkX, chunkZ, true);
    }

    /** Generates terrain and structures; feature decoration is skipped when requested. */
    public static WorldChunk generate(World world, int chunkX, int chunkZ, boolean decorateFeatures) {
        WorldChunk chunk = new WorldChunk(world, chunkX, chunkZ);
        chunk.featuresDecorated = decorateFeatures;
        TerrainGenerator terrain = world.terrain();
        if (world.isFlat() && world.environment() == WorldEnvironment.OVERWORLD) {
            generateFlat(chunk);
        } else {
            switch (world.environment()) {
                case NETHER:
                    generateNether(chunk);
                    break;
                case END:
                    generateEnd(chunk, world.endTerrain());
                    break;
                default:
                    generateOverworld(chunk, terrain);
            }
        }
        if (world.generateStructures()) {
            VanillaStructureRegistry.decorate(chunk, world);
            if (decorateFeatures) VanillaFeatureRegistry.decorate(chunk, world);
        }
        chunk.featuresDecorated = decorateFeatures;
        // Kelp is generated by the vendored `kelp_cold`/`kelp_warm` placed features. The old
        // terrain-height pass put one kelp at a fixed y in every water column and ignored biome,
        // stability and cannot_support_kelp predicates.
        return chunk;
    }

    private static void generateFlat(WorldChunk chunk) {
        int minY = chunk.getMinY();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                chunk.setBlock(x, minY, z, Blocks.state("bedrock"));
                chunk.setBlock(x, minY + 1, z, Blocks.state("dirt"));
                chunk.setBlock(x, minY + 2, z, Blocks.state("dirt"));
                chunk.setBlock(x, minY + 3, z, Blocks.state("grass_block"));
            }
        }
    }

    private static void generateOverworld(WorldChunk chunk, TerrainGenerator terrain) {
        final int seaLevel = chunk.world.getSeaLevel();
        final int minY = chunk.minY;
        final int maxY = chunk.getMaxY();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int worldX = chunk.chunkX * 16 + x;
                int worldZ = chunk.chunkZ * 16 + z;
                int surface = chunk.world.terrainSurfaceAt(worldX, worldZ);
                placeBedrock(chunk, terrain, x, z, worldX, worldZ);
                for (int y = minY + 1; y < surface - 3 && y < maxY; y++) {
                    if (y < minY + 5 && Blocks.same(chunk.getBlock(x, y, z), Blocks.state("bedrock"))) {
                        continue;
                    }
                    if (y > minY + 4 && y < surface - 5 && isCave(terrain, worldX, y, worldZ)) {
                        // Seeded aquifers decide whether a cave void is dry, water-filled or
                        // a deep lava pocket. A flat y < 0 lava fill made every cave a lake.
                        VanillaAquifer aquifer = aquiferFor(chunk.world.seed());
                        chunk.setBlock(x, y, z, aquifer.fluidAt(worldX, y, worldZ));
                        continue;
                    }
                    chunk.setBlock(x, y, z, oreOrStone(terrain, worldX, y, worldZ, chunk.world.biomeAt(worldX, worldZ)));
                }
                Biome biome = chunk.world.biomeAt(worldX, worldZ);
                boolean desert = Biomes.DESERT.equals(biome) || Biomes.BEACH.equals(biome);
                boolean badlands = isBadlands(biome);
                boolean river = Biomes.RIVER.equals(biome) || Biomes.FROZEN_RIVER.equals(biome);
                boolean underwater = surface < seaLevel;
                boolean shore = !underwater && surface <= seaLevel + 1;
                boolean riverBed = river && surface <= seaLevel;
                WrappedBlockState top;
                WrappedBlockState subsurface;
                if (badlands) {
                    top = badlandsSurface(terrain, worldX, worldZ, surface);
                    subsurface = Blocks.state("terracotta");
                } else {
                    top = desert || shore ? Blocks.state("sand") : Blocks.state("grass_block");
                    subsurface = desert || shore ? Blocks.state("sand") : Blocks.state("dirt");
                }
                if (underwater || riverBed) {
                    top = Blocks.state("sand");
                    subsurface = Blocks.state("sand");
                    int floorHash = terrain.hash(worldX + 0x47A17, worldZ - 0x13C5D);
                    int pick = Math.floorMod(floorHash, 8);
                    if (pick < 3) {
                        top = Blocks.state("gravel");
                        subsurface = Blocks.state("gravel");
                    } else if (pick < 5) {
                        top = Blocks.state("dirt");
                        subsurface = Blocks.state("dirt");
                    }
                }
                if (!underwater && !desert && !badlands && !river && surface == seaLevel + 1) {
                    top = Blocks.state("sand");
                    subsurface = Blocks.state("sand");
                }
                for (int y = Math.max(minY + 1, surface - 3); y < surface && y < maxY; y++) {
                    if (Blocks.same(chunk.getBlock(x, y, z), Blocks.state("bedrock"))) continue;
                    chunk.setBlock(x, y, z, subsurface);
                }
                if (surface >= minY && surface < maxY && !Blocks.same(chunk.getBlock(x, surface, z), Blocks.state("bedrock"))) {
                    chunk.setBlock(x, surface, z, top);
                }
                boolean freezeSurface = Biomes.FROZEN_RIVER.equals(biome)
                        || Biomes.FROZEN_OCEAN.equals(biome)
                        || Biomes.DEEP_FROZEN_OCEAN.equals(biome)
                        || Biomes.SNOWY_BEACH.equals(biome);
                for (int y = surface + 1; y <= seaLevel && y < maxY; y++) {
                    if (freezeSurface && y == seaLevel) {
                        chunk.setBlock(x, y, z, Blocks.state("ice"));
                    } else {
                        chunk.setBlock(x, y, z, Blocks.state("water"));
                    }
                }
                boolean snowy = Biomes.SNOWY_SLOPES.equals(biome)
                        || (Biomes.FROZEN_RIVER.equals(biome) && surface > seaLevel);
                if (snowy && surface >= seaLevel && surface + 1 < maxY
                        && Blocks.same(chunk.getBlock(x, surface + 1, z), Blocks.state("air"))) {
                    chunk.setBlock(x, surface + 1, z, Blocks.state("snow"));
                }
                if (surface >= seaLevel - 1) {
                    decorateSurface(chunk, terrain, x, z, worldX, worldZ, surface, biome, seaLevel);
                }
            }
        }
    }

    private static VanillaAquifer aquiferFor(long seed) {
        VanillaAquifer aquifer = AQUIFERS.get(seed);
        if (aquifer == null) {
            VanillaAquifer created = new VanillaAquifer(seed);
            VanillaAquifer existing = AQUIFERS.putIfAbsent(seed, created);
            aquifer = existing == null ? created : existing;
        }
        return aquifer;
    }

    private static boolean isBadlands(Biome biome) {
        return Biomes.BADLANDS.equals(biome) || Biomes.ERODED_BADLANDS.equals(biome)
                || Biomes.WOODED_BADLANDS.equals(biome) || Biomes.BADLANDS_PLATEAU.equals(biome)
                || Biomes.MODIFIED_BADLANDS_PLATEAU.equals(biome)
                || Biomes.WOODED_BADLANDS_PLATEAU.equals(biome)
                || Biomes.MODIFIED_WOODED_BADLANDS_PLATEAU.equals(biome);
    }

    /** Deterministic terracotta banding; badlands must never use the grass/dirt surface pair. */
    private static WrappedBlockState badlandsSurface(TerrainGenerator terrain, int x, int z, int surface) {
        int band = surface + Math.floorMod(terrain.hash(x + 0x5F3A1, z - 0x1D9C7), 9) - 4;
        if (band >= 112) return Blocks.state("orange_terracotta");
        if (band >= 96) return Blocks.state("red_terracotta");
        if (band >= 80) return Blocks.state("yellow_terracotta");
        if (band >= 64) return Blocks.state("white_terracotta");
        if (band >= 48) return Blocks.state("brown_terracotta");
        return Blocks.state("terracotta");
    }

    private static void placeBedrock(WorldChunk chunk, TerrainGenerator terrain, int x, int z, int worldX, int worldZ) {
        int minY = chunk.minY;
        chunk.setBlock(x, minY, z, Blocks.state("bedrock"));
        for (int dy = 1; dy <= 4; dy++) {
            int y = minY + dy;
            int chance = 5 - dy; // dy=1:4/5, dy=4:1/5
            if (Math.floorMod(terrain.hash(worldX + dy * 131, worldZ - dy * 17), 5) < chance) {
                chunk.setBlock(x, y, z, Blocks.state("bedrock"));
            }
        }
    }

    private static void placeBedrockCeiling(WorldChunk chunk, TerrainGenerator terrain, int x, int z, int worldX, int worldZ) {
        int top = chunk.maxY(); // inclusive
        chunk.setBlock(x, top, z, Blocks.state("bedrock"));
        for (int y = top - 4; y <= top - 1; y++) {
            int chance = y - (top - 5); // top-1:4/5 ... top-4:1/5
            if (Math.floorMod(terrain.hash(worldX - y * 131, worldZ + y * 17), 5) < chance) {
                chunk.setBlock(x, y, z, Blocks.state("bedrock"));
            }
        }
    }

    /**
     * Deterministic lightweight surface decoration. This is intentionally small and parity-safe:
     * it adds common vegetation/resources missing from barren worlds without introducing
     * cross-chunk lookups or large feature pipelines.
     */
    private static void decorateSurface(WorldChunk chunk, TerrainGenerator terrain, int x, int z,
                                        int worldX, int worldZ, int surface, Biome biome, int seaLevel) {
        int above = surface + 1;
        if (above >= chunk.getMaxY()) return;
        WrappedBlockState ground = chunk.getBlock(x, surface, z);
        WrappedBlockState atAbove = chunk.getBlock(x, above, z);
        if (Biomes.DESERT.equals(biome)) {
            decorateDesert(chunk, terrain, x, z, worldX, worldZ, surface);
            return;
        }
        if (surface < seaLevel) {
            if (Blocks.same(atAbove, Blocks.state("water"))) {
                int seaHash = terrain.hash(worldX + 0x5EA6, worldZ - 0x6A55);
                if ((seaHash & 0xffff) / 65535.0 <= 0.08) {
                    chunk.setBlock(x, above, z, Blocks.state("seagrass"));
                }
            }
            return;
        }
        if (!Blocks.same(atAbove, Blocks.state("air"))) return;

        if (Biomes.SNOWY_PLAINS.equals(biome) || Biomes.SNOWY_TAIGA.equals(biome)
                || Biomes.SNOWY_BEACH.equals(biome)) {
            int snowHash = terrain.hash(worldX + 0x510A, worldZ - 0x510B);
            if ((snowHash & 0xffff) / 65535.0 <= 0.85
                    && (Blocks.same(ground, Blocks.state("grass_block")) || Blocks.same(ground, Blocks.state("dirt"))
                        || Blocks.same(ground, Blocks.state("sand")))) {
                chunk.setBlock(x, above, z, Blocks.state("snow"));
            }
            return;
        }

        // Surface plants are placed by biome JSON features (flowers, grass, melons,
        // pumpkins, mushrooms, sugar cane). The old hardcoded roll here placed them
        // in the wrong biomes and ignored the feature seed/target rules.
        if (Biomes.BEACH.equals(biome)) {
            int beachHash = terrain.hash(worldX + 0xB3AC, worldZ - 0xCA1E);
            if ((beachHash & 0xffff) / 65535.0 <= 0.03) {
                maybePlaceSugarCane(chunk, terrain, x, z, worldX, worldZ, surface, seaLevel);
            }
        }
    }

    private static void decorateDesert(WorldChunk chunk, TerrainGenerator terrain, int x, int z,
                                       int worldX, int worldZ, int surface) {
        int cactusHash = terrain.hash(worldX + 0x0CAC, worldZ - 0x0705);
        if ((cactusHash & 0xffff) / 65535.0 <= 0.02) {
            boolean clear = true;
            // Vanilla cacti refuse to grow against a neighbour, which is what keeps them isolated.
            for (int[] offset : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                if (terrain.getHeight(worldX + offset[0], worldZ + offset[1]) > surface) {
                    clear = false;
                    break;
                }
            }
            if (clear) {
                int height = 1 + Math.floorMod(cactusHash >>> 8, 3);
                for (int y = 1; y <= height && surface + y < chunk.getMaxY(); y++) {
                    chunk.setBlock(x, surface + y, z, Blocks.state("cactus"));
                }
                return;
            }
        }
        int bushHash = terrain.hash(worldX + 0xDEAD, worldZ - 0xB05E);
        if ((bushHash & 0xffff) / 65535.0 <= 0.015 && surface + 1 < chunk.getMaxY()) {
            chunk.setBlock(x, surface + 1, z, Blocks.state("dead_bush"));
        }
    }

    private static void maybePlaceSugarCane(WorldChunk chunk, TerrainGenerator terrain, int x, int z,
                                            int worldX, int worldZ, int surface, int seaLevel) {
        if (surface < seaLevel || surface > seaLevel + 2 || surface + 1 >= chunk.getMaxY()) return;
        WrappedBlockState ground = chunk.getBlock(x, surface, z);
        if (!Blocks.same(ground, Blocks.state("grass_block")) && !Blocks.same(ground, Blocks.state("dirt"))
                && !Blocks.same(ground, Blocks.state("sand"))) return;
        boolean adjacentWater = false;
        for (int[] offset : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int nx = worldX + offset[0];
            int nz = worldZ + offset[1];
            if (Math.floorDiv(nx, 16) != chunk.chunkX() || Math.floorDiv(nz, 16) != chunk.chunkZ()) continue;
            int lx = Math.floorMod(nx, 16);
            int lz = Math.floorMod(nz, 16);
            if (Blocks.isNamed(chunk.getBlock(lx, surface, lz), "water")) {
                adjacentWater = true;
                break;
            }
        }
        if (!adjacentWater) return;
        int caneHash = terrain.hash(worldX + 0xCA11E, worldZ - 0x5A6A);
        if ((caneHash & 0xffff) / 65535.0 > 0.12) return;
        int height = 1 + Math.floorMod(caneHash >>> 8, 3);
        for (int y = 1; y <= height && surface + y < chunk.getMaxY(); y++) {
            if (!Blocks.inTag(chunk.getBlock(x, surface + y, z), BlockTags.AIR)) break;
            chunk.setBlock(x, surface + y, z, Blocks.state("sugar_cane"));
        }
    }

    private static void generateNether(WorldChunk chunk) {
        net.vibmc.world.gen.vanilla.VanillaNetherTerrain nether = chunk.world.netherTerrain();
        final int minY = Math.max(chunk.getMinY(), 0);
        final int genMaxY = Math.min(chunk.getMaxY(), 128); // vanilla nether noise height 128
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int worldX = chunk.chunkX * 16 + x;
                int worldZ = chunk.chunkZ * 16 + z;
                String biome = chunk.world.biomeAtName(worldX, worldZ);
                WrappedBlockState surface = netherSurfaceBlock(biome);
                int terrainSurface = chunk.world.terrainSurfaceAt(worldX, worldZ);
                for (int y = minY; y < genMaxY; y++) {
                    if (nether.isBedrockFloor(worldX, y, worldZ) || nether.isBedrockRoof(worldX, y, worldZ)) {
                        chunk.setBlock(x, y, z, Blocks.state("bedrock"));
                    } else if (nether.isSolid(worldX, y, z)) {
                        boolean biomeSurface = y <= terrainSurface && y >= terrainSurface - 2;
                        chunk.setBlock(x, y, z, biomeSurface ? surface : Blocks.state("netherrack"));
                    } else if (y < 32) {
                        // Nether default fluid is lava (sea_level=32 in settings; aquifer disabled in nether)
                        chunk.setBlock(x, y, z, Blocks.state("lava"));
                    }
                }
            }
        }
    }

    /** Resolves the top three blocks of a nether column from the climate-selected biome. */
    private static WrappedBlockState netherSurfaceBlock(String biomeName) {
        String block;
        if (isBiome(biomeName, "soul_sand_valley")) {
            block = "minecraft:soul_sand";
        } else if (isBiome(biomeName, "crimson_forest")) {
            block = "minecraft:crimson_nylium";
        } else if (isBiome(biomeName, "warped_forest")) {
            block = "minecraft:warped_nylium";
        } else if (isBiome(biomeName, "basalt_deltas")) {
            block = "minecraft:basalt";
        } else {
            block = "minecraft:netherrack";
        }
        WrappedBlockState resolved = BlockStateResolver.resolve(block, Collections.<String, String>emptyMap());
        return resolved != null ? resolved : Blocks.state("netherrack");
    }

    private static boolean isBiome(String biomeName, String suffix) {
        return biomeName != null && (biomeName.equals(suffix) || biomeName.endsWith(":" + suffix));
    }

    private static void generateEnd(WorldChunk chunk, net.vibmc.world.gen.EndTerrainGenerator end) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int worldX = chunk.chunkX * 16 + x;
                int worldZ = chunk.chunkZ * 16 + z;
                for (int y = chunk.minY; y <= chunk.getMaxY(); y++) {
                    if (end.isSolid(worldX, y, worldZ)) {
                        chunk.setBlock(x, y, z, Blocks.state("end_stone"));
                    }
                }
            }
        }
        placeEndSpawnPlatform(chunk);
    }

    /**
     * Vanilla End platform feature (minecraft:end_platform) at [100,49,0]: a 5x5 obsidian floor
     * with three blocks of air above. Only the chunk-local intersection is touched.
     */
    private static void placeEndSpawnPlatform(WorldChunk chunk) {
        int minX = chunk.chunkX * 16;
        int minZ = chunk.chunkZ * 16;
        for (int dx = -2; dx <= 2; dx++) {
            int worldX = 100 + dx;
            int localX = worldX - minX;
            if (localX < 0 || localX >= 16) continue;
            for (int dz = -2; dz <= 2; dz++) {
                int worldZ = dz;
                int localZ = worldZ - minZ;
                if (localZ < 0 || localZ >= 16) continue;
                if (48 >= chunk.minY && 48 <= chunk.getMaxY()) chunk.setBlock(localX, 48, localZ, Blocks.state("obsidian"));
                for (int y = 49; y <= 51; y++) {
                    if (y >= chunk.minY && y <= chunk.getMaxY()) chunk.setBlock(localX, y, localZ, Blocks.state("air"));
                }
            }
        }
    }

    private static boolean isCave(TerrainGenerator terrain, int x, int y, int z) {
        return caveNoise(terrain, x * 0.075, y * 0.09, z * 0.075) > 0.52;
    }

    private static double caveNoise(TerrainGenerator terrain, double x, double y, double z) {
        int ix=(int)Math.floor(x), iy=(int)Math.floor(y), iz=(int)Math.floor(z);
        double fx=smooth(x-ix), fy=smooth(y-iy), fz=smooth(z-iz);
        double[] values=new double[8]; int n=0;
        for(int dy=0;dy<=1;dy++)for(int dz=0;dz<=1;dz++)for(int dx=0;dx<=1;dx++){
            int hash=terrain.hash(ix+dx+(iy+dy)*19349663,iz+dz+(iy+dy)*83492791);
            values[n++]=(hash/(double)Integer.MAX_VALUE)*2.0-1.0;
        }
        double x00=lerp(values[0],values[1],fx),x01=lerp(values[2],values[3],fx);
        double x10=lerp(values[4],values[5],fx),x11=lerp(values[6],values[7],fx);
        return lerp(lerp(x00,x01,fz),lerp(x10,x11,fz),fy);
    }

    private static double smooth(double value){return value*value*(3.0-2.0*value);}
    private static double lerp(double a,double b,double amount){return a+(b-a)*amount;}

    private static WrappedBlockState oreOrStone(TerrainGenerator terrain, int x, int y, int z, Biome biome) {
        boolean deepslate = isDeepslate(terrain, x, y, z);
        WrappedBlockState ore = net.vibmc.world.gen.OreGenerator.oreAt(terrain, x, y, z, deepslate, biome);
        return ore != null ? ore : stoneMix(terrain, x, y, z, deepslate);
    }

    private static boolean isDeepslate(TerrainGenerator terrain, int x, int y, int z) {
        if (y > 0) return false;
        if (y <= -64) return true;
        // Deterministic transition band around 0.
        int threshold = Math.floorMod(terrain.hash(x * 73 + 11, z * 97 - y * 31), 5) - 2; // -2..2
        return y < threshold;
    }

    private static WrappedBlockState stoneMix(TerrainGenerator terrain, int x, int y, int z, boolean deepslate) {
        if (deepslate) {
            int h = Math.floorMod(terrain.hash(x + 0xD33, z ^ (y * 7919)), 20);
            if (h == 0) return Blocks.state("tuff");
            return Blocks.state("deepslate");
        }
        int h = Math.floorMod(terrain.hash(x, z ^ (y * 7919)), 20);
        switch (h) {
            case 0:
                return Blocks.state("andesite");
            case 1:
                return Blocks.state("diorite");
            case 2:
                return Blocks.state("granite");
            default:
                return Blocks.state("stone");
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public void setBlock(int x,int y,int z,WrappedBlockState state){
        boolean mutated = false;
        ChunkManager owner = null;
        synchronized (this) {
            if(inBounds(x,y,z)){
                int index=index(x,y,z);
                if(!Blocks.same(blocks[index],state)){
                    blocks[index]=state;
                    dirty=true;
                    mutated = true;
                    owner = (evicted && !saveInFlight) ? manager : null;
                }
            }
        }
        if (mutated && owner != null) {
            owner.reregisterEvictedChunk(this);
        }
    }

    /** True when this chunk holds changes that are not on disk yet. */
    public synchronized boolean isDirty() {
        return dirty;
    }

    /** True while a snapshot of this chunk is being written to disk. */
    public synchronized boolean isSaveInFlight() {
        return saveInFlight;
    }

    /** Marks the chunk as needing a write on the next save. */
    public synchronized void markDirty() {
        dirty = true;
    }

    /** Called by the chunk manager once the chunk has been written out. */
    public synchronized void markSaved() {
        dirty = false;
        saveInFlight = false;
    }

    /**
     * Takes a snapshot for saving and clears the dirty flag. If a mutation happens after this
     * returns, {@link #setBlock} will make the chunk dirty again so the caller can detect that the
     * written snapshot is stale. Returns {@code null} when there is nothing to save.
     */
    public synchronized WrappedBlockState[] snapshotForSave() {
        if (!dirty || saveInFlight) return null;
        dirty = false;
        saveInFlight = true;
        return blocks.clone();
    }

    /** Marks a successful save as complete. Mutations during save keep the chunk dirty. */
    public void markSaveComplete() {
        boolean shouldRegister;
        ChunkManager owner;
        synchronized (this) {
            saveInFlight = false;
            shouldRegister = evicted && dirty;
            owner = manager;
        }
        if (shouldRegister && owner != null) {
            owner.reregisterEvictedChunk(this);
        }
    }

    /** Restores the dirty flag after a failed save attempt. */
    public void markDirtyAfterFailedSave() {
        ChunkManager owner;
        synchronized (this) {
            dirty = true;
            saveInFlight = false;
            owner = evicted ? manager : null;
        }
        if (owner != null) {
            owner.reregisterEvictedChunk(this);
        }
    }

    public synchronized WrappedBlockState getBlock(int x,int y,int z){if(!inBounds(x,y,z))return Blocks.state("air");return blocks[index(x,y,z)];}
    public synchronized WrappedBlockState[] blocks(){return blocks.clone();}

    public World world() { return world; }

    public int chunkX() {
        return chunkX;
    }

    public int chunkZ() {
        return chunkZ;
    }

    private boolean inBounds(int x, int y, int z) {
        return x >= 0 && x < 16 && y >= this.minY && y <= maxY() && z >= 0 && z < 16;
    }

    private int index(int x, int y, int z) {
        int localY = y - minY;
        return (localY * 16 + z) * 16 + x;
    }
}
