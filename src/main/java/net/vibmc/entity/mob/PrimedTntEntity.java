package net.vibmc.entity.mob;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;

import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.sound.SoundCategory;
import com.github.retrooper.packetevents.protocol.sound.Sounds;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import net.vibmc.entity.Entity;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.BlockUpdates;
import net.vibmc.world.Blocks;
import net.vibmc.world.Effects;
import net.vibmc.world.World;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Primed TNT is an entity, not a block state. Igniting TNT removes the block and spawns this
 * entity, which carries the fuse, moves under gravity, and detonates on its own.
 */
public final class PrimedTntEntity extends Entity {
    public static final int FUSE_TICKS = 80;
    public static final int CHAIN_FUSE_TICKS = 10;

    private static final double VIEW_RADIUS_SQ = 48.0 * 48.0;

    private final Set<UUID> viewers = new HashSet<>();
    private Vector3d velocity;
    private int fuse;
    private double lastBroadcastX, lastBroadcastY, lastBroadcastZ;

    /** Removes a TNT block and replaces it with a live primed-TNT entity. */
    public static PrimedTntEntity prime(World world, int x, int y, int z, int fuseTicks) {
        world.setBlockAndUpdate(x, y, z, Blocks.state("air"));
        PrimedTntEntity entity = new PrimedTntEntity(world, x + 0.5, y + 0.5, z + 0.5, fuseTicks);
        world.addEntity(entity);
        entity.updateVisibility();
        Effects.sound(world, x + 0.5, y + 0.5, z + 0.5, Sounds.ENTITY_TNT_PRIMED,
                SoundCategory.BLOCK, 1.0f, 1.0f);
        return entity;
    }

    public PrimedTntEntity(World world, double x, double y, double z, int fuseTicks) {
        super(world);
        this.fuse = Math.max(1, fuseTicks);
        setPosition(x, y, z);
        setRotation(0.0f, 0.0f);
        double angle = Math.random() * Math.PI * 2;
        this.velocity = new Vector3d(Math.cos(angle) * 0.02, 0.12, Math.sin(angle) * 0.02);
        this.lastBroadcastX = x;
        this.lastBroadcastY = y;
        this.lastBroadcastZ = z;
    }

    public int remainingFuse() { return fuse; }

    @Override
    public void tick() {
        if (!alive) return;
        if (--fuse <= 0) {
            explode();
            return;
        }
        applyMotion();
        updateVisibility();
        broadcastMovement();
    }

    private void applyMotion() {
        if (!onGround) {
            velocity = new Vector3d(velocity.x, Math.max(-0.4, velocity.y - 0.04), velocity.z);
            double nx = x + velocity.x, ny = y + velocity.y, nz = z + velocity.z;
            int floorY = (int) Math.floor(ny);
            if (blocksMovement(world.getBlockAt((int) Math.floor(nx), floorY, (int) Math.floor(nz)))) {
                ny = floorY + 1.0;
                velocity = new Vector3d(velocity.x * 0.7, 0, velocity.z * 0.7);
                onGround = true;
            }
            setPosition(nx, ny, nz);
        } else {
            velocity = new Vector3d(velocity.x * 0.7, 0, velocity.z * 0.7);
        }
    }

    private void explode() {
        BlockUpdates.explode(world, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        destroy();
    }

    private void updateVisibility() {
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer player = (ServerPlayer) entity;
            boolean shouldSee = player.isInWorld() && player.getWorld() == world
                    && player.getUser() != null && distanceSq(player) <= VIEW_RADIUS_SQ;
            UUID id = player.getUuid();
            if (shouldSee && !viewers.contains(id)) {
                sendSpawn(player.getUser());
                viewers.add(id);
            } else if (!shouldSee && viewers.contains(id) && player.getUser() != null) {
                player.getUser().sendPacket(new WrapperPlayServerDestroyEntities(getEntityId()));
                viewers.remove(id);
            }
        }
    }

    private double distanceSq(ServerPlayer player) {
        double dx = player.getX() - x, dy = player.getY() - y, dz = player.getZ() - z;
        return dx * dx + dy * dy + dz * dz;
    }

    private void sendSpawn(User user) {
        ClientVersion version = user.getClientVersion();
        int data = version.isOlderThan(ClientVersion.V_1_19) ? 1 : 0;
        user.sendPacket(new WrapperPlayServerSpawnEntity(getEntityId(), Optional.of(getUuid()),
                EntityTypes.TNT, new Vector3d(x, y, z), pitch, yaw, yaw, data,
                Optional.of(velocity)));
    }

    private void broadcastMovement() {
        double dx = x - lastBroadcastX, dy = y - lastBroadcastY, dz = z - lastBroadcastZ;
        if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) < 0.0001) return;
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer player = (ServerPlayer) entity;
            if (!viewers.contains(player.getUuid()) || player.getUser() == null) continue;
            player.getUser().sendPacket(new WrapperPlayServerEntityRelativeMove(getEntityId(),
                    dx, dy, dz, onGround));
        }
        lastBroadcastX = x;
        lastBroadcastY = y;
        lastBroadcastZ = z;
    }

    private void destroy() {
        if (!alive) return;
        alive = false;
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer player = (ServerPlayer) entity;
            if (viewers.contains(player.getUuid()) && player.getUser() != null) {
                player.getUser().sendPacket(new WrapperPlayServerDestroyEntities(getEntityId()));
            }
        }
        viewers.clear();
        world.removeEntity(this);
    }

    @Override
    protected void onDeath() {
        destroy();
    }

    private static boolean blocksMovement(WrappedBlockState state) {
        return state != null && state.getType() != null && state.getType().isBlocking();
    }

}
