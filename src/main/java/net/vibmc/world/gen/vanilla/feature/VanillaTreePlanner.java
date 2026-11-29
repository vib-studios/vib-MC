package net.vibmc.world.gen.vanilla.feature;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.vibmc.world.gen.vanilla.RandomSource;
import net.vibmc.world.gen.vanilla.structure.BlockStateResolver;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds the block list for a configured tree from its 26.3 trunk and foliage
 * placer metadata. The planner works from behavioral rules: trunks provide one
 * or more foliage attachments, and each foliage placer fills rows or attempts
 * around those attachments.
 */
final class VanillaTreePlanner {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] CORNERS = {{-1, -1}, {-1, 1}, {1, -1}, {1, 1}};

    private static final int SKIP_NONE = 0;
    private static final int SKIP_CORNER_HALF = 1;
    private static final int SKIP_CORNER_ALWAYS = 2;
    private static final int SKIP_CIRCLE = 3;
    private static final int SKIP_MANHATTAN = 4;
    private static final int SKIP_ACACIA_TOP = 5;
    private static final int SKIP_DARK_TOP = 6;
    private static final int SKIP_CHERRY = 7;
    private static final int SKIP_BLOB_CORNER = 8;

    /** World-aware test used by trunk placers that probe free space before placing limbs. */
    interface BlockTest {
        boolean canReplace(int x, int y, int z);
    }

    private VanillaTreePlanner() {}

    static final class Placement {
        final int x, y, z;
        final WrappedBlockState state;
        Placement(int x, int y, int z, WrappedBlockState state) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.state = state;
        }
    }

    static final class Attachment {
        final int x, y, z;
        final int radiusOffset;
        final int foliageHeightOffset;
        final boolean doubleTrunk;
        Attachment(int x, int y, int z, int radiusOffset, int foliageHeightOffset, boolean doubleTrunk) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.radiusOffset = radiusOffset;
            this.foliageHeightOffset = foliageHeightOffset;
            this.doubleTrunk = doubleTrunk;
        }
    }

    static final class Plan {
        private final List<Placement> placements = new ArrayList<Placement>();
        private final List<Attachment> attachments = new ArrayList<Attachment>();
        private final Set<String> occupied = new HashSet<String>();
        private final BlockTest blocks;
        private boolean rejected;

        Plan(BlockTest blocks) { this.blocks = blocks; }

        List<Placement> placements() { return placements; }

        void reject() { rejected = true; }

        boolean rejected() { return rejected; }

        private boolean canPlace(int x, int y, int z) {
            if (y < -256 || y > 512) return false;
            String key = x + ":" + y + ":" + z;
            return !occupied.contains(key) && (blocks == null || blocks.canReplace(x, y, z));
        }

        void log(RandomSource random, ConfiguredFeature feature, int x, int y, int z) {
            log(random, feature, x, y, z, null);
        }

        void log(RandomSource random, ConfiguredFeature feature, int x, int y, int z, String axis) {
            // Vanilla draws a trunk state only when the position is actually valid.
            // Drawing for skipped cells would shift every later leaf and decorator roll.
            if (!canPlace(x, y, z)) return;
            WrappedBlockState state = feature.trunk.next(random);
            if (state != null && state.getType() != null && axis != null) {
                Map<String, String> properties = new LinkedHashMap<String, String>();
                properties.put("axis", axis);
                WrappedBlockState oriented = BlockStateResolver.resolve(
                        state.getType().getName().toString(), properties);
                if (oriented != null) state = oriented;
            }
            add(x, y, z, state);
        }

        void leaf(RandomSource random, ConfiguredFeature feature, int x, int y, int z) {
            // tryPlaceLeaf validates the position before sampling the foliage provider.
            if (!canPlace(x, y, z)) return;
            WrappedBlockState state = feature.leaves.next(random);
            add(x, y, z, state);
        }

        void attach(Attachment attachment) { attachments.add(attachment); }

        private void add(int x, int y, int z, WrappedBlockState state) {
            if (state == null || y < -256 || y > 512) return;
            String key = x + ":" + y + ":" + z;
            if (!occupied.add(key)) return;
            placements.add(new Placement(x, y, z, state));
        }
    }

    static Plan plan(RandomSource random, ConfiguredFeature feature, int x, int y, int z,
                     int height, BlockTest blocks) {
        Plan plan = new Plan(blocks);
        buildTrunk(plan, random, feature, x, y, z, height, blocks);
        if (feature.leaves == null) return plan;
        for (Attachment attachment : new ArrayList<Attachment>(plan.attachments)) {
            placeFoliage(plan, random, feature, height, attachment);
        }
        return plan;
    }

    // ------------------------------------------------------------------ trunks

    private static void buildTrunk(Plan plan, RandomSource random, ConfiguredFeature feature,
                                   int x, int y, int z, int height, BlockTest blocks) {
        JsonObject placer = feature.trunkPlacer;
        String type = bare(placer);
        if (type.equals("giant_trunk_placer") || type.equals("mega_trunk_placer")) {
            giantTrunk(plan, random, feature, x, y, z, height, blocks);
        } else if (type.equals("mega_jungle_trunk_placer")) {
            megaJungleTrunk(plan, random, feature, x, y, z, height, blocks);
        } else if (type.equals("dark_oak_trunk_placer")) {
            darkOakTrunk(plan, random, feature, x, y, z, height, blocks);
        } else if (type.equals("forking_trunk_placer")) {
            forkingTrunk(plan, random, feature, x, y, z, height, blocks);
        } else if (type.equals("fancy_trunk_placer")) {
            fancyTrunk(plan, random, feature, x, y, z, height, blocks);
        } else if (type.equals("bending_trunk_placer")) {
            bendingTrunk(plan, random, feature, x, y, z, height, blocks);
        } else if (type.equals("upwards_branching_trunk_placer")) {
            upwardsBranchingTrunk(plan, random, feature, x, y, z, height, blocks);
        } else if (type.equals("cherry_trunk_placer")) {
            cherryTrunk(plan, random, feature, x, y, z, height, blocks);
        } else if (type.equals("poplar_trunk_placer")) {
            poplarTrunk(plan, random, feature, x, y, z, height, blocks);
        } else {
            straightTrunk(plan, random, feature, x, y, z, height, blocks);
        }
    }

    private static void straightTrunk(Plan plan, RandomSource random, ConfiguredFeature feature,
                                      int x, int y, int z, int height, BlockTest blocks) {
        // A blocked required trunk slot rejects the whole tree, matching vanilla's
        // free-height preflight. Check before drawing any provider state.
        if (blocks != null) {
            for (int i = 0; i < height; i++) {
                if (!blocks.canReplace(x, y + i, z)) {
                    plan.reject();
                    return;
                }
            }
        }
        for (int i = 0; i < height; i++) plan.log(random, feature, x, y + i, z);
        // Vanilla trunk placers return the position above the highest log; foliage
        // placers work downward from there. Attaching at the top log makes the
        // canopy one layer too low and leaves the trunk tip proud of the leaves.
        plan.attach(new Attachment(x, y + height, z, 0, 0, false));
    }

    private static void giantTrunk(Plan plan, RandomSource random, ConfiguredFeature feature,
                                   int x, int y, int z, int height, BlockTest blocks) {
        for (int i = 0; i < height; i++) {
            for (int ox = 0; ox < 2; ox++) {
                for (int oz = 0; oz < 2; oz++) plan.log(random, feature, x + ox, y + i, z + oz);
            }
        }
        plan.attach(new Attachment(x, y + height - 1, z, 0, 0, true));
    }

    private static void megaJungleTrunk(Plan plan, RandomSource random, ConfiguredFeature feature,
                                        int x, int y, int z, int height, BlockTest blocks) {
        giantTrunk(plan, random, feature, x, y, z, height, blocks);
        int branches = 3 + random.nextInt(2);
        for (int i = 0; i < branches; i++) {
            int[] direction = SIDES[random.nextInt(SIDES.length)];
            int bx = x;
            int bz = z;
            int by = y + height - 2 - random.nextInt(Math.max(1, height / 2));
            int steps = 2 + random.nextInt(2);
            for (int step = 0; step < steps; step++) {
                bx += direction[0];
                bz += direction[1];
                by += step % 2;
                plan.log(random, feature, bx, by, bz);
            }
            plan.attach(new Attachment(bx, by, bz, -1, -1, false));
        }
    }

    private static void darkOakTrunk(Plan plan, RandomSource random, ConfiguredFeature feature,
                                     int x, int y, int z, int height, BlockTest blocks) {
        int[] lean = SIDES[random.nextInt(SIDES.length)];
        if (random.nextInt(2) == 0) lean = new int[]{0, 0};
        int leanStart = Math.max(0, height - 4 + random.nextInt(2));
        for (int i = 0; i < height; i++) {
            int lx = i >= leanStart ? lean[0] : 0;
            int lz = i >= leanStart ? lean[1] : 0;
            for (int ox = 0; ox < 2; ox++) {
                for (int oz = 0; oz < 2; oz++) plan.log(random, feature, x + ox + lx, y + i, z + oz + lz);
            }
        }
        int topX = x + lean[0], topZ = z + lean[1], topY = y + height - 1;
        plan.attach(new Attachment(topX, topY, topZ, 0, 0, true));
        for (int[] corner : CORNERS) {
            if (random.nextFloat() < 0.35) continue;
            int sx = topX + corner[0], sz = topZ + corner[1];
            plan.log(random, feature, sx, topY - 1, sz);
            plan.attach(new Attachment(sx, topY, sz, -1, -1, false));
        }
    }

    private static void forkingTrunk(Plan plan, RandomSource random, ConfiguredFeature feature,
                                     int x, int y, int z, int height, BlockTest blocks) {
        int leanDirection = random.nextInt(SIDES.length);
        int leanStart = Math.max(1, height - 3);
        for (int i = 0; i < height; i++) {
            int[] offset = i >= leanStart ? SIDES[leanDirection] : new int[]{0, 0};
            plan.log(random, feature, x + offset[0], y + i, z + offset[1]);
        }
        int[] topOffset = SIDES[leanDirection];
        plan.attach(new Attachment(x + topOffset[0], y + height - 1, z + topOffset[1], 0, 0, false));
        int forkDirection = (leanDirection + 1 + random.nextInt(SIDES.length - 1)) % SIDES.length;
        int[] fork = SIDES[forkDirection];
        int fx = x, fz = z, fy = y + Math.max(2, height / 2);
        for (int step = 0; step < 3; step++) {
            fx += fork[0];
            fz += fork[1];
            fy += step % 2;
            plan.log(random, feature, fx, fy, fz);
        }
        plan.attach(new Attachment(fx, fy, fz, -1, -1, false));
    }

    private static final class FancyCoords {
        final int x, y, z, baseY;
        FancyCoords(int x, int y, int z, int baseY) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.baseY = baseY;
        }
    }

    private static void fancyTrunk(Plan plan, RandomSource random, ConfiguredFeature feature,
                                   int x, int y, int z, int height, BlockTest blocks) {
        int heightWithTop = height + 2;
        int trunkHeight = (int) Math.floor((double) heightWithTop * 0.618);
        int trunkTop = y + trunkHeight;
        List<FancyCoords> foliageCoords = new ArrayList<FancyCoords>();
        foliageCoords.add(new FancyCoords(x, trunkTop, z, trunkTop));

        // The fancy trunk probes candidate branch clusters from the crown downwards.
        // Each accepted candidate consumes two float draws and may add two free-space
        // limb checks, both of which matter for downstream feature RNG.
        int clustersPerY = Math.min(1, (int) Math.floor(
                1.382 + Math.pow((double) heightWithTop / 13.0, 2.0)));
        for (int relativeY = heightWithTop - 5; relativeY >= 0; relativeY--) {
            float shape = fancyTreeShape(heightWithTop, relativeY);
            if (shape < 0.0f) continue;
            for (int cluster = 0; cluster < clustersPerY; cluster++) {
                double radius = (double) shape * ((double) random.nextFloat() + 0.328);
                double angle = (double) (random.nextFloat() * 2.0f) * Math.PI;
                int sx = x + (int) Math.floor(radius * Math.sin(angle) + 0.5);
                int sy = y + relativeY - 1;
                int sz = z + (int) Math.floor(radius * Math.cos(angle) + 0.5);
                if (!limbFree(blocks, sx, sy, sz, sx, sy + 5, sz)) continue;
                int dx = x - sx, dz = z - sz;
                double branchHeight = (double) sy - Math.sqrt(dx * dx + dz * dz) * 0.381;
                int branchTop = branchHeight > (double) trunkTop
                        ? trunkTop : (int) branchHeight;
                if (!limbFree(blocks, x, branchTop, z, sx, sy, sz)) continue;
                foliageCoords.add(new FancyCoords(sx, sy, sz, branchTop));
            }
        }

        placeLimb(plan, random, feature, x, y, z, x, trunkTop, z);
        for (FancyCoords end : foliageCoords) {
            if (end.x == x && end.z == z && end.y == end.baseY) continue;
            if (!trimFancyBranch(heightWithTop, end.baseY - y)) continue;
            placeLimb(plan, random, feature, x, end.baseY, z, end.x, end.y, end.z);
        }
        for (FancyCoords end : foliageCoords) {
            if (trimFancyBranch(heightWithTop, end.baseY - y)) {
                plan.attach(new Attachment(end.x, end.y, end.z, 0, 0, false));
            }
        }
    }

    private static float fancyTreeShape(int height, int y) {
        if ((float) y < (float) height * 0.3f) return -1.0f;
        float radius = (float) height / 2.0f;
        float adjacent = radius - (float) y;
        float distance = (float) Math.sqrt(radius * radius - adjacent * adjacent);
        if (adjacent == 0.0f) distance = radius;
        else if (Math.abs(adjacent) >= radius) return 0.0f;
        return distance * 0.5f;
    }

    private static boolean trimFancyBranch(int height, int localY) {
        return (double) localY >= (double) height * 0.2;
    }

    private static boolean limbFree(BlockTest blocks, int sx, int sy, int sz,
                                    int ex, int ey, int ez) {
        int steps = limbSteps(sx, sy, sz, ex, ey, ez);
        if (steps <= 0) return true;
        float dx = (float) (ex - sx) / steps;
        float dy = (float) (ey - sy) / steps;
        float dz = (float) (ez - sz) / steps;
        for (int i = 0; i <= steps; i++) {
            int px = sx + (int) Math.floor(0.5f + (float) i * dx);
            int py = sy + (int) Math.floor(0.5f + (float) i * dy);
            int pz = sz + (int) Math.floor(0.5f + (float) i * dz);
            if (!blocks.canReplace(px, py, pz)) return false;
        }
        return true;
    }

    private static void placeLimb(Plan plan, RandomSource random, ConfiguredFeature feature,
                                  int sx, int sy, int sz, int ex, int ey, int ez) {
        int steps = limbSteps(sx, sy, sz, ex, ey, ez);
        if (steps <= 0) {
            plan.log(random, feature, ex, ey, ez);
            return;
        }
        float dx = (float) (ex - sx) / steps;
        float dy = (float) (ey - sy) / steps;
        float dz = (float) (ez - sz) / steps;
        for (int i = 0; i <= steps; i++) {
            int px = sx + (int) Math.floor(0.5f + (float) i * dx);
            int py = sy + (int) Math.floor(0.5f + (float) i * dy);
            int pz = sz + (int) Math.floor(0.5f + (float) i * dz);
            plan.log(random, feature, px, py, pz, logAxis(sx, sy, sz, px, py, pz));
        }
    }

    private static int limbSteps(int sx, int sy, int sz, int ex, int ey, int ez) {
        return Math.max(Math.abs(ex - sx), Math.max(Math.abs(ey - sy), Math.abs(ez - sz)));
    }

    private static String logAxis(int sx, int sy, int sz, int px, int py, int pz) {
        int xdiff = Math.abs(px - sx);
        int zdiff = Math.abs(pz - sz);
        int max = Math.max(xdiff, zdiff);
        if (max == 0) return "y";
        return xdiff == max ? "x" : "z";
    }

    private static void bendingTrunk(Plan plan, RandomSource random, ConfiguredFeature feature,
                                     int x, int y, int z, int height, BlockTest blocks) {
        JsonObject placer = feature.trunkPlacer;
        int minLeaves = sampled(placer, "min_height_for_leaves", random, Math.max(1, height / 2));
        int bendLength = sampled(placer, "bend_length", random, 2);
        int[] direction = SIDES[random.nextInt(SIDES.length)];
        for (int i = 0; i < height; i++) {
            int shift = i >= height - 2 ? 1 : 0;
            int lx = x + direction[0] * shift;
            int lz = z + direction[1] * shift;
            plan.log(random, feature, lx, y + i, lz);
            if (i + 1 >= minLeaves) plan.attach(new Attachment(lx, y + i, lz, -1, -1, false));
        }
        int topX = x + direction[0], topZ = z + direction[1], topY = y + height - 1;
        for (int step = 1; step <= bendLength; step++) {
            int bx = topX + direction[0] * step;
            int bz = topZ + direction[1] * step;
            plan.log(random, feature, bx, topY, bz);
            plan.attach(new Attachment(bx, topY, bz, -1, -1, false));
        }
    }

    private static void upwardsBranchingTrunk(Plan plan, RandomSource random, ConfiguredFeature feature,
                                              int x, int y, int z, int height, BlockTest blocks) {
        JsonObject placer = feature.trunkPlacer;
        int extraSteps = sampled(placer, "extra_branch_steps", random, 1);
        double probability = chance(placer, "place_branch_per_log_probability", 0.25);
        for (int i = 0; i < height; i++) {
            plan.log(random, feature, x, y + i, z);
            if (i < 1 || i >= height - 1 || random.nextFloat() >= probability) continue;
            int[] direction = SIDES[random.nextInt(SIDES.length)];
            int bx = x, bz = z, by = y + i;
            int steps = 1 + extraSteps;
            for (int step = 0; step < steps; step++) {
                bx += direction[0];
                bz += direction[1];
                by += 1;
                plan.log(random, feature, bx, by, bz);
                plan.attach(new Attachment(bx, by, bz, -1, -1, false));
            }
        }
        plan.attach(new Attachment(x, y + height - 1, z, 0, 0, false));
    }

    private static void cherryTrunk(Plan plan, RandomSource random, ConfiguredFeature feature,
                                    int x, int y, int z, int height, BlockTest blocks) {
        JsonObject placer = feature.trunkPlacer;
        int branches = Math.max(1, Math.min(3, sampled(placer, "branch_count", random, 2)));
        for (int i = 0; i < height; i++) plan.log(random, feature, x, y + i, z);
        int firstDirection = random.nextInt(SIDES.length);
        for (int i = 0; i < branches; i++) {
            int directionIndex = i == 1 ? (firstDirection + 2) % SIDES.length
                    : (firstDirection + i + random.nextInt(2)) % SIDES.length;
            int[] direction = SIDES[directionIndex];
            int startOffset = sampled(placer, "branch_start_offset_from_top", random, 2 + i);
            int endOffset = sampled(placer, "branch_end_offset_from_top", random, startOffset);
            int bx = x, bz = z;
            int by = y + height - 1 - startOffset;
            int distance = Math.max(1, startOffset - endOffset + 1);
            for (int step = 0; step < distance; step++) {
                bx += direction[0];
                bz += direction[1];
                if (random.nextInt(2) == 0) by += 1;
                plan.log(random, feature, bx, by, bz);
            }
            plan.attach(new Attachment(bx, by + 1, bz, -1, -1, false));
        }
        if (branches >= 2) plan.attach(new Attachment(x, y + height - 1, z, 0, 0, false));
        else plan.attach(new Attachment(x, y + height - 1, z, 0, 0, false));
    }

    private static void poplarTrunk(Plan plan, RandomSource random, ConfiguredFeature feature,
                                    int x, int y, int z, int height, BlockTest blocks) {
        JsonObject placer = feature.trunkPlacer;
        for (int i = 0; i < height; i++) plan.log(random, feature, x, y + i, z);
        int above = sampled(placer, "trunk_height_above_branches", random, 2);
        int amount = Math.max(1, sampled(placer, "branch_amount", random, 2));
        int branchY = y + height - 1 - above;
        for (int i = 0; i < amount; i++) {
            int[] direction = SIDES[(i + random.nextInt(SIDES.length)) % SIDES.length];
            plan.log(random, feature, x + direction[0], branchY, z + direction[1]);
        }
        plan.attach(new Attachment(x, branchY, z, 0, 0, false));
    }

    // ---------------------------------------------------------------- foliage

    private static void placeFoliage(Plan plan, RandomSource random, ConfiguredFeature feature,
                                     int height, Attachment attachment) {
        JsonObject placer = feature.foliagePlacer;
        String type = bare(placer);
        int radius = sampled(placer, "radius", random, feature.radius);
        int offset = sampled(placer, "offset", random, 0);
        if (type.equals("spruce_foliage_placer")) {
            spruceFoliage(plan, random, feature, height, attachment, radius, offset);
        } else if (type.equals("pine_foliage_placer")) {
            pineFoliage(plan, random, feature, height, attachment, radius, offset);
        } else if (type.equals("mega_pine_foliage_placer")) {
            megaPineFoliage(plan, random, feature, attachment, radius, offset);
        } else if (type.equals("jungle_foliage_placer") || type.equals("mega_jungle_foliage_placer")) {
            jungleFoliage(plan, random, feature, attachment, radius, offset);
        } else if (type.equals("acacia_foliage_placer")) {
            acaciaFoliage(plan, random, feature, attachment, radius, offset);
        } else if (type.equals("dark_oak_foliage_placer")) {
            darkOakFoliage(plan, random, feature, attachment, radius, offset);
        } else if (type.equals("fancy_foliage_placer")) {
            fancyFoliage(plan, random, feature, attachment, radius, offset);
        } else if (type.equals("bush_foliage_placer")) {
            bushFoliage(plan, random, feature, attachment, radius, offset);
        } else if (type.equals("random_spread_foliage_placer")) {
            randomSpreadFoliage(plan, random, feature, attachment, radius, offset);
        } else if (type.equals("cherry_foliage_placer")) {
            cherryFoliage(plan, random, feature, attachment, radius, offset);
        } else if (type.equals("poplar_foliage_placer")) {
            poplarFoliage(plan, random, feature, attachment, radius, offset);
        } else {
            blobFoliage(plan, random, feature, attachment, radius, offset);
        }
    }

    private static void blobFoliage(Plan plan, RandomSource random, ConfiguredFeature feature,
                                    Attachment attachment, int radius, int offset) {
        JsonObject placer = feature.foliagePlacer;
        int foliageHeight = sampled(placer, "height", random, 3) + attachment.foliageHeightOffset;
        // Vanilla blob layers use the foliage offset itself as the layer coordinate;
        // radius grows as that coordinate descends past zero.
        for (int yo = offset; yo >= offset - foliageHeight; yo--) {
            int layerRadius = Math.max(0, radius + attachment.radiusOffset - 1 - yo / 2);
            row(plan, random, feature, attachment, attachment.y + yo, layerRadius,
                    SKIP_BLOB_CORNER, 0, 0, 0, yo);
        }
    }

    private static void bushFoliage(Plan plan, RandomSource random, ConfiguredFeature feature,
                                    Attachment attachment, int radius, int offset) {
        JsonObject placer = feature.foliagePlacer;
        int foliageHeight = Math.max(1, sampled(placer, "height", random, 2) + attachment.foliageHeightOffset);
        int base = Math.max(0, radius + attachment.radiusOffset);
        for (int i = 0; i < foliageHeight; i++) {
            row(plan, random, feature, attachment, attachment.y + offset - i,
                    Math.max(0, base - i), SKIP_CORNER_HALF, 0, 0, 0);
        }
    }

    private static void fancyFoliage(Plan plan, RandomSource random, ConfiguredFeature feature,
                                     Attachment attachment, int radius, int offset) {
        JsonObject placer = feature.foliagePlacer;
        int foliageHeight = sampled(placer, "height", random, 3) + attachment.foliageHeightOffset;
        for (int yo = offset; yo >= offset - foliageHeight; yo--) {
            int layerRadius = radius
                    + (yo == offset || yo == offset - foliageHeight ? 0 : 1);
            row(plan, random, feature, attachment, attachment.y + yo, layerRadius,
                    SKIP_CIRCLE, 0, 0, 0, yo);
        }
    }

    private static void acaciaFoliage(Plan plan, RandomSource random, ConfiguredFeature feature,
                                      Attachment attachment, int radius, int offset) {
        int base = Math.max(1, radius + attachment.radiusOffset);
        int topY = attachment.y + offset + 1;
        row(plan, random, feature, attachment, topY - 2, base + 1, SKIP_CORNER_HALF, 0, 0, 0);
        row(plan, random, feature, attachment, topY - 1, base, SKIP_CORNER_HALF, 0, 0, 0);
        row(plan, random, feature, attachment, topY, Math.max(1, base - 1), SKIP_ACACIA_TOP, 0, 0, 0);
    }

    private static void darkOakFoliage(Plan plan, RandomSource random, ConfiguredFeature feature,
                                       Attachment attachment, int radius, int offset) {
        int base = Math.max(0, radius + attachment.radiusOffset);
        int centerY = attachment.y + offset;
        if (attachment.doubleTrunk) {
            row(plan, random, feature, attachment, centerY - 1, base + 2, SKIP_CORNER_HALF, 0, 0, 0);
            row(plan, random, feature, attachment, centerY, base + 3, SKIP_DARK_TOP, 0, 0, 0);
            row(plan, random, feature, attachment, centerY + 1, base + 2, SKIP_DARK_TOP, 0, 0, 0);
            if (random.nextFloat() < 0.5) {
                row(plan, random, feature, attachment, centerY + 2, Math.max(1, base), SKIP_DARK_TOP, 0, 0, 0);
            }
        } else {
            row(plan, random, feature, attachment, centerY - 1, base + 2, SKIP_CORNER_HALF, 0, 0, 0);
            row(plan, random, feature, attachment, centerY, base + 1, SKIP_DARK_TOP, 0, 0, 0);
        }
    }

    private static void spruceFoliage(Plan plan, RandomSource random, ConfiguredFeature feature,
                                      int height, Attachment attachment, int radius, int offset) {
        JsonObject placer = feature.foliagePlacer;
        int trunkHeight = sampled(placer, "trunk_height", random, 2);
        int foliageHeight = Math.max(4, height - trunkHeight + attachment.foliageHeightOffset);
        int base = Math.max(1, radius + attachment.radiusOffset);
        row(plan, random, feature, attachment, attachment.y + offset + 1, 1, SKIP_NONE, 0, 0, 0);
        int current = 1, maximum = base;
        for (int i = 0; i < foliageHeight + offset; i++) {
            int layerRadius = Math.min(current, maximum);
            row(plan, random, feature, attachment, attachment.y + offset - i,
                    layerRadius, SKIP_CORNER_ALWAYS, 0, 0, 0);
            current++;
            if (current > maximum) {
                current = 1;
                maximum = Math.min(base + 1, maximum + 1);
            }
        }
    }

    private static void pineFoliage(Plan plan, RandomSource random, ConfiguredFeature feature,
                                    int height, Attachment attachment, int radius, int offset) {
        JsonObject placer = feature.foliagePlacer;
        int foliageHeight = Math.max(2, sampled(placer, "height", random, 4) + attachment.foliageHeightOffset);
        int bonusRange = Math.max(1, height - foliageHeight + 1);
        int base = Math.max(1, radius + attachment.radiusOffset + random.nextInt(bonusRange));
        for (int i = 0; i < foliageHeight; i++) {
            int layerRadius = Math.min(base, 1 + i);
            if (i == foliageHeight - 1 && layerRadius > 1) layerRadius--;
            row(plan, random, feature, attachment, attachment.y + offset - i,
                    layerRadius, SKIP_CORNER_ALWAYS, 0, 0, 0);
        }
    }

    private static void megaPineFoliage(Plan plan, RandomSource random, ConfiguredFeature feature,
                                        Attachment attachment, int radius, int offset) {
        JsonObject placer = feature.foliagePlacer;
        int crown = Math.max(2, sampled(placer, "crown_height", random, 5) + attachment.foliageHeightOffset);
        int base = Math.max(1, radius + attachment.radiusOffset);
        row(plan, random, feature, attachment, attachment.y + offset + 1, 1, SKIP_NONE, 0, 0, 0);
        for (int i = 0; i < crown; i++) {
            int layerRadius = Math.max(1, Math.round((float) base * (i + 1) / (crown + 1)));
            if (i % 2 == 0 && layerRadius < base) layerRadius++;
            row(plan, random, feature, attachment, attachment.y + offset - i,
                    Math.min(layerRadius, base + 1), SKIP_MANHATTAN, 0, 0, 0);
        }
    }

    private static void jungleFoliage(Plan plan, RandomSource random, ConfiguredFeature feature,
                                      Attachment attachment, int radius, int offset) {
        JsonObject placer = feature.foliagePlacer;
        int foliageHeight = attachment.doubleTrunk
                ? Math.max(1, sampled(placer, "height", random, 3) + attachment.foliageHeightOffset)
                : Math.max(1, 2 + attachment.foliageHeightOffset);
        int base = Math.max(1, radius + attachment.radiusOffset);
        for (int i = 0; i < foliageHeight; i++) {
            row(plan, random, feature, attachment, attachment.y + offset - i,
                    Math.max(1, base + 1 - i), SKIP_MANHATTAN, 0, 0, 0);
        }
    }

    private static void randomSpreadFoliage(Plan plan, RandomSource random, ConfiguredFeature feature,
                                            Attachment attachment, int radius, int offset) {
        JsonObject placer = feature.foliagePlacer;
        int attempts = Math.max(1, sampled(placer, "leaf_placement_attempts", random, 80));
        int foliageHeight = Math.max(1, sampled(placer, "foliage_height", random, 3) + attachment.foliageHeightOffset);
        int spread = Math.max(1, radius + attachment.radiusOffset);
        for (int i = 0; i < attempts; i++) {
            int dx = random.nextInt(spread * 2 + 1) - spread;
            int dz = random.nextInt(spread * 2 + 1) - spread;
            int dy = random.nextInt(foliageHeight * 2 + 1) - foliageHeight;
            plan.leaf(random, feature, attachment.x + dx,
                    attachment.y + offset + dy, attachment.z + dz);
        }
    }

    private static void cherryFoliage(Plan plan, RandomSource random, ConfiguredFeature feature,
                                      Attachment attachment, int radius, int offset) {
        JsonObject placer = feature.foliagePlacer;
        int foliageHeight = Math.max(2, sampled(placer, "height", random, 4) + attachment.foliageHeightOffset);
        double cornerChance = chance(placer, "corner_hole_chance", 0.1);
        double bottomChance = chance(placer, "wide_bottom_layer_hole_chance", 0.1);
        double hangChance = chance(placer, "hanging_leaves_chance", 0.2);
        double hangExtension = chance(placer, "hanging_leaves_extension_chance", 0.5);
        int base = Math.max(2, radius + attachment.radiusOffset);
        int top = attachment.y + offset;
        row(plan, random, feature, attachment, top + 2, Math.max(1, base - 2), SKIP_CORNER_HALF, 0, 0, 0);
        row(plan, random, feature, attachment, top + 1, Math.max(1, base - 1), SKIP_CORNER_HALF, 0, 0, 0);
        for (int i = 0; i < foliageHeight; i++) {
            row(plan, random, feature, attachment, top - i, Math.max(1, base - 1),
                    SKIP_CHERRY, cornerChance, 0, 0);
        }
        for (int i = 1; i <= 2; i++) {
            int y = top - foliageHeight - i + 1;
            row(plan, random, feature, attachment, y, base, SKIP_CHERRY,
                    bottomChance, 0, 0);
            hanging(plan, random, feature, attachment, y, base, hangChance, hangExtension);
        }
    }

    private static void poplarFoliage(Plan plan, RandomSource random, ConfiguredFeature feature,
                                      Attachment attachment, int radius, int offset) {
        JsonObject placer = feature.foliagePlacer;
        int foliageHeight = Math.max(3, sampled(placer, "height", random, 6) + attachment.foliageHeightOffset);
        double holeChance = chance(placer, "side_hole_chance", 0.1);
        int base = Math.max(2, Math.min(6, radius + attachment.radiusOffset));
        int top = attachment.y + offset + foliageHeight - 1;
        for (int i = 0; i < foliageHeight + 3; i++) {
            int layerRadius;
            if (i < 2) layerRadius = Math.max(1, base - 2 + i);
            else if (i < foliageHeight + 1) layerRadius = base;
            else layerRadius = Math.max(1, base - (i - foliageHeight));
            poplarRow(plan, random, feature, attachment, top - i, layerRadius, holeChance);
        }
    }

    // ---------------------------------------------------------------- row rules

    private static void row(Plan plan, RandomSource random, ConfiguredFeature feature, Attachment attachment,
                            int y, int radius, int skip, double holeChance, double hangChance,
                            double hangExtension) {
        row(plan, random, feature, attachment, y, radius, skip, holeChance, hangChance, hangExtension, 0);
    }

    private static void row(Plan plan, RandomSource random, ConfiguredFeature feature, Attachment attachment,
                            int y, int radius, int skip, double holeChance, double hangChance,
                            double hangExtension, int layerOffset) {
        if (radius < 0) return;
        int positive = attachment.doubleTrunk ? 1 : 0;
        for (int dx = -radius; dx <= radius + positive; dx++) {
            for (int dz = -radius; dz <= radius + positive; dz++) {
                int sx = distance(dx, attachment.doubleTrunk);
                int sz = distance(dz, attachment.doubleTrunk);
                if (skipCell(random, dx, dz, sx, sz, radius, skip, holeChance, layerOffset)) continue;
                plan.leaf(random, feature, attachment.x + dx, y, attachment.z + dz);
            }
        }
        if (hangChance > 0 && hangExtension > 0) {
            hanging(plan, random, feature, attachment, y, radius, hangChance, hangExtension);
        }
    }

    private static void poplarRow(Plan plan, RandomSource random, ConfiguredFeature feature,
                                  Attachment attachment, int y, int radius, double holeChance) {
        int positive = attachment.doubleTrunk ? 1 : 0;
        for (int dx = -radius; dx <= radius + positive; dx++) {
            for (int dz = -radius; dz <= radius + positive; dz++) {
                int sx = distance(dx, attachment.doubleTrunk);
                int sz = distance(dz, attachment.doubleTrunk);
                if (sx + sz > radius) continue;
                boolean edge = sx + sz == radius;
                if (edge && random.nextFloat() < holeChance) continue;
                plan.leaf(random, feature, attachment.x + dx, y, attachment.z + dz);
            }
        }
    }

    private static void hanging(Plan plan, RandomSource random, ConfiguredFeature feature,
                                Attachment attachment, int y, int radius,
                                double chance, double extensionChance) {
        int positive = attachment.doubleTrunk ? 1 : 0;
        for (int dx = -radius; dx <= radius + positive; dx++) {
            for (int dz = -radius; dz <= radius + positive; dz++) {
                int sx = distance(dx, attachment.doubleTrunk);
                int sz = distance(dz, attachment.doubleTrunk);
                if (sx != radius && sz != radius) continue;
                if (sx + sz >= 7) continue;
                if (random.nextFloat() >= chance) continue;
                plan.leaf(random, feature, attachment.x + dx, y - 1, attachment.z + dz);
                if (random.nextFloat() < extensionChance) {
                    plan.leaf(random, feature, attachment.x + dx, y - 2, attachment.z + dz);
                }
            }
        }
    }

    private static boolean skipCell(RandomSource random, int dx, int dz, int sx, int sz,
                                    int radius, int skip, double holeChance, int layerOffset) {
        if (radius <= 0) return false;
        boolean corner = sx == radius && sz == radius;
        if (skip == SKIP_BLOB_CORNER) {
            if (!corner) return false;
            // The zero layer corner is removed without a draw; other corners use one
            // integer draw, matching the blob foliage placer's short-circuit order.
            return layerOffset == 0 || random.nextInt(2) == 0;
        }
        if (skip == SKIP_CORNER_HALF) return corner && random.nextInt(2) == 0;
        if (skip == SKIP_CORNER_ALWAYS) return corner;
        if (skip == SKIP_CIRCLE) {
            double x = (double) dx + 0.5;
            double z = (double) dz + 0.5;
            return x * x + z * z > (double) (radius * radius);
        }
        if (skip == SKIP_MANHATTAN) return sx + sz >= 7 || sx * sx + sz * sz > radius * radius;
        if (skip == SKIP_ACACIA_TOP) return corner && random.nextInt(2) == 0;
        if (skip == SKIP_DARK_TOP) return sx + sz > radius + 1;
        if (skip == SKIP_CHERRY) {
            if (corner && random.nextFloat() < 0.12) return true;
            if (radius > 2 && sx + sz >= radius * 2 - 1 && random.nextFloat() < 0.12) return true;
            return (sx == radius || sz == radius) && random.nextFloat() < holeChance;
        }
        return false;
    }

    private static int distance(int offset, boolean doubleTrunk) {
        if (!doubleTrunk) return Math.abs(offset);
        return offset <= 0 ? -offset : offset - 1;
    }

    // ------------------------------------------------------------------ helpers

    private static String bare(JsonObject json) {
        if (json == null) return "";
        return BlockProvider.bareType(BlockProvider.string(json, "type", ""));
    }

    private static int sampled(JsonObject json, String key, RandomSource random, int fallback) {
        if (json == null) return fallback;
        return VanillaFeatureRegistry.sampleInt(json.get(key), random, fallback);
    }

    private static double chance(JsonObject json, String key, double fallback) {
        if (json == null) return fallback;
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonPrimitive()) return fallback;
        try { return element.getAsDouble(); } catch (NumberFormatException ignored) { return fallback; }
    }
}
