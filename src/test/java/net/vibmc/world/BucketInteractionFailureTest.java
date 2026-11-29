package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.entity.Entity;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import org.junit.jupiter.api.Assertions;

class BucketInteractionFailureTest {
    @TempDir Path temporaryDirectory;

    private static final class RejectingWorld extends World {
        private final int rejectX;
        private final int rejectY;
        private final int rejectZ;

        private RejectingWorld(long seed, String name, WorldStorage storage, int rejectX, int rejectY, int rejectZ) {
            super(seed, name, storage, WorldEnvironment.OVERWORLD);
            this.rejectX = rejectX;
            this.rejectY = rejectY;
            this.rejectZ = rejectZ;
        }

        @Override
        public boolean setBlockAndUpdate(int x, int y, int z, WrappedBlockState block) {
            if (x == rejectX && y == rejectY && z == rejectZ) return false;
            return super.setBlockAndUpdate(x, y, z, block);
        }
    }

    private ServerPlayer player(World world) {
        ServerPlayer player = new ServerPlayer(world, null, "Builder", UUID.randomUUID());
        player.setPosition(2.5, 90, 0.5);
        return player;
    }

    @Test
    void failedBucketFillDoesNotGrantFilledBucket() {
        World world = new RejectingWorld(44L, "bucket-fill-fail",
                new WorldStorage(temporaryDirectory.resolve("bucket-fill-fail").toString()), 0, 91, 0);
        world.setBlockAt(0, 91, 0, Blocks.state("water"));
        ServerPlayer player = player(world);
        player.getInventory().setSlot(0, ItemStack.builder().type(ItemTypes.BUCKET).amount(1).build());

        BlockInteractionService.place(player, 0, 91, 0, 1);

        assertTrue(Blocks.isNamed(world.getBlockAt(0, 91, 0), "water"),
                "fluid source must remain when removal fails");
        assertEquals(ItemTypes.BUCKET, player.getInventory().getSlot(0).getType(),
                "empty bucket must remain when fluid removal fails");
        assertEquals(1, player.getInventory().getSlot(0).getAmount(),
                "bucket amount must remain unchanged when fluid removal fails");
    }

    @Test
    void failedBucketPlacementDoesNotConsumeBucket() {
        World world = new RejectingWorld(44L, "bucket-place-fail",
                new WorldStorage(temporaryDirectory.resolve("bucket-place-fail").toString()), 0, 91, 0);
        world.setBlockAt(0, 90, 0, Blocks.state("stone"));
        world.setBlockAt(0, 91, 0, Blocks.state("air"));
        ServerPlayer player = player(world);
        player.getInventory().setSlot(0, ItemStack.builder().type(ItemTypes.WATER_BUCKET).amount(1).build());

        BlockInteractionService.place(player, 0, 90, 0, 1);

        assertTrue(Blocks.inTag(world.getBlockAt(0, 91, 0), BlockTags.AIR),
                "target must remain unchanged when fluid placement fails");
        assertEquals(ItemTypes.WATER_BUCKET, player.getInventory().getSlot(0).getType(),
                "filled bucket must remain when fluid placement fails");
        assertEquals(1, player.getInventory().getSlot(0).getAmount(),
                "bucket amount must remain unchanged when fluid placement fails");
    }

    @Test
    void failedOffhandBucketFillDoesNotChangeMainHandOrOffhand() {
        World world = new RejectingWorld(44L, "offhand-fill-fail",
                new WorldStorage(temporaryDirectory.resolve("offhand-fill-fail").toString()), 0, 91, 0);
        world.setBlockAt(0, 91, 0, Blocks.state("water"));
        ServerPlayer player = player(world);
        player.getInventory().setSlot(0, ItemStack.builder().type(ItemTypes.DIAMOND_SWORD).amount(1).build());
        player.setOffhandItem(ItemStack.builder().type(ItemTypes.BUCKET).amount(1).build());

        BlockInteractionService.place(player, 0, 91, 0, 1, InteractionHand.OFF_HAND);

        assertTrue(Blocks.isNamed(world.getBlockAt(0, 91, 0), "water"),
                "fluid source must remain when offhand fill fails");
        assertEquals(ItemTypes.BUCKET, player.getOffhandItem().getType(),
                "offhand bucket must remain when fluid removal fails");
        assertEquals(ItemTypes.DIAMOND_SWORD, player.getInventory().getSlot(0).getType(),
                "main hand must remain unchanged when offhand fill fails");
    }

