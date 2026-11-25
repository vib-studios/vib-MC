package net.vibmc.player;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnPlayer;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Players must still get a valid entity spawn after Spawn Player was removed. */
class PlayerVisibilityPacketTest {
    @TempDir
    Path playerData;

    @Test
    void modernClientsSeePlayersThroughSpawnEntity() throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_26_3);
        ServerPlayer player = new ServerPlayer(new World(42L, "player-visibility-test"), user,
                "Other", UUID.randomUUID());
        player.setPosition(8.5, 70, 8.5);

        assertTrue(EntityTypes.PLAYER.getId(ClientVersion.V_26_3) >= 0,
                "PLAYER entity has no id on 26.3");
        sendSpawn(playerData, user, player);

        WrapperPlayServerSpawnEntity spawn = find(user.sent, WrapperPlayServerSpawnEntity.class);
        assertEquals(player.getEntityId(), spawn.getEntityId());
        assertEquals(EntityTypes.PLAYER, spawn.getEntityType());
        assertTrue(has(user.sent, WrapperPlayServerEntityMetadata.class), "metadata was not sent");
        assertTrue(has(user.sent, WrapperPlayServerEntityEquipment.class), "equipment was not sent");
        channel.finishAndReleaseAll();
    }

    @Test
    void legacyClientsStillUseSpawnPlayer() throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_1_12_2);
        ServerPlayer player = new ServerPlayer(new World(42L, "player-visibility-legacy-test"), user,
                "Other", UUID.randomUUID());

        sendSpawn(playerData, user, player);

        assertEquals(player.getEntityId(),
                find(user.sent, WrapperPlayServerSpawnPlayer.class).getEntityId());
        channel.finishAndReleaseAll();
    }

    private static void sendSpawn(Path directory, User viewer, ServerPlayer player) throws Exception {
        Method method = PlayerManager.class.getDeclaredMethod("sendSpawnPlayer",
                User.class, ServerPlayer.class);
        method.setAccessible(true);
        method.invoke(new PlayerManager(directory), viewer, player);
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
