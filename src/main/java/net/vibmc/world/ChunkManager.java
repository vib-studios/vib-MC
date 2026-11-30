package net.vibmc.world;

import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import net.vibmc.world.gen.vanilla.feature.VanillaFeatureRegistry;
import net.vibmc.world.storage.WorldStorage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe cache that loads, generates, and persists chunks for one world. */
public final class ChunkManager {
    private final World world;
    private final WorldStorage storage;
    private final Map<Long, WorldChunk> loadedChunks = new ConcurrentHashMap<>();
    /** Terrain-only neighbours kept separate while 3x3 feature decoration is running. */
    private final Map<Long, WorldChunk> decorationChunks = Collections.synchronizedMap(new HashMap<Long, WorldChunk>());

    public ChunkManager(World world) {
        this(world, world.storage());
    }

    public ChunkManager(World world, WorldStorage storage) {
        this.world = world;
        this.storage = storage;
    }

    public WorldChunk getChunk(int chunkX, int chunkZ) {
        long key = chunkKey(chunkX, chunkZ);
        WorldChunk pending = decorationChunks.remove(key);
        if (pending != null) loadedChunks.put(key, pending);
        WorldChunk chunk = loadedChunks.computeIfAbsent(key, ignored -> loadOrGenerate(chunkX, chunkZ));
        chunk.attachToManager(this);
        if (!chunk.featuresDecorated() && world.generateStructures()) {
            VanillaFeatureRegistry.decorate(chunk, world);
            chunk.markFeaturesDecorated();
        }
        return chunk;
    }

    /** Gets or creates a terrain-only neighbour for cross-chunk feature writes. */
    public WorldChunk getChunkForDecoration(int chunkX, int chunkZ) {
        long key = chunkKey(chunkX, chunkZ);
        WorldChunk chunk = loadedChunks.get(key);
        if (chunk == null) chunk = decorationChunks.get(key);
        if (chunk != null) {
            chunk.attachToManager(this);
            return chunk;
        }
        WorldChunk generated = WorldChunk.generate(world, chunkX, chunkZ, false);
        generated.attachToManager(this);
        WorldChunk existing = decorationChunks.putIfAbsent(key, generated);
        return existing != null ? existing : generated;
    }

    private WorldChunk loadOrGenerate(int chunkX, int chunkZ) {
        try {
            long start = System.nanoTime();
            com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState[] stored = storage.readChunk(chunkX, chunkZ);
            long elapsed = System.nanoTime() - start;
            if (elapsed > 50_000_000L) {
                warn("Slow chunk read %d,%d took %.2f ms", chunkX, chunkZ, elapsed / 1_000_000.0);
            }
            if (stored != null) {
                return WorldChunk.fromStored(world, chunkX, chunkZ, stored);
            }
        } catch (IOException e) {
            warn("Could not read chunk %d,%d (%s); regenerating it (corrupted/original preserved via quarantine if applicable)", chunkX, chunkZ, e.getMessage());
        }
        long genStart = System.nanoTime();
        WorldChunk generated = WorldChunk.generate(world, chunkX, chunkZ);
        long genElapsed = System.nanoTime() - genStart;
        if (genElapsed > 100_000_000L) {
            warn("Slow chunk generation %d,%d took %.2f ms", chunkX, chunkZ, genElapsed / 1_000_000.0);
        }
        return generated;
    }

    public List<WorldChunk> listLoadedChunks() {
        return new ArrayList<>(loadedChunks.values());
    }

    public int getLoadedChunkCount() {
        return loadedChunks.size();
    }


    /** Writes every loaded chunk that has unsaved changes. */
    public int saveAll() {
        int written = 0;
        for (WorldChunk chunk : loadedChunks.values()) {
            com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState[] snapshot = chunk.snapshotForSave();
            if (snapshot == null) {
                continue;
            }
            long key = chunkKey(chunk.chunkX(), chunk.chunkZ());
            try {
                long start = System.nanoTime();
                storage.writeChunk(chunk.chunkX(), chunk.chunkZ(), snapshot);
                long elapsed = System.nanoTime() - start;
                if (elapsed > 50_000_000L) { // >50ms
                    warn("Slow chunk save %d,%d took %.2f ms", chunk.chunkX(), chunk.chunkZ(), elapsed / 1_000_000.0);
                }
                chunk.markSaveComplete();
                written++;
            } catch (Exception e) {
                loadedChunks.putIfAbsent(key, chunk);
                chunk.markDirtyAfterFailedSave();
                warn("Failed to save chunk %d,%d: %s (chunk remains dirty)", chunk.chunkX(), chunk.chunkZ(), e.getMessage());
            }
        }
        return written;
    }

