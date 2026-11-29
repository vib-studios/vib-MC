package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BlockPlacementReplaceableParityTest {
    @TempDir Path temporaryDirectory;

    private World world(String name) {
        return new World(55L, name, new WorldStorage(temporaryDirectory.resolve(name).toString()),
                WorldEnvironment.OVERWORLD);
    }

    private ServerPlayer player(World world) {
        ServerPlayer player = new ServerPlayer(world, null, "Builder", UUID.randomUUID());
        player.setPosition(0.5, 90, 2.5);
        player.getInventory().setSlot(0, ItemStack.builder().type(ItemTypes.STONE).amount(4).build());
        return player;
    }

    @Test
    void placingOnReplaceableSnowReplacesSnowInsteadOfStackingAbove() {
        World world = world("replace-snow");
        world.setBlockAt(0, 90, 0, Blocks.state("dirt"));
        world.setBlockAt(0, 91, 0, Blocks.state("snow"));
        ServerPlayer player = player(world);

        BlockInteractionService.place(player, 0, 91, 0, 1);

        assertTrue(Blocks.isNamed(world.getBlockAt(0, 91, 0), "stone"),
                "placing into replaceable snow should replace the snow layer");
        assertTrue(Blocks.inTag(world.getBlockAt(0, 92, 0), BlockTags.AIR),
                "replacing snow must not place a block above it");
        ItemStack expected = BlockDrops.destroyDrop(Blocks.state("snow"), new java.util.Random(1));
        assertFalse(expected.isEmpty(), "snow should have a destroy drop in this codebase");
        assertTrue(world.getEntities().stream().anyMatch(entity -> entity instanceof ItemEntity
                        && ((ItemEntity) entity).stack().getType() == expected.getType()),
                "replacing snow should drop the snow layer as an item entity");
    }

    @Test
    void placingOnReplaceableShortGrassReplacesGrass() {
        World world = world("replace-grass");
        world.setBlockAt(0, 90, 0, Blocks.state("dirt"));
        world.setBlockAt(0, 91, 0, Blocks.state("short_grass"));
        ServerPlayer player = player(world);

        BlockInteractionService.place(player, 0, 91, 0, 1);

        assertTrue(Blocks.isNamed(world.getBlockAt(0, 91, 0), "stone"));
        assertTrue(Blocks.inTag(world.getBlockAt(0, 92, 0), BlockTags.AIR));
        assertTrue(world.getEntities().stream().anyMatch(entity -> entity instanceof ItemEntity
                        && ((ItemEntity) entity).stack().getType() == ItemTypes.SHORT_GRASS),
                "replacing short grass should drop the grass item");
    }

    @Test
    void placingOnTopFaceOfSolidBlockUnderReplaceableStillReplacesIt() {
        World world = world("replace-through-support");
        world.setBlockAt(0, 90, 0, Blocks.state("dirt"));
        world.setBlockAt(0, 91, 0, Blocks.state("snow"));
        ServerPlayer player = player(world);

        BlockInteractionService.place(player, 0, 90, 0, 1);

        assertTrue(Blocks.isNamed(world.getBlockAt(0, 91, 0), "stone"),
                "clicking the supporting block should still replace replaceable snow in target position");
    }
}
