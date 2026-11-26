package net.vibmc.entity;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.protocol.potion.PotionTypes;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerRemoveEntityEffect;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Pickaxes need a server-side speed boost because the client owns break animation. */
class MiningHasteTest {
    @Test
    void holdingAPickaxeAppliesHasteAndPuttingItAwayRemovesIt() {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_26_3);
        ServerPlayer player = new ServerPlayer(new World(42L, "mining-haste-test"), user,
                "Tester", UUID.randomUUID());
        ItemStack pickaxe = ItemStack.builder().type(ItemTypes.STONE_PICKAXE).amount(1)
                .version(ClientVersion.V_26_3).build();

        player.getInventory().setSlot(0, pickaxe);
        player.refreshMiningHaste();

        WrapperPlayServerEntityEffect effect = find(user.sent, WrapperPlayServerEntityEffect.class);
        assertEquals(PotionTypes.HASTE, effect.getPotionType());
        assertEquals(4, effect.getEffectAmplifier());
        assertEquals(-1, effect.getEffectDurationTicks());
        assertEquals(player.getEntityId(), effect.getEntityId());

        player.getInventory().setSlot(0, ItemStack.EMPTY);
        player.refreshMiningHaste();
        assertEquals(player.getEntityId(),
                find(user.sent, WrapperPlayServerRemoveEntityEffect.class).getEntityId());

        channel.finishAndReleaseAll();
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
