package net.vibmc.entity;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.Combat;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCombatEvent;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDeathCombatEvent;
import io.netty.channel.embedded.EmbeddedChannel;
import net.kyori.adventure.text.Component;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The death screen needs a combat event, not just a chat message. */
class DeathReasonPacketTest {
    @Test
    void legacyClientsGetTheReasonInTheCombatEvent() {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_1_12_2);
        ServerPlayer player = player(user);

        player.kill();

        WrapperPlayServerCombatEvent event = find(user.sent, WrapperPlayServerCombatEvent.class);
        assertEquals(Combat.ENTITY_DEAD, event.getCombat());
        assertEquals(Component.text("Tester died"), event.getDeathMessage().orElse(null));
        channel.finishAndReleaseAll();
    }

    @Test
    void modernClientsGetTheDedicatedDeathCombatEvent() {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_26_3);
        ServerPlayer player = player(user);

        player.hurt(100.0f, DamageSource.LAVA);

        WrapperPlayServerDeathCombatEvent event = find(user.sent, WrapperPlayServerDeathCombatEvent.class);
        assertEquals(Component.text("Tester tried to swim in lava"), event.getDeathMessage());
        channel.finishAndReleaseAll();
    }

    private static ServerPlayer player(User user) {
        ServerPlayer player = new ServerPlayer(new World(42L, "death-reason-test"), user,
                "Tester", UUID.randomUUID());
        return player;
    }

    private static <T extends PacketWrapper<?>> T find(List<PacketWrapper<?>> packets, Class<T> type) {
        for (PacketWrapper<?> packet : packets) {
            if (type.isInstance(packet)) return type.cast(packet);
        }
        assertTrue(false, "no " + type.getSimpleName() + " was sent");
        return null;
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
