package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.type.StateValue;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.entity.mob.PrimedTntEntity;

import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Deferred neighbour updates: falling sand, flowing fluids, decaying leaves, and blocks that
 * need something underneath them.
 *
 * Nothing used to react to a block change at all - a wall could be pulled out of a lake and
 * the water would sit there in mid-air. Updates are queued rather than applied inline so a
 * single break cannot recurse through a whole ocean, and each world tick spends a bounded
 * budget on them. World generation writes through {@link WorldChunk} directly and so never
 * enqueues anything, which is what stops a freshly generated ocean from flowing on load.
 */
public final class BlockUpdates {
    /** Updates applied per world tick. Anything past this waits for the next tick. */
    private static final int BUDGET_PER_TICK = 2048;
    /** Hard cap on pending updates, so a pathological cascade cannot exhaust memory. */
    private static final int MAX_PENDING = 32768;
    private static final int WATER_MAX_SPREAD = 7;
    private static final int LAVA_MAX_SPREAD = 3;
    /** 1.12.2 encodes a falling fluid as level 8 and above. */
    private static final int FALLING = 8;
    private static final int LEAF_SUPPORT_RADIUS = 4;

    private static final int[][] NEIGHBOURS = {
            {0, 1, 0}, {0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}
    };
    private static final int[][] HORIZONTAL = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final World world;
    private final Queue<long[]> pending = new ConcurrentLinkedQueue<>();
    private final ConcurrentHashMap<Long, Long> queued = new ConcurrentHashMap<>();
    private final AtomicInteger queuedCount = new AtomicInteger();
    private volatile long tick;

    BlockUpdates(World world) {
        this.world = world;
    }

    /** Queues a position for re-evaluation in {@code delay} ticks. */
    public void schedule(int x, int y, int z, int delay) {
        if (y < world.getMinY() || y >= world.getMaxY()) return;
        long packed = pack(x, y, z);
        long dueTick = tick + Math.max(1, delay);
        Long previous = queued.putIfAbsent(packed, dueTick);
        if (previous != null) {
            if (previous <= dueTick) return;
            if (!queued.replace(packed, previous, dueTick)) return;
        } else {
            if (queuedCount.incrementAndGet() > MAX_PENDING) {
                queued.remove(packed, dueTick);
                queuedCount.decrementAndGet();
                return;
            }
        }
        pending.add(new long[]{packed, dueTick});
    }

    /** Queues the changed block and everything touching it. */
    public void scheduleNeighbours(int x, int y, int z) {
        schedule(x, y, z, 1);
        for (int[] offset : NEIGHBOURS) schedule(x + offset[0], y + offset[1], z + offset[2], 1);
    }

    /** Applies up to a tick's worth of queued updates. */
    void tick(long currentTick) {
        tick = currentTick;
        int budget = BUDGET_PER_TICK;
        int deferred = 0;
        int size = pending.size();
        while (budget > 0 && deferred < size) {
            long[] entry = pending.poll();
            if (entry == null) break;
            long packed = entry[0];
            long dueTick = entry[1];
            Long scheduled = queued.get(packed);
            if (scheduled == null || scheduled != dueTick) continue;
            if (dueTick > currentTick) {
                pending.add(entry);
                deferred++;
                continue;
            }
            if (!queued.remove(packed, dueTick)) continue;
            queuedCount.decrementAndGet();
            budget--;
            try {
                apply(unpackX(packed), unpackY(packed), unpackZ(packed));
            } catch (RuntimeException error) {
                net.vibmc.server.VibMC server = net.vibmc.server.VibMC.getInstance();
                if (server != null) server.getLogger().warn("Block update failed: %s", error);
            }
        }
    }

    private void apply(int x, int y, int z) {
        WrappedBlockState state = world.getBlockAt(x, y, z);
        if (Blocks.same(state, Blocks.state("air"))) return;
        if (FallingBlocks.isFalling(state)) { applyGravity(state, x, y, z); return; }
        if ((state != null && state.isFluid())) { applyFluid(state, x, y, z); return; }
        if (Blocks.inTag(state, BlockTags.LEAVES)) { applyLeafDecay(x, y, z); return; }
        if (needsSupport(state) && !isSupported(state, x, y, z)) breakNaturally(state, x, y, z);
    }

