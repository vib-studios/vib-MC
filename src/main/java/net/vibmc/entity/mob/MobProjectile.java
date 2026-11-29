package net.vibmc.entity.mob;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.entity.type.EntityType;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.sound.SoundCategory;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.sound.Sounds;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import net.vibmc.entity.Entity;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.server.VibMC;
import net.vibmc.world.Blocks;
import net.vibmc.world.Effects;
import net.vibmc.world.World;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A simple simulated projectile fired by ranged mobs. It is a real ticked entity so damage is
 * authoritative: the client only sees the spawn and movement packets.
 */
public final class MobProjectile extends Entity {
    private static final double VIEW_RADIUS = 48.0;
    private static final double COLLISION_STEP = 0.25;
    private static final int MAX_LIFETIME = 100;

    private final EntityType projectileType;
    private final Mob owner;
    private final ServerPlayer target;
    private final float damage;
    private final Set<UUID> viewers = new HashSet<>();
    private Vector3d velocity;

    private int lifetime;
    private double lastBroadcastX, lastBroadcastY, lastBroadcastZ;

    public MobProjectile(World world, Mob owner, ServerPlayer target, EntityType type, float damage) {
        super(world);
        this.owner = owner;
        this.target = target;
        this.projectileType = type == null ? EntityTypes.SMALL_FIREBALL : type;
        this.damage = damage;
        setPosition(owner.getX(), owner.getY() + 1.2, owner.getZ());
        this.lastBroadcastX = x;
        this.lastBroadcastY = y;
        this.lastBroadcastZ = z;

        double dx = target.getX() - x;
        double dy = target.getY() + 1.0 - y;
        double dz = target.getZ() - z;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 0.001) length = 1.0;
        double speed = type == EntityTypes.ARROW ? 1.2 : 0.6;
        this.velocity = new Vector3d(dx / length * speed, dy / length * speed, dz / length * speed);
        setRotation((float) Math.toDegrees(Math.atan2(-dx, dz)),
                (float) Math.toDegrees(Math.atan2(-dy, Math.sqrt(dx * dx + dz * dz))));
    }

    /** Called by the owning mob immediately after the projectile is added to the world. */
    public static void spawnToViewers(MobProjectile projectile) {
        if (projectile != null) projectile.updateVisibility();
    }

    private void updateVisibility() {
        if (world == null) return;
        java.util.List<Entity> entities = world.getEntities();
        for (Entity entity : entities) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer player = (ServerPlayer) entity;
            UUID id = player.getUuid();
            boolean shouldSee = player.isInWorld() && player.getWorld() == world
                    && distanceSq(player) <= VIEW_RADIUS * VIEW_RADIUS;
            User user = player.getUser();
            if (shouldSee && user != null && !viewers.contains(id)) {
                sendSpawn(user);
                viewers.add(id);
            } else if (!shouldSee && viewers.contains(id)) {
                if (user != null) {
                    user.sendPacket(new WrapperPlayServerDestroyEntities(entityId));
                }
                viewers.remove(id);
            } else if (shouldSee && user == null) {
                viewers.remove(id);
            }
        }
        viewers.removeIf(id -> findViewerInWorld(id) == null);
    }

    private void sendSpawn(User user) {
        Vector3d position = new Vector3d(x, y, z);
        user.sendPacket(new WrapperPlayServerSpawnEntity(entityId,
                Optional.of(uuid), projectileType, position,
                pitch, yaw, yaw, 0, Optional.of(velocity)));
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
        double dx = player.getX() - x;
        double dy = player.getY() - y;
        double dz = player.getZ() - z;
        return dx * dx + dy * dy + dz * dz;
    }

    @Override
    public void tick() {
        if (!alive || lifetime++ > MAX_LIFETIME) {
            destroy();
            return;
        }

        // Arrows arc like vanilla arrows; fireballs only drop slowly.
        double gravity = projectileType == EntityTypes.ARROW ? 0.03 : 0.008;
        velocity = new Vector3d(velocity.x, velocity.y - gravity, velocity.z);
        double nx = x + velocity.x;
        double ny = y + velocity.y;
        double nz = z + velocity.z;
        // Fast arrows can jump over a one-block wall in a single tick. Sweep the whole step so
        // terrain stops the projectile before it can damage a player on the other side.
        double[] impactPoint = firstTerrainHit(nx, ny, nz);
        if (impactPoint != null) {
            setPosition(impactPoint[0], impactPoint[1], impactPoint[2]);
            impact();
            destroy();
            return;
        }
        setPosition(nx, ny, nz);
        updateVisibility();
        if (!alive) return;

        if (target != null && target.isAlive() && target.getWorld() == world) {
            double dx = target.getX() - x;
            double dy = target.getY() + 1.0 - y;
            double dz = target.getZ() - z;
            if (dx * dx + dy * dy + dz * dz < 1.44) {
                net.vibmc.entity.DamageSource source = projectileType == EntityTypes.ARROW
                        ? net.vibmc.entity.DamageSource.MOB
                        : net.vibmc.entity.DamageSource.FIREBALL;
                String attacker = owner != null ? owner.type().displayName() : "a mob";
                target.hurt(damage, source, attacker);
                impact();
                destroy();
                return;
            }
        }

        double fdx = x - lastBroadcastX, fdy = y - lastBroadcastY, fdz = z - lastBroadcastZ;
        if (Math.abs(fdx) + Math.abs(fdy) + Math.abs(fdz) > 0.0001) {
            for (UUID id : new java.util.ArrayList<>(viewers)) {
                ServerPlayer player = findViewerInWorld(id);
                if (player == null || player.getUser() == null) {
                    viewers.remove(id);
                    continue;
                }
                player.getUser().sendPacket(new WrapperPlayServerEntityRelativeMove(entityId,
                        fdx, fdy, fdz, false));
            }
            lastBroadcastX = x;
            lastBroadcastY = y;
            lastBroadcastZ = z;
        }
    }

    /** Returns the first solid point on the way to the next position, or null if the path is clear. */
    private double[] firstTerrainHit(double toX, double toY, double toZ) {
        double dx = toX - x, dy = toY - y, dz = toZ - z;
        int steps = Math.max(1, (int) Math.ceil(Math.max(Math.max(Math.abs(dx), Math.abs(dy)),
                Math.abs(dz)) / COLLISION_STEP));
        for (int step = 1; step <= steps; step++) {
            double fraction = (double) step / steps;
            double px = x + dx * fraction;
            double py = y + dy * fraction;
            double pz = z + dz * fraction;
            WrappedBlockState state = world.getBlockAt((int) Math.floor(px), (int) Math.floor(py),
                    (int) Math.floor(pz));
            if (blocksMovement(state)) return new double[]{px, py, pz};
        }
        return null;
    }

    private void impact() {
        if (projectileType == EntityTypes.ARROW) return;
        Effects.sound(world, x, y, z, Sounds.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE,
                0.35f, 1.2f);
    }

    private void destroy() {
        if (!alive && viewers.isEmpty()) return;
        alive = false;
        for (UUID id : new java.util.ArrayList<>(viewers)) {
            ServerPlayer player = findViewerInWorld(id);
            if (player != null && player.getUser() != null) {
                player.getUser().sendPacket(new WrapperPlayServerDestroyEntities(entityId));
            }
        }
        viewers.clear();
        if (world != null) world.removeEntity(this);
    }

    @Override
    protected void onDeath() {
        destroy();
    }

    private static boolean blocksMovement(WrappedBlockState state) {
        return state != null && state.getType() != null && state.getType().isBlocking();
    }

}
