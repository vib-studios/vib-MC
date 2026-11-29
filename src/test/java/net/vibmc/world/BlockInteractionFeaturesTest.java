package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.type.StateValue;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.enums.Half;
import com.github.retrooper.packetevents.protocol.world.states.enums.West;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.entity.mob.PrimedTntEntity;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Gameplay regressions for blocks whose modern state used to be impossible to represent. */
class BlockInteractionFeaturesTest {
    @TempDir Path temporaryDirectory;

    private World world(String name) {
        return new World(44L, name, new WorldStorage(temporaryDirectory.resolve(name).toString()),
                WorldEnvironment.OVERWORLD);
    }

    private ServerPlayer player(World world) {
        ServerPlayer player = new ServerPlayer(world, null, "Builder", UUID.randomUUID());
        // Block interactions are reach-limited; the fixtures click around (0, 90, 0).
        player.setPosition(2.5, 90, 0.5);
        return player;
    }

    private void hold(ServerPlayer player, ItemType item, int amount) {
        player.getInventory().setSlot(0, ItemStack.builder().type(item).amount(amount).build());
    }

    @Test
    void doorsPlaceBothHalvesAndToggleAsOneBlock() {
        World world = world("doors");
        ServerPlayer player = player(world);
        hold(player, ItemTypes.OAK_DOOR, 2);

        BlockInteractionService.place(player, 0, 90, 0, 1);

        WrappedBlockState lower = world.getBlockAt(0, 91, 0);
        WrappedBlockState upper = world.getBlockAt(0, 92, 0);
        assertTrue(Blocks.isNamed(lower, "oak_door"));
        assertTrue(Blocks.isNamed(upper, "oak_door"));
        assertEquals(Half.LOWER, lower.getHalf());
        assertEquals(Half.UPPER, upper.getHalf());
        assertFalse(lower.isOpen());
        assertFalse(upper.isOpen());

        BlockInteractionService.place(player, 0, 91, 0, 1);
        assertTrue(world.getBlockAt(0, 91, 0).isOpen());
        assertTrue(world.getBlockAt(0, 92, 0).isOpen());

        BlockInteractionService.place(player, 0, 91, 0, 1);
        assertFalse(world.getBlockAt(0, 91, 0).isOpen());
        assertFalse(world.getBlockAt(0, 92, 0).isOpen());
    }

    @Test
    void diggingEitherDoorHalfRemovesBothAndDropsOneDoor() {
        for (int brokenY : new int[]{91, 92}) {
            World world = world("door-break-" + brokenY);
            ServerPlayer player = player(world);
            hold(player, ItemTypes.OAK_DOOR, 2);

            BlockInteractionService.place(player, 0, 90, 0, 1);
            BlockInteractionService.dig(player, 2, 0, brokenY, 0);

            assertTrue(Blocks.inTag(world.getBlockAt(0, 91, 0), BlockTags.AIR));
            assertTrue(Blocks.inTag(world.getBlockAt(0, 92, 0), BlockTags.AIR));
            List<ItemEntity> drops = new java.util.ArrayList<>();
            for (net.vibmc.entity.Entity entity : world.getEntities()) {
                if (entity instanceof ItemEntity) drops.add((ItemEntity) entity);
            }
            assertEquals(1, drops.size(), "a two-block door must only drop one item");
            assertEquals(ItemTypes.OAK_DOOR, drops.get(0).stack().getType());
            assertEquals(1, drops.get(0).stack().getAmount());
        }
    }

    @Test
    void flintAndSteelPrimesClickedTntInsteadOfPlacingFire() {
        World world = world("tnt");
        world.setBlockAt(0, 90, 0, Blocks.state("tnt"));
        ServerPlayer player = player(world);
        hold(player, ItemTypes.FLINT_AND_STEEL, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);

        assertTrue(Blocks.inTag(world.getBlockAt(0, 90, 0), BlockTags.AIR),
                "igniting TNT must consume the block");
        assertEquals(1, primedTnt(world).size(), "igniting TNT must spawn a primed-TNT entity");
        assertTrue(Blocks.inTag(world.getBlockAt(0, 91, 0), BlockTags.AIR),
                "lighting TNT must not also place a fire block above it");
    }