    /** Detonates a primed-TNT entity and takes nearby breakable blocks with it. */
    public static void explode(World world, int x, int y, int z) {
        world.setBlockAndUpdate(x, y, z, Blocks.state("air"));
        Effects.sound(world, x + 0.5, y + 0.5, z + 0.5,
                com.github.retrooper.packetevents.protocol.sound.Sounds.ENTITY_GENERIC_EXPLODE,
                com.github.retrooper.packetevents.protocol.sound.SoundCategory.HOSTILE, 1.2f, 0.8f);
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -3; dy <= 3; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    if (dx * dx + dy * dy + dz * dz > 12) continue;
                    int bx = x + dx, by = y + dy, bz = z + dz;
                    WrappedBlockState state = world.getBlockAt(bx, by, bz);
                    if (state == null || Blocks.inTag(state, BlockTags.AIR) || (state != null && state.isFluid())
                            || Blocks.isNamed(state, "bedrock") || Blocks.isNamed(state, "end_portal")
                            || Blocks.isNamed(state, "nether_portal")) continue;
                    if (Blocks.isNamed(state, "tnt")) {
                        // Explosions prime nearby TNT rather than knocking it loose as an item.
                        PrimedTntEntity.prime(world, bx, by, bz, PrimedTntEntity.CHAIN_FUSE_TICKS);
                        continue;
                    }
                    BlockInteractionService.dropContainerContents(world, bx, by, bz);
                    BlockDrops.spawnDrop(world, bx, by, bz, state, null, null);
                    world.setBlockAndUpdate(bx, by, bz, Blocks.state("air"));
                }
            }
        }
    }

    /** FallingBlock families drop until they land; concrete powder hardens in fluids. */
    private void applyGravity(WrappedBlockState state, int x, int y, int z) {
        if (y <= world.getMinY()) return;
        WrappedBlockState below = world.getBlockAt(x, y - 1, z);
        if (!Blocks.inTag(below, BlockTags.REPLACEABLE)) return;
        if (FallingBlocks.isConcretePowder(state) && below != null && below.isFluid()) {
            WrappedBlockState hardened = FallingBlocks.hardened(state);
            if (hardened != null) {
                world.setBlockAndUpdate(x, y, z, hardened);
                return;
            }
        }
        world.setBlockAndUpdate(x, y, z, Blocks.state("air"));
        world.setBlockAndUpdate(x, y - 1, z, state);
        // A falling block is itself scheduled so it keeps dropping instead of stopping after
        // a single block of travel.
        schedule(x, y - 1, z, 1);
    }

    /**
     * Fluid spread. A block flows down when it can, sideways when it cannot, and drains when
     * nothing upstream is feeding it. Source blocks (level 0) never drain.
     */
    private void applyFluid(WrappedBlockState fluid, int x, int y, int z) {
        boolean water = Blocks.isNamed(fluid, "water");
        int maxSpread = water ? WATER_MAX_SPREAD : LAVA_MAX_SPREAD;
        int delay = water ? 5 : 15;
        int level = fluidLevelOf(fluid);
        boolean source = level == 0;
        int effective = level >= FALLING ? 0 : level;

        if (!source && !isFed(fluid, level, x, y, z)) {
            world.setBlockAndUpdate(x, y, z, Blocks.state("air"));
            return;
        }
        WrappedBlockState below = y > 0 ? world.getBlockAt(x, y - 1, z) : Blocks.state("air");
        // Water pouring onto lava makes cobblestone; lava meeting water makes stone. This
        // must run before the generic falling branch, which would otherwise overwrite the
        // other fluid because fluids count as replaceable.
        if (y > world.getMinY() && (below != null && below.isFluid()) && !sameFluid(fluid, below)) {
            world.setBlockAndUpdate(x, y - 1, z, water ? Blocks.state("cobblestone") : Blocks.state("stone"));
            return;
        }
        if (y > world.getMinY() && Blocks.inTag(below, BlockTags.REPLACEABLE) && !sameFluid(fluid, below)) {
            world.setBlockAndUpdate(x, y - 1, z, fluidWithLevel(fluid, FALLING));
            schedule(x, y - 1, z, delay);
            return;
        }
        if (effective >= maxSpread) return;
        for (int[] offset : HORIZONTAL) {
            int nx = x + offset[0], nz = z + offset[1];
            WrappedBlockState neighbour = world.getBlockAt(nx, y, nz);
            if (sameFluid(fluid, neighbour)) {
                if (fluidLevelOf(neighbour) > effective + 1) {
                    world.setBlockAndUpdate(nx, y, nz, fluidWithLevel(fluid, effective + 1));
                    schedule(nx, y, nz, delay);
                }
                continue;
            }
            if ((neighbour != null && neighbour.isFluid())) {
                world.setBlockAndUpdate(nx, y, nz, water ? Blocks.state("cobblestone") : Blocks.state("stone"));
                continue;
            }
            if (!Blocks.inTag(neighbour, BlockTags.REPLACEABLE)) continue;
            world.setBlockAndUpdate(nx, y, nz, fluidWithLevel(fluid, effective + 1));
            schedule(nx, y, nz, delay);
        }
    }

    /** A flowing block survives while fed from above or by a shallower neighbour. */
    private boolean isFed(WrappedBlockState fluid, int level, int x, int y, int z) {
        if (y < world.getMaxY() && sameFluid(fluid, world.getBlockAt(x, y + 1, z))) return true;
        int effective = level >= FALLING ? 0 : level;
        for (int[] offset : HORIZONTAL) {
            WrappedBlockState neighbour = world.getBlockAt(x + offset[0], y, z + offset[1]);
            if (!sameFluid(fluid, neighbour)) continue;
            int neighbourLevel = fluidLevelOf(neighbour);
            if (neighbourLevel < FALLING && neighbourLevel < effective) return true;
        }
        return false;
    }

    private static boolean sameFluid(WrappedBlockState fluid, WrappedBlockState other) {
        return other != null && other.getType() == fluid.getType();
    }

    /** Leaves cut off from a log decay away. */
    private void applyLeafDecay(int x, int y, int z) {
        WrappedBlockState leaf = world.getBlockAt(x, y, z);
        if (!Blocks.inTag(leaf, BlockTags.LEAVES)) return;
        for (int dx = -LEAF_SUPPORT_RADIUS; dx <= LEAF_SUPPORT_RADIUS; dx++) {
            for (int dy = -LEAF_SUPPORT_RADIUS; dy <= LEAF_SUPPORT_RADIUS; dy++) {
                for (int dz = -LEAF_SUPPORT_RADIUS; dz <= LEAF_SUPPORT_RADIUS; dz++) {
                    if (Blocks.inTag(world.getBlockAt(x + dx, y + dy, z + dz), BlockTags.LOGS)) return;
                }
            }
        }
        breakNaturally(leaf, x, y, z);
    }

    private static boolean needsSupport(WrappedBlockState state) {
        if (state == null) return false;
        String name = state.getType().getName();
        return Blocks.isNamed(state, "cactus") || Blocks.same(state, Blocks.state("dead_bush"))
                || Blocks.inTag(state, BlockTags.SAPLINGS)
                || (name.endsWith("_door") && !name.contains("trapdoor"));
    }

    /** Cacti additionally refuse to stand against a solid neighbour, as in vanilla. */
    private boolean isSupported(WrappedBlockState state, int x, int y, int z) {
        if (y <= world.getMinY()) return false;
        WrappedBlockState below = world.getBlockAt(x, y - 1, z);
        String name = state.getType().getName();
        if (name.endsWith("_door") && !name.contains("trapdoor")) {
            com.github.retrooper.packetevents.protocol.world.states.enums.Half doorHalf =
                    state.hasProperty(com.github.retrooper.packetevents.protocol.world.states.type.StateValue.HALF)
                            ? state.getHalf() : com.github.retrooper.packetevents.protocol.world.states.enums.Half.LOWER;
            if (doorHalf == com.github.retrooper.packetevents.protocol.world.states.enums.Half.UPPER) {
                return below != null && below.getType() == state.getType()
                        && below.hasProperty(com.github.retrooper.packetevents.protocol.world.states.type.StateValue.HALF)
                        && below.getHalf() == com.github.retrooper.packetevents.protocol.world.states.enums.Half.LOWER;
            }
            return blocksMovement(below);
        }
        if (Blocks.isNamed(state, "cactus")) {
            if (!Blocks.same(below, Blocks.state("sand")) && !Blocks.isNamed(below, "cactus")) return false;
            for (int[] offset : HORIZONTAL) {
                if (blocksMovement(world.getBlockAt(x + offset[0], y, z + offset[1]))) return false;
            }
            return true;
        }
        return blocksMovement(below);
    }

    private void breakNaturally(WrappedBlockState state, int x, int y, int z) {
        String name = state == null ? "" : state.getType().getName();
        if (name.endsWith("_door") && !name.contains("trapdoor")) {
            com.github.retrooper.packetevents.protocol.world.states.enums.Half doorHalf =
                    state.hasProperty(com.github.retrooper.packetevents.protocol.world.states.type.StateValue.HALF)
                            ? state.getHalf() : com.github.retrooper.packetevents.protocol.world.states.enums.Half.LOWER;
            int lowerY = doorHalf == com.github.retrooper.packetevents.protocol.world.states.enums.Half.UPPER ? y - 1 : y;
            int upperY = lowerY + 1;
            WrappedBlockState lower = world.getBlockAt(x, lowerY, z);
            WrappedBlockState upper = world.getBlockAt(x, upperY, z);
            boolean lowerDoor = lower != null && lower.getType() == state.getType() && name.endsWith("_door");
            boolean upperDoor = upper != null && upper.getType() == state.getType() && name.endsWith("_door");
            if (lowerDoor) world.setBlockAndUpdate(x, lowerY, z, Blocks.state("air"));
            if (upperDoor) world.setBlockAndUpdate(x, upperY, z, Blocks.state("air"));
            if (lowerDoor || upperDoor) {
                BlockDrops.spawnDrop(world, x, lowerY, z, lowerDoor ? lower : upper, null, null);
                Effects.blockBreak(world, x, lowerY, z, lowerDoor ? lower : upper);
                if (lowerDoor && upperDoor) Effects.blockBreak(world, x, upperY, z, upper);
            }
            return;
        }
        BlockDrops.spawnDrop(world, x, y, z, state, null, null);
        world.setBlockAndUpdate(x, y, z, Blocks.state("air"));
        Effects.blockBreak(world, x, y, z, state);
    }



    private static long pack(int x, int y, int z) {
        return ((long) (x & 0x3ffffff) << 38) | ((long) (y & 0xfff) << 26) | (z & 0x3ffffff);
    }

    private static int unpackX(long packed) { return signed((int) (packed >> 38), 26); }
    private static int unpackY(long packed) { return (int) ((packed >> 26) & 0xfff); }
    private static int unpackZ(long packed) { return signed((int) (packed & 0x3ffffff), 26); }

    private static int signed(int value, int bits) {
        int mask = 1 << (bits - 1);
        return (value & (mask - 1)) - (value & mask);
    }

    private static boolean blocksMovement(WrappedBlockState state) {
        return state != null && state.getType() != null && state.getType().isBlocking();
    }


    private static int fluidLevelOf(WrappedBlockState state) {
        return state != null && state.hasProperty(StateValue.LEVEL) ? state.getLevel() : 0;
    }


    private static WrappedBlockState fluidWithLevel(WrappedBlockState fluid, int level) {
        WrappedBlockState copy = fluid.clone();
        copy.setLevel(Math.max(0, Math.min(15, level)));
        return copy;
    }

}
