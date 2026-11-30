package net.vibmc.entity.mob;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Dropped loot should be a visible world item, not a silent inventory insertion. */
class ItemEntityTest {
    @Test
    void itemDropsSpawnWithTheirStackOnLegacyAndModernClients() {
        for (ClientVersion version : new ClientVersion[]{ClientVersion.V_1_12_2, ClientVersion.V_26_3}) {
            EmbeddedChannel channel = new EmbeddedChannel();
            RecordingUser user = new RecordingUser(channel, version);
            World world = new World(42L, "item-spawn-test");
            ServerPlayer player = new ServerPlayer(world, user, "Tester", UUID.randomUUID());
            player.setPosition(8.5, 70, 8.5);
            world.addEntity(player);
            ItemEntity item = new ItemEntity(world,
                    ItemStack.builder().type(ItemTypes.BONE).amount(2).build(), 8.5, 70.5, 9.5, null);
            world.addEntity(item);

            ItemEntity.spawnToViewers(item);

            WrapperPlayServerSpawnEntity spawn = find(user.sent, WrapperPlayServerSpawnEntity.class);
            assertEquals(EntityTypes.ITEM, spawn.getEntityType());
            WrapperPlayServerEntityMetadata metadata = find(user.sent, WrapperPlayServerEntityMetadata.class);
            EntityData<?> stackData = metadata.getEntityMetadata().get(0);
            assertEquals(ItemEntity.itemStackIndex(version), stackData.getIndex());
            assertEquals(ItemTypes.BONE, ((ItemStack) stackData.getValue()).getType());
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void itemsAppearWhenAPlayerWalksIntoRange() {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_26_3);
        World world = new World(42L, "item-visibility-test");
        ServerPlayer player = new ServerPlayer(world, user, "Tester", UUID.randomUUID());
        player.setPosition(100.5, 70, 100.5);
        world.addEntity(player);
        ItemEntity item = new ItemEntity(world,
                ItemStack.builder().type(ItemTypes.BONE).amount(1).build(), 0.5, 70.5, 0.5, null);
        world.addEntity(item);
        user.sent.clear();

        item.tick();
        assertFalse(has(user.sent, WrapperPlayServerSpawnEntity.class),
                "distant player received an item spawn");

        player.setPosition(1.5, 70, 0.5);
        item.tick();
        assertTrue(has(user.sent, WrapperPlayServerSpawnEntity.class),
                "nearby player did not receive the item spawn");
        channel.finishAndReleaseAll();
    }

    @Test
    void itemStackMetadataIndexFollowsTheBaseEntityLayout() {
        assertEquals(6, ItemEntity.itemStackIndex(ClientVersion.V_1_13_2));
        assertEquals(7, ItemEntity.itemStackIndex(ClientVersion.V_1_16_4));
        assertEquals(8, ItemEntity.itemStackIndex(ClientVersion.V_26_3));
    }

    @Test
    void playersPickUpDropsByWalkingOverThem() {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_26_3);
        World world = new World(42L, "item-pickup-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        ServerPlayer player = new ServerPlayer(world, user, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 70, 8.5);
        world.addEntity(player);
        ItemEntity item = new ItemEntity(world,
                ItemStack.builder().type(ItemTypes.BONE).amount(3).build(), 8.5, 70.5, 8.5, null);
        world.addEntity(item);

        for (int tick = 0; tick < 20; tick++) item.tick();

        assertFalse(world.getEntities().contains(item), "picked-up item stayed in the world");
        assertTrue(player.getInventory().hasItem(ItemTypes.BONE, 3), "item was not added to inventory");
        channel.finishAndReleaseAll();
    }

    @Test
    void firstViewerAfterUntrackedMovementGetsFreshBaseline() {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_26_3);
        World world = new World(42L, "item-baseline-test");
        for (int x = -2; x <= 30; x++) {
            for (int z = -2; z <= 2; z++) {
                world.setBlockAt(x, 69, z, Blocks.state("stone"));
            }
        }
        ServerPlayer player = new ServerPlayer(world, user, "Tester", UUID.randomUUID());
        player.setPosition(100.5, 70, 100.5);
        world.addEntity(player);
        ItemEntity item = new ItemEntity(world,
                ItemStack.builder().type(ItemTypes.BONE).amount(1).build(), 0.5, 70.5, 0.5, null);
        item.setOnGround(true);
        item.setVelocity(0, 0, 0);
        world.addEntity(item);

        item.tick();
        user.sent.clear();

        item.setPosition(20.5, 70.5, 0.5);
        item.tick();
        assertFalse(has(user.sent, WrapperPlayServerSpawnEntity.class),
                "distant movement should not spawn the item");

        player.setPosition(20.5, 70, 0.5);
        user.sent.clear();
        item.tick();
        assertTrue(has(user.sent, WrapperPlayServerSpawnEntity.class),
                "entering view should spawn the item");

        user.sent.clear();
        item.setPosition(20.6, 70.5, 0.5);
        item.tick();
        com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMove move =
                find(user.sent, com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMove.class);
        assertTrue(Math.abs(move.getDeltaX()) < 1.0, "stale X delta sent to new viewer: " + move.getDeltaX());
        assertTrue(Math.abs(move.getDeltaY()) < 1.0, "stale Y delta sent to new viewer: " + move.getDeltaY());
        assertTrue(Math.abs(move.getDeltaZ()) < 1.0, "stale Z delta sent to new viewer: " + move.getDeltaZ());
        channel.finishAndReleaseAll();
    }

    private static boolean has(List<PacketWrapper<?>> packets, Class<?> type) {
        for (PacketWrapper<?> packet : packets) if (type.isInstance(packet)) return true;
        return false;
    }

    private static <T extends PacketWrapper<?>> T find(List<PacketWrapper<?>> packets, Class<T> type) {
        for (PacketWrapper<?> packet : packets) {
            if (type.isInstance(packet)) return type.cast(packet);
        }
        throw new AssertionError("no " + type.getSimpleName() + " was sent");
    }

    private static final class RecordingUser extends User {
        private final List<PacketWrapper<?>> sent = new ArrayList<>();

        private RecordingUser(Object channel, ClientVersion version) {
            super(channel, ConnectionState.PLAY, version, new UserProfile(UUID.randomUUID(), "Tester"));
        }

        @Override
        public void sendPacket(PacketWrapper<?> wrapper) {
            sent.add(wrapper);
        }
    }
}
