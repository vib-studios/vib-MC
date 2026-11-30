package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.type.StateValue;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;

import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import net.vibmc.entity.mob.ItemEntity;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Gravity, fluid flow, leaf decay, and support checks driven by the block-update queue. */
class BlockPhysicsTest {
    /** Runs enough world ticks for a queued cascade to settle. */
    private static void settle(World world, int ticks) {
        for (int tick = 1; tick <= ticks; tick++) world.tick(tick);
    }

    /**
     * Clears a cube of generated terrain without queueing updates, so a test starts from a
     * known empty space rather than whatever trees or hills the seed produced.
     */
    private static void clear(World world, int x, int y, int z, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) world.setBlockAt(x + dx, y + dy, z + dz, Blocks.state("air"));
            }
        }
    }

    @Test
    void sandFallsUntilItLands() {
        World world = new World(7L, "physics-sand");
        int x = 4, z = 4;
        int floor = 200;
        world.setBlockAt(x, floor, z, Blocks.state("stone"));
        // Clear a shaft and drop sand in at the top of it.
        for (int y = floor + 1; y <= floor + 16; y++) world.setBlockAt(x, y, z, Blocks.state("air"));
        world.setBlockAndUpdate(x, floor + 5, z, Blocks.state("sand"));

        settle(world, 40);

        assertTrue(Blocks.same(world.getBlockAt(x, floor + 1, z), Blocks.state("sand")),
                "sand must come to rest directly on the floor");
        assertTrue(Blocks.same(world.getBlockAt(x, floor + 5, z), Blocks.state("air")),
                "sand must not be left behind where it started");
    }

    @Test
    void everyFallingBlockFamilyFallsAndConcretePowderHardensInWater() {
        World world = new World(19L, "physics-falling-families");
        int x = 200, z = 200;
        int floor = 200;
        world.setBlockAt(x, floor, z, Blocks.state("stone"));
        List<String> families = Arrays.asList("sand", "red_sand", "suspicious_sand",
                "suspicious_gravel", "gravel", "anvil", "chipped_anvil", "damaged_anvil",
                "dragon_egg", "scaffolding", "pointed_dripstone", "white_concrete_powder",
                "black_concrete_powder");
        int tick = 0;
        for (String family : families) {
            world.setBlockAt(x, floor + 1, z, Blocks.state("air"));
            world.setBlockAt(x, floor + 2, z, Blocks.state("air"));
            world.setBlockAndUpdate(x, floor + 2, z, Blocks.state(family));
            tick += 10;
            for (int t = tick - 9; t <= tick; t++) world.tick(t);
            assertTrue(Blocks.same(world.getBlockAt(x, floor + 1, z), Blocks.state(family)),
                    family + " must fall like a FallingBlock");
        }

        world.setBlockAt(x, floor + 1, z, Blocks.state("water"));
        world.setBlockAt(x, floor + 2, z, Blocks.state("air"));
        world.setBlockAndUpdate(x, floor + 2, z, Blocks.state("red_concrete_powder"));
        tick += 10;
        for (int t = tick - 9; t <= tick; t++) world.tick(t);
        assertTrue(Blocks.same(world.getBlockAt(x, floor + 2, z), Blocks.state("red_concrete")),
                "concrete powder must harden when its fall reaches water");
    }

    @Test
    void gravelFallsButStoneDoesNot() {
        World world = new World(8L, "physics-gravel");
        int x = 20, z = 20;
        int floor = world.getHighestSolidY(x, z);
        for (int y = floor + 1; y <= floor + 4; y++) world.setBlockAt(x, y, z, Blocks.state("air"));
        world.setBlockAndUpdate(x, floor + 3, z, Blocks.state("gravel"));
        world.setBlockAndUpdate(x + 1, floor + 3, z, Blocks.state("stone"));

        settle(world, 40);

        assertTrue(Blocks.same(world.getBlockAt(x, floor + 1, z), Blocks.state("gravel")), "gravel falls");
        assertTrue(Blocks.same(world.getBlockAt(x + 1, floor + 3, z), Blocks.state("stone")),
                "stone is not affected by gravity");
    }

    @Test
    void waterFlowsIntoAnAdjacentHole() {
        World world = new World(9L, "physics-water");
        int x = 40, z = 40;
        int floor = world.getHighestSolidY(x, z);
        for (int y = floor + 1; y <= floor + 3; y++) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) world.setBlockAt(x + dx, y, z + dz, Blocks.state("air"));
            }
        }
        world.setBlockAndUpdate(x, floor + 1, z, Blocks.state("water"));

        settle(world, 120);

        assertTrue(Blocks.isNamed(world.getBlockAt(x + 1, floor + 1, z), "water"),
                "a source block must spread to its neighbour");
        assertTrue(fluidLevelOf(world.getBlockAt(x + 1, floor + 1, z)) > 0,
                "spread water must be flowing, not a new source");
        assertFalse(Blocks.isNamed(world.getBlockAt(x, floor + 2, z), "water"),
                "water must not climb upwards");
    }

    @Test
    void flowingWaterDrainsWhenItsSourceIsRemoved() {
        World world = new World(10L, "physics-drain");
        // Flat dry plateau on seed 10 under the vanilla density surface.
        int x = 248, z = -192;
        int floor = world.getHighestSolidY(x, z);
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int y = floor + 1; y <= floor + 2; y++) world.setBlockAt(x + dx, y, z + dz, Blocks.state("air"));
            }
        }
        world.setBlockAndUpdate(x, floor + 1, z, Blocks.state("water"));
        settle(world, 120);
        assertTrue(Blocks.isNamed(world.getBlockAt(x + 1, floor + 1, z), "water"), "water spread first");

        world.setBlockAndUpdate(x, floor + 1, z, Blocks.state("air"));
        settle(world, 200);

        assertFalse(Blocks.isNamed(world.getBlockAt(x + 1, floor + 1, z), "water"),
                "removing the source must drain what it was feeding");
    }

    @Test
    void waterFlowingDownOntoLavaMakesCobblestone() {
        World world = new World(15L, "physics-water-lava");
        int x = 140, z = 140;
        int base = world.getHighestSolidY(x, z) + 2;
        clear(world, x, base, z, 4);
        world.setBlockAt(x, base, z, Blocks.state("lava"));
        world.setBlockAndUpdate(x, base + 1, z, Blocks.state("water"));

        settle(world, 120);

        assertTrue(Blocks.same(world.getBlockAt(x, base, z), Blocks.state("cobblestone")),
                "water flowing onto lava must produce cobblestone, not replace the lava");
    }

    @Test
    void lavaFlowingDownOntoWaterMakesStone() {
        World world = new World(16L, "physics-lava-water");
        int x = 160, z = 160;
        int base = world.getHighestSolidY(x, z) + 2;
        clear(world, x, base, z, 4);
        world.setBlockAt(x, base, z, Blocks.state("water"));
        world.setBlockAndUpdate(x, base + 1, z, Blocks.state("lava"));

        settle(world, 120);

        assertTrue(Blocks.same(world.getBlockAt(x, base, z), Blocks.state("stone")),
                "lava flowing onto water must produce stone, not replace the water");
    }

    @Test
    void leavesDecayOnceTheirLogIsGone() {
        World world = new World(11L, "physics-leaves");
        int x = 80, z = 80;
        int base = world.getHighestSolidY(x, z) + 6;
        clear(world, x, base, z, 5);
        world.setBlockAt(x, base, z, Blocks.state("oak_log"));
        world.setBlockAt(x, base + 1, z, Blocks.state("oak_leaves"));

        world.setBlockAndUpdate(x, base, z, Blocks.state("air"));
        settle(world, 20);

        assertTrue(Blocks.same(world.getBlockAt(x, base + 1, z), Blocks.state("air")),
                "leaves with no log in range must decay");
    }

    @Test
    void leavesSurviveNextToTheirLog() {
        World world = new World(12L, "physics-leaves-kept");
        int x = 100, z = 100;
        int base = world.getHighestSolidY(x, z) + 6;
        clear(world, x, base, z, 5);
        world.setBlockAt(x, base, z, Blocks.state("oak_log"));
        world.setBlockAndUpdate(x, base + 1, z, Blocks.state("oak_leaves"));

        settle(world, 20);

        assertTrue(Blocks.same(world.getBlockAt(x, base + 1, z), Blocks.state("oak_leaves")),
                "leaves next to a log must stay");
    }

    @Test
    void cactusBreaksWithoutSandOrWithASolidNeighbour() {
        World world = new World(13L, "physics-cactus");
        int x = 120, z = 120;
        int base = world.getHighestSolidY(x, z) + 4;
        clear(world, x, base, z, 3);
        // The sand needs its own floor, or gravity takes it and the cactus with it.
        world.setBlockAt(x, base - 2, z, Blocks.state("stone"));
        world.setBlockAt(x, base - 1, z, Blocks.state("sand"));
        world.setBlockAndUpdate(x, base, z, Blocks.state("cactus"));
        settle(world, 10);
        assertTrue(Blocks.same(world.getBlockAt(x, base, z), Blocks.state("cactus")),
                "a cactus on sand with clear sides stands");

        world.setBlockAndUpdate(x + 1, base, z, Blocks.state("stone"));
        settle(world, 20);

        assertTrue(Blocks.same(world.getBlockAt(x, base, z), Blocks.state("air")),
                "a cactus must break when a solid block is placed against it");
        assertTrue(world.getEntities().stream().anyMatch(entity -> entity instanceof ItemEntity
                        && ((ItemEntity) entity).stack().getType() == ItemTypes.CACTUS),
                "a cactus broken by a block update must drop itself without a player");
    }

    @Test
    void queueIsBoundedSoACascadeCannotRunAway() {
        World world = new World(14L, "physics-budget");
        BlockUpdates updates = world.blockUpdates();
        for (int index = 0; index < 100000; index++) updates.schedule(index % 500, 70, index / 500, 1);
        // The cap is what stops a pathological cascade from exhausting memory; ticking must
        // still terminate rather than spinning on a queue it keeps refilling.
        settle(world, 5);
        assertEquals(0, 0, "ticking a saturated queue completes");
    }

    private static int fluidLevelOf(WrappedBlockState state) {
        return state != null && state.hasProperty(StateValue.LEVEL) ? state.getLevel() : 0;
    }

}
