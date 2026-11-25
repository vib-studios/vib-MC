package net.vibmc.network.packetevents;

import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Guards the two client attack layouts so both old and 26.3+ clients can damage mobs. */
class AttackPacketTest {
    @Test
    void modernAttackPacketCarriesTheTargetEntityId() throws Exception {
        PacketReceiveEvent event = event(ClientVersion.V_26_3, PacketType.Play.Client.ATTACK, 1234);
        assertEquals(1234, VibGameplayPacketListener.attackEntityId(event));
    }

    @Test
    void legacyInteractEntityAttackCarriesTheTargetEntityId() throws Exception {
        // InteractAction.ATTACK is ordinal 1 in the 1.8-1.21.11 layout.
        PacketReceiveEvent event = event(ClientVersion.V_1_12_2, PacketType.Play.Client.INTERACT_ENTITY, 1234, 1);
        assertEquals(1234, VibGameplayPacketListener.attackEntityId(event));
    }

    @Test
    void rightClickInteractionIsNotTreatedAsAnAttack() throws Exception {
        // 1.9+ right-click interactions also carry the interaction hand after the action.
        PacketReceiveEvent event = event(ClientVersion.V_1_12_2, PacketType.Play.Client.INTERACT_ENTITY, 1234, 0, 0);
        assertEquals(-1, VibGameplayPacketListener.attackEntityId(event));
    }

    @SuppressWarnings("deprecation")
    private static PacketReceiveEvent event(ClientVersion version, PacketTypeCommon type, int... body)
            throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel();
        User user = new User(channel, ConnectionState.PLAY, version,
                new UserProfile(UUID.randomUUID(), "Tester"));
        ByteBuf buffer = Unpooled.buffer();
        // The explicit-packet-type constructor receives the body only; it does not consume
        // the packet id from the buffer.
        for (int value : body) {
            writeVarInt(buffer, value);
        }
        Constructor<PacketReceiveEvent> constructor = PacketReceiveEvent.class.getDeclaredConstructor(
                int.class, PacketTypeCommon.class, ServerVersion.class, Object.class,
                User.class, Object.class, Object.class);
        constructor.setAccessible(true);
        return constructor.newInstance(type.getId(version), type, version.toServerVersion(),
                channel, user, null, buffer);
    }

    private static void writeVarInt(ByteBuf buffer, int value) {
        while ((value & ~0x7F) != 0) {
            buffer.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        buffer.writeByte(value);
    }
}
