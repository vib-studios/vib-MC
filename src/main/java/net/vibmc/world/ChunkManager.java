package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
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
    /** Terrain-only snapshot of each decoration chunk, so only cross-chunk edits are promoted. */
    private final Map<Long, WrappedBlockState[]> decorationBaselines = new ConcurrentHashMap<>();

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
        WrappedBlockState[] baseline = decorationBaselines.remove(key);
        if (pending != null) {
            // Attach before touching the cache. Only a thread that removes this chunk from the
            // cache can mark it evicted again, and that happens after this insert.
            pending.attachToManager(this);
            WorldChunk authoritative = loadedChunks.putIfAbsent(key, pending);
            if (authoritative != null && authoritative != pending) {
                WrappedBlockState[] mergeBaseline = baseline;
                if (mergeBaseline == null && !pending.featuresDecorated()) {
                    mergeBaseline = WorldChunk.generate(world, chunkX, chunkZ, false).blocks();
                }
                reconcileWithAuthoritative(pending, authoritative, mergeBaseline);
            }
        }
        WorldChunk chunk = loadedChunks.get(key);
        if (chunk == null) {
            chunk = loadedChunks.computeIfAbsent(key, ignored -> loadOrGenerate(chunkX, chunkZ));
        }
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
        WrappedBlockState[] baseline = generated.blocks();
        decorationBaselines.put(key, baseline);
        WorldChunk existing = decorationChunks.putIfAbsent(key, generated);
        if (existing != null) {
            decorationBaselines.remove(key, baseline);
            existing.attachToManager(this);
            return existing;
        }
        // A getChunk may have promoted another instance while we were generating terrain.
        // Never leave two authoritative chunks for the same key: fold ours into the cached one.
        WorldChunk loaded = loadedChunks.get(key);
        if (loaded != null && loaded != generated) {
            decorationChunks.remove(key, generated);
            decorationBaselines.remove(key, baseline);
            reconcileWithAuthoritative(generated, loaded, baseline);
            loaded.attachToManager(this);
            return loaded;
        }
        return generated;
    }

    private WorldChunk loadOrGenerate(int chunkX, int chunkZ) {
        try {
            long start = System.nanoTime();
            WrappedBlockState[] stored = storage.readChunk(chunkX, chunkZ);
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
            WrappedBlockState[] snapshot = chunk.snapshotForSave();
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
                WorldChunk authoritative = loadedChunks.putIfAbsent(key, chunk);
                if (authoritative != null && authoritative != chunk) {
                    reconcileWithAuthoritative(chunk, authoritative, null);
                }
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
            if (chunk.isSaveInFlight()) continue;
            if (!saveDirty) {
                if (chunk.isDirty() || chunk.isSaveInFlight()) continue;
            } else {
                WrappedBlockState[] snapshot = chunk.snapshotForSave();
                if (snapshot != null) {
                    try {
                        storage.writeChunk(chunk.chunkX(), chunk.chunkZ(), snapshot);
                        chunk.markSaveComplete();
                    } catch (Exception e) {
                        chunk.markDirtyAfterFailedSave();
                        warn("Failed to save chunk %d,%d before unloading: %s", chunk.chunkX(), chunk.chunkZ(), e);
                        continue;
                    }
                }
            }
            // Always do the cache operation first; never touch the cache while holding the
            // chunk monitor (reregistration used to take the locks in the opposite order).
            boolean removed = loadedChunks.remove(key, chunk);
            if (!removed) {
                WorldChunk authoritative = loadedChunks.get(key);
                if (authoritative != null) {
                    reconcileWithAuthoritative(chunk, authoritative, null);
                } else {
                    chunk.markEvicted();
                }
                continue;
            }
            chunk.markEvicted();
            if (chunk.isDirty() || chunk.isSaveInFlight()) {
                // A writer won the race after removal. Reattach before the map operation so a
                // competing unload can only mark the chunk evicted after we have inserted it.
                chunk.attachToManager(this);
                WorldChunk authoritative = loadedChunks.putIfAbsent(key, chunk);
                if (authoritative != null && authoritative != chunk) {
                    reconcileWithAuthoritative(chunk, authoritative, null);
                }
                continue;
            }
            unloaded++;
        }
        return unloaded;
    }

    void reregisterEvictedChunk(WorldChunk chunk) {
        long key = chunkKey(chunk.chunkX(), chunk.chunkZ());
        // No ConcurrentHashMap callback enters a chunk monitor, and no chunk monitor is held
        // while the map is touched: attach first, then one atomic map operation, then reconcile.
        chunk.attachToManager(this);
        WorldChunk authoritative = loadedChunks.putIfAbsent(key, chunk);
        if (authoritative == null || authoritative == chunk) return;
        // An undecorated chunk is a decoration neighbour. Rebuild its terrain-only baseline so
        // only cross-chunk feature writes are folded in, never the winner's own features.
        WrappedBlockState[] baseline = null;
        if (!chunk.featuresDecorated()) {
            baseline = WorldChunk.generate(world, chunk.chunkX(), chunk.chunkZ(), false).blocks();
        }
        reconcileWithAuthoritative(chunk, authoritative, baseline);
        warn("Evicted dirty chunk %d,%d collided with loaded chunk; merged into loaded chunk",
                chunk.chunkX(), chunk.chunkZ());
    }

    /**
     * Keeps the cache winner authoritative and folds the losing chunk's block state into it.
     * The loser stays evicted and dirty so a later write through a stale reference is merged
     * again instead of becoming an orphaned second instance with unsaved edits.
     */
    private void reconcileWithAuthoritative(WorldChunk stale, WorldChunk authoritative,
                                            WrappedBlockState[] decorationBaseline) {
        if (stale == authoritative) return;
        authoritative.markDirty();
        if (decorationBaseline != null) {
            mergeDecorationEdits(stale, authoritative, decorationBaseline);
        } else {
            mergeBlocks(stale, authoritative);
        }
        stale.markDirty();
        stale.markEvicted();
    }

    /** Copies whole-block state through the public chunk API so dirty tracking works. */
    private static void mergeBlocks(WorldChunk source, WorldChunk target) {
        if (source == target) return;
        WrappedBlockState[] sourceBlocks = source.blocks();
        WrappedBlockState[] targetBlocks = target.blocks();
        int sourceMinY = source.minY();
        int targetMinY = target.minY();
        int topY = Math.min(source.getMaxY(), target.getMaxY());
        for (int y = Math.max(sourceMinY, targetMinY); y < topY; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int sourceIndex = ((y - sourceMinY) * 16 + z) * 16 + x;
                    int targetIndex = ((y - targetMinY) * 16 + z) * 16 + x;
                    if (!Blocks.same(sourceBlocks[sourceIndex], targetBlocks[targetIndex])) {
                        target.setBlock(x, y, z, sourceBlocks[sourceIndex]);
                    }
                }
            }
        }
    }

    /**
     * Decoration chunks start terrain-only. Copying their whole array into a decorated winner
     * would erase the winner's features, so only blocks changed since the terrain-only baseline
     * (cross-chunk feature writes) are folded in.
     */
    private static void mergeDecorationEdits(WorldChunk stale, WorldChunk authoritative,
                                             WrappedBlockState[] baseline) {
        WrappedBlockState[] staleBlocks = stale.blocks();
        WrappedBlockState[] targetBlocks = authoritative.blocks();
        int sourceMinY = stale.minY();
        int targetMinY = authoritative.minY();
        int topY = Math.min(stale.getMaxY(), authoritative.getMaxY());
        for (int y = Math.max(sourceMinY, targetMinY); y < topY; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int sourceIndex = ((y - sourceMinY) * 16 + z) * 16 + x;
                    if (sourceIndex >= baseline.length) continue;
                    if (Blocks.same(staleBlocks[sourceIndex], baseline[sourceIndex])) continue;
                    int targetIndex = ((y - targetMinY) * 16 + z) * 16 + x;
                    if (Blocks.same(staleBlocks[sourceIndex], targetBlocks[targetIndex])) continue;
                    authoritative.setBlock(x, y, z, staleBlocks[sourceIndex]);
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
