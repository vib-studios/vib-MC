package net.vibmc.entity.mob;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.sound.SoundCategory;
import com.github.retrooper.packetevents.protocol.sound.Sounds;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import net.vibmc.entity.Entity;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.Blocks;
import net.vibmc.world.Effects;
import net.vibmc.world.World;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A thrown ender pearl. The server simulates the flight and teleports the owner on impact;
 * clients only receive the spawn, relative moves, and destroy packets.
 */
public final class EnderPearlEntity extends Entity {
    private static final double VIEW_RADIUS_SQ = 48.0 * 48.0;
    private static final double COLLISION_STEP = 0.25;
    private static final int MAX_LIFETIME = 120;

    private final ServerPlayer owner;
    private final Set<UUID> viewers = new HashSet<>();
    private Vector3d velocity;
    private int age;
    private double lastBroadcastX, lastBroadcastY, lastBroadcastZ;

    public EnderPearlEntity(World world, ServerPlayer owner, float yaw, float pitch) {
        super(world);
        this.owner = owner;
        setPosition(owner.getX(), owner.getY() + 1.6, owner.getZ());
        setRotation(yaw, pitch);
        this.lastBroadcastX = x;
        this.lastBroadcastY = y;
        this.lastBroadcastZ = z;

        double yawRad = Math.toRadians(yaw), pitchRad = Math.toRadians(pitch);
        double speed = 1.2, horizontal = Math.cos(pitchRad);
        this.velocity = new Vector3d(-Math.sin(yawRad) * horizontal * speed,
                -Math.sin(pitchRad) * speed, Math.cos(yawRad) * horizontal * speed);
    }

    /** Called immediately after the pearl has been added to its world. */
    public static void spawnToViewers(EnderPearlEntity pearl) {
        pearl.updateVisibility();
    }

    private void updateVisibility() {
        if (world == null) return;
        java.util.Set<UUID> present = new java.util.HashSet<>();
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer player = (ServerPlayer) entity;
            UUID id = player.getUuid();
            present.add(id);
            boolean shouldSee = player.isInWorld() && player.getWorld() == world
                    && distanceSq(player) <= VIEW_RADIUS_SQ;
            User user = player.getUser();
            if (shouldSee && user != null && !viewers.contains(id)) {
                sendSpawn(user);
                viewers.add(id);
            } else if (!shouldSee && viewers.contains(id)) {
                if (user != null) {
                    user.sendPacket(new WrapperPlayServerDestroyEntities(getEntityId()));
                }
                viewers.remove(id);
            } else if (shouldSee && user == null) {
                viewers.remove(id);
            }
        }
        viewers.removeIf(id -> !present.contains(id));
    }

    private void sendSpawn(User user) {
        ClientVersion version = user.getClientVersion();
        // 1.8 only reads velocity from the spawn packet when the data field is non-zero.
        int data = version.isOlderThan(ClientVersion.V_1_9) ? 1 : 0;
        user.sendPacket(new WrapperPlayServerSpawnEntity(getEntityId(), Optional.of(getUuid()),
                EntityTypes.ENDER_PEARL, new Vector3d(x, y, z), pitch, yaw, yaw, data,
                Optional.of(velocity)));
    }

    @Override
    public void tick() {
        if (!alive || age++ > MAX_LIFETIME) {
            destroy();
            return;
        }
        velocity = new Vector3d(velocity.x, velocity.y - 0.03, velocity.z);
        double nx = x + velocity.x, ny = y + velocity.y, nz = z + velocity.z;
        double[] impact = firstTerrainHit(nx, ny, nz);
        if (impact != null) {
            setPosition(impact[0], impact[1], impact[2]);
            teleportOwner();
            destroy();
            return;
        }
        setPosition(nx, ny, nz);
        updateVisibility();

        double dx = x - lastBroadcastX, dy = y - lastBroadcastY, dz = z - lastBroadcastZ;
        if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > 0.0001) {
            for (UUID id : new java.util.ArrayList<>(viewers)) {
                ServerPlayer player = findViewerInWorld(id);
                if (player == null || player.getUser() == null) {
                    viewers.remove(id);
                    continue;
                }
                player.getUser().sendPacket(new WrapperPlayServerEntityRelativeMove(
                        getEntityId(), dx, dy, dz, false));
            }
            lastBroadcastX = x;
            lastBroadcastY = y;
            lastBroadcastZ = z;
        }
    }

    private ServerPlayer findViewerInWorld(UUID id) {
        if (world == null) return null;
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer player = (ServerPlayer) entity;
            if (id.equals(player.getUuid()) && player.isInWorld() && player.getWorld() == world) return player;
        }
        return null;
    }

    private double distanceSq(ServerPlayer player) {
        double dx = player.getX() - x, dy = player.getY() - y, dz = player.getZ() - z;
        return dx * dx + dy * dy + dz * dz;
    }

    /** Returns the first solid point on the way to the next position, or null when clear. */
    private double[] firstTerrainHit(double toX, double toY, double toZ) {
        double dx = toX - x, dy = toY - y, dz = toZ - z;
        int steps = Math.max(1, (int) Math.ceil(Math.max(Math.max(Math.abs(dx), Math.abs(dy)),
                Math.abs(dz)) / COLLISION_STEP));
        for (int step = 1; step <= steps; step++) {
            double fraction = (double) step / steps;
            double px = x + dx * fraction, py = y + dy * fraction, pz = z + dz * fraction;
            WrappedBlockState state = world.getBlockAt((int) Math.floor(px), (int) Math.floor(py),
                    (int) Math.floor(pz));
            if (blocksMovement(state)) return new double[]{px, py, pz};
        }
        return null;
    }

    private void teleportOwner() {
        if (owner == null || !owner.isAlive() || !owner.isInWorld() || owner.getWorld() != world) return;
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        int by = Math.max(1, Math.min(254, (int) Math.floor(y) + 1));
        while (by < 254 && !(Blocks.inTag(world.getBlockAt(bx, by, bz), BlockTags.AIR)
                && Blocks.inTag(world.getBlockAt(bx, by + 1, bz), BlockTags.AIR))) by++;
        if (by >= 254) return;
        owner.setOnGround(true);
        owner.teleport(bx + 0.5, by, bz + 0.5);
        owner.hurt(5.0f, net.vibmc.entity.DamageSource.ENDER_PEARL);
        Effects.sound(world, x, y, z, Sounds.ENTITY_ENDERMAN_TELEPORT,
                SoundCategory.PLAYER, 1.0f, 1.0f);
    }

    private void destroy() {
        if (!alive && viewers.isEmpty()) return;
        alive = false;
        if (world != null) {
            for (UUID id : new java.util.ArrayList<>(viewers)) {
                ServerPlayer player = findViewerInWorld(id);
                if (player != null && player.getUser() != null) {
                    player.getUser().sendPacket(new WrapperPlayServerDestroyEntities(getEntityId()));
                }
            }
            world.removeEntity(this);
        }
        viewers.clear();
    }

    @Override
    protected void onDeath() {
        destroy();
    }

    private static boolean blocksMovement(WrappedBlockState state) {
        return state != null && state.getType() != null && state.getType().isBlocking();
    }

}
