package net.vibmc.entity.mob;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ItemEntityPartialPickupParityTest {
    @Test
    void partialPickupReducesStackWithoutDuplication() {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_26_3);
        World world = new World(42L, "partial-pickup");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        ServerPlayer player = new ServerPlayer(world, user, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 70, 8.5);
        world.addEntity(player);
        // Fill inventory leaving room for 2
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            player.getInventory().setSlot(slot,
                    ItemStack.builder().type(ItemTypes.DIRT).amount(64).build());
        }
        player.getInventory().setSlot(0, ItemStack.builder().type(ItemTypes.BONE).amount(62).build());

        ItemEntity item = new ItemEntity(world,
                ItemStack.builder().type(ItemTypes.BONE).amount(5).build(), 8.5, 70.5, 8.5, null);
        world.addEntity(item);

        for (int tick = 0; tick < 20; tick++) item.tick();

        assertTrue(world.getEntities().contains(item), "item with leftover should remain");
        assertEquals(3, item.stack().getAmount(), "remaining stack should be reduced");
        assertEquals(64, player.getInventory().getSlot(0).getAmount(), "player should receive only fitting amount");
        channel.finishAndReleaseAll();
    }

    private static final class RecordingUser extends User {
        private final List<PacketWrapper<?>> sent = new ArrayList<>();
        private RecordingUser(Object channel, ClientVersion version) {
            super(channel, ConnectionState.PLAY, version, new UserProfile(UUID.randomUUID(), "Tester"));
        }
        @Override public void sendPacket(PacketWrapper<?> wrapper) { sent.add(wrapper); }
    }
}
