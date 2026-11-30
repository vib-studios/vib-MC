package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import net.vibmc.entity.Entity;
import net.vibmc.entity.ServerPlayer;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.biome.Biome;
import com.github.retrooper.packetevents.protocol.world.biome.Biomes;
import net.vibmc.world.storage.WorldStorage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class World {
    /** Widest the expanding dry-spawn search will look before building land instead. */
    private static final int MAX_DRY_SPAWN_RADIUS = 4096;
    private static final int UNLOAD_INTERVAL_TICKS = 600;

    private final long seed;
    private final String name;
    private final ChunkManager chunkManager;
    private final TimeSystem timeSystem;
    private final WeatherSystem weatherSystem;
    private final WorldStorage storage;
    private final WorldEnvironment environment;
    private final BlockUpdates blockUpdates;
    private final BlockEntities blockEntities = new BlockEntities();
    private final List<Entity> entities = new CopyOnWriteArrayList<>();
    private final net.vibmc.world.gen.TerrainGenerator terrain;
    private final net.vibmc.world.gen.EndTerrainGenerator endTerrain;
    private final net.vibmc.world.gen.vanilla.VanillaDensity overworldDensity;
    private final net.vibmc.world.gen.vanilla.VanillaBiomeSource overworldBiomes;
    private final net.vibmc.world.gen.vanilla.VanillaDensity netherDensity;
    private final net.vibmc.world.gen.vanilla.VanillaNetherBiomeSource netherBiomes;
    private final net.vibmc.world.gen.vanilla.VanillaNetherTerrain netherTerrain;
    private final java.util.concurrent.ConcurrentHashMap<Long, Biome> biomeCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, Integer> biomeSurfaceCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, Integer> netherSurfaceCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, net.vibmc.world.gen.vanilla.VanillaAquifer> aquifers =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final boolean generateStructures;
    private final String levelType;
    private volatile long worldTime;

    // Mob ticks used to rescan every entity in the world to build the same player list. Keep one
    // snapshot per world tick; entity membership changes invalidate it immediately.
    private volatile List<ServerPlayer> tickPlayers;
    private volatile long tickPlayersFor = Long.MIN_VALUE;

    public World(long seed, String name) {
        this(seed, name, new WorldStorage(name), WorldEnvironment.OVERWORLD);
    }

    public World(long seed, String name, WorldStorage storage) {
        this(seed, name, storage, WorldEnvironment.OVERWORLD);
    }

    public World(long seed, String name, WorldStorage storage, WorldEnvironment environment) {
        this(seed, name, storage, environment, true, "default");
    }

    @SuppressWarnings("this-escape")
    public World(long seed, String name, WorldStorage storage, WorldEnvironment environment,
                 boolean generateStructures, String levelType) {
        this.seed = seed;
        this.name = name;
        this.storage = storage;
        this.environment = environment;
        this.generateStructures = generateStructures;
        this.levelType = "flat".equalsIgnoreCase(levelType) ? "flat" : "default";
        this.timeSystem = new TimeSystem();
        this.weatherSystem = new WeatherSystem();
        this.chunkManager = new ChunkManager(this, storage);
        this.blockUpdates = new BlockUpdates(this);
        this.terrain = new net.vibmc.world.gen.TerrainGenerator(seed);
        this.endTerrain = environment == WorldEnvironment.END
                ? new net.vibmc.world.gen.EndTerrainGenerator(seed)
                : null;
        this.overworldDensity = environment == WorldEnvironment.OVERWORLD && !isFlat()
                ? new net.vibmc.world.gen.vanilla.VanillaDensity(seed)
                : null;
        this.overworldBiomes = this.overworldDensity != null
                ? new net.vibmc.world.gen.vanilla.VanillaBiomeSource(this.overworldDensity)
                : null;
        boolean nether = environment == WorldEnvironment.NETHER;
        this.netherDensity = nether
                ? new net.vibmc.world.gen.vanilla.VanillaDensity(seed, true)
                : null;
        this.netherBiomes = nether
                ? new net.vibmc.world.gen.vanilla.VanillaNetherBiomeSource(this.netherDensity)
                : null;
        this.netherTerrain = nether
                ? new net.vibmc.world.gen.vanilla.VanillaNetherTerrain(seed)
                : null;
    }

    public WorldChunk chunk(int chunkX, int chunkZ) {
        return chunkManager.getChunk(chunkX, chunkZ);
    }

    public WorldChunk getChunk(int chunkX, int chunkZ) {
        return chunk(chunkX, chunkZ);
    }

    /** Terrain-only neighbour used when a feature in an adjacent chunk writes across a border. */
    public WorldChunk chunkForDecoration(int chunkX, int chunkZ) {
        return chunkManager.getChunkForDecoration(chunkX, chunkZ);
    }

    public net.vibmc.world.gen.EndTerrainGenerator endTerrain() {
        if (endTerrain == null) {
            throw new IllegalStateException("End terrain requested for " + environment);
        }
        return endTerrain;
    }

    /** Vanilla 26.3 density graph, available only for non-flat Overworld worlds. */
    public net.vibmc.world.gen.vanilla.VanillaDensity overworldDensity() {
        return overworldDensity;
    }

    /** Nether density graph loaded from the vendored nether noise settings. */
    public net.vibmc.world.gen.vanilla.VanillaDensity netherDensity() {
        if (netherDensity == null) {
            throw new IllegalStateException("Nether density requested for " + environment);
        }
        return netherDensity;
    }

    /** Shared nether climate resolver; biome lookups reuse this instance. */
    public net.vibmc.world.gen.vanilla.VanillaNetherBiomeSource netherBiomes() {
        if (netherBiomes == null) {
            throw new IllegalStateException("Nether biomes requested for " + environment);
        }
        return netherBiomes;
    }

    /** One aquifer per seed, shared by every chunk generated in this world. */
    public net.vibmc.world.gen.vanilla.VanillaAquifer aquiferFor(long seed) {
        return aquifers.computeIfAbsent(seed, net.vibmc.world.gen.vanilla.VanillaAquifer::new);
    }

    /** Shared nether terrain object for every chunk in this world. */
    public net.vibmc.world.gen.vanilla.VanillaNetherTerrain netherTerrain() {
        if (netherTerrain == null) {
            throw new IllegalStateException("Nether terrain requested for " + environment);
        }
        return netherTerrain;
    }

    /** Highest solid terrain block for a column, from vanilla density when available. */
    public int terrainSurfaceAt(int x, int z) {
        if (environment == WorldEnvironment.NETHER) return netherSurfaceAt(x, z);
        if (overworldDensity == null) return terrain.getHeight(x, z);
        return vanillaSurface(overworldDensity, x, z, getMinY(), getMaxY());
    }

    /**
     * Bounded scan for the top solid nether block. The five bedrock roof layers are excluded so
     * biome surfaces attach to the actual nether crust, not the indestructible ceiling.
     */
    private int netherSurfaceAt(int x, int z) {
        long key = (((long) x) << 32) ^ (z & 0xffffffffL);
        Integer cached = netherSurfaceCache.get(key);
        if (cached != null) return cached;
        net.vibmc.world.gen.vanilla.VanillaDensity density = netherDensity();
        int lower = Math.max(getMinY(), 0);
        int upper = Math.min(getMaxY() - 1, 121); // nether generation height 128, roof occupies 122..127
        int candidate = lower;
        boolean found = false;
        for (int y = upper; y >= lower; y -= 8) {
            if (density.compute("minecraft:nether/final_density", x, y, z) > 0.0) {
                candidate = y;
                found = true;
                break;
            }
        }
        if (!found) {
            cacheNetherSurface(key, lower);
            return lower;
        }
        int result = candidate;
        int start = Math.min(candidate + 8, upper);
        int end = Math.max(candidate - 8, lower);
        for (int y = start; y >= end; y--) {
            if (density.compute("minecraft:nether/final_density", x, y, z) > 0.0) {
                result = y;
                break;
            }
        }
        cacheNetherSurface(key, result);
        return result;
    }

    private void cacheNetherSurface(long key, int value) {
        if (netherSurfaceCache.size() > 200_000) netherSurfaceCache.clear();
        netherSurfaceCache.putIfAbsent(key, value);
    }

    private static int vanillaSurface(net.vibmc.world.gen.vanilla.VanillaDensity density,
                                      int x, int z, int minY, int maxY) {
        int upper = (int) density.compute("minecraft:overworld/chunk_surface_level", x, 0, z) + 64;
        upper = Math.max(minY, Math.min(upper, maxY - 1));
        boolean found = false;
        int candidate = minY;
        for (int y = upper; y >= minY; y -= 8) {
            if (density.compute("minecraft:overworld/final_density", x, y, z) > 0.0) {
                candidate = y;
                found = true;
                break;
            }
        }
        if (!found) return minY;
        int start = Math.min(candidate + 8, maxY - 1);
        for (int y = start; y >= Math.max(candidate - 8, minY); y--) {
            if (density.compute("minecraft:overworld/final_density", x, y, z) > 0.0) return y;
        }
        return candidate;
    }

    /** Vanilla end platform feature center is [100,49,0], obsidian floor at y=48, 5x5. */
    public int[] ensureEndSpawnPlatform() {
        if (environment != WorldEnvironment.END) {
            throw new IllegalStateException("ensureEndSpawnPlatform called for " + environment);
        }
        int baseX = 100;
        int baseY = 48;
        int baseZ = 0;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                setBlockAt(baseX + dx, baseY, baseZ + dz, Blocks.state("obsidian"));
                for (int dy = 1; dy <= 3; dy++) {
                    setBlockAt(baseX + dx, baseY + dy, baseZ + dz, Blocks.state("air"));
                }
            }
        }
        return new int[]{baseX, baseY + 1, baseZ};
    }

    public void tick(long tick) {
        worldTime++;
        timeSystem.tick();
        blockUpdates.tick(tick);
        blockEntities.tick(this);
        if (tick % 100 == 0) {
            weatherSystem.tick();
        }
        for (Entity entity : entities) {
            entity.tick();
        }
        if (tick % UNLOAD_INTERVAL_TICKS == 0) unloadDistantChunks();
    }

    /** Unloads chunks that no player in this world is close enough to see. */
    void unloadDistantChunks() {
        net.vibmc.server.VibMC server = net.vibmc.server.VibMC.getInstance();
        if (server == null) return;
        int radius = server.getConfig().getViewDistance() + 2;
        java.util.Set<Long> keep = new java.util.HashSet<>();
        for (Entity entity : entities) {
            if (!entity.isPlayer()) continue;
            int centerX = Math.floorDiv((int) Math.floor(entity.getX()), 16);
            int centerZ = Math.floorDiv((int) Math.floor(entity.getZ()), 16);
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    keep.add(ChunkManager.chunkKey(centerX + dx, centerZ + dz));
                }
            }
        }
        chunkManager.unloadExcept(keep::contains, server.isAutomaticSaving());
    }

    public void addEntity(Entity entity) {
        entities.add(entity);
        tickPlayers = null;
    }

    public void removeEntity(Entity entity) {
        entities.remove(entity);
        tickPlayers = null;
    }

    public List<Entity> getEntities() {
        return Collections.unmodifiableList(entities);
    }

    /**
     * Players authoritative for this world, scanned at most once per world tick. The alive and
     * in-world checks are repeated on every read so mid-tick player state changes still apply.
     */
    public List<ServerPlayer> playersInWorld() {
        long tick = worldTime;
        List<ServerPlayer> snapshot = tickPlayers;
        if (snapshot == null || tickPlayersFor != tick) {
            List<ServerPlayer> built = new ArrayList<>(4);
            // Scan through getEntities() so subclasses that instrument the world-wide entity
            // view also observe the one scan behind this per-tick snapshot.
            for (Entity entity : getEntities()) {
                if (entity instanceof ServerPlayer) built.add((ServerPlayer) entity);
            }
            // Publish the snapshot before its tick: a reader that observes the new tick must
            // also observe the list built for it, not an older list for a matching stale tick.
            tickPlayers = snapshot = Collections.unmodifiableList(built);
            tickPlayersFor = tick;
        }
        List<ServerPlayer> players = new ArrayList<>(snapshot.size());
        for (ServerPlayer player : snapshot) {
            if (player.isAlive() && player.isInWorld() && player.getWorld() == this) players.add(player);
        }
        return players;
    }

    /**
     * Flat worlds keep the legacy 0..255 preset layout: the flat generator places its
     * bed/dirt/grass layers at the chunk's minY, so overriding minY here preserves the
     * declared preset surface at y=3 instead of sinking it to the modern -64 floor.
     */
    public int minY() {
        if (isFlat() && environment == WorldEnvironment.OVERWORLD) return 0;
        return environment.minY();
    }

    /** Flat worlds keep the legacy 16-section height; every other world uses the full -64..319 range. */
    public int worldHeight() {
        if (isFlat() && environment == WorldEnvironment.OVERWORLD) return 256;
        return environment.height();
    }

    public int maxY() {
        return environment.maxY();
    }

    public int getMinY() {
        return minY();
    }

    /** Exclusive upper bound for legacy callers. */
    public int getMaxY() {
        return maxY() + 1;
    }

    public WrappedBlockState getBlockAt(int x, int y, int z) {
        if (y < getMinY() || y >= getMaxY()) return Blocks.state("air");
        return chunkManager.getChunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16))
                .getBlock(Math.floorMod(x, 16), y, Math.floorMod(z, 16));
    }

    public boolean setBlockAt(int x, int y, int z, WrappedBlockState block) {
        if (y < getMinY() || y >= getMaxY()) return false;
        WorldChunk chunk = chunkManager.getChunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
        int localX = Math.floorMod(x, 16);
        int localZ = Math.floorMod(z, 16);
        if (Blocks.same(chunk.getBlock(localX, y, localZ), block)) return false;
        chunk.setBlock(localX, y, localZ, block);
        return true;
    }

    /**
     * Sets a block, tells every player who can see it, and queues the neighbour updates that
     * make gravity, fluids, and supported blocks react. Gameplay should prefer this over
     * {@link #setBlockAt}; world generation deliberately does not, so a generated ocean does
     * not start flowing the moment it loads.
     */
    public boolean setBlockAndUpdate(int x, int y, int z, WrappedBlockState block) {
        // If the placed block is a connecting block (fence, wall, pane...), compute its connections
        // immediately using ViaVersion Mappings blockConnections.json data.
        if (BlockConnections.isConnectingBlock(block)) {
            block = BlockConnections.updateState(this, x, y, z, block);
        }
        if (!setBlockAt(x, y, z, block)) return false;
        net.vibmc.server.VibMC server = net.vibmc.server.VibMC.getInstance();
        if (server != null) server.getPlayerManager().broadcastBlockChange(this, x, y, z, block);
        blockUpdates.scheduleNeighbours(x, y, z);
        // Update neighboring connecting blocks (fences, walls, panes, etc.) so they visually connect.
        BlockConnections.updateConnections(this, x, y, z);
        return true;
    }

    public BlockUpdates blockUpdates() {
        return blockUpdates;
    }

    /** Containers keyed by block position; chunk storage holds block states only. */
    public BlockEntities blockEntities() {
        return blockEntities;
    }

    public int getHighestBlockY(int x, int z) {
        WorldChunk chunk = chunkManager.getChunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
        int localX = Math.floorMod(x, 16);
        int localZ = Math.floorMod(z, 16);
        for (int y = getMaxY() - 1; y >= getMinY(); y--) {
            if (!Blocks.same(chunk.getBlock(localX, y, localZ), Blocks.state("air"))) {
                return y;
            }
        }
        return getMinY();
    }

    public int getTerrainSurfaceY(int x, int z) {
        WorldChunk chunk = chunkManager.getChunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
        int localX = Math.floorMod(x, 16), localZ = Math.floorMod(z, 16);
        for (int y = getMaxY() - 1; y >= getMinY(); y--) {
            WrappedBlockState id = chunk.getBlock(localX, y, localZ);
            if (!Blocks.inTag(id, BlockTags.AIR) && !(id != null && id.isFluid())
                    && !Blocks.inTag(id, BlockTags.LOGS) && !Blocks.inTag(id, BlockTags.LEAVES)) return y;
        }
        return getMinY();
    }

    public int getHighestSolidY(int x, int z) {
        WorldChunk chunk = chunkManager.getChunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
        int localX = Math.floorMod(x, 16);
        int localZ = Math.floorMod(z, 16);
        for (int y = getMaxY() - 1; y >= getMinY(); y--) {
            WrappedBlockState id = chunk.getBlock(localX, y, localZ);
            if (!Blocks.inTag(id, BlockTags.AIR) && !(id != null && id.isFluid())) return y;
        }
        return getMinY();
    }

    /**
     * Finds the nearest dry-land spawn column, starting from (x, z).
     *
     * The requested radius is scanned block-accurately first. An all-ocean neighbourhood
     * used to fall back to the starting column, which is how players ended up spawning in
     * water; instead the search now keeps widening against the terrain generator until it
     * finds land. Only genuinely dry columns are ever returned.
     */
    public int[] findDrySpawn(int x, int z, int radius) {
        if (radius < 0) {
            throw new IllegalArgumentException("radius cannot be negative");
        }
        // Bound work to avoid excessive chunk generation/loading
        int boundedRadius = Math.min(radius, 128);
        int[] near = scanDrySpawn(x, z, boundedRadius);
        if (near != null) return near;
        int[] far = projectDrySpawn(x, z, boundedRadius);
        if (far != null) return far;
        // Deterministic safe fallback if no suitable natural terrain is found
        if (environment == WorldEnvironment.OVERWORLD) {
            int platformY = createDryPlatform(x, z);
            // Ensure we return a valid column
            if (isDryStandingColumn(x, z)) {
                return new int[]{x, z};
            }
            // Try nearby columns created by platform
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (isDryStandingColumn(x + dx, z + dz)) {
                        return new int[]{x + dx, z + dz};
                    }
                }
            }
            return new int[]{x, z};
        }
        // For other dimensions, try to find any safe column or return origin
        int safe = findSafeSpawnY(x, z);
        if (safe >= getMinY() && safe < getMaxY()) {
            return new int[]{x, z};
        }
        return new int[]{x, z};
    }

    /**
     * Bounded spawn lookup for player joins. The general {@link #findDrySpawn(int, int, int)}
     * deliberately widens across the world, which can generate enough terrain to time a client
     * out while login is still waiting. Prefer nearby dry land and fall back to a small local
     * platform instead of projecting to a distant continent.
     */
    public int[] findImmediateSpawn(int x, int z) {
        int[] near = scanDrySpawn(x, z, 8);
        if (near != null) return near;
        if (environment == WorldEnvironment.OVERWORLD) createDryPlatform(x, z);
        return new int[]{x, z};
    }

    /** Block-accurate scan; null when every column in range is wet or obstructed. */
    private int[] scanDrySpawn(int x, int z, int radius) {
        int bestX = 0;
        int bestZ = 0;
        int bestDistance = Integer.MAX_VALUE;
        for (int dz = -radius; dz <= radius; dz++) {
            for (int dx = -radius; dx <= radius; dx++) {
                int distance = dx * dx + dz * dz;
                if (distance >= bestDistance) continue;
                if (!isDryStandingColumn(x + dx, z + dz)) continue;
                bestDistance = distance;
                bestX = x + dx;
                bestZ = z + dz;
            }
        }
        return bestDistance == Integer.MAX_VALUE ? null : new int[]{bestX, bestZ};
    }

    /** Dry surface with two air blocks; flat worlds stand on their preset surface. */
    public boolean isDryStandingColumn(int x, int z) {
        int surfaceY = getTerrainSurfaceY(x, z);
        if (surfaceY < getMinY() || (!isFlat() && surfaceY < getSeaLevel())
                || Blocks.inTag(getBlockAt(x, surfaceY, z), BlockTags.AIR)) return false;
        return Blocks.same(getBlockAt(x, surfaceY + 1, z), Blocks.state("air"))
                && Blocks.same(getBlockAt(x, surfaceY + 2, z), Blocks.state("air"));
    }

    /**
     * Widens the search beyond an all-ocean neighbourhood. Candidate columns come from the
     * terrain generator - probing real blocks this far out would generate thousands of
     * chunks - and the winner is confirmed against generated blocks before it is returned.
     */
    private int[] projectDrySpawn(int originX, int originZ, int scanned) {
        if (environment != WorldEnvironment.OVERWORLD) return null;
        int alreadyScanned = scanned * scanned;
        for (int radius = Math.max(scanned * 2, 64); radius <= MAX_DRY_SPAWN_RADIUS; radius *= 2) {
            int step = Math.max(1, radius / 64);
            int bestX = 0;
            int bestZ = 0;
            int bestDistance = Integer.MAX_VALUE;
            for (int dz = -radius; dz <= radius; dz += step) {
                for (int dx = -radius; dx <= radius; dx += step) {
                    int distance = dx * dx + dz * dz;
                    if (distance >= bestDistance || distance <= alreadyScanned) continue;
                    if (terrain.getHeight(originX + dx, originZ + dz) < getSeaLevel()) continue;
                    bestDistance = distance;
                    bestX = originX + dx;
                    bestZ = originZ + dz;
                }
            }
            if (bestDistance == Integer.MAX_VALUE) continue;
            int[] confirmed = scanDrySpawn(bestX, bestZ, 16);
            if (confirmed != null) return confirmed;
        }
        return null;
    }

    /**
     * Last-resort spawn guarantee for a world with no reachable land: turns (x, z) into a
     * dry standing column by replacing the water above the seabed. Uses biome-appropriate
     * surface material to avoid obvious artificial sand patches in non-sandy biomes.
     */
    public int createDryPlatform(int x, int z) {
        if (environment != WorldEnvironment.OVERWORLD) return findSafeSpawnY(x, z);
        if (isFlat()) return findSafeSpawnY(x, z);
        int floorY = Math.max(getHighestSolidY(x, z), getSeaLevel());
        Biome biome = biomeAt(x, z);
        boolean sandy = Biomes.DESERT.equals(biome) || Biomes.BEACH.equals(biome) || Biomes.OCEAN.equals(biome);
        WrappedBlockState fill = sandy ? Blocks.state("sand") : Blocks.state("dirt");
        WrappedBlockState top = sandy ? Blocks.state("sand") : Blocks.state("grass_block");
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int columnX = x + dx;
                int columnZ = z + dz;
                for (int y = Math.max(1, getHighestSolidY(columnX, columnZ)); y < floorY; y++) {
                    setBlockAt(columnX, y, columnZ, fill);
                }
                setBlockAt(columnX, floorY, columnZ, top);
                setBlockAt(columnX, floorY + 1, columnZ, Blocks.state("air"));
                setBlockAt(columnX, floorY + 2, columnZ, Blocks.state("air"));
            }
        }
        return floorY + 1;
    }

    public int findSafeSpawnY(int x, int z) {
        if (environment != WorldEnvironment.NETHER) {
            return getHighestSolidY(x, z) + 1;
        }
        int chunkX = Math.floorDiv(x, 16);
        int chunkZ = Math.floorDiv(z, 16);
        WorldChunk chunk = chunkManager.getChunk(chunkX, chunkZ);
        int localX = Math.floorMod(x, 16);
        int localZ = Math.floorMod(z, 16);
        for (int y = 120; y >= 32; y--) {
            WrappedBlockState floor = chunk.getBlock(localX, y, localZ);
            if (!isSafeNetherFloor(floor)) continue;
            if (!Blocks.inTag(chunk.getBlock(localX, y + 1, localZ), BlockTags.AIR)
                    || !Blocks.inTag(chunk.getBlock(localX, y + 2, localZ), BlockTags.AIR)) continue;
            if (hasAdjacentLava(chunkX, chunkZ, localX, y + 1, localZ)) continue;
            return y + 1;
        }
        int platformY = 64;
        setBlockAt(x, platformY, z, Blocks.state("netherrack"));
        setBlockAt(x, platformY + 1, z, Blocks.state("air"));
        setBlockAt(x, platformY + 2, z, Blocks.state("air"));
        for (int[] offset : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int ox = x + offset[0];
            int oz = z + offset[1];
            if (Blocks.isNamed(getBlockAt(ox, platformY + 1, oz), "lava")) setBlockAt(ox, platformY + 1, oz, Blocks.state("netherrack"));
            if (Blocks.isNamed(getBlockAt(ox, platformY + 2, oz), "lava")) setBlockAt(ox, platformY + 2, oz, Blocks.state("air"));
        }
        return platformY + 1;
    }

    private static boolean isSafeNetherFloor(WrappedBlockState floor) {
        return floor != null
                && blocksMovement(floor)
                && !(floor != null && floor.isFluid())
                && !Blocks.isNamed(floor, "magma_block")
                && !Blocks.isNamed(floor, "fire")
                && !Blocks.isNamed(floor, "soul_fire");
    }

    private boolean hasAdjacentLava(int chunkX, int chunkZ, int localX, int feetY, int localZ) {
        for (int[] offset : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int nx = localX + offset[0];
            int nz = localZ + offset[1];
            WorldChunk target = chunkManager.getChunk(chunkX + Math.floorDiv(nx, 16), chunkZ + Math.floorDiv(nz, 16));
            int tx = Math.floorMod(nx, 16);
            int tz = Math.floorMod(nz, 16);
            if (Blocks.isNamed(target.getBlock(tx, feetY, tz), "lava")
                    || Blocks.isNamed(target.getBlock(tx, feetY - 1, tz), "lava")) {
                return true;
            }
        }
        return false;
    }

    /** Height proxy retained for callers that need an 8x8 sampled surface. */
    private int biomeSurfaceAt(int x, int z) {
        int cellX = Math.floorDiv(x, 8);
        int cellZ = Math.floorDiv(z, 8);
        long key = (((long) cellX) << 32) ^ (cellZ & 0xffffffffL);
        Integer cached = biomeSurfaceCache.get(key);
        if (cached != null) return cached;
        int value = terrainSurfaceAt(cellX * 8, cellZ * 8);
        if (biomeSurfaceCache.size() > 200_000) biomeSurfaceCache.clear();
        biomeSurfaceCache.putIfAbsent(key, value);
        return value;
    }

    public Biome biomeAt(int x, int z) {
        if (environment == WorldEnvironment.NETHER) return netherBiomeAt(x, z);
        if (environment == WorldEnvironment.END) return Biomes.THE_END;
        if (isFlat()) return Biomes.PLAINS;

        // Vanilla stores biomes per 4x4x4 quart cell and resolves them from the
        // six climate density functions at that cell's surface Y.
        int quartX = Math.floorDiv(x, 4) * 4;
        int quartZ = Math.floorDiv(z, 4) * 4;
        long key = (((long) quartX) << 32) ^ (quartZ & 0xffffffffL);
        Biome cached = biomeCache.get(key);
        if (cached != null) return cached;

        Biome result = Biomes.PLAINS;
        if (overworldBiomes != null) {
            int surface = terrainSurfaceAt(quartX, quartZ);
            String name = overworldBiomes.nameAt(quartX, surface, quartZ);
            Biome resolved = Biomes.getRegistry().getByName(
                    com.github.retrooper.packetevents.protocol.player.ClientVersion.V_26_3, name);
            if (resolved != null) result = resolved;
        }
        if (biomeCache.size() > 200_000) biomeCache.clear();
        biomeCache.putIfAbsent(key, result);
        return result;
    }

    /** Nether biomes use the same 4x4 quart grid, but their climate has no surface-Y input. */
    private Biome netherBiomeAt(int x, int z) {
        int quartX = Math.floorDiv(x, 4) * 4;
        int quartZ = Math.floorDiv(z, 4) * 4;
        long key = (((long) quartX) << 32) ^ (quartZ & 0xffffffffL);
        Biome cached = biomeCache.get(key);
        if (cached != null) return cached;
        String name = netherBiomes.nameAt(quartX, quartZ);
        Biome resolved = Biomes.getRegistry().getByName(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_26_3, name);
        Biome result = resolved != null ? resolved : Biomes.NETHER_WASTES;
        if (biomeCache.size() > 200_000) biomeCache.clear();
        biomeCache.putIfAbsent(key, result);
        return result;
    }

    /** Legacy string version for structure filtering – delegates to Biome name. */
    public String biomeAtName(int x, int z) {
        Biome biome = biomeAt(x, z);
        if (biome == null || biome.getName() == null) return "minecraft:plains";
        String name = biome.getName().toString();
        return name.contains(":") ? name : "minecraft:" + name;
    }

    public int getSeaLevel() {
        return environment.seaLevel();
    }



    public long seed() {
        return seed;
    }

    public net.vibmc.world.gen.TerrainGenerator terrain() {
        return terrain;
    }

    public boolean generateStructures() {
        return generateStructures;
    }

    public boolean isFlat() {
        return "flat".equals(levelType);
    }

    public String levelType() {
        return levelType;
    }

    public String name() {
        return name;
    }

    public long getWorldTime() {
        return worldTime;
    }

    public void setWorldTime(long worldTime) {
        this.worldTime = worldTime;
    }

    public WorldStorage storage() {
        return storage;
    }

    public WorldEnvironment environment() {
        return environment;
    }

    public long getDayTime() {
        return timeSystem.timeOfDay();
    }

    public void setTimeOfDay(long time) {
        timeSystem.setTimeOfDay(time);
    }

    public void addTime(long ticks) {
        timeSystem.addTime(ticks);
    }

    public TimeSystem timeSystem() {
        return timeSystem;
    }

    public WeatherSystem weatherSystem() {
        return weatherSystem;
    }

    public ChunkManager chunkManager() {
        return chunkManager;
    }

    private static boolean blocksMovement(WrappedBlockState state) {
        return state != null && state.getType() != null && state.getType().isBlocking();
    }

}
