package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Assertions;

class BlockParityFixesTest {
    @TempDir Path temporaryDirectory;

    private World world(String name) {
        return new World(44L, name, new WorldStorage(temporaryDirectory.resolve(name).toString()),
                WorldEnvironment.OVERWORLD);
    }

    private ServerPlayer player(World world) {
        ServerPlayer player = new ServerPlayer(world, null, "Builder", UUID.randomUUID());
        player.setPosition(2.5, 90, 0.5);
        return player;
    }

    private static void settle(World world, int ticks) {
        for (int tick = 1; tick <= ticks; tick++) world.tick(tick);
    }

    @Test
    void trapdoorTogglesOnRightClick() {
        World world = world("trapdoor-toggle");
        world.setBlockAt(0, 90, 0, Blocks.state("stone"));
        ServerPlayer player = player(world);
        player.getInventory().setSlot(0, ItemStack.builder().type(ItemTypes.OAK_TRAPDOOR).amount(1).build());
        BlockInteractionService.place(player, 0, 90, 0, 1);
        WrappedBlockState placed = world.getBlockAt(0, 91, 0);
        assertTrue(Blocks.isNamed(placed, "oak_trapdoor"));
        assertFalse(placed.isOpen());

        player.getInventory().clear();
        BlockInteractionService.place(player, 0, 91, 0, 1);
        assertTrue(world.getBlockAt(0, 91, 0).isOpen(), "trapdoor should open on right click");

        BlockInteractionService.place(player, 0, 91, 0, 1);
        assertFalse(world.getBlockAt(0, 91, 0).isOpen(), "trapdoor should close on second right click");
    }

    @Test
    void doorBreaksWhenSupportBlockRemovedByUpdate() {
        World world = world("door-support");
        world.setBlockAt(0, 90, 0, Blocks.state("stone"));
        ServerPlayer player = player(world);
        player.getInventory().setSlot(0, ItemStack.builder().type(ItemTypes.OAK_DOOR).amount(1).build());
        BlockInteractionService.place(player, 0, 90, 0, 1);
        assertTrue(Blocks.isNamed(world.getBlockAt(0, 91, 0), "oak_door"));
        assertTrue(Blocks.isNamed(world.getBlockAt(0, 92, 0), "oak_door"));

        world.setBlockAndUpdate(0, 90, 0, Blocks.state("air"));
        settle(world, 20);

        assertTrue(Blocks.inTag(world.getBlockAt(0, 91, 0), BlockTags.AIR), "lower door should break without support");
        assertTrue(Blocks.inTag(world.getBlockAt(0, 92, 0), BlockTags.AIR), "upper door should break without support");
        long doorDrops = world.getEntities().stream()
                .filter(e -> e instanceof ItemEntity)
                .map(e -> ((ItemEntity) e).stack())
                .filter(s -> s.getType() == ItemTypes.OAK_DOOR)
                .mapToInt(ItemStack::getAmount)
                .sum();
        assertEquals(1, doorDrops, "door should drop once when broken by physics");
    }
}
