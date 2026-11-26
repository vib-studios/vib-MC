package net.vibmc.entity.mob;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.entity.type.EntityType;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.Equipment;
import com.github.retrooper.packetevents.protocol.player.EquipmentSlot;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.protocol.sound.SoundCategory;
import com.github.retrooper.packetevents.protocol.sound.Sounds;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityPositionSync;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSoundEffect;
import io.netty.buffer.ByteBuf;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards the packet layout that actually makes mobs appear to real clients. */
class MobPacketCompatibilityTest {
    @Test
    void mobsSpawnWithDecodablePacketsOnLegacyAndModernClients() throws Exception {
        assertSpawnPackets(ClientVersion.V_1_12_2, 3, 2);
        assertSpawnPackets(ClientVersion.V_26_3, 1, 3);
    }

    private void assertSpawnPackets(ClientVersion version, int expectedSpawnId,
                                    int expectedPacketCount) throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel();
        User user = new User(channel, ConnectionState.PLAY, version,
                new UserProfile(UUID.randomUUID(), "Tester"));
        PacketEvents.getAPI().getProtocolManager().setUser(channel, user);
        try {
            World world = new World(1L, "mob-packet-test");
            ServerPlayer player = new ServerPlayer(world, user, "Tester", UUID.randomUUID());
            Mob mob = new Mob(world, MobType.BLAZE, 0, 70, 3);

            Method spawnTo = Mob.class.getDeclaredMethod("spawnTo", ServerPlayer.class);
            spawnTo.setAccessible(true);
            spawnTo.invoke(mob, player);

            List<Integer> packetIds = new ArrayList<>();
            int firstEntityId = -1;
            ByteBuf buffer;
            boolean first = true;
            while ((buffer = (ByteBuf) channel.readOutbound()) != null) {
                try {
                    int packetId = readVarInt(buffer);
                    packetIds.add(packetId);
                    if (first) {
                        firstEntityId = readVarInt(buffer);
                        first = false;
                    }
                } finally {
                    buffer.release();
                }
            }

            assertFalse(packetIds.isEmpty(), "no packets were written for " + version);
            assertEquals(expectedPacketCount, packetIds.size(), "packet count for " + version);
            assertEquals(expectedSpawnId, packetIds.get(0).intValue(), "spawn packet id for " + version);
            assertEquals(mob.getEntityId(), firstEntityId, "spawned entity id for " + version);
            for (int packetId : packetIds) {
                assertTrue(packetId >= 0, version + " received an undecodable packet id " + packetId);
            }
        } finally {
            PacketEvents.getAPI().getProtocolManager().removeUser(channel);
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void modernMobMetadataIncludesAnUprightPose() throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_26_3);
        World world = new World(1L, "mob-pose-test");
        ServerPlayer player = new ServerPlayer(world, user, "Tester", UUID.randomUUID());
        Mob mob = new Mob(world, MobType.ZOMBIE, 0, 70, 4);

        Method spawnTo = Mob.class.getDeclaredMethod("spawnTo", ServerPlayer.class);
        spawnTo.setAccessible(true);
        spawnTo.invoke(mob, player);

