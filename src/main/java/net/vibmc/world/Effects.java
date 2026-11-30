package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemSwingAnimation;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.protocol.sound.Sound;
import com.github.retrooper.packetevents.protocol.sound.SoundCategory;
import com.github.retrooper.packetevents.protocol.sound.Sounds;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateType;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityAnimation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityStatus;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerHurtAnimation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSoundEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSwingAnimation;
import net.vibmc.entity.Entity;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.server.VibMC;

/**
 * Sounds, particles, and animations. None of this changes authoritative state - it is what
 * makes the state changes legible to a player, and the server sent none of it before.
 */
public final class Effects {
    /** Vanilla level-event id for "block broken": plays the break sound and particles. */
    private static final int EFFECT_BLOCK_BREAK = 2001;
    /** Vanilla entity-status ids. */
    public static final int STATUS_HURT = 2;
    public static final int STATUS_DEATH = 3;

    private Effects() {}

    /** Break sound plus the block's own particle burst, for everyone who can see it. */
    public static void blockBreak(World world, int x, int y, int z, WrappedBlockState broken) {
        VibMC server = VibMC.getInstance();
        if (server == null || broken == null || Blocks.same(broken, Blocks.state("air"))) return;
        Vector3i position = new Vector3i(x, y, z);
        server.getPlayerManager().broadcastNear(world, x + 0.5, y + 0.5, z + 0.5, 48.0, player ->
                new WrapperPlayServerEffect(EFFECT_BLOCK_BREAK, position,
                        net.vibmc.network.packetevents.PacketEventsStateMappings.id(
                                broken, player.getUser().getClientVersion()), false));
    }

    /** The muted "block placed" sound, taken from the placed block's material. */
    public static void blockPlace(World world, int x, int y, int z, WrappedBlockState placed) {
        sound(world, x + 0.5, y + 0.5, z + 0.5, breakSound(placed), SoundCategory.BLOCK, 1.0f, 0.8f);
    }

