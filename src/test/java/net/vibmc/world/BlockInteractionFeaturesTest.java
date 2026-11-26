package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.enums.Half;
import com.github.retrooper.packetevents.protocol.world.states.enums.West;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.ItemEntity;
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
        player.setPosition(20, 90, 20);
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
        assertTrue(Blocks.isType(lower, StateTypes.OAK_DOOR));
        assertTrue(Blocks.isType(upper, StateTypes.OAK_DOOR));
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

            assertTrue(Blocks.isAir(world.getBlockAt(0, 91, 0)));
            assertTrue(Blocks.isAir(world.getBlockAt(0, 92, 0)));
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
        world.setBlockAt(0, 90, 0, Blocks.TNT);
        ServerPlayer player = player(world);
        hold(player, ItemTypes.FLINT_AND_STEEL, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);

        assertTrue(Blocks.isPrimedTnt(world.getBlockAt(0, 90, 0)));
        assertTrue(Blocks.isAir(world.getBlockAt(0, 91, 0)),
                "lighting TNT must not also place a fire block above it");
    }

    @Test
    void primedTntExplodesAfterItsFuse() {
        World world = world("tnt-explode");
        world.setBlockAt(0, 90, 0, Blocks.TNT);
        world.setBlockAt(1, 90, 0, Blocks.STONE);
        ServerPlayer player = player(world);
        hold(player, ItemTypes.FLINT_AND_STEEL, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);
        for (int tick = 0; tick <= 40; tick++) world.tick(tick);
        assertTrue(Blocks.isPrimedTnt(world.getBlockAt(0, 90, 0)),
                "a freshly lit TNT block must keep burning for its full fuse");
        for (int tick = 41; tick <= 80; tick++) world.tick(tick);

        assertTrue(Blocks.isAir(world.getBlockAt(0, 90, 0)));
        assertTrue(Blocks.isAir(world.getBlockAt(1, 90, 0)));
    }

    @Test
    void explosionPrimesNearbyTntInsteadOfDroppingIt() {
        World world = world("tnt-chain");
        world.setBlockAt(0, 90, 0, Blocks.TNT);
        world.setBlockAt(2, 90, 0, Blocks.TNT);
        ServerPlayer player = player(world);
        hold(player, ItemTypes.FLINT_AND_STEEL, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);
        for (int tick = 0; tick <= 80; tick++) world.tick(tick);

        assertTrue(Blocks.isAir(world.getBlockAt(0, 90, 0)));
        assertTrue(Blocks.isPrimedTnt(world.getBlockAt(2, 90, 0)),
                "an explosion must prime nearby TNT, not knock it loose as an item");
        for (net.vibmc.entity.Entity entity : world.getEntities()) {
            if (entity instanceof ItemEntity) {
                assertNotEquals(ItemTypes.TNT, ((ItemEntity) entity).stack().getType());
            }
        }

        for (int tick = 81; tick <= 95; tick++) world.tick(tick);
        assertTrue(Blocks.isAir(world.getBlockAt(2, 90, 0)));
    }

    @Test
    void flintAndSteelLightsAnOrdinaryBlockFace() {
        World world = world("fire");
        world.setBlockAt(0, 90, 0, Blocks.STONE);
        ServerPlayer player = player(world);
        hold(player, ItemTypes.FLINT_AND_STEEL, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);

        assertTrue(Blocks.isFire(world.getBlockAt(0, 91, 0)),
                "flint and steel must create a fire block even without a portal frame");
        assertEquals(0, world.getBlockAt(0, 91, 0).getAge());
    }

    @Test
    void fenceGatesToggleAndKnowWhenTheyAreBetweenWalls() {
        World world = world("gates");
        world.setBlockAt(0, 91, -1, Blocks.COBBLESTONE_WALL);
        world.setBlockAt(0, 91, 1, Blocks.COBBLESTONE_WALL);
        ServerPlayer player = player(world);
        hold(player, ItemTypes.OAK_FENCE_GATE, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);

        WrappedBlockState gate = world.getBlockAt(0, 91, 0);
        assertTrue(Blocks.isType(gate, StateTypes.OAK_FENCE_GATE));
        assertFalse(gate.isOpen());
        assertTrue(gate.isInWall(), "a gate between two walls must be in_wall");

        BlockInteractionService.place(player, 0, 91, 0, 1);
        assertTrue(world.getBlockAt(0, 91, 0).isOpen());
    }

    @Test
    void wallsRetainConnectionState() {
        World world = world("walls");
        world.setBlockAt(-1, 91, 0, Blocks.COBBLESTONE_WALL);
        ServerPlayer player = player(world);
        hold(player, ItemTypes.COBBLESTONE_WALL, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);

        WrappedBlockState wall = world.getBlockAt(0, 91, 0);
        assertTrue(Blocks.isType(wall, StateTypes.COBBLESTONE_WALL));
        assertNotEquals(West.NONE, wall.getWest(), "the neighbouring wall must produce a connection");
    }

    @Test
    void bucketsPlaceAndPickUpWaterSources() {
        World world = world("water");
        ServerPlayer player = player(world);
        hold(player, ItemTypes.WATER_BUCKET, 1);

        BlockInteractionService.place(player, 0, 90, 0, 1);

        assertTrue(Blocks.isWater(world.getBlockAt(0, 91, 0)));
        assertEquals(0, Blocks.fluidLevel(world.getBlockAt(0, 91, 0)));
        assertEquals(ItemTypes.BUCKET, player.getInventory().getSlot(0).getType());

        BlockInteractionService.place(player, 0, 91, 0, 1);

        assertTrue(Blocks.isAir(world.getBlockAt(0, 91, 0)));
        assertEquals(ItemTypes.WATER_BUCKET, player.getInventory().getSlot(0).getType());
    }
}