    /**
     * Drops loaded chunks that {@code keep} rejects. Nothing used to leave the cache, so a
     * server that players explored grew until it ran out of memory. A dirty chunk is written
     * first and stays loaded if that fails, or if saving is off and it cannot be written.
     */
    public int unloadExcept(java.util.function.LongPredicate keep, boolean saveDirty) {
        int unloaded = 0;
        for (Map.Entry<Long, WorldChunk> entry : loadedChunks.entrySet()) {
            long key = entry.getKey();
            if (keep.test(key)) continue;
            WorldChunk chunk = entry.getValue();
            synchronized (chunk) {
                if (chunk.isSaveInFlight()) {
                    continue;
                }
            }
            if (!saveDirty) {
                synchronized (chunk) {
                    if (chunk.isDirty() || chunk.isSaveInFlight()) {
                        loadedChunks.putIfAbsent(key, chunk);
                        continue;
                    }
                }
            } else {
                com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState[] snapshot = chunk.snapshotForSave();
                if (snapshot != null) {
                    try {
                        storage.writeChunk(chunk.chunkX(), chunk.chunkZ(), snapshot);
                        chunk.markSaveComplete();
                    } catch (Exception e) {
                        loadedChunks.putIfAbsent(key, chunk);
                        chunk.markDirtyAfterFailedSave();
                        warn("Failed to save chunk %d,%d before unloading: %s", chunk.chunkX(), chunk.chunkZ(), e);
                        continue;
                    }
                }
            }
            boolean removed;
            synchronized (chunk) {
                if (chunk.isDirty() || chunk.isSaveInFlight()) {
                    continue;
                }
                removed = loadedChunks.remove(key, chunk);
                if (removed) {
                    chunk.markEvicted();
                }
            }
            if (removed) {
                boolean lostRace;
                synchronized (chunk) {
                    lostRace = chunk.isDirty() || chunk.isSaveInFlight();
                }
                if (lostRace) {
                    loadedChunks.putIfAbsent(key, chunk);
                    chunk.clearEvicted();
                } else {
                    unloaded++;
                }
            }
        }
        return unloaded;
    }

    void reregisterEvictedChunk(WorldChunk chunk) {
        long key = chunkKey(chunk.chunkX(), chunk.chunkZ());
        loadedChunks.compute(key, (k, current) -> {
            if (current == null || current == chunk) {
                chunk.clearEvicted();
                chunk.attachToManager(this);
                return chunk;
            }
            synchronized (current) {
                if (!current.isDirty() && !current.isSaveInFlight()) {
                    chunk.clearEvicted();
                    chunk.attachToManager(this);
                    return chunk;
                }
            }
            // Another live dirty/in-flight instance owns the cache entry. Keep it authoritative
            // but make sure the evicted chunk remains reachable for future saves by restoring it
            // only when the current entry is no longer present; mark current dirty as a safety net.
            synchronized (current) {
                current.markDirty();
            }
            warn("Evicted dirty chunk %d,%d collided with loaded chunk; kept loaded chunk dirty", chunk.chunkX(), chunk.chunkZ());
            return current;
        });
        // If we lost the race to a different dirty chunk, ensure this chunk is still tracked.
        WorldChunk current = loadedChunks.get(key);
        if (current != chunk) {
            synchronized (chunk) {
                if (chunk.isDirty() || chunk.isSaveInFlight()) {
                    loadedChunks.putIfAbsent(key, chunk);
                    chunk.clearEvicted();
                }
            }
        }
    }

    public int getUnsavedChunkCount() {
        int dirty = 0;
        for (WorldChunk chunk : loadedChunks.values()) {
            if (chunk.isDirty()) {
                dirty++;
            }
        }
        return dirty;
    }

    static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
    }

    private static void warn(String message, Object... args) {
        VibMC server = VibMC.getInstance();
        Logger logger = server == null ? null : server.getLogger();
        if (logger != null) {
            logger.warn(message, args);
        }
    }
}
