package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.protocol.sound.Sound;
import com.github.retrooper.packetevents.protocol.sound.Sounds;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityAnimation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityStatus;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerHurtAnimation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSwingAnimation;
import net.vibmc.entity.DamageSource;
import net.vibmc.entity.mob.MobType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards against sending aliases that PacketEvents cannot map to a client sound id. */
class SoundCompatibilityTest {
    private static final ClientVersion[] VERSIONS = {ClientVersion.V_1_12_2, ClientVersion.V_26_3};

    @Test
    void mobAndDamageSoundsAreDecodableOnLegacyAndModernClients() {
        for (MobType type : MobType.values()) {
            assertValid(type.ambientSound(), type.name() + " ambient");
            assertValid(type.hurtSound(), type.name() + " hurt");
            assertValid(type.deathSound(), type.name() + " death");
        }
        for (DamageSource source : DamageSource.values()) {
            assertValid(source.hurtSound(), source.name() + " hurt");
        }
        for (Sound sound : new Sound[]{
                Sounds.ENTITY_BLAZE_SHOOT,
                Sounds.ENTITY_GHAST_SHOOT,
                Sounds.ENTITY_ENDER_DRAGON_SHOOT,
                Sounds.ENTITY_ENDERMAN_TELEPORT,
                Sounds.ENTITY_ENDERMAN_STARE,
                Sounds.ENTITY_GENERIC_EAT,
                Sounds.ENTITY_CREEPER_PRIMED,
                Sounds.ENTITY_GENERIC_EXPLODE,
                Sounds.ENTITY_PLAYER_ATTACK_STRONG,
                Sounds.ENTITY_ITEM_PICKUP,
                Sounds.BLOCK_CHEST_OPEN,
                Sounds.BLOCK_CHEST_CLOSE,
                Sounds.BLOCK_STONE_BREAK,
                Sounds.BLOCK_WOOD_BREAK,
                Sounds.BLOCK_GLASS_BREAK,
                Sounds.BLOCK_GRASS_BREAK,
                Sounds.BLOCK_GRAVEL_BREAK,
                Sounds.BLOCK_SAND_BREAK
        }) {
            assertValid(sound, sound.getSoundId().toString());
        }
    }

    @Test
    void animationsAreMappedToIdsSupportedByTheRecipient() {
        assertNull(Effects.supportedAnimation(WrapperPlayServerEntityAnimation.EntityAnimationType.SWING_MAIN_ARM,
                ClientVersion.V_26_3));
        assertTrue(Effects.usesSwingAnimation(ClientVersion.V_26_3));
        assertFalse(Effects.usesSwingAnimation(ClientVersion.V_1_12_2));

        assertNull(Effects.supportedAnimation(WrapperPlayServerEntityAnimation.EntityAnimationType.HURT,
                ClientVersion.V_26_3));
        assertSame(WrapperPlayServerEntityAnimation.EntityAnimationType.SWING_MAIN_ARM,
                Effects.supportedAnimation(WrapperPlayServerEntityAnimation.EntityAnimationType.SWING_MAIN_ARM,
                        ClientVersion.V_1_12_2));
        assertSame(WrapperPlayServerEntityAnimation.EntityAnimationType.HURT,
                Effects.supportedAnimation(WrapperPlayServerEntityAnimation.EntityAnimationType.HURT,
                        ClientVersion.V_1_12_2));
    }

    @Test
    void hurtFlashUsesTheDedicatedPacketOnModernClientsOnly() {
        assertTrue(Effects.usesHurtAnimation(ClientVersion.V_26_3));
        assertTrue(Effects.usesHurtAnimation(ClientVersion.V_1_19_4));
        assertFalse(Effects.usesHurtAnimation(ClientVersion.V_1_12_2));

        PacketWrapper<?> modern = Effects.hurtPacket(ClientVersion.V_26_3, 42, 90.0f);
        assertTrue(modern instanceof WrapperPlayServerHurtAnimation, "modern hurt flash was not sent");
        assertEquals(42, ((WrapperPlayServerHurtAnimation) modern).getEntityId());
        assertEquals(90.0f, ((WrapperPlayServerHurtAnimation) modern).getYaw());

        PacketWrapper<?> legacy = Effects.hurtPacket(ClientVersion.V_1_12_2, 42, 90.0f);
        assertTrue(legacy instanceof WrapperPlayServerEntityStatus, "legacy hurt flash was not sent");
        assertEquals(Effects.STATUS_HURT, ((WrapperPlayServerEntityStatus) legacy).getStatus());
    }

    @Test
    void swingPacketUsesTheAnimationIdSupportedByTheRecipient() {
        PacketWrapper<?> modern = Effects.swingPacket(ClientVersion.V_26_3, 42, InteractionHand.MAIN_HAND);
        assertTrue(modern instanceof WrapperPlayServerSwingAnimation, "26.3 swing was not sent");
        assertEquals(InteractionHand.MAIN_HAND, ((WrapperPlayServerSwingAnimation) modern).getHand());

        PacketWrapper<?> legacy = Effects.swingPacket(ClientVersion.V_1_12_2, 42, InteractionHand.MAIN_HAND);
        assertTrue(legacy instanceof WrapperPlayServerEntityAnimation, "legacy swing was not sent");
        assertEquals(WrapperPlayServerEntityAnimation.EntityAnimationType.SWING_MAIN_ARM,
                ((WrapperPlayServerEntityAnimation) legacy).getType());
    }

    private void assertValid(Sound sound, String label) {
        if (sound == null) return;
        for (ClientVersion version : VERSIONS) {
            assertTrue(sound.getId(version) >= 0,
                    label + " has no id for " + version);
        }
        assertEquals(sound.getSoundId(), sound.getName(), label + " name mismatch");
    }
}