    @Test
    void primedTntEntityExplodesAfterItsFuse() {
        World world = world("tnt-explode");
        world.setBlockAt(0, 89, 0, Blocks.state("stone"));
        world.setBlockAt(1, 89, 0, Blocks.state("stone"));
        world.setBlockAt(0, 90, 0, Blocks.state("tnt"));
        world.setBlockAt(1, 90, 0, Blocks.state("stone"));
        ServerPlayer player = player(world);
        hold(player, ItemTypes.FLINT_AND_STEEL, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);
        for (int tick = 0; tick <= 40; tick++) world.tick(tick);
        assertEquals(1, primedTnt(world).size(),
                "a freshly primed TNT entity must live for its full fuse");
        for (int tick = 41; tick <= 80; tick++) world.tick(tick);

        assertTrue(primedTnt(world).isEmpty(), "the entity must be removed when it detonates");
        assertTrue(Blocks.inTag(world.getBlockAt(0, 90, 0), BlockTags.AIR));
        assertTrue(Blocks.inTag(world.getBlockAt(1, 90, 0), BlockTags.AIR));
    }

    @Test
    void explosionPrimesNearbyTntInsteadOfDroppingIt() {
        World world = world("tnt-chain");
        world.setBlockAt(0, 89, 0, Blocks.state("stone"));
        world.setBlockAt(2, 89, 0, Blocks.state("stone"));
        world.setBlockAt(0, 90, 0, Blocks.state("tnt"));
        world.setBlockAt(2, 90, 0, Blocks.state("tnt"));
        ServerPlayer player = player(world);
        hold(player, ItemTypes.FLINT_AND_STEEL, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);
        for (int tick = 0; tick <= 80; tick++) world.tick(tick);

        assertTrue(Blocks.inTag(world.getBlockAt(0, 90, 0), BlockTags.AIR));
        assertTrue(Blocks.inTag(world.getBlockAt(2, 90, 0), BlockTags.AIR));
        assertEquals(1, primedTnt(world).size(),
                "an explosion must prime nearby TNT as another entity, not drop it as an item");
        for (net.vibmc.entity.Entity entity : world.getEntities()) {
            if (entity instanceof ItemEntity) {
                assertNotEquals(ItemTypes.TNT, ((ItemEntity) entity).stack().getType());
            }
        }

        for (int tick = 81; tick <= 95; tick++) world.tick(tick);
        assertTrue(primedTnt(world).isEmpty(), "the chained TNT entity must also detonate");
        assertTrue(Blocks.inTag(world.getBlockAt(2, 90, 0), BlockTags.AIR));
    }

    private static List<PrimedTntEntity> primedTnt(World world) {
        List<PrimedTntEntity> entities = new java.util.ArrayList<>();
        for (net.vibmc.entity.Entity entity : world.getEntities()) {
            if (entity instanceof PrimedTntEntity) entities.add((PrimedTntEntity) entity);
        }
        return entities;
    }

    @Test
    void flintAndSteelLightsAnOrdinaryBlockFace() {
        World world = world("fire");
        world.setBlockAt(0, 90, 0, Blocks.state("stone"));
        ServerPlayer player = player(world);
        hold(player, ItemTypes.FLINT_AND_STEEL, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);

        assertTrue(Blocks.inTag(world.getBlockAt(0, 91, 0), BlockTags.FIRE),
                "flint and steel must create a fire block even without a portal frame");
        assertEquals(0, world.getBlockAt(0, 91, 0).getAge());
    }

