package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.entity.Entity;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.EnderPearlEntity;
import net.vibmc.player.GameMode;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Ender pearls must be server-authoritative projectiles, not client-only animations. */
class EnderPearlTest {
    @TempDir Path temporaryDirectory;

    @Test
    void thrownPearlTeleportsItsOwnerOnImpact() {
        World world = world("pearl-impact");
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_1_21_2);
        ServerPlayer owner = player(world, user);
        floor(world);
        world.addEntity(owner);
        hold(owner, ItemTypes.ENDER_PEARL, 2);

        BlockInteractionService.useItem(owner,
                com.github.retrooper.packetevents.protocol.player.InteractionHand.MAIN_HAND, 90.0f, 0.0f);

        List<EnderPearlEntity> pearls = pearls(world);
        assertEquals(1, pearls.size());
        assertEquals(1, owner.getInventory().getSlot(0).getAmount());
        WrapperPlayServerSpawnEntity spawn = find(user.sent, WrapperPlayServerSpawnEntity.class);
        assertEquals(EntityTypes.ENDER_PEARL, spawn.getEntityType());

        for (int tick = 0; tick < 100 && !pearls(world).isEmpty(); tick++) world.tick(tick);
        assertTrue(pearls(world).isEmpty(), "the pearl must disappear after landing");
        assertTrue(owner.getX() < 20.0, "the thrower must be teleported to the impact point");
        assertEquals(90.0, owner.getY(), 0.0001);
        assertEquals(15.0f, owner.getHealth(), 0.0001f, "ender pearl impact must deal 5 damage");
        channel.finishAndReleaseAll();
    }

    @Test
    void rightClickingABlockThrowsInsteadOfOpeningIt() {
        World world = world("pearl-place");
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_1_12_2);
        ServerPlayer owner = player(world, user);
        world.setBlockAt(0, 90, 0, Blocks.state("chest"));
        world.addEntity(owner);
        hold(owner, ItemTypes.ENDER_PEARL, 1);

        BlockInteractionService.place(owner, 0, 90, 0, 1);

        assertEquals(1, pearls(world).size());
        assertTrue(owner.getInventory().getSlot(0).isEmpty());
        assertTrue(Blocks.isNamed(world.getBlockAt(0, 90, 0), "chest"));
        channel.finishAndReleaseAll();
    }

    @Test
    void creativeThrowsWithoutConsumingTheStack() {
        World world = world("pearl-creative");
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_26_3);
        ServerPlayer owner = player(world, user);
        owner.setGameMode(GameMode.CREATIVE);
        world.addEntity(owner);
        hold(owner, ItemTypes.ENDER_PEARL, 4);

        BlockInteractionService.useItem(owner,
                com.github.retrooper.packetevents.protocol.player.InteractionHand.MAIN_HAND, 90.0f, 0.0f);

        assertEquals(1, pearls(world).size());
        assertEquals(4, owner.getInventory().getSlot(0).getAmount());
        channel.finishAndReleaseAll();
    }

    private World world(String name) {
        return new World(44L, name, new WorldStorage(temporaryDirectory.resolve(name).toString()),
                WorldEnvironment.OVERWORLD);
    }

    private ServerPlayer player(World world, User user) {
        ServerPlayer player = new ServerPlayer(world, user, "Thrower", UUID.randomUUID());
        player.setPosition(20.5, 90.0, 20.5);
        return player;
    }

    private void hold(ServerPlayer player, com.github.retrooper.packetevents.protocol.item.type.ItemType item,
                      int amount) {
        player.getInventory().setSlot(0, ItemStack.builder().type(item).amount(amount).build());
    }

    private void floor(World world) {
        for (int x = 0; x <= 24; x++) {
            for (int z = 19; z <= 21; z++) world.setBlockAt(x, 89, z, Blocks.state("stone"));
        }
    }

    private List<EnderPearlEntity> pearls(World world) {
        List<EnderPearlEntity> found = new ArrayList<>();
        for (Entity entity : world.getEntities()) {
            if (entity instanceof EnderPearlEntity) found.add((EnderPearlEntity) entity);
        }
        return found;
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