    public static void sound(World world, double x, double y, double z, Sound sound,
                             SoundCategory category, float volume, float pitch) {
        if (world == null || sound == null) return;
        Vector3d position = new Vector3d(x, y, z);
        // World membership is authoritative here too. A mob effect must reach the players who
        // share its world even when the global online-player registry is not populated.
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer viewer = (ServerPlayer) entity;
            if (!viewer.isInWorld() || viewer.getWorld() != world || viewer.getUser() == null) continue;
            double dx = viewer.getX() - x, dy = viewer.getY() - y, dz = viewer.getZ() - z;
            if (dx * dx + dy * dy + dz * dz > 32.0 * 32.0) continue;
            ClientVersion version = viewer.getUser().getClientVersion();
            if (!isSoundSupported(sound, version)) continue;
            viewer.getUser().sendPacket(new WrapperPlayServerSoundEffect(sound, category, position,
                    volume, pitch));
        }
    }

    /** A sound only the given player hears, positioned on them. */
    public static void soundTo(ServerPlayer player, Sound sound, SoundCategory category,
                               float volume, float pitch) {
        if (player == null || player.getUser() == null || sound == null) return;
        if (!isSoundSupported(sound, player.getUser().getClientVersion())) return;
        player.getUser().sendPacket(new WrapperPlayServerSoundEffect(sound, category,
                new Vector3d(player.getX(), player.getY(), player.getZ()), volume, pitch));
    }

    /**
     * Some PacketEvents sound aliases are stale on modern versions and resolve to id {@code -1}.
     * Sending those produces an undecodable sound packet on the client, so skip them per viewer.
     */
    private static boolean isSoundSupported(Sound sound, ClientVersion version) {
        return sound != null && version != null && sound.getId(version) >= 0;
    }

    /** Arm swing for a player, who already animates their own click. */
    public static void swing(ServerPlayer subject, InteractionHand hand) {
        VibMC server = VibMC.getInstance();
        if (server == null || subject == null) return;
        swing(subject.getWorld(), subject.getX(), subject.getY(), subject.getZ(),
                subject.getEntityId(), hand, viewer -> viewer == subject);
    }

    /** Arm swing for a mob or other non-player entity. */
    public static void swing(World world, double x, double y, double z, int entityId,
                             InteractionHand hand) {
        swing(world, x, y, z, entityId, hand, viewer -> false);
    }

    private static void swing(World world, double x, double y, double z, int entityId,
                              InteractionHand hand,
                              java.util.function.Predicate<ServerPlayer> skip) {
        VibMC server = VibMC.getInstance();
        if (server == null) return;
        server.getPlayerManager().broadcastNear(world, x, y, z, 48.0, viewer ->
                skip.test(viewer) ? null : swingPacket(viewer.getUser().getClientVersion(), entityId, hand));
    }

    /** Selects the arm-swing packet supported by the recipient, or null if none exists. */
    static com.github.retrooper.packetevents.wrapper.PacketWrapper<?> swingPacket(
            ClientVersion version, int entityId, InteractionHand hand) {
        if (usesSwingAnimation(version)) {
            return new WrapperPlayServerSwingAnimation(entityId, hand,
                    new ItemSwingAnimation(ItemSwingAnimation.Type.WHACK, 6));
        }
        WrapperPlayServerEntityAnimation.EntityAnimationType type = supportedAnimation(
                WrapperPlayServerEntityAnimation.EntityAnimationType.SWING_MAIN_ARM, version);
        return type == null ? null : new WrapperPlayServerEntityAnimation(entityId, type);
    }

    /** Whether the dedicated arm-swing packet exists for this client. */
    public static boolean usesSwingAnimation(ClientVersion version) {
        return version != null && PacketType.Play.Server.SWING_ANIMATION.getId(version) >= 0;
    }

    /**
     * PacketEvents keeps legacy animation names whose ids changed (or were removed) in newer
     * protocols. Map the ones we use to the id the recipient client actually understands.
     */
    public static WrapperPlayServerEntityAnimation.EntityAnimationType supportedAnimation(
            WrapperPlayServerEntityAnimation.EntityAnimationType type, ClientVersion version) {
        if (type == null || version == null) return null;
        if (version.isNewerThanOrEquals(ClientVersion.V_26_3)) {
            // 26.3 uses dedicated swing/hurt packets; the legacy animation ids mean different
            // things, so sending them would make mobs perform the wrong motion.
            return null;
        }
        // The hurt animation packet was replaced by the entity-status hurt effect.
        if (version.isNewerThanOrEquals(ClientVersion.V_1_19_3)
                && type == WrapperPlayServerEntityAnimation.EntityAnimationType.HURT) {
            return null;
        }
        return type;
    }

    /**
     * Red hurt flash. 1.19.4+ replaced status 2 with a dedicated hurt-animation packet, so
     * modern clients need both branches handled per viewer instead of one shared status packet.
     */
    public static void hurtFlash(World world, double x, double y, double z, int entityId, float yaw) {
        if (world == null) return;
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer viewer = (ServerPlayer) entity;
            if (!viewer.isInWorld() || viewer.getWorld() != world || viewer.getUser() == null) continue;
            double dx = viewer.getX() - x, dy = viewer.getY() - y, dz = viewer.getZ() - z;
            if (dx * dx + dy * dy + dz * dz > 48.0 * 48.0) continue;
            viewer.getUser().sendPacket(hurtPacket(viewer.getUser().getClientVersion(), entityId, yaw));
        }
    }

    /** Selects the red hurt flash packet understood by the recipient. */
    static com.github.retrooper.packetevents.wrapper.PacketWrapper<?> hurtPacket(
            ClientVersion version, int entityId, float yaw) {
        return usesHurtAnimation(version)
                ? new WrapperPlayServerHurtAnimation(entityId, yaw)
                : new WrapperPlayServerEntityStatus(entityId, STATUS_HURT);
    }

    /** Whether this client understands the dedicated hurt-animation packet. */
    public static boolean usesHurtAnimation(ClientVersion version) {
        return version != null && PacketType.Play.Server.HURT_ANIMATION.getId(version) >= 0;
    }

    /**
     * Entity status, which is how the client is told to play its hurt flash or death fall.
     * Sent to the subject as well: their own client plays the effect for them.
     */
    public static void status(ServerPlayer subject, int status) {
        VibMC server = VibMC.getInstance();
        if (server == null || subject == null) return;
        server.getPlayerManager().broadcastNear(subject.getWorld(), subject.getX(), subject.getY(),
                subject.getZ(), 48.0, viewer -> new WrapperPlayServerEntityStatus(subject.getEntityId(), status));
    }

    /** The material sound family a block breaks with. */
    public static Sound breakSound(WrappedBlockState block) {
        if (block == null) return Sounds.BLOCK_STONE_BREAK;
        StateType type = block.getType();
        if (type == StateTypes.GRASS_BLOCK || type == StateTypes.DIRT || type == StateTypes.OAK_LEAVES
                || type == StateTypes.CACTUS || type == StateTypes.DEAD_BUSH) return Sounds.BLOCK_GRASS_BREAK;
        if (type == StateTypes.SAND) return Sounds.BLOCK_SAND_BREAK;
        if (type == StateTypes.GRAVEL || type == StateTypes.SOUL_SAND) return Sounds.BLOCK_GRAVEL_BREAK;
        if (type == StateTypes.GLASS || type == StateTypes.GLOWSTONE) return Sounds.BLOCK_GLASS_BREAK;
        if (type == StateTypes.OAK_LOG || type == StateTypes.OAK_PLANKS || type == StateTypes.CHEST
                || type == StateTypes.CRAFTING_TABLE || type == StateTypes.OAK_DOOR
                || type == StateTypes.OAK_TRAPDOOR) return Sounds.BLOCK_WOOD_BREAK;
        return Sounds.BLOCK_STONE_BREAK;
    }
}