    @Test
    void fenceGatesToggleAndKnowWhenTheyAreBetweenWalls() {
        World world = world("gates");
        world.setBlockAt(0, 91, -1, Blocks.state("cobblestone_wall"));
        world.setBlockAt(0, 91, 1, Blocks.state("cobblestone_wall"));
        ServerPlayer player = player(world);
        hold(player, ItemTypes.OAK_FENCE_GATE, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);

        WrappedBlockState gate = world.getBlockAt(0, 91, 0);
        assertTrue(Blocks.isNamed(gate, "oak_fence_gate"));
        assertFalse(gate.isOpen());
        assertTrue(gate.isInWall(), "a gate between two walls must be in_wall");

        BlockInteractionService.place(player, 0, 91, 0, 1);
        assertTrue(world.getBlockAt(0, 91, 0).isOpen());
    }

    @Test
    void wallsRetainConnectionState() {
        World world = world("walls");
        world.setBlockAt(-1, 91, 0, Blocks.state("cobblestone_wall"));
        ServerPlayer player = player(world);
        hold(player, ItemTypes.COBBLESTONE_WALL, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);

        WrappedBlockState wall = world.getBlockAt(0, 91, 0);
        assertTrue(Blocks.isNamed(wall, "cobblestone_wall"));
        assertNotEquals(West.NONE, wall.getWest(), "the neighbouring wall must produce a connection");
    }

    @Test
    void bucketsPlaceAndPickUpWaterSources() {
        World world = world("water");
        ServerPlayer player = player(world);
        hold(player, ItemTypes.WATER_BUCKET, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);

        assertTrue(Blocks.isNamed(world.getBlockAt(0, 91, 0), "water"));
        assertEquals(0, fluidLevelOf(world.getBlockAt(0, 91, 0)));
        assertEquals(ItemTypes.BUCKET, player.getInventory().getSlot(0).getType());

        BlockInteractionService.place(player, 0, 91, 0, 1);

        assertTrue(Blocks.inTag(world.getBlockAt(0, 91, 0), BlockTags.AIR));
        assertEquals(ItemTypes.WATER_BUCKET, player.getInventory().getSlot(0).getType());
    }

    @Test
    void ironDoorsAndTrapdoorsDoNotToggleByHand() {
        World world = world("iron-door-trapdoor");
        ServerPlayer player = player(world);
        player.setPosition(2.5, 90, 0.5);
        hold(player, ItemTypes.IRON_DOOR, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);

        WrappedBlockState lower = world.getBlockAt(0, 91, 0);
        WrappedBlockState upper = world.getBlockAt(0, 92, 0);
        assertTrue(Blocks.isNamed(lower, "iron_door"));
        assertTrue(Blocks.isNamed(upper, "iron_door"));
        assertFalse(lower.isOpen());
        assertFalse(upper.isOpen());

        player.getInventory().setSlot(0, ItemStack.EMPTY);
        BlockInteractionService.place(player, 0, 91, 0, 1);
        assertFalse(world.getBlockAt(0, 91, 0).isOpen(), "iron door must not open by hand");
        assertFalse(world.getBlockAt(0, 92, 0).isOpen(), "iron door upper half must stay closed");

        hold(player, ItemTypes.IRON_TRAPDOOR, 1);
        BlockInteractionService.place(player, 1, 90, 0, 1);
        WrappedBlockState trapdoor = world.getBlockAt(1, 91, 0);
        assertTrue(Blocks.isNamed(trapdoor, "iron_trapdoor"));
        assertFalse(trapdoor.isOpen());

        player.getInventory().setSlot(0, ItemStack.EMPTY);
        BlockInteractionService.place(player, 1, 91, 0, 1);
        assertFalse(world.getBlockAt(1, 91, 0).isOpen(), "iron trapdoor must not open by hand");
    }

    private static int fluidLevelOf(WrappedBlockState state) {
        return state != null && state.hasProperty(StateValue.LEVEL) ? state.getLevel() : 0;
    }

}