    @Test
    void stackedBucketFillWithFullInventoryDropsReplacement() {
        World world = world("bucket-fill-full-inventory");
        world.setBlockAt(0, 91, 0, Blocks.state("water"));
        ServerPlayer player = player(world);
        fillInventory(player, ItemTypes.STONE);
        player.getInventory().setSlot(0, ItemStack.builder().type(ItemTypes.BUCKET).amount(2).build());

        BlockInteractionService.place(player, 0, 91, 0, 1);

        assertTrue(Blocks.inTag(world.getBlockAt(0, 91, 0), BlockTags.AIR),
                "fluid source must be removed when bucket fill succeeds");
        assertEquals(ItemTypes.BUCKET, player.getInventory().getSlot(0).getType(),
                "used bucket stack should keep remaining empty bucket");
        assertEquals(1, player.getInventory().getSlot(0).getAmount(),
                "used bucket stack should decrement by one");

        List<ItemEntity> drops = drops(world);
        assertEquals(1, drops.size(), "full inventory should drop the replacement bucket");
        assertEquals(ItemTypes.WATER_BUCKET, drops.get(0).stack().getType());
        assertEquals(1, drops.get(0).stack().getAmount());
    }

    @Test
    void failedFlintAndSteelDoesNotConsumeDurabilityOrPlaceFire() {
        World world = new RejectingWorld(44L, "flint-fail",
                new WorldStorage(temporaryDirectory.resolve("flint-fail").toString()), 0, 91, 0);
        world.setBlockAt(0, 90, 0, Blocks.state("stone"));
        ServerPlayer player = player(world);
        player.getInventory().setSlot(0, ItemStack.builder().type(ItemTypes.FLINT_AND_STEEL).amount(1).build());

        BlockInteractionService.place(player, 0, 90, 0, 1);

        assertTrue(Blocks.inTag(world.getBlockAt(0, 91, 0), BlockTags.AIR),
                "fire must not be placed when setBlockAndUpdate fails");
        ItemStack held = player.getInventory().getSlot(0);
        assertEquals(ItemTypes.FLINT_AND_STEEL, held.getType(),
                "flint and steel must remain when fire placement fails");
        assertEquals(1, held.getAmount(),
                "flint and steel amount must remain unchanged when fire placement fails");
        assertEquals(0, held.getDamageValue(),
                "flint and steel durability must remain unchanged when fire placement fails");
    }

    @Test
    void stackedBucketPlaceWithFullInventoryDropsReplacement() {
        World world = world("bucket-place-full-inventory");
        world.setBlockAt(0, 90, 0, Blocks.state("stone"));
        ServerPlayer player = player(world);
        fillInventory(player, ItemTypes.STONE);
        player.getInventory().setSlot(0, ItemStack.builder().type(ItemTypes.WATER_BUCKET).amount(2).build());

        BlockInteractionService.place(player, 0, 90, 0, 1);

        assertTrue(Blocks.isNamed(world.getBlockAt(0, 91, 0), "water"),
                "water should be placed when bucket use succeeds");
        assertEquals(ItemTypes.WATER_BUCKET, player.getInventory().getSlot(0).getType(),
                "used bucket stack should keep remaining filled bucket");
        assertEquals(1, player.getInventory().getSlot(0).getAmount(),
                "used bucket stack should decrement by one");

        List<ItemEntity> drops = drops(world);
        assertEquals(1, drops.size(), "full inventory should drop the replacement bucket");
        assertEquals(ItemTypes.BUCKET, drops.get(0).stack().getType());
        assertEquals(1, drops.get(0).stack().getAmount());
    }

    private World world(String name) {
        return new World(44L, name, new WorldStorage(temporaryDirectory.resolve(name).toString()),
                WorldEnvironment.OVERWORLD);
    }

    private static void fillInventory(ServerPlayer player, ItemType filler) {
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            player.getInventory().setSlot(slot, ItemStack.builder().type(filler).amount(64).build());
        }
    }

    private static List<ItemEntity> drops(World world) {
        List<ItemEntity> drops = new ArrayList<>();
        for (Entity entity : world.getEntities()) {
            if (entity instanceof ItemEntity) drops.add((ItemEntity) entity);
        }
        return drops;
    }
}