        boolean found = user.sent.stream()
                .filter(packet -> packet instanceof WrapperPlayServerEntityMetadata)
                .flatMap(packet -> ((WrapperPlayServerEntityMetadata) packet).getEntityMetadata().stream())
                .anyMatch(data -> data.getIndex() == 6
                        && data.getValue() instanceof com.github.retrooper.packetevents.protocol.entity.pose.EntityPose);
        assertTrue(found, "mob did not send an upright pose on 26.3");
        channel.finishAndReleaseAll();
    }

    @Test
    @SuppressWarnings("unchecked")
    void livingEntityMetadataUsesTheHealthAndPoseIndexesForItsEra() throws Exception {
        assertLegacyHealthIndex(ClientVersion.V_1_13_2, 7, false);
        assertLegacyHealthIndex(ClientVersion.V_1_16_4, 8, true);
    }

    private void assertLegacyHealthIndex(ClientVersion version, int expectedHealthIndex,
                                         boolean expectPose) throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, version);
        World world = new World(1L, "mob-metadata-index-test");
        ServerPlayer player = new ServerPlayer(world, user, "Tester", UUID.randomUUID());
        Mob mob = new Mob(world, MobType.ZOMBIE, 0, 70, 4);

        Method spawnTo = Mob.class.getDeclaredMethod("spawnTo", ServerPlayer.class);
        spawnTo.setAccessible(true);
        spawnTo.invoke(mob, player);

        com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnLivingEntity spawn =
                find(user.sent, com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnLivingEntity.class);
        List<com.github.retrooper.packetevents.protocol.entity.data.EntityData<?>> metadata =
                spawn.getEntityMetadata();
        assertTrue(metadata.stream().anyMatch(data -> data.getIndex() == expectedHealthIndex
                        && data.getValue() instanceof Float),
                "wrong health index for " + version);
        assertEquals(expectPose, metadata.stream().anyMatch(data -> data.getIndex() == 6
                && data.getValue() instanceof com.github.retrooper.packetevents.protocol.entity.pose.EntityPose),
                "wrong pose presence for " + version);
        channel.finishAndReleaseAll();
    }

    @Test
    void skeletonsSpawnWithABowInTheirMainHand() throws Exception {
        for (ClientVersion version : new ClientVersion[]{ClientVersion.V_1_12_2, ClientVersion.V_26_3}) {
            EmbeddedChannel channel = new EmbeddedChannel();
            RecordingUser user = new RecordingUser(channel, version);
            World world = new World(1L, "skeleton-equipment-test");
            ServerPlayer player = new ServerPlayer(world, user, "Tester", UUID.randomUUID());
            Mob skeleton = new Mob(world, MobType.SKELETON, 0, 70, 3);

            Method spawnTo = Mob.class.getDeclaredMethod("spawnTo", ServerPlayer.class);
            spawnTo.setAccessible(true);
            spawnTo.invoke(skeleton, player);

            boolean found = false;
            for (PacketWrapper<?> wrapper : user.sent) {
                if (!(wrapper instanceof WrapperPlayServerEntityEquipment)) continue;
                WrapperPlayServerEntityEquipment equipment = (WrapperPlayServerEntityEquipment) wrapper;
                for (Equipment slot : equipment.getEquipment()) {
                    if (slot.getSlot() == EquipmentSlot.MAIN_HAND
                            && slot.getItem().getType() == ItemTypes.BOW) {
                        found = true;
                    }
                }
            }
            assertTrue(found, "skeleton did not send a held bow to " + version);
            channel.finishAndReleaseAll();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void lookingAroundSendsAHeadRotationPacket() throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_26_3);
        World world = new World(1L, "head-look-test");
        ServerPlayer player = new ServerPlayer(world, user, "Tester", UUID.randomUUID());
        player.setPosition(0, 70, 0);
        world.addEntity(player);
        Mob mob = new Mob(world, MobType.SHEEP, 0, 70, 4);
        Method spawnTo = Mob.class.getDeclaredMethod("spawnTo", ServerPlayer.class);
        spawnTo.setAccessible(true);
        spawnTo.invoke(mob, player);
        Field viewers = Mob.class.getDeclaredField("viewers");
        viewers.setAccessible(true);
        ((java.util.Set<UUID>) viewers.get(mob)).add(player.getUuid());
        user.sent.clear();

        Field idleLookTimer = Mob.class.getDeclaredField("idleLookTimer");
        idleLookTimer.setAccessible(true);
        idleLookTimer.setInt(mob, 0);
        Method updateIdleLook = Mob.class.getDeclaredMethod("updateIdleLook");
        updateIdleLook.setAccessible(true);
        updateIdleLook.invoke(mob);

        assertTrue(user.sent.stream().anyMatch(packet ->
                        packet instanceof com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityHeadLook),
                "idle head movement was not broadcast");
        channel.finishAndReleaseAll();
    }

    @Test
    @SuppressWarnings("unchecked")
    void creeperFuseMetadataSwellsTheClientModel() throws Exception {
        Method metadata = Mob.class.getDeclaredMethod("metadata", ClientVersion.class);
        metadata.setAccessible(true);
        Field fuse = Mob.class.getDeclaredField("explodeFuse");
        fuse.setAccessible(true);

        assertCreeperState(metadata, fuse, ClientVersion.V_1_12_2, 12, -1, 1);
        assertCreeperState(metadata, fuse, ClientVersion.V_26_3, 16, -1, 1);
    }

    @SuppressWarnings("unchecked")
    private void assertCreeperState(Method metadata, Field fuse, ClientVersion version,
                                    int index, int idle, int lit) throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, version);
        World world = new World(1L, "creeper-swell-test");
        Mob creeper = new Mob(world, MobType.CREEPER, 0, 70, 3);

        assertEquals(idle, creeperState((List<com.github.retrooper.packetevents.protocol.entity.data.EntityData<?>>)
                metadata.invoke(creeper, version), index));
        fuse.setInt(creeper, 10);
        assertEquals(lit, creeperState((List<com.github.retrooper.packetevents.protocol.entity.data.EntityData<?>>)
                metadata.invoke(creeper, version), index));
        channel.finishAndReleaseAll();
    }

    private static int creeperState(
            List<com.github.retrooper.packetevents.protocol.entity.data.EntityData<?>> metadata, int index) {
        for (com.github.retrooper.packetevents.protocol.entity.data.EntityData<?> data : metadata) {
            if (data.getIndex() != index) continue;
            Object value = data.getValue();
            if (value instanceof Number) return ((Number) value).intValue();
        }
        throw new AssertionError("creeper state metadata was not sent at index " + index);
    }

    @Test
    @SuppressWarnings("unchecked")
    void primedCreepersHissRepeatedlyForViewers() throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_26_3);
        World world = new World(1L, "creeper-hiss-test");
        ServerPlayer viewer = new ServerPlayer(world, user, "Tester", UUID.randomUUID());
        viewer.setPosition(0, 70, 4);
        world.addEntity(viewer);
        Mob creeper = new Mob(world, MobType.CREEPER, 0, 70, 0);
        Field viewers = Mob.class.getDeclaredField("viewers");
        viewers.setAccessible(true);
        ((java.util.Set<UUID>) viewers.get(creeper)).add(viewer.getUuid());
        Field fuse = Mob.class.getDeclaredField("explodeFuse");
        fuse.setAccessible(true);
        fuse.setInt(creeper, 20);
        Method tickExplosion = Mob.class.getDeclaredMethod("tickExplosion");
        tickExplosion.setAccessible(true);

        for (int tick = 0; tick < 8; tick++) tickExplosion.invoke(creeper);

        long hisses = user.sent.stream()
                .filter(packet -> packet instanceof WrapperPlayServerSoundEffect)
                .map(packet -> (WrapperPlayServerSoundEffect) packet)
                .filter(packet -> packet.getSound() == Sounds.ENTITY_CREEPER_PRIMED)
                .count();
        assertTrue(hisses >= 2, "a lit creeper only hissed " + hisses + " times in 8 ticks");
        channel.finishAndReleaseAll();
    }

    @Test
    void idleCreepersDoNotHissBeforePriming() throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordingUser user = new RecordingUser(channel, ClientVersion.V_26_3);
        World world = new World(1L, "creeper-ambient-test");
        ServerPlayer viewer = new ServerPlayer(world, user, "Tester", UUID.randomUUID());
        viewer.setPosition(0, 70, 8);
        world.addEntity(viewer);
        Mob creeper = new Mob(world, MobType.CREEPER, 0, 70, 0);
        Field ambient = Mob.class.getDeclaredField("ambientTimer");
        ambient.setAccessible(true);
        ambient.setInt(creeper, 0);

        for (int tick = 0; tick < 5; tick++) creeper.tick();

        assertFalse(user.sent.stream()
                .anyMatch(packet -> packet instanceof WrapperPlayServerSoundEffect
                        && ((WrapperPlayServerSoundEffect) packet).getSound() == Sounds.ENTITY_CREEPER_PRIMED),
                "idle creepers must reserve the hiss for their explosion fuse");
        channel.finishAndReleaseAll();
    }

    @Test
    @SuppressWarnings("unchecked")
    void endermanTeleportResetsTheClientMoveBaseline() throws Exception {
        for (ClientVersion version : new ClientVersion[]{ClientVersion.V_1_12_2,
                ClientVersion.V_1_21_2, ClientVersion.V_26_3}) {
            EmbeddedChannel channel = new EmbeddedChannel();
            RecordingUser user = new RecordingUser(channel, version);
            World world = new World(1L, "enderman-teleport-" + version.name());
            ServerPlayer viewer = new ServerPlayer(world, user, "Tester", UUID.randomUUID());
            viewer.setPosition(0, 70, 0);
            world.addEntity(viewer);
            Mob enderman = new Mob(world, MobType.ENDERMAN, 0, 70, 2);
            Field viewers = Mob.class.getDeclaredField("viewers");
            viewers.setAccessible(true);
            ((java.util.Set<UUID>) viewers.get(enderman)).add(viewer.getUuid());
            user.sent.clear();

            Method teleport = Mob.class.getDeclaredMethod("teleportAwayFrom", ServerPlayer.class);
            teleport.setAccessible(true);
            teleport.invoke(enderman, viewer);

            double px, py, pz;
            if (version.isNewerThanOrEquals(ClientVersion.V_1_21_2)) {
                WrapperPlayServerEntityPositionSync packet =
                        find(user.sent, WrapperPlayServerEntityPositionSync.class);
                assertEquals(enderman.getEntityId(), packet.getId());
                px = packet.getPosition().getEndPosition().getX();
                py = packet.getPosition().getEndPosition().getY();
                pz = packet.getPosition().getEndPosition().getZ();
                assertFalse(user.sent.stream().anyMatch(p ->
                                p instanceof WrapperPlayServerEntityTeleport),
                        version + " cannot use the legacy teleport packet: it leaves a stale move base");
            } else {
                WrapperPlayServerEntityTeleport packet =
                        find(user.sent, WrapperPlayServerEntityTeleport.class);
                assertEquals(enderman.getEntityId(), packet.getEntityId());
                px = packet.getPosition().getX();
                py = packet.getPosition().getY();
                pz = packet.getPosition().getZ();
            }
            assertEquals(enderman.getX(), px, 0.0001, version + " kept the wrong x");
            assertEquals(enderman.getY(), py, 0.0001, version + " kept the wrong y");
            assertEquals(enderman.getZ(), pz, 0.0001, version + " kept the wrong z");
            assertTrue(user.sent.stream().noneMatch(p ->
                            p instanceof WrapperPlayServerEntityRelativeMove),
                    "a relative move after the teleport would leave a ghost at the old spot");
            assertFalse(user.sent.stream().anyMatch(p ->
                            p instanceof WrapperPlayServerDestroyEntities),
                    "a nearby viewer should keep seeing the teleported enderman");
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void projectileEntityTypesAreDecodableOnLegacyAndModernClients() {
        for (ClientVersion version : new ClientVersion[]{ClientVersion.V_1_12_2, ClientVersion.V_26_3}) {
            for (EntityType type : new EntityType[]{
                    EntityTypes.ARROW, EntityTypes.SMALL_FIREBALL,
                    EntityTypes.FIREBALL, EntityTypes.DRAGON_FIREBALL}) {
                assertTrue(type.getId(version) >= 0,
                        type.getName() + " has no id for " + version);
            }
        }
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

    private static int readVarInt(ByteBuf buffer) {
        int value = 0;
        int length = 0;
        byte current;
        do {
            current = buffer.readByte();
            value |= (current & 0x7F) << (length++ * 7);
        } while ((current & 0x80) == 0x80 && length < 5);
        return value;
    }
}
