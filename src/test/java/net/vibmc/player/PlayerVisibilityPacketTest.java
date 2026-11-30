package net.vibmc.player;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityPositionSync;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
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

    @Test
    void playerTeleportsResetModernMoveBaselines() throws Exception {
        for (ClientVersion version : new ClientVersion[]{ClientVersion.V_1_12_2,
                ClientVersion.V_1_21_2, ClientVersion.V_26_3}) {
            EmbeddedChannel channel = new EmbeddedChannel();
            RecordingUser user = new RecordingUser(channel, version);
            ServerPlayer player = new ServerPlayer(new World(42L, "player-teleport-" + version.name()),
                    user, "Other", UUID.randomUUID());
            player.setPosition(8.5, 70, 8.5);

            Method method = PlayerManager.class.getDeclaredMethod("sendEntityTeleport",
                    User.class, ServerPlayer.class);
            method.setAccessible(true);
            method.invoke(new PlayerManager(playerData), user, player);

            double x, y, z;
            if (version.isNewerThanOrEquals(ClientVersion.V_1_21_2)) {
                WrapperPlayServerEntityPositionSync sync =
                        find(user.sent, WrapperPlayServerEntityPositionSync.class);
                assertEquals(player.getEntityId(), sync.getId());
                x = sync.getPosition().getEndPosition().getX();
                y = sync.getPosition().getEndPosition().getY();
                z = sync.getPosition().getEndPosition().getZ();
                assertTrue(!has(user.sent, WrapperPlayServerEntityTeleport.class),
                        version + " teleport leaves a stale move base");
            } else {
                WrapperPlayServerEntityTeleport teleport =
                        find(user.sent, WrapperPlayServerEntityTeleport.class);
                assertEquals(player.getEntityId(), teleport.getEntityId());
                x = teleport.getPosition().getX();
                y = teleport.getPosition().getY();
                z = teleport.getPosition().getZ();
            }
            assertEquals(player.getX(), x, 0.0001);
            assertEquals(player.getY(), y, 0.0001);
            assertEquals(player.getZ(), z, 0.0001);
            channel.finishAndReleaseAll();
        }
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
